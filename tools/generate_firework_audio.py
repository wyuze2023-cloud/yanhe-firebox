"""Generate original, deterministic mono spatial sound effects and desktop auditions.

Requires NumPy and SciPy. No recordings, downloaded assets or model services are used.
Program cues bake layers against the same Kotlin event constants as the visual renderer.
"""
from __future__ import annotations

import argparse
from fractions import Fraction
import hashlib
import html
import json
import math
from pathlib import Path
import re
import wave

import numpy as np
from scipy import signal

ROOT = Path(__file__).resolve().parents[1]
CONTENT = ROOT / "app/src/main/java/app/yanhe/fireworks/content"
OUTPUT_DIR = ROOT / "app/src/main/assets/audio"
SAMPLE_RATE = 48000
BASE_SEED = 238617937


def constant(filename, name):
    source = (CONTENT / filename).read_text(encoding="utf-8")
    return float(re.search(rf"const val {name} = ([0-9.]+)f", source)[1])


LAUNCH = constant("FireworkTiming.kt", "LaunchSeconds")
FADE = constant("FireworkTiming.kt", "FadeSeconds")
# End all programme audio at the last spatial reflection. The remaining
# visible embers are silent and need no PCM padding.
DURATION = constant("FireworkSoundProfile.kt", "EmberSeconds")
PEONY = constant("FireworkEventTiming.kt", "DoublePeonyDelay")
CROSS = constant("FireworkEventTiming.kt", "CrossetteDelay")
CROSS_STEP = constant("FireworkEventTiming.kt", "CrossetteStep")
CRACKLE = constant("FireworkEventTiming.kt", "CracklingDelay")
CRACKLE_STEP = constant("FireworkEventTiming.kt", "CracklingStep")
SALVO_DURATION = constant("FireworkSoundProfile.kt", "SalvoDurationSeconds")
EMBER_DURATION = DURATION
MAIN_LEVEL = constant("FireworkSoundProfile.kt", "MainLevel")
EMBER_LEVEL = constant("FireworkSoundProfile.kt", "EmberLevel")
NEAR_LEVEL = constant("FireworkSoundProfile.kt", "NearLevel")
FAR_LEVEL = constant("FireworkSoundProfile.kt", "FarLevel")
# Floral, falling, branching and halo families share four short foreground performances.
NEAR_FAMILY = (0, 1, 2, 3, 0, 2, 2, 1)
PROGRAM_NAMES = ("Peony", "Willow", "Chrysanthemum", "Halo", "Double peony", "Crossette", "Crackling", "Palm")
LOOPS = {
    "handheld_sparkle.wav": (4.4, 91021, "sparkle", .115),
    "handheld_flame.wav": (4.8, 91043, "flame", .145),
    "handheld_painting.wav": (5.2, 91059, "painting", .085),
    "handheld_starfall.wav": (4.8, 91073, "starfall", .115),
}


def noise(rng, n, low=50, high=10000, periodic=False):
    raw = rng.standard_normal(n)
    if periodic:
        f = np.fft.rfftfreq(n, 1 / SAMPLE_RATE)
        # Smooth spectral shoulders keep the circular texture free of filter edges.
        response = (1 - np.exp(-(f / low) ** 4)) * np.exp(-(f / high) ** 4)
        out = np.fft.irfft(np.fft.rfft(raw) * response, n=n)
    else:
        sos = signal.butter(2, [low, high], btype="bandpass", fs=SAMPLE_RATE, output="sos")
        out = signal.sosfilt(sos, raw)
    return out / max(float(np.std(out)), 1e-9)


def mix_at(dst, src, seconds, gain=1.0, wrap=False):
    start = round(seconds * SAMPLE_RATE)
    if wrap:
        indexes = (start + np.arange(len(src))) % len(dst)
        np.add.at(dst, indexes, src * gain)
    elif start < len(dst):
        if start < 0:
            src = src[-start:]
            start = 0
        count = min(len(src), len(dst) - start)
        dst[start:start + count] += src[:count] * gain


def impact(rng, duration=.42, weight=1.0, bright=1.0, depth=1.0):
    """A dry shell report. The pressure pulse and damped body share one onset.

    This is an original artistic model, not a blast-physics simulation. The
    random excitation is restricted to the report's short decay. Reflections
    are derived separately from this signal, without an independent noise bed.
    """
    t = np.arange(round(duration * SAMPLE_RATE)) / SAMPLE_RATE
    attack = 1 - np.exp(-t / .00019)
    tau = .0028 * weight * depth
    front = .90 * (1 - t / tau) * np.exp(-t / tau)
    snap = noise(rng, len(t), 850, 7600) * np.exp(-t / .0027) * .24 * bright
    body = noise(rng, len(t), 140, 2100) * np.exp(-t / (.044 * weight)) * .29
    pressure = noise(rng, len(t), 42, 210) * np.exp(-t / (.073 * weight * depth)) * .13 * depth
    out = attack * (front + snap + body + pressure)
    return out * np.clip((duration - t) / .035, 0, 1)


def shell_fragment(rng, length, weight=1.0, brightness=1.0):
    """A small damped pressure event with a variable, rounded leading edge."""
    t = np.arange(max(32, round(length * SAMPLE_RATE))) / SAMPLE_RATE
    tau = rng.uniform(.00065, .00125)
    front = .62 * (1 - t / tau) * np.exp(-t / tau)
    body = noise(rng, len(t), 420, 4200 * brightness)
    body *= np.exp(-t / (length * .19)) * .23
    out = (front + body) * (1 - np.exp(-t / .00030))
    return out * weight * np.clip((length - t) / .0015, 0, 1)


def grain(rng, length, tone=0):
    t = np.arange(max(16, round(length * SAMPLE_RATE))) / SAMPLE_RATE
    env = (1 - np.exp(-t / .0005)) * np.exp(-t / (length * .17))
    out = noise(rng, len(t), 1100, 10200) * .75
    if tone:
        out += .30 * np.sin(2 * np.pi * tone * t) + .12 * np.sin(2 * np.pi * tone * 2.73 * t)
    return out * env * np.minimum(1, (length - t) / .0015)


def shimmer(rng, duration, gain=.018):
    t = np.arange(round(duration * SAMPLE_RATE)) / SAMPLE_RATE
    out = np.zeros(len(t))
    # Sparse inharmonic modes give individual sparks identity without a fixed chord.
    for freq in (710, 1177, 1931, 3179):
        phase = rng.uniform(0, 2 * np.pi)
        out += gain * np.sin(2 * np.pi * freq * t + phase) * np.exp(-t / rng.uniform(.24, .58))
    return out * (1 - np.exp(-t / .018)) * np.minimum(1, (duration - t) / .07)


