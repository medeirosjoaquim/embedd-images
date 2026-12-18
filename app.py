"""Streamlit UI for imgsim: embed folders and search similar images.  Run with ./app.sh"""

import imgsim  # noqa: F401  (sets project-local cache dirs before torch/transformers)

import json
import os
import random
import signal
import subprocess
import sys
from pathlib import Path

import streamlit as st

from imgsim import config
from imgsim.store import Store

st.set_page_config(page_title="Image similarity", layout="wide")
store = Store(config.DATA_DIR)
LOG = config.DATA_DIR / "indexing.log"
PROGRESS = store.emb_dir / "progress.json"


# ---------------- background indexing job ----------------
@st.cache_resource
def jobs() -> dict:
    return {}  # shared across browser sessions: {"proc": Popen, "source": str}


def job_running() -> bool:
    p = jobs().get("proc")
    return p is not None and p.poll() is None


def start_job(folder: str) -> None:
    config.DATA_DIR.mkdir(parents=True, exist_ok=True)
    PROGRESS.unlink(missing_ok=True)
    env = {**os.environ, "TMPDIR": str(config.CACHE_DIR / "tmp"), "PYTHONUNBUFFERED": "1"}
    (config.CACHE_DIR / "tmp").mkdir(parents=True, exist_ok=True)
    log = LOG.open("w")
    proc = subprocess.Popen(
        [sys.executable, "-m", "imgsim", "index", folder, "--stop-with-parent"],
        cwd=config.PROJECT_DIR, stdout=log, stderr=subprocess.STDOUT, env=env,
        start_new_session=True,
    )
    jobs().update(proc=proc, source=folder)


def stop_job() -> None:
    p = jobs().get("proc")
    if p is not None and p.poll() is None:
        p.send_signal(signal.SIGINT)  # indexer saves progress on SIGINT


def pick_folder() -> None:
    """Open the native folder picker (runs on this machine) and put the result in the text box."""
    start = st.session_state.get("folder") or str(Path.home())
    try:
        r = subprocess.run(["zenity", "--file-selection", "--directory",
                            "--title=Choose a folder of images", f"--filename={start.rstrip('/')}/"],
                           capture_output=True, text=True)
        chosen = r.stdout.strip()
    except FileNotFoundError:  # no zenity: fall back to Tk's dialog in a separate process
        code = ("import tkinter as tk, tkinter.filedialog as fd, sys; r = tk.Tk(); r.withdraw(); "
                "r.attributes('-topmost', True); print(fd.askdirectory(initialdir=sys.argv[1]) or '')")
        chosen = subprocess.run([sys.executable, "-c", code, start],
                                capture_output=True, text=True).stdout.strip()
    if chosen:
        st.session_state["folder"] = chosen


def read_progress() -> dict | None:
    try:
        return json.loads(PROGRESS.read_text())
    except (OSError, json.JSONDecodeError):
        return None


def log_tail(n: int = 15) -> str:
    try:
        text = LOG.read_text(errors="replace")
    except OSError:
        return ""
    lines = [l.split("\r")[-1] for l in text.split("\n")]  # keep last tqdm refresh
    return "\n".join([l for l in lines if l.strip()][-n:])


@st.fragment(run_every=2)
def job_status():
    running = job_running()
    prog = read_progress()
    if not running and not prog:
        return
    if running:
        if prog and prog.get("total"):
            st.progress(prog["done"] / max(prog["total"], 1),
                        text=f"Embedding {prog['done']:,} / {prog['total']:,} images"
                             + (f" · {prog['errors']} unreadable" if prog["errors"] else ""))
        else:
            st.progress(0.0, text="Starting (scanning folder, loading model) ...")
        if st.button("⏹ Stop (progress is saved)"):
            stop_job()
    else:
        code = jobs().get("proc").returncode if jobs().get("proc") else None
        if prog and prog["status"] == "done":
            st.success(f"Done: {prog['total']:,} images from `{prog['source']}`")
        elif prog and prog["status"] == "stopped":
            st.warning(f"Stopped at {prog['done']:,} / {prog['total']:,}. Click Embed again to resume.")
        elif code not in (None, 0):
            st.error("Indexing failed, see log below.")
        if st.session_state.get("_was_running"):
            st.session_state["_was_running"] = False
            st.rerun()  # full rerun to show the new images
    st.session_state["_was_running"] = running
    with st.expander("Log"):
        st.code(log_tail() or "(empty)")


