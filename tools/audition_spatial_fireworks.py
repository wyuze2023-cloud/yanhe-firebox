"""Compare archived R11 stereo previews with the R12 ascent and foreground mix.

Run python tools/audition_spatial_fireworks.py <new-directory> [--baseline <r11-audition>].
Desktop approximation only. Nothing here is baked into the APK.
"""
import argparse
from html import escape
import json
from pathlib import Path
import wave

import numpy as np
from scipy import signal

import generate_firework_audio as audio
from audition_main_fireworks import LABELS, PITCHES, artwork

RATE = audio.SAMPLE_RATE
BASELINE = audio.ROOT / '.pico/evidence/audio-upgrade-20261215-r11/audition'
OLD_DURATION = 3.6
MAIN = audio.constant('FireworkSoundProfile.kt', 'MainLevel')
EMBER = audio.constant('FireworkSoundProfile.kt', 'EmberLevel')
NEAR = audio.constant('FireworkSoundProfile.kt', 'NearLevel')
FAR = audio.constant('FireworkSoundProfile.kt', 'FarLevel')
EMBER_SECONDS = audio.constant('FireworkSoundProfile.kt', 'EmberSeconds')
RISE = audio.constant('FireworkTiming.kt', 'LaunchRiseMeters')
# profile, cents, launch x, field expansion, seed. No AI recipe or tabletop anchor.
SHOW = [(0, 0, -.28, .35, 17), (1, -50, 0, .75, 18),
        (5, 50, .28, 1., 19), (4, 0, 0, 1., 20)]
SHOW_STYLES = (0, 2, 4, 5)


def smoothstep(t):
    p = np.clip(t, 0., 1.)
    return p * p * (3 - 2 * p)


def stage_path(t, profile, pitch, lane, x, expansion, seed):
    """Vectorized FireworkSoundPath.position and computeStagePlacement, fixed listener."""
    launch = np.clip(t / audio.LAUNCH, 0, 1)
    y = -.15 + RISE * launch * (2 - launch)
    z = 0.
    if lane:
        side = -1 if (seed ^ pitch) % 2 == 0 else 1
        age = np.clip(t - audio.LAUNCH, 0, audio.FADE)
        # Representative visual types are Sphere, Willow, Chrysanthemum, Ring,
        # DoublePeony, Crossette, Crackling and Palm.
        depth = {1: .42, 2: .62, 3: .25, 7: .42}.get(profile, .55)
        gravity = {1: .118, 2: .048, 7: .082}.get(profile, .061)
        if lane in (1, 2):
            side *= 1 if lane == 1 else -1
            wake = 4 * launch * (1 - launch)
            angle = .14 + .36 * depth
            radius = side * .36 * (1 - np.exp(-age / .145))
            x = x + side * .028 * wake + radius * np.cos(angle)
            y = y - .050 * wake + .12 * radius - np.minimum(.38, gravity * age**2)
            z = side * .014 * wake + radius * np.sin(angle)
        elif lane == 3:
            wake = 12 * launch * (1 - launch)**4
            forward = smoothstep(age / .65)
            fall = smoothstep(age / 1.18)
            retreat = smoothstep((age - .65) / .94)
            x = x + side * (.035 * wake + .235 * 4 * fall * (1 - fall) + .085 * fall)
            y = y - .075 * wake + .055 * forward - np.minimum(.42, .22 * fall + gravity * age**2)
            z = .090 * wake + (.26 + .08 * depth) * forward * (1 - .35 * retreat)
        elif lane == 4:
            away = 1 - np.exp(-age / .57)
            x = x - side * .31 * away
            y = y + .15 * away
            z = -(.53 + .19 * depth) * away
        else:
            raise ValueError(f'Unknown spatial lane {lane}')
    scale = 1 + 2.2 * expansion
    return scale * x, 1.15 - .23 * expansion + scale * y - 1.60, -1.8 - expansion + scale * z


