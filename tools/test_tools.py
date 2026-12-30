"""Tests for the content tools: python3 -m unittest discover -s tools"""
import contextlib
import io
import json
import math
import shutil
import struct
import subprocess
import tempfile
import unittest
import zipfile
import zlib
from concurrent.futures import ThreadPoolExecutor
from fractions import Fraction
from itertools import pairwise
from pathlib import Path
from unittest import mock

import build_index
import clips
import graph
import loopkicks
import moments
import names
import tutorials

PAGE = '''<h1 class="wrapped-header">Menu</h1>
<div class="tricking-page---main---description"><div class="html-embed w-embed"><video width="100%" autoplay loop muted>
<source src="https://loopkicks.s3-us-west-1.amazonaws.com/app/videos/tricktionary/individualTricks/categories/inside/butterfly/butterflyTwist.mp4">
</video></div><div class="mobile-container"><h1 class="heading-8">Butterfly Twist</h1><div class="breadcrumb">
<div class="breadcrumb---text">Tricktionary &gt; </div><div class="breadcrumb---text">Inside</div><div class="breadcrumb---text"> &gt; </div>
<div class="breadcrumb---text">Butterfly</div><div class="breadcrumb---text"> &gt; </div><div class="breadcrumb---text">Butterfly Twist</div></div></div>
<div class="nickname-wrapper"><div class="nickname title w-condition-invisible">Other Names:  </div><div class="nickname">Flat Spin (TKT), Cheat &quot;Twist&quot;</div></div>
<p class="paragraph-5">A Butterfly Kick with an extra 360° rotation.</p>
<div class="prereq-wrapper"><div class="nickname title prereq">Prerequisites:  </div><div class="nickname">Butterfly Kick</div></div>
</div><div class="related-wrapper"><h1>Aerial</h1></div>'''


class Site(unittest.TestCase):
    def test_reads_a_trick_page(self):
        t = loopkicks.parse_trick('butterfly-twist', PAGE)
        self.assertEqual(t['name'], 'Butterfly Twist')
        self.assertEqual((t['category'], t['group']), ('Inside Tricks', 'Butterfly'))
        self.assertEqual(t['needs'], ['Butterfly Kick'])
        self.assertEqual(t['aka'], ['Flat Spin', 'Cheat Twist'])
        self.assertTrue(t['clip_url'].endswith('/inside/butterfly/butterflyTwist.mp4'))
        self.assertEqual(t['about'], 'A Butterfly Kick with an extra 360° rotation.')

    def test_splits_name_lists(self):
        self.assertEqual(loopkicks.split_names('Aerial, Skip Hook'), ['Aerial', 'Skip Hook'])
        self.assertEqual(loopkicks.split_names('Cheat 720 Katana Gyro(TKT), Cheat 900 Snapu'), ['Cheat 720 Katana Gyro', 'Cheat 900 Snapu'])
        self.assertEqual(loopkicks.split_names('None'), [])
        self.assertEqual(loopkicks.split_names(''), [])


    def test_a_trick_never_comes_before_one_it_needs(self):
        def trick(id, *needs):
            return {'id': id, 'name': id.title(), 'category': 'c', 'group': 'g', 'needs': [n.title() for n in needs]}
        tricks = [trick('knife', 'feilong'), trick('pop'), trick('feilong', 'pop'), trick('gyro', 'pop'), trick('unlisted', 'pop')]
        place = {'knife': 0, 'pop': 1, 'feilong': 2, 'gyro': 3}
        self.assertEqual([t['id'] for t in loopkicks.ordered(tricks, place)], ['pop', 'unlisted', 'feilong', 'knife', 'gyro'])


class Names(unittest.TestCase):
    NICK = {'cork': 'corkscrew', 'b twist': 'butterfly twist', 'btwist': 'butterfly twist', 'gms': 'grand master swipe'}

    def test_words(self):
        self.assertEqual(names.words('B-Twist 540Gyro (Réversão)'), ['b', 'twist', '540', 'gyro', 'reversao'])

    def test_spells_out_nicknames(self):
        self.assertEqual(names.spell_out(['double', 'b', 'twist'], self.NICK), ['double', 'butterfly', 'twist'])
        self.assertEqual(names.spell_out(['gms', 'cork'], self.NICK), ['grand', 'master', 'swipe', 'corkscrew'])


