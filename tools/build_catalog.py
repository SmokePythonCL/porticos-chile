#!/usr/bin/env python3
"""Une OSM + tarifarios en el catálogo que usa la app y valida el resultado.

Un pórtico que no se puede asociar con certeza queda con tariff=null: la app lo muestra "sin tarifa confirmada".
"""
import json, math, re, sys
from pathlib import Path

ROOT = Path(__file__).resolve().parent.parent
OUT = ROOT / "android-app/app/src/main/assets/catalog.json"
NAMES = {"costanera-norte": "Costanera Norte", "vespucio-sur": "Vespucio Sur", "vespucio-norte": "Vespucio Norte",
         "autopista-central": "Autopista Central", "nororiente": "Autopista Nororiente",
         "san-cristobal": "Túnel San Cristóbal", "avo": "Vespucio Oriente (AVO)"}
NO_TAG = {"noTagFactor": "no_tag_factor", "noTagRound": "no_tag_round", "noTagDailyFee": "no_tag_daily_fee"}
WHEN = {"monday", "tuesday", "wednesday", "thursday", "friday", "saturday", "sunday", "eve", "first", "last", "long"}
LINK = {"motorway_link", "primary", "secondary", "trunk", "trunk_link"}

# Asignaciones revisadas una a una (id de nodo OSM -> concesión/punto)
EXPLICIT = {
    "ruta-68/troncal": [243646585, 5508725661, 9651968599, 9651968600, 6613063427, 6613063432, 9668288305, 9668288306],
    "ruta-68/lateral": [282392436, 303739936, 303743015, 4273727995, 256284942, 254521764, 294493344],
    "ruta-68/troncal-sur": [276093010, 294489553, 9721386231, 9721386232],
    "santiago-talca/troncal": [4249905414, 4503134946, 5008518142, 5008518144, 4896317049, 5463432177, 9438229387,
                               10282781463, 268896769, 1551964055, 10282827208, 10282827909],
    "santiago-talca/rio-maipo": [13743054369, 13743054399],
    "santiago-talca/gabriela": [6479098231, 6479098244], "santiago-talca/tocornal": [5516568781, 6518635362],
    "talca-chillan/troncal": [10282922112, 10282922113, 10282922114, 10282922115],
    "chillan-collipulli/troncal": [327815169, 327815183, 11620106553, 11620106554, 327686761, 327686771, 11620105900, 11620105901],
    "collipulli-temuco/troncal": [327802632, 1167950893, 327784037, 539094675],
    "temuco-rio-bueno/troncal": [1168823913, 1168824970, 1169043525, 1169043544],
    "rio-bueno-pto-montt/troncal": [1169173370, 1169173374], "rio-bueno-pto-montt/bypass": [267231332, 1887510312],
    "pto-montt-pargua/troncal": [2899137036, 2899137037], "pto-montt-pargua/trapen": [2963473313, 2972280091],
    "santiago-los-vilos/lampa": [1946795899, 1946795918, 6223443638, 6277890252],
    "santiago-los-vilos/las-vegas": [14115251521, 14115251522, 14115251545, 14115251546],
    "santiago-los-vilos/pichidangui": [1502159436, 1502159456, 14115636731, 14115636738],
    "santiago-los-vilos/el-melon": [289393693, 289394039, 9922542378, 9922542380],
    "santiago-los-vilos/lo-marcoleta": [6548823501, 6548823505], "santiago-los-vilos/buenaventura": [6122216578, 6548809057],
    "santiago-los-vilos/la-montana": [6615396126, 6615396127], "santiago-los-vilos/lo-pinto": [6615396115, 6615396116],
    "los-vilos-la-serena/troncal": [1450348598, 1450353534, 1970134247, 1970135049],
    "los-vilos-la-serena/lateral": [959025845, 959025978, 1001230974, 1975904302],
    "la-serena-vallenar/cachiyuyo": [3359418518, 4340572600], "la-serena-vallenar/punta-colorada": [4291821777, 4340554528],
    "vallenar-caldera/puerto-viejo": [1938951638, 1938951646], "vallenar-caldera/totoral": [1949636338, 1949636339],
    "antofagasta/ruta-1": [1919595942, 1919595943], "antofagasta/aeropuerto": [1975916928, 12413749923],
    "antofagasta/ruta-5": [3479601467, 3479601468], "iquique/ruta-1": [1573336768, 2281476484],
    "iquique/ruta-16": [6630779555, 6630779556], "rutas-del-loa/cerritos-bayos": [12050978848, 12050978852],
    "ruta-43/troncal": [4491781304, 5768578088], "ruta-60/quillota|E": [269817031], "ruta-60/quillota|W": [311548941],
    "ruta-60/panquehue|W": [6326595641], "ruta-60/panquehue|E": [6326595642],
    # El sentido de los laterales sale de la calzada de Ruta 60 a la que conecta su enlace
    "ruta-60/los-laureles|E": [411093652], "ruta-60/los-laureles|W": [2337678382],
    "ruta-60/san-isidro|W": [1462311530], "ruta-60/san-isidro|E": [1462325851],
    "ruta-60/la-palma|E": [2372472658], "ruta-60/la-palma|W": [2372472714],
    "ruta-60/monasterio|E": [2391019974], "ruta-60/monasterio|W": [2391020972],
    "ruta-60/quillota-poniente": [9714023298],
    "nogales-puchuncavi/nogales": [279071594, 10847869518, 10848061260, 10848061311],
    "nogales-puchuncavi/puchuncavi": [13382272800, 13382276201, 13382276202, 13382276203],
    "litoral-central/f-90|E": [2451587257], "litoral-central/f-94": [286405164], "litoral-central/f-962-g": [286402239], "litoral-central/las-cruces": [1438009145],
    "los-libertadores/chacabuco": [335639289],
    "los-libertadores/las-canteras": [267454369, 277060427, 9645902676, 9645902677],
    "los-libertadores/san-jose": [314200644], "los-libertadores/lateral": [277060582, 6114084131],
    "variante-melipilla/troncal": [889424786], "ruta-66/las-aranas": [12816390867], "ruta-66/san-pedro": [314199538],
    "concepcion-cabrero/huinanco": [5151082242, 5151082243], "concepcion-cabrero/puentes-negros": [5178799370, 6344317505],
    "itata/agua-amarilla": [267235510, 323201402, 4517994981, 4517994983], "itata/rafael": [1166158995, 1166159006],
    "itata/nueva-aldea": [538935918, 538935961],
    "interportuaria/troncal": [304476315, 6781610121], "nahuelbuta/renaico": [12152931945, 12152931946],
    "nahuelbuta/coihue": [12159040363, 12159040364], "nahuelbuta/santa-fe": [13056902351],
    "ruta-160/chivilingo": [3498336636, 3498336637], "ruta-160/pilpilco": [303534586, 2569095512],
    "puente-industrial/puente": [13073491026, 13073491027], "amb/portico": [6316909495],
    "ruta-78/T4|W": [12511401272],  # va hacia el sur en ese punto, pero es la calzada a San Antonio
}
# Casetas en vías de doble sentido cuya punta depende de hacia dónde se va: (hacia headings[0], al revés)
REVERSE = {2451587257: "f-90|W"}
EXPLICIT = {i: k for k, ids in EXPLICIT.items() for i in ids}

