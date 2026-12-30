"""Find out which frame of a clip shows the same moment as which frame of the trick in 3D, so that the app can change from one to the other there.

    python3 tools/moments.py                     # every trick in 3D that is new, or whose movement or clip has changed
    python3 tools/moments.py butterfly-twist     # just these, by id, and always anew
    python3 tools/moments.py --from FOLDER       # for new movements: where it is noted at which frame of its video each begins
    python3 tools/moments.py butterfly-twist=90  # or say so yourself: at frame 90, counted from 0

A movement was made from one stretch of a video, and the clip often shows that twice: as fast as it was, and then slowly. So the
stretch's pictures are looked for in all of the clip. What comes of it lies beside the movement, in app/src/main/assets/figures/<id>.json:

    {"clip": "butterfly-twist", "frames": [180, 90], "showings": [[[90, 0], [179, 89]], [[0, 0], [39, 1], [83, 89], [89, 89]]], ...}

Each showing leads from pair to pair of a frame of the clip and one of the movement, straight on between them. The first is the one that
the movement was made from. Together they have every frame of the clip. There are none if the clip doesn't show the movement: then the app
changes from one to the other without them.

Where the other showing is zoomed in, or filmed by another camera, the pictures don't tell. Then note what you see, in content/clips.json:
"again": [[20, 65], [46, 118]] says that the clip's frames 20 and 46 show the same moments as its frames 65 and 118, where the movement is from.

Needs ffmpeg and ffprobe.
"""
import argparse
import ast
import json
import math
import os
import struct
import subprocess
import sys
import zipfile
import zlib
from concurrent.futures import ProcessPoolExecutor, as_completed
from fractions import Fraction
from itertools import groupby, pairwise
from pathlib import Path

import build_index
from names import ROOT

ASSETS, NOTES = ROOT / 'app/src/main/assets', ROOT / 'content/clips.json'
WORKERS = 5

WIDE, HIGH = 48, 27  # is enough: most clips show the very same picture again
# How far two pictures may be apart, of what those of the stretch usually are. The same stretch is under .1, and another one over .5.
ALIKE = .3
# On the way through a clip a frame that shows nothing of the stretch costs 1, and to come upon it again START. Then at most FASTEST
# of its frames go by with one of the clip's. Where nobody moves the pictures don't tell how many: then about PACE.
START, FASTEST, PACE = 8, 10, 2


