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


def poly(dst, points, shade, opacity=1):
    mask = np.zeros(dst.shape[:2], 'uint8')
    cv.fillPoly(mask, [coords(points)], 255, cv.LINE_AA)
    a = (mask.astype('f') * (opacity/255))[..., None]
    dst *= 1-a
    dst += a * shade


def line(img, points, col, width=1):
    cv.polylines(img, [coords(points)], False, tuple(map(float, col)), width, cv.LINE_AA)


def ridge(w, center, amplitude, seed):
    rng = np.random.default_rng(seed)
    x = np.arange(w)
    return center + sum(amplitude*(.53**i) * np.interp(x, np.linspace(0, w, 6*2**i),
                         rng.uniform(-1, 1, 6*2**i)) for i in range(9))


def burst(field, x, y, radius, count, colors, seed, weep=.36):
    # Project shells at slightly different depths. Each tracer is a broken exposure
    # along a decelerating 3D arc, with a bright head and cooling scatter behind it.
    rnd = random.Random(seed)
    rng = np.random.default_rng(seed)
    angles = np.arange(count)*2.3999632297 + rng.normal(0, .014, count)
    for j, angle in enumerate(angles):
        z = 2*(j+.5)/count-1
        mag = (1-z*z)**.5*rnd.uniform(.81,1.06)/(1-.12*z)
        dx, dy = cos(angle)*radius*mag, sin(angle)*radius*mag
        dx2 = radius*rnd.uniform(-.07,.07)
        fall = radius*weep*rnd.uniform(.56,1.26)
        c = np.array(rnd.choice(colors)) * rnd.uniform(.38,1.12) * (.87+.22*z)
        start = rnd.uniform(.06,.63)
        if j % 4 == 0:
            start = rnd.uniform(.65,.93)
        prev = None
        for n in range(24):
            t = start+(1-start)*n/23
            s = t*(1.68-.68*t)
            px, py = x+dx*s+dx2*t*t, y+dy*s+fall*t*t
            p = (round(px),round(py))
            if prev and rnd.random() > .11:
                intensity = (.08+.76*(n/23)**2)*rnd.uniform(.56,1.35)
                cv.line(field, prev, p, tuple(c*intensity), 1)
            if rnd.random() < .49:
                q = (round(px+rnd.gauss(0,1.6)),round(py+rnd.gauss(0,1.6)))
                cv.circle(field, q, 0, tuple(c*rnd.uniform(.5,2)))
            prev = p
        cv.circle(field, p, int(rnd.random()<.53), tuple(1.6*c+np.array((36,30,20))))
        if j%9 == 0:
            glow(field, *p, 2.2,2.2, c*.38)
    glow(field, x,y, .05*radius,.05*radius, np.array(colors[0])*.33)
    glow(field, x,y, 4,4, (370,300,215))


def text(img, string, font, size, x, y, color, gap=0, align='left'):
    face = ImageFont.truetype(str(FONT / font), size)
    painter = ImageDraw.Draw(img)
    width = sum(face.getlength(char) for char in string) + (len(string)-1)*gap
    if align == 'center':
        x -= width/2
    for char in string:
        painter.text((x,y), char, fill=color, font=face, anchor='lm')
        x += face.getlength(char)+gap


