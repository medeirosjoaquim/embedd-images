"""imgsim - DINOv2 image embeddings + similarity search.

  imgsim index /path/to/photos          embed (resumable; re-run to continue / pick up new files)
  imgsim search query.jpg -k 20         find similar images
  imgsim info                           index stats
"""

from . import config

import argparse
import os
from pathlib import Path


def main():
    ap = argparse.ArgumentParser(prog="imgsim", description=__doc__,
                                 formatter_class=argparse.RawDescriptionHelpFormatter)
    ap.add_argument("--data", type=Path, default=config.DATA_DIR,
                    help=f"data folder (default: {config.DATA_DIR})")
    sub = ap.add_subparsers(dest="cmd", required=True)

    p = sub.add_parser("index", help="embed all images in a folder (resumable)")
    p.add_argument("source", type=Path)
    p.add_argument("--format", choices=["npy", "pt"], default="npy",
                   help="shard file format (fixed once the index exists)")
    p.add_argument("--pooling", choices=["cls", "mean", "cls+mean"], default="cls")
    p.add_argument("--batch-size", type=int, default=64)
    p.add_argument("--shard-size", type=int, default=1024,
                   help="images per saved shard (= max work lost on a crash)")
    p.add_argument("--workers", type=int, default=min(8, os.cpu_count() or 1))
    p.add_argument("--no-copy", action="store_true", help="don't copy images into data/images")
    p.add_argument("--retry-errors", action="store_true", help="retry images that failed before")
    p.add_argument("--stop-with-parent", action="store_true",
                   help="save and exit if the launching process (e.g. the app) dies")

    p = sub.add_parser("search", help="find images similar to a query image")
    p.add_argument("query", type=Path)
    p.add_argument("-k", "--top-k", type=int, default=20)
    p.add_argument("--min-score", type=float, default=0.0, help="cosine similarity threshold")
    p.add_argument("--originals", action="store_true", help="print original paths instead of copies")

    sub.add_parser("info", help="show index stats")

    args = ap.parse_args()
    from .store import Store
    store = Store(args.data)

    if args.cmd == "index":
        from .indexer import build_index
        build_index(args.source, store, fmt=args.format, pooling=args.pooling,
                    batch_size=args.batch_size, shard_size=args.shard_size,
                    workers=args.workers, copy_images=not args.no_copy,
                    retry_errors=args.retry_errors,
                    stop_with_parent=args.stop_with_parent)

    elif args.cmd == "search":
        from .model import Embedder, load_image
        from .search import search
        index = store.load_index()
        emb = Embedder(pooling=index.meta["pooling"])
        q = emb.embed_images([load_image(args.query)])[0].numpy()
        by_key = {e["key"]: e for e in index.entries}
        for key, score in search(index, q, args.top_k, args.min_score):
            path = by_key[key]["src"] if args.originals else store.img_dir / key
            print(f"{score:.4f}  {path}")

    elif args.cmd == "info":
        if not store.exists():
            raise SystemExit(f"No index in {store.emb_dir}")
        meta = store.read_meta()
        n = len(store.read_manifest())
        print(f"data:     {store.data_dir}")
        print(f"model:    {meta['model']}  pooling={meta['pooling']}  dim={meta['dim']}  format={meta['format']}")
        print(f"images:   {n} embedded, {len(store.read_errors())} errors")
        for prefix, src in meta["sources"].items():
            print(f"source:   {prefix} <- {src}")


if __name__ == "__main__":
    main()
