"""Builds spec/wordlists/adult-sites.bin from three public block lists (hosts files), given as arguments.

A site is kept when at least two lists have it, and is not in EXCEPT. Each is stored as the first five bytes of
its SHA-256, sorted, so the repository holds no readable list of such sites. See docs/third-party.md.
"""
import collections
import hashlib
import sys

# A magazine that the lists count in, but whose pages are not pornographic.
EXCEPT = {"playboy.com"}
# Sex toy makers and shops. A sex toy page is High, and many show only product names, so the site says it.
SHOPS = {
    "adameve.com",
    "adamandeve.com",
    "babeland.com",
    "bellesa.co",
    "funfactory.com",
    "goodvibes.com",
    "lelo.com",
    "lovehoney.com",
    "pinkcherry.com",
    "satisfyer.com",
    "tenga.co",
    "we-vibe.com",
    "womanizer.com",
}

votes = collections.Counter()
for path in sys.argv[1:4]:
    sites = set()
    for line in open(path, encoding="utf8", errors="ignore"):
        parts = line.split("#")[0].split()
        if len(parts) >= 2 and parts[0] in ("0.0.0.0", "127.0.0.1"):
            sites.add(parts[1].lower().removeprefix("www."))
    votes.update(sites)
kept = {site for site, count in votes.items() if count >= 2 and "." in site} - EXCEPT | SHOPS
hashes = sorted({hashlib.sha256(site.encode()).digest()[:5] for site in kept})
open(sys.argv[4], "wb").write(b"".join(hashes))
print(len(hashes), "sites")