with st.sidebar:
    st.header("Add images")
    st.button("📂 Browse…", on_click=pick_folder, width="stretch")
    folder = st.text_input("Folder path", key="folder", placeholder="/home/you/Pictures",
                           help="All images in this folder (and subfolders) get embedded and copied "
                                "into data/images. Re-run any time: already done images are skipped.")
    if st.button("Embed folder", type="primary", disabled=job_running(), width="stretch"):
        path = Path(folder).expanduser()
        if not folder or not path.is_dir():
            st.error("That's not a folder.")
        else:
            start_job(str(path.resolve()))
            st.rerun()
    job_status()


# ---------------- search ----------------
if not store.exists() or not store.manifest_path.exists():
    st.title("Find similar images")
    st.info("👈 Paste a folder path in the sidebar and click **Embed folder** to get started.")
    st.stop()

from imgsim.model import Embedder, load_image  # noqa: E402  (heavy imports only when needed)
from imgsim.search import search  # noqa: E402


@st.cache_resource(show_spinner="Loading embeddings ...", max_entries=1)
def get_index(signature):
    return store.load_index()


@st.cache_resource(show_spinner="Loading DINOv2 ...")
def get_embedder(pooling):
    return Embedder(pooling=pooling)


index = get_index(store.signature())
by_key = {e["key"]: e for e in index.entries}

with st.sidebar:
    st.divider()
    st.header("Index")
    st.caption(f"{len(index.keys):,} images · dim {index.meta['dim']}")
    for prefix, src in index.meta["sources"].items():
        st.caption(f"📁 `{prefix}` ← `{src}`")
    st.divider()
    top_k = st.slider("Results", 4, 200, 24, step=4)
    min_score = st.slider("Min similarity", 0.0, 1.0, 0.0, step=0.01)
    cols_n = st.slider("Columns", 2, 8, 6)

st.title("Find similar images")

if "query_key" not in st.session_state:
    st.session_state.query_key = None

tab_up, tab_pick = st.tabs(["Upload an image", "Pick from index"])
with tab_up:
    upload = st.file_uploader("Query image", type=[e.lstrip(".") for e in config.IMAGE_EXTS])
with tab_pick:
    c1, c2 = st.columns([4, 1])
    flt = c1.text_input("Filter by path", "")
    if c2.button("🎲 Random", width="stretch"):
        st.session_state.query_key = random.choice(index.keys)
    matches = [k for k in index.keys if flt.lower() in k.lower()][:5000] if flt else []
    if matches:
        pick = st.selectbox(f"{len(matches)} matches", matches, index=None)
        if pick:
            st.session_state.query_key = pick

query_img = query_vec = exclude = None
if st.session_state.query_key in by_key:
    key = st.session_state.query_key
    p = store.img_dir / key
    query_img = load_image(p if p.exists() else by_key[key]["src"])
    query_vec = index.vectors[index.keys.index(key)]
    exclude = key
elif upload is not None:
    query_img = load_image(upload)
    query_vec = get_embedder(index.meta["pooling"]).embed_images([query_img])[0].numpy()

if query_vec is None:
    st.info("Upload an image, pick one from the index, or hit 🎲 Random.")
    st.stop()

qc1, qc2 = st.columns([1, 3])
qc1.image(query_img, caption=exclude or upload.name, width="stretch")
results = search(index, query_vec, top_k, min_score, exclude_key=exclude)
qc2.subheader(f"{len(results)} similar images")
if exclude:
    qc2.caption(f"Original: `{by_key[exclude]['src']}`")
    if qc2.button("✕ Clear (use upload instead)"):
        st.session_state.query_key = None
        st.rerun()

cols = st.columns(cols_n)
for n, (key, score) in enumerate(results):
    with cols[n % cols_n]:
        path = store.img_dir / key
        st.image(str(path if path.exists() else by_key[key]["src"]), width="stretch")
        st.caption(f"**{score:.3f}** · `{key}`")
        if st.button("Search this", key=f"q_{key}"):
            st.session_state.query_key = key
            st.rerun()
