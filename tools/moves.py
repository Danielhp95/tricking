"""How a body moves: turns, places, a hand that takes hold of something, and the file with a movement.

    python3 tools/moves.py app/src/main/assets/standing.bin
"""
import math, struct, sys, zlib
from bits import Bits
from body import J, NAMES, PARENT, REST


# Turns, as quaternions with w first, and places.

def mul(a, b):
    w, x, y, z = a; W, X, Y, Z = b
    return (w*W - x*X - y*Y - z*Z, w*X + x*W + y*Z - z*Y, w*Y - x*Z + y*W + z*X, w*Z + x*Y - y*X + z*W)
def turn(axis, degrees):
    a = math.radians(degrees) / 2
    return (math.cos(a), *(math.sin(a) * c for c in axis))
def back(q): return (q[0], -q[1], -q[2], -q[3])
def spin(q, v): return mul(mul(q, (0, *v)), back(q))[1:]
def euler(x=0, y=0, z=0): return mul(mul(turn((0, 1, 0), y), turn((1, 0, 0), x)), turn((0, 0, 1), z))
def between(a, b, t):
    if sum(p * q for p, q in zip(a, b)) < 0: b = [-c for c in b]
    q = [p + (r - p) * t for p, r in zip(a, b)]; n = math.sqrt(sum(c * c for c in q))
    return tuple(c / n for c in q)
def plus(a, b, by=1): return tuple(p + q * by for p, q in zip(a, b))
def dot(a, b): return sum(p * q for p, q in zip(a, b))
def cross(a, b): return (a[1]*b[2] - a[2]*b[1], a[2]*b[0] - a[0]*b[2], a[0]*b[1] - a[1]*b[0])
def unit(a):
    n = math.sqrt(dot(a, a)) or 1e-9
    return tuple(c / n for c in a)
def facing(x, y):
    """The turn that takes the x axis to x, and the y axis as near to y as it goes."""
    x = unit(x); y = unit(plus(y, x, -dot(x, y))); z = cross(x, y)
    m = [(x[i], y[i], z[i]) for i in range(3)]
    q = (1 + m[0][0] + m[1][1] + m[2][2], 1 + m[0][0] - m[1][1] - m[2][2], 1 - m[0][0] + m[1][1] - m[2][2], 1 - m[0][0] - m[1][1] + m[2][2])
    k = q.index(max(q)); s = math.sqrt(q[k]) * 2
    a, b, c = (m[2][1], m[1][2]), (m[0][2], m[2][0]), (m[1][0], m[0][1])
    return [(s / 4, (a[0] - a[1]) / s, (b[0] - b[1]) / s, (c[0] - c[1]) / s), ((a[0] - a[1]) / s, s / 4, (c[0] + c[1]) / s, (b[0] + b[1]) / s),
            ((b[0] - b[1]) / s, (c[0] + c[1]) / s, s / 4, (a[0] + a[1]) / s), ((c[0] - c[1]) / s, (b[0] + b[1]) / s, (a[0] + a[1]) / s, s / 4)][k]


def pose(q, root):
    """Where the bones are and how they are turned, from the turn of each on the one before."""
    turns, places = [None] * len(NAMES), [None] * len(NAMES)
    for i, p in enumerate(PARENT):
        if p < 0: turns[i], places[i] = q[i], root; continue
        turns[i] = mul(turns[p], q[i]); places[i] = plus(places[p], spin(turns[p], plus(REST[i], REST[p], -1)))
    return turns, places


def fist(q, side, closed):
    """The fingers and the thumb, from open at 0 to closed around something at 1."""
    s = 1 if side == 'L' else -1
    q[J['hand' + side]] = turn((0, 0, 1), -s * (14 + 40 * closed)); q[J['fingers' + side]] = turn((0, 0, 1), -s * (18 + 62 * closed))
    q[J['thumb' + side]] = mul(turn((1, 0, 0), 10 + 55 * closed), turn((0, 1, 0), s * 14 * closed))


