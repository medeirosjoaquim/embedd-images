"""Export facebook/dinov2-small to ONNX for the Android app (ONNX Runtime).

Same network and preprocessing as the Core ML export: input "image" [N,3,224,224]
RGB in 0..1, output "embedding" [N,384] unit-length CLS embedding.

  python scripts/export_onnx.py --out mobile/androidApp/src/main/assets/dinov2_small.onnx
"""

import argparse
import sys
from pathlib import Path

sys.path.insert(0, str(Path(__file__).resolve().parent))
from export_coreml import SIZE, Dinov2Embed, reference_embedding, test_images  # noqa: E402

import numpy as np  # noqa: E402
import torch  # noqa: E402


def main():
    ap = argparse.ArgumentParser()
    ap.add_argument("--out", type=Path, required=True)
    ap.add_argument("--min-cosine", type=float, default=0.9999)
    args = ap.parse_args()

    wrapper = Dinov2Embed().eval()
    args.out.parent.mkdir(parents=True, exist_ok=True)
    with torch.no_grad():
        torch.onnx.export(
            wrapper, (torch.rand(2, 3, SIZE, SIZE),), str(args.out),
            input_names=["image"], output_names=["embedding"],
            dynamic_axes={"image": {0: "batch"}, "embedding": {0: "batch"}},
            opset_version=17, dynamo=False,
        )
    print(f"saved {args.out} ({args.out.stat().st_size / 1e6:.1f} MB)")

    import onnxruntime as ort
    sess = ort.InferenceSession(str(args.out), providers=["CPUExecutionProvider"])
    imgs = test_images()
    batch = np.stack([np.asarray(im, dtype=np.float32).transpose(2, 0, 1) / 255.0 for im in imgs])
    got = sess.run(["embedding"], {"image": batch})[0]
    worst = min(float(g @ reference_embedding(im)) for g, im in zip(got, imgs))
    print(f"ONNX Runtime vs PyTorch worst cosine: {worst:.6f}")
    if worst < args.min_cosine:
        raise SystemExit(f"FAIL: worst cosine {worst:.6f} < {args.min_cosine}")


if __name__ == "__main__":
    main()