# Explicit event design keeps each type distinct and makes layer isolation exact.
# These are sound-design defaults, not measured properties of real fireworks.
PROGRAM_WEIGHTS = (1.0, 1.30, .88, .94, 1.06, .91, .84, 1.18)
FRAGMENT_COUNTS = (8, 16, 22, 5, 10, 8, 0, 12)
TAIL_ENDS = (.92, 1.23, .96, .80, 1.25, 1.22, 1.40, 1.15)
LAYER_KEYS = ("lift", "flight", "report", "reflections", "fragments")
PITCH_CENTS = (-50, 0, 50)

# A quiet core per shape remains available if the separate, shuffled flight fails.
LIFT_SPARKS = (
    (.163, .305, .458), (.205, .356), (.173, .216, .35, .466, .53), (.229, .473),
    (.16, .268, .417, .468), (.214, .33, .389, .506),
    (.158, .214, .303, .43, .492, .54), (.182, .323, .484),
)
ASCENT_NAMES = ("柔哨上扬", "双哨接力", "低风破空", "碎星连跳", "短哨冲顶", "回旋尾音")


def program_filename(index, cents=0):
    if not 0 <= index < len(PROGRAM_NAMES) or cents not in PITCH_CENTS:
        raise ValueError(f"Unknown programme profile/pitch: {index}/{cents}")
    stem = "firework" if index == 0 else f"firework-{index+1}"
    return stem + {-50: "-low", 0: "", 50: "-high"}[cents] + ".wav"


def ascent_filename(style, cents=0):
    if not 0 <= style < len(ASCENT_NAMES) or cents not in PITCH_CENTS:
        raise ValueError(f"Unknown ascent/pitch: {style}/{cents}")
    return f"ascent-{style+1}" + {-50: "-low", 0: "", 50: "-high"}[cents] + ".wav"


def pitch_event(samples, cents):
    """Change only the local waveform. Never retime a cue or its next onset."""
    if cents == 0:
        return samples
    # Rational approximation is within 0.01 cent for the two half-semitone steps.
    scale = Fraction(2 ** (-cents / 1200)).limit_denominator(512)
    out = signal.resample_poly(samples, scale.numerator, scale.denominator,
                               window=("kaiser", 8.6))
    # Keep zero-crossing attacks exact at the boundary of the FIR filter.
    out[0] = samples[0]
    return out


def ascent(layers, index, cents, lift_rng, flight_rng):
    """Launch thud, warm push and quiet air. Only the shuffled voice whistles."""
    ratio = 2 ** (cents / 1200)
    rng = np.random.default_rng(BASE_SEED + 5 * 820001 + index * 104729)
    lift = layers["lift"]
    flight = layers["flight"]
    mix_at(lift, pitch_event(impact(lift_rng, .18, .37, .28, .7), cents), .018, .27)
    # A low, hollow push bridges the launch and the first upward movement.
    t = np.arange(round(.205 * SAMPLE_RATE)) / SAMPLE_RATE
    push = noise(rng, len(t), 100 * ratio, 465 * ratio)
    mix_at(lift, push * np.sin(np.pi * t / .205) ** 1.4, .046, .032)

    # Crossfade two restricted bands as the pitch climbs. Reduce the wide
    # component to make space for the pitched detail without raising the hiss.
    start, end = .135, LAUNCH - .055
    p = np.arange(round((end - start) * SAMPLE_RATE)) / ((end - start) * SAMPLE_RATE)
    low_air = noise(flight_rng, len(p), 165 * ratio, 990 * ratio)
    high_air = noise(flight_rng, len(p), 490 * ratio, 1760 * ratio)
    air = low_air * np.cos(.5 * np.pi * p) + high_air * np.sin(.5 * np.pi * p)
    mix_at(flight, air * np.sin(np.pi * p) ** 1.55 * (1 - .28 * p), start, .034)
    for at in LIFT_SPARKS[index]:
        at *= LAUNCH / .65
        spark = shell_fragment(rng, rng.uniform(.013, .022), brightness=.65)
        mix_at(flight, pitch_event(spark, cents), at, rng.uniform(.050, .083))


def ascent_gesture(style, cents=0):
    """Six short, independent gestures. Their onsets never move with pitch."""
    ascent_filename(style, cents)
    rng = np.random.default_rng(BASE_SEED + 21997091 + 839 * style)
    out = np.zeros(round(LAUNCH * SAMPLE_RATE))

    # R12 contours were authored for 650 ms. Retime the envelopes and
    # onsets, keeping their Hz and the short spark transients intact.
    stretch = LAUNCH / .65

    def breathe(at, seconds, contour, level, air=.4):
        at, seconds = at * stretch, seconds * stretch
        # Different bends and breath ratios keep the soft whistle from becoming
        # a repeated musical note. Event-wise tuning retains the start times.
        p = np.arange(round(seconds * SAMPLE_RATE)) / (seconds * SAMPLE_RATE)
        hz = np.interp(p, np.linspace(0, 1, len(contour)), contour)
        hz *= np.interp(p, np.linspace(0, 1, 8), rng.uniform(.985, 1.015, 8))
        phase = np.cumsum(2 * np.pi * hz / SAMPLE_RATE)
        band = (np.sin(phase) * noise(rng, len(p), 25, 121)
                + np.cos(phase) * noise(rng, len(p), 23, 147))
        note = (1 - air) * np.sin(phase) + air * band
        mix_at(out, pitch_event(note * np.sin(np.pi * p) ** 1.45, cents), at, level)

    def puff(at, seconds, lo, hi, level):
        at, seconds = at * stretch, seconds * stretch
        p = np.arange(round(seconds * SAMPLE_RATE)) / (seconds * SAMPLE_RATE)
        air = noise(rng, len(p), lo, hi) * np.sin(np.pi * p) ** 1.65
        mix_at(out, pitch_event(air, cents), at, level)

    if style == 0:
        breathe(.192, .359, (470, 708, 912, 1050, 975), .050, .35)
    elif style == 1:
        breathe(.129, .176, (495, 692, 764), .051, .42)
        breathe(.337, .206, (728, 1070, 1230, 1150), .046, .39)
    elif style == 2:
        # A non-tonal, low sweeping pass leaves an occasional break from whistles.
        puff(.086, .265, 122, 515, .027)
        puff(.274, .273, 255, 872, .0235)
    elif style == 3:
        for n, at in enumerate((.128, .225, .308, .377, .435, .482, .522)):
            spark = shell_fragment(rng, rng.uniform(.018, .032), brightness=.56)
            mix_at(out, pitch_event(spark, cents), at * stretch, .174 - n * .010)
            puff(at, .063 - .003 * n, 290 + 70 * n, 975 + 104 * n, .026)
    elif style == 4:
        puff(.136, .156, 210, 760, .019)
        breathe(.350, .227, (590, 744, 1020, 1410, 1380), .053, .38)
    else:
        breathe(.137, .427, (505, 817, 958, 776, 663, 715), .043, .55)
    # Keep the ascending object quiet before the centre report. No playback-rate
    # modulation, time-stretch or sample-accurate cross-controller sync required.
    t = np.arange(len(out)) / SAMPLE_RATE
    return out * np.clip((LAUNCH - .045 - t) / .020, 0, 1)


