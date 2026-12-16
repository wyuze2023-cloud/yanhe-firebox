"""Bake directional bounce masks from the two original 8K Poly Haven CC0 panoramas."""
from pathlib import Path
import cv2
import numpy as np

root = Path(__file__).resolve().parents[1]
source = root / ".pico/evidence/night-research/HD"
out = root / "app/src/main/assets/night"
# Same rotation as the night panoramas. Crop follows the dome mesh grid.
v, u = np.ogrid[0:1024, 0:2048]
yaw = (u - 1024) * 90 / 1024
pitch = (384 - v) * 90 / 1024
for name, rotation in [('rogland_clear_night', .208), ('satara_night_no_lamps', .27)]:
    original = cv2.imdecode(np.frombuffer((source / (name + '.jpg')).read_bytes(), np.uint8), 0)
    assert original.shape == (4096, 8192)
    crop = np.roll(original, 4096-round(rotation*8192), axis=1)[1280:3328, 2048:6144]
    y = cv2.resize(crop, (2048, 1024), interpolation=cv2.INTER_AREA).astype('f')
    mean = cv2.GaussianBlur(y, (0, 0), 6)
    # Skyline samples every 64 pixels on the 1024-wide reference crop.
    # Feather into the surface, excluding sky noise and stars from the response.
    if name == "rogland_clear_night":
        heights = [92,124,165,162,178,165,154,139,162,167,162,176,183,170,174,179,185]
        width = 12
    else:
        heights = [82,76,58,86,176,155,145,110,104,112,75,78,118,170,157,176,139]
        width = 32
    skyline = np.interp(u / 2, np.arange(17)*64, heights)
    terrain = np.clip((v/2-skyline)/width,0,1)
    terrain = terrain*terrain*(3-2*terrain)
    detail = np.clip((y*1.25-mean*.25)/70, 0, 1)**.85
    edge = np.clip((88-abs(yaw))/18, 0, 1)
    for side, center in [('Left',-21), ('Center',0), ('Right',21)]:
        d = yaw-center
        ground = np.exp(-.5*((d/32)**2+((pitch+7)/21)**2))
        haze = np.exp(-.5*((d/24)**2+((pitch-9)/10)**2))
        mask = (ground*terrain*(.12+.88*detail)+.065*haze)*edge
        mask *= np.clip((32-pitch)/8,0,1)*np.clip((pitch+55)/12,0,1)
        path = out / f'{name}_{side}.jpg'
        path.write_bytes(cv2.imencode('.jpg', np.clip(mask*240,0,255).astype('uint8'), [cv2.IMWRITE_JPEG_QUALITY,92])[1].tobytes())
        print(path.name, path.stat().st_size)
