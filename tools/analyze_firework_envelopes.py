"""Read-only reference envelope statistics. No waveform export or synthesis.

Rectangular-window energy spectra preserve the contribution of brief attacks.
Detected events are acoustic candidates, not manually classified fireworks.
"""
from __future__ import annotations

import argparse
import json
from pathlib import Path
import wave

import numpy as np
from scipy import signal


RATE = 48000


def read(path):
    with wave.open(str(path), "rb") as clip:
        assert (clip.getnchannels(), clip.getsampwidth(), clip.getframerate()) == (1, 2, RATE)
        return np.frombuffer(clip.readframes(clip.getnframes()), dtype="<i2").astype(float) / 32768


def rms(x):
    return float(np.sqrt(np.mean(x*x))) if len(x) else 0.0


def db(value):
    return float(20*np.log10(max(value, 1e-12)))


def segment(x, start, lo, hi):
    return x[max(0, start + round(lo*RATE)):max(0, start + round(hi*RATE))]


def spectrum(x):
    # De-mean only. A whole-event Hann would de-emphasize the attack at its edge.
    if not len(x):
        return {}
    power = np.abs(np.fft.rfft(x - np.mean(x)))**2
    hz = np.fft.rfftfreq(len(x), 1/RATE)
    total = max(float(power[(hz >= 40) & (hz < 10000)].sum()), 1e-20)
    return {f"{lo}-{hi}": round(float(power[(hz >= lo) & (hz < hi)].sum()/total), 5)
            for lo, hi in ((40, 150), (150, 500), (500, 3000), (3000, 10000))}


def describe(x, peak):
    # Estimate onset within 40 ms before a strong peak by 1-ms power threshold.
    # A noisy environment or multi-report shell can make this onset ambiguous.
    frame = 48
    power = np.sqrt(np.mean(x[:len(x)//frame*frame].reshape(-1, frame)**2, axis=1))
    k = min(peak//frame, len(power)-1)
    local_peak = float(np.max(power[max(0, k-2):min(len(power), k+3)]))
    onset = k
    while onset > max(0, k-40) and power[onset-1] >= local_peak*.126:
        onset -= 1
    start = onset*frame
    first = {str(ms): rms(segment(x, start, 0, ms/1000)) for ms in (10, 20, 50, 100)}
    reference = max(first["50"], 1e-12)
    windows = ((-.100, 0), (.100, .200), (.200, .400), (.400, .800))
    levels = {}
    for lo, hi in windows:
        part = segment(x, start, lo, hi)
        full = len(part) == round((hi-lo)*RATE)
        key = f"{round(lo*1000)}_{round(hi*1000)}ms"
        levels[key] = {"rms_dbfs": round(db(rms(part)), 3),
                       "relative_to_first50ms_db": round(db(rms(part)/reference), 3),
                       "full_window_available": bool(full)}
    first100 = segment(x, start, 0, .100)
    return {"estimated_onset_s": round(start/RATE, 6),
            "anchor_sample_peak_s": round(peak/RATE, 6),
            "first_ms_rms_dbfs": {ms: round(db(v), 3) for ms, v in first.items()},
            "first_ms_relative_to_first50ms_db": {ms: round(db(v/reference), 3) for ms, v in first.items()},
            "later_and_preceding_windows": levels,
            "first100ms_crest_db": round(db(np.max(np.abs(first100))/max(rms(first100), 1e-12)), 3),
            "rectangular_spectrum_fraction_of_40_to_10000Hz": {
                "first100ms": spectrum(first100),
                "100_to_400ms": spectrum(segment(x, start, .100, .400))}}


def analyze(path, finished):
    x = read(path)
    if finished:
        peaks = [int(np.argmax(np.abs(x)))]
    else:
        frame = 48
        envelope = np.sqrt(np.mean(x[:len(x)//frame*frame].reshape(-1, frame)**2, axis=1))
        candidates, _ = signal.find_peaks(envelope, distance=2000, prominence=float(envelope.max())*.08)
        peaks = []
        for at in sorted(candidates, key=lambda i: envelope[i], reverse=True)[:4]:
            lo, hi = max(0, at*frame-96), min(len(x), at*frame+144)
            peaks.append(lo + int(np.argmax(np.abs(x[lo:hi]))))
    return {"file": path.name, "seconds": len(x)/RATE,
            "selection": "strongest sample" if finished else "four strongest 1-ms RMS peaks separated by at least 2 seconds",
            "candidate_events": [describe(x, peak) for peak in peaks]}


def main():
    parser = argparse.ArgumentParser()
    parser.add_argument("directory", type=Path)
    parser.add_argument("--output", type=Path, required=True)
    args = parser.parse_args()
    results = [analyze(path, True) for path in sorted(args.directory.glob("shell-finished-*.wav"))]
    results.extend(analyze(args.directory/name, False) for name in ("distant.wav", "display.wav", "street.wav"))
    payload = {"scope": "analysis only, no waveform reuse or export",
               "method": "48 kHz mono. Onset estimated using 1-ms RMS, -18 dB threshold within 40 ms before anchor. RMS windows are rectangular. Spectra use de-meaned rectangular FFT and normalize only 40 Hz to 10 kHz energy.",
               "limitations": "No listening or event classification. Background, other shells, compression and reverberation contaminate windows. Absolute levels reflect recording gain. Frequencies describe these recordings, not a synthesis target.",
               "recordings": results}
    args.output.parent.mkdir(parents=True, exist_ok=True)
    args.output.write_text(json.dumps(payload, indent=2)+"\n", encoding="utf-8")
    print(json.dumps(payload, indent=2))


if __name__ == "__main__":
    main()
