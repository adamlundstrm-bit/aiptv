#!/usr/bin/env python3
"""
Dartdata till appens Dart-flik: turneringskalendern och spelschemat med resultat för den turnering som pågår.

Källa: engelska Wikipedia (fri licens, CC BY-SA 4.0). Sidan "<år> in darts" ger årets stora turneringar, och
turneringens egen sida (t.ex. "2027 PDC World Darts Championship") ger alla matcher med tid, pass och resultat.
Skriver darts.json till utmappen. Om ingenting gick att läsa avslutas skriptet med fel, så att förra filen ligger kvar.

Kör:  python3 build_darts.py out            (hämtar från Wikipedia)
      python3 build_darts.py --selftest     (läser testdata/ i stället, utan nät)
"""
import datetime as dt
import json
import os
import re
import sys
import time
import urllib.error
import urllib.parse
import urllib.request

UA = {"User-Agent": "AIPTV-data/1.0 (GitHub Actions)"}
HERE = os.path.dirname(os.path.abspath(__file__))

MONTHS = {m: i for i, m in enumerate(
    ["January", "February", "March", "April", "May", "June", "July", "August",
     "September", "October", "November", "December"], 1)}
TZ = {"GMT": 0, "UTC": 0, "WET": 0, "BST": 1, "CET": 1, "WEST": 1, "CEST": 2, "EET": 2, "EEST": 3, "AST": 3, "GST": 4}

COUNTRIES = {
    "England": "England", "Scotland": "Skottland", "Wales": "Wales", "Northern Ireland": "Nordirland",
    "Ireland": "Irland", "Germany": "Tyskland", "Netherlands": "Nederländerna", "Belgium": "Belgien",
    "Austria": "Österrike", "Sweden": "Sverige", "Denmark": "Danmark", "France": "Frankrike", "Poland": "Polen",
    "USA": "USA", "United States": "USA", "Australia": "Australien", "New Zealand": "Nya Zeeland",
    "Bahrain": "Bahrain", "UAE": "Förenade Arabemiraten", "Spain": "Spanien", "Czech Republic": "Tjeckien",
    "Hungary": "Ungern", "Japan": "Japan", "Canada": "Kanada", "Finland": "Finland", "Norway": "Norge",
}


def raw(title):
    """Wikipedia-sidans wikitext, eller None om sidan inte finns."""
    url = "https://en.wikipedia.org/w/index.php?" + urllib.parse.urlencode({"title": title, "action": "raw"})
    for attempt in range(3):
        try:
            with urllib.request.urlopen(urllib.request.Request(url, headers=UA), timeout=60) as r:
                return r.read().decode("utf-8")
        except urllib.error.HTTPError as e:
            if e.code == 404:
                return None
            err = e
        except Exception as e:  # nätfel: försök igen
            err = e
        time.sleep(3 * (attempt + 1))
    print(f"Kunde inte hämta {title}: {err}", file=sys.stderr)
    return None


# ---------- wikitext till vanlig text ----------
REF = re.compile(r"<ref[^>/]*/>|<ref[^>]*>.*?</ref>", re.S)
LINK = re.compile(r"\[\[(?:[^\]|]*\|)?([^\]]*)\]\]")
TEMPLATE = re.compile(r"\{\{[^{}]*\}\}")


def plain(s):
    s = REF.sub("", s)
    s = LINK.sub(r"\1", s)
    for _ in range(3):
        s = TEMPLATE.sub("", s)
    s = re.sub(r"<[^>]+>", "", s).replace("&nbsp;", " ").replace("'''", "").replace("''", "")
    return re.sub(r"\s+", " ", s).strip()


# ---------- kalendern ----------
DATE_RANGE = re.compile(
    r"^(?P<m1>[A-Z][a-z]+) (?P<d1>\d{1,2})(?:, (?P<y1>\d{4}))?"
    r"(?:\s*[-–]\s*(?:(?P<m2>[A-Z][a-z]+) )?(?P<d2>\d{1,2})(?:, (?P<y2>\d{4}))?)?$")
