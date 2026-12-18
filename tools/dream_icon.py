"""Render the firework and its reflection. No reference imagery enters the artwork."""
import io
from math import cos, sin, pi
from pathlib import Path

import cv2 as cv
import numpy as np
from PIL import Image, ImageCms

ROOT = Path(__file__).resolve().parents[1]
OUT = ROOT / 'release-assets/competition'
LAYERS = OUT / 'app-icon'
S = 4


def field(t, stops):
    return np.stack([np.interp(t, np.linspace(0, 1, len(c)), c)
                     for c in zip(*stops)], axis=-1).astype('uint8')


def ribbon(mask, a, b, c, r1, r2):
    """Quadratic spine, with tapered circular cross sections and round ends."""
    for t in np.linspace(0, 1, 500):
        p = (1-t)**2*a + 2*t*(1-t)*b + t*t*c
        cv.circle(mask, tuple(np.rint(S*p).astype(int)), round(S*(r1+(r2-r1)*t)), 255, -1)


def render():
    LAYERS.mkdir(exist_ok=True)
    profile = ROOT / ('.agents/skills/pico-spatial-app-designer/design/design-reference/'
                      'app-icon/references/color-reference.png')
    if not profile.exists():
        profile = LAYERS / 'icon_bg.png'
    p3 = Image.open(profile).info['icc_profile']
    srgb = ImageCms.ImageCmsProfile(ImageCms.createProfile('sRGB'))
    transform = ImageCms.buildTransform(srgb, ImageCms.ImageCmsProfile(io.BytesIO(p3)), 'RGB', 'RGB')
    y, x = np.ogrid[:1024, :1024]
    sky = field((y+.44*x)/1474, [(20, 11, 63), (24, 28, 84), (0, 97, 117)])
    center = np.array([512, 458])
    fg = Image.new('RGBA', (1024, 1024))
    mask = np.zeros((1024*S, 1024*S), np.uint8)

    def paint(colors, axis):
        alpha = Image.fromarray(cv.resize(mask, (1024, 1024), interpolation=cv.INTER_AREA))
        rgb = field(axis, colors)
        # A slim transmitted edge on the inside of each cut-glass shape.
        dist = cv.distanceTransform((np.array(alpha) > 127).astype('uint8'), cv.DIST_L2, 5)
        light = np.exp(-dist/3.8) * .40
        rgb = rgb + (255-rgb)*light[:, :, None]
        layer = Image.fromarray(rgb.astype('uint8'))
        layer.putalpha(alpha)
        fg.alpha_composite(layer)
        mask.fill(0)

    for group in range(2):
        for j in range(-5, 6):
            if j % 2 != group:
                continue
            angle = j*pi/6
            u = np.array([sin(angle), -cos(angle)])

            length = 293 if group == 0 else 221
            start = center + 109*u
            end = center + length*u + [0, 21]
            ribbon(mask, start, center+193*u+[0, -21], end, 8, 32 if not group else 24)
            if group and abs(j) < 5:
                cv.circle(mask, tuple(np.rint(S*(center+327*u+[0, 22])).astype(int)), 25*S, 255, -1)
        radial = np.hypot(x-512, y-458)
        paint([(255, 245, 166), (255, 176, 59), (255, 92, 63)] if not group else
              [(255, 211, 166), (255, 123, 128), (255, 55, 108)], (radial-110)/212)

    # Four concave arcs joined by circular fillets.
    a = np.linspace(0, 2*pi, 640)
    points = center + 79*np.stack((np.cos(a)**3, np.sin(a)**3), axis=1)
    cv.fillPoly(mask, [np.rint(S*points).astype('int32')], 255)
    cv.polylines(mask, [np.rint(S*points).astype('int32')], True, 255, 22*S)
    ribbon(mask, center+[0,119], center+[-4,201], center+[0,245], 8, 22)
    paint([(255, 254, 218), (255, 211, 93)], (y+0*x-380)/330)

    for k, (y0, spread) in enumerate([(715, 255), (802, 140)]):
        ribbon(mask, np.array([512-spread, y0]), np.array([505, y0+103-48*k]),
               np.array([512+spread, y0]), 14, 14)
        for side in [-1, 1]:
            ribbon(mask, np.array([512+spread*side, y0]),
                   np.array([512+spread*side/2, y0+51-24*k]),
                   np.array([512, y0+51-24*k]), 13, 23-5*k)
    paint([(78, 181, 255), (117, 255, 238), (47, 174, 255)], (x+0*y-240)/540)
    bg = Image.fromarray(sky)
    promo = bg.copy()
    promo.paste(fg, mask=fg.getchannel('A'))
    promo.save(OUT/'icon.png', icc_profile=srgb.tobytes())
    t = (np.arange(1024*S)+.5)/S - 512
    mask[:] = (t[:, None]**2+t**2 <= 512**2)*255
    bg.putalpha(Image.fromarray(cv.resize(mask, (1024, 1024), interpolation=cv.INTER_AREA)))
    layers = []
    for name, layer in [('icon_bg', bg), ('icon_fg2', fg)]:
        plane = ImageCms.applyTransform(layer.convert('RGB'), transform)
        plane.putalpha(layer.getchannel('A'))
        plane.save(LAYERS/(name+'.png'), icc_profile=p3)
        layers.append(plane)
    Image.alpha_composite(*layers).save(LAYERS/'icon_preview.png', icc_profile=p3)


if __name__ == '__main__':
    render()
