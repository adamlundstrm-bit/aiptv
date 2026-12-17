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

    def call(path, extra, lang="sv-SE"):
        if len(key) > 40:
            url, h = f"https://api.themoviedb.org/3{path}?language={lang}{extra}", {"Authorization": f"Bearer {key}"}
        else:
            url, h = f"https://api.themoviedb.org/3{path}?api_key={key}&language={lang}{extra}", {}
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
    meta(call, pages)


def slim(d):
    """Bara det appen läser (MetaRepo.parse), så att filen blir liten."""
    keep = ["id", "title", "name", "overview", "backdrop_path", "poster_path", "release_date", "first_air_date",
            "runtime", "number_of_seasons", "genres", "created_by", "imdb_id", "vote_average"]
    o = {k: d[k] for k in keep if k in d}
    cr = d.get("credits") or {}
    o["credits"] = {
        "cast": [{"name": c.get("name"), "character": c.get("character"), "profile_path": c.get("profile_path")}
                 for c in (cr.get("cast") or [])[:16]],
        "crew": [{"name": c.get("name"), "job": "Director"} for c in (cr.get("crew") or []) if c.get("job") == "Director"][:1],
    }
    o["external_ids"] = {"imdb_id": (d.get("external_ids") or {}).get("imdb_id")}
    vids = [v for v in ((d.get("videos") or {}).get("results") or []) if v.get("site") == "YouTube" and v.get("type") == "Trailer"]
    o["videos"] = {"results": vids[:1]}
    return o


def meta(call, pages):
    """Filmfakta för varje titel i listorna, med samma nyckel som appen ("movie:123" / "tv:123")."""
    want = set()
    for name, page in pages.items():
        for r in page.get("results") or []:
            kind = "movie" if name.startswith(("top_", "movie_")) else "tv" if name.startswith("tv_") else r.get("media_type")
            if kind in ("movie", "tv") and r.get("id"):
                want.add((kind, int(r["id"])))
    items = {}
    for kind, tid in sorted(want):
        try:
            d = call(f"/{kind}/{tid}", "&append_to_response=credits,external_ids,videos")
            if not (d.get("overview") or "").strip():
                d["overview"] = call(f"/{kind}/{tid}", "", "en-US").get("overview", "")
            items[f"{kind}:{tid}"] = slim(d)
        except Exception as e:
            print(f"  hoppar över {kind}:{tid} ({e})")
        time.sleep(0.03)
    with gzip.open(os.path.join(OUT, "meta.json.gz"), "wt", encoding="utf-8", compresslevel=9) as f:
        json.dump({"generated": int(time.time()), "items": items}, f, ensure_ascii=False, separators=(",", ":"))
    print(f"Filmfakta: {len(items)} titlar")


if __name__ == "__main__":
    imdb()
    tmdb()
