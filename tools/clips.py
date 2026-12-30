"""Make the app's clips, from your own videos or else from Loopkicks', then which of their moments the tricks in 3D show, and the app's index.

    python3 tools/clips.py                    # every clip that is missing or out of date
    python3 tools/clips.py butterfly-twist    # just these, by id or name, and always anew

Your own videos are in videos/, named after their tricks: butterfly-twist.mov or "Butterfly Twist.MP4". Loopkicks' are
downloaded to originals/ once and kept there. Git ignores both. A clip is out of date when it isn't the one that
content/clips.json tells of, or came from another video, or was made another way than the one below.

Needs ffmpeg and ffprobe, with libaom and zimg. Writes app/src/main/assets/clips/<id>.mp4.
"""
import http.client
import json
import math
import os
import shutil
import signal
import subprocess
import sys
import threading
import tomllib
import urllib.error
import urllib.parse
import urllib.request
import zlib
from concurrent.futures import ThreadPoolExecutor, as_completed
from contextlib import contextmanager
from fractions import Fraction
from pathlib import Path

import build_index
import moments
from names import ROOT, words

OWN, ORIGINALS = ROOT / 'videos', ROOT / 'originals'
CLIPS, NOTES = ROOT / 'app/src/main/assets/clips', ROOT / 'content/clips.json'
TRICKTIONARY = 'https://loopkicks.s3-us-west-1.amazonaws.com/app/videos/tricktionary/'
WORKERS = 8  # which keep about two processors busy each

# How a clip is made. RECIPE is the name of it all: change it with anything here that shows, and every clip is made anew.
RECIPE = 'aom cpu3 crf47'
SHORT, GROUP = 720, 120  # the short side at most, and the frames from one keyframe to the next
# These were chosen by what is left of a body that moves fast, frame by frame. Its colours go first: sharpness=1 gives them more room.
ENCODE = (f'-c:v libaom-av1 -crf 47 -b:v 0 -cpu-used 3 -g {GROUP} -keyint_min {GROUP} -row-mt 1 -threads 4 '
          '-aom-params deltaq-mode=0:sharpness=1:gf-max-pyr-height=4 -pix_fmt yuv420p '
          '-an -map_metadata -1 -map_chapters -1 -movflags +faststart -f mp4').split()
RATES = [Fraction(n) for n in (24, 25, 30, 50, 60, 120, 240)] + [Fraction(n * 1000, 1001) for n in (24, 30, 60, 120, 240)]
SD, HDR = ('smpte170m', 'bt470bg'), ('smpte2084', 'arib-std-b67')
# White at 203 nits, as HDR has it, stays nearly white, and what is brighter is pressed into the little room above.
TONES = 't=linear:npl=203,format=gbrpf32le,tonemap=mobius:param=.5:peak=5:desat=0,zscale='

stopped, running, writing = threading.Event(), set(), threading.Lock()


class NoVideo(Exception):
    """The site has none."""


@contextmanager
def whole(path):
    """Where to write a file, which takes its place only once it is done and right. So there is never half a one."""
    part = path.with_name(f'.{path.name}.part')
    try:
        yield part
        part.replace(path)
    finally:
        part.unlink(missing_ok=True)


def run(*args):
    """What a program says, on its two outputs."""
    pipe = subprocess.PIPE
    with subprocess.Popen(args, stdin=subprocess.DEVNULL, stdout=pipe, stderr=pipe, text=True, errors='replace') as program:
        running.add(program)
        if stopped.is_set():
            program.kill()
        out, wrong = (said.strip() for said in program.communicate())
        running.remove(program)
    if program.returncode:
        raise RuntimeError(wrong[-400:] or f'{args[0]} ended with {program.returncode}')
    return out, wrong


def stop(*_):
    stopped.set()
    for program in list(running):
        program.kill()
    raise KeyboardInterrupt