def render_object(samples, profile, pitch, lane, x, expansion, seed):
    """Relative delay of the far ear, gentle panning and high-frequency head shadow."""
    frames = np.arange(len(samples))
    dx, dy, dz = stage_path(frames / RATE, profile, pitch, lane, x, expansion, seed)
    distance = np.sqrt(dx**2 + dy**2 + dz**2)
    lateral = dx / distance
    # A reference distance preserves a useful audition level. These are desktop
    # rendering choices, not estimates of headset level, head size or equalization.
    level = (MAIN, EMBER, EMBER, NEAR, FAR)[lane] * np.minimum(1., 2.35 / distance)
    low = signal.sosfilt(signal.butter(1, 1750, fs=RATE, output='sos'), samples)
    stereo = np.empty((len(samples), 2))
    for channel, ear in enumerate((-1, 1)):
        near = ear * lateral
        far = np.maximum(0, -near)
        delay = (.175 / 343) * RATE * far
        shaded = samples + .82 * far * (low - samples)
        delayed = np.interp(frames - delay, frames, shaded, left=0., right=0.)
        stereo[:, channel] = delayed * level * np.sqrt(1 + .80 * near)
    return stereo


def render_layers(profile, cents, x=0., expansion=1., seed=17, style=0):
    """Centre (with ascent) plus sides, full mix, then the near and far stems."""
    pitch = audio.PITCH_CENTS.index(cents)
    core = audio.read_wav(audio.OUTPUT_DIR / audio.program_filename(profile, cents))
    ascent = audio.read_wav(audio.OUTPUT_DIR / audio.ascent_filename(style, cents))
    if len(core) != round(audio.DURATION * RATE) or len(ascent) != round(audio.LAUNCH * RATE):
        raise ValueError('Unexpected R12 main or ascent duration')
    # Both travel on exactly the same path at the same level. Mix before the
    # linear head-shadow filter, so short interaural delays need no special cut.
    core[:len(ascent)] += ascent
    original = render_object(core, profile, pitch, 0, x, expansion, seed)
    def companion(lane):
        samples = audio.read_wav(audio.OUTPUT_DIR / audio.spatial_filename(profile, lane))
        if len(samples) != round(RATE * EMBER_SECONDS) or len(samples) > len(core):
            raise ValueError('Unexpected companion duration')
        return render_object(samples, profile, pitch, lane, x, expansion, seed)

    for lane in (1, 2):
        side = companion(lane)
        original[:len(side)] += side
    near, far = companion(3), companion(4)
    scene = original.copy()
    scene[:len(near)] += near + far
    return original, scene, near, far


def pair(profile, cents, x=0., expansion=1., seed=17, style=0):
    """Return live renders without and with depth for diagnostics, not the A/B archive."""
    return render_layers(profile, cents, x, expansion, seed, style)[:2]


def true_peak(x):
    return float(np.max(np.abs(signal.resample_poly(x, 4, 1, axis=0))))


def save_stereo(path, x):
    if not np.isfinite(x).all() or np.max(np.abs(x)) >= 1:
        raise ValueError(f'Non-finite or clipped output for {path}')
    pcm = np.rint(x * 32767).astype('<i2')
    with wave.open(str(path), 'wb') as f:
        f.setparams((2, 2, RATE, 0, 'NONE', 'not compressed'))
        f.writeframes(pcm.tobytes())
    return metrics(pcm)


def metrics(pcm):
    y = pcm.astype(float) / 32768
    def db(v):
        return round(float(20 * np.log10(max(v, 1e-12))), 3)
    return {'seconds': len(y) / RATE, 'sample_peak_dbfs': db(np.max(np.abs(y))),
            'estimated_4x_true_peak_dbtp': db(true_peak(y)),
            'rms_dbfs': db(np.sqrt(np.mean(y**2))),
            'side_rms_dbfs': db(np.sqrt(np.mean(((y[:, 0] - y[:, 1]) / 2)**2)))}


def read_pcm(path, seconds):
    with wave.open(str(path), 'rb') as f:
        frames = round(seconds * RATE)
        if (f.getnchannels(), f.getsampwidth(), f.getframerate(), f.getnframes()) != (2, 2, RATE, frames):
            raise ValueError(f'Unexpected stereo format or length in {path}')
        data = f.readframes(frames)
        if len(data) != frames * 4:
            raise ValueError(f'Truncated stereo file {path}')
        return data


def save_sequence(path, pcm):
    """Concatenate complete PCM frames without another sample conversion."""
    with wave.open(str(path), 'wb') as out:
        out.setparams((2, 2, RATE, 0, 'NONE', 'not compressed'))
        out.writeframes(pcm)
    return metrics(np.frombuffer(pcm, dtype='<i2').reshape(-1, 2))


