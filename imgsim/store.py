"""On-disk embedding store.

data/
  embeddings/
    meta.json         model, pooling, dim, format, source folders
    manifest.jsonl    one line per embedded image (append-only, last line per key wins)
    errors.jsonl      images that failed to load
    shard_00000.npy   (or .pt) float32 [n, dim] embeddings, row i <-> manifest row
  images/
    <source-name>/<relative path>   copies of the embedded images

Resumability: a shard is written atomically (tmp + rename), then its images are
copied, then its manifest lines are appended and fsynced. Anything not in the
manifest is redone on the next run; an orphaned shard is simply overwritten.
"""

from __future__ import annotations

import hashlib
import json
import os
from dataclasses import dataclass
from pathlib import Path

import numpy as np

from . import config


@dataclass
class Index:
    keys: list[str]           # e.g. "holiday/2023/img001.jpg"
    entries: list[dict]       # manifest entries, aligned with keys
    vectors: np.ndarray       # float32 [n, dim], L2-normalised
    meta: dict

    def image_path(self, key: str, data_dir: Path = config.DATA_DIR) -> Path:
        return config.images_dir(data_dir) / key


class Store:
    def __init__(self, data_dir: Path = config.DATA_DIR):
        self.data_dir = Path(data_dir)
        self.emb_dir = config.embeddings_dir(self.data_dir)
        self.img_dir = config.images_dir(self.data_dir)
        self.meta_path = self.emb_dir / "meta.json"
        self.manifest_path = self.emb_dir / "manifest.jsonl"
        self.errors_path = self.emb_dir / "errors.jsonl"

    # ---------- meta ----------
    def exists(self) -> bool:
        return self.meta_path.exists()

    def read_meta(self) -> dict:
        return json.loads(self.meta_path.read_text())

    def write_meta(self, meta: dict) -> None:
        self.emb_dir.mkdir(parents=True, exist_ok=True)
        tmp = self.meta_path.with_suffix(".tmp")
        tmp.write_text(json.dumps(meta, indent=2))
        os.replace(tmp, self.meta_path)

    def init_or_check(self, model: str, pooling: str, dim: int, fmt: str) -> dict:
        want = {"model": model, "pooling": pooling, "dim": dim, "format": fmt}
        if self.exists():
            meta = self.read_meta()
            for k, v in want.items():
                if meta.get(k) != v:
                    raise SystemExit(
                        f"Existing index in {self.emb_dir} has {k}={meta.get(k)!r}, "
                        f"but {v!r} was requested. Use the same settings or a different --data folder."
                    )
            return meta
        meta = {**want, "sources": {}}
        self.write_meta(meta)
        return meta

    def source_prefix(self, meta: dict, root: Path) -> str:
        """Name under data/images for a source folder (stable across runs)."""
        root_s = str(root)
        for prefix, src in meta["sources"].items():
            if src == root_s:
                return prefix
        prefix = root.name or "root"
        if prefix in meta["sources"]:
            prefix = f"{prefix}-{hashlib.sha1(root_s.encode()).hexdigest()[:6]}"
        meta["sources"][prefix] = root_s
        self.write_meta(meta)
        return prefix

    # ---------- manifest ----------
    @staticmethod
    def _read_jsonl(path: Path) -> list[dict]:
        if not path.exists():
            return []
        out = []
        with path.open() as f:
            for line in f:
                line = line.strip()
                if not line:
                    continue
                try:
                    out.append(json.loads(line))
                except json.JSONDecodeError:
                    pass  # torn last line after a crash: ignore it
        return out

    def read_manifest(self) -> dict[str, dict]:
        """Latest entry per key."""
        return {e["key"]: e for e in self._read_jsonl(self.manifest_path)}

    def read_errors(self) -> dict[str, dict]:
        return {e["key"]: e for e in self._read_jsonl(self.errors_path)}

    def next_shard_id(self) -> int:
        ids = [e["shard"] for e in self._read_jsonl(self.manifest_path)]
        return max(ids) + 1 if ids else 0

    @staticmethod
    def _append_jsonl(path: Path, rows: list[dict]) -> None:
        with path.open("a") as f:
            for r in rows:
                f.write(json.dumps(r) + "\n")
            f.flush()
            os.fsync(f.fileno())

    def append_errors(self, rows: list[dict]) -> None:
        if rows:
            self._append_jsonl(self.errors_path, rows)

    # ---------- shards ----------
    def shard_path(self, shard_id: int, fmt: str) -> Path:
        return self.emb_dir / f"shard_{shard_id:05d}.{'npy' if fmt == 'npy' else 'pt'}"

    def write_shard(self, shard_id: int, fmt: str, vectors: np.ndarray) -> None:
        path = self.shard_path(shard_id, fmt)
        tmp = path.with_name(path.name + ".tmp")
        with tmp.open("wb") as f:
            if fmt == "npy":
                np.save(f, vectors.astype(np.float32))
            else:
                import torch
                torch.save(torch.from_numpy(vectors.astype(np.float32)), f)
            f.flush()
            os.fsync(f.fileno())
        os.replace(tmp, path)

    def read_shard(self, shard_id: int, fmt: str) -> np.ndarray:
        path = self.shard_path(shard_id, fmt)
        if fmt == "npy":
            return np.load(path)
        import torch
        return torch.load(path, weights_only=True).numpy()

    def commit(self, shard_id: int, fmt: str, vectors: np.ndarray, entries: list[dict]) -> None:
        """Write one shard + its manifest lines. Images must already be copied."""
        self.write_shard(shard_id, fmt, vectors)
        for row, e in enumerate(entries):
            e["shard"], e["row"] = shard_id, row
        self._append_jsonl(self.manifest_path, entries)

    # ---------- loading for search ----------
    def load_index(self) -> Index:
        if not self.exists():
            raise SystemExit(f"No index found in {self.emb_dir}. Run `imgsim index <folder>` first.")
        meta = self.read_meta()
        manifest = self.read_manifest()
        by_shard: dict[int, list[dict]] = {}
        for e in manifest.values():
            by_shard.setdefault(e["shard"], []).append(e)
        keys, entries, chunks = [], [], []
        for sid in sorted(by_shard):
            arr = self.read_shard(sid, meta["format"])
            es = sorted(by_shard[sid], key=lambda e: e["row"])
            chunks.append(arr[[e["row"] for e in es]])
            entries.extend(es)
            keys.extend(e["key"] for e in es)
        vectors = np.concatenate(chunks) if chunks else np.zeros((0, meta["dim"]), np.float32)
        return Index(keys=keys, entries=entries, vectors=vectors, meta=meta)

    def signature(self) -> tuple:
        """Changes whenever the index changes (for cache invalidation)."""
        st = self.manifest_path.stat() if self.manifest_path.exists() else None
        return (str(self.data_dir), st.st_mtime_ns if st else 0, st.st_size if st else 0)
