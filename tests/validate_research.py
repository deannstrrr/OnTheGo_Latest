"""Check the retained historical feed subset without enabling it in the app."""
import csv
from collections import defaultdict
from pathlib import Path

research = Path(__file__).resolve().parents[1] / "data-research"
with (research / "qc_historical_route_inventory.txt").open(encoding="utf-8") as source:
    next(source)
    next(source)
    inventory = list(csv.DictReader(source))
assert len(inventory) == len({row["route_id"] for row in inventory}) == 615

with (research / "qc_directional_stops.csv").open(encoding="utf-8", newline="") as source:
    stops = list(csv.DictReader(source))
assert len(stops) == len({row["stop_id"] for row in stops})
for row in stops:
    assert row["stop_name"].strip()
    assert -90 <= float(row["stop_lat"]) <= 90
    assert -180 <= float(row["stop_lon"]) <= 180

stop_ids = {row["stop_id"] for row in stops}
sequences = defaultdict(list)
with (research / "qc_directional_stop_times.csv").open(encoding="utf-8", newline="") as source:
    for row in csv.DictReader(source):
        assert row["stop_id"] in stop_ids
        sequences[row["trip_id"]].append(int(row["stop_sequence"]))
assert len(sequences) == 7
for sequence in sequences.values():
    assert len(sequence) >= 2 and sequence == sorted(set(sequence))
print(f"Validated {len(inventory)} directional records, {len(sequences)} trips and {len(stops)} stop records.")
