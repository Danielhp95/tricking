"""Download Loopkicks' clips and shrink them for the phone.

    python3 tools/clips.py                    # every clip not made yet
    python3 tools/clips.py butterfly-twist    # just these

Needs ffmpeg and ffprobe. Writes app/src/main/assets/clips/<id>.mp4, and their sizes to content/clips.json.
"""
import json
import subprocess
import sys
import tempfile
import time
import tomllib
import urllib.error
import urllib.parse
import urllib.request
from concurrent.futures import ThreadPoolExecutor, as_completed
from pathlib import Path

from names import ROOT

OUT = ROOT / 'app/src/main/assets/clips'
SIZES = ROOT / 'content/clips.json'
CACHE = ROOT / '.cache'
LOG = CACHE / 'clips.log'  # which clip each worker is on
TRICKTIONARY = 'https://loopkicks.s3-us-west-1.amazonaws.com/app/videos/tricktionary/'
WORKERS = 8  # with two encoder threads each, so the machine stays usable

# 720p at most, both sides even, the frame rate left alone.
SCALE = "scale='if(gt(iw,ih),-2,2*trunc(min(720,iw)/2))':'if(gt(iw,ih),2*trunc(min(720,ih)/2),-2)'"


def run(*args):
    return subprocess.run(args, capture_output=True, text=True, check=True)


def download(url, to):
    for attempt in range(4):
        try:
            with urllib.request.urlopen(urllib.parse.quote(url, safe=':/%'), timeout=60) as r:
                data = r.read()
                if len(data) == int(r.headers['Content-Length']):
                    to.write_bytes(data)
                    return
        except urllib.error.HTTPError as e:
            if e.code in (403, 404):
                raise FileNotFoundError(url) from None
        except OSError:
            pass
        time.sleep(2 ** attempt)
    raise OSError(f'could not download {url}')


def measure(clip):
    probe = run('ffprobe', '-v', 'error', '-select_streams', 'v:0', '-show_entries', 'stream=width,height:format=duration',
                '-of', 'json', str(clip))
    info = json.loads(probe.stdout)
    return {'w': info['streams'][0]['width'], 'h': info['streams'][0]['height'], 'seconds': round(float(info['format']['duration']), 2)}


def say(line):
    with LOG.open('a') as log:
        log.write(line + '\n')


def make(id, url):
    """The clip for one trick, or None if the site does not have it."""
    done = OUT / f'{id}.mp4'
    if not done.exists():
        with tempfile.TemporaryDirectory(dir=CACHE, prefix='clip-') as tmp:
            source, small = Path(tmp) / 'source.mp4', Path(tmp) / 'small.mp4'
            say(f'downloading  {id}')
            try:
                download(url, source)
            except FileNotFoundError:
                say(f'not on site  {id}')
                return id, None
            say(f'shrinking    {id}')
            run('nice', '-n', '15', 'ffmpeg', '-v', 'error', '-threads', '2', '-i', str(source), '-an', '-map_metadata', '-1',
                '-vf', SCALE, '-pix_fmt', 'yuv420p', '-c:v', 'libx265', '-preset', 'medium', '-crf', '29',
                '-x265-params', 'log-level=error:pools=2:frame-threads=1', '-tag:v', 'hvc1', '-movflags', '+faststart', str(small))
            broken = run('ffmpeg', '-v', 'error', '-threads', '2', '-i', str(small), '-f', 'null', '-').stderr
            if broken or abs(measure(small)['seconds'] - measure(source)['seconds']) > .3:
                raise RuntimeError(f'{id}: the small clip does not match its source: {broken[:200]}')
            small.rename(done)
            say(f'done         {id}  {done.stat().st_size / 1e6:.1f} MB')
    return id, measure(done)


def main(only):
    clips = {t['id']: t['clip_url'] for t in json.loads((ROOT / 'content/site.json').read_text())}
    extra = tomllib.loads((ROOT / 'content/fixes.toml').read_text())['stance_clips']
    clips |= {id: TRICKTIONARY + stance['file'] for id, stance in extra.items()}
    if only:
        clips = {id: clips[id] for id in only}
    OUT.mkdir(parents=True, exist_ok=True)
    CACHE.mkdir(exist_ok=True)
    LOG.write_text('')
    sizes, missing, failed = {}, [], []
    with ThreadPoolExecutor(WORKERS) as pool:
        for n, job in enumerate(as_completed([pool.submit(make, id, url) for id, url in clips.items()]), 1):
            try:
                id, size = job.result()
                sizes[id] = size
                if size is None:
                    missing.append(id)
            except Exception as e:
                failed.append(str(e))
            if n % 25 == 0:
                print(f'{n}/{len(clips)}', flush=True)
    if not only:
        SIZES.write_text(json.dumps({k: v for k, v in sorted(sizes.items()) if v}, indent=1) + '\n')
    total = sum(f.stat().st_size for f in OUT.glob('*.mp4')) / 1e6
    print(f'{len(sizes) - len(missing)} clips, {total:.0f} MB in all; not on the site: {sorted(missing)}; failed: {failed}')
    return 1 if failed else 0


if __name__ == '__main__':
    sys.exit(main(sys.argv[1:]))
