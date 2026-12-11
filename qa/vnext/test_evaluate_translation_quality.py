import tempfile
import unittest
from pathlib import Path

from evaluate_translation_quality import distance, normalize, read_index, score


class TranslationQualityTest(unittest.TestCase):
    def setUp(self):
        self.ref = {"a": {"script": "ja-vertical", "source": "ここで待って"},
                    "b": {"script": "en", "source": "Wait here."}}
        self.pred = {"a": {"ocr": "ここで\n待って", "arabic": "انتظر هنا."}}

    def test_missing_results_count_and_are_not_hidden_from_denominator(self):
        report = score(self.ref, self.pred)
        self.assertEqual(0, report["ja-vertical"]["ocr_character_error_rate"])
        self.assertEqual(1, report["en"]["ocr_character_error_rate"])
        self.assertEqual(1, report["overall"]["missing_ocr"])
        self.assertEqual(1, report["overall"]["missing_arabic"])
        self.assertIsNone(report["overall"]["arabic_fidelity_mean"])

    def test_human_review_does_not_claim_unreviewed_translations_are_good(self):
        human = {"a": {"fidelity": 4, "fluency": 3, "critical_error": False}}
        r = score(self.ref, self.pred, human)["overall"]
        self.assertEqual(1, r["reviews"])
        self.assertEqual(4, r["arabic_fidelity_mean"])
        self.assertEqual(3, r["arabic_fluency_mean"])
        with self.assertRaises(ValueError):
            score(self.ref, self.pred, {"b": human["a"]})

    def test_geometry_order_changes_are_visible_to_cer(self):
        self.assertGreater(distance("そうだよ。明日行こう。", "明日行こう。そうだよ。"), 0)
        self.assertEqual("か", normalize("か ", "ja-vertical"))
        self.assertEqual(1, distance("here", "her"))

    def test_rejects_unknown_and_duplicate_ids(self):
        with self.assertRaisesRegex(ValueError, "unknown"):
            score(self.ref, {"unmapped": {"ocr": "", "arabic": ""}})
        with tempfile.TemporaryDirectory() as folder:
            p = Path(folder) / "duplicate.jsonl"
            p.write_text('{"id":"a"}\n{"id":"a"}\n')
            with self.assertRaisesRegex(ValueError, "duplicate"):
                read_index(p)
