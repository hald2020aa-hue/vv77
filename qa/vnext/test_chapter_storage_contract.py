"""Regression guards for the chapter/storage hotfix (source contract, not device tests)."""
from pathlib import Path
import unittest
ROOT = Path(__file__).resolve().parents[2]
CODE = ROOT / "app/src/main/java/eu/kanade/tachiyomi"

def source(path):
    return (CODE / path).read_text()

class ChapterStorageContractTest(unittest.TestCase):
    def test_document_tree_grant_and_destination(self):
        settings = source("ui/setting/SettingsDownloadController.kt")
        downloader = source("data/download/Downloader.kt")
        self.assertIn("Intent.ACTION_OPEN_DOCUMENT_TREE", settings)
        self.assertIn("data.flags and required", settings)
        self.assertIn("takePersistableUriPermission(uri, flags)", settings)
        self.assertIn("applyDirectory(uri.toString())", settings)
        self.assertNotIn("Environment.isExternalStorageManager()", downloader)
        self.assertIn("mangaDir.canWrite()", downloader)

    def test_folder_switch_does_not_mix_index_or_active_workers(self):
        manager = source("data/download/DownloadManager.kt")
        cache = source("data/download/DownloadCache.kt")
        self.assertIn("downloader.withStorageDeletion {", manager)
        self.assertIn("snapshot.location != preferences.downloadsDirectory().get()", cache)
        self.assertIn("mangaFiles.clear()", cache)

    def test_online_reader_not_blocked_by_bad_local_copy(self):
        chapter = source("ui/reader/loader/ChapterLoader.kt")
        self.assertIn("if (loader !is DownloadPageLoader || source !is HttpSource) throw e", chapter)
        self.assertIn("loader = HttpPageLoader(chapter, source)", chapter)

    def test_document_archive_and_cache_regressions(self):
        archive = source("ui/reader/loader/DownloadPageLoader.kt")
        cache = source("data/cache/ChapterCache.kt")
        self.assertIn('File.createTempFile("reader-chapter-", ".cbz", context.cacheDir)', archive)
        self.assertIn("chapterPath.openInputStream().use", archive)
        self.assertIn("temporaryArchive?.delete()", archive)
        self.assertIn("cacheSize.coerceIn(1, 20)", cache)
        self.assertIn("diskCache.setMaxSize(cacheBytes(it))", cache)
        self.assertNotIn("oldCache.close()", cache)

    def test_retry_refreshes_network_urls(self):
        downloader = source("data/download/Downloader.kt")
        reader = source("ui/reader/loader/HttpPageLoader.kt")
        self.assertNotIn("download.pages ?: run", downloader)
        self.assertIn("completeCache ?: source.getPageList(chapter.chapter)", reader)
        self.assertIn("ImageUtil.findImageType", reader)

if __name__ == "__main__":
    unittest.main()
