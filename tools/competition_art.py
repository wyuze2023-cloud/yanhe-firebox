"""Original competition artwork. Python 3.12, Pillow, NumPy, OpenCV, Windows fonts."""
from pathlib import Path
from math import pi, sin, cos
import random
import cv2 as cv
import numpy as np
from PIL import Image, ImageFont, ImageDraw, ImageCms

ROOT = Path(__file__).resolve().parents[1]
DEST = ROOT / 'release-assets/competition'
DEST.mkdir(exist_ok=True, parents=True)
FONT = Path('C:/Windows/Fonts')
RGB = ImageCms.ImageCmsProfile(ImageCms.createProfile("sRGB")).tobytes()


def coords(points):
    return np.rint(points).astype(np.int32)


def gradient(t, stops):
    v, rgb = zip(*stops)
    return np.stack([np.interp(t, v, channel) for channel in zip(*rgb)], -1).astype('f')


def blur(layer, sigma):
    if sigma <= 5:
        return cv.GaussianBlur(layer, (0, 0), sigma)
    step = int(sigma / 3)
    small = cv.resize(layer, None, fx=1/step, fy=1/step, interpolation=cv.INTER_AREA)
    return cv.resize(cv.GaussianBlur(small, (0, 0), sigma / step), layer.shape[1::-1],
                     interpolation=cv.INTER_LINEAR)


def glow(layer, x, y, sx, sy, rgb):
    h, w = layer.shape[:2]
    l, t = max(0, int(x - 4*sx)), max(0, int(y - 4*sy))
    r, b = min(w, int(x + 4*sx + 1)), min(h, int(y + 4*sy + 1))
    if l >= r or t >= b:
        return
    a = np.exp(-.5 * ((np.arange(l, r) - x)/sx)**2)
    v = np.exp(-.5 * ((np.arange(t, b) - y)/sy)**2)
    layer[t:b, l:r] += (v[:, None] * a)[..., None] * np.array(rgb)


def line(img, points, col, width=1):
    cv.polylines(img, [coords(points)], False, tuple(map(float, col)), width, cv.LINE_AA)


def ridge(w, center, amplitude, seed):
    rng = np.random.default_rng(seed)
    x = np.arange(w)
    return center + sum(amplitude*(.53**i) * np.interp(x, np.linspace(0, w, 6*2**i),
                         rng.uniform(-1, 1, 6*2**i)) for i in range(9))


def text(img, string, font, size, x, y, color, gap=0, align='left'):
    face = ImageFont.truetype(str(FONT / font), size)
    painter = ImageDraw.Draw(img)
    width = sum(face.getlength(char) for char in string) + (len(string)-1)*gap
    if align == 'center':
        x -= width/2
    for char in string:
        painter.text((x,y), char, fill=color, font=face, anchor='lm')
        x += face.getlength(char)+gap


GOLD = (255, 172, 73)
RED = (255, 53, 73)
ICE = (58, 205, 255)
CREAM = (255, 243, 208)


