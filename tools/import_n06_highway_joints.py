#!/usr/bin/env python3
"""Build the current N06 national IC point asset from MLIT's official 2025 archive."""
import html.parser
import json
import math
import os
import re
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

def repair_n06_mojibake_name(value):
    """Repair UTF-8 bytes that were incorrectly decoded as CP932 in N06 names."""
    text = str(value or "").strip()
    # Example: 大泉JCT/IC -> 螟ｧ豕雨CT/IC when UTF-8 is decoded as CP932.
    if not text or not re.search(r"[\uFF61-\uFF9F]|[螟蜈繧縺譁鮓蟲]", text):
        return text
    try:
        repaired = text.encode("cp932").decode("utf-8")
    except (UnicodeEncodeError, UnicodeDecodeError):
        return text
    if not repaired or repaired == text:
        return text
    if re.search(r"[\uFFFD\uFF61-\uFF9F]", repaired):
        return text
    if not re.search(r"[\u3040-\u30FF\u3400-\u9FFF]", repaired):
        return text
    return repaired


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


def n06_shapefile_encoding(source):
    """Choose the encoding that matches the archive's explicit subdirectory or .cpg."""
    normalized = [part.lower().replace("_", "-") for part in Path(source).parts]
    if any("utf-8" in part or "utf8" in part for part in normalized):
        return "UTF-8"
    if any("shift-jis" in part or "shiftjis" in part for part in normalized):
        return "CP932"
    cpg_path = Path(source).with_suffix(".cpg")
    if cpg_path.is_file():
        declared = cpg_path.read_text(encoding="ascii", errors="replace").strip()
        if declared:
            return declared
    return None


def select_joint_source(paths):
    """Prefer the UTF-8 distribution; otherwise respect the source list order."""
    candidates = [
        Path(candidate) for candidate in paths
        if Path(candidate).is_file()
        and "joint" in Path(candidate).stem.lower()
        and Path(candidate).suffix.lower() in (".shp", ".gml", ".xml")
    ]
    if not candidates:
        return None

    def encoding_priority(path):
        encoding = n06_shapefile_encoding(path)
        return 0 if encoding == "UTF-8" else 1 if encoding == "CP932" else 2

    # Stable sort retains archive order among files with the same encoding priority.
    return min(enumerate(candidates), key=lambda item: (encoding_priority(item[1]), item[0]))[1]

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


def escape_invalid_json_backslashes(text):
    """Escape only invalid backslashes inside JSON strings; preserve valid JSON escapes."""
    result = []
    index = 0
    in_string = False
    repaired = 0
    valid_simple_escapes = {'"', "\\", "/", "b", "f", "n", "r", "t"}
    while index < len(text):
        char = text[index]
        if char == '"':
            in_string = not in_string
            result.append(char)
            index += 1
            continue
        if in_string and char == "\\":
            next_char = text[index + 1] if index + 1 < len(text) else ""
            if next_char in valid_simple_escapes:
                result.extend((char, next_char))
                index += 2
                continue
            if (
                next_char == "u"
                and index + 5 < len(text)
                and all(ch in "0123456789abcdefABCDEF" for ch in text[index + 2:index + 6])
            ):
                result.append(text[index:index + 6])
                index += 6
                continue
            result.append("\\\\")
            repaired += 1
            index += 1
            continue
        result.append(char)
        index += 1
    return "".join(result), repaired


def load_n06_geojson(raw):
    """Parse OGR JSON, repairing literal backslashes found in legacy GIS strings."""
    content = decode_n06_geojson(raw)
    try:
        return json.loads(content)
    except json.JSONDecodeError:
        repaired_content, repaired_count = escape_invalid_json_backslashes(content)
        if repaired_count == 0:
            raise
        data = json.loads(repaired_content)
        print("Escaped", repaired_count, "unescaped backslash character(s) in N06 attributes")
        return data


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


def ogr_feature_to_record(feature):
    """Read only the three N06 attributes and point geometry from an OGR feature."""
    properties = {
        field: feature.GetField(field)
        for field in ("N06_014", "N06_018", "N06_019")
    }
    ogr_geometry = feature.GetGeometryRef()
    geometry = None
    if ogr_geometry is not None and ogr_geometry.GetGeometryName().upper().startswith("POINT"):
        geometry = {
            "type": "Point",
            "coordinates": [ogr_geometry.GetX(), ogr_geometry.GetY()]
        }
    return {"type": "Feature", "properties": properties, "geometry": geometry}


def load_n06_shapefile(source):
    """Read the N06 Point shapefile directly via GDAL; avoid fragile GeoJSON escaping."""
    try:
        from osgeo import gdal, ogr
    except ImportError as exc:
        raise RuntimeError("GDAL Python bindings (python3-gdal) are required") from exc

    # The official archive distributes both Shift-JIS and UTF-8 variants.
    # Select the encoding from that distribution folder instead of relying on
    # GDAL's ambiguous DBF auto-detection (which can yield invalid surrogates).
    encoding = n06_shapefile_encoding(source)
    gdal.SetConfigOption("SHAPE_ENCODING", encoding)
    print("N06 shapefile encoding:", encoding or "GDAL default detection")
    ogr.UseExceptions()
    dataset = ogr.Open(str(source), 0)
    if dataset is None:
        raise RuntimeError("GDAL could not open N06 Joint shapefile: " + str(source))
    layer = dataset.GetLayer(0)
    if layer is None:
        raise RuntimeError("N06 Joint shapefile contains no readable layer")
    features = [ogr_feature_to_record(feature) for feature in layer]
    dataset = None
    if not features:
        raise RuntimeError("N06 Joint shapefile contains no features")
    return {"type": "FeatureCollection", "features": features}


def main():
    OUT.parent.mkdir(parents=True, exist_ok=True)
    with tempfile.TemporaryDirectory() as temp:
        archive = Path(temp) / FILENAME
        unpack = Path(temp) / "unpacked"
        unpack.mkdir()
        download_archive(archive)
        extract_n06_archive_safely(archive, unpack)
        candidates = [
            path for path in unpack.rglob("*")
            if path.is_file()
            and "joint" in path.stem.lower()
            and path.suffix.lower() in (".shp", ".gml", ".xml")
        ]
        print("N06 Joint candidates in archive order:", [
            str(path.relative_to(unpack)) for path in candidates
        ])
        source = select_joint_source(candidates)
        if source is None:
            inventory = [str(path.relative_to(unpack)) for path in unpack.rglob("*") if path.is_file()]
            raise RuntimeError("Joint point layer was not found. Archive files: " + ", ".join(inventory[:100]))
        print("Using N06 Joint source:", source.relative_to(unpack))
        data = load_n06_shapefile(source)
        entries = {}
        for feature in data.get("features", []):
            props = feature.get("properties") or {}
            end_year = normalize_n06_code(props.get("N06_014"))
            if end_year != "9999":
                continue
            name = repair_n06_mojibake_name(
                props.get("N06_018") or props.get("地点名") or ""
            )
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
