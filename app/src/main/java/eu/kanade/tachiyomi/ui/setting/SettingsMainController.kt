package eu.kanade.tachiyomi.ui.setting

import android.app.ActivityManager
import android.content.Intent
import android.view.Menu
import android.view.MenuInflater
import android.view.MenuItem
import androidx.core.content.getSystemService
import androidx.preference.PreferenceScreen
import com.bluelinelabs.conductor.Controller
import com.bluelinelabs.conductor.RouterTransaction
import com.bluelinelabs.conductor.changehandler.SimpleSwapChangeHandler
import eu.kanade.tachiyomi.BuildConfig
import eu.kanade.tachiyomi.R
import eu.kanade.tachiyomi.ui.home.StorageController
import eu.kanade.tachiyomi.ui.main.FloatingSearchInterface
import eu.kanade.tachiyomi.ui.more.AboutController
import eu.kanade.tachiyomi.ui.setting.search.SettingsSearchController
import eu.kanade.tachiyomi.ui.source.health.SourceHealthActivity
import eu.kanade.tachiyomi.ui.library.insights.LibraryInsightsActivity
import eu.kanade.tachiyomi.ui.download.center.DownloadCenterActivity
import eu.kanade.tachiyomi.util.system.getResourceColor
import eu.kanade.tachiyomi.util.view.activityBinding
import eu.kanade.tachiyomi.util.view.fadeTransactionHandler
import eu.kanade.tachiyomi.util.view.openInBrowser
import eu.kanade.tachiyomi.util.view.withFadeTransaction

class SettingsMainController :
    SettingsController(),
    FloatingSearchInterface {
    init {
        setHasOptionsMenu(true)
    }

    override fun setupPreferenceScreen(screen: PreferenceScreen) =
        with(screen) {
            titleRes = R.string.settings

            val tintColor = context.getResourceColor(R.attr.colorPrimary)

            preference {
                iconRes = R.drawable.ic_tune_24dp
                iconTint = tintColor
                titleRes = R.string.general
                summaryRes = R.string.mv_neon_summary_general
                onClick { navigateTo(SettingsGeneralController()) }
            }
            preference {
                iconRes = R.drawable.ic_appearance_outline_24dp
                iconTint = tintColor
                titleRes = R.string.appearance
                summaryRes = R.string.mv_neon_summary_appearance
                onClick { navigateTo(SettingsAppearanceController()) }
            }
            preference {
                iconRes = R.drawable.ic_library_outline_24dp
                iconTint = tintColor
                titleRes = R.string.library
                summaryRes = R.string.mv_neon_summary_library
                onClick { navigateTo(SettingsLibraryController()) }
            }
            preference {
                iconRes = R.drawable.ic_read_outline_24dp
                iconTint = tintColor
                titleRes = R.string.reader
                summaryRes = R.string.mv_neon_summary_reader
                onClick { navigateTo(SettingsReaderController()) }
            }
            if (BuildConfig.FLAVOR == "dev") preference {
                iconRes = R.drawable.ic_translate_24dp
                iconTint = tintColor
                titleRes = R.string.vnext_translation_settings
                summaryRes = R.string.vnext_translation_settings_summary
                onClick { navigateTo(SettingsTranslationController()) }
            }
            preference {
                iconRes = R.drawable.ic_file_download_24dp
                iconTint = tintColor
                titleRes = R.string.downloads
                summaryRes = R.string.mv_neon_summary_downloads
                onClick { navigateTo(SettingsDownloadController()) }
            }
            preference {
                iconRes = R.drawable.ic_file_download_24dp
                iconTint = tintColor
                titleRes = R.string.storage_inventory_settings
                summaryRes = R.string.mv_neon_summary_storage
                onClick { navigateTo(StorageController()) }
            }
            preference {
                iconRes = R.drawable.ic_file_download_24dp
                iconTint = tintColor
                titleRes = R.string.enhanced_download_center
                summaryRes = R.string.enhanced_download_center_info
                onClick { startActivity(Intent(context, DownloadCenterActivity::class.java)) }
            }
            preference {
                iconRes = R.drawable.ic_browse_outline_24dp
                iconTint = tintColor
                titleRes = R.string.browse
                summaryRes = R.string.mv_neon_summary_browse
                onClick { navigateTo(SettingsBrowseController()) }
            }
            preference {
                iconRes = R.drawable.ic_insights_24dp
                iconTint = tintColor
                titleRes = R.string.enhanced_library_insights
                summaryRes = R.string.enhanced_metrics_description
                onClick { startActivity(Intent(context, LibraryInsightsActivity::class.java)) }
            }
            preference {
                iconRes = R.drawable.ic_wifi_tethering_24dp
                iconTint = tintColor
                titleRes = R.string.enhanced_source_health
                summaryRes = R.string.enhanced_source_health_help
                onClick { startActivity(Intent(context, SourceHealthActivity::class.java)) }
            }
            preference {
                iconRes = R.drawable.ic_sync_24dp
                iconTint = tintColor
                titleRes = R.string.tracking
                summaryRes = R.string.mv_neon_summary_tracking
                onClick { navigateTo(SettingsTrackingController()) }
            }
            preference {
                iconRes = R.drawable.ic_backup_restore_24dp
                iconTint = tintColor
                titleRes = R.string.backup_and_restore
                summaryRes = R.string.mv_neon_summary_backup
                onClick { navigateTo(SettingsBackupController()) }
            }
            preference {
                iconRes = R.drawable.ic_security_24dp
                iconTint = tintColor
                titleRes = R.string.security
                summaryRes = R.string.mv_neon_summary_security
                onClick { navigateTo(SettingsSecurityController()) }
            }
            preference {
                iconRes = R.drawable.ic_code_24dp
                iconTint = tintColor
                titleRes = R.string.advanced
                summaryRes = R.string.mv_neon_summary_advanced
                onClick { navigateTo(SettingsAdvancedController()) }
            }
            preference {
                iconRes = R.drawable.ic_info_outline_24dp
                iconTint = tintColor
                titleRes = R.string.about
                summaryRes = R.string.mv_neon_summary_about
                onClick { navigateTo(AboutController()) }
            }
            this
        }

    override fun onCreateOptionsMenu(
        menu: Menu,
        inflater: MenuInflater,
    ) {
        inflater.inflate(R.menu.settings_main, menu)
        // Change hint to show global search.
        activityBinding?.searchToolbar?.searchQueryHint = applicationContext?.getString(R.string.search_settings)
    }

    override fun onOptionsItemSelected(item: MenuItem): Boolean {
        when (item.itemId) {
            R.id.action_help -> openInBrowser(URL_HELP)
        }
        return super.onOptionsItemSelected(item)
    }

    override fun onActionViewExpand(item: MenuItem?) {
        val isLowRam = activity?.getSystemService<ActivityManager>()?.isLowRamDevice == true
        router.pushController(
            RouterTransaction
                .with(SettingsSearchController())
                .pushChangeHandler(SimpleSwapChangeHandler(removesFromViewOnPush = isLowRam))
                .popChangeHandler(fadeTransactionHandler()),
        )
    }

    private fun navigateTo(controller: Controller) {
        router.pushController(controller.withFadeTransaction())
    }

    private companion object {
        private const val URL_HELP = "https://mihon.app/docs/guides/troubleshooting/"
    }
}
