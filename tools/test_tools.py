"""Tests for the content tools: python3 -m unittest discover -s tools"""
import math
import unittest

import build_index
import graph
import loopkicks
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


if __name__ == '__main__':
    unittest.main()
