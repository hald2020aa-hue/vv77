package eu.kanade.tachiyomi.ui.setting

import android.content.Context
import android.text.format.Formatter
import androidx.appcompat.app.AlertDialog
import androidx.preference.Preference
import androidx.preference.PreferenceScreen
import eu.kanade.tachiyomi.R
import eu.kanade.tachiyomi.ui.reader.translation.ReaderLocalModelManager
import eu.kanade.tachiyomi.ui.reader.translation.ReaderModelDownload
import eu.kanade.tachiyomi.ui.reader.translation.ReaderTranslationPrefs
import eu.kanade.tachiyomi.ui.reader.translation.SourceTextLanguage
import eu.kanade.tachiyomi.ui.reader.translation.V9ChapterTranslationCache
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull

class SettingsTranslationController : SettingsController() {
    private var modelActionActive = false

    override fun setupPreferenceScreen(screen: PreferenceScreen): PreferenceScreen = with(screen) {
        titleRes = R.string.vnext_translation_settings
        val display = context
        val prefs = display.applicationContext.getSharedPreferences(ReaderTranslationPrefs.FILE, Context.MODE_PRIVATE)
        val cache = V9ChapterTranslationCache(display.applicationContext)

        preferenceCategory {
            titleRes = R.string.vnext_translation_settings
            infoPreference(R.string.vnext_translation_local_info)
            switchPreference {
                titleRes = R.string.vnext_reader_compact_seekbar
                summaryRes = R.string.vnext_reader_compact_seekbar_summary
                isPersistent = false
                isChecked = prefs.getBoolean(ReaderTranslationPrefs.COMPACT_READER, false)
                onChange { value ->
                    if (value !is Boolean) false
                    else { prefs.edit().putBoolean(ReaderTranslationPrefs.COMPACT_READER, value).apply(); true }
                }
            }
            preference {
                titleRes = R.string.vnext_translation_source_language
                val row = this
                fun current() = SourceTextLanguage.entries.firstOrNull { it.name == prefs.getString(ReaderTranslationPrefs.OCR_LANGUAGE, null) }
                    ?: SourceTextLanguage.AUTO
                row.summary = current().arabicName
                onClick {
                    val languages = SourceTextLanguage.entries
                    AlertDialog.Builder(display)
                        .setTitle(R.string.vnext_translation_source_language)
                        .setSingleChoiceItems(languages.map { it.arabicName }.toTypedArray(), languages.indexOf(current())) { dialog, index ->
                            prefs.edit().putString(ReaderTranslationPrefs.OCR_LANGUAGE, languages[index].name).apply()
                            row.summary = current().arabicName
                            dialog.dismiss()
                        }.setNegativeButton(android.R.string.cancel, null).show()
                }
            }
            preference {
                titleRes = R.string.vnext_translation_download_policy
                val row = this
                val labels = arrayOf(R.string.vnext_model_wifi, R.string.vnext_model_any, R.string.vnext_model_offline)
                fun selected() = ReaderModelDownload.fromStored(prefs.getString(ReaderTranslationPrefs.MODEL_DOWNLOAD, null))
                row.setSummary(labels[selected().ordinal])
                onClick {
                    AlertDialog.Builder(display).setTitle(R.string.vnext_translation_download_policy)
                        .setSingleChoiceItems(labels.map { display.getString(it) }.toTypedArray(), selected().ordinal) { dialog, index ->
                            prefs.edit().putString(ReaderTranslationPrefs.MODEL_DOWNLOAD, ReaderModelDownload.entries[index].name).apply()
                            row.setSummary(labels[index])
                            dialog.dismiss()
                        }.setNegativeButton(android.R.string.cancel, null).show()
                }
            }
        }

        preferenceCategory {
            titleRes = R.string.vnext_translation_model_management
            preference {
                titleRes = R.string.vnext_translation_model_management
                summaryRes = R.string.vnext_translation_model_manage_summary
                onClick {
                    runModelAction(display, this) {
                        val installed = ReaderLocalModelManager.installed()
                        if (!this@SettingsTranslationController.isAttached) return@runModelAction
                        val tags = ReaderLocalModelManager.tags
                        val labels = tags.map { tag ->
                            display.getString(R.string.vnext_translation_model_line, localizedLanguage(display, tag),
                                display.getString(if (tag in installed) R.string.vnext_model_installed else R.string.vnext_model_missing))
                        }.toTypedArray()
                        AlertDialog.Builder(display).setTitle(R.string.vnext_translation_model_management)
                            .setItems(labels) { _, index ->
                                val tag = tags[index]
                                val policy = ReaderModelDownload.fromStored(prefs.getString(ReaderTranslationPrefs.MODEL_DOWNLOAD, null))
                                val removing = tag in installed
                                if (!removing && policy == ReaderModelDownload.DOWNLOADED_ONLY) {
                                    message(display, R.string.vnext_model_enable_network)
                                } else {
                                    AlertDialog.Builder(display)
                                        .setTitle(localizedLanguage(display, tag))
                                        .setMessage(if (removing) R.string.vnext_model_remove_confirm else R.string.vnext_model_download_confirm)
                                        .setPositiveButton(if (removing) R.string.vnext_translation_remove else R.string.vnext_model_download) { _, _ ->
                                            runModelAction(display, this) {
                                                if (removing) ReaderLocalModelManager.delete(tag)
                                                else ReaderLocalModelManager.download(tag, policy)
                                                if (this@SettingsTranslationController.isAttached) message(display, if (removing) R.string.vnext_model_removed else R.string.vnext_model_ready)
                                            }
                                        }.setNegativeButton(android.R.string.cancel, null).show()
                                }
                            }.setNegativeButton(android.R.string.cancel, null).show()
                    }
                }
            }
            preference {
                titleRes = R.string.vnext_translation_cache
                summaryRes = R.string.vnext_translation_cache_summary
                val row = this
                onClick {
                    viewScope.launch {
                        val size = Formatter.formatShortFileSize(display, cache.bytesOnDisk())
                        if (!this@SettingsTranslationController.isAttached) return@launch
                        AlertDialog.Builder(display)
                            .setTitle(R.string.vnext_translation_cache)
                            .setMessage(display.getString(R.string.vnext_translation_clear_confirm, size))
                            .setPositiveButton(R.string.vnext_translation_remove) { _, _ ->
                                row.isEnabled = false
                                viewScope.launch {
                                    try {
                                        val failed = cache.clearTemporaryResults()
                                        if (this@SettingsTranslationController.isAttached) message(display,
                                            if (failed == 0) R.string.vnext_translation_cache_cleared else R.string.vnext_translation_cache_partial)
                                    } catch (e: CancellationException) {
                                        throw e
                                    } catch (_: Exception) {
                                        if (this@SettingsTranslationController.isAttached) message(display, R.string.vnext_translation_cache_partial)
                                    } finally {
                                        row.isEnabled = true
                                    }
                                }
                            }.setNegativeButton(android.R.string.cancel, null).show()
                    }
                }
            }
        }
        this
    }

    private fun runModelAction(context: Context, row: Preference, work: suspend () -> Unit) {
        if (modelActionActive) return
        modelActionActive = true
        val prior = row.summary
        row.isEnabled = false
        row.setSummary(R.string.vnext_model_working)
        viewScope.launch {
            try {
                val completed = withTimeoutOrNull(180_000L) { work(); true } ?: false
                if (!completed && this@SettingsTranslationController.isAttached) message(context, R.string.vnext_model_timeout)
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                if (this@SettingsTranslationController.isAttached) message(context, R.string.vnext_model_failed)
            } finally {
                row.summary = prior
                row.isEnabled = true
                modelActionActive = false
            }
        }
    }

    private fun localizedLanguage(context: Context, tag: String): String =
        java.util.Locale.forLanguageTag(tag).getDisplayLanguage(context.resources.configuration.locales[0])

    private fun message(context: Context, text: Int) {
        AlertDialog.Builder(context).setMessage(text).setPositiveButton(android.R.string.ok, null).show()
    }
}
