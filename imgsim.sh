#!/usr/bin/env bash
# CLI wrapper: ./imgsim.sh index /path/to/images | search img.jpg | info
DIR="$(cd "$(dirname "$0")" && pwd)"
cd "$DIR" && exec "$DIR/.venv/bin/python" -m imgsim "$@"
