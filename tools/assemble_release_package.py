import os
import shutil
from PIL import Image

SRC = r"E:\VR竞赛\.pico\evidence\release-assets"
OUT = r"E:\VR竞赛\release-assets"

if os.path.isdir(OUT):
    shutil.rmtree(OUT)
os.makedirs(OUT, exist_ok=True)

# 图标：源图 1120x1120 -> 规格 1024x1024
icon = Image.open(os.path.join(SRC, "icon-source.png")).convert("RGB")
icon = icon.resize((1024, 1024), Image.LANCZOS)
icon.save(os.path.join(OUT, "icon.png"))

copies = [
    ("landscape.png", "landscape.png"),
    ("detail-01-dual-window.png", "detail-01-dual-window.png"),
    ("detail-02-program-editor.png", "detail-02-program-editor.png"),
    ("detail-03-stage-0.png", "detail-03-stage-0.png"),
    ("detail-04-stage-100.png", "detail-04-stage-100.png"),
    ("detail-05-spatial-audio.png", "detail-05-spatial-audio.png"),
    ("video-01-workflow.mp4", "video-01-workflow.mp4"),
    ("video-01-workflow-cover.png", "video-01-workflow-cover.png"),
    ("video-02-heart-depth.mp4", "video-02-heart-depth.mp4"),
    ("video-02-heart-depth-cover.png", "video-02-heart-depth-cover.png"),
]
for s, d in copies:
    shutil.copy2(os.path.join(SRC, s), os.path.join(OUT, d))

print("=== 发布包 ===")
total = 0
for f in sorted(os.listdir(OUT)):
    p = os.path.join(OUT, f)
    sz = os.path.getsize(p)
    total += sz
    extra = ""
    if f.endswith(".png"):
        im = Image.open(p)
        extra = "%dx%d" % im.size
    print("%-34s %8.2fMB  %s" % (f, sz / 1048576, extra))
print("合计 %.2fMB" % (total / 1048576))
