# embedd-images

Find visually similar images with [DINOv2](https://huggingface.co/facebook/dinov2-small).
Point it at a folder, it embeds every image (resumable), then search by example in a Streamlit app.

## Usage

```bash
./app.sh
```

Open http://localhost:8501, then:

1. **📂 Browse…** (or paste a path) → **Embed folder**. Progress shows live; **Stop** saves progress, clicking Embed again resumes.
   Re-running later only embeds new or changed files.
2. Search: upload an image, pick one from the index, or hit 🎲 Random. Click **Search this** on any result to keep exploring.

The first run creates `.venv/` and installs the dependencies (PyTorch with CUDA, about 6 GB).

## How it works

- **Model**: `facebook/dinov2-small`. Each image becomes the normalized CLS token (384 dims), run in fp16 on GPU when available.
- **Storage** (`data/`, git-ignored):
  - `embeddings/meta.json`: model, pooling, dimension, format, source folders
  - `embeddings/manifest.jsonl`: one line per image (path, size, mtime, shard, row); the last line for a path wins
  - `embeddings/shard_00000.npy` (or `.pt`): float32 `[n, 384]`
  - `images/<folder>/<relative path>`: copies of the embedded images
- **Resumable**: each shard is written atomically, then its images are copied, then its manifest lines are appended and fsynced. Anything not in the manifest is redone.
- **Skip rules**: an image is skipped when its path, size and mtime match an existing entry. Unreadable files are logged in `errors.jsonl` and skipped while unchanged.
- **Self-contained**: the venv, model weights, pip/uv cache and temp files all stay in this folder (`.cache/`).
- **Clean shutdown**: stopping the app also stops a running embedding job (it saves first), so GPU memory is freed.

## CLI (optional)

```bash
./imgsim.sh index /path/to/photos [--format npy|pt] [--pooling cls|mean|cls+mean]
./imgsim.sh search query.jpg -k 20
./imgsim.sh info
```

## Mobile apps: iPhone and Android (Kotlin Multiplatform)

`mobile/` is the same app for **iOS and Android** from one Kotlin codebase:

| | Shared Kotlin (`mobile/shared/src/commonMain`) | iOS | Android |
|---|---|---|---|
| UI (Index / Search / Groups) | Compose Multiplatform | | |
| Embedding store, resume, search, grouping | ✔ (same files as the Swift app) | | |
| Model | | Core ML (Neural Engine) | ONNX Runtime (XNNPACK) |
| Photos | | PhotoKit | MediaStore |
| Background embedding | | BGProcessingTask | WorkManager (while charging) |
| Share a photo → similar ones | | Share extension (Swift) | Share target ("Find similar") |

GitHub Actions (`.github/workflows/mobile.yml`) exports the model (ONNX and Core ML, both checked against
PyTorch), runs the shared tests and builds both apps:

```bash
./ios/install.sh --kmp     # iPhone: KMP build (replaces the Swift app, keeps your embeddings)
gh run download -n ImgSim-apk -D mobile/build   # Android: the APK, sideload it on the phone
```

Building locally (Android APK and tests only; iOS needs the macOS runner):

```bash
./mobile/gradle.sh :shared:testAndroidHostTest :androidApp:assembleDebug
```

`gradle.sh` keeps Gradle, the Android SDK, Kotlin/Native and JVM temp files in `.cache/`.

The Swift app in `ios/` stays until the KMP iPhone app matches it.

## iPhone app (on-device, no Mac needed)

`ios/` contains **ImgSim**, a SwiftUI app that embeds your whole photo library on the iPhone
(DINOv2-small via Core ML on the Neural Engine) and groups similar photos: near-duplicates, bursts, same scene.

- GitHub Actions (`.github/workflows/ios.yml`, free macOS runner) converts the model, checks the Core ML output
  against PyTorch, generates the Xcode project with XcodeGen and builds an **unsigned** `.ipa`.
- `ios/install.sh` downloads the latest build and opens [iloader](https://github.com/nab138/iloader), which signs it
  with **your Apple ID** (free account works) and installs it over USB from Linux: sign in, then "Import IPA".

```bash
# iPhone plugged in, unlocked, "Trust This Computer" accepted
./ios/install.sh
```

First time only, on the iPhone: Settings → Privacy & Security → **Developer Mode** → On, then
Settings → General → VPN & Device Management → your Apple ID → **Trust**.
With a free Apple ID the app expires after 7 days; run `./ios/install.sh` again to refresh it (your embeddings are kept).

In the app:
- **Index** tab: embed photos. Progress is saved per batch; pause or quit any time. If you leave the app,
  iOS continues the work later while the phone is charging.
- **Search** tab: pick any photo from your library and see the most similar ones, with scores.
- **Share sheet**: in the Photos app, open a photo, tap Share, then **Find Similar** (ImgSim). Similar photos open right there.
- **Groups** tab: adjust the similarity threshold and an optional "taken within" time window.
  Open a group to see its photos, select some to delete, or tap a photo, then **Find similar photos**.
- Live logs on Linux: `idevicesyslog -p ImgSim`

Convert the model locally (Linux works; `--validate` needs macOS):
```bash
uv venv .venv-export && uv pip install --python .venv-export/bin/python -r scripts/requirements-export.txt
.venv-export/bin/python scripts/export_coreml.py --out ios/Models/DINOv2Small.mlpackage
```