# Laterales de Ruta 5 Sur: (lat norte, lat sur, lon oeste, lon este)
LATERALS = [("santiago-talca", -33.70, -35.42, -71.45, -70.70), ("talca-chillan", -35.42, -36.60, -72.13, -71.60),
            ("chillan-collipulli", -36.60, -37.95, -72.43, -72.10), ("collipulli-temuco", -37.95, -39.10, -72.68, -72.30),
            ("temuco-rio-bueno", -39.10, -40.30, -73.00, -72.60), ("rio-bueno-pto-montt", -40.30, -41.45, -73.20, -72.90)]
# Peajes de otras rutas dentro de esos rectángulos, o cuya tarifa no está clara
UNCONFIRMED = {303535031, 2899126820, 2899136716, 8954761153, 310319125, 7027451707, 14005248469}


def urban_key(n):
    t, w = n["tags"], n["ways"][0]
    ref = t.get("ref", "").strip()
    road, lat, lon = w["name"], n["lat"], n["lon"]
    code = ref.split(" ")[0].replace("P0", "P", 1) if re.match(r"P0\d", ref) else ref.split(" ")[0]
    if ref == "P00":
        code = "P0"
    west_east = "P-O" if 0 < w["heading"] < 180 else "O-P"
    if ref.startswith("PC"):
        return "san-cristobal", ref.replace(" ", ""), None
    if code.startswith("PA"):
        return "autopista-central", code, None
    if re.match(r"P6[0-5]$", code):
        return "nororiente", code, None
    if w["ref"] == "78" and re.match(r"T\d+$", code):
        return "ruta-78", f"{code}|{'E' if west_east == 'P-O' else 'W'}", None
    if "Vespucio Sur" in road:
        return "vespucio-sur", code, None
    if "Vespucio Norte" in road or n["id"] == 13122129279:
        return "vespucio-norte", code, None
    if re.match(r"P(1\d\d|2\d\d)$", code):
        return "avo", code, None
    if n["kind"] == "gantry" and not ref and w["class"] == "motorway_link" and -33.436 < lat < -33.389 and -70.601 < lon < -70.573:
        return "avo", "", None  # pórtico AVO sin código en OSM
    if (("Costanera" in road or "Kennedy" in road) or w["class"] == "motorway_link") and -33.44 < lat < -33.36 and -70.80 < lon < -70.51 \
            and re.match(r"(P\d(\.\d)?|SB|EV|EP)$", code):
        return "costanera-norte", code, west_east
    return None