class Titles(unittest.TestCase):
    def setUp(self):
        tricks = {'butterfly-twist': ['Butterfly Twist'], 'butterfly-twist-hyperhook': ['Butterfly Twist Hyperhook'],
                  'double-butterfly-twist': ['Double Butterfly Twist'], 'raiz': ['Raiz'], 'touchdown-raiz': ['Touchdown Raiz'],
                  'corkscrew-crowd-awakener': ['Corkscrew Crowd Awakener'], 'corkscrew': ['Corkscrew'],
                  'crowd-awakener': ['Crowd Awakener'], 'full-twist': ['Full Twist', 'Full'], 'full-snapu': ['Full Snapu'], 'snapu': ['Snapu']}
        nick = {'btwist': 'butterfly twist', 'b twist': 'butterfly twist', 'cork': 'corkscrew', 'hyper hook': 'hyperhook', 'cart full': 'full'}
        self.m = tutorials.Matcher(tricks, nick)

    def test_finds_the_trick_a_title_names(self):
        for title, want in {
            'HOW TO BTWIST | Butterfly Twist | Tricking Tutorial': {'butterfly-twist'},
            'Butterfly Twist Hyper Hook Tutorial': {'butterfly-twist-hyperhook'},
            'TUTORIAL: Double B-Twist (Butterfly Twist)': {'double-butterfly-twist', 'butterfly-twist'},
            'Raiz and Touchdown Raiz - Tricking Tutorial': {'raiz', 'touchdown-raiz'},
            'Crowd Awakener Cork (Corkscrew) Tutorial': {'corkscrew-crowd-awakener', 'corkscrew'},
            'Cart Full Snapu tutorial': {'full-snapu'},
            'Learn to Cart Full': {'full-twist'},
            'My morning routine tutorial': set(),
        }.items():
            with self.subTest(title):
                self.assertEqual(self.m.named(title), want)

    def test_the_first_trick_named_is_the_subject(self):
        self.assertEqual(self.m.subject('TUTORIAL: Double B-Twist (Butterfly Twist)'), {'double-butterfly-twist'})
        self.assertEqual(self.m.subject('Crowd Awakener Cork (Corkscrew) Tutorial'), {'corkscrew-crowd-awakener'})
        self.assertEqual(self.m.subject('Raiz and Touchdown Raiz - Tricking Tutorial'), {'raiz', 'touchdown-raiz'})

    def test_tells_teaching_from_showing(self):
        for title in ('How to Cork', 'Cork Tutorial', 'LEARN Aerial in 5 minutes', '3 Tips For Touchdown Raiz!', 'Raiz breakdown'):
            self.assertTrue(tutorials.teaches(title), title)
        for title in ('Best corks of 2019 compilation', 'Tricking sampler', 'Corkscrew', 'All snapu variations'):
            self.assertFalse(tutorials.teaches(title), title)

    def test_keeps_the_languages_you_know(self):
        def video(id, channel):
            return {'id': id, 'title': 'Raiz tutorial', 'channel': channel, 'seconds': 200, 'views': 1000}
        fixes = {'names': {}, 'channels': {'drop': [], 'tricking': []}, 'ambiguous': {'names': []}, 'drop': {}, 'pick': {}, 'extra': [],
                 'languages': {'keep': ['Spanish'], 'teachers': {'Spanish': ['T-man'], 'Polish': ['Trickbox']}}}
        found = [[video('polish', 'Trickbox'), video('spanish', 'T-man'), video('english', 'Johzuke')]]
        out = tutorials.match([{'id': 'raiz', 'name': 'Raiz', 'aka': []}], fixes, found)
        self.assertEqual([(v['id'], v.get('language')) for v in out['raiz']], [('english', None), ('spanish', 'Spanish')])



class Greenlights(unittest.TestCase):
    TEXT = '''
# a comment
butterfly-twist
- Chest very low in the dip
- Arms pull in to spin
- Look over the shoulder

butterfly-twist-hyper < butterfly-twist
- Spin a little less
- Reach for the floor with the inside leg
- Land on the inside leg
'''

    def test_parses_blocks(self):
        g = build_index.parse_greenlights(self.TEXT)
        self.assertEqual(list(g), ['butterfly-twist', 'butterfly-twist-hyper'])
        self.assertEqual(g['butterfly-twist'], (None, ['Chest very low in the dip', 'Arms pull in to spin', 'Look over the shoulder']))
        self.assertEqual(g['butterfly-twist-hyper'][0], 'butterfly-twist')

    def test_the_same_trick_twice_is_an_error(self):
        with self.assertRaises(ValueError):
            build_index.parse_greenlights(self.TEXT + '\nbutterfly-twist\n- a\n')

    def problems(self, **greenlights):
        ids = {'a': 'A', 'b': 'B'}
        three = ['One', 'Two', 'Three']
        return build_index.check_greenlights(ids, {k.replace('_', '-'): v for k, v in {'a': (None, three), 'b': ('a', three), **greenlights}.items()})

    def test_checks(self):
        three = ['One', 'Two', 'Three']
        self.assertEqual(self.problems(), [])
        self.assertTrue(self.problems(a=(None, three[:2])))                       # too few
        self.assertTrue(self.problems(a=(None, three * 2 + ['Seven'])))           # too many
        self.assertTrue(self.problems(a=(None, three + ['one two three four five six seven eight nine ten'])))
        self.assertFalse(self.problems(a=(None, three + ['one two three four five six seven eight nine'])))
        self.assertTrue(self.problems(c=(None, three)))                           # no such trick
        self.assertTrue(self.problems(a=('z', three)))                            # no such base
        self.assertTrue(self.problems(a=('b', three)))                            # a <-> b
        ids = {'a': 'A', 'b': 'B', 'c': 'C'}
        self.assertTrue(build_index.check_greenlights(ids, {'a': (None, three)}))  # b and c missing



class Glossary(unittest.TestCase):
    def test_each_clip_names_the_trick_it_shows(self):
        index, problems = build_index.build()
        tricks = {t['id']: t for t in index['tricks']}
        shown = {t['term']: t for s in index['glossary'] for t in s['terms'] if t['clip']}
        self.assertEqual([], [name for name, t in shown.items() if t['trick'] not in tricks])
        self.assertEqual('cheat-900', shown['Vertical kick']['trick'])
        self.assertEqual('corkscrew', shown['Mega']['trick'], 'a stance is shown with a trick too')
        self.assertEqual([], problems)

    def test_a_trick_without_a_clip_borrows_one_of_the_stances(self):
        tricks = {t['id']: t for t in build_index.build()[0]['tricks']}
        self.assertEqual('stance-hyper', tricks['corkscrew-hyper']['clip']['id'])
        self.assertEqual('corkscrew', tricks['corkscrew']['clip']['id'], 'its own comes first')


