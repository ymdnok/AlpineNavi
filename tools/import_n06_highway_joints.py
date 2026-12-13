#!/usr/bin/env python3
"""Build the current N06 national IC point asset from MLIT's official 2025 archive."""
import html.parser
import json
import os
import re
import subprocess
import tempfile
import urllib.request
import urllib.parse
import zipfile
from pathlib import Path

PAGE = "https://nlftp.mlit.go.jp/ksj/gml/datalist/KsjTmplt-N06-2025.html"
FILENAME = "N06-25_GML.zip"
OUT = Path("app/src/main/assets/highway_joints.json")

class Links(html.parser.HTMLParser):
    def __init__(self):
        super().__init__()
        self.hrefs = []
    def handle_starttag(self, tag, attrs):
        for key, value in attrs:
            if key.lower() in ("href", "data-href", "data-url") and value:
                self.hrefs.append(value)

def download_archive(dest):
    request = urllib.request.Request(PAGE, headers={"User-Agent": "AlpineNavi-data-import/1.0"})
    with urllib.request.urlopen(request, timeout=30) as response:
        page = response.read().decode("utf-8", "replace")
    parser = Links()
    parser.feed(page)
    candidates = []
    for href in parser.hrefs:
        if FILENAME in href:
            candidates.append(urllib.parse.urljoin(PAGE, href))
    for match in re.findall(r'[^"\'<>\\s]*' + re.escape(FILENAME), page):
        candidates.append(urllib.parse.urljoin(PAGE, match))
    # Current KSJ directory convention; used only if the page's download control
    # does not expose its target as an ordinary link.
    candidates.append("https://nlftp.mlit.go.jp/ksj/gml/data/N06/N06-25/" + FILENAME)
    errors = []
    for url in dict.fromkeys(candidates):
        try:
            req = urllib.request.Request(url, headers={"User-Agent": "AlpineNavi-data-import/1.0"})
            with urllib.request.urlopen(req, timeout=60) as response, open(dest, "wb") as out:
                out.write(response.read())
            if zipfile.is_zipfile(dest) and os.path.getsize(dest) > 100_000:
                print("Downloaded official N06 archive:", url)
                return
            errors.append(url + " (not a valid ZIP)")
        except Exception as exc:
            errors.append(url + " (" + str(exc) + ")")
    raise RuntimeError("Could not download official N06 archive: " + "; ".join(errors))

def main():
    OUT.parent.mkdir(parents=True, exist_ok=True)
    with tempfile.TemporaryDirectory() as temp:
        archive = Path(temp) / FILENAME
        unpack = Path(temp) / "unpacked"
        unpack.mkdir()
        download_archive(archive)
        with zipfile.ZipFile(archive) as zf:
            zf.extractall(unpack)
        # Layer names are prefixed by dataset/year (for example N06-25_Joint.shp).
        sources = [path for path in unpack.rglob("*")
                   if path.is_file() and "joint" in path.stem.lower()
                   and path.suffix.lower() in (".shp", ".gml", ".xml")]
        if not sources:
            inventory = [str(path.relative_to(unpack)) for path in unpack.rglob("*") if path.is_file()]
            raise RuntimeError("Joint point layer was not found. Archive files: " + ", ".join(inventory[:100]))
        source = sources[0]
        geojson = Path(temp) / "joint.geojson"
        subprocess.run(["ogr2ogr", "-f", "GeoJSON", str(geojson), str(source)], check=True)
        data = json.loads(geojson.read_text(encoding="utf-8"))
        entries = {}
        for feature in data.get("features", []):
            props = feature.get("properties") or {}
            # N06 is a time-series dataset. Keep only records still in service;
            # otherwise old relocated/closed ICs and JCTs create duplicates and
            # can make route matching select obsolete coordinates.
            end_year = str(props.get("N06_014") or "").strip()
            if end_year != "9999":
                continue
            name = str(props.get("N06_018") or props.get("地点名") or "").strip()
            geom = feature.get("geometry") or {}
            coords = geom.get("coordinates") or []
            if not name or len(coords) < 2:
                continue
            # N06_019 identifies the connection type: 1=一般IC, 2=スマートIC,
            # 3=JCT, 4=その他. Use the official type code rather than requiring
            # the display name to end in "IC" (e.g. "与野" is a valid IC name).
            kind = str(props.get("N06_019") or "").strip()
            if kind:
                if kind not in ("1", "2", "3"):
                    continue
                facility_type = {"1": "IC", "2": "SMART_IC", "3": "JCT"}[kind]
            else:
                # Compatibility fallback for source exports without the type field.
                if re.search(r"(JCT|ジャンクション)", name, re.IGNORECASE):
                    facility_type = "JCT"
                elif re.search(r"(IC|インターチェンジ)$", name, re.IGNORECASE):
                    facility_type = "IC"
                else:
                    continue
            lon, lat = float(coords[0]), float(coords[1])
            if not (-180 <= lon <= 180 and -90 <= lat <= 90):
                continue
            entries[(facility_type, name, round(lon, 7), round(lat, 7))] = {
                "name": name, "type": facility_type, "lon": lon, "lat": lat
            }
        if not entries:
            raise RuntimeError("No named IC point records found in N06 Joint layer; refusing to create an empty asset")
        result = sorted(entries.values(), key=lambda item: (item["name"], item["lon"], item["lat"]))
        OUT.write_text(json.dumps({"source": "MLIT National Land Numerical Information N06 2025", "license": "CC BY 4.0", "count": len(result), "entries": result}, ensure_ascii=False, separators=(",", ":")) + "\n", encoding="utf-8")
        counts = {kind: sum(1 for item in result if item["type"] == kind) for kind in ("IC", "SMART_IC", "JCT")}
        print("Generated", OUT, "with", len(result), "highway joints:", counts)

if __name__ == "__main__":
    main()