def grab(q, side, bone, at, fingers, palm, elbow, share=1.0):
    """The hand takes hold of the body at a place on some bone. That, and the ways the fingers and the palm point there, are as while it stands with its arms out."""
    s = 1 if side == 'L' else -1
    turns, places = pose(q, (0, 0, 0)); shoulder, bend, wrist = (J[n + side] for n in ('shoulder', 'elbow', 'wrist'))
    on = turns[J[bone]]; there = plus(places[J[bone]], spin(on, plus(at, REST[J[bone]], -1)))
    f, p = spin(on, unit(fingers)), spin(on, unit(palm))
    hand = facing([s * c for c in f], [-c for c in p])
    target = plus(there, spin(hand, (s * .062, -.019, .002)), -1)
    first, second = plus(REST[bend], REST[shoulder], -1), plus(REST[wrist], REST[bend], -1)
    a, b = math.sqrt(dot(first, first)), math.sqrt(dot(second, second))
    way = plus(target, places[shoulder], -1); far = min(math.sqrt(dot(way, way)), (a + b) * .998); way = unit(way)
    along = (a * a - b * b + far * far) / (2 * far); aside = unit(plus(elbow, way, -dot(elbow, way)))
    middle = plus(plus(places[shoulder], way, along), aside, math.sqrt(max(0, a * a - along * along)))
    upper, fore = unit(plus(middle, places[shoulder], -1)), unit(plus(plus(places[shoulder], way, far), middle, -1))
    hinge = unit(cross(upper, fore)); still = (0, -s, 0)
    one = mul(facing(upper, hinge), back(facing(first, still))); two = mul(facing(fore, hinge), back(facing(second, still)))
    rolled = mul(back(two), hand); axis = unit(second); roll = math.degrees(2 * math.atan2(dot(rolled[1:], axis), rolled[0]))
    two = mul(two, turn(axis, ((roll + 180) % 360 - 180) * .6)) # the forearm goes most of the way with the hand
    for joint, now in ((shoulder, mul(back(turns[PARENT[shoulder]]), one)), (bend, mul(back(one), two)), (wrist, mul(back(two), hand))): q[joint] = between(q[joint], now, share)
    return math.sqrt(dot(plus(target, places[shoulder], -1), plus(target, places[shoulder], -1))) / (a + b) # above 1 it is out of reach


def standing(torso=0, hips=0, knees=0, ankles=0, arm=0, down=75, elbow=12, whole=0):
    q = [(1, 0, 0, 0)] * len(NAMES)
    q[0] = euler(whole + torso * .35)
    for n in ('spine1', 'spine2', 'spine3'): q[J[n]] = euler(torso * .22)
    q[J['neck']] = q[J['head']] = euler(-torso * .15)
    for s, L in ((1, 'L'), (-1, 'R')):
        q[J['hip' + L]] = euler(hips, 0, s * 4); q[J['knee' + L]] = euler(knees); q[J['ankle' + L]] = euler(ankles)
        q[J['shoulder' + L]] = mul(turn((1, 0, 0), arm), turn((0, 0, 1), -s * down)); q[J['elbow' + L]] = euler(0, -s * elbow, 0)
        fist(q, L, 0)
    return q


FEET = [(J[bone + L], (s * x, 0, z)) for s, L in ((1, 'L'), (-1, 'R')) for bone, x, z in (('ankle', .1, -.108), ('foot', .06, .12), ('foot', .16, .12), ('foot', .107, .205))]
def lowest(q):
    turns, places = pose(q, (0, 0, 0))
    return min(places[j][1] + spin(turns[j], plus(v, REST[j], -1))[1] for j, v in FEET)


# The file. Every second frame is guessed from the two such before it, and those between from both sides. What a guess lacks is kept in whole steps, three numbers for the hips' place and three for each bone, so that no error adds up.
# Movement.kt reads the same, with the same tables.

LONG = [1.5] * 3 + [2 ** (int(c, 12) / 2) for c in '5754a44a45954a54a56b688a88a575aabaab9b9a77a77797b55b55b55b55baabaabbbbbbbbbbbbbaabaa'] # how long the steps are around each axis of each bone: the less one sees of them, the longer
PART = [int(c) for c in '00123123123123453454545454545'] # of the body, for the hips' place and each bone: hips, a leg, the other, trunk and head, an arm, the other. Each has finer steps when it needs them
EVEN = [(-2, 1.6), (-4, -.6)], [(-2, 1)], [] # from which frames one is guessed, and what they weigh: the first of these that are all there
ODD = [(-1, 9 / 16), (1, 9 / 16), (-3, -1 / 16), (3, -1 / 16)], [(-1, .5), (1, .5)], [(-1, 1)]


def order(count):
    """The frames as they come in the file, each with those it is guessed from."""
    for n in (*range(0, count, 2), *range(1, count, 2)): yield n, next([(n + o, w) for o, w in near] for near in (ODD if n % 2 else EVEN) if all(0 <= n + o < count for o, _ in near))