def frame(dst, x, bottom, width, height):
    # Glass showcase in oblique projection, with separate back, front and side highlights.
    top = bottom-height
    side = .21*width
    depth = .14*width
    a = np.array([x-width*.55,top])
    b = np.array([x+width*.34,top+.055*width])
    c = b + [side,-depth]
    d = a + [side,-depth]
    down = np.array([0,height])
    gold = (255,178,93)
    ice = (174,218,255)
    edge = np.zeros_like(dst)
    for p,q in zip([a,d,c,b],[d,c,b,a]):
        line(edge,[p+down,q+down],(95,135,202),2)
        line(edge,[p,p+down],(91,151,226),1)
    line(edge,[a,d,c,b,a],(135,195,246),2)
    line(edge,[a+[1,5],d+[1,5],c+[1,5],b+[1,5],a+[1,5]],(44,98,164))
    poly(dst,[a,d,c,b],(46,110,202),.08)
    poly(dst,[a,b,b+down,a+down],(42,99,182),.14)
    poly(dst,[b,c,c+down,b+down],(36,81,172),.32)
    for p,q in [(a,b),(b,c)]:
        poly(dst,[p+down,q+down,q+down+[0,14],p+down+[0,14]],(8,19,44))
        line(edge,[p+down+[0,11],q+down+[0,11]],(67,128,240),2)
        line(edge,[p+down,q+down],ice,3)
        for off in [4,9]:
            line(edge,[p+[off,4],p+down+[off,0]],(72,110,168))
        for t in (.06,.34,.65,.95):
            pos = p*(1-t)+q*t
            glow(edge,*pos, width*.04,1.4, gold if t==.65 else ice)
    for p in [a,b,c]:
        line(edge,[p,p+down],ice,2)
        glow(edge,*p,3,3,(370,365,311))
        glow(edge,*p,14,14,(50,86,144))
        glow(edge,*(p+down),22,4,ice)
    for o in [0,4,8,12]:
        t=.24+o/width
        line(edge, [a*(1-t)+b*t, a*(1-t+.15)+b*(t-.15)+down],(15,37,62),2)
    base = bottom-depth*.27
    glow(edge,x,base,width*.32,height*.09,(24,89,186))
    for i in range(4):
        cv.ellipse(edge,(int(x),int(base)),(int(width*(.20+.051*i)),int(width*(.026+.008*i))),
                   2,0,360, (55,131,221) if i%2 else gold,1)
    glow(edge,x,base,22,7,(510,309,150))
    dst += edge + .57*blur(edge,3) + .38*blur(edge,11)
    return base


