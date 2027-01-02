"""This repo is public: fail if a tracked file holds secrets or private details.

Runs with the other tests (and in scripts/deploy_pi). Add a pattern here whenever
something private turns up, instead of relying on memory.
"""

import hashlib
import re
import subprocess
import unittest
from pathlib import Path

ROOT = Path(__file__).resolve().parent.parent

FORBIDDEN = {
    "Dropbox app key": r"dropboxAppKey\s*=\s*[a-z0-9]{10,}",
    "OAuth / API token": r"(sl\.[A-Za-z0-9_-]{20,}|ya29\.[A-Za-z0-9_-]{20,}|AIza[0-9A-Za-z_-]{30,}|sk-[A-Za-z0-9]{20,})",
    "private key": r"-----BEGIN [A-Z ]*PRIVATE KEY-----",
    "home LAN address": r"\b192\.168\.\d+\.\d+\b",
    "Bluetooth MAC address": r"\b[0-9A-F]{2}(:[0-9A-F]{2}){5}\b",
    "email address": r"[A-Za-z0-9._%+-]+@gmail\.com",
}

# Personal words (places, services, devices) are kept as hashes so this public file
# doesn't spell them out. Add one with:
#   python3 -c "import hashlib;print(hashlib.sha256('some words'.encode()).hexdigest()[:16])"
# (lowercase; one or two words).
PRIVATE_WORD_HASHES = {
    "dcd593ef5d4f0f4d",
    "58b1cdfdac03d7aa",
    "16555071d6bd986c",
    "bba4eb3c5aeceef5",
}


def _private_words(text):
    """Yield (offset, label) for each one- or two-word phrase whose hash is listed."""
    words = [(m.start(), m.group(0).lower()) for m in re.finditer(r"[A-Za-z]+", text)]
    for i, (pos, w) in enumerate(words):
        phrases = [w]
        if i + 1 < len(words):
            phrases.append(w + " " + words[i + 1][1])
        for ph in phrases:
            if hashlib.sha256(ph.encode()).hexdigest()[:16] in PRIVATE_WORD_HASHES:
                yield pos, "personal detail"
# Files that existed before this check and hold a documented, intentional example.
ALLOW = {
    ("code/launcher.py", "home LAN address"),
}


class TestNoPrivateInfo(unittest.TestCase):
    def test_tracked_files(self):
        r = subprocess.run(["git", "ls-files"], cwd=ROOT, stdout=subprocess.PIPE, stderr=subprocess.PIPE,
                           universal_newlines=True)
        if r.returncode != 0:
            self.skipTest("not a git checkout (e.g. the Pi's scratch test copy)")
        files = r.stdout.split()
        problems = []
        for name in files:
            p = ROOT / name
            if p.suffix.lower() in {".png", ".jpg", ".jpeg", ".pdf", ".jar", ".apk", ".webp"} or not p.is_file():
                continue
            try:
                text = p.read_text(encoding="utf-8")
            except (UnicodeDecodeError, OSError):
                continue
            for label, pattern in FORBIDDEN.items():
                if (name, label) in ALLOW:
                    continue
                for m in re.finditer(pattern, text):
                    line = text.count("\n", 0, m.start()) + 1
                    problems.append("%s:%d: %s" % (name, line, label))
            for pos, label in _private_words(text):
                problems.append("%s:%d: %s" % (name, text.count("\n", 0, pos) + 1, label))
        self.assertEqual(problems, [], "private info in a tracked file (this repo is public):\n" + "\n".join(problems))


if __name__ == "__main__":
    unittest.main()
