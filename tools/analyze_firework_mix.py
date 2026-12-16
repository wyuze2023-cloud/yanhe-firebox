"""Compare main-firework assets and isolated stems without judging sound quality.

All scalar energy measurements use rectangular sample windows. The diagnostic
spectrogram uses local Hann STFT windows with one shared dBFS colour scale.
No recording is used as synthesis material, and no audio is written here.
"""
from __future__ import annotations

import argparse
import hashlib
import json
from pathlib import Path

import numpy as np
from scipy import signal

import generate_firework_audio as audio


RATE = audio.SAMPLE_RATE
NAMES = ["firework.wav"] + [f"firework-{i}.wav" for i in range(2, 9)]
WINDOWS = {
    "flight_030_055": (.30, .55),
    "report_first20ms": (audio.LAUNCH, audio.LAUNCH+.020),
    "report_first50ms": (audio.LAUNCH, audio.LAUNCH+.050),
    "report_first100ms": (audio.LAUNCH, audio.LAUNCH+.100),
    "tail_100_200ms": (audio.LAUNCH+.100, audio.LAUNCH+.200),
    "tail_200_400ms": (audio.LAUNCH+.200, audio.LAUNCH+.400),
    "tail_400_800ms": (audio.LAUNCH+.400, audio.LAUNCH+.800),
}


def db(value):
    return float(20*np.log10(max(float(value), 1e-12)))


def rms(x):
    return float(np.sqrt(np.mean(x*x))) if len(x) else 0.0


def clip(x, lo, hi):
    return x[round(lo*RATE):round(hi*RATE)]


def sha(path):
    return hashlib.sha256(path.read_bytes()).hexdigest()


def measure(x):
    """One-sided Parseval energy with no analysis taper and no de-meaning."""
    n = len(x)
    p = np.abs(np.fft.rfft(x))**2/n**2
    if n % 2:
        p[1:] *= 2
    else:
        p[1:-1] *= 2
    hz = np.fft.rfftfreq(n, 1/RATE)
    high = float(p[(hz >= 3000) & (hz < 10000)].sum())
    audible = float(p[(hz >= 40) & (hz < 10000)].sum())
    level = rms(x)
    peak = float(np.max(np.abs(x)))
    true_peak = float(np.max(np.abs(signal.resample_poly(x, 4, 1))))
    return {"samples": n, "rms_dbfs": round(db(level), 4),
            "sample_peak_dbfs": round(db(peak), 4),
            "estimated_4x_true_peak_dbtp": round(db(true_peak), 4),
            "high_3000_10000_mean_square": high,
            "high_3000_10000_rms_dbfs": round(db(np.sqrt(high)), 4),
            "high_fraction_of_40_10000": round(high/max(audible, 1e-24), 6),
            "crest_db": round(db(peak/max(level, 1e-12)), 4)}


