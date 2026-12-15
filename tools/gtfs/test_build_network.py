import json
from pathlib import Path

import build_network

HERE = Path(__file__).parent
FIXTURE = HERE / "fixtures" / "mini_gtfs"


def run(tmp_path, underground_lines=("Chatelet-Les Halles",)):
    ug = tmp_path / "ug.txt"
    ug.write_text("# comment\n" + "\n".join(underground_lines) + "\n", encoding="utf-8")
    out = tmp_path / "out.json"
    build_network.main([str(FIXTURE), str(ug), str(out)])
    return json.loads(out.read_text(encoding="utf-8"))


def test_express_pattern_dropped(tmp_path):
    data = run(tmp_path)
    assert len(data["branches"]) == 1
    assert data["branches"][0]["stationIds"] == ["P1", "P2", "P3", "P4", "P5"]


def test_run_seconds_median(tmp_path):
    data = run(tmp_path)
    # P1->P2: 120 s and 140 s -> median 130
    assert data["branches"][0]["runSeconds"][0] == 130


def test_parent_station_used(tmp_path):
    data = run(tmp_path)
    ids = {s["id"] for s in data["stations"]}
    assert ids == {"P1", "P2", "P3", "P4", "P5"}
    p1 = next(s for s in data["stations"] if s["id"] == "P1")
    assert p1["pos"] == {"lat": 48.85, "lon": 2.30}


def test_bus_route_ignored(tmp_path):
    data = run(tmp_path)
    assert all(b["line"] == "A" for b in data["branches"])
    assert "BUS1" not in {s["id"] for s in data["stations"]}


def test_underground_flag_accent_insensitive(tmp_path):
    data = run(tmp_path)
    flags = {s["id"]: s["underground"] for s in data["stations"]}
    assert flags["P3"] is True
    assert flags["P1"] is False


def test_output_schema(tmp_path):
    data = run(tmp_path)
    assert set(data) == {"version", "generated", "stations", "branches"}
    assert data["version"] == 1
    for b in data["branches"]:
        assert len(b["runSeconds"]) == len(b["stationIds"]) - 1
        assert b["id"] == "A-0-1"
