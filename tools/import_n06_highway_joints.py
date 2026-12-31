#!/usr/bin/env python3
"""Build the current N06 national IC point asset from MLIT's official 2025 archive."""
import html.parser
import json
import math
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
    for match in re.findall(r'[^"\'<>\s]*' + re.escape(FILENAME), page):
        candidates.append(urllib.parse.urljoin(PAGE, match))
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

def normalize_n06_code(value):
    """Normalize numeric GIS codes consistently across OGR integer/float output."""
    if value is None:
        return ""
    text = str(value).strip()
    if not text:
        return ""
    try:
        number = float(text)
        if number.is_integer():
            return str(int(number))
    except (TypeError, ValueError, OverflowError):
        pass
    return text


def select_joint_source(paths):
    """Prefer a concrete GIS geometry layer over XML metadata sidecars."""
    priority = {".shp": 0, ".gml": 1, ".xml": 2}
    candidates = [
        Path(path) for path in paths
        if Path(path).is_file()
        and "joint" in Path(path).stem.lower()
        and Path(path).suffix.lower() in priority
    ]
    return min(
        candidates,
        key=lambda path: (priority[path.suffix.lower()], path.as_posix().casefold()),
        default=None,
    )

def decode_n06_geojson(raw):
    """Decode OGR output from UTF-8 or the CP932 encoding used by MLIT GIS data."""
    try:
        return raw.decode("utf-8-sig")
    except UnicodeDecodeError:
        try:
            return raw.decode("cp932")
        except UnicodeDecodeError as exc:
            raise RuntimeError(
                "OGR GeoJSON output is neither valid UTF-8 nor CP932"
            ) from exc


def parse_n06_coordinates(coords):
    """Return a finite, in-range GeoJSON [longitude, latitude] pair."""
    if not isinstance(coords, (list, tuple)) or len(coords) < 2:
        return None
    try:
        lon, lat = float(coords[0]), float(coords[1])
    except (TypeError, ValueError, OverflowError):
        return None
    if not math.isfinite(lon) or not math.isfinite(lat):
        return None
    if not (-180.0 <= lon <= 180.0 and -90.0 <= lat <= 90.0):
        return None
    return lon, lat


def extract_n06_archive_safely(archive, destination):
    """Reject ZIP members that resolve outside the temporary extraction root."""
    destination = Path(destination)
    destination.mkdir(parents=True, exist_ok=True)
    root = destination.resolve()
    with zipfile.ZipFile(archive) as zf:
        for member in zf.infolist():
            target = (root / member.filename).resolve()
            try:
                target.relative_to(root)
            except ValueError as exc:
                raise RuntimeError(
                    "N06 archive contains a path outside the extraction directory: "
                    + member.filename
                ) from exc
        zf.extractall(root)


def main():
    OUT.parent.mkdir(parents=True, exist_ok=True)
    with tempfile.TemporaryDirectory() as temp:
        archive = Path(temp) / FILENAME
        unpack = Path(temp) / "unpacked"
        unpack.mkdir()
        download_archive(archive)
        extract_n06_archive_safely(archive, unpack)
        source = select_joint_source(unpack.rglob("*"))
        if source is None:
            inventory = [str(path.relative_to(unpack)) for path in unpack.rglob("*") if path.is_file()]
            raise RuntimeError("Joint point layer was not found. Archive files: " + ", ".join(inventory[:100]))
        geojson = Path(temp) / "joint.geojson"
        subprocess.run(["ogr2ogr", "-f", "GeoJSON", str(geojson), str(source)], check=True)
        data = json.loads(decode_n06_geojson(geojson.read_bytes()))
        entries = {}
        for feature in data.get("features", []):
            props = feature.get("properties") or {}
            end_year = normalize_n06_code(props.get("N06_014"))
            if end_year != "9999":
                continue
            name = str(props.get("N06_018") or props.get("地点名") or "").strip()
            geom = feature.get("geometry") or {}
            coordinates = parse_n06_coordinates(geom.get("coordinates"))
            if not name or coordinates is None:
                continue
            kind = normalize_n06_code(props.get("N06_019"))
            if kind:
                if kind not in ("1", "2", "3"):
                    continue
                facility_type = {"1": "IC", "2": "SMART_IC", "3": "JCT"}[kind]
            else:
                if re.search(r"(JCT|ジャンクション)", name, re.IGNORECASE):
                    facility_type = "JCT"
                elif re.search(r"(IC|インターチェンジ)$", name, re.IGNORECASE):
                    facility_type = "IC"
                else:
                    continue
            lon, lat = coordinates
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
