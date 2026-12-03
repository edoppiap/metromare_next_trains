"""
Genera gli stili MapLibre della mappa (chiaro e scuro) a partire dalla
palette e dalle regole decise con l'anteprima
(claude.ai/artifact/84sJehUD3hJaf8pc7TqJ3A, sezione "Mappa nostra" in CLAUDE.md).

Uso:  py -I tools/map/style.py
      (scrive in app/src/main/assets/map/ style_light.json e style_dark.json,
      più style_light_base.json e style_dark_base.json: gli stili "base" usati
      finché le piastrelle non sono state scaricate, solo fondo e mare)

ZOOM: qui tutti gli zoom sono scritti "alla Google" (come nell'anteprima e nel
resto dell'app). MapLibre usa piastrelle da 512 px, quindi il suo zoom è UNO
IN MENO: la funzione ml() fa la conversione in un solo punto.

Lo stile non contiene la linea Metromare, le stazioni, i cerchi e il resto:
li aggiunge l'app sopra, sotto il livello "app-overlay-anchor" (così i
sottopassi pedonali restano disegnati SOPRA la linea blu).
"""
import json
from pathlib import Path

OUT = Path(__file__).resolve().parent.parent.parent / "app" / "src" / "main" / "assets" / "map"
TILES = "{TILES}"   # l'app lo sostituisce con pmtiles://file:///.../orari.pmtiles


def ml(gz):
    """Zoom "Google" -> zoom MapLibre."""
    return round(gz - 1, 3)


# metri per pixel a zoom MapLibre z, a Roma (lat ~41.85): 58289 / 2^z
def k(z):
    return 2 ** z / 58289.0


# ------------------------------------------------------------------ palette
PAL = {
    "light": {
        "bg": "#e6eaee", "sea": "#a9cfe6", "water": "#a9cfe6", "waterLabel": "#3d7ea6",
        "land": {"residential": "#e9edf1", "commercial": "#e4e8ed", "industrial": "#e0e5ea", "railland": "#e2e7ec",
                 "construction": "#e2e6ea", "farmland": "#e8ece4", "grass": "#d6e6d9", "wood": "#c3dbc9",
                 "cemetery": "#d4e2d8", "park": "#cde3d3", "institution": "#e3e6ee", "pitch": "#c2ddcb",
                 "parking": "#dde2e7", "sand": "#ede8da", "wetland": "#cfe0dc"},
        "bld": "#d6dce3", "bldStroke": "#c9d0d8", "platform": "#cdd5dd", "pedarea": "#f8fafb", "pedareaStroke": "#adc4d6",
        "fill": {"major": "#d0d9e2", "secondary": "#f4f6f8", "tertiary": "#ffffff", "minor": "#ffffff", "living": "#ffffff",
                 "pedestrian": "#ffffff", "service": "#fbfcfd", "aisle": "#f6f8fa"},
        "casing": {"major": "#b6c2ce", "secondary": "#c6ced7", "tertiary": "#c9d1d9", "minor": "#d2d9e0",
                   "living": "#adc4d6", "pedestrian": "#adc4d6", "service": "#d7dde3"},
        "noSw": {"major": "#bfc9d3", "secondary": "#dde3e9", "tertiary": "#e2e7ec"}, "curb": "#ffffff",
        # percorsi pedonali: grigio medio (02/12: #66737f era "troppo scuro")
        "halo": "#ffffff", "foot": "#939fab", "sidewalk": "#a9b3bd", "cycle": "#12876e", "steps": "#7f8b97",
        "bridgeCase": "#4f5b66", "shadow": "#1e2a36", "shadowOpacity": 0.35, "dirt": "#8a7b5c", "rail": "#aab4be", "railDash": "#eef1f4",
        "crossFill": "#ffffff", "crossStroke": "#66737f", "entrance": "#0077b3",
        "label": "#4f5b66", "labelBig": "#34414d", "labelHalo": "#f2f5f8", "place": "#5f6b76",
    },
    "dark": {
        "bg": "#12171c", "sea": "#0b2233", "water": "#0b2233", "waterLabel": "#5f9cc4",
        "land": {"residential": "#151b21", "commercial": "#171d23", "industrial": "#171c21", "railland": "#161b20",
                 "construction": "#171c21", "farmland": "#141a19", "grass": "#16231c", "wood": "#14281c",
                 "cemetery": "#16211b", "park": "#16261d", "institution": "#181e27", "pitch": "#193024",
                 "parking": "#1a2027", "sand": "#25231c", "wetland": "#132321"},
        "bld": "#1d252c", "bldStroke": "#242d35", "platform": "#252e37", "pedarea": "#29323b", "pedareaStroke": "#4c6073",
        "fill": {"major": "#27313b", "secondary": "#2a333c", "tertiary": "#323d48", "minor": "#303a45", "living": "#3a4652",
                 "pedestrian": "#3a4652", "service": "#2a333c", "aisle": "#252e36"},
        "casing": {"major": "#33404c", "living": "#4c6073", "pedestrian": "#4c6073"},
        "noSw": {"major": "#1d252d", "secondary": "#222a32", "tertiary": "#262f38"}, "curb": "#55636f",
        "halo": "#12171c", "foot": "#93a1ae", "sidewalk": "#6f7c88", "cycle": "#3ec5a0", "steps": "#b4c0cb",
        "bridgeCase": "#b4c0cb", "shadow": "#000000", "shadowOpacity": 0.6, "dirt": "#a8997a", "rail": "#3a444e", "railDash": "#12171c",
        "crossFill": "#12171c", "crossStroke": "#b4c0cb", "entrance": "#4fb0e3",
        "label": "#a4afba", "labelBig": "#d0d8df", "labelHalo": "#0f1418", "place": "#8b97a3",
    },
}

