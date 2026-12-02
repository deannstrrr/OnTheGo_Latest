"""Generate experimental road-network TSV from reviewed historical GTFS trips.
Run from repository root: python scripts/import_historical_routes.py
Output is separate from the active asset for review before integration.
"""
import csv
import math
from pathlib import Path

ROOT = Path(__file__).resolve().parents[1]
DATA = ROOT / "data-research"
SERVICES = {
    "724737": ("Fairview (Dahlia)–Cubao (Arayat) toward Cubao", "2111"),
    "725430": ("Cubao–Arayat–Fairview toward Cubao", "2111"),
    "726345": ("Cubao Arayat–QMC toward Cubao", "2111"),
}
SOURCE = "https://github.com/sakayph/gtfs/blob/master/stop_times.txt"

def generate():
    with (DATA / "qc_directional_stops.csv").open(encoding="utf-8-sig") as f:
        stops = {r["stop_id"]: r for r in csv.DictReader(f)}
    with (DATA / "qc_directional_stop_times.csv").open(encoding="utf-8-sig") as f:
        times = list(csv.DictReader(f))
    lines = ["# Historical alternatives only; current service and loading areas unconfirmed."]
    for trip, (service, terminal) in SERVICES.items():
        rows = sorted((r for r in times if r["trip_id"] == trip),
                      key=lambda r: int(r["stop_sequence"]))
        points = []
        for row in rows:
            sid = row["stop_id"]
            s = stops[sid]
            lat, lon = float(s["stop_lat"]), float(s["stop_lon"])
            if not (14.59 <= lat <= 14.80 and 120.98 <= lon <= 121.15):
                raise ValueError(f"Outside QC bounding region: {sid}")
            points.append((sid, s["stop_name"], lat, lon))
            if sid == "LTFRB_" + terminal:
                break
        if not points or points[-1][0] != "LTFRB_" + terminal:
            raise ValueError(f"Missing terminal for {trip}")
        if len({p[0] for p in points}) != len(points):
            raise ValueError(f"Repeated stop in {trip}")
        chosen = [i for i in range(len(points)) if i % 3 == 0 or i == len(points)-1]
        def node(i):
            return "hist_" + trip + "_" + points[i][0]
        cumulative = [0.0]
        for a,b in zip(points, points[1:]):
            d = math.hypot((a[2]-b[2])*111195, (a[3]-b[3])*107600)*1.2
            cumulative.append(cumulative[-1]+d)
        for i in chosen:
            p = points[i]
            lines.append("\t".join(map(str, ["NODE",node(i),p[1].replace("\t"," "),p[2],p[3]])))
        for k,i in enumerate(chosen):
            for j in chosen[k+1:]:
                d = cumulative[j]-cumulative[i]
                if d <= 0:
                    continue
                fare = round((15+max(0,d/1000-4)*1.8)*100)
                lines.append("\t".join(map(str, ["EDGE",node(i),node(j),"JEEPNEY",
                    service+" [unverified]",max(1,math.ceil(d/200+(j-i)*.3)),
                    max(1,round(d)),fare,"true","true",SOURCE])))
    return "\n".join(lines)+"\n"

if __name__ == "__main__":
    output = DATA / "generated_historical_network.tsv"
    output.write_text(generate(), encoding="utf-8")
    print(output)
