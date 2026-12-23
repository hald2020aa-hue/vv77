package eu.kanade.tachiyomi.ui.reader.loader

import android.app.Application
import android.net.Uri
import com.hippo.unifile.UniFile
import eu.kanade.tachiyomi.data.database.models.Manga
import eu.kanade.tachiyomi.data.download.DownloadManager
import eu.kanade.tachiyomi.data.download.DownloadProvider
import eu.kanade.tachiyomi.source.Source
import eu.kanade.tachiyomi.source.model.Page
import eu.kanade.tachiyomi.ui.reader.model.ReaderChapter
import eu.kanade.tachiyomi.ui.reader.model.ReaderPage
import uy.kohesive.injekt.injectLazy
import java.io.File
import java.io.IOException
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive

/**
 * Loader used to load a chapter from the downloaded chapters.
 */
class DownloadPageLoader(
    private val chapter: ReaderChapter,
    private val manga: Manga,
    private val source: Source,
    private val downloadManager: DownloadManager,
    private val downloadProvider: DownloadProvider,
) : PageLoader() {
    // Needed to open input streams
    private val context: Application by injectLazy()

    private var zipPageLoader: ZipPageLoader? = null
    private var temporaryArchive: File? = null

    override fun recycle() {
        super.recycle()
        zipPageLoader?.recycle()
        temporaryArchive?.delete()
        temporaryArchive = null
    }

    /**
     * Returns the pages found on this downloaded chapter.
     */
    override suspend fun getPages(): List<ReaderPage> {
        val dbChapter = chapter.chapter
        val chapterPath = downloadProvider.findChapterDir(dbChapter, manga, source)
        return if (chapterPath?.isFile == true) {
            getPagesFromArchive(chapterPath)
        } else {
            getPagesFromDirectory()
        }
    }

    private suspend fun getPagesFromArchive(chapterPath: UniFile): List<ReaderPage> {
        // A document URI can refer to removable storage or a provider without a raw path.
        // ZipFile requires a seekable File, so stage that archive in app-private cache.
        val direct = chapterPath.filePath?.let(::File)?.takeIf { it.isFile && it.canRead() }
        val archive = direct ?: File.createTempFile("reader-chapter-", ".cbz", context.cacheDir).also { temp ->
            temporaryArchive = temp
            try {
                chapterPath.openInputStream().use { input ->
                    temp.outputStream().use { output ->
                        val buffer = ByteArray(64 * 1024)
                        while (true) {
                            currentCoroutineContext().ensureActive()
                            val count = input.read(buffer)
                            if (count < 0) break
                            output.write(buffer, 0, count)
                        }
                    }
                }
                if (temp.length() == 0L) throw IOException("Empty chapter archive")
            } catch (e: Throwable) {
                temp.delete()
                temporaryArchive = null
                throw e
            }
        }
        try {
            check(!isRecycled)
            val loader = ZipPageLoader(archive).also { zipPageLoader = it }
            return loader.getPages()
        } catch (e: Throwable) {
            zipPageLoader?.recycle()
            temporaryArchive?.delete()
            temporaryArchive = null
            throw e
        }
    }

    private fun getPagesFromDirectory(): List<ReaderPage> {
        val pages = downloadManager.buildPageList(source, manga, chapter.chapter)
        return pages.map { page ->
            ReaderPage(page.index, page.url, page.imageUrl, stream = {
                context.contentResolver.openInputStream(page.uri ?: Uri.EMPTY)!!
            }).apply {
                status = Page.State.READY
            }
        }
    }

    override suspend fun loadPage(page: ReaderPage) {
        zipPageLoader?.loadPage(page)
    }
}