EVENT = re.compile(r"^\*\s*(?P<dates>[^:]+?):\s*\[\[(?P<page>[^\]|]+)\|(?P<name>[^\]]+)\]\](?P<rest>.*)$")


def parse_dates(text, year):
    m = DATE_RANGE.match(text.strip())
    if not m or m["m1"] not in MONTHS or (m["m2"] and m["m2"] not in MONTHS):
        return None
    m1, d1 = MONTHS[m["m1"]], int(m["d1"])
    m2 = MONTHS[m["m2"]] if m["m2"] else m1
    d2 = int(m["d2"]) if m["d2"] else d1
    y2 = int(m["y2"]) if m["y2"] else year
    y1 = int(m["y1"]) if m["y1"] else (y2 - 1 if m2 < m1 else y2)
    try:
        return dt.date(y1, m1, d1), dt.date(y2, m2, d2)
    except ValueError:
        return None


def calendar(text, year):
    """De stora turneringarna ur sidan "<år> in darts": PDC:s stora turneringar, World Series och WDF:s stora."""
    out = []
    tour, section = "PDC", None
    for line in text.splitlines():
        h = re.match(r"^(=+)\s*(.*?)\s*\1\s*$", line)
        if h:
            title = plain(h.group(2))
            if len(h.group(1)) == 2:
                tour = "WDF" if "World Darts Federation" in title else "PDC" if "Professional Darts" in title else None
                section = None
            elif "Major events" in title:
                section = "major"
            elif "World Series" in title:
                section = "worldseries"
            else:
                section = None
            continue
        if not tour or not section:
            continue
        m = EVENT.match(REF.sub("", line).strip())
        if not m:
            continue
        dates = parse_dates(m["dates"], year)
        if not dates:
            continue
        rest = m["rest"]
        flag = re.search(r"\{\{\s*[Ff]lag ?icon\|([^}|]+)", rest)
        country = flag.group(1).strip() if flag else ""
        place = plain(re.sub(r"^\s*in\s+", "", TEMPLATE.sub("", rest)))
        out.append({
            "name": plain(m["name"]), "page": m["page"].strip(), "tour": tour, "kind": section,
            "start": dates[0].isoformat(), "end": dates[1].isoformat(),
            "place": place, "country": COUNTRIES.get(country, country),
        })
    return out


# ---------- spelschemat ----------
DAY = re.compile(r"\|title=\s*(?:[A-Za-z]+day,\s*)?(\d{1,2}) ([A-Z][a-z]+) (\d{4})\s*\}\}(.*?)\{\{hidden end\}\}", re.S)
CAPTION = re.compile(r"\|\+\s*'*\s*(?P<session>[A-Za-z]+) session \((?P<h>\d{1,2})[:.](?P<m>\d{2})\s*(?:\[\[[^\]|]*\|)?(?P<tz>[A-Z]{2,4})")
ROUND = re.compile(r'^\s*(?:rowspan="?\d+"?\s*\|)?\s*(\d|QF|SF|F)\s*$')
SCORE = re.compile(r"\{\{\s*dart score\s*\|\s*(\d+)\s*\|\s*(\d+)\s*\}\}")
AVG = re.compile(r"(\d{2,3}\.\d{1,2})\s*$")
FLAGATHLETE = re.compile(r"\{\{flagathlete\|\s*(?:\[\[(?:[^\]|]*\|)?([^\]]+)\]\]|([^|}]+))\s*\|\s*([A-Z]{3})")
BRACKET_SEED = re.compile(r"\|\s*RD1-seed(\d+)\s*=\s*([^\n|]*)")
BRACKET_TEAM = re.compile(r"\|\s*RD1-team(\d+)\s*=\s*\{\{PDCFlag\|([^|}]+)")


