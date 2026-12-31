#!/usr/bin/env python3
"""Regression tests for selecting the N06 Joint GIS layer from its archive."""
import importlib.util
import tempfile
import unittest
from pathlib import Path

SCRIPT = Path(__file__).with_name("import_n06_highway_joints.py")
SPEC = importlib.util.spec_from_file_location("import_n06_highway_joints", SCRIPT)
if SPEC is None or SPEC.loader is None:
    raise RuntimeError(f"Cannot load importer module from {SCRIPT}")
IMPORTER = importlib.util.module_from_spec(SPEC)
SPEC.loader.exec_module(IMPORTER)


class N06JointSourceSelectionTest(unittest.TestCase):
    def test_prefers_shapefile_over_xml_metadata_and_gml(self):
        with tempfile.TemporaryDirectory() as temp:
            root = Path(temp)
            metadata = root / "N06-25_Joint.xml"
            gml = root / "N06-25_Joint.gml"
            shape = root / "N06-25_Joint.shp"
            unrelated = root / "N06-25_Railway.shp"
            for path in (metadata, gml, shape, unrelated):
                path.touch()

            self.assertEqual(shape, IMPORTER.select_joint_source(
                [metadata, unrelated, gml, shape]
            ))

    def test_prefers_gml_when_no_shapefile_is_available(self):
        with tempfile.TemporaryDirectory() as temp:
            root = Path(temp)
            metadata = root / "N06-25_Joint.xml"
            gml = root / "N06-25_Joint.gml"
            metadata.touch()
            gml.touch()

            self.assertEqual(gml, IMPORTER.select_joint_source([metadata, gml]))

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


if __name__ == "__main__":
    unittest.main()