def report_reflections(rng, direct, duration=.88, spread=1.0):
    """Sparse, increasingly damped copies of the original report.

    No feedback loop, fresh noise, periodic delay or sampled impulse response.
    Copies overlap. Later copies lose high frequencies and gradually decay.
    """
    out = np.zeros(round(duration * SAMPLE_RATE))
    taps = ((.031, .23), (.068, .21), (.116, .20), (.183, .19),
            (.276, .18), (.393, .12), (.535, .060))
    for i, (at, gain) in enumerate(taps):
        cutoff = 1900 * math.exp(-i * .17)
        filtered = signal.sosfilt(signal.butter(2, cutoff, fs=SAMPLE_RATE, output="sos"), direct)
        polarity = -1 if i in (2, 5) else 1
        mix_at(out, filtered, at * spread * rng.uniform(.94, 1.06),
               polarity * gain * rng.uniform(.88, 1.12))
    return out * np.clip((duration - np.arange(len(out)) / SAMPLE_RATE) / .060, 0, 1)


def program_layers(index, depth=1.0, *, cents=0, metadata=None):
    """Return five original stems at their final, shared linear mix gain.

    The centre pitch keeps the revision 7 report and decay intact. Other
    pitches shift individual events before scheduling them on the same clock.
    Secondary reports remain locked to the renderer's event constants.
    """
    if not 0 <= index < len(PROGRAM_NAMES) or cents not in PITCH_CENTS:
        raise ValueError(f"Unknown programme profile/pitch: {index}/{cents}")
    # Independent streams keep one layer's edits from silently altering another.
    streams = [np.random.default_rng(BASE_SEED + index * 104729 + k * 820001)
               for k in range(5)]
    layers = {key: np.zeros(round(DURATION * SAMPLE_RATE)) for key in LAYER_KEYS}
    lift_rng, flight_rng, report_rng, reflection_rng, fragment_rng = streams
    ascent(layers, index, cents, lift_rng, flight_rng)

    def report(duration, weight, brightness):
        return pitch_event(impact(report_rng, duration, weight, brightness, depth), cents)

    main = report(.44, PROGRAM_WEIGHTS[index], .84 if index in (1, 7) else 1.0)
    mix_at(layers["report"], main, LAUNCH)
    mix_at(layers["reflections"], report_reflections(
        reflection_rng, main, .98 if index in (1, 7) else .87,
        1.16 if index in (1, 7) else 1.0), LAUNCH)

    if index == 4:
        secondary = report(.32, .73, .85)
        mix_at(layers["report"], secondary, LAUNCH + PEONY, .64)
        mix_at(layers["reflections"], report_reflections(reflection_rng, secondary, .62, .72),
               LAUNCH + PEONY, .40)
    elif index == 5:
        for i in range(4):
            split = report(.17, .30 + .025 * i, .88)
            mix_at(layers["report"], split, LAUNCH + CROSS + CROSS_STEP * i, .29 - .025 * i)
    elif index == 6:
        # Five visually synchronized crackling groups, separated by quiet gaps.
        # The other seven types do not inherit this dense crackle treatment.
        for i in range(5):
            at = LAUNCH + CRACKLE + CRACKLE_STEP * i
            mix_at(layers["report"], report(.12, .27, 1.05), at, .20)
            for j in range(5 + (i % 2)):
                offset = j * .012 + fragment_rng.uniform(0, .005)
                fragment = shell_fragment(fragment_rng, fragment_rng.uniform(.014, .028), brightness=1.15)
                mix_at(layers["fragments"], pitch_event(fragment, cents),
                       at + offset, fragment_rng.uniform(.15, .28) * (1 - .065 * i))

    count = FRAGMENT_COUNTS[index]
    if count:
        # Stratified, irregular spacing gives discrete events without random piles.
        # Willow/Palm last longer and stay softer. Halo deliberately has less debris.
        start, end = .105, (.98 if index in (1, 7) else .66)
        step = (end - start) / count
        for i in range(count):
            age = start + (i + fragment_rng.uniform(.14, .86)) * step
            fade = math.exp(-age / (.90 if index in (1, 7) else .56))
            gain = fragment_rng.uniform(.18, .32) * fade
            if index in (1, 7): gain *= .76
            length = fragment_rng.uniform(.020, .042)
            fragment = shell_fragment(fragment_rng, length, brightness=.85 if index in (1, 7) else 1.0)
            mix_at(layers["fragments"], pitch_event(fragment, cents), LAUNCH + age, gain)

    cutoff = LAUNCH + TAIL_ENDS[index]
    times = np.arange(len(layers["report"])) / SAMPLE_RATE
    ending = np.clip((cutoff - times) / .080, 0, 1)
    for key in layers:
        # One causal cleanup filter per complete stem, followed by a smooth final
        # fade. Never subtract a whole-file mean that would fill silent gaps.
        layers[key] = signal.sosfilt(signal.butter(2, 32, btype="highpass",
                                                  fs=SAMPLE_RATE, output="sos"), layers[key])
        layers[key] *= ending
        if key in ("lift", "flight"):
            layers[key] *= np.clip((LAUNCH - .025 - times) / .030, 0, 1)
    summed = sum(layers.values())
    # Linear headroom only. No saturation, exciter, compressor or noise raising.
    gain = .77 / max(float(np.max(np.abs(summed))), 1e-9)
    if metadata is not None:
        metadata["linear_mix_gain"] = round(gain, 9)
        for label, lo, hi in (("flight_030_055", .30, .55),
                              ("report_first50ms", LAUNCH, LAUNCH + .050),
                              ("report_first100ms", LAUNCH, LAUNCH + .100)):
            window = summed[round(lo * SAMPLE_RATE):round(hi * SAMPLE_RATE)] * gain
            metadata[label + "_rms_dbfs"] = round(float(20 * np.log10(
                max(np.sqrt(np.mean(window * window)), 1e-12))), 3)
        metadata["measurement_domain"] = "Floating-point final mix before PCM16 quantization"
    return {key: value * gain for key, value in layers.items()}


