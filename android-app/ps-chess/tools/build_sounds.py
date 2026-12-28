"""Makes the sounds in src/main/res/raw: knocks of wood, as fading tones plus a very short noise.

    python3 android-app/ps-chess/tools/build_sounds.py
"""

import math
import random
import struct
import wave
from pathlib import Path

RATE = 44100
OUT = Path(__file__).resolve().parents[1] / "src/main/res/raw"


def knock(tones: list[tuple[float, float, float]], noise: float, seconds: float) -> list[float]:
    """tones: (frequency, loudness, time in which it fades)"""
    rng = random.Random(1)
    samples, dull = [], 0.0
    for i in range(int(RATE * seconds)):
        t = i / RATE
        dull += 0.35 * (rng.uniform(-1, 1) - dull)  # takes the hiss out of the noise
        value = sum(a * math.sin(2 * math.pi * f * t) * math.exp(-t / fade) for f, a, fade in tones)
        value += noise * dull * math.exp(-t / 0.004)
        samples.append(value * min(1, t / 0.0008))  # no click at the start
    return samples


def save(name: str, samples: list[float], loudness: float) -> None:
    peak = max(map(abs, samples))
    ending = RATE // 200
    data = b"".join(
        struct.pack("<h", int(s / peak * loudness * min(1, (len(samples) - i) / ending) * 32767))
        for i, s in enumerate(samples)
    )
    with wave.open(str(OUT / f"{name}.wav"), "wb") as file:
        file.setnchannels(1)
        file.setsampwidth(2)
        file.setframerate(RATE)
        file.writeframes(data)


save("move", knock([(210, 1.0, 0.022), (520, 0.55, 0.012), (1150, 0.25, 0.006)], 0.9, 0.14), 0.6)
first = knock([(260, 1.0, 0.02), (780, 0.7, 0.012), (1900, 0.4, 0.006)], 1.4, 0.18)
second = [0.0] * int(RATE * 0.035) + knock([(190, 0.8, 0.025), (470, 0.4, 0.012)], 0.5, 0.145)
save("capture", [a + b for a, b in zip(first, second)], 0.8)