class Graph(unittest.TestCase):
    CROSS = {'a': [0, 0], 'b': [400, 400], 'c': [0, 400], 'd': [400, 0], 'e': [800, 200]}

    def test_counts_the_lines_that_cross(self):
        count = lambda *links: graph.crossings(self.CROSS, links)
        self.assertEqual(count(('a', 'b'), ('c', 'd')), 1)
        self.assertEqual(count(('a', 'b'), ('b', 'c'), ('b', 'd')), 0, 'lines that meet at a dot')
        self.assertEqual(count(('a', 'd'), ('c', 'b')), 0, 'side by side')
        self.assertEqual(count(('a', 'b'), ('c', 'd'), ('c', 'e')), 2)

    def test_finds_lines_over_a_dot(self):
        places = {**self.CROSS, 'middle': [205, 200]}
        self.assertEqual(graph.covered(places, [('a', 'b'), ('b', 'c')]), [('a', 'b', 'middle')])

    def test_a_new_trick_gets_a_free_place_near_its_prerequisite(self):
        links = [('a', 'b'), ('a', 'd'), ('a', 'new')]
        spot = graph.place('new', self.CROSS, links)
        places = {**self.CROSS, 'new': spot}
        self.assertEqual(graph.crossings(places, links), 0)
        self.assertEqual(graph.covered(places, links), [])
        self.assertLess(graph.away(spot, self.CROSS['a']), 200)
        for other in self.CROSS.values():
            self.assertGreaterEqual(graph.away(spot, other), graph.APART)

    def test_a_new_trick_gets_a_place_even_where_its_line_must_run_over_a_dot(self):
        ring = {str(n): [round(70 * math.cos(n / 10 * math.pi), 1), round(70 * math.sin(n / 10 * math.pi), 1)] for n in range(20)}
        places = {'a': [0, 0], **ring}
        spot = graph.place('new', places, [('a', 'new')])
        self.assertTrue(all(graph.away(spot, p) >= graph.APART for p in places.values()))
        self.assertLess(graph.away(spot, places['a']), 200)

    def test_a_new_trick_without_links_gets_a_place_too(self):
        spot = graph.place('new', self.CROSS, [('a', 'b')])
        self.assertTrue(all(graph.away(spot, p) >= graph.APART for p in self.CROSS.values()))

    def test_a_groups_name_stands_near_its_tricks_and_covers_none(self):
        places = {f'{x}-{y}': [x * 150, y * 150] for x in range(12) for y in range(12) if not (4 <= x <= 7 and y in (5, 6))}
        tricks = [{'id': i, 'group': 'Pop'} for i in places]
        name, = graph.group_names(tricks, places, [])
        self.assertEqual(name['name'], 'Pop')
        self.assertTrue(4 * 150 < name['x'] < 7 * 150 and 700 < name['y'] < 950, name)  # in the gap

    def test_the_graph_in_the_app_is_clear(self):
        index, problems = build_index.build()
        self.assertEqual(problems, [])
        places, links = graph.read(index)
        self.assertEqual(graph.covered(places, links), [])
        self.assertLess(graph.crossings(places, links), 400)

    def test_a_trick_without_a_place_is_a_problem_and_no_crash(self):
        _, problems = build_index.build({'places': {}, 'groups': []})
        self.assertIn('butterfly-twist: no place on the graph: run tools/graph.py', problems)


def movement(fps, frames, bones=28):
    """A file as moves.packed() writes it, but for its numbers."""
    data = struct.pack('<fHBB', fps, frames, bones, 24) + b'its numbers'
    return struct.pack('<4sI', b'MOV2', zlib.crc32(data)) + data


class InAFolder(unittest.TestCase):
    def setUp(self):
        folder = tempfile.TemporaryDirectory()
        self.addCleanup(folder.cleanup)
        self.folder = Path(folder.name)

    def write(self, name, data=b''):
        file = self.folder / name
        file.parent.mkdir(exist_ok=True)
        file.write_bytes(data)
        return file

    def film(self, name, picture, *args):
        file = self.folder / name
        subprocess.run(['ffmpeg', '-v', 'error', '-y', *args, '-f', 'lavfi', '-i', picture, '-fps_mode', 'passthrough', '-c:v', 'ffv1', str(file)], check=True)
        return file


