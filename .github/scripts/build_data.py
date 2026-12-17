#!/usr/bin/env python3
"""Bygger nattens data till TV-appen (se data.yml): IMDb-betyg i appens binära format och TMDB-svar för Upptäck.

Samma format och samma filnamn som appen själv använder (Meta.kt: Imdb.build, Discover.kt: fetch/fetchPath),
så att TV:n bara behöver ladda ner och packa upp.
"""
import gzip, json, os, struct, sys, time, urllib.parse, urllib.request

OUT = sys.argv[1] if len(sys.argv) > 1 else "out"
os.makedirs(OUT, exist_ok=True)
UA = {"User-Agent": "AIPTV-data/1.0 (GitHub Actions)"}


def get(url, headers=None):
    req = urllib.request.Request(url, headers={**UA, **(headers or {})})
    for attempt in range(4):
        try:
            with urllib.request.urlopen(req, timeout=60) as r:
                return r.read()
        except Exception as e:
            if attempt == 3:
                raise
            print(f"  försöker igen ({e})")
            time.sleep(3 * (attempt + 1))


def imdb():
    raw = gzip.decompress(get("https://datasets.imdbws.com/title.ratings.tsv.gz")).decode("utf-8")
    vals = []
    for line in raw.splitlines():
        if not line.startswith("tt"):
            continue
        p = line.split("\t")
        if len(p) < 3:
            continue
        try:
            votes = int(p[2].strip()); tid = int(p[0][2:]); r = int(round(float(p[1]) * 10))
        except ValueError:
            continue
        if votes < 50:
            continue
        vals.append((tid << 32) | (r << 22) | min(votes, 4_194_303))
    vals.sort()
    data = struct.pack(">i", len(vals)) + struct.pack(f">{len(vals)}q", *vals)
    with gzip.open(os.path.join(OUT, "imdb_ratings.bin.gz"), "wb", compresslevel=9) as f:
        f.write(data)
    print(f"IMDb: {len(vals)} titlar")


PROVIDERS = ["8", "337", "1899|384", "76", "119|9"]   # samma som Discover.providers


def tmdb():
    key = os.environ.get("TMDB_KEY", "").strip()
    if not key:
        print("Ingen TMDB_KEY – hoppar över TMDB")
        return

    def call(path, extra):
        if len(key) > 40:
            url, h = f"https://api.themoviedb.org/3{path}?language=sv-SE{extra}", {"Authorization": f"Bearer {key}"}
        else:
            url, h = f"https://api.themoviedb.org/3{path}?api_key={key}&language=sv-SE{extra}", {}
        return json.loads(get(url, h))

    pages = {}
    for page in range(1, 13):
        pages[f"top_{page}"] = call("/movie/top_rated", f"&page={page}")
    for page in range(1, 5):
        pages[f"trend_{page}"] = call("/trending/all/week", f"&page={page}")
    for ids in PROVIDERS:
        for kind in ("movie", "tv"):
            for page in range(1, 4):
                extra = (f"&watch_region=SE&with_watch_providers={urllib.parse.quote(ids, safe='')}"
                         f"&sort_by=popularity.desc&page={page}&include_adult=false")
                pages[f"{kind}_{ids.replace('|', '_')}_{page}"] = call(f"/discover/{kind}", extra)
    with open(os.path.join(OUT, "tmdb.json"), "w", encoding="utf-8") as f:
        json.dump({"generated": int(time.time()), "pages": pages}, f, ensure_ascii=False, separators=(",", ":"))
    print(f"TMDB: {len(pages)} sidor")


if __name__ == "__main__":
    imdb()
    tmdb()
