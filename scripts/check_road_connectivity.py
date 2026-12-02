"""Structural road connectivity audit; not a journey or service validation."""
import argparse
import math
from pathlib import Path

p = argparse.ArgumentParser()
p.add_argument("--lat", type=float, default=14.6286)
p.add_argument("--lon", type=float, default=121.039)
p.add_argument("--exit-radius", type=float, default=1800)
p.add_argument("--transfer-radius", type=float, default=350)
args = p.parse_args()
asset = Path(__file__).resolve().parents[1] / "app/src/main/assets/routing_network.tsv"
nodes, edges = {}, []
for line in asset.read_text(encoding="utf-8").splitlines():
    row = line.split("\t")
    if row[0] == "NODE":
        assert row[1] not in nodes, row[1]
        nodes[row[1]] = (float(row[3]), float(row[4]))
    elif row[0] == "EDGE" and row[8:10] == ["true", "true"]:
        edges.append((row[1], row[2]))

def distance(a, b):
    return math.hypot((a[0]-b[0])*111195, (a[1]-b[1])*107600)

assert all(a in nodes and b in nodes for a,b in edges)
starts = {a for a,b in edges}
arrivals = [(a,b) for a,b in edges if distance(nodes[b], (args.lat,args.lon)) <= args.exit_radius]
direct = {a for a,b in arrivals}
transfer_boards = {a for a,b in arrivals}
reachable = direct | {a for a,b in edges if any(distance(nodes[b], nodes[c]) <= args.transfer_radius for c in transfer_boards)}
print(f"Nodes: {len(nodes)}; enabled edges: {len(edges)}; boarding nodes: {len(starts)}")
print(f"Direct: {len(direct)}; one transfer only: {len(reachable-direct)}; disconnected: {len(starts-reachable)}")
print("Disconnected node IDs:", ", ".join(sorted(starts-reachable)))
