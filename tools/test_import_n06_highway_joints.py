#!/usr/bin/env python3
"""Regression tests for selecting the N06 Joint GIS layer from its archive."""
import importlib.util
import json
import tempfile
import unittest
import zipfile
from pathlib import Path

SCRIPT = Path(__file__).with_name("import_n06_highway_joints.py")
SPEC = importlib.util.spec_from_file_location("import_n06_highway_joints", SCRIPT)
if SPEC is None or SPEC.loader is None:
    raise RuntimeError(f"Cannot load importer module from {SCRIPT}")
IMPORTER = importlib.util.module_from_spec(SPEC)
SPEC.loader.exec_module(IMPORTER)


class N06JointSourceSelectionTest(unittest.TestCase):
    def test_preserves_archive_order_for_joint_layer_selection(self):
        with tempfile.TemporaryDirectory() as temp:
            root = Path(temp)
            shapefile = root / "Shift-JIS" / "N06-25_Joint.shp"
            xml = root / "N06-25_Joint.xml"
            gml = root / "N06-25_Joint.gml"
            for path in (shapefile, xml, gml):
                path.parent.mkdir(parents=True, exist_ok=True)
                path.touch()

            self.assertEqual(xml, IMPORTER.select_joint_source([xml, shapefile, gml]))
            self.assertEqual(shapefile, IMPORTER.select_joint_source([shapefile, xml, gml]))

    def test_prefers_utf8_n06_joint_source_over_shift_jis(self):
        with tempfile.TemporaryDirectory() as temp:
            root = Path(temp)
            shift_jis = root / "N06-25_GML" / "Shift-JIS" / "N06-25_Joint.shp"
            utf8 = root / "N06-25_GML" / "UTF-8" / "N06-25_Joint.shp"
            for path in (shift_jis, utf8):
                path.parent.mkdir(parents=True, exist_ok=True)
                path.touch()
            self.assertEqual(utf8, IMPORTER.select_joint_source([shift_jis, utf8]))
            self.assertEqual("CP932", IMPORTER.n06_shapefile_encoding(shift_jis))
            self.assertEqual("UTF-8", IMPORTER.n06_shapefile_encoding(utf8))

    def test_ignores_non_joint_files(self):
        with tempfile.TemporaryDirectory() as temp:
            root = Path(temp)
            unrelated = root / "N06-25_Railway.shp"
            metadata = root / "N06-25_Joint.xml"
            unrelated.touch()
            metadata.touch()

            self.assertEqual(metadata, IMPORTER.select_joint_source([unrelated, metadata]))

    def test_repairs_utf8_names_misdecoded_as_cp932(self):
        self.assertEqual("大泉JCT/IC", IMPORTER.repair_n06_mojibake_name("螟ｧ豕雨CT/IC"))
        self.assertEqual("鶴ヶ島JCT", IMPORTER.repair_n06_mojibake_name("鮓ｴ繝ｶ蟲ｶJCT"))
        self.assertEqual("大泉JCT/IC", IMPORTER.repair_n06_mojibake_name("大泉JCT/IC"))
        self.assertEqual("東京IC", IMPORTER.repair_n06_mojibake_name("東京IC"))

    def test_normalizes_numeric_codes_from_integer_and_float_gis_fields(self):
        self.assertEqual("9999", IMPORTER.normalize_n06_code(9999))
        self.assertEqual("9999", IMPORTER.normalize_n06_code(9999.0))
        self.assertEqual("2", IMPORTER.normalize_n06_code("2.0"))
        self.assertEqual("SMART_IC", IMPORTER.normalize_n06_code("SMART_IC"))
        self.assertEqual("", IMPORTER.normalize_n06_code(None))

    def test_returns_none_without_joint_geometry(self):
        with tempfile.TemporaryDirectory() as temp:
            root = Path(temp)
            unrelated = root / "N06-25_Railway.shp"
            unrelated.touch()

            self.assertIsNone(IMPORTER.select_joint_source([unrelated]))

    def test_decodes_utf8_and_cp932_ogr_geojson(self):
        utf8 = '{"features":[{"properties":{"name":"東名高速"}}]}'.encode("utf-8")
        cp932 = '{"features":[{"properties":{"name":"東名高速"}}]}'.encode("cp932")

        self.assertEqual(
            "東名高速",
            json.loads(IMPORTER.decode_n06_geojson(utf8))["features"][0]["properties"]["name"],
        )
        self.assertEqual(
            "東名高速",
            json.loads(IMPORTER.decode_n06_geojson(cp932))["features"][0]["properties"]["name"],
        )

    def test_loads_cp932_geojson_with_literal_backslash_in_name(self):
        source = r'{"features":[{"properties":{"name":"東名\枝"}}]}'
        data = IMPORTER.load_n06_geojson(source.encode("cp932"))
        self.assertEqual(r"東名\枝", data["features"][0]["properties"]["name"])

    def test_preserves_valid_json_backslash_escapes(self):
        source = r'{"name":"line\nnext"}'
        data = IMPORTER.load_n06_geojson(source.encode("utf-8"))
        self.assertEqual("line\nnext", data["name"])

    def test_ogr_feature_reader_keeps_only_required_fields_and_point_geometry(self):
        class FakePoint:
            def GetGeometryName(self):
                return "POINT"

            def GetX(self):
                return 139.123456

            def GetY(self):
                return 35.654321

        class FakeFeature:
            values = {
                "N06_014": 9999,
                "N06_018": "東名高速 東京IC",
                "N06_019": 1,
                "UNUSED_BROKEN_TEXT": r"legacy \\ malformed \" string"
            }

            def GetField(self, name):
                return self.values.get(name)

            def GetGeometryRef(self):
                return FakePoint()

        record = IMPORTER.ogr_feature_to_record(FakeFeature())
        self.assertEqual(
            {"N06_014": 9999, "N06_018": "東名高速 東京IC", "N06_019": 1},
            record["properties"]
        )
        self.assertEqual(
            {"type": "Point", "coordinates": [139.123456, 35.654321]},
            record["geometry"]
        )

    def test_ogr_feature_reader_rejects_non_point_geometry(self):
        class FakeGeometry:
            def GetGeometryName(self):
                return "POLYGON"

        class FakeFeature:
            def GetField(self, name):
                return None

            def GetGeometryRef(self):
                return FakeGeometry()

        record = IMPORTER.ogr_feature_to_record(FakeFeature())
        self.assertIsNone(record["geometry"])

    def test_rejects_invalid_n06_coordinates_without_raising(self):
        self.assertEqual((139.0, 35.0), IMPORTER.parse_n06_coordinates([139, 35]))
        self.assertIsNone(IMPORTER.parse_n06_coordinates(None))
        self.assertIsNone(IMPORTER.parse_n06_coordinates([139]))
        self.assertIsNone(IMPORTER.parse_n06_coordinates(["bad", 35]))
        self.assertIsNone(IMPORTER.parse_n06_coordinates([float("nan"), 35]))
        self.assertIsNone(IMPORTER.parse_n06_coordinates([139, float("inf")]))
        self.assertIsNone(IMPORTER.parse_n06_coordinates([181, 35]))
        self.assertIsNone(IMPORTER.parse_n06_coordinates([139, 91]))

    def test_rejects_zip_members_that_escape_the_extraction_root(self):
        with tempfile.TemporaryDirectory() as temp:
            root = Path(temp)
            archive = root / "malicious.zip"
            destination = root / "unpacked"
            with zipfile.ZipFile(archive, "w") as zf:
                zf.writestr("../outside.txt", "must not be extracted")

            with self.assertRaises(RuntimeError):
                IMPORTER.extract_n06_archive_safely(archive, destination)

            self.assertFalse((root / "outside.txt").exists())


if __name__ == "__main__":
    unittest.main()