# Larghezze MINIME in px per zoom Google (da vicino vince la larghezza vera).
MINW = {
    "major": [(10, 1.6), (12, 2.6), (14, 3.2)],
    "secondary": [(11, 0.8), (13, 2), (15, 2.4)],
    "tertiary": [(12, 0.8), (14, 1.8), (16, 2)],
    "minor": [(13.5, 0.7), (15, 1.6)],
    "living": [(13.5, 0.9), (15, 1.8)],
    "pedestrian": [(13.5, 0.9), (15, 1.8)],
    "service": [(15, 0.8), (17, 1.2)],
    "aisle": [(16, 0.8)],
}
VCLASSES = ["aisle", "service", "minor", "living", "pedestrian", "tertiary", "secondary", "major"]
BIG = ["major", "secondary", "tertiary"]
# Percorsi: larghezze simboliche in px per zoom Google
FOOTW = [(13.5, 0.9), (15, 1.6), (17, 2.6), (19, 4)]
CYCLEW = [(12, 1.1), (13, 1.5), (15, 2.3), (17, 3.3), (19, 5)]
STEPSW = [(14, 1.5), (17, 3.4), (19, 5)]
DIRTW = [(14, 0.9), (16, 1.6), (18, 2.4)]
ZOOMS = list(range(9, 21))   # zoom MapLibre su cui si calcolano le larghezze vere


def interp(stops, gz):
    if gz <= stops[0][0]:
        return stops[0][1]
    for (z0, a), (z1, b) in zip(stops, stops[1:]):
        if gz <= z1:
            return a + (b - a) * (gz - z0) / (z1 - z0)
    return stops[-1][1]


def px_stops(stops):
    """Larghezza in px (stops in zoom Google) come espressione MapLibre."""
    e = ["interpolate", ["linear"], ["zoom"]]
    for gz, w in stops:
        e += [ml(gz), w]
    return e


