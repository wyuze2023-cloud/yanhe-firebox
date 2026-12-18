"""Offline signal and asset-contract checks.

Signal thresholds are project sound-design budgets, not perceptual quality or
real-world fireworks measurements. Audition remains necessary for acceptance.
Run with python -m unittest discover -s tools -p test_firework_audio.py.
"""
import hashlib
import json
from pathlib import Path
import tempfile
import unittest
from unittest.mock import patch
import wave
import subprocess
import sys

import numpy as np

import generate_firework_audio as audio
import audition_main_fireworks as audition
import audition_spatial_fireworks as spatial
from analyze_firework_bass import band_energies
from analyze_firework_references import describe


PROGRAM_FILES = ('firework.wav',) + tuple(f'firework-{i}.wav' for i in range(2, 9))
ALL_CUES = [(i, cents, name[:-4] + suffix + '.wav')
            for i, name in enumerate(PROGRAM_FILES)
            for cents, suffix in ((-50, '-low'), (0, ''), (50, '-high'))]


def pcm16(samples):
    """The explicit 48 kHz mono float-to-PCM contract used by the asset writer."""
    return np.round(np.clip(samples, -1, 1) * 32767).astype('<i2')


def rms(samples):
    return float(np.sqrt(np.mean(samples ** 2)))


def relative_db(samples, reference):
    return 20 * np.log10(max(rms(samples), 1e-15) / max(rms(reference), 1e-15))


def window(samples, start, end):
    return samples[round(start * audio.SAMPLE_RATE):round(end * audio.SAMPLE_RATE)]


def wav_frames(path):
    with wave.open(str(path), 'rb') as source:
        return source.readframes(source.getnframes())


