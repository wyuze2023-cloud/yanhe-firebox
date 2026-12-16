"""Regrade the two CC0 8K originals used by bake_night_light.py. Never recompress a previous bake."""
import csv
import hashlib
from pathlib import Path

import cv2
import numpy as np
from PIL import Image

root = Path(__file__).resolve().parents[1]
source = root / ".pico/evidence/night-research/HD"
out = root / "app/src/main/assets/night"
manifest = out / "manifest.csv"
rotation = {"rogland_clear_night.jpg": .208, "satara_night_no_lamps.jpg": .27}


def grade(path, turn):
    with Image.open(path) as image:
        assert image.size == (8192, 4096)
        rgb = np.roll(np.array(image.convert("RGB")), 4096 - round(turn * 8192), axis=1)
    gray = cv2.cvtColor(rgb, cv2.COLOR_RGB2GRAY)
    smooth = cv2.GaussianBlur(np.pad(gray, ((0, 0), (10, 10)), mode="wrap"), (19, 19), 3)[:, 10:-10]
    for j in range(0, 4096, 256):
        sl = slice(j, j + 256)
        y = gray[sl].astype("f")
        stars = np.maximum(y - smooth[sl] - 14, 0) * np.clip((1830 - np.arange(j, j+256)[:, None]) / 300, 0, 1)
        # Lift mid-shadows on the original exposure. Keep black, the star cores and
        # highlights, with no extra render pass or change to burst reflections.
        moon = 19 * (1 - np.exp(-y / 33)) * np.exp(-(y / 160)**3)
        lum = .158 * y + .32 * stars + moon
        rgb[sl] = np.clip(lum[:, :, None] * [.76, .98, 1.35] +
                          .095 * (rgb[sl] - y[:, :, None]) + [0, 1, 3], 0, 255)
    return Image.fromarray(rgb)


if __name__ == "__main__":
    with manifest.open(encoding="utf-8-sig", newline="") as stream:
        header, *rows = csv.reader(stream)
    for row in rows:
        src = source / row[1]
        assert hashlib.md5(src.read_bytes()).hexdigest() == row[6]
    for row in rows:
        dest = out / row[1]
        grade(source / row[1], rotation[row[1]]).save(dest, quality=97, subsampling=0)
        with Image.open(dest) as result:
            light = np.asarray(result.convert("L"))
        stats = np.percentile(light[:2048], [50, 95, 99, 99.9])
        print(row[1], stats, "ground", np.median(light[2100:2770]))
        assert 23 <= stats[0] <= 30 and stats[1] < 42 and stats[2] < 55 and stats[3] < 80
        row[7:] = [hashlib.sha256(dest.read_bytes()).hexdigest(), *stats]
    with manifest.open("w", encoding="utf-8-sig", newline="") as stream:
        csv.writer(stream, lineterminator="\n").writerows([header, *rows])