def poster(square):
    h,w = (2048,2048) if square else (1440,2560)
    rng = np.random.default_rng(7713)
    rnd = random.Random(246)
    y,x = np.ogrid[:h,:w]
    cx = int(w*(.5 if square else .703))
    cy = int(h*(.455 if square else .327))
    r = h*(.26 if square else .345)
    bw = h*(.315 if square else .39)
    bottom = int(h*.874)
    base = bottom-bw*.14*.27
    sky = np.repeat(gradient(y/h,[(0,(3,6,19)),(.48,(11,22,51)),(.76,(33,65,116)),
                                  (.86,(14,30,57)),(1,(3,8,19))]),w,1)
    glow(sky,cx,cy,r*1.15,r*.96,(25,12,24))
    glow(sky,cx-.72*r,h*.675,.64*r,.43*r,(6,61,107))
    glow(sky,cx+.56*r,h*.70,.67*r,.23*r,(116,34,26))
    nebula = np.zeros((h,w),'f')
    for j in range(8):
        noise = rng.standard_normal((5*2**j, 9*2**j),dtype=np.float32)
        nebula += (.71**j)*cv.resize(noise,(w,h),interpolation=cv.INTER_CUBIC)
    dust = np.exp(-((x-cx+(y-cy)*1.13)/(.44*r))**2)*np.maximum(0,nebula+1)**2
    sky += dust[...,None]*np.array([1.35,1.9,3.5],dtype='f')
    for _ in range(8000):
        xx,yy = rnd.randrange(w),rnd.randrange(int(h*.8))
        energy = .12+rnd.random()**6
        cv.circle(sky,(xx,yy), int(rnd.random()<.055),tuple(c*energy for c in (152,181,237)))
        if rnd.random()<.009:
            glow(sky,xx,yy,3,3,(50,64,90))
    for j,col in enumerate([(29,52,87),(17,32,62),(9,19,39),(5,12,27)]):
        hill = ridge(w, h*(.69+j*.034), h*.069, j+51)
        hill += .042*h*np.exp(-((np.arange(w)-cx)/r)**2)
        mask = y > hill
        sky[mask] = col
    horizon=int(.807*h)
    sky[horizon:] = (5,12,26)
    glow(sky,cx,horizon,bw,.04*h,(11,43,96))
    glow(sky,cx,bottom,.46*bw,.018*h,(28,80,162))
    light = np.zeros_like(sky)
    gold = [(255,169,68),(255,204,128),(255,118,42),(255,236,173)]
    azure = [(65,183,255),(128,244,255),(69,123,250)]
    rose = [(252,84,102),(250,157,83),(255,207,132)]
    burst(light,cx-.81*r,cy+.54*r,.46*r,224,azure,619,.23)
    burst(light,cx+.88*r,cy+.47*r,.36*r,166,rose,722,.37)
    burst(light,cx,cy,r,550,gold,48,.48)
    burst(light,cx,cy,.59*r,258,azure,838,.21)
    burst(light,cx,cy,.27*r,128,gold,862,.3)
    for dx,dy in [(0,0),(-.81,.54),(.88,.47)]:
        for i in range(560):
            t = rnd.random()
            xx = cx+dx*r*t*(1.52-.52*t)
            yy = base-(base-cy-dy*r)*t
            px = xx+rnd.gauss(0,2.4+9*t)
            if dx==0 or t<.69:
                line(light,[(px,yy),(px,rnd.uniform(1,8)+yy)],rnd.choice(gold if dx>=0 else azure))
    sky += light + 1.1*blur(light,1.3)+1.45*blur(light,5)+1.75*blur(light,18)+1.7*blur(light,55)
    frame(sky,cx,bottom,bw,h*.165)
    light.fill(0)
    burst(light,cx-.15*bw,base-.15*bw,bw*.105,58,azure,321,.35)
    burst(light,cx+.17*bw,base-.11*bw,bw*.084,54,gold,751,.4)
    sky += light + .75*blur(light,2)
    hh = int(h-bottom-.013*h)
    reflection = sky[bottom-hh:bottom][::-1].copy()
    reflection = cv.GaussianBlur(reflection,(0,0),sigmaX=3,sigmaY=12)
    for j in range(hh):
        sky[h-hh+j] += np.roll(reflection[j],int(rnd.gauss(0,4)),axis=0)*(.5-.48*j/hh)
    if not square:
        sky *= (.32+.68*np.clip((x/w-.23)/.32,0,1))[...,None]
        glow(sky,.18*w,.5*h,.25*w,.46*h,(5,10,21))
    sky += rng.standard_normal((h,w,1),dtype=np.float32)*1.15
    img=Image.fromarray(np.clip(sky,0,255).astype('uint8'))
    if not square:
        img.save(DEST/'landscape-clean.jpg',quality=96,subsampling=0,icc_profile=RGB)
    if square:
        text(img,'烟火造梦师','STSONG.TTF',198,cx,195,(255,239,209),24,'center')
        text(img,'FIREWORK DREAMER','bahnschrift.ttf',34,cx,366,(248,194,120),11,'center')
        text(img,'把你的梦，放上夜空','Dengl.ttf',48,cx,1932,(241,229,204),10,'center')
        img.resize((1024,1024),Image.Resampling.LANCZOS).save(DEST/'poster-1024.jpg',quality=96,subsampling=0,icc_profile=RGB)
    else:
        text(img,'FIREWORK DREAMER','bahnschrift.ttf',34,197,484,(255,196,119),9)
        text(img,'烟火造梦师','STSONG.TTF',156,178,657,(255,239,209),12)
        text(img,'把你的梦，放上夜空','Dengl.ttf',44,197,837,(227,235,255),8)
        img.save(DEST/'landscape.jpg',quality=96,subsampling=0,icc_profile=RGB)