def listening_page(pairs, variants):
    options = ''.join(f'<option>{name}</option>' for name in LABELS)
    pitches = ''.join(f'<option{" selected" if cents == 0 else ""}>{label}</option>'
                      for cents, _, label in PITCHES)
    styles = ''.join(f'<option value="{filename}">{i+1:02}　{escape(label)}</option>'
                     for i, (filename, label) in enumerate(zip(variants, audio.ASCENT_NAMES)))
    order = ' → '.join(escape(label) for label in audio.ASCENT_NAMES)
    show_order = '、'.join(escape(audio.ASCENT_NAMES[i]) for i in SHOW_STYLES)

    def cards(key, a, b):
        return ''.join(f'<article><b>{label}</b><audio id="{key}-{variant}" aria-label="{group} · {label}" '
                       f'controls preload="none" src="{filename}"></audio></article>'
                       for group in ['四发连听' if key == 'show' else '单发试听']
                       for variant, label, filename in [('b', 'B　第 12 版 · 新版', b),
                                                       ('a', 'A　第 11 版 · 原版', a)])

    return """<!doctype html>
<html lang="zh-CN"><head><meta charset="utf-8">
<meta name="viewport" content="width=device-width,initial-scale=1">
<title>烟火造梦师 · 第 12 版升空试听</title>
<style>
:root{color-scheme:dark;font:16px/1.65 system-ui,"Microsoft YaHei",sans-serif;color:#eef5ff}
body{margin:0;background:#0a131f}main{width:min(960px,91%);margin:2rem auto}
header,.pair,.pick{display:flex;gap:16px;align-items:center;flex-wrap:wrap}
header{justify-content:space-between;border-bottom:1px solid #30435b;padding-bottom:22px}
.art{width:27%}h1,h2,p{margin:0}h1{font-size:clamp(28px,5vw,44px)}
h2{margin-top:1.5rem;font-size:21px}p,footer{color:#b3bfd1}strong{color:#ffbe83}
.pair,.pick{margin:12px 0}article{flex:1 1 270px;background:#192636;border-radius:16px;padding:16px 20px}
article:first-child{background:#123335;color:#acf2df}audio{display:block;width:100%;min-width:0;margin-top:10px;height:44px}
select,button{margin-left:8px;font:inherit;padding:8px 14px;background:#1b3143;border:1px solid #62829c;border-radius:10px;cursor:pointer}
button{margin-left:0;background:#acf2df;color:#092330;font-weight:650}output{color:#acf2df}
footer{border-top:1px solid #30435b;padding-top:16px;margin-top:1.8rem;font-size:14px}
@media(max-width:710px){.art{display:none}article{flex-basis:100%}.pick{gap:8px}}
</style></head><body><main>
<header><div><strong>烟火造梦师　/　第 12 版</strong><h1>六种升空声</h1>
<p>戴上耳机，从较低音量开始。播放器默认音量为 70%。</p></div>""" + artwork() + """</header>
<h2>同一发主爆，换六种升空声</h2>
<p>正中原调，场地完全展开。两条按相同顺序播放。</p>
<p><strong>""" + order + """</strong></p>
<div class="pair">
<article><b>只听升空 · 6.6 秒</b><p>每段 0.85 秒，间隔 0.25 秒。</p>
<audio controls preload="none" aria-label="六种升空声片段" src="06-ascents.wav"></audio></article>
<article><b>完整六发 · 15.6 秒</b><p>每 2.6 秒一发，比较升空和主爆的衔接。</p>
<audio controls preload="none" aria-label="完整六发原调主爆" src="07-six.wav"></audio></article></div>
<div class="pick"><label>单独试听<select id="style">""" + styles + """</select></label>
<button id="draw" type="button" hidden>随机放一发</button>
<output id="status" aria-live="polite"></output></div>
<audio id="take" controls preload="none" src="02-spatial-single.wav" aria-label="所选升空声的完整单发"></audio>
<h2>正中单发 · 两版对照</h2><p>第 12 版近景火花再降低一档。此组固定使用第一种升空声，可切换烟花与音高。</p>
<div class="pick"><label>烟花<select id="profile">""" + options + """</select></label>
<label>音高<select id="pitch">""" + pitches + """</select></label></div>
<div class="pair">""" + cards('single', '03-core-single.wav', '02-spatial-single.wav') + """</div>
<h2>垂柳 · 两版连听</h2>
<p>前 3 秒是第 11 版，从第 3 秒起是第 12 版。两发均为正中原调，留意爆开后近处火花的轻重。</p>
<div class="pair"><article><b>0 秒　A 原版　／　3 秒　B 新版</b>
<audio controls preload="none" aria-label="原调垂柳先原版后新版" src="05-depth.wav"></audio></article></div>
<h2>四发连听</h2>
<p>左侧主爆 → 正中垂柳 → 右侧十字分裂 → 正中双层牡丹。每 3 秒一发，场地逐渐展开。</p>
<p>新版依次使用""" + show_order + """。</p>
<div class="pair">""" + cards('show', '04-core-show.wav', '01-spatial-show.wav') + """</div>
<footer>单发和四发对照的 A 保留第 11 版完整文件。B 使用相同总增益与场地位置，末尾减少 0.6 秒静音。切换音色后请重新播放。
桌面试听用左右音量、音色和到达时间差近似正面听感。未模拟 Space Pro 的实际扬声器、头部追踪、HRTF 和系统混响。</footer>
</main><script>
const files=""" + json.dumps(pairs) + """;
const players=Array.from(document.querySelectorAll('audio'));
for (const player of players) {
  player.volume=.7;
  player.addEventListener('play',()=>{if(!player.paused) for(const p of players) if(p!==player) p.pause()});
  player.addEventListener('volumechange',()=>{
    for(const p of players) if(p.volume!==player.volume) p.volume=player.volume;
  });
}
const profile=document.getElementById('profile'), pitch=document.getElementById('pitch');
const stylePicker=document.getElementById('style'), take=document.getElementById('take');
const draw=document.getElementById('draw'), statusText=document.getElementById('status');
const bag=[];
let previous=-1;
take.addEventListener('play',()=>{previous=stylePicker.selectedIndex});
function loadTake(){
  for(const p of players) p.pause();
  take.src=stylePicker.value;
  statusText.textContent=stylePicker.selectedOptions[0].textContent;
}
stylePicker.onchange=()=>{bag.length=0;loadTake()};
draw.onclick=()=>{
  if(!bag.length){
    for(let i=0;i<stylePicker.length;i++) bag.push(i);
    for(let i=bag.length-1;i>0;i--){
      const j=Math.floor(Math.random()*(i+1));
      [bag[i],bag[j]]=[bag[j],bag[i]];
    }
    const last=bag.length-1;
    if(bag[last]===previous){
      const j=Math.floor(Math.random()*last);
      [bag[last],bag[j]]=[bag[j],bag[last]];
    }
  }
  previous=stylePicker.selectedIndex=bag.pop();
  loadTake();
  take.play().catch(error=>{
    if(error.name!=="AbortError") statusText.textContent="请使用下方播放器重试。";
  });
};
draw.hidden=false;
function refresh(){
  const pair=files[profile.selectedIndex][pitch.selectedIndex];
  for(const p of players) p.pause();
  document.getElementById('single-a').src=pair[0];
  document.getElementById('single-b').src=pair[1];
}
profile.onchange=pitch.onchange=refresh;
</script></body></html>"""