def player(cell, countries, seeds):
    cell = re.sub(r'^\s*style="[^"]*"\s*\|', "", cell)
    won = "'''" in cell
    text = plain(cell)
    avg = None
    a = AVG.search(text)
    if a:
        avg, text = a.group(1), text[:a.start()].strip()
    return {"name": text, "country": countries.get(text, ""), "seed": seeds.get(text), "avg": avg}, won


def schedule(text):
    countries = {}
    for m in FLAGATHLETE.finditer(text):
        countries[(m.group(1) or m.group(2)).strip()] = m.group(3)
    seed_no = {n: v.strip() for n, v in BRACKET_SEED.findall(text)}
    seeds = {}
    for n, name in BRACKET_TEAM.findall(text):
        s = seed_no.get(n, "")
        if s.isdigit():
            seeds[name.strip()] = int(s)

    matches = []
    for d, mon, y, body in DAY.findall(text):
        if mon not in MONTHS:
            continue
        day = dt.date(int(y), MONTHS[mon], int(d))
        for tbl in body.split("\n{|")[1:]:
            cap = CAPTION.search(tbl)
            if not cap:
                continue
            start = dt.datetime(day.year, day.month, day.day, int(cap["h"]), int(cap["m"]), tzinfo=dt.timezone.utc) \
                - dt.timedelta(hours=TZ.get(cap["tz"], 0))
            rnd = ""
            for row in tbl.split("\n|-")[1:]:
                # Första raden är resten av "|-" (kan ha t.ex. style="…"); cellerna står på nästa rad som börjar med "|".
                line = next((ln for ln in row.split("\n")[1:] if ln.startswith("|") and not ln.startswith(("|}", "|+", "|-"))), "")
                if not line:
                    continue
                cells = line[1:].split("||")
                no = re.sub(r"\D", "", cells[0])
                if not no:
                    continue
                i = 1
                r = ROUND.match(cells[1]) if len(cells) > 1 else None
                if r:
                    rnd, i = r.group(1), 2
                if len(cells) < i + 3:
                    continue
                p1, w1 = player(cells[i], countries, seeds)
                p2, w2 = player(cells[i + 2], countries, seeds)
                sc = SCORE.search(cells[i + 1])
                s1, s2 = (int(sc.group(1)), int(sc.group(2))) if sc else (None, None)
                sets = [[int(a), int(b)] for c in cells[i + 3:] for a, b in SCORE.findall(c)]
                winner = 1 if w1 and not w2 else 2 if w2 and not w1 else 0
                matches.append({
                    "no": int(no), "round": rnd, "session": cap["session"].lower(),
                    "start": int(start.timestamp()), "p1": p1, "p2": p2,
                    "s1": s1, "s2": s2, "winner": winner, "sets": sets,
                })
    matches.sort(key=lambda m: (m["start"], m["no"]))
    return matches


# ---------- allt ihop ----------
def build(today, fetch):
    events, seen = [], set()
    for year in (today.year, today.year + 1):
        text = fetch(f"{year} in darts")
        if not text:
            continue
        for e in calendar(text, year):
            if e["page"] not in seen:
                seen.add(e["page"])
                events.append(e)
    events.sort(key=lambda e: e["start"])

    tournaments = []
    for e in events:
        start, end = dt.date.fromisoformat(e["start"]), dt.date.fromisoformat(e["end"])
        # Pågående turneringar (och de som börjar inom tre dagar eller slutade igår) får sitt spelschema.
        if not (start - dt.timedelta(days=3) <= today <= end + dt.timedelta(days=1)):
            continue
        text = fetch(e["page"])
        if not text:
            continue
        m = schedule(text)
        if m:
            tournaments.append({"name": e["name"], "page": e["page"], "start": e["start"], "end": e["end"], "matches": m})
    return {"generated": int(time.time()), "source": "Wikipedia (CC BY-SA 4.0)", "events": events, "tournaments": tournaments}