def icon():
    """Standalone store artwork, independent of the launcher's SDF and hover layers."""
    side=1536
    y,x = np.ogrid[:side,:side]
    cx=768
    t=(x*.423+y*.906)/(1.329*side)
    image=gradient(t, [(0,(4,9,22)),(.55,(9,23,59)),(1,(21,60,115))])
    glow(image,768,930,444,380,(8,26,59))
    glow(image,768,1280,310,65,(16,66,157))
    glow(image,768,1260,289,58,(-19,-66,-141))
    shine=np.zeros_like(image)

    def facet(vertices, stops, dx, dy, weight=1):
        u=(x-768)*dx+(y-885)*dy+.5
        poly(image,vertices,gradient(u,stops),weight)

    def rounded(points, radius=45):
        pts=np.array(points,dtype='f')
        result=[]
        for j,p in enumerate(pts):
            d=pts[j-1]-p
            e=pts[(j+1)%len(pts)]-p
            m=p+d*radius/np.linalg.norm(d)
            n=p+e*radius/np.linalg.norm(e)
            result.extend([(1-t)**2*m+2*t*(1-t)*p+t*t*n for t in np.linspace(0,1,24)])
        return result

    a,b,c,d=(264,763),(768,583),(1272,763),(768,958)
    whole=rounded([a,b,c,(1272,1105),(768,1310),(264,1105)],58)
    facet(whole,[(0,(40,132,255)),(.45,(7,48,191)),(.82,(4,20,93)),(1,(90,201,255))],.00035,.0012)
    line(shine,whole+[whole[0]],(122,219,255),7)
    top=rounded([a,b,c,d],66)
    facet(top,[(0,(91,196,255)),(.57,(13,47,151)),(1,(51,156,255))],.0002,.0016)
    line(shine,top+[top[0]],(113,202,255),14)
    inner=rounded([(343,763),(768,620),(1193,763),(768,919)],58)
    facet(inner,[(0,(0,16,49)),(.56,(11,34,109)),(1,(52,112,247))],0,.002)
    glow(image,768,810,240,70,(92,80,111))
    beams=np.zeros_like(image)
    for j in range(11):
        # Alternating short sparks and flared gold ribbons.
        ang=(j-5)*.292
        rr=[388,307,428,360,441,350,445][abs(j-5)]
        delta=np.array([sin(ang),-cos(ang)])
        perp=np.array([cos(ang),sin(ang)])
        center=np.array([cx,626])
        points=[]
        for sign in (-1,1):
            for t in np.linspace(.16,.89,24)[::sign]:
                points.append(center+delta*rr*t+perp*(sign*(4+20*t))+[0,100*t*t*(1-cos(ang))])
        cv.fillPoly(beams,[coords(points)],(255,117,23),cv.LINE_AA)
        head=center+delta*rr*.89+[0,100*.89**2*(1-cos(ang))]
        cv.circle(beams,coords(head),21,(255,159,58),-1,cv.LINE_AA)
        line(beams,[center+delta*rr*.24,head],(255,206,126),10)
        if j%2==1:
            tip=center+delta*rr*1.07+[0,110*(1-cos(ang))]
            cv.circle(beams,coords(tip),20,(255,190,61),-1,cv.LINE_AA)
    line(beams,[(768,632),(768,831)],(255,176,37),23)
    glow(beams,768,831,54,12,(255,153,56))
    cv.circle(beams,(768,626),42,(255,234,146),-1)
    glow(beams,768,626,53,53,(181,92,20))
    image += beams*.91+.35*blur(beams,14)+.49*blur(beams,46)
    left=rounded([(265,763),(768,955),(768,1308),(265,1104)],49)
    right=rounded([(768,955),(1271,763),(1271,1104),(768,1308)],49)
    facet(left,[(0,(46,165,255)),(.27,(24,86,235)),(.74,(48,146,253)),(1,(142,244,255))],.00035,.00165,.88)
    facet(right,[(0,(75,167,255)),(.38,(34,76,218)),(.79,(16,34,151)),(1,(112,226,255))],.00023,.00131,.93)
    for path in [left,right]:
        line(shine,path+[path[0]],(61,129,207),5)
    line(shine,[(298,782),(768,963),(1238,782)],(142,207,249),10)
    line(shine,[(768,965),(768,1281)],(72,166,255),8)
    for px,py in [(295,785),(1241,785),(768,960)]:
        glow(shine,px,py,48,25,(156,173,197))
    image += .76*shine+.42*blur(shine,14)
    img=Image.fromarray(np.clip(image,0,255).astype('uint8')).resize((1024,1024),Image.Resampling.LANCZOS)
    img.save(DEST/'icon.png',icc_profile=RGB, optimize=True)


