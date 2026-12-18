from . import config  # noqa: F401  (sets cache env vars first)

import torch
from PIL import Image, ImageOps
from transformers import AutoImageProcessor, AutoModel

from .config import MODEL_ID

Image.MAX_IMAGE_PIXELS = 400_000_000

POOLINGS = ("cls", "mean", "cls+mean")


def load_image(path) -> Image.Image:
    img = Image.open(path)
    img = ImageOps.exif_transpose(img)
    return img.convert("RGB")


class Embedder:
    """DINOv2 image embedder. Returns L2-normalised float32 vectors."""

    def __init__(self, pooling: str = "cls", device: str | None = None):
        if pooling not in POOLINGS:
            raise ValueError(f"pooling must be one of {POOLINGS}")
        self.pooling = pooling
        self.device = device or ("cuda" if torch.cuda.is_available() else "cpu")
        self.processor = AutoImageProcessor.from_pretrained(MODEL_ID)
        self.model = AutoModel.from_pretrained(MODEL_ID).to(self.device).eval()
        hidden = self.model.config.hidden_size
        self.dim = hidden * 2 if pooling == "cls+mean" else hidden

    def preprocess(self, img: Image.Image) -> torch.Tensor:
        return self.processor(images=img, return_tensors="pt")["pixel_values"][0]

    @torch.inference_mode()
    def embed_pixels(self, pixel_values: torch.Tensor) -> torch.Tensor:
        pixel_values = pixel_values.to(self.device, non_blocking=True)
        with torch.autocast(self.device, dtype=torch.float16, enabled=self.device == "cuda"):
            out = self.model(pixel_values=pixel_values)
        tokens = out.last_hidden_state.float()
        cls = out.pooler_output.float()  # layer-normed CLS token
        if self.pooling == "cls":
            emb = cls
        elif self.pooling == "mean":
            emb = tokens[:, 1:].mean(dim=1)
        else:
            emb = torch.cat([cls, tokens[:, 1:].mean(dim=1)], dim=1)
        return torch.nn.functional.normalize(emb, dim=1).cpu()

    def embed_images(self, images: list[Image.Image]) -> torch.Tensor:
        return self.embed_pixels(torch.stack([self.preprocess(i) for i in images]))
