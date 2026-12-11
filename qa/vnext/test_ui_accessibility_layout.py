"""Static safeguards for the base, VNEXT and large-screen Android view resources."""
import unittest
from pathlib import Path
from xml.etree import ElementTree

SRC = Path(__file__).resolve().parents[2] / "app/src"
ANDROID = "{http://schemas.android.com/apk/res/android}"
APP = "{http://schemas.android.com/apk/res-auto}"


def view(path, view_id):
    return next(
        node for node in ElementTree.parse(SRC / path).getroot().iter()
        if node.get(ANDROID + "id") == f"@+id/{view_id}"
    )


class AccessibleLayoutContractTest(unittest.TestCase):
    def test_chapter_filter_row_keeps_one_target_in_every_layout(self):
        paths = [
            f"{flavor}/res/layout/{layout}.xml"
            for flavor in ("main", "dev")
            for layout in ("chapter_header_item", "manga_header_item")
        ] + ["main/res/layout-sw600dp-land/manga_header_item.xml"]
        for path in paths:
            with self.subTest(path=path):
                row, summary, icon = (view(path, id_) for id_ in ("chapter_layout", "filters_text", "filter_button"))
                self.assertEqual("48dp", row.get(ANDROID + "minHeight"))
                self.assertEqual("true", row.get(ANDROID + "focusable"))
                self.assertEqual("@string/sort_and_filter", row.get(ANDROID + "tooltipText"))
                self.assertEqual("no", icon.get(ANDROID + "importantForAccessibility"))
                self.assertEqual("end", summary.get(ANDROID + "ellipsize"))
                self.assertIsNone(summary.get(APP + "layout_constraintBaseline_toBaselineOf"))
                self.assertEqual("parent", summary.get(APP + "layout_constraintTop_toTopOf"))
                self.assertEqual("parent", summary.get(APP + "layout_constraintBottom_toBottomOf"))

    def test_search_retry_and_source_header_have_space_and_mirrored_chevron(self):
        for flavor in ("main", "dev"):
            path = f"{flavor}/res/layout/source_global_search_controller_card.xml"
            with self.subTest(flavor=flavor):
                title = view(path, "title_wrapper")
                message = view(path, "no_results")
                arrow = view(path, "title_more_icon")
                self.assertEqual("48dp", title.get(ANDROID + "minHeight"))
                self.assertEqual("48dp", message.get(ANDROID + "minHeight"))
                self.assertEqual("16dp", message.get(ANDROID + "paddingEnd"))
                self.assertEqual("no", arrow.get(ANDROID + "importantForAccessibility"))
                self.assertEqual("@drawable/ic_arrow_end_24dp", arrow.get(APP + "srcCompat"))
        arrow_asset = ElementTree.parse(SRC / "main/res/drawable/ic_arrow_end_24dp.xml").getroot()
        self.assertEqual("true", arrow_asset.get(ANDROID + "autoMirrored"))

    def test_download_options_are_not_announced_as_a_cover(self):
        for flavor in ("main", "dev"):
            res = f"{flavor}/res/layout"
            with self.subTest(flavor=flavor):
                menu = view(f"{res}/download_item.xml", "download_menu")
                tutorial_icon = view(f"{res}/download_swipe_tut_item.xml", "reorder")
                self.assertEqual("48dp", menu.get(ANDROID + "layout_width"))
                self.assertEqual("@string/options", menu.get(ANDROID + "contentDescription"))
                self.assertEqual("@string/options", menu.get(ANDROID + "tooltipText"))
                self.assertEqual("no", tutorial_icon.get(ANDROID + "importantForAccessibility"))