def download(url, to):
    why = None
    for attempt in range(4):
        if stopped.wait(2 ** attempt if attempt else 0):
            break
        try:
            with urllib.request.urlopen(urllib.parse.quote(url, safe=':/%'), timeout=60) as r, whole(to) as part:
                with part.open('wb') as f:
                    shutil.copyfileobj(r, f)
                if part.stat().st_size != int(r.headers['Content-Length']):
                    raise OSError('it broke off')
                run('ffprobe', '-v', 'error', str(part))  # some sites send a page that says it is gone
            return
        except urllib.error.HTTPError as e:
            if e.code in (403, 404):
                raise NoVideo from None
            why = e
        except (OSError, http.client.HTTPException) as e:
            why = e
    raise OSError(f'could not download {url}: {why}')


def look(video):
    """What ffprobe says of a video: its samples as they are in the file, its frames as they are shown, and what is wrong with it."""
    stream = 'codec_name,profile,pix_fmt,width,height,sample_aspect_ratio,time_base,color_range,color_space,color_primaries,color_transfer'
    show = f'format=nb_streams:stream={stream}:stream_side_data=rotation:packet=pts,dts,flags:frame=best_effort_timestamp,key_frame'
    found, wrong = run('ffprobe', '-v', 'error', '-threads', '2', '-select_streams', 'V:0', '-show_entries', show, '-of', 'json', str(video))
    found = json.loads(found)
    samples, frames = ([x for x in found.get('packets_and_frames', []) if x['type'] == kind] for kind in ('packet', 'frame'))
    if len(frames) < 2:
        raise ValueError(wrong[-400:] or 'it has fewer than two frames')
    v = {'sample_aspect_ratio': '1:1'} | found['streams'][0]
    tick = Fraction(v['time_base'])
    return v | {'tracks': found['format']['nb_streams'], 'wrong': wrong, 'samples': samples,
                'turned': sum(side.get('rotation', 0) for side in v.get('side_data_list', [])),
                'times': [f.get('best_effort_timestamp', 0) * tick for f in frames], 'keys': [i for i, f in enumerate(frames) if f['key_frame']]}


def even(times):
    """The even rate for frames that come at these times, at most 60 a second, and whether it is just the rate they have."""
    if times[-1] <= times[0]:
        raise ValueError('its frames have no times')
    average = (Fraction(len(times) - 1) / (times[-1] - times[0])).limit_denominator(1001)
    steady = len({b - a for a, b in zip(times, times[1:])}) == 1

    def harm(rate):  # a frame lost is worse than one shown twice, and worse than one that stays for however long
        places = {round((t - times[0]) * rate) for t in times}
        return 4 * (len(times) - len(places)) + min(len(times), max(places) + 1 - len(places))

    # Not simply the usual rate nearest to the average: where a video skips frames, as phones' do, that one would lose others.
    own = average if steady else min(sorted(RATES, key=lambda r: abs(r - average)) + [average], key=harm)
    rate = min(own / math.ceil(own / 63), Fraction(60))  # 63, as what is meant to be 60 may be a little more
    return rate, steady and rate == own


def check(clip, w, h, rate, space, counts):
    """Stops a clip that is not what the app relies on. Returns how many frames it has."""
    c = look(clip)
    n, tick = len(c['times']), Fraction(c['time_base'])
    with clip.open('rb') as f:  # the size of the first box and its name, which is ftyp; then the next one's name
        f.seek(int.from_bytes(f.read(4)) + 4)
        second = f.read(4)
    wrong = [what for right, what in (
        (not c['wrong'], f"ffmpeg says {c['wrong'][:200]}"),
        (c['tracks'] == 1, 'more than one track'),
        ((c['codec_name'], c['profile'], c['pix_fmt']) == ('av1', 'Main', 'yuv420p'), 'not AV1 Main in 8 bits'),
        ((c['width'], c['height'], c['sample_aspect_ratio'], c['turned']) == (w, h, '1:1', 0), f'not {w}x{h} square pixels, upright'),
        ([c.get(f'color_{k}') for k in ('range', 'space', 'primaries', 'transfer')] == ['tv', *[space] * 3], f'not said to be in {space}'),
        (n in counts, f'{n} frames instead of {counts[-1]}'),
        (c['times'] == [i / rate for i in range(n)], f'frames not evenly from 0 on, {float(rate):.3f} a second'),
        ([(s['pts'] * tick, s['dts'] * tick) for s in c['samples']] == [(t, t) for t in c['times']], 'samples not one for each frame, in order'),
        (c['keys'] == [i for i, s in enumerate(c['samples']) if 'K' in s['flags']] == [*range(0, n, GROUP)], f'keyframes not every {GROUP} frames'),
        (second == b'moov', 'moov not first'),
    ) if not right]
    if wrong:
        raise ValueError(f"the new clip is no good: {', '.join(wrong)}")
    return n


