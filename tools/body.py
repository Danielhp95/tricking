"""The body that every trick in 3D has: a lean tricker in joggers, a tank and high-tops, made of soft shapes that melt into each other.

    python3 tools/body.py app/src/main/assets/body.bin
"""
import math, struct, sys
from concurrent.futures import ProcessPoolExecutor

NAMES = 'pelvis hipL hipR spine1 kneeL kneeR spine2 ankleL ankleR spine3 footL footR neck collarL collarR head shoulderL shoulderR elbowL elbowR wristL wristR handL handR fingersL fingersR thumbL thumbR'.split()
PARENT = [-1, 0, 0, 0, 1, 2, 3, 4, 5, 6, 7, 8, 9, 9, 9, 12, 13, 14, 16, 17, 18, 19, 20, 21, 22, 23, 20, 21]
J = {n: i for i, n in enumerate(NAMES)}
# Where the joints are while it stands with its arms out: up is y, ahead is z, and its left is x. Long legs, narrow shoulders.
HALF = {'pelvis': (0, 1.0, 0), 'hip': (.085, .945, 0), 'spine1': (0, 1.1, -.005), 'knee': (.095, .52, 0), 'spine2': (0, 1.22, -.005), 'ankle': (.1, .1, -.03), 'spine3': (0, 1.33, -.005),
        'foot': (.105, .035, .105), 'neck': (0, 1.5, -.015), 'collar': (.05, 1.445, -.01), 'head': (0, 1.575, 0), 'shoulder': (.16, 1.45, -.015), 'elbow': (.445, 1.45, -.025),
        'wrist': (.7, 1.45, -.02), 'hand': (.792, 1.446, -.016), 'fingers': (.838, 1.443, -.016), 'thumb': (.728, 1.446, .008)}
REST = [HALF[n] if n in HALF else tuple(c * (-1 if n[-1] == 'R' and k == 0 else 1) for k, c in enumerate(HALF[n[:-1]])) for n in NAMES]
SKIN, LIGHT, DARK, ORANGE, BLACK, TEAL, SAND, FUR, GOLD, IRON, CRIMSON, GLOW, HIDE = range(13) # as in ui/Theme.kt


# Shapes. Each is a function of a place that says how far outside of it that is, in metres, and is below 0 inside.

def ball(c, r):
    (cx, cy, cz), (rx, ry, rz) = c, r
    def far(x, y, z):
        a, b, d = (x - cx) / rx, (y - cy) / ry, (z - cz) / rz
        k = math.sqrt(a * a + b * b + d * d)
        return k * (k - 1) / math.sqrt((a / rx) ** 2 + (b / ry) ** 2 + (d / rz) ** 2) if k > 1e-6 else -min(r)
    return far


def bar(a, b, ra, rb):
    d = [q - p for p, q in zip(a, b)]; n = sum(c * c for c in d)
    def far(x, y, z):
        p = (x - a[0], y - a[1], z - a[2])
        t = min(1, max(0, (p[0] * d[0] + p[1] * d[1] + p[2] * d[2]) / n))
        return math.sqrt((p[0] - d[0] * t) ** 2 + (p[1] - d[1] * t) ** 2 + (p[2] - d[2] * t) ** 2) - ra - (rb - ra) * t
    return far


def tube(axis, stations, square=2.0, fold=None):
    """Along an axis, with a middle and two half widths at some places on it, and smoothly between them. Its ends are flat."""
    stations = sorted(stations); first, last = stations[0][0], stations[-1][0]
    step = .002; table = []
    for n in range(int((last - first) / step) + 2):
        v = min(last, first + n * step)
        k = max(0, min(len(stations) - 2, max(i for i, s in enumerate(stations) if s[0] <= v)))
        a, b = stations[k], stations[k + 1]; before, after = stations[max(0, k - 1)], stations[min(len(stations) - 1, k + 2)]
        t = (v - a[0]) / (b[0] - a[0]); span = b[0] - a[0]; row = []
        for c in range(1, 5):
            m = (b[c] - before[c]) / (b[0] - before[0]) * span; n_ = (after[c] - a[c]) / (after[0] - a[0]) * span
            row.append((2*t**3 - 3*t*t + 1) * a[c] + (t**3 - 2*t*t + t) * m + (3*t*t - 2*t**3) * b[c] + (t**3 - t*t) * n_)
        table.append(row)
    def far(x, y, z):
        v, p, q = (y, x, z) if axis == 'y' else (x, z, y) if axis == 'x' else (z, x, y)
        cp, cq, rp, rq = table[min(len(table) - 1, max(0, int((v - first) / step)))]
        a, b = abs(p - cp) / rp, abs(q - cq) / rq
        k = (a ** square + b ** square) ** (1 / square)
        if k > 1e-6: side = (k - 1) / (k ** (1 - square) * math.hypot(a ** (square - 1) / rp, b ** (square - 1) / rq))
        else: side = -min(rp, rq)
        if fold: side += fold(v, math.atan2(q - cq, p - cp))
        end = max(first - v, v - last)
        return math.hypot(side, end) if side > 0 and end > 0 else rounded(side, end, .012)
    return far


def through(knots):
    """A smooth way through some places, and through whatever else is said of each."""
    way = []
    for i in range(len(knots) - 1):
        a, b = knots[i], knots[i + 1]; before, after = knots[max(0, i - 1)], knots[min(len(knots) - 1, i + 2)]
        for n in range(5):
            f = n / 5; way.append([(2*f**3 - 3*f*f + 1) * a[c] + (f**3 - 2*f*f + f) * (b[c] - before[c]) / 2 + (3*f*f - 2*f**3) * b[c] + (f**3 - f*f) * (after[c] - a[c]) / 2 for c in range(len(a))])
    return way + [knots[-1]]
def rope(*knots):
    """Round and thin, along a smooth way through some places, each with how thick it is there."""
    way = through(knots); parts = [bar(a[:3], b[:3], a[3], b[3]) for a, b in zip(way, way[1:])]
    return lambda x, y, z: min(part(x, y, z) for part in parts)
