#!/usr/bin/env python3
"""Lee los tarifarios PDF de autopistas urbanas por posición y escribe data/tariffs/<concesión>/<desde>.json.

Las columnas (en px a 130 dpi) se verificaron a la vista contra cada PDF. Si la concesionaria cambia
el diseño, las comprobaciones fallan en vez de producir valores corridos. Requiere poppler (pdftotext).
"""
import html, json, re, subprocess, sys, urllib.request
from pathlib import Path

ROOT = Path(__file__).resolve().parent.parent
PDFS = ROOT / "data/pdf"
MOP = "https://concesiones.mop.gob.cl/uploads/sites/4/2026/"
PX = 130 / 72
MONEY = re.compile(r"^\$?(\d[\d.]*,\d\d)$")
RANGE = re.compile(r"(\d{1,2}:\d\d)\s*(?:-|–|a)\s*(\d{1,2}:\d\d)")
OP, PO, SN, NS = "O-P", "P-O", "S-N", "N-S"

CN = [(OP, "P0 P1 P2.1 P2.2 SB P3 EP EV P5 P6.1 P6.2 P9 P7 P8.0 P8.1"), (PO, "P8.3 P8.2 P8.1 P8.0 P7 P9 P6.2 P6.1 P5 P4 P3 P2.2 P2.1 P1 P0")]
VS = [(PO, "P1.3 P2.2 P3.4 P3.2 P4.3 P4.2 P5.4 P5.2"), (OP, "P5.1 P5.3 P4.1 P3.1 P3.3 P2.1 P1.1")]
VN = [(OP, "P15 P13 P11 P8 P6 P4 P2 P17"), (PO, "P1 P16 P3 P5 P7 P9 P10 P12 P14")]
AC1 = [(SN, "PA2 PA3 PA5 PA7 PA30 PA10 PA31 PA13 PA16 PA17"), (NS, "PA18 PA15 PA14 PA12 PA11 PA9 PA8 PA32 PA6 PA37 PA4 PA1")]
AC2 = [(SN, "PA19 PA21 PA23 PA25 PA28"), (NS, "PA29 PA26 PA24 PA22 PA20")]

# bandas: (x0, x1, tramo, días). "holiday" lo define cada concesión: no siempre equivale a domingo.
DOCS = [
    dict(id="costanera-norte", start="2026-07-01", end="2026-12-31", url=MOP + "07/COSTANERA-NORTE.pdf", money=(379, 826),
         tables=[dict(rows=CN, y=(290, 930), bands=[(826, 1153, "TBP", "weekday"), (1153, 1366, "TS", "weekday"),
                 (1366, 1518, "TBP", "saturday"), (1518, 1771, None, ""),  # "Horario fuera de punta": es la tarifa base
                 (1771, 1880, "TS", "saturday")])]),
    dict(id="costanera-norte", start="2027-01-01", end="2027-12-31", no_tag_factor=2.0, per_km=(112, 216, 327), money=(292, 663),
         url="https://web.costaneranorte.cl/wp-content/uploads/2026/12/CN_Aviso_Tarifas_2027.pdf",
         tables=[dict(rows=CN, y=(455, 1003), bands=[(663, 959, "TBP", "weekday"), (959, 1108, "TS", "weekday"),
                 (1108, 1208, "TBP", "saturday"), (1208, 1260, "TS", "saturday")])]),
    dict(id="vespucio-sur", start="2026-01-01", end="2026-12-31", url=MOP + "01/VESPUCIO-SUR.pdf", money=(334, 796), outlined_codes=True,
         tables=[dict(rows=VS, y=(300, 628), bands=[(796, 982, "TBP", "weekday"), (982, 1110, "TBP", "saturday"),
                 (1110, 1169, "TBP", "sunday holiday"), (1169, 1300, "TS", "weekday")])]),
    dict(id="vespucio-sur", start="2027-01-01", end="2027-12-31", no_tag_factor=2.0, per_km=(105.354, 210.708, 316.063), money=(265, 637),
         url="https://www.vespuciosur.cl/wp-content/uploads/2026/12/VS_Aviso_Tarifas_2027.pdf",
         tables=[dict(rows=VS, y=(420, 680), bands=[(637, 784, "TBP", "weekday"), (784, 883, "TS", "weekday"),
                 (883, 982, "TBP", "saturday"), (982, 1032, "TBP", "sunday holiday")])]),
    dict(id="vespucio-norte", start="2026-01-01", end="2026-12-31", url=MOP + "01/VESPUCIO-NORTE.pdf", money=(363, 762),
         # El de la concesionaria viene sin texto extraíble. Coincide con el del MOP salvo la punta de P7 y P9
         source="https://www.vespucionorte.cl/Content/AVN/pdfs/AVN_Tarifas2026-2.pdf",
         fixes={("P7", "10:30"): "10:00", ("P9", "10:30"): "10:00"}, no_tag_day=dict(light=5527, heavy=11054, trailer=16581),
         tables=[dict(rows=VN, y=(355, 658), bands=[(762, 938, "TBP", "weekday"), (938, 1065, "TBP", "saturday holiday"),
                 (1065, 1128, "TBP", "sunday"), (1128, 1258, "TS", "weekday")])]),
    dict(id="autopista-central", start="2026-01-01", end="2026-12-31", url=MOP + "03/AUTOPISTA-CENTRAL.pdf",
         columns=[433, 520, 609, 673, 761, 849, 919, 1007, 1078, 1148],
         tables=[dict(rows=AC1, y=(420, 892), bands=[(1148, 1447, "TS", "weekday"), (1447, 1932, "TBP", "weekday"),
                      (1932, 2031, "TBP", "saturday holiday"), (2031, 2125, "TBP", "sunday")]),
                 dict(rows=AC2, y=(1036, 1266), bands=[(1148, 1264, "TS", "weekday"), (1264, 1584, "TBP", "weekday"),
                      (1584, 1676, "TBP", "saturday holiday"), (1676, 1785, "TBP", "sunday")])]),
]