class Files(InAFolder):
    INDEX = {'tricks': [{'id': 'gyro', 'clip': {'id': 'gyro'}}, {'id': 'skip', 'clip': None}],
             'glossary': [{'terms': [{'clip': {'id': 'stance-mega'}}, {'clip': None}]}]}

    def problems(self):
        return build_index.check_files(self.INDEX, self.folder)

    def test_every_clip_is_there_and_none_too_many(self):
        self.assertEqual(self.problems(), ['no clips: run tools/clips.py'])
        self.write('clips/gyro.mp4'), self.write('clips/old.mp4'), self.write('clips/.gyro.mp4.part')
        self.assertEqual(self.problems(), ['clips/stance-mega.mp4: missing: run tools/clips.py', 'clips/old.mp4: nothing uses it, so it can be deleted'])
        self.write('clips/stance-mega.mp4'), (self.folder / 'clips/old.mp4').unlink()
        self.assertEqual(self.problems(), [])

    def with_movements(self, **figures):
        """Movements for a body with so many bones, or files with these bytes, and all the clips."""
        self.write('clips/gyro.mp4'), self.write('clips/stance-mega.mp4'), self.write('body.bin', struct.pack('<4s3I', b'BODY', 9, 28, 9)), self.write('figures/print.webp')
        for name, what in figures.items():
            self.write(f'figures/{name}.bin', movement(30, 2, what) if isinstance(what, int) else what)

    def test_a_movement_is_whole_and_for_a_trick_and_for_the_apps_body(self):
        self.with_movements(skip=28)
        self.assertEqual(self.problems(), [])
        self.with_movements(gyro=21, skip=movement(30, 2)[:-1], spin=28)
        self.assertEqual(self.problems()[:3], ['figures/gyro.bin: made for a body with 21 bones, and the app has one with 28',
                                               'figures/skip.bin: not a whole movement', 'figures/spin.bin: no such trick'])

    def test_the_moments_are_there_for_what_has_both_and_from_what_is_there_now(self):
        self.with_movements(gyro=28, skip=28)
        self.assertEqual(self.problems(), ['figures/gyro.json: missing: run tools/moments.py'])
        def note(clip=b'', move=movement(30, 2)):
            self.write('figures/gyro.json', json.dumps({'of': {'crc': [5, zlib.crc32(clip), zlib.crc32(move)]}}).encode())
        note()
        self.assertEqual(self.problems(), [])
        for changed in {'clip': b'another'}, {'move': movement(30, 3)}:
            note(**changed)
            self.assertEqual(self.problems(), ['figures/gyro.json: its clip or its movement has changed: run tools/moments.py'])
        note(), self.write('figures/skip.json')
        self.assertEqual(self.problems(), ['figures/skip.json: nothing uses it, so it can be deleted'])

    def test_an_id_that_is_gone_is_named_once(self):
        def said():
            with contextlib.redirect_stdout(io.StringIO()) as out:
                build_index.main(self.folder / 'index.json')
            return [line for line in out.getvalue().splitlines() if line.startswith('gone')]
        self.assertEqual(said(), [])
        index = json.loads((self.folder / 'index.json').read_text())
        index['tricks'][5]['id'], index['tricks'][7]['id'] = 'old-name', 'a-former-one'
        self.write('index.json', json.dumps(index).encode())
        self.assertEqual(said(), ['gone since the last index: a-former-one, old-name'])
        self.assertEqual(said(), [])


