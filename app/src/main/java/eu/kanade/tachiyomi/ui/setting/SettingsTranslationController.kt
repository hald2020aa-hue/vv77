package eu.kanade.tachiyomi.ui.setting

import android.content.Context
import android.content.SharedPreferences
import android.text.format.Formatter
import android.widget.SeekBar
import androidx.appcompat.app.AlertDialog
import androidx.preference.Preference
import androidx.preference.PreferenceGroup
import androidx.preference.PreferenceScreen
import eu.kanade.tachiyomi.R
import eu.kanade.tachiyomi.ui.reader.translation.ReaderArabicFont
import eu.kanade.tachiyomi.ui.reader.translation.ReaderLocalModelManager
import eu.kanade.tachiyomi.ui.reader.translation.ReaderModelDownload
import eu.kanade.tachiyomi.ui.reader.translation.ReaderTranslationBackground
import eu.kanade.tachiyomi.ui.reader.translation.ReaderTranslationMode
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
            titleRes = R.string.vnext_display_options
            preference {
                titleRes = R.string.vnext_display_mode
                val row = this
                fun current() = ReaderTranslationMode.fromStored(
                    prefs.getString(ReaderTranslationPrefs.DISPLAY_MODE, null), ReaderTranslationMode.SMART_REPLACE,
                )
                row.setSummary(current().labelRes)
                onClick {
                    val modes = ReaderTranslationMode.entries
                    AlertDialog.Builder(display)
                        .setTitle(R.string.vnext_display_mode)
                        .setSingleChoiceItems(modes.map { display.getString(it.labelRes) }.toTypedArray(), current().ordinal) { dialog, index ->
                            prefs.edit().putString(ReaderTranslationPrefs.DISPLAY_MODE, modes[index].name).apply()
                            row.setSummary(current().labelRes)
                            dialog.dismiss()
                        }.setNegativeButton(android.R.string.cancel, null).show()
                }
            }
            readerToggle(prefs, R.string.vnext_translate_show_button, ReaderTranslationPrefs.SHOW_BUTTON, true)
            readerToggle(prefs, R.string.vnext_translate_auto, ReaderTranslationPrefs.AUTO_TRANSLATE, false)
            preference {
                titleRes = R.string.vnext_translate_reset
                onClick {
                    prefs.edit().remove(ReaderTranslationPrefs.BUTTON_X).remove(ReaderTranslationPrefs.BUTTON_Y).apply()
                    message(display, R.string.vnext_translate_reset_done)
                }
            }
        }

        preferenceCategory {
            titleRes = R.string.vnext_typography
            switchPreference {
                titleRes = R.string.vnext_typography_serif
                isPersistent = false
                isChecked = ReaderArabicFont.fromStored(prefs.getString(ReaderTranslationPrefs.FONT_FAMILY, null)) == ReaderArabicFont.SERIF
                onChange { enabled ->
                    if (enabled !is Boolean) false else {
                        val font = if (enabled) ReaderArabicFont.SERIF else ReaderArabicFont.SYSTEM
                        prefs.edit().putString(ReaderTranslationPrefs.FONT_FAMILY, font.name).apply()
                        true
                    }
                }
            }
            readerToggle(prefs, R.string.vnext_typography_bold, ReaderTranslationPrefs.FONT_BOLD, false)
            readerToggle(prefs, R.string.vnext_typography_right, ReaderTranslationPrefs.FONT_ALIGN_RIGHT, false)
            readerPercentage(prefs, R.string.vnext_typography_size, ReaderTranslationPrefs.FONT_SCALE, 75..160, 100)
            readerPercentage(prefs, R.string.vnext_typography_spacing, ReaderTranslationPrefs.LINE_HEIGHT, 100..150, 100)
            preference {
                titleRes = R.string.vnext_background_title
                val row = this
                fun current() = ReaderTranslationBackground.fromStored(
                    prefs.getString(ReaderTranslationPrefs.BACKGROUND, null),
                )
                fun updateSummary() {
                    row.summary = display.getString(R.string.vnext_background_summary, display.getString(current().labelRes))
                }
                updateSummary()
                onClick {
                    val backgrounds = ReaderTranslationBackground.entries
                    AlertDialog.Builder(display)
                        .setTitle(R.string.vnext_background_title)
                        .setSingleChoiceItems(backgrounds.map { display.getString(it.labelRes) }.toTypedArray(), current().ordinal) { dialog, index ->
                            prefs.edit().putString(ReaderTranslationPrefs.BACKGROUND, backgrounds[index].name).apply()
                            updateSummary()
                            dialog.dismiss()
                        }.setNegativeButton(android.R.string.cancel, null).show()
                }
            }
            readerPercentage(prefs, R.string.vnext_typography_opacity, ReaderTranslationPrefs.OPACITY, 45..100, 83)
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

    private fun PreferenceGroup.readerToggle(prefs: SharedPreferences, label: Int, storedKey: String, default: Boolean) {
        switchPreference {
            titleRes = label
            isPersistent = false
            isChecked = prefs.getBoolean(storedKey, default)
            onChange { value ->
                if (value !is Boolean) false else {
                    prefs.edit().putBoolean(storedKey, value).apply()
                    true
                }
            }
        }
    }

    private fun PreferenceGroup.readerPercentage(
        prefs: SharedPreferences,
        label: Int,
        storedKey: String,
        values: IntRange,
        default: Int,
    ) {
        preference {
            titleRes = label
            val row = this
            val display = context
            fun current(): Int {
                val stored = prefs.getFloat(storedKey, default / 100f)
                return if (stored.isFinite()) kotlin.math.round(stored * 100f).toInt().coerceIn(values) else default
            }
            fun formatted() = display.getString(R.string.vnext_typography_percentage, current())
            row.summary = formatted()
            onClick {
                val slider = SeekBar(display).apply {
                    max = values.last - values.first
                    progress = current() - values.first
                    contentDescription = display.getString(label)
                }
                AlertDialog.Builder(display)
                    .setTitle(label)
                    .setView(slider)
                    .setPositiveButton(R.string.vnext_translation_save) { _, _ ->
                        prefs.edit().putFloat(storedKey, (values.first + slider.progress) / 100f).apply()
                        row.summary = formatted()
                    }.setNegativeButton(android.R.string.cancel, null).show()
            }
        }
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
