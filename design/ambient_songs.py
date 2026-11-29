"""Write Quiet's idle songs.

Each file is an original slow song: a pentatonic melody, a chord progression,
and a bass line. ffmpeg encodes it to AAC.
"""

import subprocess
import wave
from pathlib import Path

import numpy as np

ROOT = Path(__file__).resolve().parents[1]
OUT = ROOT / "app" / "src" / "main" / "assets" / "ambient"
SR = 44100
SECONDS = 360
PEAK = np.float32(0.38)

# Major pentatonic, in semitones above the root.
PENT = (0, 2, 4, 7, 9)
# Chord qualities as semitone stacks above the chord root.
CHORDS = {
    "M": (0, 4, 7),
    "m": (0, 3, 7),
    "2": (0, 2, 7),
}

# Melody events are (scale degree 0-4, octave above the key, beats). Degree -1 rests.
# Each phrase is 16 beats, four bars, so it lines up with a four-chord loop.
SONGS = [
    ("song-01.m4a", 60, 50, [(0, "M"), (7, "M"), (9, "m"), (5, "M")],
     [(4, 0, 2), (3, 0, 2), (2, 0, 2), (0, 0, 2), (2, 0, 2), (3, 0, 1), (4, 0, 1), (3, 0, 4)],
     [(2, 0, 2), (4, 0, 2), (3, 0, 2), (2, 0, 2), (0, 0, 4), (2, 0, 2), (0, 0, 2)]),
    ("song-02.m4a", 62, 48, [(0, "M"), (5, "M"), (0, "M"), (7, "M")],
     [(0, 0, 2), (2, 0, 2), (4, 0, 4), (3, 0, 2), (2, 0, 2), (0, 0, 4)],
     [(4, 0, 2), (4, 0, 2), (3, 0, 2), (2, 0, 2), (3, 0, 4), (2, 0, 2), (0, 0, 2)]),
    ("song-03.m4a", 57, 46, [(0, "m"), (8, "M"), (3, "M"), (10, "M")],
     [(0, 0, 4), (1, 0, 2), (2, 0, 2), (4, 0, 4), (3, 0, 2), (0, 0, 2)],
     [(4, 0, 2), (3, 0, 2), (2, 0, 4), (1, 0, 2), (0, 0, 2), (2, 0, 2), (0, 0, 2)]),
    ("song-04.m4a", 67, 54, [(0, "M"), (9, "m"), (5, "M"), (7, "M")],
     [(2, 0, 2), (4, 0, 2), (4, 1, 2), (3, 0, 2), (2, 0, 4), (0, 0, 4)],
     [(4, 1, 4), (3, 0, 2), (4, 0, 2), (2, 0, 2), (3, 0, 2), (2, 0, 2), (0, 0, 2)]),
    ("song-05.m4a", 64, 44, [(0, "M"), (7, "M"), (5, "2"), (0, "M")],
     [(0, 0, 4), (3, 0, 4), (2, 0, 2), (4, 0, 2), (3, 0, 4)],
     [(2, 0, 2), (2, 0, 2), (0, 0, 4), (4, 0, 4), (3, 0, 2), (2, 0, 2)]),
    ("song-06.m4a", 65, 52, [(0, "M"), (7, "M"), (9, "m"), (0, "2")],
     [(4, 0, 2), (2, 0, 2), (0, 0, 2), (2, 0, 2), (3, 0, 4), (4, 0, 2), (3, 0, 2)],
     [(0, 0, 2), (2, 0, 2), (4, 0, 4), (3, 0, 2), (1, 0, 2), (0, 0, 4)]),
    ("song-07.m4a", 58, 48, [(0, "M"), (5, "M"), (9, "m"), (7, "M")],
     [(3, 0, 4), (4, 0, 2), (3, 0, 2), (2, 0, 4), (0, 0, 4)],
     [(0, 0, 2), (4, 0, 2), (3, 0, 2), (2, 0, 2), (4, 0, 4), (3, 0, 2), (2, 0, 2)]),
    ("song-08.m4a", 69, 56, [(0, "M"), (9, "m"), (2, "2"), (7, "M")],
     [(0, 0, 2), (4, 0, 2), (3, 0, 2), (4, 0, 2), (2, 0, 4), (3, 0, 2), (0, 0, 2)],
     [(2, 0, 4), (4, 0, 4), (3, 0, 2), (2, 0, 2), (0, 0, 4)]),
    ("song-09.m4a", 52, 42, [(0, "m"), (10, "M"), (8, "M"), (10, "M")],
     [(0, 0, 4), (3, 0, 2), (4, 0, 2), (3, 0, 4), (2, 0, 2), (0, 0, 2)],
     [(4, 0, 4), (2, 0, 2), (3, 0, 2), (0, 0, 4), (3, 0, 2), (0, 0, 2)]),
    ("song-10.m4a", 55, 50, [(0, "m"), (8, "M"), (3, "M"), (10, "M")],
     [(2, 0, 2), (0, 0, 2), (4, 0, 4), (3, 0, 2), (2, 0, 2), (0, 0, 4)],
     [(4, 0, 2), (3, 0, 2), (4, 0, 2), (2, 0, 2), (3, 0, 4), (0, 0, 4)]),
]


