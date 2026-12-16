"""Compare two original audio revisions at equal burst-window RMS.

Band energies use a Hann-windowed FFT over 300 ms after the visual burst,
or 160 ms for the short handheld salvo. These are signal measures, not LUFS
or a prediction of headset acoustic output.
"""
import argparse
import hashlib
import json

import numpy as np

import generate_firework_audio as audio


BANDS = ((40, 120), (120, 300), (300, 1000), (2000, 10000))


def band_energies(samples):
    power = np.abs(np.fft.rfft(samples * np.hanning(len(samples)))) ** 2
    frequencies = np.fft.rfftfreq(len(samples), 1 / audio.SAMPLE_RATE)
    return np.array([power[(frequencies >= lo) & (frequencies < hi)].sum()
                     for lo, hi in BANDS])


def compare(baseline, revised):
    rows = []
    names = ["firework.wav"] + [f"firework-{i}.wav" for i in range(2, 9)] + ["handheld_salvo.wav"]
    for name in names:
        start = 0 if name.startswith("handheld") else audio.LAUNCH
        duration = .16 if start == 0 else .30
        whole = [audio.read_wav(path / name) for path in (baseline, revised)]
        windows = [x[round(start * audio.SAMPLE_RATE):round((start + duration) * audio.SAMPLE_RATE)]
                   for x in whole]
        matched = audio.matched_pair(*windows)
        old, new = [band_energies(x) for x in matched]
        delta = 10 * np.log10(np.maximum(new, 1e-20) / np.maximum(old, 1e-20))
        crest = [20 * np.log10(np.max(np.abs(x)) / np.sqrt(np.mean(x ** 2))) for x in windows]
        early_peak = [20 * np.log10(max(np.max(np.abs(x[:round(.020 * audio.SAMPLE_RATE)])), 1e-12))
                      for x in windows]
        rows.append({"file": name, "window_start_s": start, "window_duration_s": duration,
                     "equal_rms_band_delta_db": {f"{lo}-{hi}": round(float(v), 3)
                                                for (lo, hi), v in zip(BANDS, delta)},
                     "burst_crest_db_old_new": [round(float(v), 3) for v in crest],
                     "first_20ms_raw_peak_dbfs_old_new": [round(float(v), 3) for v in early_peak]})
    unchanged = {name: hashlib.sha256((baseline / name).read_bytes()).hexdigest() ==
                       hashlib.sha256((revised / name).read_bytes()).hexdigest() for name in audio.LOOPS}
    return {"method": "Equal RMS per burst window, Hann FFT, summed energy in each frequency band",
            "baseline": str(baseline.resolve()), "revised": str(revised.resolve()),
            "limits": "No perceptual loudness matching or headset acoustic measurement",
            "comparisons": rows, "continuous_handheld_hash_unchanged": unchanged}


if __name__ == "__main__":
    from pathlib import Path
    parser = argparse.ArgumentParser()
    parser.add_argument("baseline", type=Path)
    parser.add_argument("--revised", type=Path, default=audio.OUTPUT_DIR)
    args = parser.parse_args()
    print(json.dumps(compare(args.baseline, args.revised), indent=2))