def words(url):
    PDFS.mkdir(parents=True, exist_ok=True)
    f = PDFS / url.rsplit("/", 1)[1]
    if not f.exists():
        req = urllib.request.Request(url, headers={"User-Agent": "Mozilla/5.0"})
        f.write_bytes(urllib.request.urlopen(req, timeout=30).read())
    x = subprocess.run(["pdftotext", "-l", "1", "-bbox", str(f), "-"], capture_output=True, text=True, check=True).stdout
    for m in re.finditer(r'xMin="([\d.]+)" yMin="([\d.]+)" xMax="([\d.]+)" yMax="([\d.]+)">(.*?)</word>', x):
        a, b, c, d = (float(v) * PX for v in m.groups()[:4])
        yield (a + c) / 2, (b + d) / 2, a, html.unescape(m[5])


def norm(t):
    h, m = t.split(":")
    return f"{int(h):02d}:{m}"


def amount(s):
    return float(MONEY.match(s)[1].replace(".", "").replace(",", "."))


def parse_table(doc, table, ws):
    y0, y1 = table["y"]
    ws = [w for w in ws if y0 - 6 <= w[1] <= y1 + 6]
    expected = [(d, c) for d, codes in table["rows"] for c in codes.split()]
    if doc.get("outlined_codes"):  # los códigos son trazos: una fila por cada valor TBFP
        first = doc["money"][0]
        ys = sorted(y for x, y, _, s in ws if MONEY.match(s) and first < x < first + 54)
        found = [c for _, c in expected]
    else:
        code = re.compile(r"^(PA|P)?\d+(\.\d+)?$|^(SB|EP|EV)$")
        left = min(x for x, _, _, s in ws if s in ("P0", "P1", "P15", "PA2", "PA19", "1.3"))
        col = sorted((y, a, s) for x, y, a, s in ws if abs(x - left) < 26 and (code.match(s) or s == "PA"))
        merged = []
        for y, _, s in col:  # "PA 32" viene en dos palabras
            if merged and abs(merged[-1][0] - y) < 5:
                merged[-1][1] += s
            else:
                merged.append([y, s])
        ys, found = [y for y, _ in merged], [s if s[0] in "PSE" else "P" + s for _, s in merged]
    assert len(ys) == len(expected) and found == [c for _, c in expected], f"filas inesperadas: {found}"

    rows = [[] for _ in ys]
    for w in ws:
        i = min(range(len(ys)), key=lambda k: abs(ys[k] - w[1]))
        if abs(ys[i] - w[1]) < 9.5:
            rows[i].append(w)
    out = []
    for (direction, code), row in zip(expected, rows):
        row.sort(key=lambda w: w[2])
        if "columns" in doc:
            c = doc["columns"]
            vals = [next((amount(s) for x, _, _, s in row if MONEY.match(s) and c[i] <= x < c[i + 1]), None) for i in range(9)]
        else:
            a, b = doc["money"]
            vals = [amount(s) if MONEY.match(s) else None for x, _, _, s in row
                    if a < x < b and (MONEY.match(s) or s in ("n/a", "-") or set(s) == {"-"})]
            assert len(vals) == 9, f"{doc['id']} {code}: {len(vals)} valores {vals}"
        stray = [s for x, _, _, s in row if x >= table["bands"][0][0] and ":" in s and not any(a <= x < b for a, b, *_ in table["bands"])]
        assert not stray, f"{doc['id']} {code}: horario fuera de las columnas {stray}"
        printed = sum(1 for x, _, _, s in row if x > (doc.get("columns") or doc["money"])[0] and MONEY.match(s))
        assert None not in vals[::3] and printed == 9 - vals.count(None), f"{doc['id']} {code}: {printed} precios impresos, leídos {vals}"
        slots = {}
        for a, b, tier, days in table["bands"]:
            text = " ".join(s for x, _, _, s in row if a <= x < b)
            for s, e in RANGE.findall(text):
                for day in days.split():
                    slots.setdefault(day, []).append([norm(s), norm(e), tier])
            assert len(re.findall(r"\d:\d\d", text)) == 2 * len(RANGE.findall(text)), f"{code}: horario ilegible '{text}'"
        # Un tramo horario sin precio publicado (PA37) no cambia la tarifa
        priced = {"TBP": vals[1], "TS": vals[2]}
        slots = {d: sorted(s for s in v if priced[s[2]] is not None) for d, v in slots.items()}
        rates = {k: [v for v in vals[i:i + 3]] for k, i in (("light", 0), ("heavy", 3), ("trailer", 6))}
        km = [w[3] for w in row if re.match(r"^\d,\d+$", w[3])]
        out.append(dict(code=code, direction=direction, rates=rates, slots={d: v for d, v in slots.items() if v}))
        if "per_km" in doc and km:
            for v, unit in zip(vals, doc["per_km"]):
                assert v is None or abs(v - float(km[0].replace(",", ".")) * unit) < 1.5, f"{code}: {v} != {km[0]} km x {unit}"
    return out


