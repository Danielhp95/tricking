"""Yes-or-no questions and numbers, written in as few bits as they are easy to guess: a range coder whose odds learn from the answers before, as in LZMA.

Bits() writes, Bits(data) reads. Both are asked in the same words, so one function can describe a format for both ways: when it reads, the answers it is given count for nothing.
"""
from collections import defaultdict

FAST = [131072 // (2 * n + 3) for n in range(128)] # how much an answer moves the odds, of 65536, after so many before it


class Bits:
    def __init__(self, data=None):
        self.odds = defaultdict(lambda: [32768, 0]); self.range = (1 << 32) - 1; self.data = data; self.at = 0; self.low = 0
        if data is not None:
            for _ in range(4): self.shift()

    def shift(self): # on by one byte: `low` is the whole of what is written, or the last four bytes read, less what they have been found to say
        self.at += 1
        self.low = self.low << 8 | (0 if self.data is None or self.at > len(self.data) else self.data[self.at - 1])

    def bit(self, about, yes=None):
        """The answer to a question of one kind; without a kind the odds are even."""
        odds = self.odds[about] if about is not None else None
        cut = (self.range >> 16) * (odds[0] if odds else 32768)
        if self.data is not None: yes = self.low < cut
        if yes: self.range = cut
        else: self.low += cut if self.data is None else -cut; self.range -= cut
        while self.range < 1 << 24: self.range <<= 8; self.shift()
        if odds:
            p, n = odds
            odds[:] = p + ((65536 - p) * FAST[n] >> 16) if yes else p - (p * FAST[n] >> 16), min(n + 1, len(FAST) - 1)
        return int(yes)

    def even(self, bits, v=0):
        """A number from 0 on, of so many bits, about which nothing is known."""
        return sum(self.bit(None, v >> i & 1) << i for i in range(bits - 1, -1, -1))

    def number(self, about, v=0):
        """A whole number that is small more often than not. Its size is learnt, and the bit after the first."""
        a = abs(v); size = 0
        while self.bit((about, size), a >> size > 0): size += 1
        if not size: return 0
        a = 1 << size - 1 | (self.bit((about, size, 'half'), a >> size - 2 & 1) << size - 2 | self.even(size - 2, a) if size > 1 else 0)
        return -a if self.bit(None, v < 0) else a

    def done(self):
        """All that was written, without zeros at the end: reading goes on as if they were there."""
        for n in range(32, -1, -1):
            v = self.low + self.range - 1 >> n << n
            if v >= self.low: return v.to_bytes(self.at + 4, 'big').rstrip(b'\0')