# larghezza vera della carreggiata in metri: width, se no corsie, se no tipica per classe
_LANES = [["has", "lanes"], ["+", ["*", ["to-number", ["get", "lanes"], 2], 3.3], 1],
          ["match", ["get", "class"],
           "major", ["case", ["has", "oneway"], 7.5, 13],
           "secondary", ["case", ["has", "oneway"], 7, 9],
           "tertiary", ["case", ["has", "oneway"], 6.5, 8],
           "minor", ["case", ["has", "oneway"], 4.5, 6],
           "living", 5, "pedestrian", 6, "service", ["case", ["has", "oneway"], 3.5, 4], "aisle", 3.5,
           6]]
WM = ["max", 2.5, ["min", 40, ["case", ["has", "width"], ["to-number", ["get", "width"], 6], *_LANES]]]
# Ponti: SENZA il tag width. Su OSM il ponte ha spesso la larghezza misurata e la
# strada accanto no: il ponte veniva più largo o più stretto e sembrava una cosa a
# parte (02/12, l'utente: "dalla strada quasi non ti accorgi che sei su un ponte").
WM_BRIDGE = ["max", 2.5, ["min", 40, ["case", *_LANES]]]


def road_px_at(z, extra=0.0, wm=None):
    """Larghezza strada (px) a zoom MapLibre z: max(minimo della classe, metri veri)."""
    minw = ["match", ["get", "class"]]
    for c in VCLASSES:
        minw += [c, round(interp(MINW[c], z + 1), 3)]
    minw += [1]
    e = ["max", minw, ["*", wm or WM, round(k(z), 8)]]
    return ["+", e, extra] if extra else e


def road_width(extra=0.0, wm=None):
    e = ["interpolate", ["exponential", 2], ["zoom"]]
    for z in ZOOMS:
        e += [z, road_px_at(z, extra, wm)]
    return e


def sidewalk_offset(sign):
    """Spostamento laterale del bordino del marciapiede: metà strada + bordo + metà striscia."""
    e = ["interpolate", ["exponential", 2], ["zoom"]]
    for z in ZOOMS:
        strip = max(1.5, 2.2 * k(z))
        e += [z, ["*", sign, ["+", ["/", road_px_at(z), 2], 0.7 + strip / 2]]]
    return e


def strip_width():
    e = ["interpolate", ["exponential", 2], ["zoom"]]
    for z in ZOOMS:
        e += [z, round(max(1.5, 2.2 * k(z)), 3)]
    return e


def match_class(colors, default="rgba(0,0,0,0)"):
    e = ["match", ["get", "class"]]
    for c, v in colors.items():
        e += [c, v]
    return e + [default]


def cls_in(classes):
    return ["match", ["get", "class"], classes, True, False]


def brunnel(b):
    if b is None:
        return ["!", ["has", "brunnel"]]
    return ["==", ["get", "brunnel"], b]