class FireworkAudioTests(unittest.TestCase):
    @classmethod
    def setUpClass(cls):
        cls.manifest = json.loads((audio.OUTPUT_DIR / "manifest.json").read_text(encoding="utf-8"))
        cls.samples = {item["file"]: audio.read_wav(audio.OUTPUT_DIR / item["file"])
                       for item in cls.manifest["assets"]}
        cls.layers = [audio.program_layers(i) for i in range(8)]

    def test_all_application_assets_have_the_expected_mono_pcm_format(self):
        companions = []
        for i, family in enumerate((1, 2, 3, 4, 1, 3, 3, 2)):
            companions.extend(((i, 1, f'ember-{i+1}-1.wav'), (i, 2, f'ember-{i+1}-2.wav'),
                               (i, 3, f'near-{family}.wav'), (i, 4, f'far-{i+1}.wav')))
        ascents = [(style, cents, f'ascent-{style+1}{suffix}.wav')
                   for style in range(6) for cents, suffix in ((-50, '-low'), (0, ''), (50, '-high'))]
        ground = {f"ground-{kind}-{i+1}.wav" for kind, (count, _, _) in audio.GROUND.items() for i in range(count)}
        self.assertEqual({name for _, _, name in ALL_CUES + companions + ascents} | set(audio.LOOPS) | ground | {'handheld_salvo.wav'},
                         set(self.samples))
        self.assertEqual(82, len(self.manifest['assets']))
        self.assertEqual(ascents, [(d['style'], d['pitch_cents'], d['file'])
                                  for d in self.manifest['ascent_mix']['objects']])
        self.assertEqual(companions, [(d['profile'], d['lane'], d['file'])
                                      for d in self.manifest['spatial_mix']['objects']])
        self.assertEqual(ALL_CUES, [(d['profile'], d['pitch_cents'], d['file'])
                                    for d in self.manifest['programme_mix']])
        for filename in self.samples:
            with self.subTest(filename=filename), wave.open(str(audio.OUTPUT_DIR / filename), "rb") as clip:
                self.assertEqual((1, 2, 48000), (clip.getnchannels(), clip.getsampwidth(), clip.getframerate()))

    def test_ground_tracks_are_short_decorrelated_and_leave_room_for_the_main_report(self):
        main = window(self.samples["firework.wav"], audio.LAUNCH, audio.LAUNCH + .1) * audio.MAIN_LEVEL
        volume = audio.constant("FireworkSoundProfile.kt", "Level")
        for kind, (count, seconds, target) in audio.GROUND.items():
            clips = [self.samples[f"ground-{kind}-{i+1}.wav"] for i in range(count)]
            for i, clip in enumerate(clips):
                self.assertEqual(len(clip), round(seconds * audio.SAMPLE_RATE))
                np.testing.assert_array_equal(pcm16(audio.ground_sound(kind, i)), clip * 32768)
                self.assertTrue(np.all(clip[-360:] == 0))
                self.assertAlmostEqual(rms(clip), target, places=4)
                pair = clip + clips[(i + 1) % count]
                self.assertLess(abs(np.corrcoef(clip, clips[(i + 1) % count])[0, 1]), .40)
                self.assertLess(relative_db(pair * volume * .36, main), -15)
                self.assertGreater(rms(window(clip, 0, .08)), .004)

    def test_manifest_matches_actual_asset_hashes(self):
        for item in self.manifest["assets"]:
            path = audio.OUTPUT_DIR / item["file"]
            self.assertEqual(item["sha256"], hashlib.sha256(path.read_bytes()).hexdigest())

    def test_spatial_pair_is_independent_and_leaves_the_attack_unmasked(self):
        for i in range(8):
            tracks = [self.samples[audio.spatial_filename(i, lane)] for lane in (1, 2)]
            with self.subTest(profile=i):
                self.assertLess(abs(np.corrcoef(*tracks)[0, 1]), .20)
                for lane, x in enumerate(tracks, 1):
                    self.assertEqual(round(audio.SAMPLE_RATE * audio.EMBER_DURATION), len(x))
                    self.assertTrue(np.all(window(x, audio.LAUNCH - .025, audio.LAUNCH + .040) == 0))
                    self.assertTrue(np.all(x[-480:] == 0))
                    self.assertGreater(rms(window(x, audio.LAUNCH + .1, audio.LAUNCH + .5)), .005)
                    np.testing.assert_array_equal(pcm16(audio.spatial_ember(i, lane)), x * 32768)

    def test_spatial_companions_add_detail_without_a_dominant_noise_bed(self):
        for profile, _, name in ALL_CUES:
            main = self.samples[name] * audio.MAIN_LEVEL
            sides = sum(self.samples[audio.spatial_filename(profile, lane)] for lane in (1, 2))
            sides = np.pad(sides * audio.EMBER_LEVEL, (0, len(main) - len(sides)))
            with self.subTest(cue=name):
                self.assertLess(relative_db(sides, main), -7.)
                self.assertGreater(relative_db(sides, main), -15.)
                # Check a simple mono sum before any device spatial processing.
                self.assertLess(np.max(np.abs(main + sides)), .8)
                self.assertLess(relative_db(window(main + sides, .135, .55), window(main, .135, .55)), 1.)

    def test_depth_objects_leave_headroom_and_preserve_attack_and_release(self):
        for i in range(8):
            near, far = (self.samples[audio.spatial_filename(i, lane)] for lane in (3, 4))
            with self.subTest(profile=i):
                for obj in (near, far):
                    self.assertEqual(round(audio.SAMPLE_RATE * audio.EMBER_DURATION), len(obj))
                    self.assertFalse(np.any(window(obj, audio.LAUNCH - .025, audio.LAUNCH + .040)))
                    self.assertFalse(np.any(obj[-480:]))
                    self.assertLess(np.max(np.abs(obj)), .35)
                self.assertFalse(np.any(window(far, 0, audio.LAUNCH + .16)))
                self.assertTrue(np.any(window(near, .040, .160)))
                self.assertTrue(np.any(window(far, audio.LAUNCH + .18, audio.LAUNCH + .35)))
                np.testing.assert_array_equal(pcm16(audio.near_detail(audio.NEAR_FAMILY[i])), near * 32768)
                np.testing.assert_array_equal(pcm16(audio.far_return(i, self.layers[i]['report'])), far * 32768)

    def test_depth_separates_timbre_without_continuous_high_frequency_noise(self):
        def colour(x):
            x = window(x, audio.LAUNCH + .1, audio.LAUNCH + 1.6)
            freqs = np.fft.rfftfreq(len(x), 1 / audio.SAMPLE_RATE)
            energy = np.abs(np.fft.rfft(x)) ** 2
            return np.average(freqs, weights=energy), energy[freqs > 3000].sum() / energy.sum()
        for i in range(8):
            near, far = (self.samples[audio.spatial_filename(i, lane)] for lane in (3, 4))
            with self.subTest(profile=i):
                close, high_share = colour(near)
                remote, remote_high_share = colour(far)
                self.assertGreater(close, 2 * remote)
                self.assertLess(high_share, .12)
                self.assertLess(remote_high_share, .01)
                self.assertGreater(np.mean(near == 0), .40)

    def test_foreground_passes_taper_as_the_object_approaches(self):
        # Evaluate in the expanded-stage desktop approximation so the test also
        # covers the near object's movement and its level relative to the centre.
        for i in range(8):
            centre_and_sides, _, near, _ = spatial.render_layers(i, 0)
            attack = window(centre_and_sides, audio.LAUNCH, audio.LAUNCH + .05)
            first = window(near, audio.LAUNCH + .1, audio.LAUNCH + .5)
            later = window(near, audio.LAUNCH + .5, audio.LAUNCH + 1.3)
            with self.subTest(profile=i):
                self.assertLess(relative_db(first, attack), -21.)
                self.assertGreater(relative_db(first, attack), -32.)
                self.assertLess(relative_db(later, first), -6.)

    def test_late_reflections_bridge_the_gaps_then_fade(self):
        # Check adjacent 40 ms blocks of the far lane only. Separate visual
        # reports and directional spark peaks in the complete mix are intentional.
        for i in range(8):
            far = self.samples[audio.spatial_filename(i, 4)]
            tail = window(far, audio.LAUNCH + .24, audio.LAUNCH + 1.2)
            blocks = tail.reshape(-1, round(.04 * audio.SAMPLE_RATE))
            levels = 10 * np.log10(np.maximum(np.mean(blocks ** 2, axis=1), 1e-12))
            with self.subTest(profile=i):
                self.assertLess(np.mean(np.abs(np.diff(levels))), 3.)
                self.assertLess(relative_db(window(far, audio.LAUNCH + 1.2, audio.LAUNCH + 1.65),
                                            window(far, audio.LAUNCH + .16, audio.LAUNCH + .4)), -14.)

    def test_five_source_sum_keeps_the_main_transient_dominant(self):
        for i, _, name in ALL_CUES:
            core = self.samples[name] * audio.MAIN_LEVEL
            side = sum(self.samples[audio.spatial_filename(i, lane)] * audio.EMBER_LEVEL for lane in (1, 2))
            depth = (self.samples[audio.spatial_filename(i, 3)] * audio.NEAR_LEVEL
                     + self.samples[audio.spatial_filename(i, 4)] * audio.FAR_LEVEL)
            previous = core[:len(side)] + side
            revised = previous + depth
            with self.subTest(cue=name):
                self.assertLess(np.max(np.abs(revised)), .8)
                self.assertLess(relative_db(revised, previous), 1.5)
                self.assertLess(relative_db(window(revised, .135, .55), window(previous, .135, .55)), .65)
                np.testing.assert_array_equal(window(revised, audio.LAUNCH, audio.LAUNCH + .04),
                                              window(previous, audio.LAUNCH, audio.LAUNCH + .04))

    def test_headphone_comparison_preserves_previous_scene_and_adds_only_depth(self):
        for i in range(8):
            with self.subTest(profile=i):
                previous, scene, near, far = spatial.render_layers(i, 0)
                self.assertEqual((round(audio.SAMPLE_RATE * audio.DURATION), 2), previous.shape)
                np.testing.assert_array_equal(scene[:len(near)], previous[:len(near)] + (near + far))
                np.testing.assert_array_equal(scene[len(near):], previous[len(near):])
                np.testing.assert_array_equal(window(scene, audio.LAUNCH, audio.LAUNCH + .035),
                                              window(previous, audio.LAUNCH, audio.LAUNCH + .035))
                tail = window(scene, audio.LAUNCH + .1, audio.LAUNCH + .8)
                self.assertGreater(rms(tail[:, 0] - tail[:, 1]), .001)
                self.assertLess(spatial.true_peak(scene), .85)

    def test_finite_headroom_and_dc_offset(self):
        for name, x in self.samples.items():
            with self.subTest(filename=name):
                self.assertTrue(np.isfinite(x).all())
                self.assertLess(np.max(np.abs(x)), .80)
                self.assertLess(abs(np.mean(x)), .001)
        for item in self.manifest["assets"]:
            self.assertLess(item["estimated_true_peak_dbtp"], -1)

    def test_program_duration_covers_all_reports_and_spatial_returns(self):
        for name, x in self.samples.items():
            if name.startswith("firework"):
                self.assertAlmostEqual(audio.EMBER_DURATION, len(x) / audio.SAMPLE_RATE)
                self.assertGreater(audio.EMBER_DURATION, audio.LAUNCH + max(audio.TAIL_ENDS))
                self.assertLessEqual(audio.EMBER_DURATION, audio.LAUNCH + audio.FADE)
                self.assertLess(abs(x[-1]), .001)

    def test_program_attack_is_at_shared_launch_time(self):
        for name, x in self.samples.items():
            if name.startswith("firework"):
                peak_time = np.argmax(np.abs(x)) / audio.SAMPLE_RATE
                self.assertGreaterEqual(peak_time, audio.LAUNCH)
                self.assertLess(peak_time, audio.LAUNCH + .12)

    def test_program_report_has_broadband_body_without_dominant_tonal_bass(self):
        # A broadband body and transient contrast guard against a sine-like boom.
        # These numerical budgets cannot establish realism by themselves.
        for name, x in self.samples.items():
            if name.startswith("firework"):
                burst = x[round(audio.LAUNCH * audio.SAMPLE_RATE):round((audio.LAUNCH + .45) * audio.SAMPLE_RATE)]
                traits = describe(burst, audio.LAUNCH)
                bands = traits["band_energy_fraction"]
                with self.subTest(filename=name):
                    self.assertGreater(traits["low_band_spectral_flatness"], .30)
                    self.assertGreater(traits["crest_db"], 13)
                    self.assertLess(traits["crest_db"], 32)
                    self.assertGreater(bands["120-500"] + bands["500-2000"], .35)
                    self.assertGreater(bands["2000-10000"], .004)

    def test_five_final_gain_layers_reconstruct_program_exactly(self):
        for i, layers in enumerate(self.layers):
            with self.subTest(program=i):
                self.assertEqual(('lift', 'flight', 'report', 'reflections', 'fragments'), tuple(layers))
                for key, stem in layers.items():
                    with self.subTest(layer=key):
                        self.assertEqual((round(audio.DURATION * 48000),), stem.shape)
                        self.assertTrue(np.issubdtype(stem.dtype, np.floating))
                        self.assertTrue(np.isfinite(stem).all())
                        self.assertGreater(np.max(np.abs(stem)), 0)
                np.testing.assert_array_equal(sum(layers.values()), audio.program(i))

    def test_generated_program_pcm_matches_current_float_mix_exactly(self):
        self.assertEqual(48000, audio.SAMPLE_RATE)
        for i, cents, name in ALL_CUES:
            with self.subTest(filename=name):
                expected = pcm16(audio.program(i, cents=cents))
                actual = np.frombuffer(wav_frames(audio.OUTPUT_DIR / name), dtype='<i2')
                np.testing.assert_array_equal(expected, actual)

    def test_report_pitch_measured_from_pcm_without_retiming_its_onset(self):
        # Fit a local playback rate to the first 25 ms before early reflections.
        # An unchanged waveform, shifted timestamp or gain-only variant must fail.
        t = np.arange(round(.025 * audio.SAMPLE_RATE))
        for i, cents, name in ALL_CUES:
            if not cents:
                continue
            reference = window(self.samples[PROGRAM_FILES[i]], audio.LAUNCH, audio.LAUNCH + .027)
            shifted = window(self.samples[name], audio.LAUNCH, audio.LAUNCH + .025)
            expected = np.interp(t * 2**(cents / 1200), np.arange(len(reference)), reference)
            with self.subTest(filename=name):
                self.assertGreater(np.corrcoef(expected, shifted)[0, 1], .998)
                self.assertLess(abs(relative_db(shifted, reference[:len(t)])), 1)

    def test_each_ascent_has_distinct_push_and_air_motion_then_a_quiet_gap(self):
        for _, _, name in ALL_CUES:
            x = self.samples[name]
            with self.subTest(filename=name):
                self.assertGreater(rms(window(x, .09, .145)), .005)
                self.assertGreater(rms(window(x, .39, .46)), .005)
                self.assertTrue(np.all(window(x, audio.LAUNCH - .025, audio.LAUNCH) == 0))

    def test_ascent_gestures_keep_a_quiet_gap_and_are_distinct(self):
        for cents in audio.PITCH_CENTS:
            accents = []
            for style in range(6):
                x = self.samples[audio.ascent_filename(style, cents)]
                self.assertEqual(round(audio.LAUNCH * audio.SAMPLE_RATE), len(x))
                np.testing.assert_array_equal(pcm16(audio.ascent_gesture(style, cents)), x * 32768)
                self.assertFalse(np.any(x[-round(.04 * audio.SAMPLE_RATE):]))
                self.assertGreater(rms(x), .007)
                accents.append(x)
            # Six different gestures. A gain-only or polarity change cannot pass.
            self.assertLess(np.max(np.abs(np.corrcoef(accents) - np.eye(6))), .50)

    def test_flight_has_supporting_level_and_restrained_high_band(self):
        for _, cents, name in ALL_CUES:
            x = self.samples[name]
            report = window(x, audio.LAUNCH, audio.LAUNCH + .020)
            for style in range(6):
                # The centre and ascent are co-located and share the same gain.
                gesture = self.samples[audio.ascent_filename(style, cents)]
                ascent = x[:len(gesture)] + gesture
                flight = window(ascent, .30, .55)
                with self.subTest(filename=name, style=style):
                    self.assertGreaterEqual(relative_db(flight, report), -24)
                    self.assertLessEqual(relative_db(flight, report), -12)
                    self.assertLess(np.max(np.abs(ascent)), .5)
                    self.assertFalse(np.any(ascent[-round(.025 * audio.SAMPLE_RATE):]))
                    # Rectangular FFT retains short transient energy.
                    energy = np.abs(np.fft.rfft(flight)) ** 2
                    frequencies = np.fft.rfftfreq(len(flight), 1 / audio.SAMPLE_RATE)
                    high = energy[(frequencies >= 3000) & (frequencies < 10000)].sum()
                    total = energy[(frequencies >= 40) & (frequencies < 10000)].sum()
                    self.assertGreater(total, 0)
                    self.assertLess(high / total, .08)

    def test_ordinary_reports_decay_below_main_transient(self):
        # Multi-stage types are checked separately at their scheduled event onsets.
        for i, cents, name in ALL_CUES:
            if i in (4, 5, 6):
                continue
            x = self.samples[name]
            first = window(x, audio.LAUNCH, audio.LAUNCH + .050)
            with self.subTest(filename=name):
                self.assertLessEqual(relative_db(window(x, audio.LAUNCH + .200, audio.LAUNCH + .400), first), -12)
                self.assertLessEqual(relative_db(window(x, audio.LAUNCH + .400, audio.LAUNCH + .800), first), -18)

    def test_program_decay_finishes_without_cutting_secondary_reports(self):
        for i, cents, name in ALL_CUES:
            end = audio.TAIL_ENDS[i]
            x = self.samples[name]
            with self.subTest(filename=name):
                cutoff = round((audio.LAUNCH + end) * audio.SAMPLE_RATE)
                self.assertTrue(np.all(x[cutoff:] == 0))
                # Test the designed ending, not every sample difference. A real
                # report deliberately has a sharp onset and must not fail this check.
                self.assertLess(abs(x[cutoff] - x[cutoff - 1]), 2 / 32768)
                layers = self.layers[i] if cents == 0 else audio.program_layers(i, cents=cents)
                for key, stem in layers.items():
                    with self.subTest(layer=key):
                        # Binary floating-point can leave a sub-1e-12 residual at
                        # the nominal cutoff itself (e.g. 1.4500000000000002 s).
                        # Quantized PCM must already be exactly silent above.
                        self.assertLess(np.max(np.abs(stem[cutoff:])), 1e-12)
                        self.assertTrue(np.all(stem[cutoff + 1:] == 0))
                        self.assertLess(abs(stem[cutoff] - stem[cutoff - 1]), 2 / 32768)
                        self.assertLess(np.max(np.abs(stem[cutoff - 480:cutoff])), .001)

    def test_known_stem_starts_do_not_insert_a_hard_step(self):
        # Only fixed, designed starts are checked. Fragment/report transients are
        # intentional and need a different event-onset check below.
        starts = {'lift': .018, 'flight': .135, 'report': audio.LAUNCH,
                  'reflections': audio.LAUNCH}
        for i, layers in enumerate(self.layers):
            for key, seconds in starts.items():
                at = round(seconds * audio.SAMPLE_RATE)
                with self.subTest(program=i, layer=key):
                    self.assertTrue(np.all(layers[key][:at] == 0))
                    self.assertLess(abs(layers[key][at] - layers[key][at - 1]), 2 / 32768)

    def test_secondary_reports_start_at_every_shared_event_constant(self):
        schedules = {
            4: [audio.PEONY],
            5: [audio.CROSS + i * audio.CROSS_STEP for i in range(4)],
            6: [audio.CRACKLE + i * audio.CRACKLE_STEP for i in range(5)],
        }
        for i, cents, name in ALL_CUES:
            if i not in schedules:
                continue
            events = schedules[i]
            # Inspect actual dispatches as well as rendered local peaks. A silent
            # placeholder at the right timestamp must not satisfy this contract.
            with patch.object(audio, 'mix_at', wraps=audio.mix_at) as recorder:
                layers = audio.program_layers(i, cents=cents)
            main_call = next(call for call in recorder.call_args_list if call.args[2] == audio.LAUNCH)
            report_target = main_call.args[0]
            report_calls = [call for call in recorder.call_args_list if call.args[0] is report_target]
            with self.subTest(filename=name):
                np.testing.assert_allclose([call.args[2] for call in report_calls],
                                           [audio.LAUNCH] + [audio.LAUNCH + event for event in events],
                                           rtol=0, atol=.5 / audio.SAMPLE_RATE)
                for event, call in zip([0] + events, report_calls):
                    with self.subTest(event=event):
                        source = call.args[1]
                        self.assertLess(abs(source[0]), 2 / 32768)
                        self.assertGreater(np.max(np.abs(source[1:round(.002 * audio.SAMPLE_RATE)])), .001)
                        burst = window(layers['report'], audio.LAUNCH + event, audio.LAUNCH + event + .030)
                        self.assertGreater(np.max(np.abs(burst)), .04)
                last = audio.LAUNCH + events[-1]
                self.assertGreater(np.max(np.abs(window(self.samples[name], last, last + .030))), .04)

    def test_preserved_handheld_salvo_has_low_frequency_body(self):
        x = self.samples["handheld_salvo.wav"][:7680]
        bands = band_energies(x)
        self.assertGreater(bands[0] / sum(bands[1:3]), .55)

    def test_program_only_generation_preserves_handheld_file_bytes(self):
        with tempfile.TemporaryDirectory() as directory:
            root = Path(directory)
            before = {}
            for name in self.samples:
                if name.startswith('handheld'):
                    original = (audio.OUTPUT_DIR/name).read_bytes()
                    (root/name).write_bytes(original)
                    before[name] = original
            subprocess.run([sys.executable, str(Path(audio.__file__)), '--output-dir', str(root),
                            '--program-only'], check=True, capture_output=True)
            for name, original in before.items():
                self.assertEqual(original, (root/name).read_bytes())
            for _, _, name in ALL_CUES:
                self.assertEqual((audio.OUTPUT_DIR/name).read_bytes(), (root/name).read_bytes())
            for entry in self.manifest['spatial_mix']['objects'] + self.manifest['ascent_mix']['objects']:
                name = entry['file']
                self.assertEqual((audio.OUTPUT_DIR/name).read_bytes(), (root/name).read_bytes())

    def test_program_burst_keeps_early_peak_and_transient_contrast(self):
        for name, x in self.samples.items():
            if name.startswith("firework"):
                burst = x[round(audio.LAUNCH * audio.SAMPLE_RATE):round((audio.LAUNCH + .30) * audio.SAMPLE_RATE)]
                crest = 20 * np.log10(np.max(np.abs(burst)) / np.sqrt(np.mean(burst ** 2)))
                with self.subTest(filename=name):
                    self.assertGreater(crest, 7)
                    self.assertGreater(np.max(np.abs(burst[:960])), .65)

    def test_secondary_events_use_shared_constants(self):
        events = self.manifest["event_seconds_after_burst"]
        self.assertEqual([audio.PEONY], events["double_peony"])
        np.testing.assert_allclose(events["crossette"],
                                   [audio.CROSS + i * audio.CROSS_STEP for i in range(4)], atol=1e-7)
        np.testing.assert_allclose(events["crackling"],
                                   [audio.CRACKLE + i * audio.CRACKLE_STEP for i in range(5)], atol=1e-7)

    def test_audition_preserves_complete_wavs_pcm_sequence_and_final_gain_layers(self):
        with tempfile.TemporaryDirectory() as temporary:
            root = Path(temporary)
            baseline = root / 'baseline'
            baseline.mkdir()
            # A local baseline fixture is enough to test copying. No recordings or
            # old release directory are required for this regression.
            for name in PROGRAM_FILES:
                (baseline / name).write_bytes((audio.OUTPUT_DIR / name).read_bytes())
            destination = root / 'audition'
            audition.build(destination, baseline)
            self.assertEqual((audio.OUTPUT_DIR / PROGRAM_FILES[0]).read_bytes(),
                             (destination / '01-new-single.wav').read_bytes())
            self.assertEqual((baseline / PROGRAM_FILES[0]).read_bytes(),
                             (destination / '03-old-single.wav').read_bytes())
            for i, name in enumerate(PROGRAM_FILES):
                with self.subTest(program=i):
                    self.assertEqual((audio.OUTPUT_DIR / name).read_bytes(),
                                     (destination / f'new-{i+1:02}.wav').read_bytes())
                    for key, stem in self.layers[i].items():
                        layer_path = destination / f'layer-{i+1:02}-{key}.wav'
                        np.testing.assert_array_equal(
                            pcm16(stem), np.frombuffer(wav_frames(layer_path), dtype='<i2'))
            gap = bytes(round(.65 * audio.SAMPLE_RATE) * 2)
            expected_sequence = b''.join(wav_frames(audio.OUTPUT_DIR / PROGRAM_FILES[i]) + gap
                                         for i in (0, 1, 4, 6))
            self.assertEqual(expected_sequence, wav_frames(destination / '02-new-show.wav'))
            for i, cents, name in ALL_CUES:
                suffix = {-50: '-low', 0: '', 50: '-high'}[cents]
                self.assertEqual((audio.OUTPUT_DIR / name).read_bytes(),
                                 (destination / f'new-{i+1:02}{suffix}.wav').read_bytes())
            triple = b''.join(wav_frames(audio.OUTPUT_DIR / name)[:round(2.2 * audio.SAMPLE_RATE) * 2]
                              for _, _, name in ALL_CUES[:3])
            self.assertEqual(triple, wav_frames(destination / '04-pitches.wav'))
            ascent = b''.join(wav_frames(audio.OUTPUT_DIR / name)[:round(audio.LAUNCH * audio.SAMPLE_RATE) * 2]
                              + bytes(round(.18 * audio.SAMPLE_RATE) * 2) for name in PROGRAM_FILES)
            self.assertEqual(ascent, wav_frames(destination / '05-ascent.wav'))
            page = (destination / 'index.html').read_text(encoding='utf-8')
            self.assertIn('a.volume=.7', page)
            self.assertIn('<details><summary>第 7 版原声对照</summary>', page)
            self.assertNotIn('autoplay', page)
            analysis = json.loads((root / 'candidate-analysis.json').read_text(encoding='utf-8'))
            self.assertFalse(analysis['isolated_layers_normalized'])
            self.assertEqual(.7, analysis['browser_volume'])

    def test_loops_have_no_inserted_silent_gap_or_abnormal_boundary(self):
        for name in audio.LOOPS:
            x = self.samples[name]
            delta95 = np.percentile(np.abs(np.diff(x)), 95)
            self.assertLess(abs(x[0] - x[-1]), delta95)
            window = round(.015 * audio.SAMPLE_RATE)
            seam = np.concatenate((x[-window:], x[:window]))
            full_rms = np.sqrt(np.mean(x ** 2))
            self.assertGreater(np.sqrt(np.mean(seam ** 2)), full_rms * .30)
            self.assertEqual(0, np.count_nonzero(np.convolve((x == 0).astype(int), np.ones(64, dtype=int), 'valid') == 64))

    def test_five_handheld_files_are_distinct(self):
        hashes = [hashlib.sha256(x.tobytes()).hexdigest()
                  for name, x in self.samples.items() if name.startswith("handheld")]
        self.assertEqual(5, len(set(hashes)))

    def test_pcm_memory_budget(self):
        actual = sum(x.size * 2 for x in self.samples.values())
        self.assertEqual(actual, self.manifest["pcm_bytes"])
        self.assertLess(actual, 16 * 1024 * 1024)

    def test_generation_is_deterministic(self):
        np.testing.assert_array_equal(audio.program(4), audio.program(4))
        profile = audio.LOOPS["handheld_painting.wav"]
        np.testing.assert_array_equal(audio.loop_sound(*profile), audio.loop_sound(*profile))
        np.testing.assert_array_equal(audio.salvo(), audio.salvo())

    def test_matched_pair_has_equal_rms_and_common_headroom(self):
        a, b = audio.matched_pair(self.samples["firework.wav"] * .2, self.samples["firework-2.wav"])
        self.assertAlmostEqual(np.sqrt(np.mean(a ** 2)), np.sqrt(np.mean(b ** 2)), places=10)
        self.assertLessEqual(max(np.max(np.abs(a)), np.max(np.abs(b))), .780001)

    def test_wav_roundtrip_preserves_length(self):
        with tempfile.TemporaryDirectory() as directory:
            path = Path(directory) / "roundtrip.wav"
            x = audio.program(0)
            audio.write_wav(path, x)
            y = audio.read_wav(path)
            self.assertEqual(len(x), len(y))
            self.assertLess(np.max(np.abs(x - y)), 2 / 32768)


if __name__ == "__main__":
    unittest.main()
