"""Builds the offline map and the list of places bundled in `core`.

Run it only to refresh the data:  python3 tools/map/build.py <folder with the sources>

Sources, to download into that folder:
- Natural Earth 1:10m, public domain: https://github.com/nvkelso/natural-earth-vector/tree/master/geojson
- GeoNames cities500, CC BY 4.0, as packaged by the `geonamescache` Python package: cities500.json
Needs `pip install shapely`. The formats are read by WorldMap.kt and Places.kt.
"""
import json, math, struct, sys, unicodedata
from pathlib import Path

import shapely
from shapely.geometry import shape

SRC = Path(sys.argv[1])
OUT = Path(__file__).parents[2] / "core/src/main/resources/fr/bajou/core/map"
EXTENT = 4096
BUFFER = 48  # Tiles overlap a little, so that no gap shows between them.
LEVELS = (1, 4, 7)
LAND, LAKE, URBAN, RIVER, REGION, COUNTRY, ROAD, HIGHWAY = range(8)


def features(name):
    return json.loads((SRC / f"{name}.geojson").read_text())["features"]


def mercator(points):
    """World coordinates from 0 to 1."""
    lat = points[:, 1].clip(-85.05, 85.05) * math.pi / 180
    x = points[:, 0] / 360 + 0.5
    import numpy as np
    return np.column_stack([x, 0.5 - np.log(np.tan(math.pi / 4 + lat / 2)) / (2 * math.pi)])


def load(name, keep=lambda p: True):
    shapes = [shape(f["geometry"]) for f in features(name) if f["geometry"] and keep(f["properties"])]
    return [shapely.make_valid(s) for s in shapely.transform(shapes, mercator)]


def varint(out, value):
    while value > 127:
        out.append(value & 127 | 128)
        value >>= 7
    out.append(value)


def write_parts(out, parts):
    varint(out, len(parts))
    for part in parts:
        varint(out, len(part))
        px = py = 0
        for x, y in part:
            for d in (x - px, y - py):
                varint(out, d << 1 if d >= 0 else -d * 2 - 1)
            px, py = x, y


def parts_of(geometry, area):
    result = []
    for g in shapely.get_parts(geometry, return_index=False):
        if g.geom_type in ("MultiPolygon", "GeometryCollection", "MultiLineString"):
            result += parts_of(g, area)
        elif area and g.geom_type == "Polygon":
            result += [r.coords for r in (g.exterior, *g.interiors)]
        elif not area and g.geom_type == "LineString":
            result.append(g.coords)
    return result


def tiles(level, layers):
    n = 2 ** level
    trees = [(layer, area, shapely.STRtree(shapes)) for layer, area, shapes in layers]
    for tx in range(n):
        for ty in range(n):
            pad = BUFFER / EXTENT
            box = [(tx - pad) / n, (ty - pad) / n, (tx + 1 + pad) / n, (ty + 1 + pad) / n]
            body = bytearray()
            for layer, area, tree in trees:
                found = tree.geometries[tree.query(shapely.box(*box))]
                if not len(found): continue
                parts = []
                for part in parts_of(shapely.clip_by_rect(found, *box), area):
                    points = []
                    for x, y in part:
                        q = (round((x * n - tx) * EXTENT), round((y * n - ty) * EXTENT))
                        if not points or points[-1] != q: points.append(q)
                    if len(points) >= (4 if area else 2): parts.append(points[:-1] if area else points)
                if parts:
                    body.append(layer)
                    write_parts(body, parts)
            if body: yield level, tx, ty, bytes(body)