class Clips(InAFolder):
    KNOWN = clips.spellings([{'id': 'b-twist', 'name': 'B-Twist', 'aka': ['Butterfly Twist', 'Gyro']}, {'id': 'gyro', 'name': 'Gyro', 'aka': ['Spin']},
                             {'id': 'skip', 'name': 'Skip', 'aka': ['Spin']}], ['stance-mega'])

    def test_a_video_is_named_after_its_trick(self):
        files = [Path(name) for name in ('Butterfly twist.MOV', 'GYRO.mp4', 'stance mega.webm')]
        self.assertEqual(clips.by_trick(files, self.KNOWN), dict(zip(('b-twist', 'gyro', 'stance-mega'), files)))

    def test_a_video_that_fits_no_trick_or_two_stops_everything(self):
        with self.assertRaises(SystemExit) as stop:
            clips.by_trick([Path(name) for name in ('b-twist.mov', 'butterfly-twist.mp4', 'flip.mp4', 'spin.mp4')], self.KNOWN)
        self.assertEqual(stop.exception.code.splitlines(), ['butterfly-twist.mp4: b-twist.mov is for the same trick', 'flip.mp4: there is no such trick',
                                                            'spin.mp4: gyro and skip both have this name'])

    def test_a_clip_is_made_when_it_is_missing_or_out_of_date(self):
        self.enterContext(mock.patch.multiple(clips, CLIPS=self.folder, ORIGINALS=self.folder / 'originals'))
        def todo(note, own={}, anew=False):
            return clips.outdated(['gyro'], {'gyro': 'http://site/gyro.mp4'}, own, {'gyro': note} if note else {}, anew).get('gyro')
        original, good = self.folder / 'originals/gyro.mp4', {'w': 640, 'size': 4, 'from': 'http://site/gyro.mp4', 'bytes': 3, 'recipe': clips.RECIPE}
        new = {'from': 'http://site/gyro.mp4', 'recipe': clips.RECIPE}
        self.assertEqual(todo(good), (original, new))  # there is no clip, and nothing to make it from: this one is downloaded
        self.write('gyro.mp4', b'clip')
        self.assertIsNone(todo(good))
        self.assertEqual(todo(good, anew=True), (original, new))
        self.write('originals/gyro.mp4', b'123')
        self.assertIsNone(todo(good))
        self.write('gyro.mp4', b'another clip')  # as after changing branches: git has the notes, and not the clips
        self.assertEqual(todo(good), (original, new | {'bytes': 3}))
        self.write('gyro.mp4', b'clip')
        for before in (good | {'recipe': 'older'}, good | {'bytes': 4}, good | {'from': 'gyro.mov', 'original': 'http://site/gyro.mp4'}):
            self.assertEqual(todo(before), (original, new | {'bytes': 3}), before)
        for before in (None, {'w': 640}, good | {'from': 'http://site/old.mp4'}, good | {'from': 'gyro.mov', 'original': 'http://site/old.mp4'}):
            self.assertEqual(todo(before), (original, new), before)  # the original here is another one, or nobody knows
        own = {'gyro': self.write('Gyro.mov', b'12345')}
        mine = {'from': 'Gyro.mov', 'original': 'http://site/gyro.mp4', 'bytes': 5, 'crc': zlib.crc32(b'12345'), 'recipe': clips.RECIPE}
        self.assertEqual(todo(good, own), (own['gyro'], mine))
        self.assertIsNone(todo(good | mine, own))
        self.write('Gyro.mov', b'54321')  # as large as before, like a video that was only turned
        self.assertEqual(todo(good | mine, own), (own['gyro'], mine | {'crc': zlib.crc32(b'54321')}))

    def test_an_original_from_another_address_is_not_used_again_after_a_video_of_yours(self):
        self.enterContext(mock.patch.multiple(clips, CLIPS=self.folder, ORIGINALS=self.folder / 'originals', NOTES=self.folder / 'clips.json',
                                              shrink=lambda video, clip: clip.touch() or {'w': 640}, download=lambda url, to: to.write_bytes(url.encode())))
        clips.ORIGINALS.mkdir()
        mine, notes = {'gyro': self.write('Gyro.mov', b'mine')}, {}
        for site, own in (('http://old', {}), ('http://old', mine), ('http://new', mine), ('http://new', {})):
            for id, what in clips.outdated(['gyro'], {'gyro': site}, own, notes).items():
                clips.make(id, *what, notes)
            self.assertEqual(clips.outdated(['gyro'], {'gyro': site}, own, notes), {})
        self.assertEqual((clips.ORIGINALS / 'gyro.mp4').read_bytes(), b'http://new')

    def test_an_original_is_known_by_its_own_address_also_when_no_clip_came_of_it(self):
        def shrink(video, clip):
            if fails:
                raise RuntimeError
            clip.write_bytes(video.read_bytes())
            return {'w': 640}
        self.enterContext(mock.patch.multiple(clips, CLIPS=self.folder, ORIGINALS=self.folder / 'originals', NOTES=self.folder / 'clips.json',
                                              shrink=shrink, download=lambda url, to: to.write_bytes(url.encode())))
        clips.ORIGINALS.mkdir()
        for site, fails in (('http://site', False), ('http://site/moved', True), ('http://site', False)):
            notes = json.loads(clips.NOTES.read_text()) if clips.NOTES.exists() else {}
            for id, what in clips.outdated(['gyro'], {'gyro': site}, {}, notes, anew=True).items():
                with contextlib.suppress(RuntimeError):
                    clips.make(id, *what, notes)
        self.assertEqual((self.folder / 'gyro.mp4').read_bytes(), b'http://site')

    def test_a_video_replaced_while_its_clip_is_made_counts_as_another(self):
        def shrink(video, clip):
            video.write_bytes(b'another')
            clip.touch()
            return {'w': 640}
        self.enterContext(mock.patch.multiple(clips, CLIPS=self.folder, ORIGINALS=self.folder / 'originals', NOTES=self.folder / 'clips.json',
                                              shrink=shrink, download=lambda url, to: to.write_bytes(b'theirs')))
        clips.ORIGINALS.mkdir()
        addresses, own, notes = {'gyro': 'http://site/gyro.mp4', 'skip': 'http://site/skip.mp4'}, {'gyro': self.write('Gyro.mov', b'mine')}, {}
        for sizes in ([4, 6], [7, 7]):
            for id, what in clips.outdated(addresses, addresses, own, notes).items():
                self.assertTrue(clips.make(id, *what, notes))
            self.assertEqual([notes[id]['bytes'] for id in addresses], sizes)
        self.assertEqual(clips.outdated(addresses, addresses, own, notes), {})
        self.assertEqual(json.loads(clips.NOTES.read_text()), notes)

    def test_what_is_noted_of_its_frames_stays_with_the_video(self):
        def shrink(video, clip):
            clip.touch()
            return {'w': 640}
        self.enterContext(mock.patch.multiple(clips, CLIPS=self.folder, ORIGINALS=self.folder / 'originals', NOTES=self.folder / 'clips.json',
                                              shrink=shrink, download=lambda url, to: to.write_bytes(b'theirs')))
        clips.ORIGINALS.mkdir()
        site, notes = {'gyro': 'http://site/gyro.mp4'}, {}

        def make(own, anew=False):
            for id, what in clips.outdated(['gyro'], site, own, notes, anew).items():
                self.assertTrue(clips.make(id, *what, notes))
        make({})
        notes['gyro']['again'] = [[1, 20], [5, 30]]
        self.assertEqual(clips.outdated(['gyro'], site, {}, notes), {})
        make({}, anew=True)
        self.assertEqual(notes['gyro']['again'], [[1, 20], [5, 30]])
        make({'gyro': self.write('Gyro.mov', b'mine')})
        self.assertNotIn('again', notes['gyro'])

    def test_an_even_video_keeps_its_rate_up_to_60_a_second(self):
        for rate, kept in ((25, 25), (Fraction(30000, 1001), Fraction(30000, 1001)), (Fraction(25, 2), Fraction(25, 2)), (60, 60),
                           (100, 50), (120, 60), (Fraction(120000, 1001), Fraction(60000, 1001)), (240, 60)):
            self.assertEqual(clips.even([3 + Fraction(n) / rate for n in range(300)]), (kept, rate == kept))

    def test_an_uneven_video_gets_a_usual_rate_and_loses_no_frame(self):
        def rate(times):
            rate, same = clips.even(times)
            self.assertFalse(same)
            self.assertEqual(len({round((t - times[0]) * rate) for t in times}), len(times))
            return rate
        self.assertEqual(rate([Fraction(round(n * 1000 / 30), 1000) for n in range(300)]), 30)  # whole milliseconds
        self.assertEqual(rate([Fraction(n * 1001 + n % 3, 30000) for n in range(300)]), Fraction(30000, 1001))
        self.assertAlmostEqual(rate([Fraction(n, 30) for n in range(300) if n % 5]), 30, delta=.1)  # the average is 24
        self.assertAlmostEqual(rate([Fraction(n, 60) for n in range(180)] + [15]), 60, delta=.1)  # recorded off a screen, where nothing moves at the end
        with self.assertRaises(ValueError):
            clips.even([0, 0, 0])


