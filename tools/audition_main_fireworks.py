"""Build an offline Chinese listening page for all programme pitches and stems."""
import argparse
import html
import json
from pathlib import Path
import wave

import numpy as np

import generate_firework_audio as audio
from analyze_firework_references import describe


LABELS = ('主爆', '垂柳', '菊花', '光环', '双层牡丹', '十字分裂', '噼啪', '棕榈')
PITCHES = ((-50, '-low', '偏低 · −50 音分'), (0, '', '原调'), (50, '-high', '偏高 · +50 音分'))
LAYER_LABELS = (
    ('lift', '发射'),
    ('flight', '飞行'),
    ('report', '爆裂'),
    ('reflections', '反射'),
    ('fragments', '碎裂'),
)


def match_many(clips):
    # Optional comparison only. Complete auditions and isolated layers keep source gain.
    levelled = [x * (.065 / max(np.sqrt(np.mean(x*x)), 1e-10)) for x in clips]
    gain = min(1, .78 / max(np.max(np.abs(x)) for x in levelled))
    return [x * gain for x in levelled]


def rms_db(x):
    return float(20 * np.log10(max(np.sqrt(np.mean(x*x)), 1e-12)))


def card(title, filename, note=''):
    caption = f'<p>{html.escape(note)}</p>' if note else ''
    return (f'<section class="clip"><h3>{html.escape(title)}</h3>{caption}'
            f'<audio controls preload="none" aria-label="{html.escape(title, quote=True)}" '
            f'src="{html.escape(filename, quote=True)}"></audio></section>')


def write_asset_sequence(destination, sources, gap_seconds=.65, *, keep_seconds=None):
    """Concatenate original PCM frames with a fixed gap after each excerpt."""
    gap = bytes(round(gap_seconds * audio.SAMPLE_RATE) * 2)
    with wave.open(str(destination), 'wb') as output:
        output.setnchannels(1)
        output.setsampwidth(2)
        output.setframerate(audio.SAMPLE_RATE)
        for source in sources:
            with wave.open(str(source), 'rb') as source_wav:
                actual = (source_wav.getnchannels(), source_wav.getsampwidth(), source_wav.getframerate())
                if actual != (1, 2, audio.SAMPLE_RATE):
                    raise ValueError(f'Unexpected WAV format in {source}: {actual}')
                n = source_wav.getnframes() if keep_seconds is None else round(keep_seconds * actual[2])
                pcm = source_wav.readframes(n)
                if len(pcm) != n * 2:
                    raise ValueError(f'Truncated WAV excerpt in {source}')
                output.writeframesraw(pcm)
                output.writeframesraw(gap)


def artwork():
    """Decorative shell and launch trails, independent of any game assets."""
    rays = ''.join(f'<use href="#ray" transform="rotate({i * 15}) scale({(1, .71, .87)[i % 3]})"/>'
                   for i in range(24))
    return f'''<svg class="art" viewBox="0 0 320 185" aria-hidden="true">
    <defs>
      <g id="ray" stroke="currentColor" stroke-width="1.65" fill="none" stroke-linecap="round">
        <path d="M0 -10 Q1 -27 4 -42 M5 -48 L8 -57"/>
        <path d="M10 -63 L11 -67 M15 -76 l0 -.5" stroke-width="3"/>
      </g>
      <g id="bloom">{rays}</g>
    </defs>
    <g fill="none" stroke-width="2" stroke-linecap="round" stroke-dasharray="1 7">
      <path stroke="#ff9858" d="M135 192 Q149 118 180 81"/>
      <path stroke="#8edcce" d="M104 187 Q102 143 60 108"/>
      <path stroke="#ffe5aa" d="M229 195 Q240 151 271 130"/>
    </g>
    <use href="#bloom" color="#ff9858" transform="translate(180 81)"/>
    <use href="#bloom" color="#ffe5aa" transform="translate(180 81) rotate(8) scale(.48)"/>
    <use href="#bloom" color="#8edcce" transform="translate(60 108) scale(.57)"/>
    <use href="#bloom" color="#ffe5aa" transform="translate(271 130) scale(.37)"/>
    </svg>'''