def ribbon(*knots, thick=.0082):
    """Flat, along a smooth way through some places, each with half its width there and how far it is turned around the way, in degrees."""
    way = through(knots); across = []
    for i, k in enumerate(way): # what lies across it there: level, and then turned
        a, b = way[max(0, i - 1)], way[min(len(way) - 1, i + 1)]; t = [q - p for p, q in zip(a[:3], b[:3])]; n = math.sqrt(sum(c * c for c in t)); t = [c / n for c in t]
        u = [(c == 0) - t[0] * t[c] for c in range(3)]; n = math.sqrt(sum(c * c for c in u)); u = [c / n for c in u]
        w = [t[1] * u[2] - t[2] * u[1], t[2] * u[0] - t[0] * u[2], t[0] * u[1] - t[1] * u[0]]; c, e = math.cos(math.radians(k[4])), math.sin(math.radians(k[4])); across.append([p * c + q * e for p, q in zip(u, w)])
    parts = [(a[:3], [q - p for p, q in zip(a[:3], b[:3])], a[3], b[3] - a[3], u, [q - p for p, q in zip(u, v)]) for a, b, u, v in zip(way, way[1:], across, across[1:])]
    def far(x, y, z):
        best = 9
        for (ax, ay, az), (dx, dy, dz), wide, more, u, du in parts:
            px, py, pz = x - ax, y - ay, z - az; s = min(1, max(0, (px * dx + py * dy + pz * dz) / (dx * dx + dy * dy + dz * dz))); px -= dx * s; py -= dy * s; pz -= dz * s
            on_it = px * (u[0] + du[0] * s) + py * (u[1] + du[1] * s) + pz * (u[2] + du[2] * s); rest = math.sqrt(max(0, px * px + py * py + pz * pz - on_it * on_it))
            best = min(best, rounded(abs(on_it) - wide - more * s, rest - thick, .008) if abs(on_it) < wide + more * s or rest < thick else math.hypot(abs(on_it) - wide - more * s, rest - thick))
        return best
    return far


def melted(a, b, k):
    h = max(k - abs(a - b), 0) / k
    return min(a, b) - h * h * k / 4
def rounded(a, b, k): return -melted(-a, -b, k)
def join(k, *shapes):
    def far(x, y, z):
        d = shapes[0](x, y, z)
        for s in shapes[1:]: d = melted(d, s(x, y, z), k)
        return d
    return far
def without(shape, *others, k=.012):
    def far(x, y, z):
        d = shape(x, y, z)
        for o in others: d = rounded(d, -o(x, y, z), k)
        return d
    return far
def only(shape, side, k=.008): return lambda x, y, z: rounded(shape(x, y, z), side(x, y, z), k)
def grown(shape, by): return lambda x, y, z: shape(x, y, z) - by
def both(shape): return lambda x, y, z: shape(abs(x), y, z)


# From shapes to skin.

def skin(far, low, high, h):
    """Points on the surface about h apart, the way out at each, and triangles between them."""
    big = 4 * h; n = [math.ceil((b - a) / big) for a, b in zip(low, high)]; seen = {}
    def value(i, j, k):
        v = seen.get((i, j, k))
        if v is None: v = seen[i, j, k] = far(low[0] + i * h, low[1] + j * h, low[2] + k * h)
        return v
    def slope(x, y, z, e=.0015):
        g = (far(x + e, y, z) - far(x - e, y, z), far(x, y + e, z) - far(x, y - e, z), far(x, y, z + e) - far(x, y, z - e))
        length = math.sqrt(sum(c * c for c in g)) or 1e-9
        return [c / length for c in g], length / (2 * e)
    eight = [(i, j, k) for i in (0, 1) for j in (0, 1) for k in (0, 1)]
    edges = [(a, b) for a in range(8) for b in range(a + 1, 8) if sum(abs(p - q) for p, q in zip(eight[a], eight[b])) == 1]
    points, ways, index = [], [], {}
    for I in range(n[0]):
        for K in range(n[2]):
            for L in range(n[1]):
                if abs(far(low[0] + (I + .5) * big, low[1] + (L + .5) * big, low[2] + (K + .5) * big)) > big * 1.3: continue
                for i in range(I * 4, I * 4 + 4):
                    for j in range(L * 4, L * 4 + 4):
                        for k in range(K * 4, K * 4 + 4):
                            v = [value(i + a, j + b, k + c) for a, b, c in eight]
                            if (min(v) < 0) == (max(v) < 0): continue
                            cross = []
                            for a, b in edges:
                                if (v[a] < 0) != (v[b] < 0):
                                    t = v[a] / (v[a] - v[b]); cross.append([p + (q - p) * t for p, q in zip(eight[a], eight[b])])
                            p = [o + (c + sum(x[d] for x in cross) / len(cross)) * h for d, (o, c) in enumerate(zip(low, (i, j, k)))]
                            for _ in range(3):
                                way, steep = slope(*p); by = max(-h / 2, min(h / 2, far(*p) / max(steep, .3)))
                                p = [a - w * by for a, w in zip(p, way)]
                            index[i, j, k] = len(points); points.append(p); ways.append(slope(*p)[0])
    faces = []
    for i, j, k in index:
        here = value(i, j, k) < 0
        for there, ring in (((i + 1, j, k), ((i, j-1, k-1), (i, j, k-1), (i, j, k), (i, j-1, k))), ((i, j + 1, k), ((i-1, j, k-1), (i-1, j, k), (i, j, k), (i, j, k-1))),
                            ((i, j, k + 1), ((i-1, j-1, k), (i, j-1, k), (i, j, k), (i-1, j, k)))):
            if (value(*there) < 0) == here: continue
            q = [index.get(c) for c in ring]
            if None in q: continue
            if not here: q.reverse()
            faces += [(q[0], q[1], q[2]), (q[0], q[2], q[3])]
    return points, ways, faces


# Which bones hold a point.

def smooth(a, b, v):
    t = min(1, max(0, (v - a) / (b - a)))
    return t * t * (3 - 2 * t)
def chain(v, *links):
    """From one bone to the next, each taking over around a place on the way."""
    held = {links[0]: 1.0}; last = links[0]
    for at, reach, bone in links[1:]:
        s = smooth(at - reach, at + reach, v)
        held[bone] = held[last] * s; held[last] *= 1 - s; last = bone
    return held
def trunk(x, y, z):
    held = chain(y, 'pelvis', (1.08, .06, 'spine1'), (1.2, .06, 'spine2'), (1.31, .06, 'spine3'), (1.5, .03, 'neck'), (1.59, .03, 'head'))
    side = 'L' if x > 0 else 'R'; out = smooth(.07, .15, abs(x)) * smooth(1.28, 1.4, y)
    top = held.pop('spine3') if 'spine3' in held else 0
    held.update({'spine3': top * (1 - out), 'collar' + side: top * out})
    return held
