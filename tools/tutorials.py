"""Find YouTube tutorials for the tricks.

    python3 tools/tutorials.py search   # ask YouTube about every trick, into .cache/youtube
    python3 tools/tutorials.py match    # keep what teaches each trick, into content/tutorials.json

Needs yt-dlp. A title is matched by the trick it names; content/tutorials.toml holds the corrections made by hand.
"""
import json
import math
import re
import subprocess
import sys
import time
import tomllib
from concurrent.futures import ThreadPoolExecutor

from names import ROOT, nicknames, spell_out, words

FOUND = ROOT / '.cache/youtube'
KEEP = 3

BREAKS = re.compile(r'''[|()\[\]{}/:;,&+!?•·"“”~]|\s[-–—]\s|\band\b''', re.I)
JOINS = {'to', 'into', 'swing', 'wrap', 'punch', 'vanish', 'x', 'vs', 'then'}  # between two tricks, these make a combo
TEACHES = re.compile(r"tutor[ií]|how to|howto|\blearn\b|\btips?\b|break ?down|step by step|progress?ion|\bdrills?\b|explained|"
                     r"\btutos?\b|\bapprend|comment (faire|r[ée]ussir|r[ée]aliser)|教[学學程]|\blesson|\bguide\b|technique|\bteach|\bmistakes?\b|made simple|re-?mastered|trickscience|trick of the week|"
                     r"\bbasics\b|\baprende|c[oó]mo hacer|\bkako\b|\bhowtotrick", re.I)
SHOWS = re.compile(r'compilation|sampler|session|variations|best of|\breaction|\ball\b.*\btricks|vs\.|gathering|\bbattle|\bwr\b|world record|\bevolution of|\bmy (first|second|third)\b', re.I)
SOON = re.compile(r'\bin (only |just |under |less than )?(\d+|one|an?) (minutes?|mins?|seconds?|hours?|days?|steps?)\b', re.I)  # "B-Twist in 5 minutes" is no Twist-In
ELSEWHERE = re.compile(r'snowboard|\bski|skat|scooter|\bbmx|vape|pen ?spinning|yo-?yo|balisong|butterfly knife|recipe|\bbak(e|ing)|kitchen|\bcook|'
                       r'rocket league|osrs|runescape|\bgame|fishing|yoga|workout|calisthenic|drywall|ceiling|laundry|wash ?bag|can[- ]am|'
                       r'drum and bass|trampoline park|magic|\bdiabolo|juggl|kendama|\bpoi\b|cheerleading stunt|pole danc|ice cream', re.I)
TRICKING = re.compile(r'tricking|trickster|trickz|\btrix\b|kick|flip|twist|martial|parkour|free ?run|acrobat|capoeira|tumbling|gymnast|taekwondo|wushu', re.I)
OTHER_LANGUAGE = re.compile(r'espa[nñ]ol|tutorial de|aprende|c[oó]mo|\bpara\b|progresi[oó]n|portugu|deutsch|fran[cç]ais|'
                            r'[^\x00-\u024f\u2010-\u203f\U0001d400-\U0001d7ff\U0001f000-\U0001ffff\u2600-\u27bf\ufe0f]')


def teaches(title):
    return bool(TEACHES.search(title)) and not SHOWS.search(title)


class Matcher:
    """Which tricks a video title names."""

    def __init__(self, tricks, nicknames):
        self.nicknames, self.ids = nicknames, {}
        for id, names in tricks.items():
            for name in names:
                self.ids.setdefault(tuple(sorted(spell_out(words(name), nicknames))), id)
        self.longest = max(map(len, self.ids))

    def parts(self, title):
        """The tricks named in each part of the title. The longest name wins, whatever its word order."""
        for part in BREAKS.split(title):
            ws = spell_out(words(part), self.nicknames)
            taken, found = [False] * len(ws), []
            for n in range(min(self.longest, len(ws)), 0, -1):
                for i in range(len(ws) - n + 1):
                    id = self.ids.get(tuple(sorted(ws[i:i + n])))
                    if id and not any(taken[i:i + n]):
                        taken[i:i + n] = [True] * n
                        found.append((i, i + n, id))
            found.sort()
            combo = any(JOINS & set(ws[a[1]:b[0]]) for a, b in zip(found, found[1:]))
            yield set() if combo else {id for _, _, id in found}

    def named(self, title):
        return set().union(*self.parts(title))

    def subject(self, title):
        """What the video is about: the first part of its title that names a trick. "Raiz and Touchdown Raiz" is about both."""
        joined = re.sub(r'\s+(and|&|\+)\s+', ' ~ ', title, flags=re.I)
        for chunk in re.split(r'[|()\[\]]|\s[-–—:]\s|:\s', joined):
            ids = self.named(chunk)
            if ids:
                return ids
        return set()