def bloom(f, x, y, r, colors, seed, willow=False):
    """Successive rings of bright heads, fine trails and falling cinders."""
    rnd = random.Random(seed)
    for i, (size, n) in enumerate([(1, 94), (.88, 78), (.72, 104), (.53, 74), (.38, 58), (.22, 36)]):
        for j in range(n):
            a = 2*pi*(j+rnd.uniform(-.27, .27))/n + i*.12
            length = r*size*rnd.uniform(.925, 1.065)
            dx, dy = cos(a)*length, sin(a)*length
            fall = length*rnd.uniform(.13, .22)*(2.75 if willow else 1)
            c = np.array(colors[i % len(colors)], 'f')
            intensity = rnd.uniform(.6, 1.55)
            start = rnd.uniform(.16, .57) if i < 2 else rnd.uniform(.49, .94)
            if willow:
                start *= .42
            bend = rnd.uniform(-.028, .028)*length
            last = None
            for k in range(34):
                t = start+(1-start)*k/33
                d = 1-(1-t)**1.46
                p = (round(x+dx*d+bend*t*t), round(y+dy*d+fall*t*t))
                if last and rnd.random() < (.72 if i in (1, 3) else .96):
                    lum = intensity*(.18+.94*(k/33)**1.7)*rnd.uniform(.55, 1.2)
                    cv.line(f, last, p, tuple(map(float, c*lum)), 2 if i == 0 and k > 25 and r > 360 else 1)
                if rnd.random() < .57:
                    q = (p[0]+round(rnd.gauss(0, 3)), p[1]+round(rnd.gauss(0, 3)))
                    cv.circle(f, q, int(rnd.random() < .17), tuple(map(float, c*rnd.uniform(.3, 1.9))))
                last = p
            cv.circle(f, last, 2 if r > 370 and i < 3 else 1, tuple(map(float, c*1.55+32)))
            if j % 8 == 0:
                glow(f, *last, 4, 4, c*.46)
    for i in range(30):
        angle = i*2*pi/30
        z = r*rnd.uniform(.06, .165)
        line(f, [(x, y), (x+cos(angle)*z, y+sin(angle)*z)], GOLD if i%2 else CREAM)
    glow(f, x, y, r*.04, r*.04, np.array(colors[0])*.29)
    glow(f, x, y, r*.012, r*.012, (450, 407, 284))


