#!/usr/bin/env python3
"""Avisa si cambió un tarifario oficial: contenido de los PDF en uso, o PDF nuevos en las páginas que los publican.

  python3 tools/check_sources.py            compara con data/sources.json; termina con 1 si hay cambios
  python3 tools/check_sources.py --update   guarda el estado actual, después de revisar los cambios
"""
import hashlib, json, re, sys, urllib.parse, urllib.request
from concurrent.futures import ThreadPoolExecutor
from pathlib import Path

sys.path.insert(0, str(Path(__file__).resolve().parent))
from parse_tariffs import DOCS, ROOT

STATE = ROOT / "data/sources.json"
PAGES = ["https://concesiones.mop.gob.cl/peajes-y-porticos/", "https://www.vespucionorte.cl/Home/Tarifas",
         "https://www.tunelsancristobal.cl/Home/Tarifas", "https://www.autopistaruta78.cl/tarifas", "https://www.rutapass.cl/tarifas",
         "https://www.nuevaaconcagua.cl/tarifas/", "https://www.autopistalosandes.cl/tarifas/",
         "https://www.autopistaloslibertadores.cl/tarifas/", "https://www.litoralcentral.cl/tarifas/",
         "https://www.avo.cl/contenido/36/tarifas"]
# Páginas sin PDF: se comparan los montos y años que muestran
TEXT = ["https://rutamaipo.cl/tarifas/", "https://www.survias.cl/tarifas/", "https://www.rutaaraucania.cl/tarifas/",
        "https://rutaloa.cl/tarifas/", "https://www.autopistaruta78.cl/tarifas", "https://www.rutapass.cl/tarifas"]


def get(url):
    req = urllib.request.Request(urllib.parse.quote(url, safe=":/?&=%"), headers={"User-Agent": "Mozilla/5.0 (porticos-chile-tools)"})
    with urllib.request.urlopen(req, timeout=30) as r:
        return r.read()


def sources():
    urls = {d["url"] for d in DOCS} | {d.get("source", d["url"]) for d in DOCS}
    for f in (ROOT / "data/tariffs").glob("*/*.json"):
        d = json.loads(f.read_text())
        urls |= {d["source"]} if "source" in d else {c["source"] for c in d["concessions"].values()}
    return sorted(u for u in urls if u.lower().endswith(".pdf"))


def links(page, body):
    found = re.findall(r'(?:href|src)="([^"]+\.pdf)\s*"', body.decode("utf-8", "replace"), re.I)
    return sorted({urllib.parse.urljoin(page, u.strip()) for u in found if re.search(r"tarif|peaje|uploads/sites/4/20|LUN_", u, re.I)})


def prices(body):
    text = re.sub(r"(?s)<(script|style).*?</\1>|<[^>]+>", " ", body.decode("utf-8", "replace"))
    return sorted(set(re.findall(r"\$\s?\d[\d.,]*\d|Tarifas[^<\n]{0,30}20\d\d", text)))


def check(job):
    kind, url = job
    try:
        body = get(url)
        return kind, url, hashlib.sha256(body).hexdigest() if kind == "files" else links(url, body) if kind == "pages" else prices(body)
    except Exception as e:
        return kind, url, e


def main():
    old = json.loads(STATE.read_text()) if STATE.exists() else {}
    jobs = [("files", u) for u in sources()] + [("pages", u) for u in PAGES] + [("text", u) for u in TEXT]
    now, changes, failed = {"files": {}, "pages": {}, "text": {}}, [], []
    with ThreadPoolExecutor(8) as pool:
        for kind, url, value in pool.map(check, jobs):
            before = old.get(kind, {}).get(url)
            # Un sitio caído, o que respondió otra cosa, no es un cambio de tarifa
            if isinstance(value, Exception) or not value:
                failed.append(f"- {url}: {value if isinstance(value, Exception) else 'sin tarifas en la respuesta'}")
                if before:
                    now[kind][url] = before
                continue
            now[kind][url] = value
            if before is None or value == before:
                continue
            if kind == "files":
                changes.append(f"- Cambió el contenido: {url}")
            else:
                new = [v for v in value if v not in before]
                changes.append(f"- {url}\n  - nuevo: {', '.join(new[:12]) or 'nada'}\n  - ya no está: {', '.join([v for v in before if v not in value][:12]) or 'nada'}")
    if "--update" in sys.argv:
        STATE.write_text(json.dumps(now, ensure_ascii=False, indent=1) + "\n")
        print(f"Estado guardado: {sum(map(len, now.values()))} fuentes")
    elif changes:
        print("Cambiaron fuentes de tarifas:\n\n" + "\n".join(changes))
    if failed:
        print("\nNo se pudieron revisar:\n\n" + "\n".join(failed))
    return 1 if changes and "--update" not in sys.argv else 0


if __name__ == "__main__":
    sys.exit(main())