def arm(x, y, z):
    s = 'L' if x > 0 else 'R'; a = abs(x)
    held = chain(a, 'body', (.165, .055, 'shoulder' + s), (.445, .045, 'elbow' + s), (.7, .025, 'wrist' + s), (.792, .014, 'hand' + s), (.838, .01, 'fingers' + s))
    low = (1 - smooth(1.3, 1.41, y)) * (1 - smooth(.18, .23, a)) # the side of the trunk stays with the trunk
    body = held.pop('body') + held['shoulder' + s] * low; held['shoulder' + s] *= 1 - low
    if a > .72: # the thumb goes its own way
        own = smooth(-.004, .008, PALM_AND_FINGERS(a, y, z) - THUMB(a, y, z)) * smooth(.0, .024, (a - .728) * .77 + (z - .008) * .64)
        held = {b: w * (1 - own) for b, w in held.items()}; held['thumb' + s] = own
    for bone, w in trunk(x, y, z).items(): held[bone] = held.get(bone, 0) + w * body
    return held
def leg(x, y, z):
    s = 'L' if x > 0 else 'R'; inner = 1 - smooth(.0, .07, abs(x))
    return chain(-y, 'pelvis', (-.915 + .055 * inner, .075, 'hip' + s), (-.52, .065, 'knee' + s), (-.03, .02, 'ankle' + s))
def thigh(x, y, z): return chain(-y, 'pelvis', (-.915 + .055 * (1 - smooth(.0, .07, abs(x))), .075, 'hip' + ('L' if x > 0 else 'R')))
def shoe(x, y, z):
    s = 'L' if x > 0 else 'R'; toes = smooth(.09, .135, z) * (1 - smooth(.08, .14, y))
    return {'ankle' + s: 1 - toes, 'foot' + s: toes}
def on(bone): return lambda x, y, z: {bone: 1.0}


# The body and its clothes: a shape, the box it lies in, how fine, its colour, and what holds it.

SKULL = ball((0, 1.678, -.006), (.077, .1, .096))
HEAD = join(.028, join(.04, SKULL, ball((0, 1.622, .026), (.056, .07, .064)), ball((0, 1.652, .082), (.013, .03, .017))), both(ball((.077, 1.655, -.008), (.011, .026, .017))),
            tube('y', [(1.42, 0, -.026, .066, .056), (1.48, 0, -.022, .053, .051), (1.54, 0, -.014, .049, .05), (1.6, 0, -.006, .048, .05)]))
ARM = [(.1, -.012, 1.442, .05, .046), (.17, -.014, 1.45, .055, .052), (.24, -.016, 1.452, .048, .046), (.33, -.02, 1.451, .043, .041), (.41, -.024, 1.45, .034, .033), (.45, -.025, 1.45, .033, .031),
       (.51, -.023, 1.45, .040, .035), (.57, -.021, 1.45, .036, .031), (.65, -.02, 1.45, .027, .022), (.72, -.02, 1.45, .026, .019)]
FOREARMS = both(tube('x', [s for s in ARM if s[0] > .2]))
TORSO = tube('y', [(1.1, 0, -.002, .1, .076), (1.24, 0, -.004, .118, .087), (1.35, 0, -.006, .132, .092), (1.42, 0, -.012, .118, .076), (1.47, 0, -.018, .07, .055)])
ARMS = both(join(.035, TORSO, tube('x', ARM), bar((0, 1.51, -.03), (.13, 1.458, -.018), .036, .036)))
PALM = tube('x', [(.685, -.02, 1.45, .025, .018), (.72, -.018, 1.45, .035, .019), (.76, -.016, 1.448, .044, .018), (.795, -.016, 1.446, .044, .014)])
FINGERS = [bar((.79, 1.446, z), (.886 - long, 1.441, z * 1.1), .0112, .0092) for z, long in ((-.05, .02), (-.027, .005), (-.003, 0), (.021, .007))]
THUMB = join(.01, bar((.722, 1.446, .006), (.768, 1.442, .044), .0155, .0125), bar((.768, 1.442, .044), (.806, 1.44, .06), .0122, .0098))
PALM_AND_FINGERS = join(.009, PALM, *FINGERS)
HAND = both(join(.014, PALM_AND_FINGERS, THUMB))


def folds(v, turn):
    """Trousers crease at the ankle, where there is too much of them, and a little at the knee."""
    return -.0075 * (1 - smooth(.2, .34, v)) * math.sin(v * 95 + 1.2 * math.sin(turn + .6)) - .004 * math.exp(-((v - .5) / .07) ** 2) * math.sin(v * 80 + 1.5 * math.cos(turn))
LEG = tube('y', [(.13, .1, -.028, .043, .05), (.17, .1, -.027, .052, .06), (.26, .1, -.026, .067, .08), (.38, .099, -.016, .073, .088), (.52, .098, 0, .075, .088), (.68, .098, .002, .084, .1), (.82, .097, 0, .087, .106), (.95, .08, 0, .072, .096)], fold=folds)
SEAT = tube('y', [(.83, 0, -.004, .05, .05), (.87, 0, -.006, .122, .096), (.92, 0, -.007, .14, .108), (.97, 0, -.005, .13, .1), (1.03, 0, 0, .112, .086)])
JOGGERS = both(join(.045, SEAT, LEG)) # the legs stand a little apart, so that they part at the crotch
BAGGY = both(join(.045, SEAT, tube('y', [(.05, .117, -.012, .094, .122), (.1, .115, -.018, .097, .12), (.22, .113, -.022, .097, .116), (.38, .111, -.012, .095, .111), (.52, .109, 0, .093, .107), (.68, .107, .002, .095, .113), (.82, .103, 0, .093, .113), (.95, .08, 0, .074, .098)],
                  fold=lambda v, turn: folds(v, turn) * 1.35)))
def thin(cloth): # a stripe lies on the cloth, and only just goes into it
    return lambda x, y, z: abs(cloth(x, y, z) + .006) - .0095
def down_the_side(cloth, low):
    on_it = thin(cloth)
    return lambda x, y, z: max(on_it(x, y, z), abs(z + .004) - .015, .1 - abs(x), low - y, y - .995)
TANK = without(tube('y', [(.935, 0, -.002, .158, .125), (1.0, 0, -.002, .148, .117), (1.12, 0, -.002, .134, .104), (1.25, 0, -.004, .138, .105), (1.35, 0, -.006, .147, .108), (1.43, 0, -.012, .13, .092), (1.485, 0, -.018, .09, .066)],
                    fold=lambda v, turn: -.004 * (1 - smooth(1.05, 1.3, v)) * math.sin(5 * turn + v * 14)),
               ball((0, 1.535, .02), (.07, .085, .078)), both(ball((.192, 1.4, -.01), (.078, .115, .13))))


UPPER = join(.03, ball((.107, .046, .135), (.047, .04, .072)), ball((.103, .066, .05), (.043, .053, .092)), ball((.1, .062, -.045), (.041, .055, .048)),
             tube('y', [(.05, .1, -.034, .042, .053), (.11, .1, -.032, .040, .05), (.18, .1, -.032, .046, .055)]))
