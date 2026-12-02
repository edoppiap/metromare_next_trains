"""
Prepara la pubblicazione della mappa: mette il file delle piastrelle e la sua
"carta d'identità" (mappa.json) nel ramo git "mappa", che l'app scarica da
  https://raw.githubusercontent.com/edoppiap/metromare_next_trains/mappa/mappa.json

Il ramo ha sempre UN SOLO commit (ogni pubblicazione lo sostituisce): così il
repository non si gonfia di vecchi file da 18 MB.

Uso (dalla cartella del progetto, dopo aver rifatto le piastrelle con Planetiler):
    py -I tools/map/publish.py [fonti/osm/orari.pmtiles] [--osm-date 2026-12-01]
poi, controllato il riepilogo:
    git push -f origin mappa

Lo script NON fa il push: lo si lancia a mano. Il push forzato riguarda solo
il ramo "mappa" (mai main o develop).

Non tocca i file della cartella di lavoro: usa i comandi "di basso livello"
di git (hash-object, mktree, commit-tree), che creano il commit direttamente.
"""
import argparse
import datetime
import hashlib
import json
import subprocess
import sys
from pathlib import Path

ROOT = Path(__file__).resolve().parent.parent.parent
BRANCH = "mappa"


def git(*args, input=None):
    # Sempre in byte: su Windows il testo verrebbe scritto con \r\n e git
    # leggerebbe nomi di file sbagliati ("mappa.json\r").
    r = subprocess.run(["git", *args], cwd=ROOT, capture_output=True,
                       input=input.encode("utf-8") if input is not None else None)
    if r.returncode != 0:
        sys.exit(f"git {' '.join(args)} fallito:\n{r.stderr.decode('utf-8', 'replace')}")
    return r.stdout.decode("utf-8").strip()


def main():
    ap = argparse.ArgumentParser()
    ap.add_argument("pmtiles", nargs="?", default="fonti/osm/orari.pmtiles")
    ap.add_argument("--osm-date", help="data dei dati OSM (predefinita: data del .pbf in fonti/osm)")
    a = ap.parse_args()

    tiles = (ROOT / a.pmtiles).resolve()
    if not tiles.is_file():
        sys.exit(f"Non trovo {tiles}")
    data = tiles.read_bytes()
    pbf = ROOT / "fonti" / "osm" / "lazio-latest.osm.pbf"
    osm_date = a.osm_date or (
        datetime.date.fromtimestamp(pbf.stat().st_mtime).isoformat() if pbf.exists() else "")

    version = datetime.datetime.now().strftime("%Y%m%d-%H%M")
    name = f"orari-{version}.pmtiles"
    manifest = {
        "version": version,
        "file": name,
        "size": len(data),
        "sha256": hashlib.sha256(data).hexdigest(),
        "osmDate": osm_date,
    }
    manifest_text = json.dumps(manifest, indent=2) + "\n"
    readme = ("Ramo automatico: mappa dell'app Orari Metromare (piastrelle PMTiles).\n"
              "Dati © OpenStreetMap contributors, licenza ODbL "
              "(https://www.openstreetmap.org/copyright).\n"
              "Generato da tools/map/publish.py: non modificare a mano.\n")

    # File -> oggetti git -> albero -> commit (senza genitori) -> ramo.
    def blob(path_or_text):
        if isinstance(path_or_text, Path):
            return git("hash-object", "-w", str(path_or_text))
        return git("hash-object", "-w", "--stdin", input=path_or_text)

    tree = git("mktree", input="".join(
        f"100644 blob {sha}\t{fname}\n" for fname, sha in sorted({
            name: blob(tiles),
            "mappa.json": blob(manifest_text),
            "LEGGIMI.txt": blob(readme),
        }.items())))
    commit = git("commit-tree", tree, "-m", f"Mappa {version}")
    git("update-ref", f"refs/heads/{BRANCH}", commit)

    print(manifest_text)
    print(f"Ramo '{BRANCH}' = {commit[:7]} ({len(data) / 1024 / 1024:.1f} MB).")
    print(f"Ora, se va bene:  git push -f origin {BRANCH}")


if __name__ == "__main__":
    main()
