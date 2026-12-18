#!/usr/bin/env bash
# The only command you need: ./app.sh   (first run sets up .venv; everything stays in this folder)
set -e
DIR="$(cd "$(dirname "$0")" && pwd)"
cd "$DIR"
export UV_CACHE_DIR="$DIR/.cache/uv" PIP_CACHE_DIR="$DIR/.cache/pip" TMPDIR="$DIR/.cache/tmp"
mkdir -p "$TMPDIR"
if ! .venv/bin/python -c "import torch, transformers, streamlit" 2>/dev/null; then
  echo "First run: installing dependencies into .venv ..."
  [ -x .venv/bin/python ] || python3 -m venv .venv
  if command -v uv >/dev/null; then uv pip install --python .venv/bin/python -r requirements.txt
  else .venv/bin/pip install -r requirements.txt; fi
fi
exec .venv/bin/streamlit run app.py "$@"