def middle(values):
    return sorted(values)[len(values) // 2]


def said(*args):
    """What a program gives out."""
    p = subprocess.run(args, stdin=subprocess.DEVNULL, capture_output=True)
    if p.returncode:
        raise ValueError(p.stderr.decode(errors='replace').strip()[-300:] or f'{args[0]} ended with {p.returncode}')
    return p.stdout


def rate(video):
    """How many frames a second it has."""
    found = said('ffprobe', '-v', 'error', '-select_streams', 'V:0', '-show_entries', 'stream=avg_frame_rate', '-of', 'json', str(video))
    return float(Fraction(json.loads(found)['streams'][0]['avg_frame_rate']))


def pictures(video, first=0, count=10 ** 6, every=1):
    """Small grey pictures of a video's frames, from [first] on: each as numbers whose mean is 0 and whose squares add up to 1."""
    pick = f"select='between(n,{first},{first + (count - 1) * every})*not(mod(n-{first},{every}))',scale={WIDE}:{HIGH}:flags=area,format=gray"
    data = said('ffmpeg', '-v', 'error', '-threads', '1', '-i', str(video), '-map', '0:V:0', '-vf', pick, '-fps_mode', 'passthrough', '-f', 'rawvideo', '-')
    out = []
    for at in range(0, len(data), WIDE * HIGH):
        dots = data[at:at + WIDE * HIGH]
        mean = sum(dots) / len(dots)
        size = math.hypot(*(d - mean for d in dots)) or 1
        out.append(tuple((d - mean) / size for d in dots))
    return out


def apart(a, b):
    """0 for the same picture, whatever its brightness, and about 1 for any other."""
    return math.dist(a, b) ** 2 / 2


def ways(film, clip, most):
    """The stretches of a clip that show the film, at whatever speed: each as pairs of a frame of the clip and one of the film."""
    cost, back = [0] + [math.inf] * len(film), []  # of the best way that shows nothing now, and of the best to each frame of the film
    turn = [.02 * abs(by - PACE) for by in range(FASTEST + 1)]
    for picture in clip:
        came = [min(range(len(cost)), key=cost.__getitem__)]
        for i in range(1, len(cost)):
            came.append(min(range(max(1, i - FASTEST), i + 1), key=lambda j: cost[j] + turn[i - j]))
            if cost[0] + START < cost[came[i]] + turn[i - came[i]]:
                came[i] = 0
        cost = [cost[came[0]] + 1] + [cost[j] + (turn[i - j] if j else START) + min(3, apart(picture, film[i - 1]) / most) for i, j in enumerate(came[1:], 1)]
        back.append(came)
    at, way = min(range(len(cost)), key=cost.__getitem__), []
    for n in range(len(clip) - 1, -1, -1):
        way.append((n, at - 1))
        at = back[n][at]
    return [list(pairs) for shown, pairs in groupby(reversed(way), key=lambda pair: pair[1] >= 0) if shown]


def straight(way):
    """The same way, but only the pairs where it bends: between them it is nowhere off by more than half a frame."""
    (a, i), (b, j) = way[0], way[-1]
    off = [abs(i + (j - i) * (n - a) / max(1, b - a) - k) for n, k in way]
    worst = off.index(max(off))
    return [way[0], way[-1]] if off[worst] <= .5 else straight(way[:worst + 1]) + straight(way[worst:])[1:]


def showings(film, clip, step=1, guess=0, again=()):
    """Where a clip shows a film. If it does so as fast as the film is, which goes on by [step] frames of the clip with each of its own, that comes first. [guess] is where that should begin.
    [again] is the other showing, if somebody has said so: pairs of a frame of it and the one of the first that has the same moment."""
    usual = middle([apart(a, b) for a in film[::4] for b in film[::4]]) or 1e-9
    places = [round(i * step) for i in range(len(film))]

    def rest(at):  # how far the pictures are apart if it begins there
        there = [apart(p, clip[at + n]) for p, n in zip(film, places) if 0 <= at + n < len(clip)]
        return sum(there) / len(there) if len(there) >= .6 * len(film) else math.inf

    at = guess if rest(guess) <= ALIKE * usual else min(range(-places[-1], len(clip)), key=rest)
    own = []
    if rest(at) <= ALIKE * usual:
        own = [(at + n, i) for i, n in enumerate(places) if 0 <= at + n < len(clip)]
        film = [clip[at + n] if 0 <= at + n < len(clip) else p for p, n in zip(film, places)]  # what else the clip shows is still more like these
    said = [(n, i) for n, i in ((n, round((same - at) / step)) for n, same in again) if 0 <= i < len(film)]
    others = [said] if own and len(said) > 1 else []
    for start, end in () if others else ((0, own[0][0]), (own[-1][0] + 1, len(clip))) if own else ((0, len(clip)),):
        for way in ways(film, clip[start:end], ALIKE * usual):
            way = [(start + n, i, apart(clip[start + n], film[i])) for n, i in way]
            alike = 5 * middle([off for *_, off in way]) + usual / 500
            for last, beside in (0, 1), (-1, -2):  # there it may stand still, or not have begun yet, which for a few frames looks almost the same
                end = way[last][1]
                while len(way) > 1 and (way[last][1] == way[beside][1] or way[last][2] > (alike if abs(way[last][1] - end) < 5 else ALIKE * usual / 2)):
                    way.pop(last)
            if way[-1][1] - way[0][1] >= len(film) / 3 and middle([off for *_, off in way]) <= ALIKE * usual / 2:
                others.append([(n, i) for n, i, _ in way])
    others.sort(key=lambda way: abs(math.log((way[-1][0] - way[0][0]) / (way[-1][1] - way[0][1]) / step)))  # the one most as fast as the film first
    found = ([own] if own else []) + others

    # What the clip shows before that belongs to it too, and what it shows after that, up to a cut.
    order = sorted(found)
    cuts = [0] + [max(range(a[-1][0] + 1, b[0][0] + 1), key=lambda n: apart(clip[n - 1], clip[n])) for a, b in pairwise(order)] + [len(clip)]
    out = []
    for way in found:
        n = order.index(way)
        way, start, end, last = straight(way), cuts[n], cuts[n + 1] - 1, len(film) - 1
        (a, i), (b, j) = way[0], way[-1]
        by = (j - i) / (b - a)
        # If much of the film is missing there although the clip goes on, only the pictures are no longer alike, as in a replay that is zoomed in: then it goes on as fast.
        if a > start and i > last / 6:
            at = max(start, a - round(i / by))
            way.insert(0, (at, max(0, round(i - (a - at) * by))))
        if b < end and last - j > last / 6:
            at = min(end, b + round((last - j) / by))
            way.append((at, min(last, round(j + (at - b) * by))))
        (a, i), (b, j) = way[0], way[-1]
        out.append([(start, i)] * (start < a) + way + [(end, j)] * (b < end))
    return out


def begins(notes, count):
    """At which frame of its video a movement begins, as the program that read it from there noted it (NAME_boxes.npz)."""
    with zipfile.ZipFile(notes) as z:
        def array(name):  # numpy's format: a line of text says what the numbers are
            data = z.read(f'{name}.npy')
            size, long = (2, '<H') if data[6] == 1 else (4, '<I')
            end = 8 + size + struct.unpack(long, data[8:8 + size])[0]
            return ast.literal_eval(data[8 + size:end].decode()), data[end:]
        about, data = array('first')
        frames = array('boxes')[0]['shape'][0]
    if frames != count:
        raise ValueError(f'the movement has {count} frames, and {notes} tells of {frames}')
    return struct.unpack(about['descr'].replace('i8', 'q').replace('i4', 'i'), data)[0]


def crc(path):
    return zlib.crc32(path.read_bytes())


def make(id, clip, video, first, again=()):
    """Finds the moments of one trick and writes them down. Returns how often its clip shows the movement."""
    move, shown, table = ASSETS / f'figures/{id}.bin', ASSETS / f'clips/{clip}.mp4', ASSETS / f'figures/{id}.json'
    fps, count = struct.unpack('<8xfH', move.read_bytes()[:14])
    video, first = ROOT / video, begins(first, count) if isinstance(first, Path) else first
    own, now = rate(video), rate(shown)
    every = max(1, round(own / fps))
    film, whole = pictures(video, first, count, every), pictures(shown)
    if len(film) < count:
        raise ValueError(f'{video.name} has only {len(film)} of the {count} frames that the movement was made from')
    found = showings(film, whole, every * now / own, round(first * now / own), again)
    note = {'clip': clip, 'frames': [len(whole), count], 'showings': found,
            'of': {'video': str(video.relative_to(ROOT)), 'first': first, 'crc': [crc(video), crc(shown), crc(move)]} | ({'again': again} if again else {})}  # so that a change is noticed
    part = table.with_name(f'.{table.name}.part')
    part.write_text(json.dumps(note, separators=(',', ':')))
    part.replace(table)
    return len(found)


def due(clips, notes, wanted=None, folder=None):
    """{trick: (clip, video, where in it the movement begins)} for the tables to make, and {trick: why} for those that can't be. [clips] says which clip each trick has."""
    todo, stuck = {}, {}
    for move in sorted((ASSETS / 'figures').glob('*.bin')):
        id, clip = move.stem, ASSETS / f'clips/{clips.get(move.stem)}.mp4'
        if wanted and id not in wanted or not clip.exists():
            continue
        try:
            before = json.loads(move.with_suffix('.json').read_text())['of']
        except (OSError, ValueError, LookupError):
            before = {'crc': [None] * 3}
        if not wanted and before['crc'][1:] == [crc(clip), crc(move)] and before.get('again') == notes.get(clip.stem, {}).get('again'):
            continue
        source = notes.get(clip.stem, {}).get('from', '://')
        video = f'originals/{clip.name}' if '://' in source else f'videos/{source}'  # what the clip was made from, and so the movement
        noted = folder and folder / f'{clip.stem}_boxes.npz'
        if wanted and wanted[id] is not None:
            todo[id] = clip.stem, video, wanted[id]
        elif noted and noted.exists():
            todo[id] = clip.stem, video, noted
        elif before['crc'][2] != crc(move):
            stuck[id] = f'at which frame of {video} does its movement begin? Say so with --from FOLDER or {id}=FRAME'
        elif not (ROOT / before['video']).exists() or before['crc'][0] != crc(ROOT / before['video']):
            stuck[id] = f"{before['video']} is no longer the video that its movement was made from"
        else:
            todo[id] = clip.stem, before['video'], before['first']
    return todo, stuck


def main(args=()):
    known = argparse.ArgumentParser(description=__doc__, formatter_class=argparse.RawDescriptionHelpFormatter)
    known.add_argument('tricks', nargs='*', metavar='ID[=FRAME]')
    known.add_argument('--from', dest='folder', type=Path, metavar='FOLDER')
    asked = known.parse_args(args)
    wanted = {id: int(first) if first else None for id, _, first in (trick.partition('=') for trick in asked.tricks)}
    clips = {t['id']: t['clip']['id'] for t in build_index.build()[0]['tricks'] if t['clip']}
    for id in wanted:
        if id not in clips or not (ASSETS / f'figures/{id}.bin').exists():
            sys.exit(f'{id}: there is no trick with this id that has both a clip and a movement in 3D')
    notes = json.loads(NOTES.read_text())
    todo, stuck = due(clips, notes, wanted, asked.folder)
    times = {}
    if todo:
        with ProcessPoolExecutor(min(WORKERS, len(todo)), initializer=os.nice, initargs=(15,)) as pool:
            jobs = {pool.submit(make, id, *what, notes.get(what[0], {}).get('again', ())): id for id, what in todo.items()}
            for job in as_completed(jobs):
                try:
                    times[jobs[job]] = job.result()
                except Exception as e:
                    stuck[jobs[job]] = e
        some = {n: sorted(id for id, shown in times.items() if min(shown, 2) == n) for n in range(3)}
        print(f'the moments of {len(times)} tricks: {len(some[2])} clips show the movement more than once, and {len(some[1])} once', *some[1][:40], sep='\n  ')
        for id in some[0]:
            print(f"{id}: its clip doesn't show what its movement was made from, so the app can't go to the same moment")
    for id, why in sorted(stuck.items()):
        (ASSETS / f'figures/{id}.json').unlink(missing_ok=True)  # the moments of something else are worse than none
        print(f'{id}: {why}')
    return 1 if stuck else 0


if __name__ == '__main__':
    sys.exit(main(sys.argv[1:]))