def lake_scene(square):
    w, h = (2048, 2048) if square else (2560, 1440)
    hx, hy, r, horizon = (1115, 1050, 576, 1655) if square else (1740, 548, 510, 1110)
    rng = np.random.default_rng(823)
    rnd = random.Random(813)
    x, y = np.arange(w), np.arange(h)[:, None]
    sky = gradient(y/horizon+0*x, [(0, (5, 9, 33)), (.51, (16, 28, 65)),
                                     (.78, (27, 72, 104)), (1, (251, 128, 95))])
    glow(sky, hx, hy, r*.85, r*.7, (45, 5, 18))
    # Distributed ridges of airborne coloured haze.
    mist = sum(cv.resize(rng.normal(0, 1, (s, s)).astype('f'), (w, h),
                         interpolation=cv.INTER_CUBIC) * (8/s)**.72 for s in (8, 16, 32, 64, 128, 256))
    sky += mist[:, :, None]*np.array([3, 3, 4])
    for i in range(2450):
        a, b = rnd.randrange(w), rnd.randrange(horizon)
        c = rnd.choice([CREAM, ICE, GOLD])
        cv.circle(sky, (a, b), int(i % 11 == 0), tuple(float(k)*rnd.uniform(.23, .85) for k in c))
        if i % 130 == 0:
            glow(sky, a, b, 7, 7, np.array(c)*.31)
            line(sky, [(a-4, b), (a+4, b)], c)
            line(sky, [(a, b-7), (a, b+7)], c)
    f = np.zeros_like(sky)
    side = 610 if square else 490
    events = [(hx-side, hy+310, r*.54, [ICE, (100, 125, 255), CREAM], True),
              (hx+side, hy+243, r*.59, [RED, (255, 116, 145), GOLD], True),
              (hx, hy, r, [GOLD, RED, (255, 125, 74), (255, 220, 134), RED, CREAM], False)]
    for i, (cx, cy, radius, colors, willow) in enumerate(events):
        glow(sky, cx, cy+radius*.3, radius*.6, radius*.58, np.array(colors[0])*.24)
        for j in range(700):
            t = rnd.random()
            px = cx+int((1-t)**2*17+rnd.gauss(0, 2+5*t))
            py = round(cy+(horizon-cy)*t)
            cv.circle(f, (px, py), int(j % 11 == 0), tuple(map(float, np.array(colors[0])*rnd.random())))
        sparks = np.zeros_like(f)
        bloom(sparks, cx, cy, radius, colors, i+222, willow)
        f += sparks*(.58 if willow else 1)
    for sigma, gain in [(1.5, .90), (5, .95), (15, 1.07), (42, .70)]:
        sky += blur(f, sigma)*gain
    sky += f
    # Roll off highlights without neutralising the coloured cores.
    peak = sky.max(axis=2, keepdims=True)
    excess = np.maximum(peak-158, 0)
    sky *= (158+97*(1-np.exp(-excess/114))) / (158+excess)

    # Successively darker shores with warm windows and slender pine silhouettes.
    for i, color in enumerate([(87, 69, 104), (45, 56, 93), (21, 42, 70), (9, 24, 48)]):
        ys = ridge(w, horizon-128+i*42, 96-i*16, 999+i)
        ys -= (abs(x-hx)/w)**1.55 * (340+i*39)
        ys = np.minimum(ys, horizon-4)
        contour = np.column_stack([x, ys])
        cv.fillPoly(sky, [coords([*contour, (w, horizon), (0, horizon)])], color)
        for _ in range(950):
            xx = rnd.randrange(w)
            yy = round(ys[xx])
            k = rnd.randrange(2, 6+4*i)
            cv.fillPoly(sky, [coords([(xx-k*.26, yy+3), (xx, yy-k), (xx+k*.26, yy+3)])], color)
        glow(sky, hx, horizon, w*.27, 56, (42, 19, 12))
    for _ in range(580):
        xx = round(rnd.choice([.23, .42, .68, .93])*w+rnd.gauss(0, 95))
        yy = horizon-rnd.randint(2, 13)
        cv.circle(sky, (xx, yy), rnd.randint(0, 1), rnd.choice([CREAM, GOLD, (204, 98, 53)]))
        glow(sky, xx, yy, 4, 3, (85, 34, 8))
    depth = h-horizon
    z = np.arange(depth)[:, None]/depth
    wave = cv.resize(rng.normal(size=(depth, 42)), (w, depth), interpolation=cv.INTER_CUBIC)
    reflect = cv.remap(sky, (x+wave*(5+z*28)).astype('f'),
                       (horizon-2-z*(horizon-hy)*1.45 + wave*(4+z*29)).astype('f'),
                       cv.INTER_LINEAR, borderMode=cv.BORDER_REFLECT)
    water = sky[horizon:]
    water[:] = (6, 20, 42) + reflect*(.64-.38*z[:, :, None])
    for _ in range(5200):
        t = rnd.random()
        xx = rnd.randrange(w)
        yy = round(t*depth)
        length = int(1+rnd.random()*(10+56*t))
        line(water, [(xx, yy), (xx+length, yy)], rnd.choice([(7, 22, 38), (14, 37, 62), (36, 66, 89)]))
    for cx, _, _, cols, _ in events:
        glow(water, cx, 0, 108, depth*.79, np.array(cols[0])*.28)
        for _ in range(570):
            t = rnd.random()
            xx, yy = round(cx+rnd.gauss(0, 14+78*t)), round(t*depth)
            line(water, [(xx, yy), (xx+rnd.randint(2, 32), yy)],
                 np.array(rnd.choice(cols))*rnd.uniform(.24, 1.18)*(1-.46*t))
    return sky