def build(directory, baseline):
    directory.mkdir(parents=True, exist_ok=True)
    names = [audio.program_filename(i) for i in range(len(LABELS))]
    old = [audio.read_wav(baseline / name) for name in names]
    new = [audio.read_wav(audio.OUTPUT_DIR / name) for name in names]

    # All source-level excerpts use the original PCM bytes, avoiding re-quantization.
    (directory / '01-new-single.wav').write_bytes((audio.OUTPUT_DIR / names[0]).read_bytes())
    write_asset_sequence(directory / '02-new-show.wav',
                         [audio.OUTPUT_DIR / names[i] for i in (0, 1, 4, 6)])
    write_asset_sequence(directory / '04-pitches.wav',
                         [audio.OUTPUT_DIR / audio.program_filename(0, cents) for cents, _, _ in PITCHES],
                         gap_seconds=0, keep_seconds=2.2)
    write_asset_sequence(directory / '05-ascent.wav', [audio.OUTPUT_DIR / name for name in names],
                         gap_seconds=.18, keep_seconds=audio.LAUNCH)
    cards = [
        card('三档音高连听', '04-pitches.wav', '同一发主爆，按偏低、原调、偏高的顺序播放，每 2.2 秒一发。'),
        card('八种升空声', '05-ascent.wav', '仅取爆开前的 0.85 秒。' + '、'.join(LABELS) + '。'),
        card('原调单发', '01-new-single.wav', '听完整的发射、升空、主爆与余响。'),
        card('四发组合', '02-new-show.wav', '主爆、垂柳、双层牡丹、噼啪，均为原调。'),
    ]

    (directory / '03-old-single.wav').write_bytes((baseline / names[0]).read_bytes())
    old_cards = [card('第 7 版 · 主爆', '03-old-single.wav'),
                 card('第 8 版 · 主爆原调', '01-new-single.wav')]

    matched = []
    for label, samples in zip(('A', 'B'), match_many([old[0], new[0]])):
        filename = f'matched-{label}.wav'
        audio.write_wav(directory / filename, samples)
        title = '第 7 版' if label == 'A' else '第 8 版原调'
        matched.append(card(f'{label} · {title} · RMS 匹配', filename))

    solo, isolated, metrics = [], [], []
    for i, name in enumerate(names):
        pitch_cards, pitch_metrics = [], []
        for cents, suffix, label in PITCHES:
            source = audio.OUTPUT_DIR / audio.program_filename(i, cents)
            filename = f'new-{i+1:02}{suffix}.wav'
            (directory / filename).write_bytes(source.read_bytes())
            pitch_cards.append(card(f'{LABELS[i]} · {label}', filename))
            pitch_metrics.append({'cents': cents, 'file': source.name, 'audition': filename})
        solo.append(f'<div class="profile"><div class="row">{i+1:02}　{LABELS[i]}</div>'
                    '<div class="grid trio">' + ''.join(pitch_cards) + '</div></div>')

        # program_layers() shares program()'s linear gain. Never normalize a solo layer.
        layers = audio.program_layers(i)
        layer_cards, layer_metrics = [], {}
        for key, label in LAYER_LABELS:
            samples = np.asarray(layers[key], dtype=float)
            if samples.shape != new[i].shape or not np.all(np.isfinite(samples)):
                raise ValueError(f'Invalid layer {key} for {name}')
            layer_filename = f'layer-{i+1:02}-{key}.wav'
            audio.write_wav(directory / layer_filename, samples)
            layer_cards.append(card(f'{LABELS[i]} · {label}层', layer_filename))
            layer_metrics[key] = {
                'rms_dbfs': round(rms_db(samples), 3),
                'sample_peak_dbfs': round(float(20 * np.log10(max(np.max(np.abs(samples)), 1e-12))), 3),
                'normalized': False,
            }
        isolated.append(f'<details><summary>{html.escape(LABELS[i])}的五个独立声层</summary>'
                        '<div class="grid">' + ''.join(layer_cards) + '</div></details>')

        onset = round(audio.LAUNCH * audio.SAMPLE_RATE)
        windows = {'flight': (2400, onset - 2400), 'report': (onset, onset + 7200),
                   'decay': (onset + 12000, len(new[i])), 'whole': (0, len(new[i]))}
        metrics.append({
            'file': name,
            'pitches': pitch_metrics,
            'segments': {
                key: {
                    'old_rms_dbfs': round(rms_db(old[i][lo:hi]), 3),
                    'new_rms_dbfs': round(rms_db(new[i][lo:hi]), 3),
                    'delta_db': round(rms_db(new[i][lo:hi]) - rms_db(old[i][lo:hi]), 3),
                }
                for key, (lo, hi) in windows.items()
            },
            'layers': layer_metrics,
            'traits': describe(new[i][onset:onset + 21600], audio.LAUNCH),
        })

    options = ''.join(f'<option value="{i}">{label}</option>' for i, label in enumerate(LABELS))
    page = """<!doctype html>
<html lang="zh-CN">
<head>
<meta charset="utf-8">
<meta name="viewport" content="width=device-width,initial-scale=1">
<title>烟火造梦师 · 第 8 版主烟火试听</title>
<style>
:root{color-scheme:dark;--gold:#ffb67a;--ink:#f5f6fa;--muted:#b2bfd3;--line:#2b394f}
*{box-sizing:border-box}
body{margin:0;background:#0c1420;color:var(--ink);font:16px/1.6 system-ui,"Microsoft YaHei",sans-serif}
main{width:min(1110px,94%);margin:0 auto 3rem}
header{display:flex;align-items:center;justify-content:space-between;gap:16px;padding:32px 0 22px;border-bottom:1px solid var(--line)}
.art{width:32%;max-width:310px;flex:none}
h1,h2,h3,p{margin:0}
h1{font-size:clamp(29px,4.7vw,50px);letter-spacing:.04em;line-height:1.25;margin:9px 0}
h2{font-size:21px;margin:24px 0 10px}
h3{font-weight:620;font-size:17px}
p,footer{color:var(--muted);font-size:15px}
.eyebrow,.row{color:var(--gold);font-weight:650;letter-spacing:.12em}
.grid{display:grid;grid-template-columns:repeat(2,minmax(0,1fr));gap:12px}
.trio{grid-template-columns:repeat(3,minmax(0,1fr))}
.clip{display:flex;flex-direction:column;gap:6px;padding:16px 18px;border-radius:16px;background:#172436}
.clip p{margin-bottom:auto}
.clip:focus-within{outline:1px solid var(--gold)}
audio{display:block;width:100%;min-width:0;height:44px;margin-top:7px;accent-color:var(--gold)}
details{border-top:1px solid var(--line);padding:2px 0}
details[open]{padding-bottom:16px}
summary{font-size:18px;font-weight:620;padding:15px 0;cursor:pointer}
summary:hover,summary::marker{color:var(--gold)}
details p{margin-bottom:12px}
details details{margin:0 12px}
details details summary{font-size:16px}
.profile+.profile{margin-top:20px}
.row{margin-bottom:8px}
.shuffle{margin:18px 0 24px;border:1px solid #375656;border-radius:16px;background:#11282e;padding:18px}
.shuffle h2{font-size:19px;margin:0 0 3px}
.shuffle p{color:#c2d5da}
.picker{display:flex;align-items:center;gap:12px;flex-wrap:wrap;margin-top:12px}
select,button{border-radius:24px;min-height:44px;font:inherit;font-weight:620;padding:6px 22px;cursor:pointer}
select{background:#163642;color:var(--ink);border:1px solid #548689}
button{border:1px solid transparent;background:#94e3d2;color:#0d2231}
button:hover{background:#bcf4e9}
output{font-size:15px;color:#b3efdf}
:focus-visible{outline:3px solid var(--gold);outline-offset:4px}
footer{padding-top:18px;border-top:1px solid var(--line)}
@media(max-width:985px){.trio{grid-template-columns:repeat(2,minmax(0,1fr))}}
@media(max-width:680px){
  .grid{grid-template-columns:minmax(0,1fr)}
  main{width:92%}header{padding-top:24px}.art{display:none}
  .clip,.shuffle{padding:14px}.picker{gap:10px}select,button{padding:6px 13px}
  .picker output{width:100%}details details{margin:0}summary{font-size:17px}
}
</style>
</head>
<body><main>
<header><div>
<div class="eyebrow">烟火造梦师　/　第 8 版</div>
<h1>主烟火试听</h1>
<p>八种音色，每种有三档音高。相邻两档相差 50 音分，即半个半音。</p>
<p>播放器默认音量为 70%，请先调低设备音量。一次只播放一条。</p>
</div>""" + artwork() + """</header>
<h2>先听升空与音高</h2>
<div class="grid">""" + ''.join(cards) + """</div>
<section class="shuffle" id="shuffle" hidden>
<h2>随机试放</h2>
<p>每种烟火分开抽取，三档各播一次再洗牌。连续试放同一种烟火，音高不会连着重复。</p>
<div class="picker">
<select id="choice" aria-label="选择主烟火">""" + options + """</select>
<button type="button" id="next">随机放一发</button>
<output id="status" aria-live="polite">准备播放主爆原调</output>
</div>
<audio id="preview" controls preload="none" aria-label="随机试放" src="new-01.wav"></audio>
</section>
<details><summary>八种主烟火 · 逐档试听</summary>
<p>这里的 24 条完整音效均保留应用中的 WAV 原始文件。</p>
""" + ''.join(solo) + """</details>
<details><summary>第 7 版原声对照</summary>
<p>比较前 0.85 秒的升空变化和主爆衔接。两条都保留原始电平。</p>
<div class="grid">""" + ''.join(old_cards) + """</div></details>
<details><summary>原调分层试听</summary>
<p>各层使用混音时的增益，保留原有等待时间。部分声层较轻，避免单独调高设备音量。</p>
""" + ''.join(isolated) + """</details>
<details><summary>主爆对照 · RMS 匹配</summary>
<p>仅本组对齐整段 RMS，感知响度仍有差异。判断原始音量请使用上方的原声对照。</p>
<div class="grid">""" + ''.join(matched) + """</div></details>
<footer>本页播放本地单声道音频。空间距离衰减、系统混响与头显扬声器响应留待实机验证。</footer>
</main>
<script>
const players = Array.from(document.querySelectorAll("audio"));
players.forEach(a=>{
  a.volume=.7;
  a.addEventListener("play",()=>{if(!a.paused) players.forEach(b=>{if(b!==a)b.pause()})});
});
const preview=document.getElementById("preview"), choice=document.getElementById("choice");
const statusText=document.getElementById("status");
const profiles=Array.from(document.querySelectorAll(".profile"),row=>({
  tracks:Array.from(row.querySelectorAll("audio")), bag:[], previous:-1
}));
function draw(profile){
  const bag=profile.bag;
  if(!bag.length){
    bag.push(0,1,2);
    for(let i=bag.length-1;i>0;i--){
      const j=Math.floor(Math.random()*(i+1));
      [bag[i],bag[j]]=[bag[j],bag[i]];
    }
    if(bag[2]===profile.previous){
      const other=Math.floor(Math.random()*2);
      [bag[other],bag[2]]=[bag[2],bag[other]];
    }
  }
  profile.previous=bag.pop();
  return profile.previous;
}
function selectTrack(track){
  preview.pause();
  preview.src=track.getAttribute("src");
  statusText.textContent=track.getAttribute("aria-label");
}
choice.addEventListener("change",()=>selectTrack(profiles[choice.selectedIndex].tracks[1]));
document.getElementById("next").addEventListener("click",()=>{
  const profile=profiles[choice.selectedIndex];
  selectTrack(profile.tracks[draw(profile)]);
  preview.play().catch(error=>{
    if(error.name!=="AbortError") statusText.textContent="播放未启动，请使用下方播放器重试。";
  });
});
document.getElementById("shuffle").hidden=false;
</script>
</body></html>"""
    (directory / 'index.html').write_text(page, encoding='utf-8')
    (directory.parent / 'candidate-analysis.json').write_text(
        json.dumps({'revision': 8, 'baseline_revision': 7, 'browser_volume': .7,
                    'complete_assets_preserve_wav_bytes': True,
                    'isolated_layers_normalized': False, 'programmes': metrics}, indent=2),
        encoding='utf-8')


if __name__ == '__main__':
    parser = argparse.ArgumentParser()
    parser.add_argument('directory', type=Path)
    parser.add_argument('--baseline', type=Path, required=True)
    args = parser.parse_args()
    build(args.directory, args.baseline)