def dist(a, b):
    k = math.cos(math.radians(a["lat"]))
    return math.hypot((a["lat"] - b["lat"]) * 111195, (a["lon"] - b["lon"]) * 111195 * k)


def diff(a, b):
    return abs((a - b + 180) % 360 - 180)


def load_concessions():
    cons = {}
    add = lambda cid, name, p: cons.setdefault(cid, {"id": cid, "name": name, "periods": []})["periods"].append(p)
    for f in sorted((ROOT / "data/tariffs").glob("*/*.json")):
        d = json.loads(f.read_text())
        if f.parent.name == "interurbanas":
            for cid, c in d["concessions"].items():
                tar = {}
                for key, p in c["points"].items():
                    tar[key] = {k: p[k] for k in ("car", "moto", "heavy", "trailer")}
                    if "no_tag_factor" in p:
                        tar[key]["noTagFactor"] = p["no_tag_factor"]
                    peaks = c.get("peaks", {})
                    if rules := peaks.get(key) or peaks.get(key.rpartition("|")[2]):
                        tar[key]["peaks"] = rules
                    elif key in c.get("slots", {}):
                        tar[key]["slots"] = c["slots"][key]
                    elif len(p["car"]) > 1:
                        tar[key]["peakHoursUnknown"] = True
                per = {"from": c.get("valid_from", d["valid_from"]), "to": c.get("valid_to", d["valid_to"]), "source": c["source"], "tariffs": tar}
                per.update({k: c[j] for k, j in NO_TAG.items() if c.get(j)})
                if free := c.get("free_lateral"):
                    assert set(free["after"] + free["on"]) <= set(tar), f"{cid}: lateral gratis sobre un punto que no existe"
                    per["freeLateral"] = {"hours": free["hours"], "after": free["after"], "on": free["on"], "withoutTag": free.get("without_tag", False)}
                add(cid, c["name"], per)
            continue
        cid = d["concession"]
        per = {"from": d["valid_from"], "to": d["valid_to"], "source": d["source"]}
        per.update({k: d[j] for k, j in NO_TAG.items() if d.get(j)})
        for k, j in (("noTagDay", "no_tag_day"), ("noTagPass", "no_tag_pass")):
            if v := d.get(j):
                per[k] = {"car": v["light"], "moto": v["light"], "heavy": v["heavy"], "trailer": v["trailer"]}
        if cid == "avo":
            conv = lambda r: {"car": r["light"], "moto": r["light"], "heavy": r["heavy"], "trailer": r["trailer"]}
            per["tariffs"] = {"P110": {**conv(d["piramide"]), "slots": d["slots"]},
                              "per-km": {**conv(d["per_km"]), "slots": d["slots"]},
                              **{f"{p['entry']}>{p['exit']}": {**conv(p), "slots": d["slots"]} for p in d["pairs"]}}
        else:
            per["tariffs"] = {}
            for g in d["gantries"]:
                r = {"car": g["rates"]["light"], "moto": g["rates"].get("moto", g["rates"]["light"]),
                     "heavy": g["rates"]["heavy"], "trailer": g["rates"]["trailer"], "slots": g["slots"]}
                for k in ("car", "moto", "heavy", "trailer"):  # TBFP, TBP, TS; un tramo sin precio usa el anterior
                    v = r[k]
                    r[k] = [v[0], v[1] if v[1] is not None else v[0]] + ([v[2]] if v[2] is not None else [])
                key = f"{g['code']}|{g['direction']}" if cid == "costanera-norte" else g["code"]
                per["tariffs"][key] = r
        add(cid, NAMES[cid], per)
    return cons