def build_map():
    # Joined, so that islands and mainland never cancel each other where they overlap.
    land = shapely.union_all(load("ne_10m_land") + load("ne_10m_minor_islands"))
    # Large shapes are cut in pieces: clipping them again for each tile would be slow.
    pieces = [shapely.clip_by_rect(land, x / 32, y / 32, (x + 1) / 32 + 1e-9, (y + 1) / 32 + 1e-9) for x in range(32) for y in range(32)]
    pieces = [p for p in pieces if not p.is_empty]
    big = lambda rank: lambda p: (p.get("scalerank") or 0) <= rank
    road = lambda *kinds: lambda p: p["type"] in kinds and p.get("featurecla") != "Ferry"
    lakes, rivers = load("ne_10m_lakes"), load("ne_10m_rivers_lake_centerlines")
    countries, regions = load("ne_10m_admin_0_boundary_lines_land"), load("ne_10m_admin_1_states_provinces_lines")
    highways = load("ne_10m_roads", road("Major Highway", "Beltway"))
    roads = load("ne_10m_roads", road("Secondary Highway", "Road"))
    content = {
        1: [(LAND, True, [land]), (LAKE, True, load("ne_10m_lakes", big(1))), (COUNTRY, False, countries)],
        4: [(LAND, True, pieces), (LAKE, True, load("ne_10m_lakes", big(6))), (RIVER, False, load("ne_10m_rivers_lake_centerlines", big(5))),
            (REGION, False, regions), (COUNTRY, False, countries), (HIGHWAY, False, load("ne_10m_roads", lambda p: p["type"] == "Major Highway" and big(5)(p)))],
        7: [(LAND, True, pieces), (URBAN, True, load("ne_10m_urban_areas")), (LAKE, True, lakes), (RIVER, False, rivers),
            (REGION, False, regions), (ROAD, False, roads), (HIGHWAY, False, highways), (COUNTRY, False, countries)],
    }
    found = []
    for level in LEVELS:
        # One unit of a tile is a third of a pixel or less when its level starts being shown.
        tolerance = 3 / (2 ** level * EXTENT)
        layers = [(layer, area, [s for s in shapely.simplify(shapes, tolerance) if not s.is_empty]) for layer, area, shapes in content[level]]
        found += tiles(level, layers)
        print("level", level, len(found), "tiles", sum(len(t[3]) for t in found), "bytes")
    out = bytearray(struct.pack(">i", len(found)))
    offset = 0
    for level, x, y, body in found:
        out += struct.pack(">bhhii", level, x, y, offset, len(body))
        offset += len(body)
    for tile in found: out += tile[3]
    (OUT / "world.bin").write_bytes(out)


def key(name):
    """How a name is searched: no accents, no capitals, words separated by spaces. Same rule as Places.kt."""
    name = name.replace("œ", "oe").replace("Œ", "oe").replace("ß", "ss").replace("ø", "o").replace("Ø", "o").replace("ł", "l").replace("Ł", "l")
    plain = "".join(c for c in unicodedata.normalize("NFD", name) if unicodedata.category(c) != "Mn").lower()
    return " ".join("".join(c if c.isalnum() else " " for c in plain).split())


def build_places():
    french = {int(p["GEONAMESID"]): p["NAME_FR"] for f in features("ne_10m_populated_places")
              for p in [f["properties"]] if p.get("GEONAMESID") and p.get("NAME_FR")}
    areas = [(shape(f["geometry"]), f["properties"]) for f in features("ne_10m_admin_1_states_provinces") if f["geometry"]]
    tree = shapely.STRtree([a[0] for a in areas])
    places = sorted(json.loads((SRC / "cities500.json").read_text()).values(), key=lambda c: (-c["population"], c["geonameid"]))
    nearest = tree.nearest(shapely.points([(c["longitude"], c["latitude"]) for c in places]))
    regions, rows, english_regions, english_names = {}, [], [], []
    for c, area in zip(places, nearest):
        p = areas[area][1]
        region = (p.get("name_fr") or p.get("name") or "") if p["iso_a2"] == c["countrycode"] else ""
        name = c["name"]
        translated = french.get(c["geonameid"])
        # Natural Earth's identifiers are sometimes wrong: a translation counts only if GeoNames knows the name too.
        if not translated or key(translated) not in map(key, c["alternatenames"]): translated = name
        keys = list(dict.fromkeys(k for k in (key(translated), key(name)) if k))
        if not keys: continue
        number = regions.setdefault((c["countrycode"], region), len(regions))
        # Natural Earth writes "Pyrenees-Atlantic": French departments keep their own names.
        if number == len(english_regions): english_regions.append(region if c["countrycode"] == "FR" or not region else p.get("name_en") or p.get("name") or "")
        # GeoNames writes its own names in English, or as they are written there.
        if translated != name: english_names.append(f"{len(rows)}\t{name}")
        rows.append((translated.replace("\n", " "), "|".join(keys), round(c["latitude"] * 1e5), round(c["longitude"] * 1e5), number, c["population"]))
    out = bytearray(struct.pack(">ii", len(rows), len(regions)))
    for column in (2, 3, 5): out += struct.pack(f">{len(rows)}i", *(r[column] for r in rows))
    out += struct.pack(f">{len(rows)}h", *(r[4] for r in rows))
    for text in ("\n".join(f"{c}{r}" for c, r in regions), "\n".join(r[0] for r in rows), "\n".join(r[1] for r in rows)):
        data = text.encode()
        out += struct.pack(">i", len(data)) + data
    (OUT / "places.bin").write_bytes(out)
    # `places.bin` is in French. This file holds what reads differently in English: every region, then the towns by their number.
    (OUT / "english.txt").write_text("\n".join(english_regions) + "\n\t\n" + "\n".join(english_names), encoding="utf-8")
    print(len(rows), "places", len(regions), "regions", len(out), "bytes")


if __name__ == "__main__":
    from concurrent.futures import ProcessPoolExecutor
    with ProcessPoolExecutor(2) as pool:
        for job in [pool.submit(build_map), pool.submit(build_places)]: job.result()
