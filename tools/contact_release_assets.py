from PIL import Image, ImageDraw
import os

D = r"E:\VR竞赛\.pico\evidence\release-assets"
files = [
    "landscape.png",
    "icon-source.png",
    "detail-01-dual-window.png",
    "detail-02-program-editor.png",
    "detail-03-stage-0.png",
    "detail-04-stage-100.png",
    "detail-05-spatial-audio.png",
    "video-01-workflow-cover.png",
    "video-02-heart-depth-cover.png",
]

thumbs = []
for f in files:
    p = os.path.join(D, f)
    if not os.path.exists(p):
        print("missing", f)
        continue
    im = Image.open(p).convert("RGB")
    im.thumbnail((600, 600))
    thumbs.append((f, im))

W = 620
H = sum(t[1].size[1] + 26 for t in thumbs) + 20
sheet = Image.new("RGB", (W, H), (18, 18, 22))
d = ImageDraw.Draw(sheet)
y = 10
for f, im in thumbs:
    d.text((10, y), f, fill=(255, 255, 255))
    sheet.paste(im, (10, y + 14))
    y += im.size[1] + 26

out = r"E:\tmp\release-final-contact.jpg"
sheet.save(out, quality=88)
print("saved", out, sheet.size)
