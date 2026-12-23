"""Put everything the app shows into app/src/main/assets/index.json, and check it.

    python3 tools/build_index.py
"""
import json
import sys
import tomllib

from loopkicks import CATEGORIES, ordered
from names import ROOT, nicknames, words

FEWEST, MOST, LONGEST = 3, 6, 9  # greenlights per trick, and words in one


def parse_greenlights(text):
    """{trick: (base or None, [cue, ...])}"""
    out, cues = {}, None
    for n, line in enumerate(text.splitlines(), 1):
        line = line.strip()
        if not line or line.startswith('#'):
            continue
        if line.startswith('- '):
            if cues is None:
                raise ValueError(f'line {n}: a cue before any trick')
            cues.append(line[2:].strip())
        else:
            id, _, base = (p.strip() for p in line.partition('<'))
            if id in out:
                raise ValueError(f'line {n}: {id} is here twice')
            cues = []
            out[id] = (base or None, cues)
    return out


def check_greenlights(names, greenlights):
    problems = [f'{id}: no greenlights' for id in names if id not in greenlights]
    for id, (base, cues) in greenlights.items():
        if id not in names:
            problems.append(f'{id}: no such trick')
        if not FEWEST <= len(cues) <= MOST:
            problems.append(f'{id}: {len(cues)} greenlights')
        problems += [f'{id}: too long: {c}' for c in cues if len(c.split()) > LONGEST]
        problems += [f'{id}: twice: {c}' for c in set(cues) if cues.count(c) > 1]
        seen = [id]
        while base:
            if base not in names:
                problems.append(f'{id}: no such base: {base}')
                break
            if base in seen:
                problems.append(f'{id}: its base leads back to it')
                break
            seen.append(base)
            base = greenlights.get(base, (None, []))[0]
    return problems


def build(graph=None):
    """The index, and a list of what is wrong with it. [graph] stands in for content/map.json."""
    read = lambda name: json.loads((ROOT / 'content' / name).read_text())
    site, sizes, videos, about = read('site.json'), read('clips.json'), read('tutorials.json'), read('about.json')
    graph = graph or read('map.json')
    glossary = tomllib.loads((ROOT / 'content/glossary.toml').read_text())['section']
    stances = {id: s['trick'] for id, s in tomllib.loads((ROOT / 'content/fixes.toml').read_text())['stance_clips'].items()}
    text = '\n'.join(f.read_text() for f in sorted((ROOT / 'content/greenlights').glob('*.txt')))
    greenlights, names = parse_greenlights(text), {t['id']: t['name'] for t in site}
    problems = check_greenlights(names, greenlights)

    def clip(id):
        return {'id': id, 'w': sizes[id]['w'], 'h': sizes[id]['h']} if id in sizes else None

    def borrowed(id):  # for a trick without a clip of its own
        return next((clip(stance) for stance, trick in stances.items() if trick == id), None)

    # A prerequisite is a trick's name, or failing that one of its other names.
    known = {' '.join(words(a)): t['id'] for t in site for a in t['aka']}
    known |= {' '.join(words(t['name'])): t['id'] for t in site}
    tricks = {}
    for t in site:
        base, cues = greenlights.get(t['id'], (None, []))
        needs = [{'name': n, 'id': known.get(' '.join(words(n)))} for n in t['needs']]
        for n in needs:
            if n['id']:
                n['name'] = names[n['id']]
        if t['id'] not in graph['places']:
            problems.append(f"{t['id']}: no place on the graph: run tools/graph.py")
        x, y = graph['places'].get(t['id'], (0, 0))
        if t['id'] in [n['id'] for n in needs]:
            problems.append(f"{t['id']}: needs itself")
        tricks[t['id']] = {'id': t['id'], 'name': t['name'], 'category': t['category'], 'group': t['group'], 'aka': t['aka'], 'about': about[t['id']],
                           'needs': needs, 'base': base, 'greenlights': cues, 'clip': clip(t['id']) or borrowed(t['id']),
                           'tutorials': videos.get(t['id'], []), 'builtOn': 0, 'x': x, 'y': y}

    for t in tricks.values():  # how many tricks lead back to each one: the plain trick outranks its variations
        for id in {n['id'] for n in t['needs']} | {t['base']}:
            if id in tricks:
                tricks[id]['builtOn'] += 1

    in_order = []
    for category, (_, _, groups) in CATEGORIES.items():
        for group in groups.values():
            members = [t for t in site if (t['category'], t['group']) == (category, group)]
            with_base = [{**t, 'needs': t['needs'] + [names.get(tricks[t['id']]['base'], '')]} for t in members]
            in_order += ordered(with_base, {t['id']: i for i, t in enumerate(members)})

    sections = []
    for s in glossary:
        for term in s['terms']:
            shown = term.get('clip')
            term['clip'], term['trick'] = clip(shown), shown and stances.get(shown, shown)
            if shown and not (term['clip'] and term['trick'] in tricks):
                problems.append(f"glossary: {term['term']}: no clip {shown}")
        sections.append({'name': s['name'], 'terms': s['terms']})
    return {'categories': [{'name': c, 'groups': list(g.values())} for c, (_, _, g) in CATEGORIES.items()],
            'tricks': [tricks[t['id']] for t in in_order], 'nicknames': nicknames(), 'glossary': sections, 'regions': graph['groups']}, problems


def main():
    index, problems = build()
    out = ROOT / 'app/src/main/assets/index.json'
    out.parent.mkdir(parents=True, exist_ok=True)
    out.write_text(json.dumps(index, ensure_ascii=False, separators=(',', ':')))
    tricks = index['tricks']
    print(f"{len(tricks)} tricks, {sum(len(t['greenlights']) for t in tricks)} greenlights, {sum(bool(t['clip']) for t in tricks)} with a clip, "
          f"{sum(bool(t['tutorials']) for t in tricks)} with a tutorial, {sum(len(s['terms']) for s in index['glossary'])} glossary terms")
    loose = sorted({n['name'] for t in tricks for n in t['needs'] if not n['id']})
    print('prerequisites without a page:', ', '.join(loose))
    print(f'{len(problems)} problems', *problems[:40], sep='\n  ')
    return 1 if problems else 0


if __name__ == '__main__':
    sys.exit(main())