def program(index, depth=1.0, *, cents=0):
    return sum(program_layers(index, depth, cents=cents).values())


def spatial_filename(profile, lane):
    if not 0 <= profile < len(PROGRAM_NAMES) or lane not in (1, 2, 3, 4):
        raise ValueError(f"Unknown companion: {profile}/{lane}")
    if lane == 3:
        return f"near-{NEAR_FAMILY[profile] + 1}.wav"
    if lane == 4:
        return f"far-{profile + 1}.wav"
    return f"ember-{profile + 1}-{lane}.wav"


def scattered_return(rng, duration, cutoff):
    """One soft, unpitched return with a darker end. No shared impulse response."""
    t = np.arange(round(duration * SAMPLE_RATE)) / SAMPLE_RATE
    pressure = noise(rng, len(t), 110, 440)
    edge = noise(rng, len(t), 490, cutoff)
    u = t / duration
    body = .74 * pressure * np.exp(-u * 4.5) + .52 * edge * np.exp(-u * 7.8)
    return body * (1 - np.exp(-t / .003)) * np.clip((duration - t) / .015, 0, 1)


def spatial_ember(profile, lane):
    """An independent mono object, not a speaker channel or a copy of the main.

    Leave the main transient alone. The spatial engine positions these two
    unpitched tracks for all three pitches, so playback speed always stays 1.
    """
    if lane not in (1, 2):
        raise ValueError("Embers use lanes 1 and 2")
    rng = np.random.default_rng(BASE_SEED + 9100033 + 1009 * profile + 701 * lane)
    x = np.zeros(round(EMBER_DURATION * SAMPLE_RATE))
    slow = profile in (1, 7)
    # Two short, softly gated eddies trail the moving launch without a hiss bed.
    for at in ((.163, .394) if lane == 1 else (.266, .461)):
        length = rng.uniform(.068, .104)
        t = np.arange(round(length * SAMPLE_RATE)) / SAMPLE_RATE
        air = noise(rng, len(t), 240 + 380 * at, 890 + 1250 * at)
        mix_at(x, air * np.sin(np.pi * t / length) ** 2, at, .014)

    # Interleave independent near and farther returns. Soft attacks keep the
    # tails tolerant of small differences between controller start times.
    offsets = (.052, .146, .282, .486) if lane == 1 else (.083, .205, .356, .592)
    for n, delay in enumerate(offsets):
        age = delay * (1.15 if slow else 1) + rng.uniform(-.004, .004)
        length = rng.uniform(.155, .22) * (1.22 if slow else 1)
        level = (.086, .064, .047, .027)[n] * (1.0 if lane == 1 else .93)
        mix_at(x, scattered_return(rng, length, 2150 - n * 370), LAUNCH + age, level)

    # Mid-air points follow distinct visual rhythms. An irregular doublet
    # occasionally splits off the leading spark, never a continuous rattle.
    def spark(age, level, brightness):
        length = rng.uniform(.018, .038)
        mix_at(x, shell_fragment(rng, length, brightness=brightness), LAUNCH + age, level)

    # Number per side, end time, spectral colour.
    count, end, colour = (
        (5, .84, .90), (9, 1.42, .67), (11, .94, .96), (4, .78, .76),
        (5, .98, .85), (3, .52, .95), (3, .44, .86), (7, 1.27, .75),
    )[profile]
    for i in range(count):
        u = (i + rng.uniform(.12, .88)) / count
        age = .116 + (end - .116) * (u ** (1.23 if slow else 1))
        gain = rng.uniform(.125, .225) * np.exp(-age / (1.03 if slow else .74))
        spark(age, gain, colour)
        if profile in (2, 7) and i % 3 == lane - 1:
            spark(age + rng.uniform(.019, .037), gain * .58, colour * .87)

    # Secondary reports live in the centre. Only their softer responses fan out.
    if profile == 4:
        age = PEONY + (.067 if lane == 1 else .122)
        mix_at(x, scattered_return(rng, .235, 1450), LAUNCH + age, .078)
        for n in range(3):
            spark(age + .14 + n * rng.uniform(.095, .127), .109 - n * .022, .79)
    elif profile in (5, 6):
        start, step, groups = (CROSS, CROSS_STEP, 4) if profile == 5 else (CRACKLE, CRACKLE_STEP, 5)
        for n in range(groups):
            near = n % 2 == lane - 1
            age = start + n * step + (.027 if near else .056)
            if profile == 5:
                mix_at(x, scattered_return(rng, .114, 1930), LAUNCH + age, .064 if near else .028)
            spark(age, .178 if near else .081, .91)
            if profile == 6 and near:
                spark(age + .038, .098, .83)
                spark(age + .065, .068, .73)

    x = signal.sosfilt(signal.butter(2, 78, btype="highpass", fs=SAMPLE_RATE, output="sos"), x)
    x[-4800:] *= np.linspace(1, 0, 4800)
    return x


def close_pass(rng, duration, centre, drop):
    """A narrow, shifting air resonance and a short break-up at its crest."""
    t = np.arange(round(duration * SAMPLE_RATE)) / SAMPLE_RATE
    p = t / duration
    # Smooth fly-by, with the spectral bend concentrated near closest approach.
    sweep = .5 + .5 * np.tanh((p - .48) * 5.2)
    drift = np.interp(p, np.linspace(0, 1, 6), rng.uniform(-.019, .019, 6))
    phase = np.cumsum(2 * np.pi * centre * (1 + drift - drop * sweep) / SAMPLE_RATE)
    # Independent quadratures broaden the peak without a constant pure tone.
    flutter = (np.sin(phase) * noise(rng, len(t), 18, 105)
               + np.cos(phase) * noise(rng, len(t), 27, 145))
    shell = noise(rng, len(t), 820, 2750)
    return (.67 * flutter + .34 * shell) * np.sin(np.pi * p) ** 2.4


