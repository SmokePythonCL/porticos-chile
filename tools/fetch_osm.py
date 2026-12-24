#!/usr/bin/env python3
"""Descarga pórticos, plazas de peaje y radares de Chile desde OSM, con la vía que los contiene.

El rumbo sale de la geometría de la vía: es el sentido real de circulación en ese nodo.
Uso: python3 tools/fetch_osm.py   ->  data/osm_tolls.json
"""
import json, math, sys, urllib.parse, urllib.request
from pathlib import Path

OUT = Path(__file__).resolve().parent.parent / "data/osm_tolls.json"
ENDPOINTS = ("https://overpass-api.de/api/interpreter", "https://overpass.private.coffee/api/interpreter")
QUERY = """[out:json][timeout:90];
area["ISO3166-1"="CL"][admin_level=2]->.cl;
(node["barrier"="toll_booth"](area.cl);node["highway"="toll_gantry"](area.cl);node["highway"="speed_camera"](area.cl);)->.n;
.n out body;
way(bn.n)[highway];out body geom;"""
# Vías vecinas: sirven para saber hasta dónde llega "estar bajo este pórtico"
AROUND = """[out:json][timeout:90];node(id:%s)->.n;
way(around.n:50)[highway~"^(motorway|trunk|primary|secondary|tertiary|unclassified|residential|service)(_link)?$"];out tags geom;"""
LANE_LIMIT = 24.0  # metros a cada lado si no hay otra vía paralela


def bearing(a, b):
    p1, p2, dl = math.radians(a["lat"]), math.radians(b["lat"]), math.radians(b["lon"] - a["lon"])
    y = math.sin(dl) * math.cos(p2)
    x = math.cos(p1) * math.sin(p2) - math.sin(p1) * math.cos(p2) * math.cos(dl)
    return round(math.degrees(math.atan2(y, x)) % 360, 1)


def fetch(query):
    body = urllib.parse.urlencode({"data": query}).encode()
    for url in ENDPOINTS:
        try:
            req = urllib.request.Request(url, data=body, headers={"User-Agent": "porticos-chile-tools/1.0"})
            with urllib.request.urlopen(req, timeout=100) as r:
                return json.load(r)["elements"]
        except Exception as e:
            print(f"{url}: {e}", file=sys.stderr)
    sys.exit("Overpass no respondió")


def clearance(n, heading, own, roads):
    """Metros a izquierda y derecha hasta la mitad de la vía paralela más cercana en el mismo sentido."""
    k, h = 111195.0, math.radians(heading)
    def rel(p):
        e, nn = (p["lon"] - n["lon"]) * k * math.cos(math.radians(n["lat"])), (p["lat"] - n["lat"]) * k
        return e * math.sin(h) + nn * math.cos(h), e * math.cos(h) - nn * math.sin(h)
    left = right = LANE_LIMIT
    for w in roads:
        if w["id"] in own:
            continue
        oneway = w["tags"].get("oneway") == "yes" or w["tags"]["highway"].startswith("motorway")
        for a, b in zip(w["geometry"], w["geometry"][1:]):
            (x1, s1), (x2, s2) = rel(a), rel(b)
            if (x1 < 0) == (x2 < 0) or (oneway and x1 > x2):
                continue
            side = s1 + (s2 - s1) * (-x1 / (x2 - x1))
            if 3 < abs(side) < 2 * LANE_LIMIT:
                if side < 0:
                    left = min(left, -side / 2)
                else:
                    right = min(right, side / 2)
    return [round(left, 1), round(right, 1)]


def main():
    elements = fetch(QUERY)
    nodes = {e["id"]: e for e in elements if e["type"] == "node"}
    ways = {}
    for w in (e for e in elements if e["type"] == "way"):
        for i, nid in enumerate(w["nodes"]):
            if nid not in nodes:
                continue
            g = w["geometry"]
            h = bearing(g[i - 1], g[i]) if i else bearing(g[0], g[1])
            t = w["tags"]
            if t.get("oneway") == "-1":
                h = round((h + 180) % 360, 1)
            oneway = t.get("oneway") in ("yes", "-1", "1") or t.get("highway") == "motorway"
            ways.setdefault(nid, []).append({
                "id": w["id"], "class": t["highway"], "ref": t.get("ref", ""), "name": t.get("name", ""),
                "destination": t.get("destination", ""), "oneway": oneway, "heading": h})
    ids = [str(i) for i, n in nodes.items() if n["tags"].get("highway") != "speed_camera"]
    roads = fetch(AROUND % ",".join(ids))
    out = []
    for nid, n in sorted(nodes.items()):
        t = n["tags"]
        kind = "camera" if t.get("highway") == "speed_camera" else "gantry" if t.get("highway") == "toll_gantry" else "booth"
        out.append({"id": nid, "kind": kind, "lat": n["lat"], "lon": n["lon"], "tags": t, "ways": ways.get(nid, [])})
        if kind != "camera" and nid in ways:
            near = [w for w in roads if any(abs(p["lat"] - n["lat"]) < 0.02 and abs(p["lon"] - n["lon"]) < 0.02 for p in w["geometry"])]
            out[-1]["clearance"] = clearance(n, ways[nid][0]["heading"], {w["id"] for w in ways[nid]}, near)
    OUT.write_text(json.dumps(out, ensure_ascii=False, indent=1) + "\n")
    print({k: sum(o["kind"] == k for o in out) for k in ("gantry", "booth", "camera")}, "->", OUT)


if __name__ == "__main__":
    main()