if __name__ == '__main__':
    poster(False)
    poster(True)
    icon()

# The archived captures predate the rename. Replace only the label on the
# original flat surface, leaving the source PNG and all scene pixels intact.
def update_caption(screen, file):
    x,y,w,h,size = {
        'guide-home': (553,346,32,19,12),
        'rc3-box': (1083,782,43,17,10),
        'single-verify': (1067,715,43,16,10),
        'rc3-stage': (676,896,63,20,14),
        'rc2-finale': (681,820,62,20,14),
    }[file]
    home = file == 'guide-home'
    patch = screen.crop((x,y-1,x+w,y)).resize((w,h))
    screen.paste(patch,(x,y))
    label = '烟火造梦师' if home else '返回首页'
    font = ImageFont.truetype(str(FONT / 'msyhbd.ttc'), size*4)
    mask = Image.new('L',(size*len(label)*4+8,h*4))
    ImageDraw.Draw(mask).text((mask.width/2,mask.height/2),label,font=font,anchor='mm',fill=255)
    mask = mask.resize((mask.width//4,h),Image.Resampling.LANCZOS)
    left = x+3 if home else x+(w-mask.width)//2
    screen.paste((38,36,35) if home else (250,248,245),(left,y,left+mask.width,y+h),mask)



def details():
    inputs = ROOT / '.pico/final'
    shots = [
        ('guide-home', '挑一场烟花', '从精选节目开始，换个颜色，或换一种收尾。'),
        ('rc3-box', '桌上的预演厅', '侧身看看透明盒里的烟花，感受前后的距离。'),
        ('single-verify', '细看一朵光', '在桌上试放单发烟花，调整造型和位置。'),
        ('rc3-stage', '星河入室', '从桌面进入夜空，看烟花照亮远山和脚下的土地。'),
        ('rc2-finale', '让夜空同时绽放', '两侧的蓝柳对称垂落，中央的金色心形在同一刻亮起。'),
    ]
    for n,(file,title,caption) in enumerate(shots,1):
        src=inputs/(file+'.png')
        if not src.exists():
            continue
        screen=Image.open(src).convert('RGB')
        if screen.size != (1920,1080):
            raise ValueError(src)
        update_caption(screen, file)
        y,x=np.ogrid[:1440,:2560]
        bg=gradient((.7*y/1440+.3*x/2560),[(0,(5,9,21)),(.6,(15,29,58)),(1,(4,9,20))])
        glow(bg,2040,180,490,680,(10,27,52))
        glow(bg,440,1190,460,260,(21,7,11))
        page=Image.fromarray(np.clip(bg,0,255).astype('uint8'))
        mask=Image.new('L',screen.size)
        ImageDraw.Draw(mask).rounded_rectangle((0,0,1919,1079),radius=38,fill=255)
        page.paste(screen,(320,180),mask)
        text(page,title,'STSONG.TTF',76,321,92,(255,236,199),8)
        text(page,'烟火造梦师  /  0'+str(n),'STSONG.TTF',38,2078,96,(238,195,134),4,'center')
        text(page,caption,'Dengl.ttf',42,320,1340,(230,237,252),3)
        text(page,'模拟器画面','Dengl.ttf',31,2045,1342,(169,190,219),5)
        page.save(DEST/('detail-0'+str(n)+'.jpg'),quality=96,subsampling=0,icc_profile=RGB)


if __name__ == '__main__':
    details()
