"""Tests for the movements of the tricks in 3D: python3 -m unittest discover -s tools"""
import math
import random
import unittest
from pathlib import Path

import made_up
import moves
from bits import Bits

MADE_UP = Path(__file__).parent.parent / 'app/src/androidTest/assets/figures/butterfly-kick.bin'


class Numbers(unittest.TestCase):
    def test_what_is_written_is_read(self):
        r = random.Random(1); said = [(r.randrange(3), round(r.gauss(0, 10 ** r.randrange(6)))) for _ in range(3000)]
        c = Bits()
        for about, v in said: c.number(about, v)
        c = Bits(c.done())
        for about, v in said: self.assertEqual(c.number(about), v)

    def test_what_is_easy_to_guess_takes_no_room(self):
        c = Bits()
        for n in range(10_000): c.bit('rare', n % 1000 == 999)
        self.assertLess(len(c.done()), 40)


class Movements(unittest.TestCase):
    def again(self, frames, fps=30.0): # as they are when read from the file
        read, rate = moves.unpacked(moves.packed(frames, fps)); self.assertEqual((len(read), round(rate, 4)), (len(frames), fps)); return read

    def poses(self, frames): return [moves.pose([moves.unit(q) for q in turns], root) for root, turns in frames]
    def spots(self, frames): return [moves.spots(*pose) for pose in self.poses(frames)] # of the hands and feet
    def assertNear(self, frames, read): self.assertLess(max(math.dist(p, q) for a, b in zip(self.spots(frames), self.spots(read)) for p, q in zip(a, b)), .002001)

    def test_no_hand_and_no_foot_gets_off_by_more_than_two_millimetres(self):
        frames = made_up.move()[:36]; self.assertNear(frames, self.again(frames, 29.97))

    def test_it_may_have_any_number_of_frames_and_jump_about(self):
        r = random.Random(2)
        for count in 1, 2, 3, 6:
            frames = [((r.random(), r.random(), r.random()), [moves.euler(*(r.uniform(-170, 170) for _ in range(3))) for _ in moves.NAMES]) for _ in range(count)]
            self.assertNear(frames, self.again(frames, 60))

    def test_feet_that_stand_stay_as_still_as_they_were(self):
        r = random.Random(1); root, turns = moves.at_ease(); feet = [e for e, (bone, _) in enumerate(moves.SEEN[:8]) if moves.NAMES[bone][:-1] in ('ankle', 'foot')]
        frames = [(root, [moves.mul(q, moves.euler(*(r.gauss(0, .02) for _ in range(3)))) for q in turns]) for _ in range(12)]; was, now = self.spots(frames), self.spots(self.again(frames))
        for n in range(1, 12):
            for e in feet: self.assertLess(math.dist(now[n][e], now[n - 1][e]), max(.0005, math.dist(was[n][e], was[n - 1][e])) + .0003)

    def test_a_hand_that_holds_on_does_not_slip(self):
        frames = []; shin, wrist = moves.J['kneeL'], moves.J['wristL']
        for n in range(10): # rolling over, with the shin in the hand
            q = moves.standing(torso=46, hips=-125 + .8 * n, knees=128 - 1.1 * n, ankles=10, arm=-70, down=60, elbow=50, whole=-20 * n)
            self.assertLess(moves.grab(q, 'L', 'kneeL', (.115, .4, .074), (-1, -.25, 0), (0, 0, -1), moves.spin(q[0], (1, .3, .2))), 1); frames.append(((0, 1 + .02 * n, .03 * n), q))
        was, now = ([moves.seen_from(shin, places[wrist], turns, places) for turns, places in self.poses(f)] for f in (frames, self.again(frames)))
        self.assertLess(max(math.dist(a, b) for a, b in zip(was, now)), .0012); self.assertLess(max(math.dist(a, b) for a, b in zip(now, now[1:])), .001)

    def test_the_app_finds_the_same_in_a_file(self): # FigureTest.kt reads these two as well
        for ours, theirs in zip(made_up.told(MADE_UP.read_bytes()).splitlines(), made_up.READ.read_text().splitlines(), strict=True):
            for a, b in zip(ours.split(), theirs.split(), strict=True): self.assertAlmostEqual(float(a), float(b), 5)

    def test_what_is_cut_short_or_damaged_or_older_is_refused(self):
        data = MADE_UP.read_bytes(); self.assertEqual(len(moves.unpacked(data)[0]), 55)
        for bad in b'', data[:3], data[:12], data[:-1], data[:500] + bytes([data[500] ^ 1]) + data[501:], b'MOVE' + data[4:]:
            with self.assertRaises(ValueError): moves.unpacked(bad)


if __name__ == '__main__':
    unittest.main()
