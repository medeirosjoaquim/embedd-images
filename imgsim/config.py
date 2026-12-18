"""Project-local paths. Everything (model cache, embeddings, image copies) lives
inside the project folder; nothing is written elsewhere on the machine."""

import os
from pathlib import Path

PROJECT_DIR = Path(__file__).resolve().parent.parent
CACHE_DIR = PROJECT_DIR / ".cache"
DATA_DIR = Path(os.environ.get("IMGSIM_DATA", PROJECT_DIR / "data"))

# Must be set before transformers / huggingface_hub / torch are imported.
os.environ.setdefault("HF_HOME", str(CACHE_DIR / "huggingface"))
os.environ.setdefault("TORCH_HOME", str(CACHE_DIR / "torch"))
os.environ.setdefault("XDG_CACHE_HOME", str(CACHE_DIR))
os.environ.setdefault("MPLCONFIGDIR", str(CACHE_DIR / "matplotlib"))
os.environ.setdefault("TRITON_CACHE_DIR", str(CACHE_DIR / "triton"))
os.environ.setdefault("TORCHINDUCTOR_CACHE_DIR", str(CACHE_DIR / "torchinductor"))
os.environ.setdefault("HF_HUB_DISABLE_TELEMETRY", "1")
os.environ["TMPDIR"] = str(CACHE_DIR / "tmp")
(CACHE_DIR / "tmp").mkdir(parents=True, exist_ok=True)
import tempfile  # noqa: E402
tempfile.tempdir = None  # re-read TMPDIR

MODEL_ID = "facebook/dinov2-small"
IMAGE_EXTS = {".jpg", ".jpeg", ".png", ".webp", ".bmp", ".gif", ".tif", ".tiff"}


def embeddings_dir(data_dir: Path = DATA_DIR) -> Path:
    return data_dir / "embeddings"


def images_dir(data_dir: Path = DATA_DIR) -> Path:
    return data_dir / "images"