def skiff(scene, square):
    """Small paper lanterns and a distant spectator give the lake a human scale."""
    h, w = scene.shape[:2]
    x, y = (699, 1875) if square else (917, 1280)
    dark = (5, 11, 26)

    def shape(points, c=dark):
        cv.fillPoly(scene, [coords(points)+[x, y]], c)

    def lit(points, c, size=1):
        line(scene, coords(points)+[x, y], c, size)

    glow(scene, x, y, 181, 29, (6, 17, 24))
    for k in range(19):
        lit([(-119+3*k, 3+2*k), (110-4*k, 3+2*k)], (5, 14, 32), 1+(k % 4 == 0))
    shape([(-155, -39), (-107, -26), (44, -24), (117, -31), (162, -51),
           (137, -23), (99, -3), (71, 0), (-109, 0), (-133, -14)])
    lit([(-151, -38), (-107, -26), (44, -24), (117, -31), (160, -50)], (216, 134, 75), 2)
    # A standing figure with a scarf catching the wind.
    shape([(-10, -22), (-7, -66), (3, -99), (22, -96), (28, -64),
           (36, -23), (17, -23), (10, -46), (6, -23)])
    shape([(12, -99), (28, -86), (39, -89), (53, -106), (57, -102),
           (43, -82), (29, -76), (18, -80)])
    cv.circle(scene, (x+15, y-109), 12, dark, -1)
    lit([(14, -120), (23, -117), (27, -108)], (244, 161, 114), 2)
    shape([(22, -97), (1, -102), (-29, -91), (-55, -93), (-73, -80),
           (-52, -86), (-27, -83), (3, -94), (22, -92)], (222, 55, 43))
    for dx, dy, s in [(72, -146, 18), (144, -245, 14), (117, -378, 9),
                      (243, -441, 6), (-184, -152, 8), (-347, -195, 5)]:
        # Light the paper from a small aperture near its base.
        glow(scene, x+dx, y+dy, 2.9*s, 3.2*s, (110, 36, 5))
        pts = [(-.64, .76), (-.88, -.51), (-.65, -.92), (.53, -1),
               (.9, -.62), (.67, .74), (0, 1)]
        shape([(dx+u*s, dy+v*s) for u, v in pts], (252, 84, 34))
        glow(scene, x+dx, y+dy+.45*s, s*.42, s*.63, (201, 222, 109))
        lit([(dx-s*.47, dy+s*.73), (dx+s*.49, dy+s*.69)], CREAM, 2)
    for k in range(27):
        lit([(69+18*sin(k), k*3), (93+14*sin(k), k*3)], (229-5*k, 112-3*k, 53))


def save(page, name):
    page.save(DEST/(name+'.jpg'), quality=95, subsampling=0, icc_profile=RGB)


def poster(square):
    scene = lake_scene(square)
    skiff(scene, square)
    page = Image.fromarray(np.clip(scene, 0, 255).astype('uint8'))
    if not square:
        save(page, 'landscape-clean')
    side = 'center' if square else 'left'
    cx, cy = (1024, 232) if square else (148, 546)
    text(page, 'F I R E W O R K    D R E A M E R', 'times.ttf', 33 if square else 30,
         cx, cy-143, (255, 193, 115), 3, side)
    text(page, '烟火造梦师', 'STSONG.TTF', 188 if square else 178,
         cx if square else cx-9, cy, CREAM, 13, side)
    text(page, '把你的梦，放上夜空', 'STSONG.TTF', 54 if square else 52,
         cx, cy+166, (255, 218, 168), 10, side)
    if square:
        page = page.resize((1024, 1024), Image.Resampling.LANCZOS)
    save(page, 'poster-1024' if square else 'landscape')

CAPTURES = ROOT / 'release-assets/art-source'
ACCENT = (255, 190, 116)
PALE = (212, 227, 247)


def inset(page, frame, x, y, radius):
    mask = Image.new('L', frame.size)
    box = (0, 0, frame.width-1, frame.height-1)
    ImageDraw.Draw(mask).rounded_rectangle(box, radius, fill=255)
    page.paste(frame, (x, y), mask)
    ImageDraw.Draw(page).rounded_rectangle((x, y, x+box[2], y+box[3]), radius,
                                          outline=(150, 136, 124), width=2)


