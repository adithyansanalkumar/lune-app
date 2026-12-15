"""Build Lune's bundled RER network (rer_network.json) from an Île-de-France Mobilités GTFS feed.

Usage: python build_network.py <gtfs.zip|gtfs_dir> <underground_stations.txt> <out.json>

Output schema matches lune.core.network.NetworkFile:
  {version, generated, stations: [{id, name, pos: {lat, lon}, underground}],
   branches: [{id, line, stationIds, runSeconds}]}

Only the standard library is used so the script runs anywhere.
"""

from __future__ import annotations

import csv
import datetime as dt
import io
import json
import math
import statistics
import sys
import unicodedata
import zipfile
from collections import defaultdict
from pathlib import Path

RER_LINES = {"A", "B", "C", "D", "E"}
RAIL_ROUTE_TYPES = {"1", "2"}


class Feed:
    """Reads GTFS text files from a zip archive or a directory."""

    def __init__(self, source: Path):
        self.source = source
        self.zip = zipfile.ZipFile(source) if source.is_file() else None

    def rows(self, name: str):
        if self.zip is not None:
            member = next((n for n in self.zip.namelist() if n.rsplit("/", 1)[-1] == name), None)
            if member is None:
                return iter(())
            handle = io.TextIOWrapper(self.zip.open(member), encoding="utf-8-sig", newline="")
        else:
            path = self.source / name
            if not path.exists():
                return iter(())
            handle = open(path, encoding="utf-8-sig", newline="")
        return csv.DictReader(handle)


def fold(text: str) -> str:
    decomposed = unicodedata.normalize("NFD", text)
    return "".join(c for c in decomposed if not unicodedata.combining(c)).lower().strip()


def parse_time(value: str) -> int:
    h, m, s = (int(x) for x in value.strip().split(":"))
    return h * 3600 + m * 60 + s


def haversine(a: tuple[float, float], b: tuple[float, float]) -> float:
    lat1, lon1, lat2, lon2 = map(math.radians, (a[0], a[1], b[0], b[1]))
    h = math.sin((lat2 - lat1) / 2) ** 2 + math.cos(lat1) * math.cos(lat2) * math.sin((lon2 - lon1) / 2) ** 2
    return 2 * 6_371_000 * math.asin(min(1.0, math.sqrt(h)))


def is_subsequence(short: list[str], long: list[str]) -> bool:
    it = iter(long)
    return all(any(x == y for y in it) for x in short)


def load_underground(path: Path) -> set[str]:
    names = set()
    for line in path.read_text(encoding="utf-8").splitlines():
        line = line.strip()
        if line and not line.startswith("#"):
            names.add(fold(line))
    return names


