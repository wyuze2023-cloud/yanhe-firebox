"""Synthesize the original mono firework cue using deterministic noise and oscillators."""

import math
from pathlib import Path
import random
import re
import struct
import wave


ROOT = Path(__file__).resolve().parents[1]
TIMING = ROOT / "app/src/main/java/app/yanhe/fireworks/content/FireworkTiming.kt"
OUTPUT_DIR = ROOT / "app/src/main/assets/audio"
SAMPLE_RATE = 48000
VARIATIONS = (
    {"pitch": 1.0, "crackles": 92, "body": 0.72, "rumble": 0.70, "thump": 42.0, "filter": 0.07},
    {"pitch": 0.82, "crackles": 68, "body": 0.58, "rumble": 0.88, "thump": 34.0, "filter": 0.05},
    {"pitch": 1.14, "crackles": 126, "body": 0.84, "rumble": 0.52, "thump": 56.0, "filter": 0.09},
    {"pitch": 0.94, "crackles": 104, "body": 0.62, "rumble": 0.78, "thump": 48.0, "filter": 0.06},
)


def synthesize(variation_index, variation):
    timing = TIMING.read_text(encoding="utf-8")
    launch = float(re.search(r"LaunchSeconds = ([0-9.]+)f", timing)[1])
    fade = float(re.search(r"FadeSeconds = ([0-9.]+)f", timing)[1])
    duration = launch + fade
    rng = random.Random(238617937 + variation_index * 104729)
    samples = [0.0] * round(duration * SAMPLE_RATE)
    low_noise = 0.0
    phase = 0.0
    for index in range(len(samples)):
        time = index / SAMPLE_RATE
        noise = rng.uniform(-1.0, 1.0)
        low_noise += variation["filter"] * (noise - low_noise)
        if time < launch:
            progress = time / launch
            phase += 2 * math.pi * variation["pitch"] * (430 + 1100 * progress**1.6) / SAMPLE_RATE
            envelope = math.sin(math.pi * progress) ** 0.7
            samples[index] = envelope * (0.13 * (noise - low_noise) + 0.025 * math.sin(phase))
        else:
            age = time - launch
            attack = min(1.0, age / 0.003)
            body = variation["body"] * noise * math.exp(-age / 0.075)
            rumble = variation["rumble"] * low_noise * math.exp(-age / 0.36)
            thump_phase = 2 * math.pi * (
                variation["thump"] * age + 4.8 * (1 - math.exp(-age / 0.12))
            )
            thump = 0.40 * math.sin(thump_phase) * math.exp(-age / 0.19)
            air = 0.045 * (noise - low_noise) * math.exp(-age / 0.65)
            samples[index] = attack * (body + rumble + thump + air)

    # Short, independently timed sparks form the fading crackle after the impact.
    for _ in range(variation["crackles"]):
        offset = rng.uniform(0.035, fade - 0.15)
        start = round((launch + offset) * SAMPLE_RATE)
        length = round(rng.uniform(0.003, 0.015) * SAMPLE_RATE)
        gain = rng.uniform(0.06, 0.18) * math.exp(-offset / 0.8)
        for index in range(length):
            envelope = math.sin(math.pi * index / length) ** 2
            samples[start + index] += gain * envelope * rng.uniform(-1.0, 1.0)

    peak = max(abs(value) for value in samples)
    pcm = bytearray()
    for index, value in enumerate(samples):
        remaining = (len(samples) - 1 - index) / SAMPLE_RATE
        end_fade = min(1.0, remaining / 0.09)
        pcm.extend(struct.pack("<h", round(value / peak * 0.82 * end_fade * 32767)))
    OUTPUT_DIR.mkdir(parents=True, exist_ok=True)
    output_path = OUTPUT_DIR / ("firework.wav" if variation_index == 0 else f"firework-{variation_index + 1}.wav")
    with wave.open(str(output_path), "wb") as output:
        output.setnchannels(1)
        output.setsampwidth(2)
        output.setframerate(SAMPLE_RATE)
        output.writeframes(pcm)
    print(f"{output_path} | mono PCM16 | {SAMPLE_RATE} Hz | {duration:.3f} s | burst {launch:.3f} s")


def synthesize_handheld(filename, seed, sparkle_density, hiss_gain, pop_gain, pitch_hz):
    duration = 1.20
    rng = random.Random(seed)
    total = round(duration * SAMPLE_RATE)
    samples = [0.0] * total
    low_noise = 0.0
    phase = 0.0
    for index in range(total):
        noise = rng.uniform(-1.0, 1.0)
        low_noise += 0.08 * (noise - low_noise)
        high_noise = noise - low_noise
        phase += 2 * math.pi * pitch_hz / SAMPLE_RATE
        samples[index] = hiss_gain * high_noise + 0.04 * math.sin(phase) * (0.6 + 0.4 * low_noise)

    for _ in range(sparkle_density):
        start = rng.randrange(0, max(1, total - round(0.014 * SAMPLE_RATE)))
        length = round(rng.uniform(0.002, 0.011) * SAMPLE_RATE)
        gain = rng.uniform(0.18, 0.42) * pop_gain
        for offset in range(length):
            env = math.sin(math.pi * offset / length) ** 2
            samples[start + offset] += gain * env * rng.uniform(-1.0, 1.0)

    peak = max(abs(value) for value in samples) or 1.0
    pcm = bytearray()
    fade_samples = round(0.04 * SAMPLE_RATE)
    for index, value in enumerate(samples):
        fade_in = min(1.0, index / fade_samples)
        fade_out = min(1.0, (total - 1 - index) / fade_samples)
        pcm.extend(struct.pack("<h", round(value / peak * 0.72 * fade_in * fade_out * 32767)))
    OUTPUT_DIR.mkdir(parents=True, exist_ok=True)
    output_path = OUTPUT_DIR / filename
    with wave.open(str(output_path), "wb") as output:
        output.setnchannels(1)
        output.setsampwidth(2)
        output.setframerate(SAMPLE_RATE)
        output.writeframes(pcm)
    print(f"{output_path} | mono PCM16 | {SAMPLE_RATE} Hz | {duration:.3f} s | handheld")


if __name__ == "__main__":
    for index, variation in enumerate(VARIATIONS):
        synthesize(index, variation)
    synthesize_handheld("handheld_sparkle.wav", 91021, sparkle_density=160, hiss_gain=0.22, pop_gain=0.95, pitch_hz=520.0)
    synthesize_handheld("handheld_salvo.wav", 91037, sparkle_density=110, hiss_gain=0.34, pop_gain=1.25, pitch_hz=240.0)
