"""Source-contract regression tests for the independent AI Studio edition."""
from pathlib import Path
import unittest
ROOT = Path(__file__).resolve().parents[2]
CODE = ROOT / "app/src/main/java/eu/kanade/tachiyomi/ui/reader"
def read(path): return (CODE / path).read_text()
class StudioEditorContract(unittest.TestCase):
    def test_editor_preserves_source_and_uses_manual_store(self):
        reader=read("ReaderActivity.kt")
        self.assertIn("studioBubbles.saveGeometry", reader)
        self.assertIn("studioBubbles.saveManual", reader)
        self.assertIn("decodeStudioPreview(stream)", reader)
        self.assertIn("studioClip(span, bounds)",read("translation/StudioBubbleDraft.kt"))
    def test_provider_opt_in_private_mode_and_no_pixel_upload(self):
        provider=read("translation/StudioRemoteTranslation.kt")
        self.assertIn("!privateMode()",provider)
        self.assertIn("prefs.getBoolean(\"enabled\", false)",provider)
        self.assertIn("AndroidKeyStore",provider)
        self.assertIn("followRedirects(false)",provider)
        self.assertIn("preceding_context",provider)
        self.assertNotIn("image_url",provider)
        self.assertIn("studio_context_consent",read("ReaderActivity.kt"))
    def test_offline_export_does_not_write_original(self):
        export=read("translation/StudioCbzExporter.kt")
        self.assertIn("if (mask.spans.isEmpty()",export)
        self.assertIn("output.outputStream()",export)
        self.assertIn("page.open().use",export)
        self.assertIn("ActivityResultContracts.CreateDocument",read("ReaderActivity.kt"))
    def test_preview_package_separate_and_model_pinned(self):
        gradle=(ROOT/"app/build.gradle.kts").read_text()
        self.assertIn('getOrElse(true)',gradle)
        self.assertIn('if (studioPreview) ".studio"',gradle)
        self.assertIn("fetchStudioBalloonModel",gradle)
        self.assertIn("SHA256",(ROOT/"scripts/fetch_studio_balloon_model.py").read_text())
if __name__ == "__main__": unittest.main()