def main():
    cons = load_concessions()
    gantries, cameras, skipped = [], [], []
    for n in json.loads((ROOT / "data/osm_tolls.json").read_text()):
        heads = sorted({w["heading"] for w in n["ways"]})
        two_way = any(not w["oneway"] for w in n["ways"])
        if n["kind"] == "camera":
            speed = re.match(r"\d+", n["tags"].get("maxspeed", ""))
            cameras.append({"id": n["id"], "lat": n["lat"], "lon": n["lon"], "maxSpeed": int(speed[0]) if speed else None,
                            "headings": [] if two_way else heads})
            continue
        cls = n["ways"][0]["class"] if n["ways"] else None
        if cls in (None, "service", "residential", "track", "unclassified"):
            skipped.append(n["id"])
            continue
        cid = key = None
        if n["id"] in EXPLICIT:
            cid, key = EXPLICIT[n["id"]].split("/")
        elif (u := urban_key(n)):
            cid, code, d = u
            key = f"{code}|{d}" if d else code
        elif n["id"] not in UNCONFIRMED and cls in LINK:
            for c, north, south, w, e in LATERALS:
                if south < n["lat"] <= north and w < n["lon"] < e:
                    cid, key = c, "lateral"
        code = key.split("|")[0] if cid in NAMES or cid == "ruta-78" else ""
        t = n["tags"]
        if code and not t.get("name") and " " in t.get("ref", ""):  # a veces el nombre viene dentro de "ref"
            t["name"] = t["ref"]
        name = re.sub(r"^((PA?)?\d[\d.]*|SB\b|EV\b)\s*-?\s*", "", t.get("name", "")).strip() if code else t.get("name", "")
        gantries.append({"id": n["id"], "lat": n["lat"], "lon": n["lon"], "headings": heads, "twoWay": two_way,
                         "clearance": n["clearance"], "concession": cid, "tariff": key, "code": code, "name": name})
        if n["id"] in REVERSE:
            gantries[-1]["reverse"] = REVERSE[n["id"]]

    # Una plaza puede tener varias casetas y un pórtico: se cobra una vez
    for g in gantries:
        fam = re.sub(r"^P8\.\d", "P8", g["tariff"]) if g["concession"] == "costanera-norte" else g["tariff"]
        reach = 4500 if fam == "las-vegas" else 1500
        same = lambda o: o.get("fam") == (g["concession"], fam) and dist(o, g) < reach and diff(o["headings"][0], g["headings"][0]) < 75
        urban = g["concession"] in NAMES and g["concession"] != "avo" and fam
        g["fam"] = (g["concession"], fam)
        g["plaza"] = f"{g['concession']}/{fam}" if urban else next((o["plaza"] for o in gantries if o is not g and "plaza" in o and same(o)), str(g["id"]))
    # Un pórtico sin nombre en OSM usa el de su plaza, o el del punto en el tarifario
    plaza_names = {g["plaza"]: g["name"] for g in gantries if g["name"]}
    points = {(c, k): p["name"] for f in (ROOT / "data/tariffs/interurbanas").glob("*.json")
              for c, d in json.loads(f.read_text())["concessions"].items() for k, p in d["points"].items()}
    for g in gantries:
        del g["fam"]
        g["name"] = g["name"] or plaza_names.get(g["plaza"]) or points.get((g["concession"], g["tariff"]), "")

    errors, used = [], set()
    for g in gantries:
        if not (-56 < g["lat"] < -17.4 and -76 < g["lon"] < -66.4):
            errors.append(f"{g['id']} fuera de Chile")
        if g["concession"] and g["concession"] != "avo":
            for key in filter(None, (g["tariff"], g.get("reverse"))):
                used.add((g["concession"], key))
                errors += [f"{g['id']}: {g['concession']}/{key} no está en {p['from']}" for p in cons[g["concession"]]["periods"] if key not in p["tariffs"]]
    nodes = {n["id"] for n in json.loads((ROOT / "data/osm_tolls.json").read_text())}
    errors += [f"{i}: asignado a {k}, pero ya no existe en OSM" for i, k in EXPLICIT.items() if i not in nodes]
    holidays = json.loads((ROOT / "data/holidays.json").read_text())
    years = {h[:4] for h in holidays}
    for c in cons.values():
        c["periods"].sort(key=lambda p: p["from"])
        for a, b in zip(c["periods"], c["periods"][1:]):
            if a["to"] >= b["from"]:
                errors.append(f"{c['id']}: los períodos {a['from']} y {b['from']} se solapan")
        for p in c["periods"]:
            if p["from"] > p["to"] or not {p["from"][:4], p["to"][:4]} <= years:
                errors.append(f"{c['id']} {p['from']}: vigencia inválida o sin feriados cargados")
            for key, t in p["tariffs"].items():
                for cls in ("car", "moto", "heavy", "trailer"):
                    if t[cls] != sorted(t[cls]):
                        errors.append(f"{c['id']}/{key} {cls}: tarifas no crecientes {t[cls]}")
                for r in t.get("peaks", []):
                    if r["on"] not in WHEN or not "00:00" <= r["from"] < r["to"] <= "24:00" or len(r.get("season", ["01-01"] * 2)) != 2:
                        errors.append(f"{c['id']}/{key}: punta inválida {r}")
                for day, slots in t.get("slots", {}).items():
                    for start, end, tier in slots:
                        if not "00:00" <= start < end <= "23:59":  # la app no maneja tramos que cruzan la medianoche
                            errors.append(f"{c['id']}/{key} {day}: horario inválido {start}-{end}")
                        if any(len(t[k]) < {"TBP": 2, "TS": 3}[tier] for k in ("car", "moto", "heavy", "trailer")):
                            errors.append(f"{c['id']}/{key} {day}: hay horario {tier} sin precio para alguna clase")
                    for a, b in zip(slots, slots[1:]):
                        if a[1] > b[0] and a[2] != b[2]:  # viene así en el PDF; la app cobra el tramo mayor
                            print(f"aviso: {c['id']}/{key} {day} {p['from']}: {a} se cruza con {b} en la fuente")
                        elif a[1] > b[0]:
                            errors.append(f"{c['id']}/{key} {day} {p['from']}: {a} se solapa con {b}")
    if errors:
        sys.exit("\n".join(errors))
    missing = [f"{c['id']}/{k}" for c in cons.values() for k in c["periods"][-1]["tariffs"]
               if c["id"] != "avo" and (c["id"], k) not in used]
    for cid, info in json.loads((ROOT / "data/no_tag.json").read_text()).items():
        cons[cid]["noTag"] = info
    cat = {"schema": 2, "holidays": holidays, "concessions": list(cons.values()), "gantries": gantries, "cameras": cameras}
    OUT.write_text(json.dumps(cat, ensure_ascii=False, separators=(",", ":")) + "\n")
    print(f"{len(gantries)} pórticos, {sum(g['concession'] is None for g in gantries)} sin tarifa confirmada, "
          f"{len(cameras)} radares, {len(skipped)} fuera de vía de peaje -> {OUT.stat().st_size // 1024} KB")
    print("Con tarifa pero sin nodo en OSM:", ", ".join(missing) or "ninguno")
    for g in gantries:
        if g["concession"] is None:
            print(f"  sin tarifa: {g['id']} {g['lat']:.3f},{g['lon']:.3f} {g['name']}")


if __name__ == "__main__":
    main()