def search(trick):
    kept = FOUND / f"{trick['id']}.json"
    if kept.exists():
        return True
    for attempt in range(3):
        r = subprocess.run(['yt-dlp', '--no-warnings', '--flat-playlist', '--dump-json', f"ytsearch10:{trick['name']} tricking tutorial"],
                           capture_output=True, text=True)
        rows = [json.loads(line) for line in r.stdout.splitlines()]
        if rows:
            kept.write_text(json.dumps([{'id': v['id'], 'title': v['title'], 'channel': v.get('channel') or '', 'seconds': int(v.get('duration') or 0),
                                         'views': v.get('view_count') or 0} for v in rows], ensure_ascii=False))
            return True
        time.sleep(5 * (attempt + 1))
    print('no answer for', trick['id'], r.stderr[-200:], flush=True)
    return False


def worth(video):
    """Higher is better: a clear, watched tutorial of a useful length, in English if there is little between them."""
    return (math.log10(video['views'] + 10) - .15 * video['place'] - bool(video['language'] or OTHER_LANGUAGE.search(video['title']))
            - 1.5 * (video['seconds'] < 60) - (video['seconds'] > 1500))


def match(tricks, fixes, found):
    """The best few videos for each trick. [found] holds what each search gave, best first."""
    names = {t['id']: [t['name'], *t['aka']] for t in tricks}
    for id, extra in fixes['names'].items():
        names[id] += extra
    matcher, videos = Matcher(names, nicknames()), {}
    spoken = {teacher: language for language, teachers in fixes['languages']['teachers'].items() for teacher in teachers}

    def known(v, place):
        """The video with its place and language, or nothing if you don't know that language."""
        language = spoken.get(v['id'], spoken.get(v['channel']))
        return {**v, 'place': place, 'language': language} if language in [None, *fixes['languages']['keep']] else None

    for results in found:
        for place, v in enumerate(results):
            if (v := known(v, place)) and place < videos.get(v['id'], {'place': 99})['place']:
                videos[v['id']] = v
    kept = {t['id']: [] for t in tricks}
    for v in videos.values():
        about = v['title'] + ' ' + v['channel']
        if v['id'] in fixes['drop'] or v['channel'] in fixes['channels']['drop'] or not 15 <= v['seconds'] <= 3600 or not teaches(v['title']) or ELSEWHERE.search(about):
            continue
        for id in matcher.subject(SOON.sub(' | ', v['title'])):
            if id not in fixes['ambiguous']['names'] or TRICKING.search(about) or v['channel'] in fixes['channels']['tricking']:
                kept[id].append(v)
    for v in fixes['extra']:
        for id in v['tricks']:
            if (new := known({'views': 0, **v}, 0)) and v['id'] not in [k['id'] for k in kept[id]]:
                kept[id].append(new)
    out = {}
    for t in tricks:
        best, channels = [], []
        for v in sorted(kept[t['id']], key=worth, reverse=True):
            if channels.count(v['channel']) < 2 and len(best) < KEEP:
                best.append(v)
                channels.append(v['channel'])
        chosen = fixes['pick'].get(t['id'])
        if chosen is not None:
            these = {v['id']: v for v in kept[t['id']]}
            if lost := [i for i in chosen if i not in these]:
                sys.exit(f"[pick] {t['id']}: {', '.join(lost)}: not among the videos kept for it")
            best = [these[i] for i in chosen]
        if best:
            out[t['id']] = [{k: v[k] for k in ('id', 'title', 'channel', 'seconds', 'language') if v[k] is not None} for v in best]
    return out


def main(step):
    tricks = json.loads((ROOT / 'content/site.json').read_text())
    if step == 'search':
        FOUND.mkdir(parents=True, exist_ok=True)
        with ThreadPoolExecutor(4) as pool:
            for n, ok in enumerate(pool.map(search, tricks), 1):
                if n % 50 == 0:
                    print(f'{n}/{len(tricks)}', flush=True)
        print('searched', len(list(FOUND.glob('*.json'))), 'of', len(tricks))
    elif step == 'match':
        found = [json.loads(f.read_text()) for f in sorted(FOUND.glob('*.json'))]
        out = match(tricks, tomllib.loads((ROOT / 'content/tutorials.toml').read_text()), found)
        (ROOT / 'content/tutorials.json').write_text(json.dumps(out, indent=1, ensure_ascii=False) + '\n')
        print(len(out), 'tricks have a tutorial;', sum(map(len, out.values())), 'links')
    else:
        sys.exit(__doc__)


if __name__ == '__main__':
    main(sys.argv[1] if len(sys.argv) > 1 else '')
