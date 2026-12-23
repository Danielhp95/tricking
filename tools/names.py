"""How the tools read a trick's name."""
import re
import tomllib
import unicodedata
from pathlib import Path

ROOT = Path(__file__).resolve().parent.parent


def words(text):
    """"B-Twist 540Gyro" -> ["b", "twist", "540", "gyro"]"""
    text = unicodedata.normalize('NFKD', text)
    text = ''.join(c for c in text if not unicodedata.combining(c)).lower()
    return re.findall(r'[a-z]+|[0-9]+', text.replace("'", '').replace('’', ''))


def spell_out(ws, nicknames):
    """Replace nicknames by what they stand for, the longest first."""
    longest = max((len(k.split()) for k in nicknames), default=0)
    out, i = [], 0
    while i < len(ws):
        for n in range(min(longest, len(ws) - i), 0, -1):
            full = nicknames.get(' '.join(ws[i:i + n]))
            if full:
                out += full.split()
                i += n
                break
        else:
            out.append(ws[i])
            i += 1
    return out


def nicknames():
    return tomllib.loads((ROOT / 'content/nicknames.toml').read_text())
