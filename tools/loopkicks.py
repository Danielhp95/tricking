"""Read Loopkicks' Tricktionary into content/site.json, and what it says about each trick into content/about.json.

    python3 tools/loopkicks.py

Pages are kept in .cache/site; delete that folder to read the site afresh.
"""
import html
import json
import re
import time
import tomllib
import urllib.request
from concurrent.futures import ThreadPoolExecutor

from names import ROOT

SITE = 'https://www.loopkickstricking.com'
CLIPS = 'https://loopkicks.s3-us-west-1.amazonaws.com/app/videos/tricktionary/individualTricks/categories/'
CACHE = ROOT / '.cache/site'

# The site's menu: a category's page, its name on trick pages, and its sub-groups in order.
CATEGORIES = {
    'Vertical Kicks': ('vertical-kicks', 'Vertical Kick', {'Pop Kick': 'Pop', 'Cheat Kick': 'Cheat', 'Swing Kick': 'Swing'}),
    'Backward Tricks': ('backward-tricks', 'Backward', {g: g for g in ('Backflip', 'Gainer', 'Full', 'Corkscrew')}),
    'Forward Tricks': ('forward-tricks', 'Forward', {g: g for g in ('Frontflip', 'Webster', 'Janitor')}),
    'Inside Tricks': ('inside-tricks', 'Inside', {g: g for g in ('Butterfly', 'Aerial', 'Masterswing', 'Wrap', 'Tak')}),
    'Outside Tricks': ('outside-tricks', 'Outside', {g: g for g in ('Raiz', 'Doubleleg', 'Spyder', 'Lotus', 'Sideflip')}),
}


def text(fragment):
    return re.sub(r'\s+', ' ', html.unescape(re.sub(r'<[^>]+>', '', fragment))).replace('\u200d', '').strip()


def split_names(s):
    out = []
    for name in s.split(','):
        name = re.sub(r'\((TKT|Capoeira)\)', ' ', name).replace('"', '')
        name = re.sub(r'\s+', ' ', name).strip()
        if name and name.lower() != 'none':
            out.append(name)
    return out


def parse_trick(slug, page):
    main = page[page.index('tricking-page---main---description'):]
    main = main.split('related-wrapper')[0]
    crumbs = [text(c) for c in re.findall(r'<div class="breadcrumb---text[^"]*">(.*?)</div>', main, re.S)]
    crumbs = [c.strip('> ') for c in crumbs if c.strip('> ')]
    category, groups = next((name, g) for name, (_, crumb, g) in CATEGORIES.items() if crumb == crumbs[1])

    def field(label):
        m = re.search(r'<div class="nickname title[^"]*">\s*' + label + r':?\s*</div>\s*<div class="nickname[^"]*">(.*?)</div>', main, re.S)
        return split_names(text(m.group(1))) if m else []

    return {
        'id': slug,
        'name': text(re.search(r'<h1[^>]*>(.*?)</h1>', main, re.S).group(1)),
        'category': category,
        'group': groups[crumbs[2]],
        'aka': field('Other Names'),
        'needs': field('Prerequisites'),
        'about': ' '.join(filter(None, map(text, re.findall(r'<p[^>]*>(.*?)</p>', main, re.S)))),
        'clip_url': re.search(r'<source[^>]+src="([^"]+)"', main).group(1),
    }


def page(path):
    """A page of the site, from the cache if it is there."""
    kept = CACHE / (path.strip('/').replace('/', '__') + '.html')
    if not kept.exists():
        kept.parent.mkdir(parents=True, exist_ok=True)
        request = urllib.request.Request(SITE + path, headers={'User-Agent': 'Mozilla/5.0'})
        for attempt in range(4):
            try:
                with urllib.request.urlopen(request, timeout=30) as r:
                    kept.write_bytes(r.read())
                break
            except OSError:
                if attempt == 3:
                    raise
                time.sleep(1 + attempt)
    return kept.read_text(encoding='utf8')


def site_order():
    """Each trick's place in its category's page, which runs from easy to hard within a sub-group."""
    place = {}
    for slug, _, _ in CATEGORIES.values():
        for i, trick in enumerate(re.findall(r'href="/tricks/([^"]+)"', page(f'/tricktionary/{slug}'))):
            place[trick] = i  # a page lists its tricks twice; the second list is the grouped one
    return place


def ordered(tricks, place):
    """One sub-group in the site's order, except that a trick never comes before one it needs."""
    id_of = {t['name']: t['id'] for t in tricks}
    needs = {t['id']: {id_of[n] for n in t['needs'] if n in id_of} - {t['id']} for t in tricks}
    # The few the category pages leave out go right after what they need.
    spot = {i: place.get(i, max((place.get(n, -1) for n in needs[i]), default=10**6) + .5) for i in needs}
    waiting, done, out = sorted(tricks, key=lambda t: (spot[t['id']], t['id'])), set(), []
    while waiting:
        t = next((t for t in waiting if needs[t['id']] <= done), waiting[0])
        waiting.remove(t)
        done.add(t['id'])
        out.append(t)
    return out


def main():
    slugs = re.findall(r'<loc>[^<]*/tricks/([^<]+)</loc>', page('/sitemap.xml'))
    fixes = tomllib.loads((ROOT / 'content/fixes.toml').read_text())
    with ThreadPoolExecutor(8) as pool:
        tricks = list(pool.map(lambda s: parse_trick(s, page(f'/tricks/{s}')), slugs))
    for t in tricks:
        if t['id'] in fixes['clips']:
            t['clip_url'] = CLIPS + fixes['clips'][t['id']]
        t['needs'] = fixes['needs_of'].get(t['id'], t['needs'])
        t['needs'] = [fixes['needs'].get(n, n) for n in t['needs']]
    place = site_order()
    out = []
    for category, (_, _, groups) in CATEGORIES.items():
        for group in groups.values():
            out += ordered([t for t in tricks if (t['category'], t['group']) == (category, group)], place)
    assert len(out) == len(tricks)
    about = {t['id']: t.pop('about') for t in out}  # Loopkicks' own words: kept apart, and out of git
    (ROOT / 'content/about.json').write_text(json.dumps(about, indent=1, ensure_ascii=False) + '\n')
    (ROOT / 'content/site.json').write_text(json.dumps(out, indent=1, ensure_ascii=False) + '\n')
    print(len(out), 'tricks;', sum(1 for t in out if t['id'] not in place), 'missing from the category pages')


if __name__ == '__main__':
    main()
