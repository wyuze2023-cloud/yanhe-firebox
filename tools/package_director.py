"""Build the independent R3 archive and the APK's ordered SHA-256 manifest."""
import hashlib
import shutil
import zipfile
from pathlib import Path

root = Path(__file__).resolve().parents[1]
base = root / ".pico/qwen2b"
model = base / "yanhe-r3.gguf"
dest = base / "yanhe-r3.zip"
expected = "adf6e3034736dfd2de31ff3bebc56208b028c0baba216f764a3a2530f21e0387"
with model.open("rb") as source:
    if hashlib.file_digest(source, "sha256").hexdigest() != expected:
        raise ValueError("Unexpected R3 weights")
# Freeze the original release metadata. Use Python 3.12 and the unmodified license files.
with zipfile.ZipFile(dest.with_suffix(".zip.tmp"), "w", zipfile.ZIP_DEFLATED, compresslevel=6) as out:
    for path, clock in ((model, (6, 48, 14)), (root / "distribution/model/LICENSE", (5, 35, 24)),
                        (root / "distribution/model/README.md", (20, 57, 32))):
        info = zipfile.ZipInfo(path.name, (2026, 12, 16, *clock))
        info.create_system = 0
        info.external_attr = 2176188416
        info.compress_type = zipfile.ZIP_DEFLATED
        with path.open("rb") as src, out.open(info, "w") as dst:
            shutil.copyfileobj(src, dst, 1024 * 1024)
tmp = dest.with_suffix(".zip.tmp")
with tmp.open("rb") as source:
    digest = hashlib.file_digest(source, "sha256").hexdigest()
print(dest.name, tmp.stat().st_size, digest)
if digest != "1396280961966da6d67f7b7411fe9ee2c929290a02c8fb5816304efdb9bfcddf":
    raise ValueError("Not the pinned RC4 zip. Check the input files and zlib version.")
tmp.replace(dest)
parts = base / "rc4-parts"
parts.mkdir(exist_ok=True)
manifest = root / "app/src/main/assets/director/parts.txt"
with dest.open("rb") as source:
    for entry in manifest.read_text().splitlines():
        sha, name = entry.split()
        block = source.read(64 * 1024 * 1024)
        if hashlib.sha256(block).hexdigest() != sha or Path(name).name != name:
            raise ValueError(name)
        (parts / name).write_bytes(block)
    if source.read(1):
        raise ValueError("Missing part hashes")