def build(theme):
    P = PAL[theme]
    L = []
    src = "orari"

    def add(layer):
        L.append(layer)

    add({"id": "background", "type": "background", "paint": {"background-color": P["bg"]}})
    add({"id": "sea", "type": "fill", "source": "sea", "paint": {"fill-color": P["sea"]}})
    # suolo: un solo livello, ordinato per classe (il parco sopra il residenziale)
    order = ["residential", "commercial", "industrial", "railland", "construction", "farmland", "grass", "wood",
             "wetland", "cemetery", "park", "institution", "pitch", "parking", "sand"]
    sort = ["match", ["get", "class"]]
    for i, c in enumerate(order):
        sort += [c, i]
    add({"id": "landuse", "type": "fill", "source": src, "source-layer": "landuse",
         "layout": {"fill-sort-key": sort + [5]},
         "paint": {"fill-color": match_class(P["land"], P["land"]["residential"]), "fill-antialias": False}})
    add({"id": "water", "type": "fill", "source": src, "source-layer": "water", "paint": {"fill-color": P["water"]}})
    add({"id": "waterway", "type": "line", "source": src, "source-layer": "waterway",
         "paint": {"line-color": P["water"],
                   "line-width": ["interpolate", ["linear"], ["zoom"], ml(12), 1, ml(16), ["match", ["get", "class"], ["river", "canal"], 4, 1.6], ml(18), ["match", ["get", "class"], ["river", "canal"], 8, 2.4]]}})
    add({"id": "pedarea", "type": "fill", "source": src, "source-layer": "pedarea", "minzoom": ml(14.5),
         "paint": {"fill-color": P["pedarea"], "fill-outline-color": P["pedareaStroke"]}})
    add({"id": "platform", "type": "fill", "source": src, "source-layer": "platform", "minzoom": ml(14.5),
         "paint": {"fill-color": P["platform"]}})
    add({"id": "buildings", "type": "fill", "source": src, "source-layer": "buildings", "minzoom": ml(14.5),
         "paint": {"fill-color": P["bld"], "fill-outline-color": P["bldStroke"],
                   "fill-opacity": ["interpolate", ["linear"], ["zoom"], ml(14.5), 0, ml(15.4), 1]}})

    road = ["==", ["geometry-type"], "LineString"]
    rank = ["match", ["get", "class"]]
    for i, c in enumerate(VCLASSES):
        rank += [c, i]
    rank += [0]

    def vehicle(level_id, b, classes, top=False):
        f = ["all", road, cls_in(classes), brunnel(b)]
        tunnel = b == "tunnel"
        bridge = b == "bridge"
        # Ponti (02/12): devono sembrare la STESSA strada che continua.
        #  - bordo con estremità dritte (quelle tonde facevano un "tondo" scuro sopra
        #    la strada che continua), riempimento con estremità tonde: è dello
        #    stesso colore della strada e la "cuce" senza lasciare segni;
        #  - larghezza calcolata come per le strade (senza il tag width, vedi WM_BRIDGE);
        #  - ombra sfumata lungo i lati, solo da vicino: si capisce che passa sopra.
        cap = "butt" if tunnel or bridge else "round"
        wm = WM_BRIDGE if bridge else None
        if bridge:
            add({"id": f"road-{level_id}-shadow", "type": "line", "source": src, "source-layer": "roads", "filter": f,
                 "minzoom": ml(14.5),
                 "layout": {"line-sort-key": rank, "line-join": "round", "line-cap": "butt"},
                 "paint": {"line-color": P["shadow"], "line-width": road_width(7, wm), "line-blur": 5,
                           "line-opacity": ["interpolate", ["linear"], ["zoom"], ml(14.5), 0, ml(15.5), P["shadowOpacity"]]}})
        add({"id": f"road-{level_id}-casing", "type": "line", "source": src, "source-layer": "roads", "filter": f,
             "layout": {"line-sort-key": rank, "line-join": "round", "line-cap": cap},
             "paint": {"line-color": P["foot"] if top else match_class(P["casing"]), "line-width": road_width(1.4, wm),
                       **({"line-dasharray": [2, 1.5]} if tunnel else {})}})
        add({"id": f"road-{level_id}", "type": "line", "source": src, "source-layer": "roads", "filter": f,
             "layout": {"line-sort-key": rank, "line-join": "round", "line-cap": "round"},
             "paint": {"line-color": match_class(P["fill"]), "line-width": road_width(0, wm),
                       "line-opacity": (0.8 if top else 0.45) if tunnel else 1}})

    def paths(level_id, b):
        tun = b == "tunnel"
        base = ["all", road, brunnel(b), ["!", ["has", "private"]]]
        dash = {"line-dasharray": [2.2, 1.4]} if tun else {}
        footish = ["all", base, cls_in(["foot", "cycle", "steps"])]
        paved = ["!", ["get", "unpaved"]]
        if b == "bridge":
            add({"id": f"path-{level_id}-shadow", "type": "line", "source": src, "source-layer": "roads", "filter": footish,
                 "minzoom": ml(14.5),
                 "paint": {"line-color": P["shadow"], "line-opacity": P["shadowOpacity"],
                           "line-width": px_stops([(g, w + 6) for g, w in FOOTW]),
                           "line-blur": 2.5, "line-translate": [1, 1.5]}})
            add({"id": f"path-{level_id}-bridgecase", "type": "line", "source": src, "source-layer": "roads", "filter": footish,
                 "paint": {"line-color": P["bridgeCase"], "line-width": px_stops([(g, w + 3.4) for g, w in FOOTW])}})
        # alone chiaro solo sotto i percorsi pavimentati (sull'erba lo sterrato resta "di terra");
        # niente alone per marciapiedi e strisce, che devono restare leggeri
        add({"id": f"path-{level_id}-halo", "type": "line", "source": src, "source-layer": "roads",
             "filter": ["all", footish, ["any", paved, ["==", ["get", "class"], "cycle"]],
                        ["!", ["match", ["get", "footway"], ["sidewalk", "crossing"], True, False]]],
             "layout": {"line-cap": "round", "line-join": "round"},
             "paint": {"line-color": P["halo"], "line-opacity": 0.75 if tun else 0.9,
                       "line-width": px_stops([(g, w + (1.4 if tun else 2)) for g, w in FOOTW])}})
        # Marciapiedi e strisce mappati a parte: appena accennati (02/12, l'utente:
        # erano "la cosa più evidente della mappa", troppo incasinata).
        add({"id": f"path-{level_id}-sidewalk", "type": "line", "source": src, "source-layer": "roads", "minzoom": ml(16),
             "filter": ["all", base, ["==", ["get", "class"], "foot"], ["==", ["get", "footway"], "sidewalk"]],
             "paint": {"line-color": P["sidewalk"], "line-opacity": 0.5,
                       "line-width": px_stops([(16, 0.6), (18, 1.2), (19, 1.6)]), **dash}})
        add({"id": f"path-{level_id}-crossing", "type": "line", "source": src, "source-layer": "roads", "minzoom": ml(16.5),
             "filter": ["all", base, ["==", ["get", "class"], "foot"], ["==", ["get", "footway"], "crossing"]],
             "paint": {"line-color": P["sidewalk"], "line-opacity": 0.55,
                       "line-width": px_stops([(16.5, 0.8), (18, 1.4), (19, 2)]), "line-dasharray": [1.2, 1.6]}})
        add({"id": f"path-{level_id}-foot", "type": "line", "source": src, "source-layer": "roads",
             "filter": ["all", base, ["==", ["get", "class"], "foot"], paved,
                        ["!", ["match", ["get", "footway"], ["sidewalk", "crossing"], True, False]]],
             "layout": {"line-cap": "butt" if tun else "round", "line-join": "round"},
             "paint": {"line-color": P["foot"], "line-width": px_stops(FOOTW), **dash}})
        add({"id": f"path-{level_id}-dirt", "type": "line", "source": src, "source-layer": "roads",
             "filter": ["all", base, cls_in(["foot", "track"]), ["get", "unpaved"]],
             "paint": {"line-color": P["dirt"], "line-width": px_stops(DIRTW), "line-dasharray": [1.6, 1.1]}})
        add({"id": f"path-{level_id}-cycle", "type": "line", "source": src, "source-layer": "roads",
             "filter": ["all", base, ["==", ["get", "class"], "cycle"], ["!", ["has", "shared"]]],
             "layout": {"line-cap": "round", "line-join": "round"},
             "paint": {"line-color": P["cycle"], "line-width": px_stops(CYCLEW),
                       **({"line-dasharray": [2.2, 1.4]} if tun else {})}})
        shared = ["all", base, ["==", ["get", "class"], "cycle"], ["has", "shared"]]
        add({"id": f"path-{level_id}-shared-base", "type": "line", "source": src, "source-layer": "roads", "filter": shared,
             "paint": {"line-color": P["foot"], "line-width": px_stops(CYCLEW), **dash}})
        add({"id": f"path-{level_id}-shared", "type": "line", "source": src, "source-layer": "roads", "filter": shared,
             "paint": {"line-color": P["cycle"], "line-width": px_stops(CYCLEW), "line-dasharray": [2, 1.2]}})
        add({"id": f"path-{level_id}-steps", "type": "line", "source": src, "source-layer": "roads",
             "filter": ["all", base, ["==", ["get", "class"], "steps"]],
             "paint": {"line-color": P["steps"], "line-width": px_stops(STEPSW), "line-dasharray": [0.4, 0.4]}})
        add({"id": f"path-{level_id}-private", "type": "line", "source": src, "source-layer": "roads", "minzoom": ml(15.5),
             "filter": ["all", road, brunnel(b), ["has", "private"], cls_in(["foot", "cycle", "steps"])],
             "paint": {"line-color": P["foot"], "line-opacity": 0.35, "line-width": px_stops(FOOTW), "line-dasharray": [1, 1]}})

    # sottopassi delle strade grandi: sotto tutto
    vehicle("tunnel-big", "tunnel", BIG)
    vehicle("ground", None, VCLASSES)
    # Marciapiedi sulle strade grandi (bordino sul lato, strada più scura se mancano):
    # provati e TOLTI il 02/12 ("troppo incasinata"). Il dato resta nelle piastrelle
    # (attributo sidewalk) e le funzioni sidewalk_offset/strip_width restano qui
    # sotto, se un giorno servisse (es. solo a zoom altissimi o per il percorso).
    add({"id": "road-bikelane", "type": "line", "source": src, "source-layer": "roads", "minzoom": ml(13),
         "filter": ["all", road, ["has", "bikelane"], brunnel(None)],
         "paint": {"line-color": P["cycle"], "line-width": px_stops([(13, 1), (16, 1.4), (18, 2)]), "line-dasharray": [1.5, 1.5]}})
    paths("ground", None)
    add({"id": "rail", "type": "line", "source": src, "source-layer": "rail", "filter": brunnel(None) if False else ["!=", ["get", "brunnel"], "tunnel"],
         "paint": {"line-color": P["rail"], "line-width": px_stops([(10, 1.4), (14, 2.4), (18, 3.4)])}})
    add({"id": "rail-dash", "type": "line", "source": src, "source-layer": "rail", "minzoom": ml(14.5),
         "filter": ["!=", ["get", "brunnel"], "tunnel"],
         "paint": {"line-color": P["railDash"], "line-width": px_stops([(14.5, 1), (18, 1.6)]), "line-dasharray": [4, 4]}})
    # Sottopassi delle strade piccole e pedonali: SOPRA strade e binari (dicono dove
    # si passa, es. il sottopasso pedonale di piazza del Villaggio sotto via del Mare)
    # ma SOTTO la linea blu: la linea sta sempre sopra, come un ponte (02/12: via
    # Morelli, unica segnata "tunnel" su OSM, era l'unica strada sopra la linea).
    vehicle("tunnel-small", "tunnel", [c for c in VCLASSES if c not in BIG], top=True)
    paths("tunnel", "tunnel")
    # ---- qui l'app inserisce linea Metromare, stazioni, percorso, cerchi...
    add({"id": "app-overlay-anchor", "type": "background", "layout": {"visibility": "none"}, "paint": {}})
    # Ponti SOPRA la linea blu (02/12): dove una strada o una passerella scavalca
    # la Metromare, sopra c'è la strada (ed è lì che si attraversa). I pallini
    # delle stazioni l'app li mette sopra a tutto.
    vehicle("bridge", "bridge", VCLASSES)
    paths("bridge", "bridge")
    # Strisce come punti (highway=crossing): TOLTE il 02/12, restano solo i tratti
    # footway=crossing come tratteggio leggero (vedi paths()).
    add({"id": "entrances", "type": "circle", "source": src, "source-layer": "entrances", "minzoom": ml(15.5),
         "paint": {"circle-radius": 4, "circle-color": P["entrance"], "circle-stroke-color": "#ffffff", "circle-stroke-width": 1.5}})
    # ---- qui l'app mette la copia della linea "in primo piano" (03/12): da LONTANO
    # la linea sta SOPRA ponti e passerelle (niente "interruzioni"),
    # da vicino resta quella sotto i ponti.
    add({"id": "app-overlay-top-anchor", "type": "background", "layout": {"visibility": "none"}, "paint": {}})

    # ---- scritte
    halo = {"text-halo-color": P["labelHalo"], "text-halo-width": 1.6}
    add({"id": "label-water", "type": "symbol", "source": src, "source-layer": "waterway", "minzoom": ml(12),
         "filter": ["all", ["has", "name"], cls_in(["river", "canal"])],
         "layout": {"symbol-placement": "line", "text-field": ["get", "name"], "text-font": ["Noto Sans Italic"],
                    "text-size": 12.5, "symbol-spacing": 500},
         "paint": {"text-color": P["waterLabel"], **halo}})
    for lid, classes, mz, size, font, color, spacing in (
            ("label-road-small", ["minor", "living", "pedestrian"], 15.8, 11.5, "Noto Sans Regular", P["label"], 250),
            ("label-road-tertiary", ["tertiary"], 14.5, 11.5, "Noto Sans Medium", P["label"], 300),
            ("label-path", ["foot"], 17, 11, "Noto Sans Regular", P["label"], 250),
            ("label-cycle", ["cycle"], 16.5, 11, "Noto Sans Medium", P["cycle"], 250),
            ("label-road-secondary", ["secondary"], 12.5, 12, "Noto Sans Medium", P["labelBig"], 400),
            ("label-road-major", ["major"], 11, ["interpolate", ["linear"], ["zoom"], ml(11), 12.5, ml(15), 13.5],
             "Noto Sans Medium", P["labelBig"], 450)):
        add({"id": lid, "type": "symbol", "source": src, "source-layer": "roads", "minzoom": ml(mz),
             "filter": ["all", ["has", "name"], cls_in(classes), ["!=", ["get", "brunnel"], "tunnel"]],
             "layout": {"symbol-placement": "line", "text-field": ["get", "name"], "text-font": [font],
                        "text-size": size, "symbol-spacing": spacing, "text-max-angle": 30},
             "paint": {"text-color": color, **halo, **({"text-halo-width": 2} if "major" in classes else {})}})
    add({"id": "label-place", "type": "symbol", "source": src, "source-layer": "places",
         "layout": {"text-field": ["get", "name"], "text-font": ["Noto Sans Medium"],
                    "text-size": ["match", ["get", "class"], "town", 14, ["suburb", "village"], 13, "quarter", 12, 11.5],
                    "text-letter-spacing": 0.04, "text-max-width": 8},
         "paint": {"text-color": P["place"], **halo}})

    return {
        "version": 8,
        "name": f"Orari Metromare {theme}",
        "glyphs": "asset://map/fonts/{fontstack}/{range}.pbf",
        "sources": {
            "orari": {"type": "vector", "url": TILES,
                      "attribution": OSM_ATTRIBUTION},
            "sea": {"type": "geojson", "data": "asset://map/sea.geojson",
                    "attribution": OSM_ATTRIBUTION},
        },
        "layers": L,
    }


OSM_ATTRIBUTION = "© OpenStreetMap contributors"


def base(full):
    """Stile "base": lo stesso senza le piastrelle (solo fondo, mare e segnaposto
    per la linea). Serve al primo avvio senza rete o se Android ha svuotato la cache."""
    out = dict(full)
    out["name"] = full["name"] + " base"
    out["sources"] = {k: v for k, v in full["sources"].items() if k != "orari"}
    out["layers"] = [l for l in full["layers"] if l.get("source") != "orari"]
    return out


def main():
    OUT.mkdir(parents=True, exist_ok=True)
    for theme in ("light", "dark"):
        full = build(theme)
        for name, s in ((f"style_{theme}.json", full), (f"style_{theme}_base.json", base(full))):
            p = OUT / name
            p.write_text(json.dumps(s, ensure_ascii=False, separators=(",", ":")), encoding="utf-8")
            print(f"{p.name}: {len(s['layers'])} livelli, {p.stat().st_size // 1024} kB")


if __name__ == "__main__":
    main()
