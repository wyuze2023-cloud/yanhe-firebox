"""Stage the pinned llama.cpp Android release for an opt-in ARM64 APK."""
from pathlib import Path
import hashlib, tarfile, sys, urllib.request

base = Path(__file__).resolve().parents[1] / ".pico" / "qwen2b"
base.mkdir(exist_ok=True, parents=True)
cpu = "--cpu" in sys.argv
name = "llama-b13343-bin-android-arm64" + ("" if cpu else "-snapdragon") + ".tar.gz"
archive = base / name
sha = ("d6201cab2de6316a5192bec9cb86922491f0509faadc326a2feca3aeb477e474" if cpu else
       "25b9b908e1b63265225a6dc397f9936c05cabe7c97b816c467b7b9a96edd5641")
if not archive.exists():
    urllib.request.urlretrieve("https://github.com/ggml-org/llama.cpp/releases/download/b13343/"+name, archive)
with archive.open("rb") as f:
    if hashlib.file_digest(f, "sha256").hexdigest() != sha:
        raise ValueError("Unexpected archive checksum")
root = base / ("runtime-cpu" if cpu else "runtime")
libs = root / "jniLibs" / "arm64-v8a"
libs.mkdir(exist_ok=True,parents=True)
(root / "assets").mkdir(exist_ok=True)
with tarfile.open(archive) as z:
    for entry in z:
        file = Path(entry.name).name
        if file == "llama-completion":
            target = libs / "libdirector.so"
        elif file == "LICENSE":
            target = root / "assets" / "llama-LICENSE.txt"
        elif file.endswith(".so") and (file.startswith("libggml") or file in {
                "libllama.so","libllama-common.so","libllama-completion-impl.so","libc++_shared.so","libmtmd.so"}):
            target = libs / file
        else:
            continue
        target.write_bytes(z.extractfile(entry).read())
for name in ("LICENSE", "README.md"):
    source = base.parents[1] / "distribution" / "model" / name
    (root / "assets" / ("qwen-r3-" + name)).write_bytes(source.read_bytes())
print(sorted(p.name for p in libs.iterdir()))
