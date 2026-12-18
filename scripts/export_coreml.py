"""Convert facebook/dinov2-small to a Core ML model for the iOS app.

The exported model takes a 224x224 RGB image and returns the L2-normalised CLS
embedding (384 floats), matching what the desktop indexer computes (pooling=cls).

  python scripts/export_coreml.py --out ios/ImgSim/Models/DINOv2Small.mlpackage
  python scripts/export_coreml.py --out ... --validate   # macOS only: compare with PyTorch

Conversion works on Linux; running the Core ML model (--validate) needs macOS.
"""

import argparse
import sys
from pathlib import Path

sys.path.insert(0, str(Path(__file__).resolve().parent.parent))
import imgsim  # noqa: F401,E402  (project-local caches)

import numpy as np  # noqa: E402
import torch  # noqa: E402
from transformers import AutoModel  # noqa: E402

MODEL_ID = "facebook/dinov2-small"
SIZE = 224
MEAN = (0.485, 0.456, 0.406)
STD = (0.229, 0.224, 0.225)


class Dinov2Embed(torch.nn.Module):
    """[1,3,224,224] pixels in 0..1 -> [1,384] unit-length CLS embedding."""

    def __init__(self):
        super().__init__()
        self.model = AutoModel.from_pretrained(MODEL_ID, attn_implementation="eager").eval()
        emb = self.model.embeddings
        # Precompute the position embeddings for the fixed 224px input (16x16 patches),
        # so the exported graph has no bicubic interpolation in it.
        with torch.no_grad():
            dummy = torch.zeros(1, (SIZE // 14) ** 2 + 1, emb.position_embeddings.shape[-1])
            pos = emb.interpolate_pos_encoding(dummy, SIZE, SIZE).clone()
        self.register_buffer("pos", pos)
        emb.interpolate_pos_encoding = lambda embeddings, height, width: self.pos
        self.register_buffer("mean", torch.tensor(MEAN).view(1, 3, 1, 1))
        self.register_buffer("std", torch.tensor(STD).view(1, 3, 1, 1))

    def forward(self, image):
        x = (image - self.mean) / self.std
        cls = self.model(pixel_values=x).pooler_output
        return torch.nn.functional.normalize(cls, dim=1)


def reference_embedding(img) -> np.ndarray:
    """What the desktop app computes for the same 224x224 input (HF model, no tricks)."""
    model = AutoModel.from_pretrained(MODEL_ID).eval()
    x = torch.from_numpy(np.asarray(img, dtype=np.float32) / 255.0).permute(2, 0, 1)[None]
    x = (x - torch.tensor(MEAN).view(1, 3, 1, 1)) / torch.tensor(STD).view(1, 3, 1, 1)
    with torch.no_grad():
        out = model(pixel_values=x).pooler_output
    return torch.nn.functional.normalize(out, dim=1)[0].numpy()


def test_images():
    from PIL import Image, ImageDraw
    rng = np.random.default_rng(0)
    imgs = []
    for _ in range(4):
        im = Image.new("RGB", (SIZE, SIZE), tuple(int(v) for v in rng.integers(0, 255, 3)))
        d = ImageDraw.Draw(im)
        for _ in range(10):
            x, y = (int(v) for v in rng.integers(0, 200, 2))
            d.ellipse([x, y, x + int(rng.integers(10, 80)), y + int(rng.integers(10, 80))],
                      fill=tuple(int(v) for v in rng.integers(0, 255, 3)))
        imgs.append(im)
    return imgs


def main():
    ap = argparse.ArgumentParser()
    ap.add_argument("--out", type=Path, required=True)
    ap.add_argument("--validate", action="store_true", help="run the Core ML model (macOS) and compare")
    ap.add_argument("--min-cosine", type=float, default=0.995)
    args = ap.parse_args()

    import coremltools as ct

    wrapper = Dinov2Embed().eval()
    example = torch.rand(1, 3, SIZE, SIZE)

    # Sanity check: the wrapper must match the stock HF model (which interpolates itself).
    img0 = test_images()[0]
    x0 = torch.from_numpy(np.asarray(img0, dtype=np.float32) / 255.0).permute(2, 0, 1)[None]
    with torch.no_grad():
        mine = wrapper(x0)[0].numpy()
    ref = reference_embedding(img0)
    print(f"wrapper vs HF model cosine: {float(mine @ ref):.6f}")
    assert mine @ ref > 0.9999, "wrapper does not match the reference model"

    with torch.no_grad():
        if hasattr(torch.jit, "trace"):
            traced = torch.jit.trace(wrapper, example)
        else:  # newer torch without TorchScript: use torch.export
            traced = torch.export.export(wrapper, (example,)).run_decompositions({})

    mlmodel = ct.convert(
        traced,
        inputs=[ct.ImageType(name="image", shape=(1, 3, SIZE, SIZE), scale=1 / 255.0,
                             color_layout=ct.colorlayout.RGB)],
        outputs=[ct.TensorType(name="embedding")],
        minimum_deployment_target=ct.target.iOS17,
        compute_precision=ct.precision.FLOAT16,
        convert_to="mlprogram",
    )
    mlmodel.short_description = "DINOv2-small image embedding (L2-normalised CLS token, 384-d)"
    mlmodel.input_description["image"] = "224x224 RGB image"
    mlmodel.output_description["embedding"] = "Unit-length 384-d embedding; cosine similarity = dot product"
    mlmodel.author = "Exported from facebook/dinov2-small (Apache-2.0)"

    args.out.parent.mkdir(parents=True, exist_ok=True)
    mlmodel.save(str(args.out))
    print(f"saved {args.out}")

    if args.validate:
        worst = 1.0
        for img in test_images():
            got = np.asarray(mlmodel.predict({"image": img})["embedding"], dtype=np.float32).reshape(-1)
            got /= np.linalg.norm(got)
            cos = float(got @ reference_embedding(img))
            worst = min(worst, cos)
            print(f"Core ML vs PyTorch cosine: {cos:.5f}")
        if worst < args.min_cosine:
            raise SystemExit(f"FAIL: worst cosine {worst:.5f} < {args.min_cosine}")
        print(f"OK: worst cosine {worst:.5f}")


if __name__ == "__main__":
    main()
