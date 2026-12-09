import json
import os
import struct

D = r"E:\VR竞赛\.pico\evidence\release-assets"
OUT = r"E:\VR竞赛\release-assets"


def png_size(p):
    with open(p, "rb") as f:
        h = f.read(24)
    if h[:8] != b"\x89PNG\r\n\x1a\n":
        return None
    return struct.unpack(">II", h[16:24])


def mp4_info(p):
    # 粗读 moov/mvhd 拿时长与尺寸
    with open(p, "rb") as f:
        data = f.read()
    w = h = None
    i = data.find(b"tkhd")
    if i > 0:
        # tkhd 末段含 width/height (16.16 fixed)
        seg = data[i:i + 100]
        for off in range(len(seg) - 8):
            pass
    i = data.find(b"avc1")
    if i > 0:
        seg = data[i:i + 40]
        try:
            h = struct.unpack(">H", seg[28:30])[0]
            w = struct.unpack(">H", seg[32:34])[0]
        except Exception:
            pass
    dur = None
    j = data.find(b"mvhd")
    if j > 0:
        ver = data[j + 4]
        if ver == 0:
            ts, dur = struct.unpack(">II", data[j + 16:j + 24])
        else:
            ts, dur = struct.unpack(">IQ", data[j + 24:j + 36])
        if ts:
            dur = dur / ts
    return w, h, dur


print("=== 实测 ===")
rows = []
for f in sorted(os.listdir(D)):
    p = os.path.join(D, f)
    sz = os.path.getsize(p)
    if f.endswith(".png"):
        s = png_size(p)
        rows.append((f, "%sx%s" % s if s else "?", sz, ""))
    elif f.endswith(".mp4"):
        w, h, dur = mp4_info(p)
        rows.append((f, "%sx%s" % (w, h), sz, "%.2fs" % dur if dur else "?"))

for f, dim, sz, dur in rows:
    print("%-34s %-12s %8.2fMB  %s" % (f, dim, sz / 1048576, dur))

print()
print("=== 规格校验 ===")
ok = True
for f, dim, sz, dur in rows:
    if f == "landscape.png" or f.startswith("detail-"):
        good = dim == "2560x1440" and sz <= 5 * 1024 * 1024
        print("%-34s %s  2560x1440且<=5MB: %s" % (f, dim, "OK" if good else "FAIL"))
        ok = ok and good
    if f.endswith(".mp4"):
        good = 0 < sz <= 500 * 1024 * 1024
        print("%-34s %s  MP4<=500MB: %s" % (f, dim, "OK" if good else "FAIL"))
        ok = ok and good
print("全部通过" if ok else "存在不合格项")
