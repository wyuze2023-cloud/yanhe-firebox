"""Measure local reference WAVs without using their samples in synthesis.

The strongest separated RMS peaks are candidate acoustic events, not manually
identified shells. Other fireworks, voices, microphone limiting and echoes can
occupy the same windows. Statistics are descriptive of these recordings only.
"""
import argparse
import json
from pathlib import Path

import numpy as np
from scipy import signal

import generate_firework_audio as audio


def describe(x, start):
    n = len(x)
    power = np.abs(np.fft.rfft(x * np.hanning(n))) ** 2
    hz = np.fft.rfftfreq(n, 1 / audio.SAMPLE_RATE)
    bands = [(35, 120), (120, 500), (500, 2000), (2000, 10000)]
    energies = np.array([power[(hz >= lo) & (hz < hi)].sum() for lo, hi in bands])
    frame = 240
    rms = np.sqrt(np.mean(x[:len(x)//frame*frame].reshape(-1, frame) ** 2, axis=1))
    active = np.where(rms >= rms.max() * .1)[0]
    # Wiener spectral flatness over 80-400 Hz exposes persistent tonal bass.
    f, p = signal.welch(x, audio.SAMPLE_RATE, nperseg=min(4096, n))
    low = p[(f >= 80) & (f < 400)] + 1e-20
    return {"start_s": round(float(start), 4), "window_s": n / audio.SAMPLE_RATE,
            "crest_db": round(float(20*np.log10(max(abs(x))/max(np.sqrt(np.mean(x*x)), 1e-12))), 3),
            "band_energy_fraction": {f"{lo}-{hi}": round(float(e/energies.sum()), 4)
                                     for (lo, hi), e in zip(bands, energies)},
            "low_band_spectral_flatness": round(float(np.exp(np.mean(np.log(low)))/np.mean(low)), 4),
            "last_frame_above_peak_minus20db_s": round(float(active[-1]*.005), 3) if len(active) else None}


def analyze(path):
    x = audio.read_wav(path)
    frame = 240
    rms = np.sqrt(np.mean(x[:len(x)//frame*frame].reshape(-1, frame)**2, axis=1))
    peaks, _ = signal.find_peaks(rms, distance=250, prominence=max(rms)*.06)
    selected = sorted(peaks, key=lambda p: rms[p], reverse=True)[:6]
    windows = []
    for peak in selected:
        onset = peak
        while onset > max(0, peak-30) and rms[onset-1] >= rms[peak]*.16:
            onset -= 1
        start = max(0, onset*frame-48)
        clip = x[start:start+round(.45*audio.SAMPLE_RATE)]
        if len(clip) == round(.45*audio.SAMPLE_RATE): windows.append(describe(clip, start/audio.SAMPLE_RATE))
    return {"file": path.name, "duration_s": len(x)/audio.SAMPLE_RATE,
            "method": "Six strongest RMS peaks at least 1.25 s apart, 450 ms windows from estimated onset",
            "candidate_events": windows}


if __name__ == "__main__":
    parser = argparse.ArgumentParser()
    parser.add_argument("directory", type=Path)
    args = parser.parse_args()
    print(json.dumps([analyze(p) for p in sorted(args.directory.glob('*.wav'))], indent=2))