def shrink(video, clip):
    """Makes a clip, checks it, and only then puts it in its place. Returns its measures."""
    v = look(video)
    if 'partial file' in v['wrong'] or 'ended prematurely' in v['wrong']:
        raise ValueError(f"not all of it is there: {v['wrong'][-200:]}")
    rate, same = even(v['times'])
    count = round((v['times'][-1] - v['times'][0]) * rate) + 1
    w, h = v['width'] * (Fraction(v['sample_aspect_ratio'].replace(':', '/')) or 1), v['height']
    if round(v['turned'] / 90) % 2:
        w, h = h, w
    less = min(1, SHORT / Fraction(min(w, h)))
    w, h = (int(side * less / 2) * 2 for side in (w, h))
    # Players take a video that says nothing of its colours for bt601 up to 576 lines, and for bt709 above. The clip says which it has.
    matrix = v.get('color_space', 'bt709' if min(v['width'], v['height']) > 576 else 'smpte170m')
    space, curve = 'smpte170m' if matrix in SD else 'bt709', v.get('color_transfer')
    hdr = curve in HDR
    filters = (f"{'' if same else 'setpts=PTS-STARTPTS,'}fps={rate},"
               f"setparams=colorspace={matrix}:color_primaries={v.get('color_primaries', space)}:color_trc={curve if hdr else space},"
               "crop,"  # an odd size to whole pairs of pixels
               f"zscale=w={w}:h={h}:f=lanczos:{TONES if hdr else ''}p={space}:t={space}:m={space}:r=tv,setsar=1")
    with whole(clip) as part:
        run('ffmpeg', '-v', 'error', '-y', *(['-r', str(rate)] if same else []), '-threads', '2', '-i', str(video), '-map', '0:V:0',
            '-vf', filters, '-frames:v', str(count), *ENCODE, str(part))
        frames = check(part, w, h, rate, space, range(count if same else count - 1, count + 1))
    return {'w': w, 'h': h, 'frames': frames, 'fps': round(float(rate), 5)}


def spellings(site, stances):
    """{words: the tricks they may mean}. What one trick is called is no longer another name of others."""
    names, others = {}, {}
    for t in [*site, *({'id': id, 'name': id, 'aka': []} for id in stances)]:
        for found, spelt in ((names, [t['id'], t['name']]), (others, t['aka'])):
            for name in spelt:
                found.setdefault(tuple(words(name)), set()).add(t['id'])
    return others | names


def by_trick(files, known):
    """{trick: file}, for files named after tricks. If one doesn't fit, it all ends here."""
    found, wrong = {}, []
    for file in sorted(files):
        ids = sorted(known.get(tuple(words(file.stem)), []))
        if len(ids) != 1:
            wrong.append(f"{file}: {' and '.join(ids)} both have this name" if ids else f'{file}: there is no such trick')
        elif ids[0] in found:
            wrong.append(f'{file}: {found[ids[0]]} is for the same trick')
        else:
            found[ids[0]] = file
    if wrong:
        sys.exit('\n'.join(wrong))
    return found


