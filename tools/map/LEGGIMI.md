# Mappa dell'app: come si rigenera

La mappa è disegnata dall'app con MapLibre. Le piastrelle NON sono nell'APK:
l'app le scarica una volta dal ramo `mappa` del repository e le tiene in cache
(`map/MapTiles.kt`). Il resto sta in `app/src/main/assets/map/`:

| File | Cos'è | Da dove viene |
|---|---|---|
| `orari.pmtiles` (ramo `mappa`, non negli asset) | piastrelle vettoriali (strade, verde, edifici…) della zona di Roma | `orari_tiles.yml` + Planetiler, pubblicate con `publish.py` |
| `sea.geojson` | il mare (in OSM c'è solo la linea di costa) | `sea.py` |
| `style_light.json`, `style_dark.json` | colori e larghezze per zoom | `style.py` |
| `style_*_base.json` | stile senza piastrelle (fondo e mare), finché non sono scaricate | `style.py` |
| `fonts/` | caratteri Noto Sans per le scritte (licenza OFL, `fonts/OFL.txt`) | github.com/protomaps/basemaps-assets |

## Rigenerare tutto (dalla cartella del progetto)

1. Scaricare l'estratto OSM del Lazio in `fonti/osm/` (escluso da git):
   `https://download.openstreetmap.fr/extracts/europe/italy/lazio-latest.osm.pbf`
   (controllare l'md5 con `lazio.osm.pbf.md5`).
2. Piastrelle (Planetiler 0.10.2 in `fonti/osm/`, serve Java 21+: va bene quello di Android Studio):

       "/c/Program Files/Android/Android Studio/jbr/bin/java" -Xmx4g \
         -jar fonti/osm/planetiler-0.10.2.jar generate-custom \
         --schema=tools/map/orari_tiles.yml \
         --osm_path=fonti/osm/lazio-latest.osm.pbf \
         --bounds=12.22,41.68,12.66,42.02 --maxzoom=14 \
         --output=fonti/osm/orari.pmtiles --tmpdir=fonti/osm/tmp --force

   Ci mette ~15 secondi. Il riquadro (`--bounds`) contiene il GRA e la linea fino al mare.
3. Mare: `py -I tools/map/sea.py fonti/osm/lazio-latest.osm.pbf app/src/main/assets/map/sea.geojson`
4. Stili (solo se cambiano colori o regole): `py -I tools/map/style.py`

5. Pubblicare le piastrelle: `py -I tools/map/publish.py --osm-date AAAA-MM-GG`
   (data dell'estratto OSM). Crea in locale il ramo `mappa` con un solo commit
   (piastrelle + `mappa.json` con versione, dimensione e SHA-256), senza toccare
   la cartella di lavoro. Controllato il riepilogo: `git push -f origin mappa`.

## In automatico (GitHub)

`.github/workflows/mappa.yml` rifà i passi 1, 2 e 5 da solo il 1° e il 15 di
ogni mese, e si può lanciare a mano (Actions → "Mappa" → "Run workflow") dopo
una modifica importante su OSM, meglio il giorno dopo (l'estratto del Lazio si
aggiorna circa una volta al giorno). Usa `orari_tiles.yml` e `publish.py` del
ramo main: una modifica allo schema arriva nella mappa solo dopo il merge su
main. Il mare (`sea.geojson`) e gli stili restano nell'APK.

Le piastrelle nuove arrivano agli utenti SENZA aggiornare l'app: una volta al
giorno l'app legge `mappa.json` e, se la versione è cambiata, scarica il file
intero (sempre lo stesso per tutti: niente piastrelle singole, che rivelerebbero
la zona guardata), ne controlla dimensione e impronta e solo allora lo usa.
Senza file (primo avvio offline, cache svuotata) la mappa usa lo stile "base".
Durante la prova (con la mappa Google ancora predefinita) il download parte
solo aprendo la mappa nuova; quando sostituirà Google partirà all'avvio.

## Zoom: attenzione

MapLibre usa piastrelle da 512 px: il suo zoom è **uno in meno** di quello di
Google a parità di scala. In `style.py` gli zoom sono scritti "alla Google"
(come nell'anteprima e nel resto dell'app) e convertiti da `ml()`.