def envelopes(x):
    frames = x[:len(x)//480*480].reshape(-1, 480)
    return {"frame_ms": 10, "start_s": 0,
            "rms_dbfs": np.round(20*np.log10(np.maximum(np.sqrt(np.mean(frames**2, axis=1)), 1e-12)), 4).tolist(),
            "peak_dbfs": np.round(20*np.log10(np.maximum(np.max(np.abs(frames), axis=1), 1e-12)), 4).tolist()}


def event_times(index):
    if index == 4:
        return [audio.PEONY]
    if index == 5:
        return [audio.CROSS + i*audio.CROSS_STEP for i in range(4)]
    if index == 6:
        return [audio.CRACKLE + i*audio.CRACKLE_STEP for i in range(5)]
    return []


def compare(old, new):
    before, after = measure(old), measure(new)
    return {"r6": before, "r7": after,
            "delta_r7_minus_r6_db": {
                key: round(after[key]-before[key], 4)
                for key in ("rms_dbfs", "sample_peak_dbfs", "estimated_4x_true_peak_dbtp", "high_3000_10000_rms_dbfs")}}


def plot(old, new, destination):
    import matplotlib
    matplotlib.use("Agg")
    from matplotlib import pyplot as plt

    fig, axes = plt.subplots(3, 2, figsize=(13, 9), sharex=True, constrained_layout=True)
    for col, (label, x) in enumerate((("r6", old), ("r7", new))):
        part = clip(x, 0, 2)
        t = np.arange(len(part))/RATE
        axes[0, col].plot(t, part, color="#263f70", linewidth=.45)
        axes[0, col].set_ylim(-.8, .8)
        axes[0, col].set_title(f"Peony {label} / original PCM gain")
        axes[0, col].set_ylabel("Amplitude (full scale)")
        env = envelopes(part)
        et = np.arange(len(env["rms_dbfs"]))* .010 + .005
        axes[1, col].plot(et, env["rms_dbfs"], color="#263f70", linewidth=1)
        axes[1, col].set_ylim(-95, -10)
        axes[1, col].set_ylabel("10-ms RMS dBFS")
        f, st, z = signal.stft(part, RATE, window="hann", nperseg=1024,
                             noverlap=896, boundary=None, padded=False)
        spectrum = 20*np.log10(np.maximum(np.abs(z), 1e-7))
        mesh = axes[2, col].pcolormesh(st, f, spectrum, shading="auto",
                                     vmin=-100, vmax=-25, cmap="magma")
        axes[2, col].set_ylim(50, 10000)
        axes[2, col].set_yscale("log")
        axes[2, col].set_ylabel("Hz")
        axes[2, col].set_xlabel("Seconds from cue start")
        for row in range(3):
            axes[row, col].set_xlim(0, 2)
            axes[row, col].axvline(audio.LAUNCH, color="#3baf8b", linewidth=.8, alpha=.8)
        fig.colorbar(mesh, ax=axes[2, col], label="STFT |Z| dBFS, shared scale")
    fig.suptitle("Diagnostic only / no loudness matching / burst at 0.65 s\nScalar metrics use rectangular windows. Local STFT uses Hann windows.")
    fig.savefig(destination, dpi=150)
    plt.close(fig)


def main():
    parser = argparse.ArgumentParser()
    parser.add_argument("--baseline", type=Path, required=True)
    parser.add_argument("--output", type=Path, required=True)
    args = parser.parse_args()
    results = []
    for index, name in enumerate(NAMES):
        old_path, new_path = args.baseline/name, audio.OUTPUT_DIR/name
        old, new = audio.read_wav(old_path), audio.read_wav(new_path)
        layers = audio.program_layers(index)
        summed = sum(layers.values())
        quantized = np.round(np.clip(summed, -1, 1)*32767)/32768
        windows = {key: compare(clip(old, lo, hi), clip(new, lo, hi))
                   for key, (lo, hi) in WINDOWS.items()}
        secondary = []
        for at in event_times(index):
            lo, hi = audio.LAUNCH+at, audio.LAUNCH+at+.030
            secondary.append({"seconds_after_burst": at,
                              "first30ms": compare(clip(old, lo, hi), clip(new, lo, hi))})
        results.append({"file": name, "name": audio.PROGRAM_NAMES[index],
                        "r6_sha256": sha(old_path), "r7_sha256": sha(new_path),
                        "whole": compare(old, new), "windows": windows,
                        "secondary_events": secondary,
                        "r7_layers_float": {key: measure(value) for key, value in layers.items()},
                        "layer_float_sum_to_asset_max_absolute_error": float(np.max(np.abs(summed-new))),
                        "quantized_layer_sum_to_asset_max_absolute_error": float(np.max(np.abs(quantized-new))),
                        "envelope_10ms": {"r6": envelopes(old), "r7": envelopes(new)}})
    handheld = []
    for path in sorted(args.baseline.glob("handheld*.wav")):
        current = audio.OUTPUT_DIR/path.name
        handheld.append({"file": path.name, "r6_sha256": sha(path), "r7_sha256": sha(current),
                         "byte_identical": path.read_bytes() == current.read_bytes()})
    payload = {"method": "48 kHz mono PCM. All scalar windows rectangular, no de-meaning or taper. High band absolute mean-square from one-sided Parseval FFT, fraction uses 40 Hz to 10 kHz denominator. True peak is a 4x polyphase estimate. Secondary event windows cover first 30 ms.",
               "limitations": "Signal measurements only, no listening or device validation. Ratios do not establish perceptual noise, sound quality or perceived loudness. Isolated stems are floating point at final shared gain. Asset PCM uses round(x*32767)/32768, so floating-point stem sums retain a small quantization difference.",
               "generator_sha256": sha(Path(audio.__file__)),
               "programmes": results, "handheld": handheld}
    args.output.parent.mkdir(parents=True, exist_ok=True)
    args.output.write_text(json.dumps(payload, indent=2)+"\n", encoding="utf-8")
    destination = args.output.with_name("r6-r7-peony-diagnostic.png")
    plot(audio.read_wav(args.baseline/NAMES[0]), audio.read_wav(audio.OUTPUT_DIR/NAMES[0]), destination)
    print(f"Wrote {args.output} and {destination}")


if __name__ == "__main__":
    main()
