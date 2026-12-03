"""
Il MARE per la mappa dell'app: in OpenStreetMap il mare non è un'area ma
solo la linea di costa (natural=coastline), con la terra a SINISTRA e il
mare a DESTRA nel verso in cui è disegnata. Questo script prende TUTTA la
costa del Lazio contenuta nell'estratto (da Montalto a Formia), la unisce in
un'unica linea e la chiude molto al largo verso sud-ovest, scrivendo un
poligono GeoJSON. Così allontanando lo zoom il mare non finisce in un
rettangolo (02/12: col solo riquadro delle piastrelle "il mare è troppo piccolo").

Uso:  py -I tools/map/sea.py fonti/osm/lazio-latest.osm.pbf app/src/main/assets/map/sea.geojson
"""
import json
import sys
from pathlib import Path

sys.path.insert(0, str(Path(__file__).resolve().parent.parent))
from osm_pbf import iter_nodes, iter_ways  # noqa: E402

# Chiusura al largo: bordo ovest e sud del poligono, ben oltre ciò che si vede.
W, S = 9.5, 39.5
# Semplificazione della costa: tolleranza ~3 m (invisibile, file molto più leggero).
TOL = 0.00003


def simplify(pts, tol):
    """Douglas-Peucker senza ricorsione: tiene solo i punti che spostano la
    linea di più di [tol] gradi."""
    keep = [False] * len(pts)
    keep[0] = keep[-1] = True
    stack = [(0, len(pts) - 1)]
    while stack:
        a, b = stack.pop()
        (x1, y1), (x2, y2) = pts[a], pts[b]
        dx, dy = x2 - x1, y2 - y1
        n = (dx * dx + dy * dy) ** 0.5
        best, idx = 0.0, -1
        for i in range(a + 1, b):
            x, y = pts[i]
            d = abs(dy * (x - x1) - dx * (y - y1)) / n if n else ((x - x1) ** 2 + (y - y1) ** 2) ** 0.5
            if d > best:
                best, idx = d, i
        if best > tol:
            keep[idx] = True
            stack += [(a, idx), (idx, b)]
    return [p for p, k in zip(pts, keep) if k]


def main():
    pbf, out = sys.argv[1], Path(sys.argv[2])
    ways, need = [], set()
    for _, refs, tags in iter_ways(pbf):
        if tags.get("natural") == "coastline":
            ways.append(refs)
            need.update(refs)
    pts = {nid: (lon, lat) for nid, lat, lon, _ in iter_nodes(pbf) if nid in need}

    parts = [r for r in ways if all(n in pts for n in r)]

    # unisco i tratti che si toccano (fine di uno = inizio dell'altro)
    chains = []
    while parts:
        chain = list(parts.pop())
        grown = True
        while grown:
            grown = False
            for i, r in enumerate(parts):
                if r[0] == chain[-1]:
                    chain += r[1:]
                elif r[-1] == chain[0]:
                    chain = r[:-1] + chain
                else:
                    continue
                parts.pop(i)
                grown = True
                break
        chains.append(chain)
    coast = max(chains, key=len)   # la costa vera; gli altri sono isolotti e moli
    line = simplify([pts[n] for n in coast], TOL)
    print(f"costa: {len(chains)} tratti, il più lungo ha {len(line)} punti "
          f"da {line[0]} a {line[-1]}")

    # chiusura verso il mare (sud-ovest): giù fino al bordo sud, poi a ovest, poi su
    first, last = line[0], line[-1]
    ring = line + [(last[0], S), (W, S), (W, first[1]), first]
    geo = {"type": "FeatureCollection", "features": [{
        "type": "Feature", "properties": {"class": "sea"},
        "geometry": {"type": "Polygon", "coordinates": [[[round(x, 6), round(y, 6)] for x, y in ring]]}}]}
    out.parent.mkdir(parents=True, exist_ok=True)
    out.write_text(json.dumps(geo, separators=(",", ":")), encoding="utf-8")
    print(f"scritto {out} ({out.stat().st_size // 1024} kB)")


if __name__ == "__main__":
    main()