SNEAKER = both(only(UPPER, lambda x, y, z: .02 - y))
SOLE = both(tube('z', [(-.108, .1, .021, .024, .016), (-.09, .1, .021, .04, .021), (-.03, .101, .021, .044, .021), (.04, .104, .02, .046, .02), (.11, .108, .021, .053, .021), (.165, .108, .023, .049, .02), (.205, .107, .026, .03, .016)], square=3.4))
TOE = both(only(ball((.107, .044, .137), (.0505, .036, .0755)), lambda x, y, z: .152 - z))


def top(body, sleeve, neck, ripple):
    """A shirt with sleeves, in folds that a ripple says how deep they are."""
    trunk_ = tube('y', body, fold=lambda v, turn: -.004 * (1 - smooth(1.05, 1.3, v)) * math.sin(5 * turn + v * 14))
    return without(join(.05, trunk_, both(tube('x', sleeve, fold=ripple))), neck)
COLLAR = ball((0, 1.55, .016), (.062, .08, .068))
LOOSE = [(1.12, 0, -.002, .152, .118), (1.25, 0, -.004, .154, .117), (1.36, 0, -.006, .156, .114), (1.44, 0, -.012, .132, .094), (1.49, 0, -.018, .088, .068)]
TEE = top([(.89, 0, -.002, .17, .135), (.98, 0, -.002, .162, .127)] + LOOSE, [(.08, -.012, 1.425, .078, .078), (.18, -.014, 1.436, .078, .072), (.28, -.017, 1.438, .079, .073), (.375, -.02, 1.434, .086, .08)], COLLAR,
          lambda v, turn: -.0045 * smooth(.2, .3, v) * math.sin(3 * turn + v * 30))
LONG = [(.08, -.012, 1.425, .078, .078), (.18, -.014, 1.438, .075, .07), (.3, -.018, 1.445, .067, .062), (.445, -.025, 1.447, .063, .058), (.56, -.023, 1.446, .061, .056), (.645, -.021, 1.446, .055, .049), (.68, -.02, 1.449, .036, .031), (.71, -.02, 1.449, .035, .03)]
def gathered(v, turn): # above the cuff, and a little at the elbow
    return -.006 * smooth(.5, .6, v) * (1 - smooth(.655, .68, v)) * math.sin(v * 130 + math.sin(turn)) - .004 * math.exp(-((v - .445) / .05) ** 2) * math.sin(v * 100 + turn)
GATHERED = [(.915, 0, -.003, .156, .125), (.955, 0, -.003, .157, .126), (1.0, 0, -.002, .17, .137)]
HOOD = join(.03, lambda x, y, z: math.hypot(math.hypot(x, (z + .034) * .84) - .086, (y - 1.487 + .3 * (z + .034)) * .9) - .034, ball((0, 1.45, -.135), (.094, .078, .05)))
HOODIE = join(.03, top(GATHERED + LOOSE, LONG, COLLAR, gathered), without(HOOD, ball((0, 1.57, .02), (.06, .1, .066))))
CORDS = both(join(.004, bar((.034, 1.468, .084), (.043, 1.405, .108), .006, .006), bar((.043, 1.412, .107), (.0445, 1.392, .112), .0085, .0085)))
JACKET = join(.02, top(GATHERED + LOOSE, LONG, COLLAR, gathered), tube('y', [(1.44, 0, -.018, .092, .08), (1.49, 0, -.018, .072, .069), (1.525, 0, -.015, .066, .066)]))
def along_the_arm(cloth):
    on_it = thin(cloth)
    return lambda x, y, z: max(on_it(x, y, z), abs(z + .018) - .016, 1.44 - y, .115 - abs(x), abs(x) - .655)

# Sun Wukong, the monkey king, dressed for war

def tilted(shape, x0, y0, degrees):
    """Turned around the way ahead, at a place: its left side goes up."""
    c, s = math.cos(math.radians(degrees)), math.sin(math.radians(degrees))
    return lambda x, y, z: shape(x0 + (x - x0) * c + (y - y0) * s, y0 - (x - x0) * s + (y - y0) * c, z)
def front(shape, x, y):
    """How far ahead its surface is there."""
    z = .25
    while shape(x, y, z) > .0001: z -= max(.0002, min(.01, shape(x, y, z) * .6)); assert z > 0, (x, y)
    return z
def along(one, other, r): return lambda x, y, z: math.hypot(one(x, y, z), other(x, y, z)) - r # a cord where two surfaces meet
def in_rows(shape, way, turn, first, high, count, n, flare):
    """Rows of round scales that lie over each other, each a little wider at its edge, and the gold along these edges."""
    def edge(r, a): return first + (r + 1) * high - .36 * high * (1 - abs(math.sin(n * a / 2 + r * math.pi / 2)))
    def plates(x, y, z):
        v, a, d = way(x, y, z), turn(x, y, z), shape(x, y, z)
        return min(max(d - flare * min(1.2, max(0, (v - first) / high - r)), v - edge(r, a), first + r * high - .012 - v) for r in range(count))
    def edges(x, y, z):
        v, a, d = way(x, y, z), turn(x, y, z), shape(x, y, z)
        return min(math.hypot(d - flare * .86, (v - edge(r, a)) * .85) for r in range(count)) - .0068
    return plates, edges

SCALP = join(.022, grown(SKULL, .011), ball((0, 1.63, .028), (.052, .056, .062)), tube('y', [(1.42, 0, -.026, .07, .06), (1.48, 0, -.022, .058, .056), (1.54, 0, -.014, .054, .055), (1.6, 0, -.006, .052, .054)]))
FACE = join(.014, both(ball((.029, 1.692, .072), (.036, .034, .037))), ball((0, 1.642, .1), (.0385, .036, .056)), bar((0, 1.705, .092), (0, 1.67, .142), .0115, .0135))
BROWS = both(bar((.004, 1.708, .113), (.07, 1.738, .074), .0145, .0115))
LOCKS = [((0, 1.765, .015), (0, 1.812, -.165), .042), ((.034, 1.757, .02), (.05, 1.8, -.15), .036), ((.058, 1.725, .0), (.1, 1.75, -.145), .034), ((.066, 1.685, -.02), (.122, 1.69, -.12), .032), ((.058, 1.645, -.04), (.098, 1.615, -.135), .034),
         ((.02, 1.64, -.06), (.035, 1.56, -.15), .042), ((.02, 1.71, -.06), (.022, 1.69, -.19), .042), # the mane, swept back
         ((.07, 1.69, .042), (.124, 1.655, -.005), .02), ((.064, 1.66, .046), (.118, 1.597, .012), .021), ((.05, 1.63, .052), (.082, 1.553, .04), .019), ((.012, 1.612, .078), (.014, 1.553, .092), .017)] # and what frames the face
