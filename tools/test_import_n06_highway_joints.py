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
    def test_prefers_gml_over_shapefile_and_xml_metadata(self):
        with tempfile.TemporaryDirectory() as temp:
            root = Path(temp)
            metadata = root / "N06-25_Joint.xml"
            gml = root / "N06-25_Joint.gml"
            shape = root / "N06-25_Joint.shp"
            unrelated = root / "N06-25_Railway.shp"
            for path in (metadata, gml, shape, unrelated):
                path.touch()

            self.assertEqual(gml, IMPORTER.select_joint_source(
                [metadata, unrelated, shape, gml]
            ))

    def test_uses_shapefile_when_no_gml_is_available(self):
        with tempfile.TemporaryDirectory() as temp:
            root = Path(temp)
            metadata = root / "N06-25_Joint.xml"
            gml = root / "N06-25_Joint.gml"
            metadata.touch()
            gml.touch()

            self.assertEqual(metadata, IMPORTER.select_joint_source([metadata]))

    def test_falls_back_to_shapefile_when_gml_is_missing(self):
        with tempfile.TemporaryDirectory() as temp:
            root = Path(temp)
            metadata = root / "N06-25_Joint.xml"
            shape = root / "N06-25_Joint.shp"
            metadata.touch()
            shape.touch()

            self.assertEqual(shape, IMPORTER.select_joint_source([metadata, shape]))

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
