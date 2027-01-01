#!/usr/bin/env python3
"""Regression tests for the nationwide SA/PA asset importer."""
import importlib.util
import unittest
from pathlib import Path

SCRIPT = Path(__file__).with_name("import_highway_ordered_sapa.py")
SPEC = importlib.util.spec_from_file_location("import_highway_ordered_sapa", SCRIPT)
if SPEC is None or SPEC.loader is None:
    raise RuntimeError(f"Cannot load importer module from {SCRIPT}")
IMPORTER = importlib.util.module_from_spec(SPEC)
SPEC.loader.exec_module(IMPORTER)


class HighwayOrderedSapaImportTest(unittest.TestCase):
    def test_rejects_malformed_and_out_of_range_coordinates(self):
        self.assertEqual((139.0, 35.0), IMPORTER.parse_coordinates([139, 35]))
        self.assertIsNone(IMPORTER.parse_coordinates(None))
        self.assertIsNone(IMPORTER.parse_coordinates([139]))
        self.assertIsNone(IMPORTER.parse_coordinates(["not-a-number", 35]))
        self.assertIsNone(IMPORTER.parse_coordinates([float("nan"), 35]))
        self.assertIsNone(IMPORTER.parse_coordinates([181, 35]))
        self.assertIsNone(IMPORTER.parse_coordinates([139, 91]))

    def test_classifies_japanese_and_ascii_sa_pa_aliases(self):
        self.assertEqual("SA", IMPORTER.classify("狭山サービスエリア"))
        self.assertEqual("SA", IMPORTER.classify("狭山ＳＡ"))
        self.assertEqual("SA", IMPORTER.classify("狭山 SA"))
        self.assertEqual("PA", IMPORTER.classify("高坂パーキングエリア"))
        self.assertEqual("PA", IMPORTER.classify("高坂ＰＡ"))
        self.assertEqual("PA", IMPORTER.classify("高坂 PA"))

    def test_keeps_compound_or_ambiguous_names_unclassified(self):
        self.assertEqual("REST_AREA", IMPORTER.classify("海老名SA/PA"))
        self.assertEqual("REST_AREA", IMPORTER.classify("海老名ＰＡ／ＳＡ"))
        self.assertEqual("REST_AREA", IMPORTER.classify("海老名休憩施設"))
        self.assertEqual("REST_AREA", IMPORTER.classify("MUSA"))
        self.assertEqual("REST_AREA", IMPORTER.classify("KAMPA"))
        self.assertEqual("REST_AREA", IMPORTER.classify("PA access road"))
        self.assertEqual("REST_AREA", IMPORTER.classify("SA access road"))

    def test_classifies_sa_pa_with_linked_sic_bs_and_footnote_suffixes(self):
        self.assertEqual("PA", IMPORTER.classify("佐久平PA/SIC"))
        self.assertEqual("PA", IMPORTER.classify("三芳PA/SIC"))
        self.assertEqual("SA", IMPORTER.classify("多賀SA/BS/SIC"))
        self.assertEqual("PA", IMPORTER.classify("釈迦内PA[8]"))
        self.assertEqual("REST_AREA", IMPORTER.classify("海老名SA/PA/SIC"))

    def test_extracts_direction_before_classifying(self):
        self.assertEqual("上り", IMPORTER.infer_direction("狭山SA（上り）"))
        self.assertEqual("下り", IMPORTER.infer_direction("高坂PA 下り"))
        self.assertEqual("上り", IMPORTER.infer_direction("狭山SA（上り方向）"))
        self.assertEqual("下り", IMPORTER.infer_direction("高坂PA下り方向"))
        self.assertEqual("SA", IMPORTER.classify("狭山SA（上り方向）"))
        self.assertEqual("PA", IMPORTER.classify("高坂PA下り方向"))

    def test_normalizes_fullwidth_whitespace_and_direction_aliases(self):
        self.assertEqual("上り", IMPORTER.normalize_direction(" 上り　方向 "))
        self.assertEqual("上り", IMPORTER.normalize_direction("上り 方向"))
        self.assertEqual("下り", IMPORTER.normalize_direction(" 下り　線 "))
        self.assertEqual("下り", IMPORTER.normalize_direction("下り 線 "))
        self.assertEqual("上り", IMPORTER.normalize_direction("UP"))
        self.assertEqual("下り", IMPORTER.normalize_direction("descending"))

    def test_direction_is_removed_without_removing_facility_suffix(self):
        self.assertEqual("狭山SA", IMPORTER.strip_direction("狭山SA（上り方向）"))
        self.assertEqual("高坂PA", IMPORTER.strip_direction("高坂PA　下り"))
        self.assertEqual("下り", IMPORTER.infer_direction("高坂PA（下り）"))


if __name__ == "__main__":
    unittest.main()