def build(directory, baseline=BASELINE):
    if directory.resolve() == baseline.resolve():
        raise ValueError('The output directory must not overwrite the R11 reference')
    old = json.loads((baseline / 'spatial-analysis.json').read_text(encoding='utf-8'))
    if (old['b_revision'] != 11 or old['common_gain'] != 1.0 or
            old['show_profile_cents_x_expansion_seed'] != [list(shot) for shot in SHOW] or
            old['head_height_m'] != 1.6 or old['ear_spacing_m'] != .175):
        raise ValueError('Expected the R11 five-source preview, matching geometry and unity gain')
    if len(audio.ASCENT_NAMES) != 6 or audio.DURATION < EMBER_SECONDS:
        raise ValueError('Expected six ascent variants and enough room for spatial returns')
    directory.mkdir(parents=True, exist_ok=True)
    clips, pairs, originals = {}, [], {'04-core-show.wav': '01-spatial-show.wav'}
    for i in range(len(LABELS)):
        row = []
        for j, (cents, suffix, _) in enumerate(PITCHES):
            names = [f'{mode}-{i+1:02}{suffix}.wav' for mode in ('core', 'spatial')]
            if (i, cents) == (0, 0):
                names = ['03-core-single.wav', '02-spatial-single.wav']
            # The old "core" filenames are retained for links, but all A files
            # are exact copies of the archived R11 B tracks, never re-rendered.
            previous = old['single_core_and_spatial'][i][j][1]
            if previous != names[1]:
                raise ValueError(f'Unexpected R11 profile/pitch mapping: {previous}')
            originals[names[0]] = previous
            _, b = pair(i, cents)
            clips[names[1]] = b.astype('float32')
            row.append(names)
        pairs.append(row)
    variants = ['02-spatial-single.wav']
    for style in range(1, len(audio.ASCENT_NAMES)):
        filename = f'ascent-{style + 1:02}.wav'
        clips[filename] = pair(0, 0, style=style)[1].astype('float32')
        variants.append(filename)
    show = np.zeros((round((9 + audio.DURATION) * RATE), 2))
    for i, shot in enumerate(SHOW):
        start = i * 3 * RATE
        _, b = pair(*shot, style=SHOW_STYLES[i])
        show[start:start + len(b)] += b
    clips['01-spatial-show.wav'] = show
    if max(true_peak(x) for x in clips.values()) > .80:
        raise ValueError('R12 exceeds the shared preview ceiling at unity gain; review the mix')
    measurements = {}
    for target, source in originals.items():
        path = baseline / source
        duration = OLD_DURATION + (9 if target == '04-core-show.wav' else 0)
        pcm = read_pcm(path, duration)
        (directory / target).write_bytes(path.read_bytes())
        measurements[target] = metrics(np.frombuffer(pcm, dtype='<i2').reshape(-1, 2))
    for name, track in clips.items():
        measurements[name] = save_stereo(directory / name, track)
    # Make every excerpt from the rendered PCM, preserving even the rounding.
    a, b = pairs[1][audio.PITCH_CENTS.index(0)]
    willow = read_pcm(directory / a, OLD_DURATION)[:3 * RATE * 4] + read_pcm(directory / b, audio.DURATION)
    measurements['05-depth.wav'] = save_sequence(directory / '05-depth.wav', willow)
    takes = [read_pcm(directory / name, audio.DURATION) for name in variants]
    launch = round(audio.LAUNCH * RATE) * 4
    gap = bytes(round(.25 * RATE) * 4)
    ascents = b''.join(take[:launch] + gap for take in takes)
    measurements['06-ascents.wav'] = save_sequence(directory / '06-ascents.wav', ascents)
    measurements['07-six.wav'] = save_sequence(directory / '07-six.wav', b''.join(takes))
    report = {'kind': 'Desktop stereo approximation, no headset measurements or device HRTF',
              'sample_rate': RATE, 'channels': 2, 'main_level': MAIN, 'ember_level': EMBER,
              'near_level': NEAR, 'far_level': FAR, 'a_revision': 11, 'b_revision': 12,
              'a_source_files': originals, 'rendered_positions': 5,
              'willow_ab': {'file': '05-depth.wav', 'profile': 1, 'cents': 0,
                            'starts_seconds': {'r11': 0, 'r12': 3}},
              'ascent_demo': {'file': '06-ascents.wav', 'full': '07-six.wav',
                              'profile': 0, 'cents': 0, 'gap_seconds': .25,
                              'style_names': audio.ASCENT_NAMES, 'style_files': variants},
              'show_style_indices': SHOW_STYLES, 'single_style_index': 0,
              'common_gain': 1.0, 'head_height_m': 1.60, 'ear_spacing_m': .175,
              'show_profile_cents_x_expansion_seed': SHOW, 'single_core_and_spatial': pairs,
              'files': measurements}
    (directory / 'spatial-analysis.json').write_text(json.dumps(report, indent=2, ensure_ascii=False), encoding='utf-8')
    (directory / 'index.html').write_text(listening_page(pairs, variants), encoding='utf-8')
    return report


if __name__ == '__main__':
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument('directory', type=Path)
    parser.add_argument('--baseline', type=Path, default=BASELINE, help='Original R11 audition directory')
    args = parser.parse_args()
    result = build(args.directory, args.baseline)
    print(f"Rendered {len(result['files'])} stereo clips at shared gain {result['common_gain']:.4f}")