def add_tone(mix: np.ndarray, start: float, dur: float, midi: float, gain: float) -> None:
    if dur <= 0 or start >= SECONDS:
        return
    i0 = int(start * SR)
    n = int(dur * SR)
    if i0 >= len(mix) or n <= 0:
        return
    n = min(n, len(mix) - i0)
    t = np.arange(n, dtype=np.float64) / SR
    hz = 440.0 * 2.0 ** ((midi - 69.0) / 12.0)
    tone = np.sin(2 * np.pi * hz * t)
    tone += 0.28 * np.sin(2 * np.pi * hz * 2 * t)
    tone += 0.08 * np.sin(2 * np.pi * hz * 3 * t)
    env = np.ones(n, dtype=np.float64)
    attack = min(int(0.18 * SR), n // 3)
    release = min(int(0.45 * SR), n // 2)
    if attack > 1:
        env[:attack] = np.linspace(0.0, 1.0, attack)
    if release > 1:
        env[-release:] *= np.linspace(1.0, 0.0, release)
    mix[i0:i0 + n] += (gain * env * tone).astype(np.float32)


def render(key: int, bpm: int, progression: list, phrase_a: list, phrase_b: list) -> np.ndarray:
    mix = np.zeros(SR * SECONDS, dtype=np.float32)
    beat = 60.0 / bpm
    bar_len = 4 * beat
    bar = 0
    clock = 0.0
    phrase_n = 0
    while clock < SECONDS - 0.5:
        phrase = phrase_b if phrase_n % 4 == 2 else phrase_a
        for step in range(4):
            root, quality = progression[bar % len(progression)]
            start = clock + step * bar_len
            if start < SECONDS:
                add_tone(mix, start, bar_len * 1.08, key - 12 + root, 0.16)
                for interval in CHORDS[quality]:
                    add_tone(mix, start, bar_len * 1.08, key + root + interval, 0.07)
            bar += 1
        note_at = clock
        for degree, octave, beats in phrase:
            if degree >= 0 and note_at < SECONDS:
                midi = key + 12 + octave * 12 + PENT[degree]
                add_tone(mix, note_at, beats * beat * 1.15, midi, 0.24)
            note_at += beats * beat
        clock += 4 * bar_len
        phrase_n += 1
    peak = float(np.max(np.abs(mix))) or 1.0
    return (mix * (PEAK / peak)).astype(np.float32)


def write_wav(path: Path, audio: np.ndarray) -> None:
    frames = (np.clip(audio, -1, 1) * 32767).astype(np.int16)
    with wave.open(str(path), "wb") as handle:
        handle.setnchannels(1)
        handle.setsampwidth(2)
        handle.setframerate(SR)
        handle.writeframes(frames.tobytes())


def encode(wav: Path, m4a: Path) -> None:
    subprocess.run(
        [
            "ffmpeg", "-y", "-i", str(wav),
            "-c:a", "aac", "-b:a", "96k", "-ac", "1",
            str(m4a),
        ],
        check=True,
        stdout=subprocess.DEVNULL,
        stderr=subprocess.DEVNULL,
    )


def main() -> None:
    OUT.mkdir(parents=True, exist_ok=True)
    for name, key, bpm, progression, phrase_a, phrase_b in SONGS:
        print(f"rendering {name}", flush=True)
        audio = render(key, bpm, progression, phrase_a, phrase_b)
        wav = OUT / (Path(name).stem + ".wav")
        write_wav(wav, audio)
        encode(wav, OUT / name)
        wav.unlink()
        print(f"wrote {name}", flush=True)


if __name__ == "__main__":
    main()