def sent(c, count, rows=None):
    """Of each frame, in `order`, how much finer the steps of each part are, and its numbers: written through `c` if they are given, and else read."""
    sent, sizes = [], {}
    for n, _ in order(count):
        fine, wanted = rows[len(sent)] if rows else ([0] * 6, [0] * len(LONG)); fine = [c.number(('fine', part), v) for part, v in enumerate(fine)]; row = []
        around = [(sizes[n + o], w) for o, w in (((-2, 4), (-4, 2), (-1, 1), (1, 1)) if n % 2 else ((-2, 2), (-4, 2))) if n + o in sizes]
        for i, v in enumerate(wanted): # about as large as in the frames around it, and between them as around the axes before
            size = sum(w * s[i] for s, w in around) // (4 >> fine[PART[i // 3]]) + sum(2 * k * abs(row[-k]) for k in range(1, i % 3 + 1) if n % 2)
            row.append(c.number((n % 2, min(9, size.bit_length())) if n else 'first', v))
        if n: sizes[n] = [abs(v) * (4 >> fine[PART[i // 3]]) for i, v in enumerate(row)]
        sent.append((fine, row))
    return sent


def guessed(done, near):
    """Where the hips should be and how each bone should be turned, going by the frames near it."""
    if not near: return [(0.0, 0.0, 0.0)] + [(1.0, 0.0, 0.0, 0.0)] * len(NAMES)
    def mixed(values): return [sum(w * c for (_, w), c in zip(near, v)) for v in zip(*values)]
    return [mixed([done[n][0] for n, _ in near])] + [unit(mixed([q if dot(q, some[0]) >= 0 else [-c for c in q] for q in some])) for some in zip(*[done[n][1] for n, _ in near])]
def lengths(step, fine): return [step / (40000 << fine[PART[i // 3]]) * v for i, v in enumerate(LONG)] # of the steps, in metres and as the tangent of half a turn


def unpacked(data):
    """The frames of a movement, each with where the hips are and the turn of each bone on the one before, and how many there are in a second."""
    kind, checksum, fps, count, bones, step = struct.unpack_from('<4sIfHBB', data.ljust(16, b'\0'))
    if kind != b'MOV2' or checksum != zlib.crc32(data[8:]) or bones != len(NAMES): raise ValueError('not a whole movement of this version and this body')
    done = [None] * count
    for (n, near), (fine, row) in zip(order(count), sent(Bits(data[16:]), count)):
        lacks = [v * l for v, l in zip(row, lengths(step, fine))]; root, *turns = guessed(done, near)
        done[n] = plus(root, lacks[:3]), [unit(mul(q, (1.0, *lacks[3 * b + 3:3 * b + 6]))) for b, q in enumerate(turns)]
    return done, fps


# Writing it.

def twice(*of): return [(J[bone + L], (s * x, y, z)) for s, L in ((1, 'L'), (-1, 'R')) for bone, x, y, z in of]
SEEN = twice(('wrist', .7, 1.45, -.02), ('fingers', .88, 1.441, -.02), ('foot', .107, .02, .2), ('ankle', .1, .02, -.105)) + twice(('thumb', .815, 1.44, .066), ('elbow', .445, 1.45, -.07), ('collar', .16, 1.52, -.015), ('knee', .095, .52, .07), ('hip', .16, .8, 0)) \
    + [(J[bone], at) for bone, *at in (('head', 0, 1.81, 0), ('head', .06, 1.64, .09), ('spine3', .1, 1.35, .11), ('spine1', .08, 1.12, .11), ('pelvis', .1, .95, -.12))] # places that tell how far the body is off, the first eight on the hands and feet
def up(b): return [b, *up(PARENT[b])] if b >= 0 else [-1]
AFTER = [[b for b in range(len(NAMES)) if on in up(b)] for on in range(-1, len(NAMES))] # the bones that a change of the hips' place or of a bone moves
def spot(e, turns, places): bone, at = SEEN[e]; return plus(places[bone], spin(turns[bone], plus(at, REST[bone], -1)))
def spots(turns, places): return [spot(e, turns, places) for e in range(8)]
def seen_from(on, at, turns, places): return at if on < 0 else spin(back(turns[on]), plus(at, places[on], -1))


def touching(poses, far):
    """Of each frame the hands and feet that move less than so far over the ground, which is -1, over a leg or over the other hand."""
    touch = [set() for _ in poses]
    for e in range(8):
        for on in [-1] + [J[n] for n in ('kneeL', 'kneeR', 'hipL', 'hipR', 'wristL', 'wristR') if NAMES[SEEN[e][0]][:-1] == 'wrist' and J[n] != SEEN[e][0]]:
            way = [seen_from(on, spot(e, *p), *p) for p in poses]
            for n, (a, b, c) in enumerate(zip(way, way[1:], way[2:])):
                if math.dist(a, b) < far and math.dist(b, c) < far: [touch[k].add((e, on)) for k in (n, n + 1, n + 2)]
    return touch


def packed(frames, fps=30.0, most=.002):
    """A movement as the app has it, from frames as `unpacked` gives them. No hand and no foot gets further off than `most` metres, other places half as much again, and what rests stays as still as it was."""
    true = [pose([unit(q) for q in turns], root) for root, turns in frames]; touch = touching(true, .09 / fps); step = round(most * 12000); done, rows = {}, []
    for n, near in order(len(true)):
        turns, places = true[n]; guess = guessed(done, near); want = [spot(e, turns, places) for e in range(len(SEEN))]; limit = [most] * 8 + [most * 1.5] * (len(SEEN) - 8); marks = []
        for e, on in touch[n]:
            here = seen_from(on, want[e], turns, places); marks.append((e, on, here, most / 2))
            for k in (n - 1, n + 1) if n % 2 else (n - 2,):
                if k in done and (e, on) in touch[k]: marks.append((e, on, seen_from(on, spot(e, *done[k][2:]), *done[k][2:]), max(most / 4, math.dist(here, seen_from(on, spot(e, *true[k]), *true[k]))) + n % 2 * most / 10)) # against two frames it can't always be quite as still
        def made(long, turned=frozenset(), old=None, changed=0):
            """The frame with some numbers rounded the other way, of which one has just `changed` since the `old` one: how much it is too far off, its numbers and what they were before rounding, its turns and places, and which of the places are too far off."""
            row, exact, own, now, at, off = map(list, old[1:7]) if old else ([0] * len(LONG), [0] * len(LONG), [0] * len(NAMES), [0] * len(NAMES), [0] * len(NAMES), [0] * len(SEEN))
            def steps(k, lack):
                for i, v in enumerate(lack, k): exact[i] = v = v / long[i]; r = int(math.copysign(math.floor(abs(v) + .35), v)); row[i] = r + (1 if v > r else -1) * (i in turned)
                return [r * l for r, l in zip(row[k:k + 3], long[k:k + 3])]
            if not changed: at[0] = plus(guess[0], steps(0, plus(places[0], guess[0], -1)))
            for b in AFTER[changed]:
                on = now[PARENT[b]] if b else (1.0, 0.0, 0.0, 0.0); w, *v = mul(back(guess[b + 1]), mul(back(on), turns[b])); w = math.copysign(max(abs(w), .001), w)
                own[b] = unit(mul(guess[b + 1], (1.0, *steps(3 * b + 3, [c / w for c in v])))); now[b] = mul(on, own[b])
                if b: at[b] = plus(at[PARENT[b]], spin(on, plus(REST[b], REST[PARENT[b]], -1)))
            for e, (bone, _) in enumerate(SEEN):
                if bone in AFTER[changed]: off[e] = max(0.0, math.dist(spot(e, now, at), want[e]) - limit[e])
            return sum(off) + sum(max(0.0, math.dist(seen_from(on, spot(e, now, at), now, at), mark) - far) for e, on, mark, far in marks), row, exact, own, now, at, off, turned
        def tried(fine): # up to eight numbers are rounded the other way, each time the one that helps most
            long = lengths(step, fine); best = made(long)
            while best[0] and len(best[7]) < 8:
                better = best
                for i, v in enumerate(best[2]):
                    if better[0] and i not in best[7] and abs(v - round(v)) > .2: better = min(better, made(long, best[7] | {i}, best, i // 3), key=lambda m: m[0])
                if better is best: break
                best = better
            return best
        fine = [0] * 6; best = tried(fine)
        while best[0]: # some part needs finer steps: the one that helps most for its size
            parts = {0} | {PART[SEEN[e][0] + 1] for e, off in enumerate(best[6]) if off} | {PART[b + 1] for e, on, *_ in marks for b in (SEEN[e][0], on)}; parts |= {3} if max(parts) > 3 else set(); ways = []
            for p in parts:
                if fine[p] < 2: finer = [v + (k == p) for k, v in enumerate(fine)]; new = tried(finer); ways.append(((best[0] - new[0]) * (1 if new[0] else 1000) / PART.count(p), finer, new))
            if not ways: break
            _, fine, best = max(ways, key=lambda w: w[0])
        done[n] = best[5][0], *best[3:6]; rows.append((fine, best[1]))
    c = Bits(); sent(c, len(rows), rows); data = struct.pack('<fHBB', fps, len(rows), len(NAMES), step) + c.done()
    return struct.pack('<4sI', b'MOV2', zlib.crc32(data)) + data # so that one cut short or damaged is noticed


def at_ease():
    q = standing(torso=6, hips=-8, knees=14, ankles=-6, arm=8, down=72, elbow=26)
    q[J['pelvis']] = euler(0, 0, 2); q[J['neck']] = euler(2, 10, 0); q[J['elbowL']] = euler(0, -38, 0)
    q[J['hipL']] = euler(-6, 8, 9); q[J['hipR']] = euler(-14, -10, -9); q[J['kneeR']] = euler(22); q[J['ankleR']] = euler(-9)
    return (0, -lowest(q), 0), q


if __name__ == '__main__':
    with open(sys.argv[1], 'wb') as f: f.write(packed([at_ease()]))
