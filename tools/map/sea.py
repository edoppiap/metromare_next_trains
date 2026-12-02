"""
Il MARE per la mappa dell'app: in OpenStreetMap il mare non è un'area ma
solo la linea di costa (natural=coastline), con la terra a SINISTRA e il
mare a DESTRA nel verso in cui è disegnata. Questo script prende i tratti di
costa dentro il riquadro della mappa, li unisce in un'unica linea e la chiude
verso sud-ovest (il mare di Ostia), scrivendo un poligono GeoJSON.

Uso:  py -I tools/map/sea.py fonti/osm/lazio-latest.osm.pbf app/src/main/assets/map/sea.geojson
"""
import json
import sys
from pathlib import Path

sys.path.insert(0, str(Path(__file__).resolve().parent.parent))
from osm_pbf import iter_nodes, iter_ways  # noqa: E402

# stesso riquadro delle piastrelle (--bounds di Planetiler), con un margine
W, S, E, N = 12.22 - 0.05, 41.68 - 0.05, 12.66 + 0.05, 42.02 + 0.05


def main():
    pbf, out = sys.argv[1], Path(sys.argv[2])
    ways, need = [], set()
    for _, refs, tags in iter_ways(pbf):
        if tags.get("natural") == "coastline":
            ways.append(refs)
            need.update(refs)
    pts = {nid: (lon, lat) for nid, lat, lon, _ in iter_nodes(pbf) if nid in need}

    # solo i tratti che toccano il riquadro
    inside = lambda p: W <= p[0] <= E and S <= p[1] <= N
    parts = [r for r in ways if any(n in pts and inside(pts[n]) for n in r)]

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
    line = [pts[n] for n in coast if n in pts]
    line = [p for p in line if inside(p)]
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
