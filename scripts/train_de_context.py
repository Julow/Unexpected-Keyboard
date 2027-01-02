#!/usr/bin/env python3
"""Rebuild res/raw/de_context.txt offline with Python 3.

Run scripts/train_de_context.py PATH_TO_SENTENCE_COLLECTOR from the repo root.
The German Common Voice Sentence Collector data (CC0) is available at
https://raw.githubusercontent.com/common-voice/common-voice/3acf94e65c97ea1409a070ade72f379e7caea7da/server/data/de/sentence-collector.txt
The additional short conversations in de-phrases.txt cover everyday input
and software vocabulary. No input from keyboard users is collected.
"""
import hashlib
import re
import sys
from collections import Counter, defaultdict
from pathlib import Path

SOURCE_SHA256 = "de6bd33fc5742350690fa4be6197aafd9be2c6c9fe4b70b8c5c8670971acc117"


def train(counts, sentences, weight):
    for line in sentences:
        history = []
        for token in re.findall(r"[a-zA-ZäöüÄÖÜßẞ]+|[^\s]", line):
            if not token.isalpha() or len(token) > 32:
                history.clear()
                continue
            counts[""][token] += weight
            for n in range(1, min(2, len(history)) + 1):
                counts[" ".join(history[-n:])][token] += weight
            history.append(token.lower())


def main(source):
    data = source.read_bytes()
    if hashlib.sha256(data).hexdigest() != SOURCE_SHA256:
        sys.exit("Expected the pinned German Sentence Collector file")
    counts = defaultdict(Counter)
    train(counts, data.decode("utf-8").splitlines(), 1)
    examples = Path(__file__).with_name("de-phrases.txt")
    train(counts, examples.read_text(encoding="utf-8").splitlines(), 4)
    # Back off to common words with the typed spelling. Count sentence-initial
    # occurrences only if the lowercase spelling is independently attested.
    words = counts.pop("")
    for word, frequency in words.items():
        if len(word) >= 3 and word.islower() and frequency >= 3:
            total = frequency + words[word.capitalize()]
            if total >= 10:
                counts["#" + word[:3]][word] = total
    # Store only the rank order of likely continuations for each history.
    # The keyboard backs off to one word if a longer history misses.
    with open("res/raw/de_context.txt", "w", encoding="utf-8", newline="\n") as out:
        for key in sorted(counts):
            words = [w for w, count in counts[key].most_common(16) if count >= 3]
            if words:
                print(key, " ".join(words), sep="\t", file=out)


if __name__ == "__main__":
    main(Path(sys.argv[1]))