def outdated(ids, addresses, own, notes, anew=False):
    """{trick: (video, what to note of it)} for the clips to make."""
    todo = {}
    for id in ids:
        clip, video = CLIPS / f'{id}.mp4', own.get(id, ORIGINALS / f'{id}.mp4')
        note, before = {'from': addresses[id]}, notes.get(id, {})
        original = before.get('original', before.get('from'))  # the address of the one here
        if id in own:
            note = {'from': video.name, 'original': original, 'crc': zlib.crc32(video.read_bytes())}
        if id in own or video.exists() and original == addresses[id]:
            note['bytes'] = video.stat().st_size
        note['recipe'] = RECIPE
        if 'bytes' in note and 'again' in before and all(note.get(what) == before.get(what) for what in ('from', 'bytes', 'crc')):
            note['again'] = before['again']  # the same video: its frames still show the same moments
        if anew or not clip.exists() or clip.stat().st_size != before.get('size') or not note.items() <= before.items():
            todo[id] = video, note
    return todo


def write(notes):
    with whole(NOTES) as part:
        lines = (f' {json.dumps(id)}: {json.dumps(note, ensure_ascii=False)}' for id, note in sorted(notes.items()))
        part.write_text('{\n' + ',\n'.join(lines) + '\n}\n')


def make(id, video, note, notes):
    """The clip of one trick, and the note on it. Whether there is a video to make it from."""
    clip = CLIPS / f'{id}.mp4'
    try:
        if 'bytes' not in note:
            download(note['from'], video)
            if id in notes:  # this is the original here now, also if no clip comes of it
                with writing:
                    notes[id]['original'] = note['from']
                    write(notes)
        note['bytes'] = video.stat().st_size
        note = shrink(video, clip) | {'size': clip.stat().st_size} | note
    except NoVideo:
        if '://' in notes.get(id, {}).get('from', '://'):
            return False
        note = None  # its clip came from a video of yours that is gone
    with writing:
        notes.pop(id, None)
        notes |= {id: note} if note else {}
        write(notes)
    return bool(note)


def main(only):
    site = json.loads((ROOT / 'content/site.json').read_text())
    stances = tomllib.loads((ROOT / 'content/fixes.toml').read_text())['stance_clips']
    addresses = {t['id']: t['clip_url'] for t in site} | {id: TRICKTIONARY + s['file'] for id, s in stances.items()}
    known = spellings(site, stances)
    own = by_trick(OWN.glob('[!.]*'), known)
    ids = by_trick([Path(name) for name in only], known) or addresses
    notes = json.loads(NOTES.read_text()) if NOTES.exists() else {}
    todo = outdated(ids, addresses, own, notes, bool(only))
    for folder in (CLIPS, ORIGINALS):
        folder.mkdir(parents=True, exist_ok=True)
    os.nice(15)
    for asked in (signal.SIGINT, signal.SIGTERM):  # Ctrl-C, and kill
        signal.signal(asked, stop)
    made, none, failed = 0, [], {}
    with ThreadPoolExecutor(WORKERS) as pool:
        jobs = {pool.submit(make, id, *what, notes): id for id, what in todo.items()}
        try:
            for n, job in enumerate(as_completed(jobs), 1):
                try:
                    if job.result():
                        made += 1
                    else:
                        none.append(jobs[job])
                except Exception as e:
                    failed[jobs[job]] = e
                if n % 25 == 0:
                    print(f'{n}/{len(jobs)}', flush=True)
        except KeyboardInterrupt:
            pool.shutdown(cancel_futures=True)
            failed['the others'] = 'stopped'
    print(f"{made} clips made, {sum(f.stat().st_size for f in CLIPS.glob('*.mp4')) / 1e6:.0f} MB in all")
    if none:
        print('Loopkicks has no video of', ', '.join(sorted(none)))
    wrong = moments.main() + build_index.main()
    for id, why in sorted(failed.items()):
        print(f'{id}: {why}')
    return 1 if failed or wrong else 0


if __name__ == '__main__':
    sys.exit(main(sys.argv[1:]))