def near_detail(family):
    """Short, dry gestures timed to the foreground object's rising and falling arc."""
    rng = np.random.default_rng(BASE_SEED + 13000019 + 367 * family)
    x = np.zeros(round(EMBER_DURATION * SAMPLE_RATE))
    # A compact launch response below the flight, followed by two dry ticks.
    mix_at(x, scattered_return(rng, .137, 1720), .043 + .004 * family, .111)
    for at, gain in ((.089, .179), (.156, .114)):
        mix_at(x, shell_fragment(rng, .021, brightness=.83), at + rng.uniform(0, .012), gain)
    # Each row contains independent passes with onset, duration, centre and bend.
    passes = (
        ((.195, .176, 1880, .26), (.511, .211, 1270, .37)),
        ((.277, .258, 1570, .34), (.663, .318, 1140, .45), (1.071, .18, 1010, .39)),
        ((.153, .106, 2190, .21), (.337, .138, 1840, .23), (.593, .157, 1610, .34)),
        ((.246, .201, 1760, .22), (.521, .169, 2030, .32)),
    )[family]
    for n, (age, duration, centre, drop) in enumerate(passes):
        sweep = close_pass(rng, duration, centre, drop)
        mix_at(x, sweep, LAUNCH + age, (.064, .048, .028)[n])
        # Breaks cluster around the fly-by rather than filling the gaps.
        for offset, gain in ((.13, .29), (.69, .188), (.79, .116)):
            at = LAUNCH + age + duration * offset + rng.uniform(-.007, .007)
            tick = shell_fragment(rng, rng.uniform(.018, .034), brightness=rng.uniform(.80, 1.06))
            mix_at(x, tick, at, gain * .88 * .77 ** n)
    # The foreground moves closer just as the main body is losing energy.
    # Counter its late swells in the asset, independent of the headset's
    # distance attenuation. The lower object gain also covers the lift.
    age = np.arange(len(x)) / SAMPLE_RATE - LAUNCH
    trim_db = np.interp(age, (0, .16, .42, .70, .96, 1.28), (0, .5, 1.8, 4.8, 8.5, 14.5))
    x *= 10 ** (-trim_db / 20)
    hp = signal.butter(2, 145, btype="highpass", fs=SAMPLE_RATE, output="sos")
    return signal.sosfilt(hp, x)


