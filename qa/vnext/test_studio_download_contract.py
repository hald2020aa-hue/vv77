"""Static wiring checks; JVM tests cover pure page identity/concurrency helpers."""
from pathlib import Path
import unittest

ROOT = Path(__file__).resolve().parents[2]
BASE = ROOT / "app/src/main/java/eu/kanade/tachiyomi"

class StudioDownloadContract(unittest.TestCase):
    def test_receipt_is_destination_scoped_and_durable(self):
        receipt = (BASE / "data/download/ChapterPageResume.kt").read_text()
        down = (BASE / "data/download/Downloader.kt").read_text()
        self.assertIn('digestText("$destination\\u0000$chapterKey")', receipt)
        self.assertIn(".putString(prefix + pageNumber, receipt(identity, files)).commit()", receipt)
        self.assertIn("receipt.matches(page.number, initialIdentity, hashes)", down)
        self.assertIn("digestPage(file.openInputStream())", down)
        self.assertIn("receipt.remember(page.number, identity, savedHashes)", down)
        self.assertIn("receipt.finish()", down)

    def test_no_auth_retry_and_only_one_expired_url_refresh(self):
        down = (BASE / "data/download/Downloader.kt").read_text()
        self.assertIn("if (expired.code != 404 && expired.code != 410) throw expired", down)
        self.assertIn("freshUrl == imageUrl", down)
        self.assertIn("refreshed.size != download.pages?.size || fresh.url != page.url", down)
        self.assertIn("if (cause is CancellationException) throw cause", down)

    def test_network_restart_is_bounded(self):
        worker = (BASE / "data/download/DownloadJob.kt").read_text()
        self.assertIn("!networkCheck && !isStopped && hasPending && runAttemptCount < 5", worker)
        self.assertIn("downloadManager::isChapterPaused", worker)
        self.assertIn("Result.retry()", worker)

    def test_explicit_offline_translation_worker_and_cache_confirmation(self):
        worker = (BASE / "data/download/StudioOfflineChapterJob.kt").read_text()
        self.assertIn("ExistingWorkPolicy.KEEP", worker)
        self.assertIn("DownloadPageLoader(readerChapter", worker)
        self.assertNotIn("getPageList(", worker)
        self.assertIn("runAttemptCount < 12", worker)
        self.assertIn("ReaderTranslationEdits", worker)
        self.assertIn("cache.read(readerChapter, resolved)", worker)
        self.assertIn("saved == pages.size && status.failedPages == 0", worker)
        self.assertIn("createCancelPendingIntent(id)", worker)
        self.assertIn("prefs.incognitoMode().get()", worker)

    def test_live_ui_uses_real_bytes_and_bounded_retry_details(self):
        panel = (BASE / "ui/download/NeonDownloadPanel.kt").read_text()
        self.assertIn("row.download.pageFailures.collectAsState()", panel)
        self.assertIn("stats.savedBytes", panel)
        self.assertIn("stats.estimatedRemainingSeconds", panel)
        self.assertIn("onResume(row.download)", panel)

if __name__ == "__main__":
    unittest.main()
