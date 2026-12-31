#!/usr/bin/env python3
"""Import nationwide SA/PA point data from HighwayOrderedDS (CC BY-SA 3.0).

Some SA/PA coordinates are estimated from kilometre posts where direct
coordinates are unavailable. Keep this source attribution with the asset.
"""
import json
import math
import re
import urllib.request
import unicodedata
from pathlib import Path

SOURCE_URL = "https://raw.githubusercontent.com/yH3PO4/HighwayOrderedDS/main/data/highway_point.geojson"
REPOSITORY_URL = "https://github.com/yH3PO4/HighwayOrderedDS"
OUT = Path("app/src/main/assets/highway_sapa.json")

def strip_direction(name):
    return re.sub(
        r"[（(［【]\s*(?:上り|下り)(?:線|方向)?\s*[）)］】]\s*$|[\s　・／/]+(?:上り|下り)(?:線|方向)?\s*$|(?:上り|下り)(?:線|方向)?$",
        "",
        name,
    ).strip()

def infer_direction(name):
    normalized = unicodedata.normalize("NFKC", str(name or "").strip())
    normalized = re.sub(r"[\s　]+", "", normalized)
    if re.search(r"[（(［【]上り(?:線|方向)?[）)］】]$|上り(?:線|方向)?$", normalized):
        return "上り"
    if re.search(r"[（(［【]下り(?:線|方向)?[）)］】]$|下り(?:線|方向)?$", normalized):
        return "下り"
    return None

def normalize_direction(value):
    normalized = unicodedata.normalize(
        "NFKC", re.sub(r"[\s　]+", "", str(value or "").strip())
    ).lower()
    if normalized in ("上り", "上り線", "上り方向", "up", "upward", "ascending"):
        return "上り"
    if normalized in ("下り", "下り線", "下り方向", "down", "downward", "descending"):
        return "下り"
    return None

def parse_coordinates(coords):
    if not isinstance(coords, (list, tuple)) or len(coords) < 2:
        return None
    try:
        lon, lat = float(coords[0]), float(coords[1])
    except (TypeError, ValueError, OverflowError):
        return None
    if not math.isfinite(lon) or not math.isfinite(lat):
        return None
    if not (-180 <= lon <= 180 and -90 <= lat <= 90):
        return None
    return lon, lat


def classify(name):
    normalized = unicodedata.normalize("NFKC", strip_direction(name)).strip().upper()
    has_sa = normalized.endswith("サービスエリア") or re.search(
        r"(?<![A-Z])SA(?=$|\\s*[/／]|\\s*\\[\\d+\\])", normalized
    )
    has_pa = normalized.endswith("パーキングエリア") or re.search(
        r"(?<![A-Z])PA(?=$|\\s*[/／]|\\s*\\[\\d+\\])", normalized
    )
    # A shared label such as "SA/PA" does not identify either facility type.
    if has_sa and has_pa:
        return "REST_AREA"
    # The source appends linked interchange / bus-stop markers to many
    # real service areas (e.g. "PA/SIC", "SA/BS/SIC"). The standalone
    # SA/PA token is still authoritative unless both kinds are present.
    if has_pa:
        return "PA"
    if has_sa:
        return "SA"
    return "REST_AREA"
def main():
    request = urllib.request.Request(SOURCE_URL, headers={"User-Agent": "AlpineNavi-data-import/1.0"})
    with urllib.request.urlopen(request, timeout=60) as response:
        source = json.loads(response.read().decode("utf-8"))
    entries = {}
    for feature in source.get("features", []):
        props = feature.get("properties") or {}
        if str(props.get("is_SAPA", "0")).strip() not in ("1", "1.0", "True", "true"):
            continue
        name = str(props.get("name") or "").strip()
        geometry = feature.get("geometry") or {}
        if not name:
            continue
        coordinates = parse_coordinates(geometry.get("coordinates"))
        if coordinates is None:
            continue
        lon, lat = coordinates
        facility_type = classify(name)
        direction = normalize_direction(props.get("direction") or props.get("direction_ja")) or infer_direction(name)
        key = (name, direction, round(lon, 7), round(lat, 7))
        entries[key] = {
            "name": name,
            "road_name": str(props.get("road_name") or "").strip(),
            "direction": direction,
            "type": facility_type,
            "lon": lon,
            "lat": lat,
        }
    if not entries:
        raise RuntimeError("No nationwide SA/PA records found; refusing to create an empty asset")
    result = sorted(entries.values(), key=lambda item: (item["road_name"], item["name"], item["lon"]))
    OUT.parent.mkdir(parents=True, exist_ok=True)
    OUT.write_text(json.dumps({
        "source": REPOSITORY_URL,
        "license": "CC BY-SA 3.0",
        "note": "Supplemental nationwide data; some SA/PA coordinates are estimated from kilometre posts.",
        "count": len(result),
        "entries": result,
    }, ensure_ascii=False, separators=(",", ":")) + "\n", encoding="utf-8")
    counts = {kind: sum(1 for item in result if item["type"] == kind) for kind in ("SA", "PA", "REST_AREA")}
    print("Generated", OUT, "with", len(result), "SA/PA points:", counts)

if __name__ == "__main__":
    main()