@unittest.skipUnless(shutil.which('ffmpeg'), 'needs ffmpeg')
class Shrinking(InAFolder):
    def pixel(self, clip, x, y):
        """How bright a pixel of the first frame is, and its two colours."""
        look = ['ffmpeg', '-v', 'error', '-i', str(clip), '-frames:v', '1', '-vf', f'crop=2:2:{x}:{y}', '-f', 'rawvideo', '-pix_fmt', 'yuv420p', '-']
        return subprocess.run(look, capture_output=True, check=True).stdout[3:]

    def test_a_video_on_its_side_with_gaps_and_an_odd_size_that_starts_after_its_sound(self):
        film = self.film('film.mkv', "color=red:s=163x91:r=30:d=5,drawbox=w=80:c=blue:t=fill,select='mod(n,7)'",
                         *'-f lavfi -i sine=d=6 -itsoffset 0.3 -noautorotate -display_rotation 90'.split())
        clip = self.folder / 'clip.mp4'
        measures = clips.shrink(film, clip)
        self.assertEqual((measures['w'], measures['h'], measures['frames']), (90, 162, 149))
        self.assertAlmostEqual(measures['fps'], 30, delta=.1)
        blue, red = self.pixel(clip, 40, 150), self.pixel(clip, 40, 10)
        self.assertTrue(blue[1] > 200 > red[1] and red[2] > 200 > blue[2], (blue, red))
        rate = clips.even(clips.look(clip)['times'])[0]
        self.assertEqual(clips.check(clip, 90, 162, rate, 'smpte170m', [149]), 149)
        with self.assertRaisesRegex(ValueError, 'not said to be in bt709, 149 frames instead of 150$'):
            clips.check(clip, 90, 162, rate, 'bt709', [150])

    def test_a_video_that_cannot_be_read_leaves_the_clip_as_it_was(self):
        clip = self.write('clip.mp4', b'the old one')
        with self.assertRaises(RuntimeError):
            clips.shrink(self.write('film.mov', b'no video'), clip)
        self.assertEqual((clip.read_bytes(), sorted(f.name for f in self.folder.iterdir())), (b'the old one', ['clip.mp4', 'film.mov']))

    def test_a_video_cut_short_leaves_the_clip_as_it_was(self):
        clip, film = self.write('clip.mp4', b'the old one'), self.film('film.mkv', 'testsrc=d=2')
        film.write_bytes(film.read_bytes()[:film.stat().st_size // 2])
        with self.assertRaisesRegex(ValueError, 'not all of it is there'):
            clips.shrink(film, clip)
        self.assertEqual(clip.read_bytes(), b'the old one')

    def test_a_page_in_place_of_a_video_leaves_the_original_as_it_was(self):
        original, page = self.write('gyro.mp4', b'the old one'), io.BytesIO(b'<html>It has moved.</html>')
        page.headers = {'Content-Length': 26}
        with mock.patch('urllib.request.urlopen', return_value=page), self.assertRaises(RuntimeError):
            clips.download('http://site/gyro.mp4', original)
        self.assertEqual(original.read_bytes(), b'the old one')

    def test_hdr_gets_the_brightness_of_a_normal_video(self):
        grey = 16 + 219 * .18 ** (1 / 2.4)  # what a normal video has for 18 % of the light of white
        for curve, value in ('smpte2084', 424), ('arib-std-b67', 446):  # and what HDR has for 18 % of 203 nits, in ten bits
            tags = f'setparams=range=tv:color_primaries=bt2020:color_trc={curve}:colorspace=bt2020nc'
            film = self.film('film.mkv', f'color=s=128x128:d=0.2,format=yuv420p10,lutyuv={value}:512:512,{tags}')
            clips.shrink(film, self.folder / 'clip.mp4')
            for shown, meant in zip(self.pixel(self.folder / 'clip.mp4', 60, 60), (grey, 128, 128)):
                self.assertAlmostEqual(shown, meant, delta=2, msg=curve)


class Showings(unittest.TestCase):
    """Something small is on its way through a room. Each picture is told by its moment: 0 where the film begins."""
    WIDE, HIGH = 24, 14

    def picture(self, t, up=4):
        x, y = 5 + t * .14, 7 + up * math.sin(t / 9)
        dots = [n * 37 % 11 + 60 * math.exp(-((n % self.WIDE - x) ** 2 + (n // self.WIDE - y) ** 2) / 3) for n in range(self.WIDE * self.HIGH)]
        mean = sum(dots) / len(dots)
        size = math.hypot(*(d - mean for d in dots))
        return tuple((d - mean) / size for d in dots)

    def found(self, film, clip, *args):
        found = moments.showings([self.picture(t) for t in film], [self.picture(t) if isinstance(t, (int, float)) else self.picture(*t) for t in clip], *args)
        covered = [n for showing in sorted(found) for n in range(showing[0][0], showing[-1][0] + 1)]
        self.assertEqual(covered, [*range(len(clip))] if found else [])  # every frame is in one of them
        for showing in found:
            self.assertTrue(all(a < b and i <= j for (a, i), (b, j) in pairwise(showing)), showing)
        return found

    def at(self, showing, n):
        (a, i), (b, j) = next(pair for pair in pairwise(showing) if n <= pair[1][0])
        return i + (j - i) * (n - a) / (b - a)

    SLOW = [n // 2 * 2 for n in range(100)]  # each picture twice

    def test_first_fast_and_then_slowly(self):
        clip = [*range(-20, 106, 2), *range(-6, 0), *self.SLOW]
        own, fast = self.found(self.SLOW, clip, 1, 69)
        self.assertEqual(own, [(63, 0), (69, 0), (168, 99)])
        for n in range(10, 60):
            self.assertAlmostEqual(self.at(fast, n), clip[n], delta=1.01)  # the picture of that moment, or the same one again
        self.assertEqual((fast[:2], fast[-2:]), ([(0, 0), (10, 0)], [(59, 98), (62, 98)]))

    def test_the_movement_may_be_from_the_fast_one(self):
        own, slow = self.found([*range(0, 100, 2)], [*range(0, 100, 2), *self.SLOW])
        self.assertEqual(own, [(0, 0), (49, 49)])
        for n in range(4, 96):
            self.assertAlmostEqual(self.at(slow, 50 + n), n / 2, delta=1)

    def test_a_speed_that_changes_and_a_picture_that_stands(self):
        other = [*range(0, 20), *range(20, 60, 4), *[60] * 7, *range(60, 100)]
        own, second = self.found([*range(100)], [*range(100), *other])
        self.assertEqual(own, [(0, 0), (99, 99)])
        for n, t in enumerate(other):
            self.assertAlmostEqual(self.at(second, 100 + n), t, delta=.51)

    def test_it_ends_where_it_turns_away_though_that_looks_almost_the_same(self):
        away = [(97 + n * .2, 4 + n * .1) for n in range(1, 8)]
        self.assertEqual(self.found([*range(100)], [*range(-20, 98, 2), *away, *range(100)])[1], [(0, 0), (10, 0), (58, 96), (65, 96)])

    def test_it_goes_on_where_only_the_pictures_are_no_longer_alike(self):
        def closer(*times):  # a replay that is zoomed in there
            return [(t, -4) for t in range(*times)]
        for fast in [*range(0, 60, 2), *closer(60, 100, 2)], [*closer(0, 40, 2), *range(40, 100, 2)]:
            own, other = self.found(self.SLOW, [*fast, *self.SLOW], 1, 50)
            self.assertEqual(own, [(50, 0), (149, 99)])
            for n in range(50):
                self.assertAlmostEqual(self.at(other, n), 2 * n, delta=3)

    def test_the_other_one_may_be_told_by_somebody(self):
        elsewhere = [(t, -4) for t in range(0, 100, 2)]  # filmed by another camera, so that no picture is alike
        clip = [*elsewhere, *self.SLOW]
        self.assertEqual(self.found(self.SLOW, clip, 1, 50), [[(0, 0), (50, 0), (149, 99)]])
        own, other = self.found(self.SLOW, clip, 1, 50, [[5, 60], [25, 100], [45, 140]])
        self.assertEqual((own, other), ([(50, 0), (149, 99)], [(0, 10), (5, 10), (45, 90), (49, 90)]))
        self.assertEqual(self.found(self.SLOW, clip, 1, 50, [[5, 60], [25, 120], [45, 140]])[1], [(0, 10), (5, 10), (25, 70), (45, 90), (49, 90)])  # its speed may change
        self.assertEqual(self.found([*range(0, 100, 2)], [*elsewhere, *range(100)], 2, 50, [[0, 50], [49, 148]])[1], [(0, 0), (49, 49)])  # both are frames of the clip
        self.assertEqual(self.found(self.SLOW, clip, 1, 50, [[45, 200]]), [[(0, 0), (50, 0), (149, 99)]])  # a moment that the movement doesn't have

    def test_the_clip_may_have_twice_the_frames_or_be_cut(self):
        self.assertEqual(self.found([*range(0, 80, 2)], [*range(80)], 2), [[(0, 0), (78, 39), (79, 39)]])
        self.assertEqual(self.found([*range(80)], [*range(20, 70)], 1, 5), [[(0, 20), (49, 69)]])

    def test_of_two_that_are_the_same_the_one_that_was_named(self):
        for at in 0, 60:
            self.assertEqual(self.found([*range(60)], [*range(60)] * 2, 1, at)[0], [(at, 0), (at + 59, 59)])

    def test_something_else_is_not_taken_for_it(self):
        another = [(t, -4) for t in range(100, 0, -1)]
        self.assertEqual(self.found(self.SLOW, another), [])
        self.assertEqual(self.found(self.SLOW, [*another, *self.SLOW], 1, 100), [[(0, 0), (100, 0), (199, 99)]])


class Moments(InAFolder):
    FAST_THEN_SLOW = 'testsrc2=s=192x108:r=30:d=1.5,split[a][b];[b]setpts=2*PTS,fps=30[c];[a][c]concat'  # 45 frames and then 90

    def setUp(self):
        super().setUp()
        self.enterContext(mock.patch.multiple(moments, ROOT=self.folder, ASSETS=self.folder, NOTES=self.write('clips.json', b'{}'), ProcessPoolExecutor=lambda *_, **__: ThreadPoolExecutor(1)))
        self.enterContext(mock.patch('build_index.build', return_value=({'tricks': [{'id': 'gyro', 'clip': {'id': 'gyro'}}, {'id': 'skip', 'clip': None}]}, [])))
        self.film('film.mkv', self.FAST_THEN_SLOW), self.write('originals/gyro.mp4', (self.folder / 'film.mkv').read_bytes())
        self.write('clips/gyro.mp4', (self.folder / 'film.mkv').read_bytes()), self.write('figures/gyro.bin', movement(30, 90))

    def run_it(self, *args):
        with contextlib.redirect_stdout(io.StringIO()) as out:
            wrong = moments.main(args)
        return wrong, out.getvalue()

    def table(self):
        file = self.folder / 'figures/gyro.json'
        return json.loads(file.read_text()) if file.exists() else None

    def test_from_what_is_noted_and_again_when_the_clip_changes(self):
        wrong, said = self.run_it()
        self.assertEqual((wrong, said), (1, 'gyro: at which frame of originals/gyro.mp4 does its movement begin? Say so with --from FOLDER or gyro=FRAME\n'))
        with zipfile.ZipFile(self.folder / 'gyro_boxes.npz', 'w') as z:
            for name, shape, data in ('first', '()', struct.pack('<q', 45)), ('boxes', '(90, 4)', b''):
                about = f"{{'descr': '<i8', 'fortran_order': False, 'shape': {shape}, }}\n".encode()
                z.writestr(f'{name}.npy', b'\x93NUMPY\1\0' + struct.pack('<H', len(about)) + about + data)
        self.assertEqual(self.run_it('--from', str(self.folder))[0], 0)
        table = self.table()
        self.assertEqual((table['clip'], table['frames'], table['showings'][0], len(table['showings'])), ('gyro', [135, 90], [[45, 0], [134, 89]], 2))
        self.assertEqual(self.run_it(), (0, ''))  # all is up to date

        self.film('film.mkv', self.FAST_THEN_SLOW + ',trim=start_frame=30,setpts=PTS-STARTPTS'), self.write('clips/gyro.mp4', (self.folder / 'film.mkv').read_bytes())
        self.assertEqual(self.run_it()[0], 0)
        self.assertEqual((self.table()['frames'], self.table()['showings'][0][-2:]), ([105, 90], [[15, 0], [104, 89]]))

        self.film('film.mkv', 'mandelbrot=s=192x108:r=30,trim=end_frame=60'), self.write('clips/gyro.mp4', (self.folder / 'film.mkv').read_bytes())
        self.assertIn("gyro: its clip doesn't show what its movement was made from", self.run_it()[1])
        self.assertEqual((self.table()['showings'], self.run_it()), ([], (0, '')))

    def test_what_somebody_says_of_the_other_showing(self):
        self.film('film.mkv', 'mandelbrot=s=192x108:r=30:end_scale=.5,trim=end_frame=45[a];testsrc2=s=192x108:r=30,trim=end_frame=90[b];[a][b]concat')
        for video in 'originals', 'clips':
            self.write(f'{video}/gyro.mp4', (self.folder / 'film.mkv').read_bytes())
        self.assertEqual(self.run_it('gyro=45')[0], 0)
        self.assertEqual(self.table()['showings'], [[[0, 0], [45, 0], [134, 89]]])
        self.write('clips.json', b'{"gyro": {"again": [[2, 45], [40, 121]]}}')
        self.assertEqual(self.run_it()[0], 0)
        self.assertEqual(self.table()['showings'], [[[45, 0], [134, 89]], [[0, 0], [2, 0], [40, 76], [44, 76]]])
        self.assertEqual(self.run_it(), (0, ''))
        self.write('clips.json', b'{}')
        self.assertEqual(self.run_it()[0], 0)
        self.assertEqual(len(self.table()['showings']), 1)

    def test_what_nobody_can_know_leaves_no_moments(self):
        self.assertEqual(self.run_it('gyro=45')[0], 0)
        self.write('figures/gyro.bin', movement(30, 80))
        self.assertIn('at which frame of', self.run_it()[1])
        self.assertIsNone(self.table())
        self.assertEqual(self.run_it('gyro=45')[0], 0)
        self.write('originals/gyro.mp4', b'another'), self.write('clips/gyro.mp4', b'another')
        self.assertIn('originals/gyro.mp4 is no longer the video that its movement was made from', self.run_it()[1])
        self.assertIsNone(self.table())

    def test_a_movement_that_goes_on_after_its_video(self):
        self.assertIn('gyro.mp4 has only 85 of the 90 frames that the movement was made from', self.run_it('gyro=50')[1])

    def test_a_trick_that_lacks_one_of_the_two(self):
        for id in 'skip', 'flip':
            with self.assertRaisesRegex(SystemExit, f'{id}: there is no trick with this id that has both'):
                self.run_it(id)


if __name__ == '__main__':
    unittest.main()