MONKEY = join(.009, join(.016, SCALP, BROWS, both(tilted(ball((.099, 1.7, -.014), (.011, .036, .024)), .099, 1.7, -22))), both(lambda x, y, z: min(lock(x, y, z) for lock in [bar(a, b, r, .0065) for a, b, r in LOCKS])))
SOCKETS = join(.002, both(tilted(ball((.032, 1.694, front(FACE, .032, 1.694) - .006), (.0245, .0105, .0095)), .032, 1.694, 24)), ball((0, 1.666, front(FACE, 0, 1.666) - .004), (.0155, .008, .008)),
               rope(*[(x, y, front(FACE, x, y) - .0008, r) for x, y, r in ((-.031, 1.6225, .0044), (-.026, 1.6285, .0048), (-.014, 1.6335, .0048), (0, 1.6355, .0048), (.014, 1.6335, .0048), (.026, 1.6285, .0048), (.031, 1.6225, .0044))]))
EYES = both(tilted(ball((.0325, 1.6935, front(FACE, .0325, 1.6935) - .0015), (.0165, .0056, .0075)), .0325, 1.6935, 24))
FANGS = both(bar((.0165, 1.6335, front(FACE, .0165, 1.6335) + .0025), (.0185, 1.609, front(FACE, .0185, 1.6135) + .0045), .0066, .003))
CIRCLET = join(.005, only(grown(SKULL, .0205), lambda x, y, z: abs(y - 1.752 - .06 * z) - .0088), rope((-.034, 1.796, .082, .0052), (-.026, 1.77, .094, .0066), (0, 1.752, .103, .008), (.026, 1.77, .094, .0066), (.034, 1.796, .082, .0052)),
               both(ball((.05, 1.764, .072), (.012, .012, .012))))
NEEDLE = join(.003, bar((.098, 1.708, .062), (.119, 1.722, -.052), .0052, .0052), bar((.098, 1.708, .062), (.1006, 1.7098, .048), .0075, .0075), bar((.1164, 1.7203, -.038), (.119, 1.722, -.052), .0075, .0075)) # his staff, made small, behind the ear
FEATHERS = both(rope((.05, 1.768, .056, .0065), (.066, 1.803, -.02, .0085), (.088, 1.822, -.13, .0095), (.114, 1.798, -.25, .009), (.138, 1.728, -.365, .0068)))

PLATE = tube('y', [(1.0, 0, -.002, .135, .106), (1.1, 0, -.002, .14, .111), (1.18, 0, -.003, .146, .115), (1.25, 0, -.004, .151, .119), (1.35, 0, -.006, .158, .121), (1.43, 0, -.012, .138, .101), (1.49, 0, -.018, .1, .076)])
OPEN_NECK = ball((0, 1.55, .025), (.074, .09, .086)); OPEN_ARMS = both(ball((.202, 1.405, -.01), (.078, .115, .13)))
def hem(x, y, z): return 1.103 + .2 * abs(x) - y
CUIRASS = without(only(PLATE, hem), OPEN_NECK, OPEN_ARMS)
edging = lambda x, y, z: min(cord(x, y, z) for cord in EDGING) # gold along the hem and the arms
EDGING = [along(PLATE, other, .0078) for other in (hem, OPEN_ARMS)]
WAIST = tube('y', [(.93, 0, -.004, .158, .13), (.99, 0, -.003, .146, .119), (1.06, 0, -.002, .136, .108), (1.13, 0, -.002, .133, .104), (1.2, 0, -.003, .132, .103)])
LAMES, LAME_EDGES = in_rows(WAIST, lambda x, y, z: -y, lambda x, y, z: math.atan2(z, x), -1.158, .056, 3, 14, .011)
GUARD_ = tube('x', [(.092, -.016, 1.455, .082, .078), (.14, -.016, 1.462, .09, .085), (.2, -.017, 1.462, .086, .08), (.27, -.019, 1.46, .078, .07), (.345, -.021, 1.457, .068, .058), (.37, -.021, 1.457, .066, .056)])
def GUARD(x, y, z): return GUARD_(x, y, z) - .016 * math.exp(-((z + .016) / .022) ** 2) * smooth(1.47, 1.52, y) if x > .05 else 1
GUARD_ROWS, GUARD_EDGES = in_rows(GUARD, lambda x, y, z: x, lambda x, y, z: math.atan2(y - 1.455, z + .016) + math.pi / 7, .098, .08, 3, 7, .016)
def over_the_arm(x, y, z): return 1.448 - .25 * max(0, .16 - x) - y
SHOULDER = only(GUARD_ROWS, over_the_arm); SHOULDER_EDGES = only(lambda x, y, z: min(GUARD_EDGES(x, y, z), math.hypot(GUARD(x, y, z), x - .096) - .007), over_the_arm)

ARMLET = tube('x', [(.485, -.024, 1.45, .052, .047), (.52, -.023, 1.45, .05, .045), (.6, -.021, 1.45, .041, .036), (.69, -.02, 1.45, .033, .028)])
BRACERS = both(join(.008, ARMLET, rope((.54, 1.452, -.056, .013), (.49, 1.456, -.076, .0125), (.442, 1.462, -.088, .008)))) # with a blade over the elbow
BRACER_EDGES = both(lambda x, y, z: math.hypot(ARMLET(x, y, z), min(abs(x - .497), abs(x - .678), abs(x - .592))) - .0072)
ARMBAND = join(.006, tube('x', [(-.35, -.02, 1.451, .053, .052), (-.32, -.019, 1.451, .058, .056), (-.27, -.017, 1.452, .057, .055), (-.24, -.016, 1.452, .054, .052)], fold=lambda v, turn: -.004 * math.sin(v * 170 + 1.5 * turn)))

MANTLE = without(lambda x, y, z: rounded(rounded(abs(PLATE(x, y, z) - .013) - .0105, max(z + .02 - .5 * max(0, y - 1.4), y - 1.475), .012), 1.15 + .055 * abs(math.sin(x * 30 + 1)) + .03 * math.sin(x * 19) - y, .01), grown(OPEN_ARMS, .012), k=.012)
SCARF = join(.012, lambda x, y, z: math.hypot(math.hypot(x, (z + .012) * 1.02) - .083 - .004 * math.sin(4 * math.atan2(z, x)), (y - 1.478 + .3 * (z + .012)) * .8) - .027 - .003 * math.sin(3 * math.atan2(z, x) + y * 90), MANTLE)
BELT = join(.008, only(grown(WAIST, .0195), lambda x, y, z: abs(y - .976 + .05 * x) - .0235), rope((-.09, .968, .124, .014), (-.105, .915, .141, .016), (-.108, .86, .145, .013)))
BUCKLE = join(.004, ball((0, .976, .139), (.034, .032, .015)), both(rope((.012, .998, .146, .006), (.03, 1.012, .139, .0065), (.047, .998, .131, .006))))
def pelt(x, y, z): # longer over the right leg, and torn
    a = math.atan2(z, abs(x) - .11); low = (.765 if x > 0 else .69) + .024 * math.sin(4 * a) + .006 * math.sin(9 * a + 1)
    return low - y
