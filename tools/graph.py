"""Places on the graph, content/map.json: finds one for each new trick and for the groups' names, and says how clear it is.

    python3 tools/graph.py

The places came from a long search for the fewest crossings: 362, where about 326 would do if lines could bend, with no
line over another trick's dot. They stay. A trick that Loopkicks adds gets a free place near those it is linked to.
"""
import json
import math
import statistics
import sys

from names import ROOT

MAP = ROOT / 'content/map.json'
APART, CLEAR = 44, 18  # the least between two dots, and between a line and a dot it doesn't lead to
DP = 1 / .17  # a dp on the phone with the whole graph in sight


def read(index):
    """The places of an index's tricks, and the links from each to those that need it."""
    return ({t['id']: [t['x'], t['y']] for t in index['tricks']},
            sorted({(n['id'], t['id']) for t in index['tricks'] for n in t['needs'] if n['id']}))


def away(p, q):
    return math.hypot(p[0] - q[0], p[1] - q[1])


def cross(p, q, r, s):
    side = lambda a, b, c: (b[0] - a[0]) * (c[1] - a[1]) - (b[1] - a[1]) * (c[0] - a[0])
    return side(p, q, r) * side(p, q, s) < 0 and side(r, s, p) * side(r, s, q) < 0


def crossings(places, links, of=None):
    """How many pairs of lines cross. With [of], only pairs with a line that leads to it."""
    lines = [(link, places[link[0]], places[link[1]]) for link in links]
    return sum(cross(p, q, r, s) for i, (one, p, q) in enumerate(lines) for other, r, s in lines[:i]
               if not set(one) & set(other) and (of is None or of in one or of in other))


def beside(p, a, b):
    """How far a place is from a line."""
    dx, dy = b[0] - a[0], b[1] - a[1]
    t = max(0, min(1, ((p[0] - a[0]) * dx + (p[1] - a[1]) * dy) / ((dx * dx + dy * dy) or 1)))
    return away(p, (a[0] + t * dx, a[1] + t * dy))


def covered(places, links):
    """Each line that runs over a dot, and the dot."""
    return [(a, b, id) for a, b in links for id, p in places.items() if id not in (a, b) and beside(p, places[a], places[b]) < CLEAR]


def place(id, places, links):
    """A free place for a new trick, close to those it is linked to, where its lines cross the fewest others."""
    mine = [link for link in links if id in link and all(end in places or end == id for end in link)]
    rest = [link for link in links if id not in link and all(end in places for end in link)]
    ends = [places[a if b == id else b] for a, b in mine]
    corner = [min(p[0] for p in places.values()), max(p[1] for p in places.values())]  # where the tricks without links are
    middle = [statistics.mean(p[k] for p in ends or [corner]) for k in (0, 1)]
    best = None
    for far in range(APART + 16, 1600, 40):
        for turn in range(0, 360, 15):
            spot = [round(middle[0] + far * math.cos(math.radians(turn)), 1), round(middle[1] + far * math.sin(math.radians(turn)), 1)]
            if any(away(spot, p) < APART for p in places.values()) or any(beside(spot, places[a], places[b]) < CLEAR for a, b in rest):
                continue
            if any(beside(p, spot, end) < CLEAR for end in ends for p in places.values() if p is not end):
                continue
            cost = 150 * crossings({**places, id: spot}, mine + rest, of=id) + sum(away(spot, end) for end in ends) + far * .1
            if best is None or cost < best[0]:
                best = cost, spot
        if best and best[0] < far:  # further out it only gets longer
            break
    return best[1]


def group_names(tricks, places, links):
    """The middle of each group's name: near its tricks, where it covers the fewest dots, then the fewest lines."""
    out, taken, follow = [], [], {id: 0 for id in places}
    for a, _ in links:
        follow[a] += 1
    left, right = min(p[0] for p in places.values()), max(p[0] for p in places.values())
    groups = {}
    for t in tricks:
        groups.setdefault(t['group'], []).append(places[t['id']])
    for group, own in sorted(groups.items(), key=lambda g: len(g[1])):
        width, height = (len(group) * 9.6 + 12) * DP, 18 * DP
        x0, y0 = statistics.median(p[0] for p in own), statistics.median(p[1] for p in own)
        best = None
        for dx in range(-500, 501, 25):
            for dy in range(-400, 401, 25):
                x, y = x0 + dx, y0 + dy
                box = x - width / 2, y - height / 2, x + width / 2, y + height / 2
                if box[0] < left - 20 * DP or box[2] > right + 20 * DP or any(box[0] < b[2] and box[2] > b[0] and box[1] < b[3] and box[3] > b[1] for b in taken):
                    continue
                cost = away((x, y), (x0, y0)) * .12
                for id, p in places.items():
                    r = (1.7 + math.sqrt(follow[id])) * DP * .9
                    if box[0] - r < p[0] < box[2] + r and box[1] - r < p[1] < box[3] + r:
                        cost += 30 + 25 * follow[id]
                    elif follow[id] >= 11 and abs(p[1] - y) < height and min(abs(p[0] - box[0]), abs(p[0] - box[2])) < 110 * DP:
                        cost += 12  # room for a big trick's own name
                if best is None or cost < best[0]:
                    cost += sum(3 for a, b in links if through(box, places[a], places[b]))
                    if best is None or cost < best[0]:
                        best = cost, x, y, box
        taken.append(best[3])
        out.append({'name': group, 'x': round(best[1], 1), 'y': round(best[2], 1)})
    order = list(dict.fromkeys(t['group'] for t in tricks))
    return sorted(out, key=lambda g: order.index(g['name']))


def through(box, a, b):
    """Whether a line runs through a box."""
    t0, t1 = 0, 1
    for k in (0, 1):
        d, low, high = b[k] - a[k], box[k] - a[k], box[k + 2] - a[k]
        if not d:
            if low > 0 or high < 0:
                return False
            continue
        t0, t1 = max(t0, min(low / d, high / d)), min(t1, max(low / d, high / d))
    return t0 < t1


def main():
    from build_index import build
    index, _ = build()
    _, links = read(index)
    kept = json.loads(MAP.read_text())['places']
    places = {t['id']: kept[t['id']] for t in index['tricks'] if t['id'] in kept}
    new = [t['id'] for t in index['tricks'] if t['id'] not in kept]
    for id in new:  # in the site's order, so each comes after those it needs
        places[id] = place(id, places, links)
    groups = group_names(index['tricks'], places, links)
    MAP.write_text(json.dumps({'places': places, 'groups': groups}, ensure_ascii=False, separators=(',', ':')) + '\n')
    over = covered(places, links)
    print(f'{len(places)} tricks, {len(new)} of them new', *new[:20], sep='\n  ')
    print(f'{len(links)} lines cross {crossings(places, links)} times, and {len(over)} run over a dot')
    return 1 if over else 0


if __name__ == '__main__':
    sys.exit(main())