def selftest():
    def fetch(title):
        f = {"2027 in darts": "darts_calendar.txt", "2027 PDC World Darts Championship": "darts_wc.txt"}.get(title)
        return open(os.path.join(HERE, "testdata", f), encoding="utf-8").read() if f else None

    d = build(dt.date(2026, 12, 17), fetch)
    ev = {e["name"]: e for e in d["events"]}
    assert ev["PDC World Darts Championship"]["start"] == "2026-12-11", ev["PDC World Darts Championship"]
    assert ev["PDC World Darts Championship"]["end"] == "2027-01-03"
    assert ev["World Grand Prix"]["start"] == "2027-09-27" and ev["World Grand Prix"]["end"] == "2027-10-03"
    assert ev["Swedish Darts Masters"]["country"] == "Sverige" and ev["Swedish Darts Masters"]["place"] == "Gothenburg"
    assert ev["Swedish Darts Masters"]["kind"] == "worldseries"
    assert ev["Premier League Darts"]["place"] == "" and ev["Premier League Darts"]["end"] == "2027-05-27"
    assert "Premier League - Night 1" not in ev, "Premier League-kvällar ska inte med"
    assert ev["World Masters"]["tour"] in ("PDC", "WDF")
    assert sum(1 for e in d["events"] if e["tour"] == "WDF") == 1, "WDF-VM utan datum ska hoppas över"

    assert len(d["tournaments"]) == 1
    m = {x["no"]: x for x in d["tournaments"][0]["matches"]}
    assert len(m) == 11, sorted(m)
    a = m[32]
    assert a["p1"]["name"] == "Damon Heta" and a["p2"]["name"] == "Anton Östlund" and a["p2"]["country"] == "SWE"
    assert (a["s1"], a["s2"], a["winner"]) == (3, 2, 1) and a["p1"]["avg"] == "92.09" and a["sets"][-1] == [4, 2]
    assert a["start"] == int(dt.datetime(2026, 12, 15, 19, 0, tzinfo=dt.timezone.utc).timestamp())
    assert m[42]["winner"] == 2 and m[42]["p2"]["name"] == "Darius Labanauskas" and m[42]["round"] == "1"
    assert m[41]["session"] == "afternoon" and m[41]["sets"] == [[3, 1], [3, 0], [3, 0]]
    b = m[46]
    assert b["p1"]["name"] == "Jermaine Wattimena" and b["p1"]["seed"] == 20 and b["p2"]["name"] == "Jesús Sálate"
    assert b["winner"] == 0 and b["s1"] is None and b["p2"]["seed"] is None and b["p2"]["country"] == "ESP"
    assert m[47]["p2"]["name"] == "Raymond Smith" and m[47]["p1"]["seed"] == 3
    assert m[65]["p1"]["name"] == "" and m[65]["round"] == "2" and m[66]["round"] == "2"
    assert m[112]["round"] == "3" and m[113]["round"] == "4"
    assert m[123]["round"] == "QF" and m[127]["round"] == "F"
    assert m[127]["start"] == int(dt.datetime(2027, 1, 3, 20, 0, tzinfo=dt.timezone.utc).timestamp())
    json.dumps(d, ensure_ascii=False)
    print("selftest ok:", len(d["events"]), "turneringar,", len(m), "matcher")


def main():
    if "--selftest" in sys.argv:
        selftest()
        return
    out = sys.argv[1] if len(sys.argv) > 1 else "out"
    os.makedirs(out, exist_ok=True)
    d = build(dt.datetime.now(dt.timezone.utc).date(), raw)
    if not d["events"]:
        sys.exit("Ingen dartkalender hittades – behåller förra filen.")
    with open(os.path.join(out, "darts.json"), "w", encoding="utf-8") as f:
        json.dump(d, f, ensure_ascii=False, separators=(",", ":"))
    n = sum(len(t["matches"]) for t in d["tournaments"])
    print(f"darts.json: {len(d['events'])} turneringar i kalendern, {len(d['tournaments'])} pågående med {n} matcher")


if __name__ == "__main__":
    main()