TIGER = only(both(join(.045, grown(SEAT, .013), tube('y', [(.65, .116, .004, .098, .118), (.76, .11, .003, .098, .118), (.84, .102, 0, .096, .115), (.95, .08, 0, .08, .104)]), tube('y', [(.93, 0, -.004, .156, .127), (.985, 0, -.003, .15, .122)]))), pelt)
def tiger_stripes():
    on_it = thin(TIGER)
    return lambda x, y, z: max(on_it(x, y, z), (.35 - math.sin(y * 84 + 2.4 * math.sin(2 * math.atan2(z, abs(x) - .1)))) / 66, y - .95)
TAIL = rope((0, .97, -.085, .021), (0, .88, -.18, .02), (-.01, .84, -.31, .019), (-.02, .9, -.43, .018), (-.03, 1.03, -.5, .017), (-.035, 1.15, -.49, .016), (-.03, 1.21, -.42, .0135))

BREECHES = both(join(.045, SEAT, tube('y', [(.345, .1, -.024, .056, .064), (.38, .1, -.02, .074, .088), (.45, .099, -.008, .083, .1), (.54, .098, .001, .081, .096), (.68, .098, .002, .085, .102), (.82, .097, 0, .087, .106), (.95, .08, 0, .072, .096)],
                    fold=lambda v, turn: -.006 * (1 - smooth(.42, .56, v)) * math.sin(5 * turn + v * 20) - .004 * math.exp(-((v - .53) / .06) ** 2) * math.sin(v * 80 + 1.5 * math.cos(turn)))))
SHIN = [(.1, .1, -.031, .044, .05), (.16, .1, -.032, .046, .052), (.24, .1, -.034, .054, .061), (.33, .1, -.03, .062, .07), (.4, .1, -.02, .06, .067)]
def wrapped(v, turn): return -.0045 * abs(math.sin(v * 62 + turn / 2))
WRAPS = tube('y', SHIN, fold=wrapped)
GREAVE = tube('y', [(.13, .1, -.03, .054, .062), (.2, .1, -.031, .061, .07), (.3, .1, -.029, .072, .084), (.38, .1, -.02, .084, .102), (.46, .099, -.008, .093, .115), (.54, .098, .002, .09, .114)])
def greave_edge(x, y, z): # it ends in a point over the knee
    return max(y - .455 - .07 * math.exp(-((x - .1) / .034) ** 2), .15 - y, -.03 - z)
def ridged(x, y, z): return GREAVE(x, y, z) - .011 * math.exp(-((x - .1) / .016) ** 2) * smooth(0, .03, z)
SHINGUARD = only(ridged, greave_edge); SHINGUARD_EDGES = along(ridged, greave_edge, .0072)

HAIR = only(lambda x, y, z: SKULL(x, y, z) - .0075 - .003 * math.sin(x * 140) * math.sin(z * 130 + y * 90), lambda x, y, z: 1.672 + .62 * z - y)
HEADBAND = join(.012, only(grown(SKULL, .0145), lambda x, y, z: abs(y - 1.703 - .12 * z) - .017), ball((0, 1.688, -.115), (.017, .015, .013)),
                bar((.004, 1.686, -.119), (.036, 1.6, -.154), .008, .013), bar((-.004, 1.686, -.119), (-.022, 1.568, -.138), .008, .013))
CAP = join(.006, without(only(grown(ball((0, 1.686, -.008), (.078, .102, .098)), .0155), lambda x, y, z: 1.692 + .1 * z - y), ball((0, 1.722, .1), (.036, .022, .06)), k=.006), ball((0, 1.803, -.01), (.012, .009, .012)))
def peak(x, y, z): # bent down at its sides
    return max(math.hypot(x / .088, (z + .07) / .15) * .088 - .088, abs(y - 1.692 - .3 * (z + .09) + 2.6 * x * x) - .0075, z + .085)
BEANIE = only(ball((0, 1.708, -.02), (.094, .115, .112)), lambda x, y, z: 1.7 + .34 * z - y)
CUFF = only(grown(ball((0, 1.684, -.01), (.081, .102, .099)), .019), lambda x, y, z: abs(y - 1.706 - .34 * z) - .025)
BUCKET = join(.012, tube('y', [(1.68, 0, -.006, .103, .118), (1.73, 0, -.006, .096, .111), (1.79, 0, -.006, .086, .099), (1.8, 0, -.006, .083, .096)]), tube('y', [(1.65, 0, -.006, .15, .165), (1.672, 0, -.006, .128, .144), (1.7, 0, -.006, .1, .115)]))
WRISTBAND = tube('x', [(-.685, -.02, 1.45, .033, .029), (-.66, -.02, 1.45, .036, .032), (-.635, -.02, 1.45, .033, .029)])

# Kite, dressed for the wind: what is loose on them streams behind

PONYTAIL = join(.014, rope((0, 1.752, -.066, .022), (0, 1.79, -.108, .021), (0, 1.79, -.168, .03), (.008, 1.722, -.222, .031), (.018, 1.622, -.246, .023), (.036, 1.53, -.262, .006)),
                rope((0, 1.79, -.13, .02), (-.016, 1.765, -.196, .026), (-.032, 1.68, -.25, .02), (-.046, 1.6, -.29, .006)), rope((0, 1.79, -.14, .02), (.02, 1.775, -.19, .022), (.05, 1.712, -.232, .015), (.074, 1.66, -.272, .005)))
TIE = ball((0, 1.781, -.095), (.029, .022, .019))
STREAMERS = [ribbon((.022, 1.478, -.082, .024, 12), (.05, 1.442, -.165, .031, 26), (.092, 1.355, -.262, .038, 6), (.088, 1.262, -.36, .042, -18), (.126, 1.196, -.475, .044, 8), (.118, 1.09, -.578, .047, 30)),
             ribbon((-.016, 1.478, -.084, .023, -10), (-.05, 1.42, -.158, .03, -24), (-.05, 1.318, -.232, .036, 4), (-.092, 1.226, -.318, .039, 22), (-.086, 1.134, -.404, .042, -6))]
