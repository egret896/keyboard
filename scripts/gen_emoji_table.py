#!/usr/bin/env python3
"""Turns Mozc's emoji_data.tsv into the keyboard's own emoji table (assets/emoji_readings.tsv).

    python3 gen_emoji_table.py emoji_data.tsv  >  emoji_readings.tsv

Mozc's own emoji candidates only show up when the typed reading matches a reading in this file
exactly, so てんし finds 👼 but not 😇 (whose readings are てんしのわ, えがお …). The keyboard looks the
same table up itself, with prefix matching, and also by the words of the converted candidates
(天使 → 👼). One line per emoji:   emoji <TAB> readings (space separated) <TAB> keywords

The input is the file at the Mozc commit scripts/build_mozc.sh pins:
  https://raw.githubusercontent.com/google/mozc/<commit>/src/data/emoji/emoji_data.tsv
(Mozc is BSD-3-Clause; the emoji names come from Unicode CLDR.)
"""

import sys


def main():
    out = sys.stdout
    seen = set()
    for line in open(sys.argv[1], encoding="utf-8"):
        if line.startswith("#") or not line.strip():
            continue
        cols = line.rstrip("\n").split("\t")
        if len(cols) < 7:
            continue
        emoji, readings, keywords = cols[1], cols[2], cols[5]
        # Emoji with no Japanese reading (flags, keycaps) cannot be reached by typing kana.
        if not emoji or not readings.strip() or emoji in seen:
            continue
        seen.add(emoji)
        # Mozc marks a few readings with a leading # (symbols that are not words); drop that.
        readings = " ".join(r for r in readings.split() if r != "#")
        keywords = " ".join(k for k in keywords.split() if k != "#")
        out.write(f"{emoji}\t{readings}\t{keywords}\n")


if __name__ == "__main__":
    main()
