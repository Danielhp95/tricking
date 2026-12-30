"""A made-up back tuck that grabs the shins, for the app's tests of tricks in 3D, and what is in some of its frames, which the app has to find there too.

    python3 tools/made_up.py app/src/androidTest/assets/figures butterfly-twist butterfly-kick
"""
import sys
from pathlib import Path
from moves import fist, grab, lowest, packed, spin, standing, unpacked

# Angles by joint at some moments: a crouch, the jump, the tuck, the landing. Left and right do the same.
KEYS = [  # seconds, whole turn, torso, hips, knees, ankles, shoulders (x forward, z down), elbows, how much the hands hold the shins
    (0.00,    0,   0,    0,    0,   0, (0, 75), 12, 0), (0.30,  0,  38,  -70,   95, -30, (70, 70), 15, 0), (0.52,  -12, -12,   8,    4,  35, (-150, 60), 10, 0),
    (0.64,  -60, -10,  -25,   20,  30, (-160, 55), 10, 0), (0.80, -190, 34, -122, 132, 10, (-75, 60), 50, 1), (0.96, -290, 28, -112, 122, 0, (-70, 62), 45, 1),
    (1.08, -335,  10,  -35,   30, -5, (-60, 60), 20, 0), (1.20, -358,  20,  -45,   50, -20, (-50, 65), 15, 0), (1.38, -360, 32, -62, 80, -28, (-55, 65), 15, 0), (1.80, -360, 0, 0, 0, 0, (0, 75), 12, 0)]
UP, DOWN, GRAVITY = .54, 1.18, 9.81
READ = Path(__file__).parent.parent / 'app/src/test/resources/made-up.txt'


def locals_at(t):
    k = max(i for i, key in enumerate(KEYS[:-1]) if key[0] <= t)
    a, b = KEYS[k], KEYS[k + 1]
    f = min(1, (t - a[0]) / (b[0] - a[0])); g = f * f * (3 - 2 * f)
    mix = lambda p, q, h=g: p + (q - p) * h
    q = standing(*(mix(a[n], b[n]) for n in (2, 3, 4, 5)), mix(a[6][0], b[6][0]), mix(a[6][1], b[6][1]), mix(a[7], b[7]), mix(a[1], b[1], f if .5 < t < 1.2 else g))
    held = mix(a[8], b[8])
    if held > 0:
        for s, L in ((1, 'L'), (-1, 'R')):
            fist(q, L, held)
            grab(q, L, 'knee' + L, (s * .115, .4, .074), (-s, -.25, 0), (0, 0, -1), spin(q[0], (s, .3, .2)), held)
    return q


def move(fps=30):
    a, b = -lowest(locals_at(UP)), -lowest(locals_at(DOWN)); frames = []
    for n in range(int(1.8 * fps) + 1):
        t = n / fps; q = locals_at(t)
        if UP < t < DOWN:
            f = (t - UP) / (DOWN - UP); y = a + (b - a) * f + GRAVITY / 2 * (DOWN - UP) ** 2 * f * (1 - f) * 1.25
        else: y = -lowest(q)
        frames.append(((0, y, -.55 * min(1, max(0, (t - .4) / (DOWN - .4)))), q))
    return frames


def told(data): # of every ninth frame its number, the hips' place and the bones' turns
    return ''.join(' '.join([str(n)] + [f'{c:.6f}' for c in (*root, *(c for q in turns for c in q))]) + '\n' for n, (root, turns) in enumerate(unpacked(data)[0]) if n % 9 == 0)


if __name__ == '__main__':
    out = Path(sys.argv[1]); out.mkdir(parents=True, exist_ok=True); data = packed(move()); READ.parent.mkdir(exist_ok=True); READ.write_text(told(data))
    for trick in sys.argv[2:]: (out / f'{trick}.bin').write_bytes(data)
    print(len(data), 'bytes a trick')