WINDSCARF = join(.012, lambda x, y, z: math.hypot(math.hypot(x, (z + .014) * 1.02) - .079 - .005 * math.sin(3 * math.atan2(z, x) + 1), (y - 1.492 + .34 * (z + .014)) * .74) - .0285 - .0035 * math.sin(2 * math.atan2(z, x) + y * 100), ball((0, 1.482, -.098), (.036, .03, .024)), *STREAMERS)
SASH = join(.004, only(tube('y', [(.9, 0, -.003, .168, .137), (.96, 0, -.003, .165, .134), (1.05, 0, -.002, .152, .121)], fold=lambda v, turn: -.005 * abs(math.sin(v * 70 + .7 * math.sin(turn + 1)))), lambda x, y, z: abs(y - .974 - .05 * x) - .048),
            join(.006, ball((.09, .98, .131), (.026, .033, .021)), ball((.09, .98, .137), (.034, .013, .017))), ribbon((.092, .97, .13, .02, 0), (.108, .905, .15, .027, 8), (.106, .815, .158, .032, -6), (.12, .72, .152, .036, 10)), ribbon((.084, .97, .13, .018, 0), (.062, .915, .15, .024, -10), (.058, .85, .152, .029, 4)))
ARM_WRAPS = both(tube('x', [(.465, -.0245, 1.45, .0435, .041), (.52, -.023, 1.45, .0465, .0415), (.6, -.021, 1.45, .0395, .035), (.695, -.02, 1.45, .0325, .027)], fold=lambda v, turn: -.004 * abs(math.sin(v * 70 + turn / 2))))

def feet(shape, low, high, back, fine=.0125):
    return [(shape, (min(s * .03, s * .18), low, back), (max(s * .03, s * .18), high, .24), fine, shoe) for s in (1, -1)]
PIECES = {  # each made of one shape or more, with the box it lies in, how fine it is, and what holds it
    'head': [(HEAD, (-.1, 1.4, -.12), (.1, 1.81, .13), .0115, trunk)],
    'arms': [(ARMS, (-.74, 1.08, -.13), (.74, 1.56, .12), .0145, arm)],
    'forearms': [(FOREARMS, (-.74, 1.38, -.09), (.74, 1.52, .05), .013, arm)],
    'hands': [(HAND, (.68, 1.41, -.08), (.91, 1.48, .08), .007, arm), (HAND, (-.91, 1.41, -.08), (-.68, 1.48, .08), .007, arm)],
    'hair': [(HAIR, (-.1, 1.58, -.13), (.1, 1.81, .12), .012, on('head'))],
    'headband': [(HEADBAND, (-.12, 1.54, -.18), (.12, 1.75, .13), .0095, on('head'))],
    'wristband': [(WRISTBAND, (-.7, 1.4, -.07), (-.62, 1.5, .03), .009, arm)],
    'tank': [(TANK, (-.18, .91, -.15), (.18, 1.52, .14), .0155, arm)],
    'joggers': [(JOGGERS, (-.22, .1, -.15), (.22, 1.05, .15), .0155, leg)], 'jogger stripes': [(down_the_side(JOGGERS, .15), (-.22, .13, -.03), (.22, 1.02, .03), .0095, leg)],
    'baggy': [(BAGGY, (-.24, .02, -.17), (.24, 1.05, .16), .0185, leg)],
    'tee': [(TEE, (-.4, .86, -.16), (.4, 1.54, .16), .017, arm)],
    'hoodie': [(HOODIE, (-.73, .88, -.21), (.73, 1.58, .16), .018, arm)], 'cords': [(CORDS, (-.05, 1.3, .07), (.05, 1.48, .15), .006, arm)],
    'jacket': [(JACKET, (-.73, .88, -.16), (.73, 1.58, .16), .018, arm)], 'jacket stripes': [(along_the_arm(JACKET), (-.67, 1.43, -.05), (.67, 1.54, .02), .0095, arm)],
    'cap': [(CAP, (-.12, 1.64, -.13), (.12, 1.83, .13), .0105, on('head'))], 'peak': [(peak, (-.11, 1.58, -.25), (.11, 1.74, -.06), .008, on('head'))], 'beanie': [(BEANIE, (-.12, 1.64, -.15), (.12, 1.84, .11), .0135, on('head'))], 'cuff': [(CUFF, (-.12, 1.62, -.15), (.12, 1.79, .13), .0095, on('head'))],
    'monkey': [(MONKEY, (-.14, 1.4, -.21), (.14, 1.85, .13), .0102, trunk)], 'face': [(FACE, (-.08, 1.59, .03), (.08, 1.75, .17), .0075, on('head'))], 'sockets': [(SOCKETS, (-.07, 1.6, .07), (.07, 1.73, .18), .0048, on('head'))],
    'eyes': [(EYES, (-.06, 1.67, .08), (.06, 1.72, .14), .0038, on('head'))], 'fangs': [(FANGS, (-.04, 1.6, .1), (.04, 1.65, .175), .0042, on('head'))],
    'circlet': [(CIRCLET, (-.12, 1.72, -.14), (.12, 1.82, .13), .0075, on('head')), (NEEDLE, (.08, 1.69, -.07), (.14, 1.74, .08), .0065, on('head'))], 'feathers': [(FEATHERS, (-.19, 1.7, -.41), (.19, 1.87, .1), .0085, on('head'))],
    'cuirass': [(CUIRASS, (-.18, 1.09, -.15), (.18, 1.52, .14), .0175, arm)], 'edging': [(edging, (-.19, 1.08, -.15), (.19, 1.53, .15), .0098, arm)],
    'lames': [(LAMES, (-.19, .97, -.16), (.19, 1.19, .16), .0135, trunk)], 'lame edges': [(LAME_EDGES, (-.19, .985, -.16), (.19, 1.14, .16), .0092, trunk)],
    'shoulder guard': [(SHOULDER, (.06, 1.38, -.14), (.38, 1.6, .12), .0135, arm)], 'shoulder edges': [(SHOULDER_EDGES, (.06, 1.38, -.14), (.38, 1.6, .12), .0092, arm)],
    'bracers': [(BRACERS, (-.71, 1.39, -.12), (.71, 1.51, .04), .0125, arm)], 'bracer edges': [(BRACER_EDGES, (-.71, 1.39, -.09), (.71, 1.51, .04), .0095, arm)], 'armband': [(ARMBAND, (-.37, 1.38, -.09), (-.22, 1.52, .05), .0105, arm)],
    'scarf': [(SCARF, (-.18, 1.1, -.17), (.18, 1.55, .13), .0145, trunk)], 'belt': [(BELT, (-.2, .83, -.17), (.2, 1.03, .17), .0125, thigh)], 'buckle': [(BUCKLE, (-.06, .94, .1), (.06, 1.03, .16), .0065, on('pelvis'))],
    'tiger': [(TIGER, (-.24, .64, -.16), (.24, 1.01, .16), .017, thigh)], 'tiger stripes': [(tiger_stripes(), (-.24, .64, -.16), (.24, .96, .16), .0125, thigh)],
    'tail': [(TAIL, (-.07, .8, -.54), (.05, 1.25, -.04), .012, on('pelvis'))],
    'breeches': [(BREECHES, (-.22, .32, -.15), (.22, .97, .15), .0185, leg)], 'wrap left': [(WRAPS, (.03, .08, -.11), (.18, .42, .06), .013, leg)], 'wrap right': [(both(WRAPS), (-.18, .08, -.11), (-.03, .42, .06), .0125, leg)],
    'shin guard': [(SHINGUARD, (.01, .12, -.05), (.2, .56, .14), .013, leg)], 'shin guard edges': [(SHINGUARD_EDGES, (.01, .12, -.05), (.2, .56, .14), .0092, leg)],
    'bucket': [(BUCKET, (-.18, 1.62, -.2), (.18, 1.83, .19), .0135, on('head'))],
    'ponytail': [(PONYTAIL, (-.09, 1.5, -.32), (.11, 1.84, -.03), .0105, on('head'))], 'tie': [(TIE, (-.04, 1.75, -.13), (.04, 1.82, -.06), .0085, on('head'))],
    'windscarf': [(WINDSCARF, (-.16, 1.05, -.62), (.19, 1.57, .12), .0098, on('spine3'))],
    'sash': [(SASH, (-.19, .67, -.16), (.19, 1.05, .19), .0108, thigh)], 'arm wraps': [(ARM_WRAPS, (-.71, 1.39, -.08), (.71, 1.51, .03), .0115, arm)],
    'sneakers': feet(SNEAKER, 0, .22, -.14), 'soles': feet(SOLE, -.02, .07, -.14), 'toes': feet(TOE, 0, .1, .13, .0095),
}
def worn(sneakers, soles, **more): return {'head': SKIN, 'hands': SKIN, 'sneakers': sneakers, 'soles': soles, 'toes': soles} | {k.replace('_', ' '): v for k, v in more.items()}
OUTFITS = [  # a name, the cloth that the print on the chest lies on, and the pieces with their colours
    ('Tank', LIGHT, worn(ORANGE, LIGHT, arms=SKIN, hair=DARK, headband=ORANGE, wristband=ORANGE, tank=LIGHT, joggers=DARK)),
    ('Tee', BLACK, worn(LIGHT, LIGHT, forearms=SKIN, hair=DARK, cap=TEAL, peak=ORANGE, tee=BLACK, baggy=SAND)),
    ('Hoodie', LIGHT, worn(BLACK, LIGHT, hair=DARK, beanie=ORANGE, cuff=ORANGE, hoodie=LIGHT, cords=ORANGE, joggers=DARK, jogger_stripes=ORANGE)),
    ('Tracksuit', ORANGE, worn(LIGHT, LIGHT, hair=DARK, bucket=LIGHT, jacket=ORANGE, jacket_stripes=LIGHT, joggers=ORANGE, jogger_stripes=LIGHT)),
    ('Wukong', BLACK, {'monkey': FUR, 'face': HIDE, 'sockets': BLACK, 'eyes': GLOW, 'fangs': LIGHT, 'circlet': GOLD, 'feathers': CRIMSON, 'arms': FUR, 'hands': HIDE, 'cuirass': BLACK, 'edging': GOLD, 'lames': IRON, 'lame edges': GOLD,
                       'shoulder guard': IRON, 'shoulder edges': GOLD, 'bracers': IRON, 'bracer edges': GOLD, 'armband': CRIMSON, 'scarf': CRIMSON, 'belt': CRIMSON, 'buckle': GOLD, 'tiger': GOLD, 'tiger stripes': BLACK, 'tail': FUR,
                       'breeches': CRIMSON, 'wrap left': BLACK, 'wrap right': SAND, 'shin guard': IRON, 'shin guard edges': GOLD, 'sneakers': BLACK, 'toes': IRON, 'soles': SAND}),
    ('Kite', BLACK, worn(TEAL, LIGHT, arms=SKIN, hair=DARK, ponytail=DARK, tie=GOLD, windscarf=TEAL, tank=BLACK, sash=LIGHT, breeches=IRON, wrap_left=LIGHT, wrap_right=LIGHT, arm_wraps=LIGHT)),
]