def main():
    for doc in DOCS:
        ws = list(words(doc["url"]))
        gantries = [g for t in doc["tables"] for g in parse_table(doc, t, ws)]
        for (code, start), fixed in doc.get("fixes", {}).items():
            hits = [s for g in gantries if g["code"] == code for v in g["slots"].values() for s in v if s[0] == start]
            assert len(hits) == 1, f"{doc['id']} {code}: la corrección {start} ya no aplica"
            hits[0][0] = fixed
        out = dict(concession=doc["id"], valid_from=doc["start"], valid_to=doc["end"], source=doc.get("source", doc["url"]),
                   no_tag_factor=doc.get("no_tag_factor"), **({"no_tag_day": doc["no_tag_day"]} if "no_tag_day" in doc else {}), gantries=gantries)
        f = ROOT / "data/tariffs" / doc["id"] / f"{doc['start']}.json"
        f.parent.mkdir(parents=True, exist_ok=True)
        text = json.dumps(out, ensure_ascii=False, indent=1)
        text = re.sub(r"\[\s+([^\[\]{}]*?)\s+\]", lambda m: "[" + re.sub(r"\s+", " ", m[1]) + "]", text)
        f.write_text(text + "\n")
        print(f"{f.relative_to(ROOT)}: {len(gantries)} pórticos")


if __name__ == "__main__":
    sys.exit(main())