def diffuse_decay(rng, excitation, scale):
    """Sparse signed reflection taps excited only by the original report.

    The midrange fades first. The lower band connects the late returns so
    that isolated taps do not appear as separate new events in the tail.
    """
    response = np.zeros_like(excitation)
    for lo, hi, decay, gain in ((90, 510, .34, 1.), (510, 1620, .175, .57)):
        # One random reflection per millisecond, with no regular delay train.
        n = len(excitation)
        starts = np.arange(0, n, SAMPLE_RATE // 1000)
        at = starts + rng.integers(0, SAMPLE_RATE // 1000, len(starts))
        at = at[at < n]
        age = at / SAMPLE_RATE
        weights = (1 - np.exp(-age / .073)) ** 2 * np.exp(-age / (decay * scale))
        impulse = np.zeros(n)
        impulse[at] = weights * rng.choice((-1., 1.), len(at)) / np.linalg.norm(weights)
        band = signal.butter(2, [lo, hi], btype="bandpass", fs=SAMPLE_RATE, output="sos")
        response += gain * signal.fftconvolve(signal.sosfilt(band, excitation), impulse)[:n]
    return response


def far_return(profile, report):
    """A diffuse answer from behind the bloom, using only the original dry report.

    Irregular reflection clusters form a synthetic, profile-specific impulse
    response. No sampled room, repeated full-level echo, or persistent noise.
    """
    rng = np.random.default_rng(BASE_SEED + 17000011 + profile * 911)
    length = round(EMBER_DURATION * SAMPLE_RATE)
    result = np.zeros(length)
    onset = round(LAUNCH * SAMPLE_RATE)
    excitation = report[onset:length]
    # Timing is an artistic outdoor echo cue, not a tracking latency or measured room.
    delay = (.192, .238, .175, .212, .207, .168, .188, .229)[profile]
    scale = (1., 1.18, .94, .89, 1.04, .93, .96, 1.12)[profile]
    for n, (offset, width, cutoff, gain) in enumerate((
            (0., .105, 1180, .86), (.167, .175, 795, .48),
            (.375, .242, 520, .23), (.616, .281, 370, .105))):
        count = 27 + n * 25
        impulse = np.zeros(round(width * scale * SAMPLE_RATE))
        # Stratification keeps the echo from collapsing into a single slap.
        u = (np.arange(count) + rng.uniform(.06, .94, count)) / count
        taps = rng.choice((-1., 1.), count) * np.sin(np.pi * u) ** .7 * np.exp(-1.8 * u)
        impulse[(u * len(impulse)).astype(int)] = taps / np.linalg.norm(taps)
        damp = signal.butter(2, [68, cutoff / scale], btype="bandpass", fs=SAMPLE_RATE, output="sos")
        cloud = signal.fftconvolve(signal.sosfilt(damp, excitation), impulse)
        mix_at(result, cloud, LAUNCH + delay + offset * scale, gain)
    mix_at(result, diffuse_decay(rng, excitation, scale), LAUNCH + delay, 1.12)
    # Leave room for each staged reveal. One duck per group avoids pumping
    # at the much faster individual spark rate.
    stage = {4: (PEONY, PEONY), 5: (CROSS, CROSS + 3 * CROSS_STEP),
             6: (CRACKLE, CRACKLE + 4 * CRACKLE_STEP)}.get(profile)
    if stage:
        start, end = stage
        age = np.arange(length) / SAMPLE_RATE - LAUNCH
        result *= np.interp(age, (start - .065, start, end + .055, end + .20),
                            (1., .70, .70, 1.))
    # The later inner peony also feeds this reflection. Taper the second
    # return so it stays behind the following round.
    if profile == 4:
        result *= np.interp(age, (1.00, 1.20), (1., .80))
    # Suppress denormal FFT residue before the first return, and end on silence.
    result[:round((LAUNCH + delay) * SAMPLE_RATE)] = 0
    fade = np.clip((EMBER_DURATION - .025 - np.arange(length) / SAMPLE_RATE) / .30, 0, 1)
    result *= .5 - .5 * np.cos(np.pi * fade)
    # Limit both the strongest 20 ms and the first reflection's body.
    # No normalization based on the silent lead-in or the quiet ending.
    blocks = result.reshape(-1, round(SAMPLE_RATE * .020))
    hottest = np.max(np.sqrt(np.mean(blocks ** 2, axis=1)))
    early = result[onset + round(.16 * SAMPLE_RATE):onset + round(.40 * SAMPLE_RATE)]
    body = np.sqrt(np.mean(early ** 2))
    return result * min(.048 / max(hottest, 1e-10), .028 / max(body, 1e-10),
                        .185 / max(np.max(np.abs(result)), 1e-10))


def master(samples, peak):
    samples = samples - np.mean(samples)
    # Gentle saturation rounds rare grain overlaps, preserving transient contrast.
    out = np.tanh(samples * 1.12) / 1.12
    return out * (peak / max(np.max(np.abs(out)), 1e-9))


def loop_sound(duration, seed, kind, target_rms):
    rng = np.random.default_rng(seed)
    n = round(duration * SAMPLE_RATE)
    t = np.arange(n) / SAMPLE_RATE
    breath = 1 + .15 * np.sin(2 * np.pi * 3 * t / duration) + .08 * np.sin(2 * np.pi * 7 * t / duration)
    if kind == "flame":
        out = .105 * noise(rng, n, 90, 2200, True) + .030 * noise(rng, n, 1900, 7700, True)
        out *= breath * (1 + .10 * np.sin(2 * np.pi * 19 * t / duration))
        density = 34
    elif kind == "painting":
        out = .016 * noise(rng, n, 1300, 8000, True)
        for freq, amp in ((697, .022), (1151, .014), (1879, .008)):
            periodic_hz = round(freq * duration) / duration
            out += amp * np.sin(2 * np.pi * periodic_hz * t) * breath
        density = 26
    elif kind == "starfall":
        out = .034 * noise(rng, n, 800, 9000, True) * breath
        density = 95
    else:
        out = .045 * noise(rng, n, 1300, 9700, True) * breath
        density = 160
    for _ in range(round(density * duration)):
        start = rng.uniform(0, duration)
        length = rng.uniform(.004, .024)
        tone = rng.uniform(1300, 4700) if kind in ("painting", "starfall") else 0
        mix_at(out, grain(rng, length, tone), start, rng.uniform(.08, .31), wrap=True)
    if kind == "starfall":
        for i in range(12):
            mix_at(out, shimmer(rng, .38, .022), duration * i / 12, wrap=True)
    out -= np.mean(out)
    out *= target_rms / max(np.sqrt(np.mean(out ** 2)), 1e-9)
    out = np.tanh(out * 1.15) / 1.15
    if np.max(np.abs(out)) > .68:
        out *= .68 / np.max(np.abs(out))
    return out


def salvo():
    rng = np.random.default_rng(91037)
    n = round(SALVO_DURATION * SAMPLE_RATE)
    t = np.arange(n) / SAMPLE_RATE
    env = (1 - np.exp(-t / .0012)) * np.exp(-t / .026)
    out = env * (.22 * noise(rng, n, 180, 2400) + .12 * noise(rng, n, 2300, 10000))
    pressure_env = (1 - np.exp(-t / .0018)) * np.exp(-t / .037)
    phase = 2 * np.pi * (88 * t + 1.5 * (1 - np.exp(-t / .024)))
    out += (.39 * np.sin(phase) + .16 * np.sin(phase * 2)) * pressure_env
    out += .16 * noise(rng, n, 65, 230) * pressure_env
    for age in (.018, .042, .067):
        mix_at(out, grain(rng, .016), age, .065)
    out[-480:] *= np.linspace(1, 0, 480)
    return master(out, .61)


GROUND = {
    "fountain": (2, constant("FireworkSoundProfile.kt", "FountainSeconds"), .018),
    "candle": (3, constant("FireworkSoundProfile.kt", "CandleSeconds"), .029),
    "lance": (2, constant("FireworkSoundProfile.kt", "LanceSeconds"), .024),
}


def ground_sound(kind, take):
    """Two independent nozzles, one dry point source each. The stage supplies the room."""
    count, seconds, rms = GROUND[kind]
    assert 0 <= take < count
    rng = np.random.default_rng(BASE_SEED + 5100 + 10 * list(GROUND).index(kind) + take)
    t = np.arange(round(seconds * SAMPLE_RATE)) / SAMPLE_RATE
    n = len(t)
    pitch = 2 ** ((take - (count - 1) / 2) * .85 / 12)

    def sweep(start, end, decay):
        phase = end * t + (start - end) * decay * (1 - np.exp(-t / decay))
        return np.sin(2 * np.pi * pitch * phase)

    def grains(x, total, until, amount):
        for _ in range(total):
            onset = rng.uniform(.01, until)
            fragment = grain(rng, rng.uniform(.007, .033), rng.uniform(1600, 3800))
            mix_at(x, fragment, onset, amount * rng.uniform(.25, 1) ** 2)

    if kind == "fountain":
        # Loose golden grains in small clusters over the uneven burn of the jet.
        flow = np.interp(t, np.linspace(0, seconds, 33), rng.uniform(.48, 1.1, 33))
        x = (.18 * noise(rng, n, 260, 1250) + .09 * noise(rng, n, 1300, 4800)) * flow
        x *= (1 - np.exp(-t / .032)) * np.clip((1.15 - t) / .24, 0, 1)
        x += .38 * noise(rng, n, 130, 640) * np.exp(-t / .043)
        grains(x, 148, 1.25, 1.18)
        for center in (.16, .43, .73, .97):
            for _ in range(5):
                mix_at(x, shell_fragment(rng, rng.uniform(.014, .037)), center + rng.uniform(-.055, .055), .82)
    elif kind == "candle":
        # Short hollow tube puff followed by a rising trail. Each beat is triggered in Kotlin.
        x = .58 * sweep(365, 142, .023) * np.exp(-t / .029)
        x += .43 * noise(rng, n, 145, 960) * np.exp(-t / .035)
        x += .20 * noise(rng, n, 1250, 4700) * np.exp(-t / .012)
        wake = (1 - np.exp(-t / .036)) * np.exp(-t / .087)
        x += (.14 * noise(rng, n, 610, 2400) + .062 * sweep(730, 1320, .11)) * wake
        grains(x, 12, .19, .21)
    else:
        # A compact, pressurised column. The broad body blooms after the shell transient.
        pressure = (1 - np.exp(-t / .058)) * np.clip((.68 - t) / .21, 0, 1)
        turbulence = np.interp(t, np.linspace(0, seconds, 19), rng.uniform(.66, 1.12, 19))
        x = .32 * noise(rng, n, 133, 470) + .23 * noise(rng, n, 530, 1800)
        x += .11 * noise(rng, n, 1800, 3800) + .13 * sweep(250, 410, .15)
        x *= pressure * turbulence
        grains(x, 38, .615, .44)
    # A single early, filtered return avoids a long noise floor between rounds.
    reflected = signal.sosfilt(signal.butter(2, 1900, fs=SAMPLE_RATE, output="sos"), x)
    mix_at(x, reflected, .044 + .009 * take, .14)
    x = signal.sosfilt(signal.butter(2, 98, "highpass", fs=SAMPLE_RATE, output="sos"), x)
    x *= np.clip(t / .003, 0, 1) * np.clip((seconds - .008 - t) / .041, 0, 1)
    return x * (rms / np.sqrt(np.mean(x*x)))


def write_wav(path, samples):
    path.parent.mkdir(parents=True, exist_ok=True)
    pcm = np.round(np.clip(samples, -1, 1) * 32767).astype("<i2")
    with wave.open(str(path), "wb") as f:
        f.setnchannels(1)
        f.setsampwidth(2)
        f.setframerate(SAMPLE_RATE)
        f.writeframes(pcm.tobytes())


def read_wav(path):
    with wave.open(str(path), "rb") as f:
        assert (f.getnchannels(), f.getsampwidth(), f.getframerate()) == (1, 2, SAMPLE_RATE)
        return np.frombuffer(f.readframes(f.getnframes()), dtype="<i2").astype(float) / 32768


def metrics(path, samples, loop=False):
    # Four-times oversampling is an estimate, not a certified true-peak meter.
    true_peak = float(np.max(np.abs(signal.resample_poly(samples, 4, 1))))
    return {"file": path.name, "seconds": len(samples) / SAMPLE_RATE,
            "sample_peak_dbfs": round(20 * np.log10(max(np.max(np.abs(samples)), 1e-12)), 3),
            "estimated_true_peak_dbtp": round(20 * np.log10(max(true_peak, 1e-12)), 3),
            "rms_dbfs": round(20 * np.log10(max(np.sqrt(np.mean(samples ** 2)), 1e-12)), 3),
            "loop": loop, "boundary_step": round(float(abs(samples[0] - samples[-1])), 6) if loop else None,
            "sha256": hashlib.sha256(path.read_bytes()).hexdigest()}


def audible_clip(samples, duration=5.5, loop=True):
    n = round(duration * SAMPLE_RATE)
    if loop:
        out = np.tile(samples, math.ceil(n / len(samples)))[:n].copy()
    else:
        out = np.zeros(n)
        for at in np.arange(0, duration - .1, .11):
            mix_at(out, samples, at, .62)
    fade = round(.04 * SAMPLE_RATE)
    out[:fade] *= np.linspace(0, 1, fade)
    end = round(.30 * SAMPLE_RATE)
    out[-end:] *= np.linspace(1, 0, end)
    return out


def sequence(clips):
    gap = np.zeros(round(.65 * SAMPLE_RATE))
    return np.concatenate([part for clip in clips for part in (clip, gap)])


def matched_pair(old, new):
    # RMS-match identical-duration short audition examples. Do not label this LUFS.
    n = max(len(old), len(new))
    a, b = np.pad(old, (0, n - len(old))), np.pad(new, (0, n - len(new)))
    def rms(x): return max(np.sqrt(np.mean(x ** 2)), 1e-10)
    a, b = a * (.09 / rms(a)), b * (.09 / rms(b))
    gain = min(1, .78 / max(np.max(np.abs(a)), np.max(np.abs(b))))
    return a * gain, b * gain


def auditions(directory, assets, baseline, baseline_revision=1):
    directory.mkdir(parents=True, exist_ok=True)
    files = []
    program_demo = sequence([assets["firework.wav"], assets["firework-5.wav"], assets["firework-6.wav"], assets["firework-7.wav"]])
    write_wav(directory / "01-program-new.wav", program_demo)
    files.append(("Programme layers and secondary bursts", "01-program-new.wav"))
    handheld = ["handheld_sparkle.wav", "handheld_salvo.wav", "handheld_flame.wav", "handheld_painting.wav", "handheld_starfall.wav"]
    clips = [audible_clip(assets[name], loop=name != "handheld_salvo.wav") for name in handheld]
    write_wav(directory / "02-five-handheld-new.wav", sequence(clips))
    files.append(("Fairy wand / Gatling / flame fan / painting / starfall", "02-five-handheld-new.wav"))
    for i, (label, filename) in enumerate(zip(PROGRAM_NAMES, ["firework.wav"] + [f"firework-{i}.wav" for i in range(2, 9)])):
        target = f"program-{i+1:02d}.wav"
        write_wav(directory / target, assets[filename]);files.append((label, target))
    for name, clip in zip(handheld, clips):
        target = "demo-" + name
        write_wav(directory / target, clip);files.append((name, target))
    if baseline and (baseline / "firework.wav").exists():
        # Same two shapes and the same launch spacing on both sides.
        names = ("firework.wav", "firework-2.wav")
        old = sequence([np.pad(read_wav(baseline / name),
                       (0, len(assets[name]) - len(read_wav(baseline / name)))) for name in names])
        new = sequence([assets[name] for name in names])
        a, b = matched_pair(old, new)
        for label, filename, samples in (("A - previous programme", "03-A-previous.wav", a), ("B - revised programme", "03-B-revised.wav", b)):
            write_wav(directory / filename, samples);files.append((label, filename))
        if baseline_revision == 2:
            # Both sides use the same event cadence and the same 0.20-second asset contract.
            a, b = matched_pair(audible_clip(read_wav(baseline / "handheld_salvo.wav"), loop=False), clips[1])
        else:
            old_clips = []
            for name in ("handheld_sparkle.wav", "handheld_salvo.wav"):
                raw = read_wav(baseline / name)
                # Revision 1 had a 1.12-second stop/restart pattern.
                cycle = raw[:round(1.12 * SAMPLE_RATE)]
                old_clips.append(audible_clip(cycle))
            a, b = matched_pair(sequence(old_clips), sequence(clips[:2]))
        for label, filename, samples in (("A - previous handheld", "04-A-previous.wav", a), ("B - revised handheld", "04-B-revised.wav", b)):
            write_wav(directory / filename, samples);files.append((label, filename))
    if baseline_revision == 2 and baseline:
        labels = {
            "03-A-previous.wav": "A · 上一版主爆与垂柳",
            "03-B-revised.wav": "B · 低频加强主爆与垂柳",
            "04-A-previous.wav": "A · 上一版加特林连续发射",
            "04-B-revised.wav": "B · 低频加强加特林连续发射",
        }
        files = sorted(files, key=lambda item: (0 if item[1] in labels else 1))
        files = [(labels.get(filename, label), filename) for label, filename in files]
    cards = "\n".join(f'<section><h2>{html.escape(label)}</h2><audio controls preload="none" src="{filename}"></audio></section>' for label, filename in files)
    page = '<!doctype html><html lang="zh-CN"><meta charset="utf-8"><title>Yanhuo audio audition</title><style>body{background:#10141f;color:#edf3ff;font:17px system-ui;max-width:900px;margin:40px auto;padding:24px}section{background:#1c2638;padding:16px;margin:16px 0;border-radius:12px}h2{font-size:18px}audio{width:100%}p{line-height:1.8}</style><h1>烟火造梦师 · 原创音效试听</h1><p>先调低音量。A/B 使用整段 RMS 匹配和共同峰值余量，仍需人工核对感知响度。桌面试听用于音色与节奏选择，空间定位和头显听感留待 12 月 18 日。</p><p>五种手持的顺序为仙女棒、加特林、火焰折扇、光绘、星瀑。程序试听依次为主爆、双层牡丹、十字分裂、噼啪。此页播放干声，没有模拟头显混响与距离衰减。</p>' + cards + '</html>'
    if baseline_revision == 2:
        page = page.replace("烟火造梦师 · 原创音效试听", "烟火造梦师 · 低频冲击修订第 3 版")
        page = page.replace("<p>先调低音量。", "<p>最上方两组 A/B 对比上一版与本次低频增强版。加特林两侧均按 110 毫秒间隔触发。每组使用整段 RMS 匹配，并共用峰值余量。四种持续手持音色保持原样。</p><p>先调低音量。")
    # Avoid unintended summing when switching between A and B on the audition page.
    page = page.replace('</html>', '<script>document.querySelectorAll("audio").forEach(a=>a.addEventListener("play",()=>document.querySelectorAll("audio").forEach(b=>{if(b!==a)b.pause()})))</script></html>')
    (directory / "index.html").write_text(page, encoding="utf-8")


def main():
    parser = argparse.ArgumentParser()
    parser.add_argument("--output-dir", type=Path, default=OUTPUT_DIR)
    parser.add_argument("--audition-dir", type=Path)
    parser.add_argument("--baseline-dir", type=Path)
    parser.add_argument("--baseline-revision", type=int, choices=(1, 2), default=1,
                        help="Select the previous handheld playback contract for A/B auditions.")
    parser.add_argument("--program-only", action="store_true",
                        help="Preserve all existing handheld WAV bytes and regenerate only programme cues.")
    args = parser.parse_args()
    assets, program_design, dry_reports = {}, [], []
    for i in range(len(PROGRAM_NAMES)):
        for cents in PITCH_CENTS:
            filename = program_filename(i, cents)
            design = {"file": filename, "name": PROGRAM_NAMES[i], "profile": i, "pitch_cents": cents}
            layers = program_layers(i, cents=cents, metadata=design)
            assets[filename] = sum(layers.values())
            if cents == 0:
                dry_reports.append(layers["report"])
            program_design.append(design)
    companions = []
    for profile in range(len(PROGRAM_NAMES)):
        for lane in (1, 2, 3, 4):
            filename = spatial_filename(profile, lane)
            if lane in (1, 2):
                assets[filename] = spatial_ember(profile, lane)
            elif lane == 3:
                if filename not in assets:
                    assets[filename] = near_detail(NEAR_FAMILY[profile])
            else:
                assets[filename] = far_return(profile, dry_reports[profile])
            companions.append({"profile": profile, "lane": lane, "file": filename})
    gestures = []
    for style, label in enumerate(ASCENT_NAMES):
        for cents in PITCH_CENTS:
            filename = ascent_filename(style, cents)
            assets[filename] = ascent_gesture(style, cents)
            gestures.append({"file": filename, "style": style, "name": label, "pitch_cents": cents})
    for filename, profile in LOOPS.items():
        assets[filename] = read_wav(args.output_dir / filename) if args.program_only else loop_sound(*profile)
    assets["handheld_salvo.wav"] = read_wav(args.output_dir / "handheld_salvo.wav") if args.program_only else salvo()
    for kind, (count, _, _) in GROUND.items():
        for take in range(count):
            assets[f"ground-{kind}-{take+1}.wav"] = ground_sound(kind, take)
    report = []
    for filename, samples in assets.items():
        path = args.output_dir / filename
        if not (args.program_only and filename.startswith("handheld")):
            write_wav(path, samples)
        report.append(metrics(path, read_wav(path), filename in LOOPS))
    manifest = {"generator": "Original synthesis, revision 14. Paired ground effects with unchanged R13 main and handheld clips.", "sample_rate": SAMPLE_RATE,
                "channels": 1, "seed": BASE_SEED, "event_seconds_after_burst": {
                    "double_peony": [PEONY], "crossette": [CROSS + i * CROSS_STEP for i in range(4)],
                    "crackling": [CRACKLE + i * CRACKLE_STEP for i in range(5)]},
                "programme_mix": program_design,
                "ascent_mix": {"seconds": LAUNCH, "level": MAIN_LEVEL, "objects": gestures},
                "spatial_mix": {"main_level": MAIN_LEVEL, "ember_level": EMBER_LEVEL,
                                "near_level": NEAR_LEVEL, "far_level": FAR_LEVEL,
                                "ember_seconds": EMBER_DURATION, "objects": companions},
                "handheld_generation": "Existing WAV bytes preserved" if args.program_only else "Regenerated with unchanged revision 3 synthesis",
                "pcm_bytes": sum(len(x) * 2 for x in assets.values()), "assets": report}
    (args.output_dir / "manifest.json").write_text(json.dumps(manifest, indent=2) + "\n", encoding="utf-8")
    if args.audition_dir:
        auditions(args.audition_dir, assets, args.baseline_dir, args.baseline_revision)
    print(json.dumps(manifest, indent=2))


if __name__ == "__main__":
    main()
