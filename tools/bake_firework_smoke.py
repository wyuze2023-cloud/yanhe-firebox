"""Original turbulent density maps for the three drifting smoke layers."""
from pathlib import Path
import cv2
import numpy as np

out = Path(__file__).resolve().parents[1] / "app/src/main/assets/night"
rng = np.random.default_rng(1823)
y, x = np.mgrid[-1:1:256j, -1:1:256j].astype("f")


def noise(n):
    return cv2.resize(rng.standard_normal((n, n)).astype("f"), (256, 256),
                      interpolation=cv2.INTER_CUBIC)


for i in range(3):
    u = x + .12 * noise(5) + .034 * noise(12)
    v = y + .12 * noise(5) + .034 * noise(12)
    turbulence = sum(noise(4 << j) * .68**j for j in range(6))
    folds = cv2.remap(turbulence, (u+1)*128, (v+1)*128, cv2.INTER_LINEAR)
    r = np.sqrt(u*u + v*v)
    density = np.exp(-3*r*r) * (.22 + .78*np.exp(-.82*(folds-.4)**2))
    density += .19 * np.exp(-5*(x*x+y*y))
    density *= np.clip((1-x*x-y*y)*2, 0, 1)**2
    image = np.clip(255*density**.68, 0, 255).astype("uint8")
    (out / f"smoke_{i}.png").write_bytes(cv2.imencode(".png", image)[1].tobytes())
