from . import config  # noqa: F401

import json
import os
import shutil
import signal
import time
from pathlib import Path

import numpy as np
import torch
from torch.utils.data import DataLoader, Dataset
from tqdm import tqdm

from .config import IMAGE_EXTS, MODEL_ID
from .model import Embedder, load_image
from .store import Store


def scan(root: Path) -> list[Path]:
    return sorted(
        p for p in root.rglob("*")
        if p.is_file() and p.suffix.lower() in IMAGE_EXTS and not p.name.startswith(".")
    )


class _ImageDataset(Dataset):
    def __init__(self, items: list[dict], processor):
        self.items = items
        self.processor = processor

    def __len__(self):
        return len(self.items)

    def __getitem__(self, i):
        try:
            img = load_image(self.items[i]["src"])
            px = self.processor(images=img, return_tensors="pt")["pixel_values"][0]
            return i, px, None
        except Exception as e:  # corrupt / unreadable image
            return i, None, f"{type(e).__name__}: {e}"


def _worker_init(_):
    signal.signal(signal.SIGINT, signal.SIG_IGN)  # only the main process handles Ctrl-C / Stop


def _collate(batch):
    ok = [(i, px) for i, px, err in batch if err is None]
    bad = [(i, err) for i, _, err in batch if err is not None]
    idx = [i for i, _ in ok]
    pixels = torch.stack([px for _, px in ok]) if ok else None
    return idx, pixels, bad


def build_index(
    source: Path,
    store: Store,
    fmt: str = "npy",
    pooling: str = "cls",
    batch_size: int = 64,
    shard_size: int = 1024,
    workers: int = 8,
    copy_images: bool = True,
    retry_errors: bool = False,
    stop_with_parent: bool = False,
) -> None:
    source = source.expanduser().resolve()
    if not source.is_dir():
        raise SystemExit(f"Not a directory: {source}")

    print(f"Scanning {source} ...")
    files = scan(source)
    print(f"Found {len(files)} images.")

    embedder = Embedder(pooling=pooling)
    meta = store.init_or_check(MODEL_ID, pooling, embedder.dim, fmt)
    prefix = store.source_prefix(meta, source)

    done = store.read_manifest()
    errors = {} if retry_errors else store.read_errors()
    todo = []
    for p in files:
        st = p.stat()
        key = f"{prefix}/{p.relative_to(source).as_posix()}"
        sig = {"size": st.st_size, "mtime_ns": st.st_mtime_ns}
        prev = done.get(key) or errors.get(key)
        if prev and prev["size"] == sig["size"] and prev["mtime_ns"] == sig["mtime_ns"]:
            continue
        todo.append({"key": key, "src": str(p), **sig})

    progress_path = store.emb_dir / "progress.json"

    def progress(status, ok=0, err=0):
        state = {"status": status, "source": str(source), "total": len(files),
                 "done": skipped + ok + err, "ok": ok, "errors": err,
                 "pid": os.getpid(), "time": time.time()}
        tmp = progress_path.with_suffix(".tmp")
        tmp.write_text(json.dumps(state))
        os.replace(tmp, progress_path)

    skipped = len(files) - len(todo)
    print(f"{skipped} already done, {len(todo)} to embed "
          f"-> {store.emb_dir} ({fmt}, pooling={pooling}, device={embedder.device})")
    if not todo:
        progress("done")
        return
    progress("running")

    loader = DataLoader(
        _ImageDataset(todo, embedder.processor),
        batch_size=batch_size,
        num_workers=workers,
        collate_fn=_collate,
        worker_init_fn=_worker_init,
        pin_memory=embedder.device == "cuda",
        persistent_workers=False,
    )

    shard_id = store.next_shard_id()
    buf_vecs: list[np.ndarray] = []
    buf_entries: list[dict] = []
    n_ok = n_err = 0

    def flush():
        nonlocal shard_id, buf_vecs, buf_entries
        if not buf_entries:
            return
        if copy_images:
            for e in buf_entries:
                dst = store.img_dir / e["key"]
                dst.parent.mkdir(parents=True, exist_ok=True)
                shutil.copy2(e["src"], dst)
        store.commit(shard_id, fmt, np.concatenate(buf_vecs), buf_entries)
        shard_id += 1
        buf_vecs, buf_entries = [], []

    t0 = time.time()
    bar = tqdm(total=len(todo), unit="img")
    try:
        parent = os.getppid()
        for idx, pixels, bad in loader:
            if stop_with_parent and os.getppid() != parent:
                raise KeyboardInterrupt  # the app server is gone: save progress and exit
            if bad:
                store.append_errors([{**todo[i], "error": err} for i, err in bad])
                for i, err in bad:
                    tqdm.write(f"  skip {todo[i]['src']}: {err}")
                n_err += len(bad)
            if pixels is not None:
                buf_vecs.append(embedder.embed_pixels(pixels).numpy())
                buf_entries.extend(dict(todo[i]) for i in idx)
                n_ok += len(idx)
            if len(buf_entries) >= shard_size:
                flush()
            bar.update(len(idx) + len(bad))
            progress("running", n_ok, n_err)
        flush()
    except KeyboardInterrupt:
        bar.close()
        print("\nInterrupted: saving progress ...")
        flush()
        print(f"Saved. Re-run the same command to resume ({n_ok} embedded this run).")
        progress("stopped", n_ok, n_err)
        raise SystemExit(130)
    bar.close()
    progress("done", n_ok, n_err)
    dt = time.time() - t0
    print(f"Done: {n_ok} embedded, {n_err} failed in {dt:.1f}s ({n_ok / max(dt, 1e-9):.1f} img/s).")