def made(job):
    name, n = job
    shape, low, high, fine, holds = PIECES[name][n]
    points, ways, faces = skin(shape, low, high, fine)
    held = []
    for p in points:
        most = sorted(((w, J[b]) for b, w in holds(*p).items() if w > .004), reverse=True)[:4]
        total = sum(w for w, _ in most); shares = [round(w / total * 255) for w, _ in most]; shares[0] += 255 - sum(shares)
        held.append(([b for _, b in most] + [0] * (4 - len(most)), shares + [0] * (4 - len(shares))))
    return points, ways, faces, held


def write(path):
    jobs = [(name, n) for name in PIECES for n in range(len(PIECES[name]))]
    with ProcessPoolExecutor(10) as pool: done = list(zip(jobs, pool.map(made, jobs)))
    points, ways, faces, held, counts = [], [], [], [], dict.fromkeys(PIECES, 0)
    for (name, _), (p, w, f, h) in done:
        faces += [tuple(i + len(points) for i in t) for t in f]
        points += p; ways += w; held += h; counts[name] += len(f) * 3
    out = [struct.pack('<4s3I', b'BODY', len(points), len(NAMES), len(faces) * 3)]
    out += [struct.pack('<3h', *(round(c * 10000) for c in p)) for p in points] + [struct.pack('<4b', *(round(c * 127) for c in w), 0) for w in ways]
    out += [bytes(b) for b, _ in held] + [bytes(s) for _, s in held]
    out += [struct.pack('<3I', *t) for t in faces] + [struct.pack('<h', p) for p in PARENT] + [struct.pack('<3f', *r) for r in REST]
    out += [bytes([len(PIECES)])] + [struct.pack('<I', n) for n in counts.values()] + [bytes([len(OUTFITS)])]
    for name, cloth, worn in OUTFITS:
        out += [bytes([len(name)]), name.encode(), bytes([{LIGHT: 1, BLACK: 2, ORANGE: 3}[cloth], len(worn)])] + [bytes([list(PIECES).index(piece), dye]) for piece, dye in worn.items()]
    data = b''.join(out)
    with open(path, 'wb') as f: f.write(data)
    print(len(points), 'points', len(faces), 'triangles', len(data) // 1024, 'KB,', ', '.join(o[0] for o in OUTFITS))


if __name__ == '__main__': write(sys.argv[1])