def details():
    entries = [
        ('home', '今晚看哪一场', '选一场精选节目，', '或写下心愿，让本机 AI 来编排。'),
        ('case', '桌上的夜空', '在烟花盛开时按下暂停，', '侧过身，看看藏在后面的火星。'),
        ('lance', '高低相和', '两道火柱从地面升起，', '接住空中散落的红。'),
        ('green', '光落在远山', '切换到沉浸夜空，', '看一朵钡绿烟花照亮脚下的土地。'),
        ('heart', '把心意放上天', '两侧垂柳落下金雨，', '一颗锶红的心在中间亮起。'),
    ]
    for n, (stem, title, first, second) in enumerate(entries, 1):
        y, x = np.ogrid[:1440, :2560]
        bg = gradient(.64*y/1440+.36*x/2560, [(0, (7, 12, 35)), (.64, (22, 33, 68)), (1, (5, 16, 40))])
        glow(bg, 1730, 830, 815, 700, [(16, 39, 45), (15, 61, 64), (79, 16, 19),
                                          (3, 50, 30), (83, 38, 9)][n-1])
        page = Image.fromarray(bg.astype('uint8'))
        # A small strip from the key art connects the five spreads without
        # painting over any pixels in the captured view.
        scene = Image.open(DEST/'landscape-clean.jpg').crop((245, 0, 1635, 1440))
        fade = np.clip((1030-x[:, :1390])/270, 0, 1)*np.clip((y-665)/440, 0, 1)
        page.paste(scene, (0, 0), Image.fromarray((fade*255).astype('uint8')))
        shot = Image.open(CAPTURES/(stem+'.jpg'))
        if n < 3:
            shot = shot.crop((240, 0, 1680, 1080))
        else:
            shot = shot.crop((40, 10, 1240, 910) if stem == "green" else (0, 100, 1280, 1060))
        inset(page, shot.resize((1440, 1080), Image.Resampling.LANCZOS), 1000, 180, 42)
        text(page, '烟火造梦师', 'STSONG.TTF', 50, 128, 210, CREAM, 7)
        text(page, f'0{n}   /   05', 'times.ttf', 38, 133, 463, ACCENT, 4)
        text(page, title, 'STSONG.TTF', 116, 121, 600, CREAM, 5)
        for row, line_text in enumerate([first, second]):
            text(page, line_text, 'Deng.ttf', 46, 131, 759+row*78, PALE, 1)
        text(page, 'PICO 模拟器画面', 'Deng.ttf', 32, 2136, 1328, PALE, 4)
        save(page, f'detail-{n:02}')


def introduction():
    """A single portrait overview, separate from the five store images."""
    page = Image.new('RGB', (1600, 2600), (6, 14, 35))
    page.paste(Image.open(DEST/'landscape.jpg').resize((1600, 900), Image.Resampling.LANCZOS))
    text(page, '一场从桌面走向夜空的烟花秀', 'STSONG.TTF', 75, 800, 1023, CREAM, 6, 'center')
    text(page, 'P I C O    S P A C E    P R O', 'times.ttf', 30, 800, 1129, ACCENT, 4, 'center')
    for i, (name, title, body) in enumerate([
        ('home', '说出心愿', ['用系统听写或键盘输入一句话，', '让本机 AI 安排花色、节奏与齐射。']),
        ('case', '桌上的星空', ['在透明盒里预演，随时暂停。', '换个角度，看火星在眼前层层展开。']),
        ('heart', '走进烟火里', ['让烟花照亮草原，或回到现实房间。', '捏合指尖，还能点亮五种手持烟花。']),
    ]):
        y = 1240+i*425
        shot = Image.open(CAPTURES/(name+'.jpg'))
        if i == 2:
            shot = shot.crop((0, 76, 1280, 796))
        inset(page, shot.resize((640, 360), Image.Resampling.LANCZOS), 93, y, 24)
        text(page, title, 'STSONG.TTF', 69, 823, y+77, ACCENT, 5)
        for j, s in enumerate(body):
            text(page, s, 'Deng.ttf', 38, 823, y+189+68*j, PALE)
    text(page, '上方为艺术插画   ·   下方为 PICO 模拟器画面', 'Deng.ttf', 28, 800, 2527,
         (156, 180, 204), 2, 'center')
    save(page, 'intro')


if __name__ == '__main__':
    poster(False)
    poster(True)
    details()
    introduction()