def build(feed: Feed, underground: set[str]) -> dict:
    routes = {}
    for r in feed.rows("routes.txt"):
        if r.get("route_short_name", "").strip() in RER_LINES and r.get("route_type", "").strip() in RAIL_ROUTE_TYPES:
            routes[r["route_id"]] = r["route_short_name"].strip()

    trips = {}
    for t in feed.rows("trips.txt"):
        if t["route_id"] in routes:
            trips[t["trip_id"]] = (routes[t["route_id"]], t.get("direction_id", "0").strip() or "0")

    stops = {}
    for s in feed.rows("stops.txt"):
        stops[s["stop_id"]] = s

    def parent_of(stop_id: str) -> str:
        s = stops.get(stop_id)
        if s is None:
            return stop_id
        return (s.get("parent_station") or "").strip() or stop_id

    calls: dict[str, list[tuple[int, str, int, int]]] = defaultdict(list)
    for st in feed.rows("stop_times.txt"):
        tid = st["trip_id"]
        if tid not in trips:
            continue
        calls[tid].append(
            (int(st["stop_sequence"]), parent_of(st["stop_id"]), parse_time(st["arrival_time"]), parse_time(st["departure_time"]))
        )

    # Ordered station sequence per trip (collapse repeated consecutive parents).
    trip_seq: dict[str, list[tuple[str, int, int]]] = {}
    for tid, rows in calls.items():
        rows.sort()
        seq: list[tuple[str, int, int]] = []
        for _, parent, arr, dep in rows:
            if seq and seq[-1][0] == parent:
                seq[-1] = (parent, seq[-1][1], dep)
            else:
                seq.append((parent, arr, dep))
        if len(seq) >= 2:
            trip_seq[tid] = seq

    # Run times between consecutive stations, from every trip.
    pair_times: dict[tuple[str, str], list[int]] = defaultdict(list)
    for seq in trip_seq.values():
        for (a, _, dep_a), (b, arr_b, _) in zip(seq, seq[1:]):
            pair_times[(a, b)].append(arr_b - dep_a)

    def pos(station_id: str) -> tuple[float, float]:
        s = stops[station_id]
        return float(s["stop_lat"]), float(s["stop_lon"])

    def interpolated(a: str, b: str) -> int:
        """For a pair never served consecutively, share a trip's a->b time by straight-line distance."""
        for seq in trip_seq.values():
            ids = [x[0] for x in seq]
            if a in ids and b in ids and ids.index(a) < ids.index(b):
                i, j = ids.index(a), ids.index(b)
                total = seq[j][1] - seq[i][2]
                path = sum(haversine(pos(ids[k]), pos(ids[k + 1])) for k in range(i, j))
                return round(total * haversine(pos(a), pos(b)) / path) if path else total
        return 0

    # Distinct patterns per line+direction, dropping those contained in another (express services).
    patterns: dict[tuple[str, str], list[list[str]]] = defaultdict(list)
    for tid, seq in trip_seq.items():
        ids = [x[0] for x in seq]
        key = trips[tid]
        if ids not in patterns[key]:
            patterns[key].append(ids)

    branches = []
    used: set[str] = set()
    for (line, direction) in sorted(patterns):
        pats = patterns[(line, direction)]
        keep = [p for p in pats if not any(len(o) > len(p) and is_subsequence(p, o) for o in pats)]
        keep.sort(key=lambda p: (-len(p), p))
        for n, ids in enumerate(keep, start=1):
            runs = []
            for a, b in zip(ids, ids[1:]):
                times = pair_times.get((a, b))
                runs.append(round(statistics.median(times)) if times else interpolated(a, b))
            branches.append({"id": f"{line}-{direction}-{n}", "line": line, "stationIds": ids, "runSeconds": runs})
            used.update(ids)

    stations = []
    for sid in sorted(used):
        s = stops[sid]
        name = s["stop_name"].strip()
        stations.append(
            {
                "id": sid,
                "name": name,
                "pos": {"lat": float(s["stop_lat"]), "lon": float(s["stop_lon"])},
                "underground": fold(name) in underground,
            }
        )

    generated = dt.date.today().isoformat()
    for info in feed.rows("feed_info.txt"):
        raw = (info.get("feed_start_date") or info.get("feed_version") or "").strip()
        if len(raw) == 8 and raw.isdigit():
            generated = f"{raw[:4]}-{raw[4:6]}-{raw[6:]}"
        break

    return {"version": 1, "generated": generated, "stations": stations, "branches": branches}


def main(argv: list[str]) -> int:
    if len(argv) != 3:
        print(__doc__, file=sys.stderr)
        return 2
    source, underground_file, out = (Path(a) for a in argv)
    data = build(Feed(source), load_underground(underground_file))
    out.parent.mkdir(parents=True, exist_ok=True)
    out.write_text(json.dumps(data, ensure_ascii=False, separators=(",", ":")), encoding="utf-8")
    print(f"{len(data['stations'])} stations, {len(data['branches'])} branches -> {out}")
    return 0


if __name__ == "__main__":
    sys.exit(main(sys.argv[1:]))
