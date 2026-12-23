package eu.kanade.tachiyomi.ui.reader

import android.annotation.SuppressLint
import android.app.Activity
import android.app.ActivityOptions
import android.app.assist.AssistContent
import android.content.ClipData
import android.content.Context
import android.content.Intent
import android.content.res.ColorStateList
import android.content.res.Configuration
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.ColorMatrix
import android.graphics.ColorMatrixColorFilter
import android.graphics.Paint
import android.graphics.drawable.BitmapDrawable
import android.graphics.drawable.LayerDrawable
import android.os.Build
import android.os.Bundle
import android.text.TextUtils
import android.text.style.DynamicDrawableSpan
import android.text.style.ImageSpan
import android.view.GestureDetector
import android.view.Gravity
import android.view.HapticFeedbackConstants
import android.view.InputDevice
import android.view.KeyEvent
import android.view.Menu
import android.view.MenuItem
import android.view.MotionEvent
import android.view.View
import android.view.ViewGroup
import android.view.Window
import android.view.WindowManager
import android.view.animation.AnimationUtils
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.TextView
import androidx.activity.BackEventCompat
import androidx.activity.result.contract.ActivityResultContracts
import androidx.activity.OnBackPressedCallback
import androidx.activity.viewModels
import androidx.coordinatorlayout.widget.CoordinatorLayout
import androidx.core.content.ContextCompat
import androidx.core.content.withStyledAttributes
import androidx.core.graphics.ColorUtils
import androidx.core.graphics.createBitmap
import androidx.core.graphics.drawable.toDrawable
import androidx.core.net.toUri
import androidx.core.text.buildSpannedString
import androidx.core.text.inSpans
import androidx.core.transition.addListener
import androidx.core.view.ViewCompat
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsCompat.Type.displayCutout
import androidx.core.view.WindowInsetsCompat.Type.navigationBars
import androidx.core.view.WindowInsetsCompat.Type.statusBars
import androidx.core.view.WindowInsetsCompat.Type.systemBars
import androidx.core.view.WindowInsetsCompat.Type.tappableElement
import androidx.core.view.WindowInsetsControllerCompat
import androidx.core.view.children
import androidx.core.view.isInvisible
import androidx.core.view.isVisible
import androidx.core.view.updateLayoutParams
import androidx.core.view.updatePadding
import androidx.core.view.updatePaddingRelative
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.repeatOnLifecycle
import androidx.vectordrawable.graphics.drawable.AnimatedVectorDrawableCompat
import androidx.window.layout.DisplayFeature
import androidx.window.layout.FoldingFeature
import androidx.window.layout.WindowInfoTracker
import com.davemorrissey.labs.subscaleview.SubsamplingScaleImageView
import com.google.android.material.bottomsheet.BottomSheetBehavior
import com.google.android.material.bottomsheet.BottomSheetDialog
import com.google.android.material.slider.Slider
import com.google.android.material.slider.SliderOrientation
import com.google.android.material.snackbar.Snackbar
import com.google.android.material.transition.platform.MaterialContainerTransform
import com.google.android.material.transition.platform.MaterialContainerTransformSharedElementCallback
import eu.kanade.tachiyomi.BuildConfig
import eu.kanade.tachiyomi.R
import eu.kanade.tachiyomi.data.database.models.Chapter
import eu.kanade.tachiyomi.data.database.models.Manga
import eu.kanade.tachiyomi.data.download.DownloadManager
import eu.kanade.tachiyomi.data.download.StudioOfflineChapterJob
import androidx.work.WorkManager
import uy.kohesive.injekt.Injekt
import uy.kohesive.injekt.api.get
import eu.kanade.tachiyomi.data.preference.asImmediateFlowIn
import eu.kanade.tachiyomi.data.preference.toggle
import eu.kanade.tachiyomi.data.track.TrackService
import eu.kanade.tachiyomi.databinding.ReaderActivityBinding
import eu.kanade.tachiyomi.source.model.Page
import eu.kanade.tachiyomi.ui.base.MaterialMenuSheet
import eu.kanade.tachiyomi.ui.base.activity.BaseActivity
import eu.kanade.tachiyomi.ui.main.MainActivity
import eu.kanade.tachiyomi.ui.main.SearchActivity
import eu.kanade.tachiyomi.ui.enhanced.adaptiveReaderBarWidth
import eu.kanade.tachiyomi.ui.reader.ReaderViewModel.SetAsCoverResult.AddToLibraryFirst
import eu.kanade.tachiyomi.ui.reader.ReaderViewModel.SetAsCoverResult.Error
import eu.kanade.tachiyomi.ui.reader.ReaderViewModel.SetAsCoverResult.Success
import eu.kanade.tachiyomi.ui.reader.model.ReaderChapter
import eu.kanade.tachiyomi.ui.reader.translation.NormalizedBubbleRect
import eu.kanade.tachiyomi.ui.reader.translation.OnDeviceChapterTranslator
import eu.kanade.tachiyomi.ui.reader.translation.ReaderModelDownload
import eu.kanade.tachiyomi.ui.reader.translation.ReaderTranslationPrefs
import eu.kanade.tachiyomi.ui.reader.translation.ReaderArabicFont
import eu.kanade.tachiyomi.ui.reader.translation.ReaderArabicTypography
import eu.kanade.tachiyomi.ui.reader.translation.ReaderTranslationBackground
import eu.kanade.tachiyomi.ui.reader.translation.ReaderTranslationMode
import eu.kanade.tachiyomi.ui.reader.translation.ReaderGlossaryEntry
import eu.kanade.tachiyomi.ui.reader.translation.ReaderTranslationEdits
import eu.kanade.tachiyomi.ui.reader.translation.StudioBubbleDraft
import eu.kanade.tachiyomi.ui.reader.translation.StudioRemoteTranslation
import eu.kanade.tachiyomi.ui.reader.translation.StudioExportPage
import eu.kanade.tachiyomi.ui.reader.translation.translateStudioCorrectedText
import eu.kanade.tachiyomi.ui.reader.translation.exportStudioCbz
import eu.kanade.tachiyomi.ui.reader.translation.StudioBubbleStore
import eu.kanade.tachiyomi.ui.reader.translation.StudioManualBubble
import eu.kanade.tachiyomi.ui.reader.translation.StudioBubbleEditorDialog
import eu.kanade.tachiyomi.ui.reader.translation.decodeStudioPreview
import eu.kanade.tachiyomi.ui.reader.translation.TranslatedTextBlock
import eu.kanade.tachiyomi.ui.reader.translation.normalizedBubbleRect
import eu.kanade.tachiyomi.ui.reader.translation.DialogueDirection
import eu.kanade.tachiyomi.ui.reader.translation.orderedDialogueIndices
import eu.kanade.tachiyomi.ui.reader.translation.SourceTextLanguage
import eu.kanade.tachiyomi.ui.reader.viewer.ReaderPageImageView
import eu.kanade.tachiyomi.ui.reader.model.ReaderPage
import eu.kanade.tachiyomi.ui.reader.model.ViewerChapters
import eu.kanade.tachiyomi.ui.reader.settings.FlashColor
import eu.kanade.tachiyomi.ui.reader.settings.OrientationType
import eu.kanade.tachiyomi.ui.reader.settings.PageLayout
import eu.kanade.tachiyomi.ui.reader.settings.ReaderBottomButton
import eu.kanade.tachiyomi.ui.reader.settings.ReadingModeType
import eu.kanade.tachiyomi.ui.reader.settings.TabbedReaderSettingsSheet
import eu.kanade.tachiyomi.ui.reader.viewer.BaseViewer
import eu.kanade.tachiyomi.ui.reader.viewer.pager.L2RPagerViewer
import eu.kanade.tachiyomi.ui.reader.viewer.pager.PagerViewer
import eu.kanade.tachiyomi.ui.reader.viewer.pager.R2LPagerViewer
import eu.kanade.tachiyomi.ui.reader.viewer.pager.VerticalPagerViewer
import eu.kanade.tachiyomi.ui.reader.viewer.webtoon.WebtoonViewer
import eu.kanade.tachiyomi.ui.security.SecureActivityDelegate
import eu.kanade.tachiyomi.ui.webview.WebViewActivity
import eu.kanade.tachiyomi.util.chapter.ChapterUtil.Companion.preferredChapterName
import eu.kanade.tachiyomi.util.storage.getUriCompat
import eu.kanade.tachiyomi.util.system.ThemeUtil
import eu.kanade.tachiyomi.util.system.contextCompatColor
import eu.kanade.tachiyomi.util.system.contextCompatDrawable
import eu.kanade.tachiyomi.util.system.dpToPx
import eu.kanade.tachiyomi.util.system.getBottomGestureInsets
import eu.kanade.tachiyomi.util.system.getResourceColor
import eu.kanade.tachiyomi.util.system.hasSideNavBar
import eu.kanade.tachiyomi.util.system.ignoredSystemInsets
import eu.kanade.tachiyomi.util.system.isBottomTappable
import eu.kanade.tachiyomi.util.system.isLTR
import eu.kanade.tachiyomi.util.system.isTablet
import eu.kanade.tachiyomi.util.system.launchIO
import eu.kanade.tachiyomi.util.system.launchNonCancellable
import eu.kanade.tachiyomi.util.system.launchUI
import eu.kanade.tachiyomi.util.system.materialAlertDialog
import eu.kanade.tachiyomi.util.system.openInBrowser
import eu.kanade.tachiyomi.util.system.rootWindowInsetsCompat
import eu.kanade.tachiyomi.util.system.spToPx
import eu.kanade.tachiyomi.util.system.toast
import eu.kanade.tachiyomi.util.system.withUIContext
import eu.kanade.tachiyomi.util.view.backgroundColor
import eu.kanade.tachiyomi.util.view.collapse
import eu.kanade.tachiyomi.util.view.doOnApplyWindowInsetsCompat
import eu.kanade.tachiyomi.util.view.expand
import eu.kanade.tachiyomi.util.view.hide
import eu.kanade.tachiyomi.util.view.isCollapsed
import eu.kanade.tachiyomi.util.view.isExpanded
import eu.kanade.tachiyomi.util.view.popupMenu
import eu.kanade.tachiyomi.util.view.snack
import eu.kanade.tachiyomi.widget.doOnEnd
import eu.kanade.tachiyomi.widget.doOnStart
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.collect
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.drop
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.flow.launchIn
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.merge
import kotlinx.coroutines.flow.onEach
import kotlinx.coroutines.flow.sample
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import timber.log.Timber
import java.io.File
import java.text.DecimalFormat
import java.text.DecimalFormatSymbols
import java.util.Collections
import java.util.Locale
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.roundToInt
import kotlin.time.Duration.Companion.milliseconds
import kotlin.time.Duration.Companion.seconds

/**
 * Activity containing the reader of Tachiyomi. This activity is mostly a container of the
 * viewers, to which calls from the view model or UI events are delegated.
 */
class ReaderActivity : BaseActivity<ReaderActivityBinding>() {
    val viewModel by viewModels<ReaderViewModel>()

    private val plusStore by lazy { eu.kanade.tachiyomi.ui.reader.plus.PlusReaderStore(applicationContext) }
    private var plusForeground = false
    private var plusPageJob: Job? = null
    private var plusObservedPage: ReaderPage? = null
    private var plusVisitStarted: Long? = null

    val scope = lifecycleScope

    /**
     * Viewer used to display the pages (pager, webtoon, ...).
     */
    var viewer: BaseViewer? = null
        private set

    /**
     * Whether the menu is currently visible.
     */
    var menuVisible = false
        private set

    private var neonPageIndicatorListener: android.view.ViewTreeObserver.OnPreDrawListener? = null

    /**
     * Whether the menu should stay visible.
     */
    private var menuTemporarilyVisible = false

    // V6 is deliberately opt-in. Only text is cached in memory; original images stay untouched.
    private val studioRemote by lazy { StudioRemoteTranslation(applicationContext) { plusPrivateMode() } }
    private val chapterTranslator by lazy {
        OnDeviceChapterTranslator(applicationContext, contextTranslator = studioRemote) { page, original, bubble ->
            !plusPrivateMode() && translationEdits.hasCorrections() &&
                translationCorrectionKey(page, original, bubble)?.let(translationEdits::correction) != null
        }
    }
    private var translationJob: Job? = null
    private var translatedPage: ReaderPage? = null
    private var translationBanner: TextView? = null
    private var translationShown = false
    private var lastTranslationLanguage: SourceTextLanguage? = null
    private val translationUiPrefs by lazy { getSharedPreferences(ReaderTranslationPrefs.FILE, MODE_PRIVATE) }


    private var coroutine: Job? = null

    private var flashJob: Job? = null
    private var flashTimesCalled = 0

    private var fromUrl = false

    /**
     * Configuration at reader level, like background color or forced orientation.
     */
    private var config: ReaderConfig? = null

    /**
     * Current Bottom Sheet on display, used to dismiss
     */
    private var bottomSheet: BottomSheetDialog? = null

    var sheetManageNavColor = false

    private var themeLightStatusBars = false

    private val wic by lazy { WindowInsetsControllerCompat(window, binding.root) }
    private var lastVis = false

    private var snackbar: Snackbar? = null

    private var intentPageNumber: Int? = null

    var isLoading = false

    private var lastShiftDoubleState: Boolean? = null
    private var indexPageToShift: Int? = null
    private var indexChapterToShift: Long? = null

    private var lastCropRes = 0
    var manuallyShiftedPages = false
        private set

    private var pendingVerticalSeekbarHeightUpdate = false

    private var didTransitionFromChapter = false
    private var visibleChapterRange = longArrayOf()
    private var backPressedCallback: OnBackPressedCallback? = null

    var isScrollingThroughPagesOrChapters = false

    /**
     * Whether the page seekbar's value is currently being changed by an active touch/mouse drag,
     * as opposed to a gamepad/keyboard adjustment. Used to limit haptic feedback to a pointer
     * drag, since that's the only one of these with a physical surface to actually feel it.
     */
    private var isPointerAdjustingSeekbar = false
    private var hingeGapSize = 0
        set(value) {
            field = value
            (viewer as? PagerViewer)?.config?.hingeGapSize = value
        }

    companion object {
        const val SHIFT_DOUBLE_PAGES = "shiftingDoublePages"
        const val SHIFTED_PAGE_INDEX = "shiftedPageIndex"
        const val SHIFTED_CHAP_INDEX = "shiftedChapterIndex"

        const val TRANSITION_NAME = "${BuildConfig.APPLICATION_ID}.TRANSITION_NAME"
        const val VISIBLE_CHAPTERS = "${BuildConfig.APPLICATION_ID}.VISIBLE_CHAPTERS"

        fun newIntent(
            context: Context,
            manga: Manga,
            chapter: Chapter,
        ): Intent {
            MainActivity.chapterIdToExitTo = 0L
            val intent = Intent(context, ReaderActivity::class.java)
            intent.putExtra("manga", manga.id)
            intent.putExtra("chapter", chapter.id)
            intent.addFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP)
            return intent
        }

        fun newIntentWithTransitionOptions(
            activity: Activity,
            manga: Manga,
            chapter: Chapter,
            sharedElement: View,
        ): Pair<Intent, Bundle?> {
            MainActivity.chapterIdToExitTo = 0L
            val intent = newIntent(activity, manga, chapter)
            intent.putExtra(TRANSITION_NAME, sharedElement.transitionName)
            val activityOptions =
                ActivityOptions.makeSceneTransitionAnimation(
                    activity,
                    sharedElement,
                    sharedElement.transitionName,
                )
            return intent to activityOptions.toBundle()
        }
    }

    /**
     * Called when the activity is created. Initializes the view model and configuration.
     */
    override fun onCreate(savedInstanceState: Bundle?) {
        SubsamplingScaleImageView.setPreferredBitmapConfig(Bitmap.Config.ARGB_8888)

        // Setup shared element transitions
        if (savedInstanceState == null && intent.extras?.getString(TRANSITION_NAME) != null) {
            window.requestFeature(Window.FEATURE_ACTIVITY_TRANSITIONS)
            findViewById<View>(android.R.id.content)?.let { contentView ->
                MainActivity.chapterIdToExitTo = 0L
                contentView.transitionName = intent.extras?.getString(TRANSITION_NAME)
                visibleChapterRange = intent.extras?.getLongArray(VISIBLE_CHAPTERS) ?: longArrayOf()
                didTransitionFromChapter = contentView.transitionName.contains("details chapter")
                setEnterSharedElementCallback(MaterialContainerTransformSharedElementCallback())
                window.sharedElementEnterTransition = buildContainerTransform(true)
                window.sharedElementReturnTransition = buildContainerTransform(false)
                // Postpone custom transition until manga ready
                postponeEnterTransition()
            }
        }

        super.onCreate(savedInstanceState)
        binding = ReaderActivityBinding.inflate(layoutInflater)
        setContentView(binding.root)
        translationShown = savedInstanceState?.getBoolean(::translationShown.name)
            ?: translationUiPrefs.getBoolean(ReaderTranslationPrefs.AUTO_TRANSLATE, false)
        if (BuildConfig.FLAVOR == "dev") setupReaderTranslateButton()
        withStyledAttributes(null, intArrayOf(android.R.attr.windowLightStatusBar)) {
            themeLightStatusBars = getBoolean(0, false)
        }
        setCutoutMode()

        wic.isAppearanceLightStatusBars = themeLightStatusBars
        wic.isAppearanceLightNavigationBars = themeLightStatusBars
        if (resources.getBoolean(R.bool.v4_neon_mode)) {
            binding.appBar.setBackgroundResource(R.drawable.enhanced_reader_nav_background)
        } else {
            binding.appBar.setBackgroundColor(contextCompatColor(R.color.surface_alpha))
        }
        // Preserve the enhanced reader panel's high-contrast surface in the development fork.
        if (BuildConfig.FLAVOR != "dev") {
            ViewCompat.setBackgroundTintList(
                binding.readerNav.root,
                ColorStateList.valueOf(contextCompatColor(R.color.surface_alpha)),
            )
        }

        backPressedCallback =
            object : OnBackPressedCallback(enabled = true) {
                override fun handleOnBackPressed() {
                    if (binding.chaptersSheet.root.sheetBehavior
                            .isExpanded()
                    ) {
                        binding.chaptersSheet.root.lastScale = binding.chaptersSheet.root.scaleX
                        binding.chaptersSheet.root.sheetBehavior
                            ?.collapse()
                    }
                    reEnableBackPressedCallBack()
                }

                override fun handleOnBackStarted(backEvent: BackEventCompat) {
                    if (binding.chaptersSheet.root.sheetBehavior
                            .isExpanded()
                    ) {
                        binding.chaptersSheet.root.sheetBehavior
                            ?.startBackProgress(backEvent)
                    }
                }

                override fun handleOnBackProgressed(backEvent: BackEventCompat) {
                    if (binding.chaptersSheet.root.sheetBehavior
                            .isExpanded()
                    ) {
                        binding.chaptersSheet.root.sheetBehavior
                            ?.updateBackProgress(backEvent)
                    }
                }

                override fun handleOnBackCancelled() {
                    if (binding.chaptersSheet.root.sheetBehavior
                            .isExpanded()
                    ) {
                        binding.chaptersSheet.root.sheetBehavior
                            ?.cancelBackProgress()
                    }
                }
            }
        onBackPressedDispatcher.addCallback(backPressedCallback!!)
        if (viewModel.needsInit()) {
            fromUrl = handleIntentAction(intent)
            if (!fromUrl) {
                val manga = intent.getLongExtra("manga", -1L)
                val chapter = intent.getLongExtra("chapter", -1L)
                if (manga == -1L || chapter == -1L) {
                    finish()
                    return
                }
                lifecycleScope.launchNonCancellable {
                    val initResult = viewModel.init(manga, chapter)
                    if (!initResult.getOrDefault(false)) {
                        val exception = initResult.exceptionOrNull() ?: IllegalStateException("Unknown err")
                        withUIContext {
                            setInitialChapterError(exception)
                        }
                    } else {
                        withUIContext {
                            SecureActivityDelegate.setSecure(this@ReaderActivity, viewModel.manga?.source)
                        }
                    }
                }
            } else {
                binding.pleaseWait.isVisible = true
            }
        }

        if (savedInstanceState != null) {
            menuVisible = savedInstanceState.getBoolean(::menuVisible.name)
            lastShiftDoubleState =
                savedInstanceState
                    .getBoolean(SHIFT_DOUBLE_PAGES)
                    .takeIf { savedInstanceState.containsKey(SHIFT_DOUBLE_PAGES) }
            indexPageToShift =
                savedInstanceState
                    .getInt(SHIFTED_PAGE_INDEX, Int.MIN_VALUE)
                    .takeIf { it != Int.MIN_VALUE }
            indexChapterToShift =
                savedInstanceState
                    .getLong(SHIFTED_CHAP_INDEX, Long.MIN_VALUE)
                    .takeIf { it != Long.MIN_VALUE }
            binding.readerNav.root.isInvisible = !menuVisible
        } else {
            binding.readerNav.root.isInvisible = true
        }

        binding.chaptersSheet.chaptersBottomSheet.setup(this)
        config = ReaderConfig()
        initializeMenu()

        preferences
            .incognitoMode()
            .asImmediateFlowIn(lifecycleScope) {
                SecureActivityDelegate.setSecure(this, viewModel.manga?.source)
            }
        reEnableBackPressedCallBack()

        viewModel.state
            .map { it.isLoadingAdjacentChapter }
            .distinctUntilChanged()
            .onEach(::setProgressDialog)
            .launchIn(lifecycleScope)

        viewModel.state
            .map { it.manga }
            .distinctUntilChanged()
            .filterNotNull()
            .onEach(::setManga)
            .launchIn(lifecycleScope)

        viewModel.state
            .map { it.viewerChapters }
            .distinctUntilChanged()
            .filterNotNull()
            .onEach(::setChapters)
            .launchIn(lifecycleScope)

        viewModel.eventFlow
            .onEach { event ->
                when (event) {
                    ReaderViewModel.Event.ReloadMangaAndChapters -> {
                        viewModel.manga?.let(::setManga)
                        viewModel.state.value.viewerChapters
                            ?.let(::setChapters)
                    }
                    ReaderViewModel.Event.ReloadViewerChapters -> {
                        viewModel.state.value.viewerChapters
                            ?.let(::setChapters)
                    }
                    is ReaderViewModel.Event.SetOrientation -> {
                        setOrientation(event.orientation)
                    }
                    is ReaderViewModel.Event.SavedImage -> {
                        onSaveImageResult(event.result)
                    }
                    is ReaderViewModel.Event.ShareImage -> {
                        onShareImageResult(event.file, event.page)
                    }
                    is ReaderViewModel.Event.SetCoverResult -> {
                        onSetAsCoverResult(event.result)
                    }
                    is ReaderViewModel.Event.ShareTrackingError -> {
                        showTrackingError(event.errors)
                    }
                }
            }.launchIn(lifecycleScope)

        lifecycleScope.launchUI {
            lifecycle.repeatOnLifecycle(Lifecycle.State.STARTED) {
                WindowInfoTracker
                    .getOrCreate(this@ReaderActivity)
                    .windowLayoutInfo(this@ReaderActivity)
                    .collect { newLayoutInfo ->
                        val hadOccludingHinge = hingeGapSize > 0
                        val detectedHinge = newLayoutInfo.displayFeatures
                            .filterIsInstance<FoldingFeature>()
                            .firstOrNull { feature ->
                                feature.occlusionType == FoldingFeature.OcclusionType.FULL &&
                                    feature.isSeparating &&
                                    feature.orientation == FoldingFeature.Orientation.VERTICAL
                            }
                        hingeGapSize = detectedHinge?.bounds?.width()?.coerceAtLeast(0) ?: 0
                        if (hingeGapSize > 0) {
                            binding.navLayout.updateLayoutParams<CoordinatorLayout.LayoutParams> {
                                gravity = Gravity.TOP or Gravity.CENTER
                                anchorGravity = Gravity.TOP or Gravity.CENTER
                                width = (binding.root.width - hingeGapSize) / 2 - 24.dpToPx
                            }
                            binding.chaptersSheet.root.updateLayoutParams<CoordinatorLayout.LayoutParams> {
                                gravity = Gravity.END
                                width = (binding.root.width - hingeGapSize) / 2
                            }
                            binding.pleaseWait.updateLayoutParams<CoordinatorLayout.LayoutParams> {
                                marginStart = binding.root.width / 2 + hingeGapSize
                            }
                        } else if (hadOccludingHinge) {
                            // Returning from a separating fold to a normal screen must restore
                            // the original layout. Otherwise the reader controls stay half width.
                            val verticalSeekbar = binding.readerNav.pageSeekbar.isVertical
                            binding.navLayout.updateLayoutParams<CoordinatorLayout.LayoutParams> {
                                width = if (verticalSeekbar) {
                                    ViewGroup.LayoutParams.WRAP_CONTENT
                                } else {
                                    if (resources.getBoolean(R.bool.v4_neon_mode)) adaptiveReaderBarWidth(binding.root.width, false, 600.dpToPx, 720.dpToPx, 16.dpToPx) else ViewGroup.LayoutParams.MATCH_PARENT
                                }
                                gravity = if (verticalSeekbar) Gravity.TOP else Gravity.TOP or Gravity.CENTER_HORIZONTAL
                                anchorGravity =
                                    if (verticalSeekbar) {
                                        Gravity.TOP or if (preferences.readerVerticalSeekbarDockLeft().get()) {
                                            Gravity.LEFT
                                        } else {
                                            Gravity.RIGHT
                                        }
                                    } else {
                                        Gravity.TOP
                                    }
                            }
                            binding.chaptersSheet.root.updateLayoutParams<CoordinatorLayout.LayoutParams> {
                                width = ViewGroup.LayoutParams.MATCH_PARENT
                                gravity = Gravity.BOTTOM
                            }
                            binding.pleaseWait.updateLayoutParams<CoordinatorLayout.LayoutParams> {
                                marginStart = 0
                            }
                        }
                    }
            }
        }
    }

    /**
     * Called when the activity is destroyed. Cleans up the viewer, configuration and any view.
     */
    override fun onDestroy() {
        plusForeground = false
        stopPlusPageObserver()
        neonPageIndicatorListener?.let { listener ->
            if (binding.root.viewTreeObserver.isAlive) binding.root.viewTreeObserver.removeOnPreDrawListener(listener)
        }
        neonPageIndicatorListener = null
        super.onDestroy()
        translationJob?.cancel()
        translationUpdatesJob?.cancel()
        translationBanner?.let { (it.parent as? ViewGroup)?.removeView(it) }
        translationBanner = null
        viewer?.destroy()
        binding.chaptersSheet.chaptersBottomSheet.adapter = null
        viewer = null
        config = null
        bottomSheet?.dismiss()
        bottomSheet = null
        snackbar?.dismiss()
        snackbar = null
    }

    /**
     * Called when the activity is saving instance state. Current progress is persisted if this
     * activity isn't changing configurations.
     */
    override fun onSaveInstanceState(outState: Bundle) {
        outState.putBoolean(::menuVisible.name, menuVisible)
        outState.putBoolean(::translationShown.name, translationShown)
        (viewer as? PagerViewer)?.let { pViewer ->
            val config = pViewer.config
            if (config.doublePages) {
                outState.putBoolean(SHIFT_DOUBLE_PAGES, config.shiftDoublePage)
            }
            if (config.shiftDoublePage && config.doublePages) {
                pViewer.getShiftedPage()?.let {
                    outState.putInt(SHIFTED_PAGE_INDEX, it.index)
                    outState.putLong(SHIFTED_CHAP_INDEX, it.chapter.chapter.id ?: 0L)
                }
            }
        }
        viewModel.onSaveInstanceState()
        super.onSaveInstanceState(outState)
    }

    /**
     * Called when the options menu of the binding.toolbar is being created. It adds our custom menu.
     */
    override fun onCreateOptionsMenu(menu: Menu): Boolean {
        menuInflater.inflate(R.menu.reader, menu)
        menu.findItem(R.id.action_studio_context)?.isVisible = BuildConfig.FLAVOR == "dev"
        menu.findItem(R.id.action_studio_export)?.isVisible = BuildConfig.FLAVOR == "dev"
        menu.findItem(R.id.action_studio_offline)?.isVisible = BuildConfig.FLAVOR == "dev"
        // Dev-only presentation of the same nine V9 translation MenuItems.
        // The standard variant keeps Android's native reader overflow unchanged.
        if (resources.getBoolean(R.bool.v4_neon_mode)) {
            NeonReaderTranslationMenu.attach(binding.toolbar, menu) { item ->
                onOptionsItemSelected(item)
            }
        }
        return true
    }

    override fun onPrepareOptionsMenu(menu: Menu): Boolean {
        val splitItem = menu.findItem(R.id.action_shift_double_page)
        splitItem?.isVisible = ((viewer as? PagerViewer)?.config?.doublePages ?: false) && !canShowSplitAtBottom()
        binding.chaptersSheet.shiftPageButton.isVisible = ((viewer as? PagerViewer)?.config?.doublePages ?: false) && canShowSplitAtBottom()
        updateSums()
        (viewer as? PagerViewer)?.config?.let { config ->
            val icon =
                ContextCompat.getDrawable(
                    this,
                    if ((!config.shiftDoublePage).xor(
                            viewer is R2LPagerViewer,
                        )
                    ) {
                        R.drawable.ic_page_previous_outline_24dp
                    } else {
                        R.drawable.ic_page_next_outline_24dp
                    },
                )
            splitItem?.icon = icon
            binding.chaptersSheet.shiftPageButton.icon = icon
        }
        setBottomNavButtons(preferences.pageLayout().get())
        (binding.toolbar.background as? LayerDrawable)?.let { layerDrawable ->
            val isDoublePage = splitItem?.isVisible ?: false
            // The standard reader uses these ripple layers; themed toolbars may omit them.
            // Preserve the themed background and only adjust layers that actually exist.
            layerDrawable.findDrawableByLayerId(R.id.layer_full_width)?.alpha = if (!isDoublePage) 255 else 0
            layerDrawable.findDrawableByLayerId(R.id.layer_one_item)?.alpha = if (isDoublePage) 255 else 0
        }
        return super.onPrepareOptionsMenu(menu)
    }

    private fun canShowSplitAtBottom(): Boolean =
        if (preferences.readerBottomButtons().isNotSet()) {
            isTablet()
        } else {
            ReaderBottomButton.ShiftDoublePage.isIn(preferences.readerBottomButtons().get())
        }

    fun setBottomNavButtons(pageLayout: Int) {
        val isDoublePage =
            pageLayout == PageLayout.DOUBLE_PAGES.value ||
                (pageLayout == PageLayout.AUTOMATIC.value && (viewer as? PagerViewer)?.config?.doublePages ?: false)
        binding.chaptersSheet.doublePage.icon =
            ContextCompat.getDrawable(
                this,
                when {
                    isDoublePage -> R.drawable.ic_book_open_variant_24dp
                    (viewer as? PagerViewer)?.config?.splitPages == true -> R.drawable.ic_book_open_split_24dp
                    else -> R.drawable.ic_single_page_24dp
                },
            )
        binding.readerNav.toggleSpread.isVisible = viewer is PagerViewer && !binding.readerNav.pageSeekbar.isVertical
        binding.readerNav.toggleSpread.isSelected = isDoublePage
        binding.readerNav.toggleSpread.alpha = if (isDoublePage) 1f else 0.65f
        with(binding.readerNav) {
            listOf(leftPageText, rightPageText).forEach {
                it.updateLayoutParams<ViewGroup.MarginLayoutParams> {
                    val isCurrent = (viewer is R2LPagerViewer && !binding.readerNav.pageSeekbar.isVertical).xor(it === leftPageText)
                    width = if (isDoublePage && isCurrent) 48.spToPx else 32.spToPx
                }
            }
        }
    }

    /**
     * Re-evaluates whether the current manga's reading mode should use a vertical seekbar
     * and applies the resulting layout to the nav bar.
     */
    private fun reapplyVerticalSeekbarLayout() {
        updateNavBarOrientation(wantsVerticalSeekbar())
    }

    // Only flips orientation if the size-gated result actually differs from what's currently applied;
    // otherwise just refreshes the height (cheap, already-debounced) to avoid requestLayout churn on
    // every resize/inset tick when nothing about vertical-vs-horizontal actually needs to change.
    private fun reapplyVerticalSeekbarLayoutIfSizeChanged() {
        val vertical = wantsVerticalSeekbar()
        if (vertical != binding.readerNav.pageSeekbar.isVertical) {
            updateNavBarOrientation(vertical)
        } else if (vertical) {
            updateVerticalSeekbarHeight()
        }
    }

    private fun wantsVerticalSeekbar(): Boolean {
        val mangaViewer = ReadingModeType.fromPreference(viewModel.getMangaReadingMode())
        val modeWantsVertical = mangaViewer.prefValue.toString() in preferences.readerVerticalSeekbarModes().get()
        val compact = BuildConfig.FLAVOR == "dev" && translationUiPrefs.getBoolean(ReaderTranslationPrefs.COMPACT_READER, false)
        return modeWantsVertical && !compact && hasEnoughHeightForVerticalSeekbar()
    }

    // Split-screen/multi-window can shrink the reader well below a usable vertical-bar height; fall
    // back to the horizontal bar in that case without touching the underlying preference.
    private fun hasEnoughHeightForVerticalSeekbar(): Boolean {
        val rootHeight = binding.root.height
        if (rootHeight <= 0) return true
        val insets = binding.root.rootWindowInsetsCompat?.ignoredSystemInsets
        val availableHeight = rootHeight - (insets?.top ?: 0) - (insets?.bottom ?: 0)
        return availableHeight > 300.dpToPx
    }

    @SuppressLint("RtlHardcoded")
    private fun updateNavBarOrientation(vertical: Boolean) {
        // R2L only flips left/right when horizontal (rotation already handles vertical's value direction); re-swap if this call changes that.
        val flipChanged = viewer is R2LPagerViewer && binding.readerNav.pageSeekbar.isVertical != vertical
        val orientation = if (vertical) LinearLayout.VERTICAL else LinearLayout.HORIZONTAL
        val dockLeft = preferences.readerVerticalSeekbarDockLeft().get()
        with(binding.readerNav) {
            root.orientation = orientation
            readerSeekbar.orientation = orientation
            pageSeekbar.setOrientation(if (vertical) SliderOrientation.VERTICAL else SliderOrientation.HORIZONTAL)
            pageSeekbar.scaleY = if (vertical) -1f else 1f
            binding.readerNav.pageSeekbar.isRTL =
                if (vertical) {
                    dockLeft
                } else {
                    viewer is R2LPagerViewer
                }
            leftChapter.rotation = if (vertical) 90f else 0f
            rightChapter.rotation = if (vertical) 90f else 0f

            readerSeekbar.updateLayoutParams<LinearLayout.LayoutParams> {
                if (vertical) {
                    width = LinearLayout.LayoutParams.WRAP_CONTENT
                    height = 0
                } else {
                    width = 0
                    height = LinearLayout.LayoutParams.WRAP_CONTENT
                }
            }
            pageSeekbar.updateLayoutParams<LinearLayout.LayoutParams> {
                if (vertical) {
                    width = 40.dpToPx
                    height = 0
                } else {
                    width = 0
                    height = 40.dpToPx
                }
            }
        }

        binding.navLayout.updateLayoutParams<CoordinatorLayout.LayoutParams> {
            if (vertical) {
                width = ViewGroup.LayoutParams.WRAP_CONTENT
                height = ViewGroup.LayoutParams.WRAP_CONTENT
                anchorGravity = Gravity.TOP or if (dockLeft) Gravity.LEFT else Gravity.RIGHT
            } else {
                width = if (resources.getBoolean(R.bool.v4_neon_mode)) adaptiveReaderBarWidth(binding.root.width, false, 600.dpToPx, 720.dpToPx, 16.dpToPx) else ViewGroup.LayoutParams.MATCH_PARENT
                height = ViewGroup.LayoutParams.WRAP_CONTENT
                gravity = Gravity.TOP or Gravity.CENTER_HORIZONTAL
                anchorGravity = Gravity.TOP
            }
        }
        if (vertical) {
            binding.readerNav.root.updatePaddingRelative(2.dpToPx, 12.dpToPx, 2.dpToPx, 12.dpToPx)
        } else {
            binding.readerNav.root.updatePaddingRelative(12.dpToPx, 6.dpToPx, 12.dpToPx, 6.dpToPx)
        }
        binding.readerNav.root.updateLayoutParams<FrameLayout.LayoutParams> {
            width = if (vertical) FrameLayout.LayoutParams.WRAP_CONTENT else FrameLayout.LayoutParams.MATCH_PARENT
            if (!vertical) height = FrameLayout.LayoutParams.WRAP_CONTENT
        }
        binding.readerNav.toggleSpread.isVisible = !vertical && viewer is PagerViewer
        if (vertical) updateVerticalSeekbarHeight()

        if (flipChanged) {
            with(binding.readerNav) {
                val alpha = leftChapter.alpha
                leftChapter.alpha = rightChapter.alpha
                rightChapter.alpha = alpha

                val pageText = leftPageText.text
                leftPageText.text = rightPageText.text
                rightPageText.text = pageText

                val tooltip = leftChapter.tooltipText
                leftChapter.tooltipText = rightChapter.tooltipText
                rightChapter.tooltipText = tooltip
            }
        }
    }

    // root's height may not be measured yet on first call; a persistent layout listener retries this later.
    // The actual write is deferred to post{} (and coalesced via the pending flag) since mutating
    // LayoutParams synchronously from a layout-change callback re-triggers a layout pass mid-layout.
    private fun updateVerticalSeekbarHeight() {
        if (!binding.readerNav.pageSeekbar.isVertical) return
        if (pendingVerticalSeekbarHeightUpdate) return
        pendingVerticalSeekbarHeightUpdate = true
        binding.readerNav.root.post {
            pendingVerticalSeekbarHeightUpdate = false
            if (!binding.readerNav.pageSeekbar.isVertical) return@post
            val rootHeight = binding.root.height
            if (rootHeight <= 0) return@post
            val heightPercent = preferences.readerVerticalSeekbarHeightPercent().get()
            val availableHeight =
                rootHeight - binding.appBar.height - (
                    binding.chaptersSheet.root.sheetBehavior
                        ?.peekHeight ?: 0
                ) - 12.dpToPx
            val newHeight = (availableHeight * heightPercent / 100).coerceAtLeast(200.dpToPx)
            binding.readerNav.root.updateLayoutParams<FrameLayout.LayoutParams> {
                if (height != newHeight) height = newHeight
            }
        }
    }

    private fun updateOrientationShortcut(preference: Int) {
        val orientation = OrientationType.fromPreference(preference)
        binding.chaptersSheet.rotationSheetButton.setIconResource(orientation.iconRes)
    }

    private fun updateCropBordersShortcut() {
        val isPagerType = viewer is PagerViewer || (viewer as? WebtoonViewer)?.hasMargins == true
        val enabled =
            if (isPagerType) {
                preferences.cropBorders().get()
            } else {
                preferences.cropBordersWebtoon().get()
            }

        with(binding.chaptersSheet.cropBordersSheetButton) {
            val drawableRes =
                if (enabled) {
                    R.drawable.anim_free_to_crop
                } else {
                    R.drawable.anim_crop_to_free
                }
            if (lastCropRes != drawableRes) {
                val drawable = AnimatedVectorDrawableCompat.create(context, drawableRes)
                icon = drawable
                drawable?.start()
                lastCropRes = drawableRes
            }
            tooltipText =
                getString(
                    if (enabled) {
                        R.string.remove_crop
                    } else {
                        R.string.crop_borders
                    },
                )
        }
    }

    private fun updateBottomShortcuts() {
        val enabledButtons = preferences.readerBottomButtons().get()
        with(binding.chaptersSheet) {
            readingMode.isVisible = ReaderBottomButton.ReadingMode.isIn(enabledButtons)
            rotationSheetButton.isVisible =
                ReaderBottomButton.Rotation.isIn(enabledButtons)
            doublePage.isVisible = viewer is PagerViewer &&
                ReaderBottomButton.PageLayout.isIn(enabledButtons)
            cropBordersSheetButton.isVisible =
                if (viewer is PagerViewer) {
                    ReaderBottomButton.CropBordersPaged.isIn(enabledButtons)
                } else {
                    ReaderBottomButton.CropBordersWebtoon.isIn(enabledButtons)
                }
            webviewButton.isVisible =
                ReaderBottomButton.WebView.isIn(enabledButtons)
            chaptersButton.isVisible =
                ReaderBottomButton.ViewChapters.isIn(enabledButtons)
            shiftPageButton.isVisible =
                ((viewer as? PagerViewer)?.config?.doublePages ?: false) &&
                canShowSplitAtBottom()
            updateSums()
        }
        binding.toolbar.menu
            .findItem(R.id.action_shift_double_page)
            ?.isVisible =
            ((viewer as? PagerViewer)?.config?.doublePages ?: false) &&
            !canShowSplitAtBottom()
    }

    private fun updateSums() {
        with(binding.chaptersSheet) {
            val visibleButtons =
                listOf(
                    chaptersButton,
                    webviewButton,
                    readingMode,
                    rotationSheetButton,
                    cropBordersSheetButton,
                    doublePage,
                    shiftPageButton,
                ).count { it.isVisible }
            // Plus one for the always visible settings button
            buttonGroup.weightSum = 1f + visibleButtons
        }
    }

    /**
     * Called when an item of the options menu was clicked. Used to handle clicks on our menu
     * entries.
     */
    override fun onOptionsItemSelected(item: MenuItem): Boolean {
        when (item.itemId) {
            R.id.action_shift_double_page -> {
                shiftDoublePages()
                manuallyShiftedPages = true
            }
            R.id.action_mv_plus_toggle_page_mark -> togglePlusPageMark()
            R.id.action_mv_plus_page_marks -> showPlusPageMarks()
            R.id.action_mv_plus_reading_stats -> showPlusReadingStats()
            R.id.action_mv_plus_detect_mode -> suggestPlusReadingMode()
            R.id.action_translate_chapter -> askChapterTranslationLanguage()
            R.id.action_translation_auto -> {
                val enable = !translationUiPrefs.getBoolean(ReaderTranslationPrefs.AUTO_TRANSLATE, false)
                translationUiPrefs.edit().putBoolean(ReaderTranslationPrefs.AUTO_TRANSLATE, enable).apply()
                translationShown = enable || translationShown
                if (enable) {
                    lastAutoPage = null
                    autoTranslationAttempts = 0
                    translatedPage?.let { startAutoTranslationIfConfigured(it) }
                } else {
                    if (visibleTranslationAutomatic) translationJob?.cancel()
                    refreshReaderTranslateButton()
                }
                toast(if (enable) "الترجمة التلقائية أثناء القراءة مفعلة" else "الترجمة التلقائية متوقفة")
            }
            R.id.action_translation_edit -> editCurrentPageArabic()
            R.id.action_studio_context -> showStudioContextSettings()
            R.id.action_studio_export -> chooseStudioExport()
            R.id.action_studio_offline -> showStudioOfflineChapter()
            R.id.action_translation_diagnostics -> showTranslationDiagnostics()
            R.id.action_translation_page -> showCurrentPageTranslation()
            R.id.action_translation_toggle -> {
                translationShown = !translationShown
                refreshTranslationOverlays()
                refreshTranslationBanner()
                refreshReaderTranslateButton()
                toast(if (translationShown) "عرض الترجمة العربية" else "عرض الصفحات الأصلية")
            }
            R.id.action_translation_appearance -> showTranslationAppearance()
            R.id.action_translation_retry -> retryFailedTranslations()
            R.id.action_translation_stop -> {
                translationJob?.cancel()
                translationBanner?.isVisible = false
                refreshTranslationOverlays()
                refreshReaderTranslateButton()
            }
            else -> return super.onOptionsItemSelected(item)
        }
        return true
    }

    private fun selectedModelDownload() = if (BuildConfig.FLAVOR == "dev") {
        ReaderModelDownload.fromStored(translationUiPrefs.getString(ReaderTranslationPrefs.MODEL_DOWNLOAD, null))
    } else ReaderModelDownload.ANY_NETWORK

    private fun selectedOcrLanguage(): SourceTextLanguage = lastTranslationLanguage ?: SourceTextLanguage.entries
        .firstOrNull { it.name == translationUiPrefs.getString(ReaderTranslationPrefs.OCR_LANGUAGE, null) }
        ?: SourceTextLanguage.AUTO

    private fun askChapterTranslationLanguage() {
        val chapter = viewModel.state.value.viewerChapters?.currChapter ?: run {
            toast("الفصل لم يجهز بعد")
            return
        }
        if (chapter.pages.isNullOrEmpty()) {
            toast("الفصل لم يجهز بعد")
            return
        }
        val languages = SourceTextLanguage.entries.toTypedArray()
        androidx.appcompat.app.AlertDialog.Builder(this)
            .setTitle(R.string.v6_translate_chapter)
            .setItems(languages.map { it.arabicName }.toTypedArray()) { _, selected ->
                val previous = translationJob
                previous?.cancel()
                visibleTranslationRequest = null
                visibleTranslationAutomatic = false
                translationShown = true
                lastTranslationLanguage = languages[selected]
                translationBanner?.isVisible = false
                refreshTranslationOverlays()
                translationJob = scope.launch {
                    previous?.join()
                    try {
                        chapterTranslator.translateChapter(
                            chapter, languages[selected], translatedPage?.index ?: 0,
                            modelDownload = selectedModelDownload(), allowDiskCache = !plusPrivateMode(),
                        )
                    } catch (e: kotlinx.coroutines.CancellationException) {
                        throw e
                    } catch (e: Throwable) {
                        toast(e.message ?: "تعذرت الترجمة")
                    }
                    refreshTranslationBanner()
                }
                ensureTranslationUpdates()
            }
            .setNegativeButton(android.R.string.cancel, null)
            .show()
    }

    private var translationUpdatesJob: Job? = null

    private fun ensureTranslationUpdates() {
        if (translationUpdatesJob?.isActive == true) return
        translationUpdatesJob = scope.launch {
            chapterTranslator.progress.collect {
                refreshTranslationBanner()
                refreshTranslationOverlays()
                refreshReaderTranslateButton()
            }
        }
    }

    private var readerTranslateButton: ReaderTranslateButton? = null
    private var readerTranslateHost: FrameLayout? = null
    private var visibleTranslationRequest: Pair<Long, Int>? = null
    private var visibleTranslationAutomatic = false
    private var lastAutoPage: Pair<Long, Int>? = null
    private var autoTranslationFailureChapter: Long? = null
    private var autoTranslationAttempts = 0

    private fun ReaderPage.translationKey(): Pair<Long, Int>? = chapter.chapter.id?.let { it to index }

    private fun setupReaderTranslateButton() {
        val host = findViewById<FrameLayout>(android.R.id.content)
        readerTranslateHost = host
        val size = 48.dpToPx
        val button = ReaderTranslateButton(this).apply {
            setImageResource(R.drawable.ic_translate_24dp)
            val pad = 11.dpToPx
            setPadding(pad, pad, pad, pad)
            elevation = 6.dpToPx.toFloat()
            isVisible = false
            contentDescription = getString(R.string.vnext_translate_page)
            setOnClickListener { toggleVisiblePageTranslation() }
            setOnLongClickListener { showReaderTranslateActions(); true }
            onMove = { left, top -> placeReaderTranslateButton(left, top) }
            onDragFinished = { rememberReaderTranslateButton() }
        }
        readerTranslateButton = button
        host.addView(button, FrameLayout.LayoutParams(size, size, Gravity.TOP or Gravity.LEFT))
        host.addOnLayoutChangeListener { _, _, _, _, _, _, _, _, _ ->
            placeReaderTranslateButton()
        }
        button.post { placeReaderTranslateButton() }
    }

    private fun readerTranslateBounds(): android.graphics.RectF? {
        val host = readerTranslateHost ?: return null
        if (host.width <= 0 || host.height <= 0) return null
        val insets = host.rootWindowInsetsCompat?.ignoredSystemInsets
        val margin = 12.dpToPx
        val buttonSize = 48.dpToPx
        val left = ((insets?.left ?: 0) + margin).toFloat()
        // Reserve toolbar height even when tools are hidden, so it can return without covering the button.
        val top = ((insets?.top ?: 0) + 58.dpToPx).toFloat()
        val right = (host.width - (insets?.right ?: 0) - margin - buttonSize).toFloat().coerceAtLeast(left)
        val bottom = (host.height - (insets?.bottom ?: 0) - 68.dpToPx - buttonSize).toFloat().coerceAtLeast(top)
        return android.graphics.RectF(left, top, right, bottom)
    }

    private fun placeReaderTranslateButton(left: Float? = null, top: Float? = null) {
        val button = readerTranslateButton ?: return
        val bounds = readerTranslateBounds() ?: return
        button.x = left?.coerceIn(bounds.left, bounds.right)
            ?: readerButtonPosition(translationUiPrefs.getFloat(ReaderTranslationPrefs.BUTTON_X, 1f), bounds.left, bounds.right)
        button.y = top?.coerceIn(bounds.top, bounds.bottom)
            ?: readerButtonPosition(translationUiPrefs.getFloat(ReaderTranslationPrefs.BUTTON_Y, 0f), bounds.top, bounds.bottom)
    }

    private fun rememberReaderTranslateButton() {
        val button = readerTranslateButton ?: return
        val bounds = readerTranslateBounds() ?: return
        translationUiPrefs.edit()
            .putFloat(ReaderTranslationPrefs.BUTTON_X, readerButtonFraction(button.x, bounds.left, bounds.right, translationUiPrefs.getFloat(ReaderTranslationPrefs.BUTTON_X, 1f)))
            .putFloat(ReaderTranslationPrefs.BUTTON_Y, readerButtonFraction(button.y, bounds.top, bounds.bottom, translationUiPrefs.getFloat(ReaderTranslationPrefs.BUTTON_Y, 0f)))
            .apply()
    }

    private fun showReaderTranslateActions() {
        val entries = arrayOf(
            getString(R.string.v6_translation_page),
            getString(R.string.vnext_display_mode),
            getString(R.string.vnext_translate_reset),
            getString(R.string.v6_translation_stop),
            getString(R.string.vnext_glossary),
            getString(R.string.vnext_ocr_rescan),
        )
        androidx.appcompat.app.AlertDialog.Builder(this)
            .setItems(entries) { _, index ->
                when (index) {
                    0 -> showCurrentPageTranslation()
                    1 -> chooseTranslationMode()
                    2 -> {
                        translationUiPrefs.edit().remove(ReaderTranslationPrefs.BUTTON_X).remove(ReaderTranslationPrefs.BUTTON_Y).apply()
                        placeReaderTranslateButton()
                    }
                    3 -> {
                        translationJob?.cancel()
                        refreshReaderTranslateButton()
                    }
                    4 -> showReaderGlossary()
                    5 -> selectVisibleOcrLanguage()
                }
            }
            .show()
    }

    private fun refreshReaderTranslateButton() {
        val button = readerTranslateButton ?: return
        val key = translatedPage?.translationKey()
        button.isVisible = key != null && translationUiPrefs.getBoolean(ReaderTranslationPrefs.SHOW_BUTTON, true)
        if (key == null) return
        val progress = chapterTranslator.progress.value
        val sameChapter = progress.chapterId == key.first
        val result = progress.pageFor(key.first, key.second)
        val busy = (visibleTranslationRequest == key && translationJob?.isActive == true) ||
            (sameChapter && progress.running && result == null && visibleTranslationRequest == null)
        val cached = result?.let { it.error == null && it.blocks.isNotEmpty() } == true
        val active = cached && translationShown
        val failed = result?.error != null ||
            (sameChapter && !progress.running && result == null && lastVisiblePageFailed == key)
        button.contentDescription = when {
            busy -> getString(R.string.vnext_translate_working, if (sameChapter && progress.running) progress.message else "")
            failed -> getString(R.string.vnext_translate_failed)
            active -> getString(R.string.vnext_translate_show_original)
            cached -> getString(R.string.vnext_translate_show_cached)
            else -> getString(R.string.vnext_translate_page)
        }
        button.setColorFilter(when {
            busy -> Color.rgb(255, 217, 122)
            failed -> Color.rgb(255, 160, 172)
            active -> Color.rgb(152, 255, 232)
            translationUiPrefs.getBoolean(ReaderTranslationPrefs.AUTO_TRANSLATE, false) -> Color.rgb(138, 229, 255)
            else -> Color.WHITE
        })
    }

    private var lastVisiblePageFailed: Pair<Long, Int>? = null

    private fun toggleVisiblePageTranslation() {
        val page = translatedPage ?: return
        val progress = chapterTranslator.progress.value
        val result = progress.pageFor(page.chapter.chapter.id, page.index)
        if (result?.error == null && result?.blocks?.isNotEmpty() == true) {
            val reopenPanel = translationMode() == ReaderTranslationMode.TRANSLATION_PANEL && !translationPanelOpen
            translationShown = reopenPanel || !translationShown
            if (reopenPanel) translationPanelOpen = true
            refreshTranslationOverlays()
            refreshTranslationBanner()
            refreshReaderTranslateButton()
            return
        }
        translationShown = true
        requestVisibleTranslation(page, automatic = false)
    }

    private fun startAutoTranslationIfConfigured(page: ReaderPage) {
        if (!translationShown || !translationUiPrefs.getBoolean(ReaderTranslationPrefs.AUTO_TRANSLATE, false)) return
        val key = page.translationKey() ?: return
        if (autoTranslationFailureChapter != key.first) {
            autoTranslationFailureChapter = key.first
            autoTranslationAttempts = 0
        }
        // A model/detection failure must not retry indefinitely while scrolling.
        if (autoTranslationAttempts >= 2 || lastAutoPage == key || visibleTranslationRequest == key) return
        if (translationJob?.isActive == true && visibleTranslationRequest == null) return
        val result = chapterTranslator.progress.value.pageFor(key.first, key.second)
        if (result != null) return
        lastAutoPage = key
        requestVisibleTranslation(page, automatic = true)
    }

    private fun selectVisibleOcrLanguage() {
        val page = translatedPage ?: return
        val languages = SourceTextLanguage.entries
        androidx.appcompat.app.AlertDialog.Builder(this)
            .setTitle(R.string.vnext_ocr_rescan)
            .setItems(languages.map { it.arabicName }.toTypedArray()) { _, selected ->
                if (translatedPage?.translationKey() != page.translationKey()) return@setItems
                lastTranslationLanguage = languages[selected]
                translationShown = true
                requestVisibleTranslation(page, automatic = false, forceOcr = true)
            }
            .setNegativeButton(android.R.string.cancel, null)
            .show()
    }

    private fun requestVisibleTranslation(page: ReaderPage, automatic: Boolean, forceOcr: Boolean = false) {
        val chapter = page.chapter
        if (page.index !in (chapter.pages?.indices ?: IntRange.EMPTY)) return
        val key = page.translationKey() ?: return
        val previous = translationJob
        if (previous?.isActive == true && visibleTranslationRequest == key && !forceOcr) return
        // Don't cancel an explicitly requested chapter translation on scroll.
        if (automatic && previous?.isActive == true && visibleTranslationRequest == null) return
        previous?.cancel()
        lastVisiblePageFailed = null
        visibleTranslationRequest = key
        visibleTranslationAutomatic = automatic
        ensureTranslationUpdates()
        val job = scope.launch(start = kotlinx.coroutines.CoroutineStart.LAZY) {
            try {
                // A cancelled waiter must still allow an older ML job to finish teardown
                // before the next request opens models or publishes progress.
                kotlinx.coroutines.withContext(kotlinx.coroutines.NonCancellable) { previous?.join() }
                if (automatic) kotlinx.coroutines.delay(300)
                if (translatedPage?.translationKey() != key) return@launch
                chapterTranslator.translateChapter(
                    chapter,
                    selectedOcrLanguage(),
                    page.index,
                    onlyVisiblePage = true,
                    forceVisibleOcr = forceOcr,
                    modelDownload = selectedModelDownload(),
                    allowDiskCache = !plusPrivateMode(),
                )
                if (chapterTranslator.progress.value.pageFor(key.first, key.second) == null) {
                    lastVisiblePageFailed = key
                    if (automatic && autoTranslationFailureChapter == key.first) autoTranslationAttempts++
                }
            } catch (e: IllegalArgumentException) {
                lastVisiblePageFailed = key
                if (automatic && autoTranslationFailureChapter == key.first) autoTranslationAttempts++
            } catch (e: IllegalStateException) {
                if (e is kotlinx.coroutines.CancellationException) throw e
                lastVisiblePageFailed = key
                if (automatic && autoTranslationFailureChapter == key.first) autoTranslationAttempts++
            } finally {
                if (translationJob === coroutineContext[Job]) {
                    visibleTranslationRequest = null
                    visibleTranslationAutomatic = false
                    refreshTranslationBanner()
                    refreshTranslationOverlays()
                    refreshReaderTranslateButton()
                }
            }
        }
        translationJob = job
        job.start()
        refreshReaderTranslateButton()
    }

    private fun showTranslationDiagnostics() {
        val page = translatedPage
        val state = chapterTranslator.progress.value.takeIf { it.chapterId == page?.chapter?.chapter?.id }
        val result = page?.let { state?.pageFor(it.chapter.chapter.id, it.index) }
        val failure = result?.error
        val diagnostic = buildString {
            append("الحالة: ").append(state?.message.orEmpty().ifBlank { "لم تبدأ الترجمة" })
            append("\nالصفحات: ").append(state?.processedPages ?: 0).append(" / ").append(state?.totalPages ?: 0)
            append("\nالأخطاء: ").append(state?.failedPages ?: 0)
            append("\nالفقاعات المترجمة في الصفحة الحالية: ")
                .append(result?.blocks?.count { it.arabic.isNotBlank() } ?: 0)
            append("\nالحالة الحالية: ").append(if (state?.running == true) "تعمل الترجمة" else "الترجمة متوقفة")
            append("\nالاكتشاف التلقائي: ")
            append(if (translationUiPrefs.getBoolean(ReaderTranslationPrefs.AUTO_TRANSLATE, false)) "مفعّل" else "متوقف")
            if (failure != null) append("\nسبب فشل الصفحة: ").append(failure)
            result?.diagnostics?.let { stats ->
                append("\nشرائح الصورة: ").append(stats.tiles)
                append("، تعذّر التقسيم بالنموذج في ").append(stats.unavailableTiles)
                append("\nمناطق النموذج قبل الدمج: ").append(stats.proposals)
                stats.confidence?.let { append("، متوسط الثقة: ").append(it).append("%") }
                append("\nمحاولات قراءة المناطق: ").append(stats.cropAttempts)
                append("، مجموعات الحوار: ").append(stats.groups)
                append("\nترجمات أُعيد استخدامها: ").append(stats.reused)
            }
            append("\nحوارات راجعها المزود السياقي: ").append(result?.reviewedCount ?: 0)
            append("\nحوارات بلا قناع آمن، متاحة في لوحة الترجمة: ")
                .append(result?.blocks?.count { it.inkMask == null } ?: 0)
            val failedPages = state?.translated?.values.orEmpty().filter { it.error != null }
            for (failed in failedPages.take(8)) {
                append("\nصفحة ").append(failed.pageIndex + 1).append(": ").append(failed.error)
            }

            append("\nوضع الترجمة السياقية الاختياري: ").append(if (studioRemote.isEnabled()) "مفعّل" else "متوقف (محلي)")
            append("\nالصفحات التي استلمت مراجعة سياقية: ").append(state?.translated?.values?.count { it.contextReviewed } ?: 0)
            val allDialogues = state?.translated?.values.orEmpty().flatMap { it.blocks }
            append("\nالفقرات المكتشفة داخل الفقاعات: ").append(allDialogues.count { it.bubbleDetected })
            append("\nالفقرات الجاهزة للتنظيف والاستبدال: ").append(allDialogues.count { it.bubbleDetected && it.inkMask != null })
            append("\nالفقرات التي بقي أصلها محفوظًا (راجع لوحة الترجمة أو محرر الفقاعات): ")
                .append(allDialogues.count { !it.bubbleDetected || it.inkMask == null })

            append("\nالنماذج: يُطلب تنزيلها على الجهاز عند أول ترجمة")
            append("\nالكاش: النصوص والإحداثيات فقط؛ الصور الأصلية لا تُعدّل")
        }
        androidx.appcompat.app.AlertDialog.Builder(this)
            .setTitle("تشخيص ترجمة الفقاعات")
            .setMessage(diagnostic)
            .setPositiveButton(android.R.string.ok, null)
            .show()
    }

    private val translationEdits by lazy { ReaderTranslationEdits(applicationContext) }
    private val studioBubbles by lazy { StudioBubbleStore(applicationContext) }

    private fun studioPageKey(page: ReaderPage): String? {
        val manga = viewModel.manga ?: return null
        if (manga.url.isBlank() || page.chapter.chapter.url.isBlank()) return null
        return StudioBubbleStore.pageKey(manga.source, manga.url, page.chapter.chapter.url, page.index)
    }

    private fun translationCorrectionKey(page: ReaderPage, block: TranslatedTextBlock): String? {
        val bubble = normalizedBubbleRect(block.left, block.top, block.right, block.bottom) ?: return null
        return translationCorrectionKey(page, block.original, bubble)
    }

    private fun translationCorrectionKey(
        page: ReaderPage,
        original: String,
        bubble: NormalizedBubbleRect,
    ): String? {
        val manga = viewModel.manga ?: return null
        if (manga.url.isBlank() || page.chapter.chapter.url.isBlank() || original.isBlank()) return null
        return ReaderTranslationEdits.correctionKey(
            manga.source, manga.url, page.chapter.chapter.url, page.index, page.url, original, bubble,
        )
    }

    private fun readerDialogueDirection(): DialogueDirection = when (viewer) {
        is WebtoonViewer -> DialogueDirection.VERTICAL
        is R2LPagerViewer -> DialogueDirection.RIGHT_TO_LEFT
        else -> DialogueDirection.LEFT_TO_RIGHT
    }

    private fun displayTranslationBlocks(page: ReaderPage?, blocks: List<TranslatedTextBlock>): List<TranslatedTextBlock> {
        val manga = viewModel.manga ?: return blocks
        if (BuildConfig.FLAVOR != "dev" || page == null || plusPrivateMode()) return blocks
        val glossary = translationEdits.prepare(manga.source)
        val hasCorrections = translationEdits.hasCorrections()
        val detected = blocks.map { block ->
            val key = translationCorrectionKey(page, block)
            val override = if (hasCorrections) key?.let(translationEdits::correction) else null
            val rendered = override ?: glossary.apply(block.original, block.arabic)
            val corrected = if (rendered == block.arabic) block else block.copy(arabic = rendered)
            key?.let(studioBubbles::geometry)?.toBlock(corrected) ?: corrected
        }
        return detected + studioPageKey(page)?.let(studioBubbles::manual).orEmpty().map { it.block() }
    }

    private fun showReaderGlossary() {
        val sourceId = viewModel.manga?.source ?: return
        if (plusPrivateMode()) {
            toast(getString(R.string.vnext_translation_private))
            return
        }
        val terms = translationEdits.glossary(sourceId)
        val choices = terms.map { "${it.source}  ←  ${it.preferredArabic}" }.toTypedArray()
        androidx.appcompat.app.AlertDialog.Builder(this)
            .setTitle(R.string.vnext_glossary)
            .setItems(choices) { _, pos -> showReaderGlossaryTerm(sourceId, terms[pos]) }
            .setPositiveButton(R.string.vnext_glossary_add) { _, _ -> showReaderGlossaryTerm(sourceId, null) }
            .setNegativeButton(android.R.string.cancel, null)
            .show()
    }

    private fun showReaderGlossaryTerm(sourceId: Long, entry: ReaderGlossaryEntry?) {
        val fields = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(18.dpToPx, 8.dpToPx, 18.dpToPx, 4.dpToPx)
        }
        fun field(label: Int, value: String?): android.widget.EditText =
            android.widget.EditText(this).apply {
                setSingleLine(true)
                setHint(label)
                setText(value.orEmpty())
                filters = arrayOf(android.text.InputFilter.LengthFilter(160))
                fields.addView(this)
            }
        val term = field(R.string.vnext_glossary_source, entry?.source)
        val machine = field(R.string.vnext_glossary_machine, entry?.machineArabic)
        val preferred = field(R.string.vnext_glossary_preferred, entry?.preferredArabic)
        val builder = androidx.appcompat.app.AlertDialog.Builder(this)
            .setTitle(R.string.vnext_glossary)
            .setView(fields)
            .setPositiveButton(R.string.vnext_translation_save, null)
            .setNegativeButton(android.R.string.cancel, null)
        if (entry != null) builder.setNeutralButton(R.string.vnext_translation_remove, null)
        val dialog = builder.show()
        fun save(updated: ReaderGlossaryEntry?) {
            dialog.getButton(android.content.DialogInterface.BUTTON_POSITIVE).isEnabled = false
            dialog.getButton(android.content.DialogInterface.BUTTON_NEUTRAL)?.isEnabled = false
            scope.launch {
                val saved = withContext(Dispatchers.IO) { translationEdits.changeTerm(sourceId, entry?.source, updated) }
                if (saved) {
                    dialog.dismiss()
                    refreshTranslationOverlays()
                } else {
                    toast(getString(R.string.vnext_translation_save_failed))
                    dialog.getButton(android.content.DialogInterface.BUTTON_POSITIVE).isEnabled = true
                    dialog.getButton(android.content.DialogInterface.BUTTON_NEUTRAL)?.isEnabled = true
                }
            }
        }
        dialog.getButton(android.content.DialogInterface.BUTTON_POSITIVE).setOnClickListener {
            val original = term.text.toString().trim()
            val arabic = preferred.text.toString().trim()
            if (original.isEmpty()) term.error = getString(R.string.vnext_translation_required)
            if (arabic.isEmpty()) preferred.error = getString(R.string.vnext_translation_required)
            if (original.isNotEmpty() && arabic.isNotEmpty()) {
                save(ReaderGlossaryEntry(original, machine.text.toString().trim(), arabic))
            }
        }
        if (entry != null) dialog.getButton(android.content.DialogInterface.BUTTON_NEUTRAL).setOnClickListener { save(null) }
    }

    private fun showStudioOfflineChapter() {
        if (plusPrivateMode()) { toast(getString(R.string.vnext_translation_private)); return }
        val manga = viewModel.manga ?: return
        val chapter = viewModel.getCurrentChapter()?.chapter ?: return
        val mangaId = manga.id ?: return
        val chapterId = chapter.id ?: return
        scope.launch {
            val work = withContext(Dispatchers.IO) {
                runCatching { WorkManager.getInstance(applicationContext)
                    .getWorkInfosForUniqueWork(StudioOfflineChapterJob.workName(mangaId, chapterId))
                    .get(5, java.util.concurrent.TimeUnit.SECONDS) }.getOrNull()?.lastOrNull()
            }
            val progress = work?.progress
            val state = work?.state
            val message = work?.outputData?.getString(StudioOfflineChapterJob.MESSAGE)
                ?: progress?.getString(StudioOfflineChapterJob.MESSAGE) ?: getString(R.string.studio_offline_help)
            if (state != null && !state.isFinished) {
                androidx.appcompat.app.AlertDialog.Builder(this@ReaderActivity)
                    .setTitle(R.string.studio_offline_title)
                    .setMessage("$state\n$message")
                    .setPositiveButton(android.R.string.ok, null)
                    .setNegativeButton(R.string.studio_offline_cancel) { _, _ -> StudioOfflineChapterJob.cancel(applicationContext, mangaId, chapterId) }
                    .show()
                return@launch
            }
            val languages = SourceTextLanguage.entries
            androidx.appcompat.app.AlertDialog.Builder(this@ReaderActivity)
                .setTitle(R.string.studio_offline_title)
                .setMessage(message + "\n\n" + getString(R.string.studio_offline_help))
                .setPositiveButton(R.string.studio_offline_start) { _, _ ->
                    androidx.appcompat.app.AlertDialog.Builder(this@ReaderActivity)
                        .setTitle(R.string.v6_translate_chapter)
                        .setItems(languages.map { it.arabicName }.toTypedArray()) { _, position ->
                            val policy = selectedModelDownload()
                            scope.launch {
                                val manager = Injekt.get<DownloadManager>()
                                withContext(Dispatchers.IO) {
                                    if (!manager.isChapterDownloaded(chapter, manga, skipCache = true) && manager.getChapterDownloadOrNull(chapter) == null) {
                                        manager.downloadChapters(manga, listOf(chapter))
                                    }
                                    StudioOfflineChapterJob.enqueue(applicationContext, mangaId, chapterId, languages[position], policy)
                                }
                                toast(getString(R.string.studio_offline_queued))
                            }
                        }.setNegativeButton(android.R.string.cancel, null).show()
                }.setNegativeButton(android.R.string.cancel, null).show()
        }
    }

    private var studioExportPages: List<StudioExportPage>? = null
    private var studioExportJob: Job? = null
    private val studioExportLauncher = registerForActivityResult(ActivityResultContracts.CreateDocument("application/vnd.comicbook+zip")) { uri ->
        val pages = studioExportPages
        studioExportPages = null
        if (uri == null || pages == null || plusPrivateMode()) return@registerForActivityResult
        studioExportJob = scope.launch {
            toast(getString(R.string.studio_export_running))
            try {
                val result = withContext(Dispatchers.IO) {
                    val staged = java.io.File.createTempFile("studio-export-", ".cbz", cacheDir)
                    try {
                        val result = exportStudioCbz(pages, staged)
                        val destination = contentResolver.openOutputStream(uri, "w") ?: error("Unable to open export destination")
                        destination.use { target -> staged.inputStream().use { src -> src.copyTo(target) } }
                        result
                    } finally { staged.delete() }
                }
                toast(getString(R.string.studio_export_done, result.replaced, result.unplaced))
            } catch (e: kotlinx.coroutines.CancellationException) {
                throw e
            } catch (e: Exception) {
                toast(getString(R.string.studio_export_failed, e.localizedMessage.orEmpty()))
            }
        }
    }

    private fun chooseStudioExport() {
        if (plusPrivateMode()) { toast(getString(R.string.vnext_translation_private)); return }
        if (studioExportJob?.isActive == true) { toast(getString(R.string.studio_export_running)); return }
        val chapter = viewModel.getCurrentChapter() ?: return
        val pages = chapter.pages.orEmpty()
        if (pages.isEmpty() || pages.any { it.stream == null || it.status != Page.State.READY }) {
            toast(getString(R.string.studio_export_pages_required)); return
        }
        val progress = chapterTranslator.progress.value
        val snapshot = pages.map { page ->
            StudioExportPage(requireNotNull(page.stream), displayTranslationBlocks(page, progress.pageFor(chapter.chapter.id, page.index)?.blocks.orEmpty()))
        }
        if (snapshot.none { it.blocks.isNotEmpty() }) { toast(getString(R.string.studio_export_pages_required)); return }
        androidx.appcompat.app.AlertDialog.Builder(this).setTitle(R.string.studio_export_title)
            .setMessage(R.string.studio_export_disclosure)
            .setPositiveButton(android.R.string.ok) { _, _ ->
                studioExportPages = snapshot
                studioExportLauncher.launch("chapter-${chapter.chapter.id ?: 0}-arabic-studio.cbz")
            }.setNegativeButton(android.R.string.cancel, null).show()
    }

    private fun showStudioContextSettings() {
        if (plusPrivateMode()) { toast(getString(R.string.vnext_translation_private)); return }
        val fields = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(16.dpToPx, 8.dpToPx, 16.dpToPx, 8.dpToPx)
        }
        fields.addView(TextView(this).apply { setText(R.string.studio_context_disclosure) })
        fun field(label: Int, value: String, type: Int) = android.widget.EditText(this).apply {
            setHint(label); setText(value); inputType = type; setSingleLine(true); fields.addView(this)
        }
        val address = field(R.string.studio_endpoint, studioRemote.endpoint, android.text.InputType.TYPE_CLASS_TEXT or android.text.InputType.TYPE_TEXT_VARIATION_URI)
        val model = field(R.string.studio_model, studioRemote.model, android.text.InputType.TYPE_CLASS_TEXT)
        val key = field(R.string.studio_api_key, "", android.text.InputType.TYPE_CLASS_TEXT or android.text.InputType.TYPE_TEXT_VARIATION_PASSWORD)
        val consent = android.widget.CheckBox(this).apply { setText(R.string.studio_context_consent); fields.addView(this) }
        val dialog = androidx.appcompat.app.AlertDialog.Builder(this)
            .setTitle(R.string.studio_context_title)
            .setView(android.widget.ScrollView(this).apply { addView(fields) })
            .setPositiveButton(R.string.studio_enable_context, null)
            .setNegativeButton(android.R.string.cancel, null)
            .setNeutralButton(R.string.studio_disable_context, null).show()
        val positive = dialog.getButton(android.content.DialogInterface.BUTTON_POSITIVE)
        positive.isEnabled = false
        consent.setOnCheckedChangeListener { _, checked -> positive.isEnabled = checked }
        positive.setOnClickListener {
            positive.isEnabled = false
            scope.launch {
                val ok = withContext(Dispatchers.IO) { studioRemote.save(address.text.toString(), model.text.toString(), key.text.toString()) }
                if (ok) { toast(getString(R.string.studio_context_enabled)); dialog.dismiss() }
                else { address.error = getString(R.string.vnext_translation_save_failed); positive.isEnabled = consent.isChecked }
            }
        }
        dialog.getButton(android.content.DialogInterface.BUTTON_NEUTRAL).setOnClickListener {
            scope.launch {
                if (withContext(Dispatchers.IO) { studioRemote.disable() }) dialog.dismiss()
                else toast(getString(R.string.vnext_translation_save_failed))
            }
        }
    }

    private fun showStudioBubblePicker() {
        val page = translatedPage ?: return
        if (plusPrivateMode()) { toast(getString(R.string.vnext_translation_private)); return }
        val chapter = viewModel.getCurrentChapter() ?: return
        if (chapter !== page.chapter) return
        val pageKey = studioPageKey(page) ?: return
        val raw = chapterTranslator.progress.value.pageFor(chapter.chapter.id, page.index)?.blocks.orEmpty()
        val displayed = displayTranslationBlocks(page, raw)
        val manual = studioBubbles.manual(pageKey)
        val order = orderedDialogueIndices(raw, readerDialogueDirection())
        val rows = order.mapIndexed { i, index -> "${i + 1}. ${displayed[index].arabic.take(70)}" } +
            manual.map { "+ ${it.arabic.take(70)}" } + getString(R.string.studio_add_manual)
        androidx.appcompat.app.AlertDialog.Builder(this)
            .setTitle(R.string.studio_editor)
            .setItems(rows.toTypedArray()) { _, choice ->
                when {
                    choice < order.size -> {
                        val index = order[choice]
                        openStudioBubble(page, raw[index], displayed[index], null)
                    }
                    choice < order.size + manual.size -> {
                        val entry = manual[choice - order.size]
                        openStudioBubble(page, null, entry.block(), entry)
                    }
                    else -> openStudioBubble(page, null, null, null)
                }
            }
            .setNegativeButton(android.R.string.cancel, null)
            .show()
    }

    private fun openStudioBubble(
        page: ReaderPage, raw: TranslatedTextBlock?, shown: TranslatedTextBlock?, manual: StudioManualBubble?,
    ) {
        val pageKey = studioPageKey(page) ?: return
        val correctionKey = raw?.let { translationCorrectionKey(page, it) }
        if (raw != null && correctionKey == null) { toast(getString(R.string.vnext_translation_save_failed)); return }
        val stream = page.stream ?: run { toast(getString(R.string.studio_page_not_ready)); return }
        val bounds = shown?.let { normalizedBubbleRect(it.left, it.top, it.right, it.bottom) }
            ?: NormalizedBubbleRect(.25f, .35f, .75f, .65f)
        val ink = shown?.inkMask
        val draft = manual?.draft ?: correctionKey?.let(studioBubbles::geometry) ?: StudioBubbleDraft(
            bounds, ink?.spans.orEmpty().take(192), ink?.color ?: Color.WHITE,
            shown?.studioTextColor, shown?.studioFontScale ?: 1f,
        )
        scope.launch {
            val preview = try {
                withContext(Dispatchers.IO) { decodeStudioPreview(stream) }
            } catch (e: kotlinx.coroutines.CancellationException) {
                throw e
            } catch (_: Exception) {
                toast(getString(R.string.studio_page_not_ready))
                return@launch
            }
            if (isFinishing || isDestroyed || translatedPage !== page) {
                preview.recycle()
                return@launch
            }
            StudioBubbleEditorDialog(
                this@ReaderActivity, preview, shown?.original.orEmpty(), shown?.arabic.orEmpty(), draft,
                raw != null || manual != null,
                onRetranslate = { text, done ->
                    scope.launch {
                        val result = try {
                            withContext(Dispatchers.IO) { translateStudioCorrectedText(text, selectedOcrLanguage(), selectedModelDownload(), studioRemote) }
                        } catch (e: kotlinx.coroutines.CancellationException) {
                            throw e
                        } catch (_: Exception) { null }
                        done(result)
                    }
                },
            ) { original, arabic, geometry, done ->
                scope.launch {
                    val ok = withContext(Dispatchers.IO) {
                        if (correctionKey != null) {
                            val prior = translationEdits.correction(correctionKey)
                            if (!translationEdits.changeCorrection(correctionKey, arabic)) false
                            else if (studioBubbles.saveGeometry(correctionKey, geometry.takeIf { arabic != null })) true
                            else { translationEdits.changeCorrection(correctionKey, prior); false }
                        } else studioBubbles.saveManual(pageKey, manual?.id, original, arabic, geometry)
                    }
                    if (ok) {
                        translationShown = true
                        refreshTranslationOverlays()
                        refreshReaderTranslateButton()
                    }
                    done(ok)
                }
            }.show()
        }
    }

    private fun editCurrentPageArabic() {
        if (BuildConfig.FLAVOR == "dev") { showStudioBubblePicker(); return }
        val page = translatedPage ?: return
        val chapter = viewModel.state.value.viewerChapters?.currChapter ?: return
        val state = chapterTranslator.progress.value
        if (chapter.chapter.id != page.chapter.chapter.id) return
        val blocks = state.pageFor(page.chapter.chapter.id, page.index)?.blocks.orEmpty()
        if (blocks.isEmpty()) { toast("لا توجد فقاعات مترجمة في الصفحة الحالية"); return }
        if (BuildConfig.FLAVOR == "dev" && plusPrivateMode()) {
            toast(getString(R.string.vnext_translation_private))
            return
        }
        val display = displayTranslationBlocks(page, blocks)
        val order = if (BuildConfig.FLAVOR == "dev") orderedDialogueIndices(blocks, readerDialogueDirection()) else blocks.indices.toList()
        androidx.appcompat.app.AlertDialog.Builder(this)
            .setTitle("اختر الفقاعة لتعديل العربية")
            .setItems(order.mapIndexed { i, originalIndex -> "${i + 1}. ${display[originalIndex].arabic.take(65)}" }.toTypedArray()) { _, choice ->
                val index = order[choice]
                val block = blocks[index]
                val key = if (BuildConfig.FLAVOR == "dev") translationCorrectionKey(page, block) else null
                if (BuildConfig.FLAVOR == "dev" && key == null) {
                    toast(getString(R.string.vnext_translation_save_failed))
                    return@setItems
                }
                val input = android.widget.EditText(this).apply {
                    setText(display[index].arabic)
                    setSingleLine(false)
                    minLines = 2
                    maxLines = 8
                    inputType = android.text.InputType.TYPE_CLASS_TEXT or android.text.InputType.TYPE_TEXT_FLAG_MULTI_LINE
                    textDirection = View.TEXT_DIRECTION_RTL
                    filters = arrayOf(android.text.InputFilter.LengthFilter(8_000))
                }
                val builder = androidx.appcompat.app.AlertDialog.Builder(this)
                    .setTitle("تصحيح الترجمة العربية")
                    .setView(input)
                    .setPositiveButton(R.string.vnext_translation_save, null)
                    .setNegativeButton(android.R.string.cancel, null)
                if (key != null && translationEdits.correction(key) != null) {
                    builder.setNeutralButton(R.string.vnext_translation_restore, null)
                }
                val dialog = builder.show()
                fun save(value: String?) {
                    val saveButton = dialog.getButton(android.content.DialogInterface.BUTTON_POSITIVE)
                    val clearButton = dialog.getButton(android.content.DialogInterface.BUTTON_NEUTRAL)
                    saveButton.isEnabled = false
                    clearButton?.isEnabled = false
                    scope.launch {
                        val ok = try {
                            if (key != null) withContext(Dispatchers.IO) { translationEdits.changeCorrection(key, value) }
                            else {
                                chapterTranslator.editTranslatedBlock(chapter, page.index, index, requireNotNull(value), !plusPrivateMode())
                                true
                            }
                        } catch (e: kotlinx.coroutines.CancellationException) {
                            throw e
                        } catch (_: Exception) {
                            false
                        }
                        if (ok) {
                            dialog.dismiss()
                            refreshTranslationOverlays()
                        } else {
                            input.error = getString(R.string.vnext_translation_save_failed)
                            saveButton.isEnabled = true
                            clearButton?.isEnabled = true
                        }
                    }
                }
                dialog.getButton(android.content.DialogInterface.BUTTON_POSITIVE).setOnClickListener {
                    val value = input.text.toString().trim()
                    if (value.isEmpty()) input.error = getString(R.string.vnext_translation_required) else save(value)
                }
                dialog.getButton(android.content.DialogInterface.BUTTON_NEUTRAL)?.setOnClickListener { save(null) }
            }
            .setNegativeButton(android.R.string.cancel, null)
            .show()
    }

    /** Compact progress/errors only. Arabic itself is drawn ON the page, never in a bottom bar. */
    private fun refreshTranslationBanner() {
        val page = translatedPage ?: return
        val progress = chapterTranslator.progress.value
        if (!translationShown || progress.chapterId != page.chapter.chapter.id) {
            translationBanner?.isVisible = false
            return
        }
        val translated = progress.pageFor(page.chapter.chapter.id, page.index)
        // A successfully translated page no longer needs a banner covering the manga.
        if (translated != null && translated.error == null && translated.blocks.isNotEmpty()) {
            translationBanner?.isVisible = false
            return
        }
        val message = when {
            translated?.error != null -> if (translated.blocks.isNotEmpty()) "ترجمة جزئية؛ اضغط لإكمالها" else "تعذرت ترجمة الصفحة؛ اضغط لإعادة المحاولة"
            translated != null -> "لا يوجد نص مكتشف؛ اضغط لإعادة الفحص"
            progress.running -> progress.message.ifBlank {
                getString(R.string.v6_translation_processing, progress.processedPages, progress.totalPages)
            }
            else -> progress.message
        }
        if (message.isBlank() || message == "اكتملت ترجمة الفصل") {
            translationBanner?.isVisible = false
            return
        }
        val chip = translationBanner ?: TextView(this).also { view ->
            view.setTextColor(Color.WHITE)
            view.background = android.graphics.drawable.GradientDrawable().apply {
                setColor(Color.argb(233, 10, 20, 39))
                cornerRadius = 18.dpToPx.toFloat()
                setStroke(1.dpToPx, Color.rgb(34, 174, 227))
            }
            view.textSize = 12f
            view.maxLines = 2
            view.ellipsize = TextUtils.TruncateAt.END
            view.maxWidth = (resources.displayMetrics.widthPixels * 0.76f).toInt()
            val pad = 10.dpToPx
            view.setPadding(pad, pad / 2, pad, pad / 2)
            view.setOnClickListener {
                val current = chapterTranslator.progress.value
                val currentPage = translatedPage ?: return@setOnClickListener
                val chapterId = currentPage.chapter.chapter.id
                if (current.chapterId != chapterId) return@setOnClickListener
                if (current.pageFor(chapterId, currentPage.index)?.error != null) {
                    retryFailedTranslations()
                } else if (!current.running && current.pageFor(chapterId, currentPage.index)?.blocks.isNullOrEmpty()) {
                    requestVisibleTranslation(currentPage, automatic = false)
                } else if (!current.running && current.processedPages == 0) {
                    // The ML Kit model itself may have failed to download; let the user restart.
                    askChapterTranslationLanguage()
                } else {
                    showCurrentPageTranslation()
                }
            }
            val root = findViewById<FrameLayout>(android.R.id.content)
            root.addView(view, FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT,
                ViewGroup.LayoutParams.WRAP_CONTENT,
                Gravity.TOP or Gravity.END,
            ).apply { topMargin = (if (BuildConfig.FLAVOR == "dev") 116 else 65).dpToPx; marginEnd = 12.dpToPx })
            translationBanner = view
        }
        chip.text = message
        chip.isVisible = true
    }

    /** Attach OCR overlays to the exact page, including a geometrically verified two-page spread. */
    fun decorateTranslationImage(
        image: ReaderPageImageView,
        page: ReaderPage,
        mergedSpread: Boolean = false,
        spreadGeometry: eu.kanade.tachiyomi.ui.reader.translation.V9SpreadGeometry? = null,
        extraPageIndex: Int = -1,
    ) {
        image.setTranslationIdentity(
            page.chapter.chapter.id, page.index, mergedSpread, spreadGeometry, extraPageIndex,
        )
        renderTranslationOnImage(image)
    }

    private fun renderTranslationOnImage(image: ReaderPageImageView) {
        val progress = chapterTranslator.progress.value
        val chapterId = image.translationChapterId
        if (chapterId == null || chapterId != translatedPage?.chapter?.chapter?.id
        ) {
            image.showTranslation(null, false, .83f, 1f)
            return
        }
        val chapterPages = translatedPage?.chapter?.pages
        val first = progress.pageFor(chapterId, image.translationPageIndex)
        val firstBlocks = displayTranslationBlocks(
            chapterPages?.getOrNull(image.translationPageIndex), first?.blocks.orEmpty(),
        )
        val spread = image.translationSpreadGeometry
        val blocks = when {
            spread != null -> {
                val second = progress.pageFor(chapterId, image.translationExtraPageIndex)
                buildList {
                    firstBlocks.forEach { add(spread.primary.project(it)) }
                    displayTranslationBlocks(
                        chapterPages?.getOrNull(image.translationExtraPageIndex), second?.blocks.orEmpty(),
                    ).forEach { add(spread.secondary.project(it)) }
                }
            }
            image.translationMergedSpread -> emptyList()
            else -> firstBlocks
        }
        image.showTranslation(
            blocks,
            translationShown && blocks.isNotEmpty(),
            translationUiPrefs.getFloat(ReaderTranslationPrefs.OPACITY, .83f),
            translationUiPrefs.getFloat(ReaderTranslationPrefs.FONT_SCALE, 1f),
            translationMode(),
            readerArabicTypography(),
        )
    }

    /** Refresh all visible holders when an OCR page completes or the reader changes orientation. */
    private fun refreshTranslationOverlays() {
        fun visit(view: View) {
            if (view is ReaderPageImageView) renderTranslationOnImage(view)
            if (view is ViewGroup) {
                for (i in 0 until view.childCount) visit(view.getChildAt(i))
            }
        }
        visit(binding.viewerContainer)
        refreshTranslationPanel()
    }

    /** Fine-grained appearance controls, saved separately from reader and source settings. */
    /** Local page marks, separate from the chapter bookmark and reader progress. */
    private fun plusPrivateMode(): Boolean =
        viewModel.manga?.let { eu.kanade.tachiyomi.source.isIncognitoModeForSource(it.source) } ?: true

    private fun plusReadyPage(): ReaderPage? {
        val page = translatedPage ?: return null
        val chapter = viewModel.getCurrentChapter() ?: return null
        if (page.chapter !== chapter || page.index !in 0 until (chapter.pages?.size ?: 0)) return null
        if (chapter.chapter.url.isBlank() || viewModel.manga?.url.isNullOrBlank()) return null
        return page
    }

    private fun togglePlusPageMark() {
        if (plusPrivateMode()) { toast(R.string.mv_plus_private_mode); return }
        val manga = viewModel.manga ?: return
        val page = plusReadyPage() ?: run { toast(R.string.mv_plus_page_not_ready); return }
        val count = page.chapter.pages?.size ?: return
        val added = plusStore.toggle(manga.source, manga.url, page.chapter.chapter.url, page.index, count)
        toast(if (added) R.string.mv_plus_mark_added else R.string.mv_plus_mark_removed)
    }

    private fun showPlusPageMarks() {
        if (plusPrivateMode()) { toast(R.string.mv_plus_private_mode); return }
        val manga = viewModel.manga ?: return
        val page = plusReadyPage() ?: run { toast(R.string.mv_plus_page_not_ready); return }
        val chapter = page.chapter
        val count = chapter.pages?.size ?: return
        val marks = plusStore.bookmarks(manga.source, manga.url, chapter.chapter.url, count)
        if (marks.isEmpty()) { toast(R.string.mv_plus_no_marks); return }
        materialAlertDialog()
            .setTitle(R.string.mv_plus_page_marks)
            .setItems(marks.map { getString(R.string.mv_plus_page_label, it + 1) }.toTypedArray()) { _, selected ->
                // Do not jump in the wrong chapter if the viewer changed while the dialog was open.
                if (!plusPrivateMode() && viewModel.getCurrentChapter() === chapter) {
                    marks.getOrNull(selected)?.let { moveToPageIndex(it) }
                }
            }
            .setNegativeButton(android.R.string.cancel, null)
            .show()
    }

    private fun finishPlusVisit() {
        val started = plusVisitStarted ?: return
        plusVisitStarted = null
        if (plusPrivateMode()) return
        val elapsed = eu.kanade.tachiyomi.ui.reader.plus.PlusReaderRules.dwellMs(
            started, android.os.SystemClock.elapsedRealtime(),
        )
        if (elapsed > 0L) plusStore.record(java.time.LocalDate.now(), elapsed)
    }

    private fun stopPlusPageObserver() {
        plusPageJob?.cancel()
        plusPageJob = null
        plusObservedPage = null
        finishPlusVisit()
    }

    private fun observePlusPage(page: ReaderPage?) {
        if (!plusForeground || plusPrivateMode()) {
            stopPlusPageObserver()
            return
        }
        if (page === plusObservedPage && plusPageJob?.isActive == true) return
        stopPlusPageObserver()
        if (page == null) return
        plusObservedPage = page
        // READY is observed asynchronously so loading time is not counted as reading time.
        plusPageJob = scope.launch {
            page.statusFlow.collect { status ->
                if (plusObservedPage !== page || !plusForeground || plusPrivateMode()) {
                    plusVisitStarted = null
                } else if (status == Page.State.READY) {
                    if (plusVisitStarted == null) plusVisitStarted = android.os.SystemClock.elapsedRealtime()
                } else {
                    finishPlusVisit()
                }
            }
        }
    }

    private fun showPlusReadingStats() {
        if (plusPrivateMode()) { toast(R.string.mv_plus_private_mode); return }
        val today = java.time.LocalDate.now()
        val rows = listOf(1, 7, 30).map { days ->
            val total = plusStore.totals(today, days)
            getString(R.string.mv_plus_stats_row, days, total.visits,
                total.durationMs / 60_000L, total.durationMs / 1000L % 60L, total.averageMs / 1000L)
        }
        materialAlertDialog()
            .setTitle(R.string.mv_plus_reading_stats)
            .setMessage(rows.joinToString("\n\n") + "\n\n" + getString(R.string.mv_plus_stats_note))
            .setPositiveButton(android.R.string.ok, null)
            .show()
    }

    /** Inspect the image already decoded by the existing reader. No new source or HTTP request. */
    private fun suggestPlusReadingMode() {
        val page = plusReadyPage() ?: run { toast(R.string.mv_plus_page_not_ready); return }
        val chapterId = page.chapter.chapter.id ?: return
        fun findImage(view: View): SubsamplingScaleImageView? {
            if (view is SubsamplingScaleImageView && view.isReady && view.sWidth > 0 && view.sHeight > 0) return view
            if (view is ViewGroup) for (i in 0 until view.childCount) {
                findImage(view.getChildAt(i))?.let { return it }
            }
            return null
        }
        fun findHolder(view: View): SubsamplingScaleImageView? {
            if (view is ReaderPageImageView && view.translationChapterId == chapterId &&
                view.translationPageIndex == page.index && !view.translationMergedSpread) return findImage(view)
            if (view is ViewGroup) for (i in 0 until view.childCount) {
                findHolder(view.getChildAt(i))?.let { return it }
            }
            return null
        }
        val image = findHolder(binding.viewerContainer)
            ?: run { toast(R.string.mv_plus_dimensions_unknown); return }
        if (!eu.kanade.tachiyomi.ui.reader.plus.PlusReaderRules.isTallPage(image.sWidth, image.sHeight)) {
            toast(R.string.mv_plus_not_tall)
            return
        }
        materialAlertDialog()
            .setTitle(R.string.mv_plus_detect_mode)
            .setMessage(R.string.mv_plus_tall_hint)
            .setPositiveButton(R.string.mv_plus_switch_webtoon) { _, _ ->
                if (translatedPage === page && viewModel.getCurrentChapter() === page.chapter) {
                    viewModel.setMangaReadingMode(ReadingModeType.WEBTOON.flagValue)
                }
            }
            .setNegativeButton(android.R.string.cancel, null)
            .show()
    }

    private fun showTranslationAppearance() {
        val fontBar = android.widget.SeekBar(this).apply {
            max = 85 // 75..160 percent, including 100
            progress = (100 * translationUiPrefs.getFloat(ReaderTranslationPrefs.FONT_SCALE, 1f)).toInt().coerceIn(75, 160) - 75
            contentDescription = "حجم خط الترجمة"
        }
        val opacityBar = android.widget.SeekBar(this).apply {
            max = 55 // 45..100 percent
            progress = (100 * translationUiPrefs.getFloat(ReaderTranslationPrefs.OPACITY, 0.83f)).toInt().coerceIn(45, 100) - 45
            contentDescription = "شفافية خلفية الترجمة"
        }
        val showButton = androidx.appcompat.widget.SwitchCompat(this).apply {
            setText(R.string.vnext_translate_show_button)
            isChecked = translationUiPrefs.getBoolean(ReaderTranslationPrefs.SHOW_BUTTON, true)
        }
        val modeChoice = androidx.appcompat.widget.AppCompatButton(this).apply {
            setText(R.string.vnext_display_mode)
            setOnClickListener { chooseTranslationMode() }
        }
        val typography = androidx.appcompat.widget.AppCompatButton(this).apply {
            setText(R.string.vnext_typography)
            setOnClickListener { showReaderArabicTypography() }
        }
        val background = androidx.appcompat.widget.AppCompatButton(this).apply {
            setText(R.string.vnext_background_title)
            setOnClickListener { chooseTranslationBackground() }
        }
        val reset = androidx.appcompat.widget.AppCompatButton(this).apply {
            setText(R.string.vnext_translate_reset)
            setOnClickListener {
                translationUiPrefs.edit().remove(ReaderTranslationPrefs.BUTTON_X).remove(ReaderTranslationPrefs.BUTTON_Y).apply()
                placeReaderTranslateButton()
            }
        }
        val fields = android.widget.LinearLayout(this).apply {
            orientation = android.widget.LinearLayout.VERTICAL
            val pad = 16.dpToPx
            setPadding(pad, pad, pad, pad)
            addView(TextView(this@ReaderActivity).apply { text = "حجم الخط: من 75% إلى 160%" })
            addView(fontBar)
            addView(TextView(this@ReaderActivity).apply { text = "تعتيم الخلفية: من 45% إلى 100%" })
            addView(opacityBar)
            if (BuildConfig.FLAVOR == "dev") {
                addView(showButton)
                addView(modeChoice)
                addView(typography)
                addView(background)
                addView(reset)
            }
        }
        androidx.appcompat.app.AlertDialog.Builder(this)
            .setTitle(R.string.v7_translation_appearance)
            .setView(fields)
            .setPositiveButton("تطبيق") { _, _ ->
                translationUiPrefs.edit()
                    .putFloat(ReaderTranslationPrefs.FONT_SCALE, (75 + fontBar.progress) / 100f)
                    .putFloat(ReaderTranslationPrefs.OPACITY, (45 + opacityBar.progress) / 100f)
                    .putBoolean(ReaderTranslationPrefs.SHOW_BUTTON, showButton.isChecked)
                    .apply()
                refreshTranslationOverlays()
                refreshReaderTranslateButton()
            }
            .setNegativeButton(android.R.string.cancel, null)
            .show()
    }

    private fun readerArabicTypography() = ReaderArabicTypography(
        ReaderArabicFont.fromStored(translationUiPrefs.getString(ReaderTranslationPrefs.FONT_FAMILY, null)),
        bold = translationUiPrefs.getBoolean(ReaderTranslationPrefs.FONT_BOLD, false),
        rightAligned = translationUiPrefs.getBoolean(ReaderTranslationPrefs.FONT_ALIGN_RIGHT, false),
        lineSpacing = translationUiPrefs.getFloat(ReaderTranslationPrefs.LINE_HEIGHT, 1f),
        background = ReaderTranslationBackground.fromStored(translationUiPrefs.getString(ReaderTranslationPrefs.BACKGROUND, null)),
    )

    private fun chooseTranslationBackground() {
        val backgrounds = ReaderTranslationBackground.entries
        androidx.appcompat.app.AlertDialog.Builder(this)
            .setTitle(R.string.vnext_background_title)
            .setSingleChoiceItems(backgrounds.map { getString(it.labelRes) }.toTypedArray(), readerArabicTypography().background.ordinal) { dialog, index ->
                translationUiPrefs.edit().putString(ReaderTranslationPrefs.BACKGROUND, backgrounds[index].name).apply()
                refreshTranslationOverlays()
                dialog.dismiss()
            }.setNegativeButton(android.R.string.cancel, null).show()
    }

    private fun showReaderArabicTypography() {
        val current = readerArabicTypography()
        val fields = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(16.dpToPx, 8.dpToPx, 16.dpToPx, 8.dpToPx)
        }
        fun toggle(label: Int, state: Boolean): androidx.appcompat.widget.SwitchCompat =
            androidx.appcompat.widget.SwitchCompat(this).apply {
                setText(label)
                isChecked = state
                fields.addView(this)
            }
        val serif = toggle(R.string.vnext_typography_serif, current.font == ReaderArabicFont.SERIF)
        val bold = toggle(R.string.vnext_typography_bold, current.bold)
        val right = toggle(R.string.vnext_typography_right, current.rightAligned)
        fields.addView(TextView(this).apply { setText(R.string.vnext_typography_spacing) })
        val spacing = android.widget.SeekBar(this).apply {
            max = 50
            progress = ((current.lineMultiplier - 1f) * 100f).toInt().coerceIn(0, max)
            contentDescription = getString(R.string.vnext_typography_spacing)
        }
        fields.addView(spacing)
        androidx.appcompat.app.AlertDialog.Builder(this)
            .setTitle(R.string.vnext_typography)
            .setView(fields)
            .setPositiveButton(R.string.vnext_translation_save) { _, _ ->
                translationUiPrefs.edit()
                    .putString(ReaderTranslationPrefs.FONT_FAMILY, if (serif.isChecked) ReaderArabicFont.SERIF.name else ReaderArabicFont.SYSTEM.name)
                    .putBoolean(ReaderTranslationPrefs.FONT_BOLD, bold.isChecked)
                    .putBoolean(ReaderTranslationPrefs.FONT_ALIGN_RIGHT, right.isChecked)
                    .putFloat(ReaderTranslationPrefs.LINE_HEIGHT, 1f + spacing.progress / 100f)
                    .apply()
                refreshTranslationOverlays()
            }
            .setNegativeButton(android.R.string.cancel, null)
            .show()
    }

    private fun retryFailedTranslations() {
        val chapter = viewModel.state.value.viewerChapters?.currChapter ?: return
        val language = lastTranslationLanguage ?: run { askChapterTranslationLanguage(); return }
        val previous = translationJob
        previous?.cancel()
        visibleTranslationRequest = null
        visibleTranslationAutomatic = false
        translationJob = scope.launch {
            previous?.join()
            try {
                chapterTranslator.translateChapter(
                    chapter, language, translatedPage?.index ?: 0, retryFailedOnly = true,
                    modelDownload = selectedModelDownload(), allowDiskCache = !plusPrivateMode(),
                )
            } catch (e: kotlinx.coroutines.CancellationException) {
                throw e
            } catch (e: Throwable) {
                toast(e.message ?: "تعذرت إعادة محاولة الترجمة")
            }
            refreshTranslationBanner()
            refreshTranslationOverlays()
        }
    }

    private var translationPanelOpen = true
    private var translationPanel: LinearLayout? = null
    private var translationPanelText: TextView? = null
    private var translationPanelScroll: android.widget.ScrollView? = null
    private var translationPanelLanguage = 0 // 0 both, 1 Arabic, 2 original
    private var translationPanelLastPage: Pair<Long, Int>? = null

    private fun translationMode(): ReaderTranslationMode {
        val default = if (BuildConfig.FLAVOR == "dev") ReaderTranslationMode.SMART_REPLACE else ReaderTranslationMode.LEGACY
        return ReaderTranslationMode.fromStored(translationUiPrefs.getString(ReaderTranslationPrefs.DISPLAY_MODE, null), default)
    }

    private fun chooseTranslationMode() {
        val modes = ReaderTranslationMode.entries
        val titles = modes.map { getString(it.labelRes) }.toTypedArray()
        androidx.appcompat.app.AlertDialog.Builder(this)
            .setTitle(R.string.vnext_display_mode)
            .setSingleChoiceItems(titles, modes.indexOf(translationMode())) { dialog, index ->
                translationUiPrefs.edit().putString(ReaderTranslationPrefs.DISPLAY_MODE, modes[index].name).apply()
                translationPanelOpen = true
                refreshTranslationOverlays()
                refreshReaderTranslateButton()
                dialog.dismiss()
            }
            .setNegativeButton(android.R.string.cancel, null)
            .show()
    }

    private fun refreshTranslationPanel() {
        val page = translatedPage
        val pageKey = page?.translationKey()
        if (pageKey == null || translationMode() != ReaderTranslationMode.TRANSLATION_PANEL ||
            !translationShown || !translationPanelOpen
        ) {
            translationPanel?.isVisible = false
            return
        }
        val result = chapterTranslator.progress.value.pageFor(pageKey.first, pageKey.second)
        val rawBlocks = result?.blocks.orEmpty()
        val displayed = displayTranslationBlocks(page, rawBlocks)
        val lines = orderedDialogueIndices(displayed, readerDialogueDirection()).map { displayed[it] }
            .filter { it.original.isNotBlank() || it.arabic.isNotBlank() }
        if (lines.isEmpty()) {
            translationPanel?.isVisible = false
            return
        }
        val text = lines.mapIndexed { index, block ->
            val dialogue = when (translationPanelLanguage) {
                1 -> block.arabic
                2 -> block.original
                else -> listOf(block.original, block.arabic).joinToString("\n")
            }
            "${index + 1}. $dialogue"
        }.joinToString("\n\n")

        val panel = translationPanel ?: createTranslationPanel()
        val style = readerArabicTypography()
        translationPanelText?.apply {
            setTypeface(android.graphics.Typeface.create(style.font.familyName, android.graphics.Typeface.NORMAL),
                if (style.bold) android.graphics.Typeface.BOLD else android.graphics.Typeface.NORMAL)
            setLineSpacing(0f, style.lineMultiplier)
            gravity = if (style.rightAligned) Gravity.TOP or Gravity.RIGHT else Gravity.TOP or Gravity.START
            textDirection = View.TEXT_DIRECTION_FIRST_STRONG
        }
        if (translationPanelText?.text?.toString() != text) translationPanelText?.text = text
        if (translationPanelLastPage != pageKey) {
            translationPanelScroll?.scrollTo(0, 0)
            translationPanelLastPage = pageKey
        }
        val host = panel.parent as? FrameLayout
        val insets = host?.rootWindowInsetsCompat?.ignoredSystemInsets
        val compactHeight = ((host?.height ?: 0) * .28f).toInt()
        val height = if (compactHeight > 0) compactHeight.coerceIn(110.dpToPx, 210.dpToPx) else 160.dpToPx
        val bottom = (insets?.bottom ?: 0) + 12.dpToPx
        val params = panel.layoutParams as FrameLayout.LayoutParams
        if (params.height != height || params.bottomMargin != bottom) {
            params.height = height
            params.bottomMargin = bottom
            panel.layoutParams = params
        }
        panel.isVisible = true
    }

    private fun createTranslationPanel(): LinearLayout {
        val host = findViewById<FrameLayout>(android.R.id.content)
        val panel = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            elevation = 5.dpToPx.toFloat()
            background = android.graphics.drawable.GradientDrawable().apply {
                setColor(Color.rgb(16, 24, 40))
                cornerRadius = 12.dpToPx.toFloat()
            }
        }
        val controls = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        fun action(label: Int, run: () -> Unit) {
            controls.addView(androidx.appcompat.widget.AppCompatButton(this).apply {
                setText(label)
                setTextColor(Color.WHITE)
                textSize = 12f
                setPadding(2.dpToPx, 0, 2.dpToPx, 0)
                minWidth = 0
                minimumWidth = 0
                setOnClickListener { run() }
            }, LinearLayout.LayoutParams(0, 48.dpToPx, 1f))
        }
        action(R.string.vnext_panel_languages) {
            val title = arrayOf(R.string.vnext_mode_dual, R.string.vnext_panel_arabic, R.string.vnext_panel_original)
            androidx.appcompat.app.AlertDialog.Builder(this)
                .setSingleChoiceItems(title.map { getString(it) }.toTypedArray(), translationPanelLanguage) { dialog, which ->
                    translationPanelLanguage = which
                    refreshTranslationPanel()
                    dialog.dismiss()
                }.show()
        }
        action(android.R.string.copy) {
            val clipboard = getSystemService(android.content.ClipboardManager::class.java)
            val text = translationPanelText?.text ?: return@action
            clipboard?.setPrimaryClip(android.content.ClipData.newPlainText(getString(R.string.vnext_mode_panel), text))
        }
        action(R.string.vnext_panel_edit) { editCurrentPageArabic() }
        action(R.string.vnext_panel_hide) {
            translationPanelOpen = false
            refreshTranslationPanel()
        }
        panel.addView(controls, LinearLayout.LayoutParams(-1, 48.dpToPx))
        val text = TextView(this).apply {
            setTextColor(Color.WHITE)
            textSize = 15f
            setPadding(10.dpToPx, 4.dpToPx, 10.dpToPx, 10.dpToPx)
            setTextIsSelectable(true)
        }
        val scroll = android.widget.ScrollView(this).apply { addView(text) }
        panel.addView(scroll, LinearLayout.LayoutParams(-1, 0, 1f))
        host.addView(panel, FrameLayout.LayoutParams(-1, 160.dpToPx, Gravity.BOTTOM).apply {
            leftMargin = 12.dpToPx
            rightMargin = 12.dpToPx
        })
        translationPanel = panel
        translationPanelText = text
        translationPanelScroll = scroll
        return panel
    }

    private fun showCurrentPageTranslation() {
        if (translationMode() == ReaderTranslationMode.TRANSLATION_PANEL) {
            translationPanelOpen = true
            translationShown = true
            refreshTranslationOverlays()
            refreshReaderTranslateButton()
            return
        }
        val page = translatedPage
        val result = page?.let { chapterTranslator.progress.value.pageFor(it.chapter.chapter.id, it.index) }
        val content = if (page != null) {
            val display = displayTranslationBlocks(page, result?.blocks.orEmpty())
            val order = if (BuildConfig.FLAVOR == "dev") orderedDialogueIndices(display, readerDialogueDirection()) else display.indices.toList()
            order.joinToString("\n") { index -> display[index].arabic }.ifBlank { "لم يُعثر على نص في هذه الصفحة" }
        } else getString(R.string.v6_translation_off)
        androidx.appcompat.app.AlertDialog.Builder(this)
            .setTitle(R.string.v6_translation_page)
            .setMessage("$content\n\n${getString(R.string.v6_translation_attribution)}")
            .setPositiveButton(android.R.string.ok, null)
            .show()
    }

    fun shiftDoublePages(
        forceShift: Boolean? = null,
        page: ReaderPage? = null,
    ) {
        (viewer as? PagerViewer)?.let { pViewer ->
            if (forceShift == pViewer.config.shiftDoublePage) return
            pViewer.config.shiftDoublePage = !pViewer.config.shiftDoublePage
            viewModel.state.value.viewerChapters?.let {
                pViewer.updateShifting(page)
                pViewer.setChaptersDoubleShift(it)
                invalidateOptionsMenu()
            }
        }
    }

    private fun popToMain() {
        if (fromUrl) {
            val intent =
                Intent(this, MainActivity::class.java).apply {
                    flags = Intent.FLAG_ACTIVITY_NEW_TASK
                }
            startActivity(intent)
            finishAfterTransition()
        } else {
            backPressedCallback?.isEnabled = false
            onBackPressedDispatcher.onBackPressed()
        }
    }

    fun reEnableBackPressedCallBack() {
        backPressedCallback?.isEnabled =
            binding.chaptersSheet.chaptersBottomSheet.sheetBehavior
                .isExpanded()
    }

    override fun finishAfterTransition() {
        if (didTransitionFromChapter && visibleChapterRange.isNotEmpty() && MainActivity.chapterIdToExitTo !in visibleChapterRange) {
            finish()
        } else {
            viewModel.onBackPressed()
            super.finishAfterTransition()
        }
    }

    override fun finish() {
        viewModel.onBackPressed()
        super.finish()
    }

    /**
     * Dispatches a key event. If the viewer doesn't handle it, call the default implementation.
     */
    override fun dispatchKeyEvent(event: KeyEvent): Boolean {
        // Consume confirm buttons so they don't activate menu buttons while theyre hidden
        if (!menuVisible && isConfirmKeyCode(event.keyCode)) {
            return true
        }
        val handled = viewer?.handleKeyEvent(event) ?: false
        return handled || super.dispatchKeyEvent(event)
    }

    override fun onKeyDown(
        keyCode: Int,
        event: KeyEvent?,
    ): Boolean {
        // Each of these should only fire once per physical press, not on every auto-repeated
        // ACTION_DOWN a held key/button generates - matching the old ACTION_UP-based firing,
        // which has no repeat concept, only a single release.
        val isInitialPress = event?.repeatCount == 0
        when (keyCode) {
            KeyEvent.KEYCODE_N -> {
                if (isInitialPress) {
                    if (viewer is R2LPagerViewer && !binding.readerNav.pageSeekbar.isVertical) {
                        binding.readerNav.leftChapter.performClick()
                    } else {
                        binding.readerNav.rightChapter.performClick()
                    }
                }
                return true
            }
            KeyEvent.KEYCODE_P -> {
                if (isInitialPress) {
                    if (viewer !is R2LPagerViewer && !binding.readerNav.pageSeekbar.isVertical) {
                        binding.readerNav.leftChapter.performClick()
                    } else {
                        binding.readerNav.rightChapter.performClick()
                    }
                }
                return true
            }
            KeyEvent.KEYCODE_L -> {
                if (isInitialPress) binding.readerNav.leftChapter.performClick()
                return true
            }
            KeyEvent.KEYCODE_R -> {
                if (isInitialPress) binding.readerNav.rightChapter.performClick()
                return true
            }
            KeyEvent.KEYCODE_E -> {
                if (isInitialPress) viewer?.moveToNext()
                return true
            }
            KeyEvent.KEYCODE_Q -> {
                if (isInitialPress) viewer?.moveToPrevious()
                return true
            }
            KeyEvent.KEYCODE_BUTTON_START -> {
                if (isInitialPress) toggleMenu()
                return true
            }
            KeyEvent.KEYCODE_MENU -> {
                if (isInitialPress && !event.isFromSource(InputDevice.SOURCE_GAMEPAD)) {
                    toggleMenu()
                }
                return true
            }
            KeyEvent.KEYCODE_BUTTON_SELECT, KeyEvent.KEYCODE_C -> {
                if (isInitialPress) toggleChapterList()
                return true
            }
            KeyEvent.KEYCODE_BUTTON_B -> {
                if (!isInitialPress) return true
                if (viewer?.isAtEndOfReader() == true) {
                    return false
                }
                if (binding.chaptersSheet.root.sheetBehavior
                        .isExpanded() &&
                    menuVisible
                ) {
                    binding.chaptersSheet.root.lastScale = binding.chaptersSheet.root.scaleX
                    binding.chaptersSheet.root.sheetBehavior
                        ?.collapse()
                    binding.chaptersSheet.chaptersBottomSheet.focusFirstReaderBottomButton()
                } else if (menuVisible) {
                    hideMenu()
                } else {
                    return false
                }
                return true
            }
            else -> return super.onKeyDown(keyCode, event)
        }
    }

    /**
     * Shows the menu and expands the chapter list sheet, or collapses it if it's already
     * expanded.
     */
    private fun toggleChapterList() {
        with(binding.chaptersSheet.chaptersBottomSheet) {
            if (sheetBehavior?.isExpanded() == false) {
                if (!menuVisible) {
                    toggleMenu()
                }
                sheetBehavior?.expand()
                focusCurrentChapter()
            } else {
                toggleMenu()
            }
        }
    }

    /**
     * Dispatches a generic motion event. If the viewer doesn't handle it, call the default
     * implementation.
     */
    override fun dispatchGenericMotionEvent(event: MotionEvent): Boolean {
        val handled = viewer?.handleGenericMotionEvent(event) ?: false
        return handled || super.dispatchGenericMotionEvent(event)
    }

    private fun buildContainerTransform(entering: Boolean): MaterialContainerTransform =
        MaterialContainerTransform(this, entering).apply {
            duration =
                (
                    resources?.getInteger(
                        if (entering) {
                            android.R.integer.config_longAnimTime
                        } else {
                            android.R.integer.config_mediumAnimTime
                        },
                    ) ?: 500
                ).toLong()
            addTarget(android.R.id.content)
        }

    /**
     * Initializes the reader menu. It sets up click listeners and the initial visibility.
     */
    @SuppressLint("ClickableViewAccessibility", "RtlHardcoded")
    private fun initializeMenu() {
        // Set binding.toolbar
        setSupportActionBar(binding.toolbar)
        if (resources.getBoolean(R.bool.v4_neon_mode)) {
            val listener = android.view.ViewTreeObserver.OnPreDrawListener {
                val indicator = binding.pageNumber
                val sheetTop = binding.chaptersSheet.root.top
                val navTop = binding.navLayout.top
                val controlsTop = if (binding.readerNav.root.isVisible && !binding.readerNav.pageSeekbar.isVertical && navTop > 0) {
                    minOf(sheetTop, navTop)
                } else sheetTop
                val shift = if (menuVisible && controlsTop > 0) {
                    val preferred = (controlsTop - 8.dpToPx - indicator.bottom).coerceAtMost(0)
                    val upperLimit = (binding.appBar.bottom + 8.dpToPx - indicator.top).coerceAtMost(0)
                    maxOf(preferred, upperLimit).toFloat()
                } else 0f
                if (indicator.translationY != shift) indicator.translationY = shift
                true
            }
            neonPageIndicatorListener = listener
            binding.root.viewTreeObserver.addOnPreDrawListener(listener)
        }
        val primaryColor =
            ColorUtils.setAlphaComponent(
                getResourceColor(R.attr.colorSurface),
                200,
            )
        if (resources.getBoolean(R.bool.v4_neon_mode)) {
            binding.appBar.setBackgroundResource(R.drawable.enhanced_reader_nav_background)
        } else {
            binding.appBar.setBackgroundColor(primaryColor)
        }
        supportActionBar?.setDisplayHomeAsUpEnabled(true)
        binding.toolbar.navigationIcon?.setTint(getResourceColor(R.attr.actionBarTintColor))
        binding.toolbar.setNavigationOnClickListener {
            popToMain()
        }

        binding.toolbar.setOnClickListener {
            viewModel.manga?.id?.let { id ->
                val intent = SearchActivity.openMangaIntent(this, id)
                startActivity(intent)
            }
        }

        with(binding.chaptersSheet) {
            with(doublePage) {
                setOnClickListener {
                    if (preferences.pageLayout().get() == PageLayout.AUTOMATIC.value) {
                        (viewer as? PagerViewer)?.config?.let { config ->
                            config.doublePages = !config.doublePages
                            reloadChapters(config.doublePages, true)
                        }
                    } else {
                        showPageLayoutMenu()
                    }
                }
                setOnLongClickListener {
                    showPageLayoutMenu()
                    true
                }
            }
            cropBordersSheetButton.setOnClickListener {
                val pref =
                    if ((viewer as? WebtoonViewer)?.hasMargins == true ||
                        (viewer is PagerViewer)
                    ) {
                        preferences.cropBorders()
                    } else {
                        preferences.cropBordersWebtoon()
                    }
                pref.toggle()
            }

            with(rotationSheetButton) {
                tooltipText = getString(R.string.rotation)

                setOnClickListener {
                    popupMenu(
                        items = OrientationType.entries.map { it.flagValue to it.stringRes },
                        selectedItemId =
                            viewModel.manga?.orientationType
                                ?: preferences.defaultOrientationType().get(),
                    ) {
                        val newOrientation = OrientationType.fromPreference(itemId)

                        viewModel.setMangaOrientationType(newOrientation.flagValue)

                        updateOrientationShortcut(newOrientation.flagValue)
                    }
                }
            }

            webviewButton.setOnClickListener {
                openMangaInBrowser()
            }

            displayOptions.setOnClickListener {
                TabbedReaderSettingsSheet(this@ReaderActivity).show()
            }

            displayOptions.setOnLongClickListener {
                TabbedReaderSettingsSheet(this@ReaderActivity, true).show()
                true
            }

            readingMode.setOnClickListener { readingMode ->
                readingMode.popupMenu(
                    items = ReadingModeType.entries.map { it.flagValue to it.stringRes },
                    selectedItemId = viewModel.manga?.readingModeType,
                ) {
                    viewModel.setMangaReadingMode(itemId)
                }
            }
        }

        listOf(preferences.cropBorders(), preferences.cropBordersWebtoon())
            .forEach { pref ->
                pref
                    .asFlow()
                    .onEach { updateCropBordersShortcut() }
                    .launchIn(scope)
            }

        preferences
            .readerVerticalSeekbarModes()
            .asFlow()
            .onEach { reapplyVerticalSeekbarLayout() }
            .launchIn(scope)
        preferences
            .readerVerticalSeekbarDockLeft()
            .asFlow()
            .onEach { reapplyVerticalSeekbarLayout() }
            .launchIn(scope)
        preferences
            .readerVerticalSeekbarHeightPercent()
            .asFlow()
            .onEach { reapplyVerticalSeekbarLayout() }
            .launchIn(scope)
        // appBar/chapters-sheet peek height only change alongside root's own height (insets, screen size), so only react to that.
        binding.root.addOnLayoutChangeListener { _, _, top, _, bottom, _, oldTop, _, oldBottom ->
            if (bottom - top != oldBottom - oldTop) reapplyVerticalSeekbarLayoutIfSizeChanged()
        }

        binding.chaptersSheet.shiftPageButton.setOnClickListener {
            shiftDoublePages()
            manuallyShiftedPages = true
        }

        binding.readerNav.leftChapter.setOnClickListener { loadAdjacentChapter(false) }
        binding.readerNav.rightChapter.setOnClickListener { loadAdjacentChapter(true) }
        // Make the existing two-page option accessible without opening a nested settings sheet.
        binding.readerNav.toggleSpread.setOnClickListener {
            val config = (viewer as? PagerViewer)?.config ?: return@setOnClickListener
            if (preferences.pageLayout().get() == PageLayout.AUTOMATIC.value) {
                config.doublePages = !config.doublePages
                reloadChapters(config.doublePages, true)
                setBottomNavButtons(PageLayout.AUTOMATIC.value)
            } else {
                preferences.pageLayout().set(
                    if (config.doublePages) PageLayout.SINGLE_PAGE.value else PageLayout.DOUBLE_PAGES.value,
                )
            }
        }

        binding.touchView.setOnTouchListener { _, event ->
            if (event.action == MotionEvent.ACTION_DOWN) {
                if (binding.chaptersSheet.chaptersBottomSheet.sheetBehavior
                        .isExpanded()
                ) {
                    binding.chaptersSheet.chaptersBottomSheet.sheetBehavior
                        ?.collapse()
                }
            }
            false
        }
        val readerNavGestureDetector = ReaderNavGestureDetector(this)
        val gestureDetector = GestureDetector(this, readerNavGestureDetector)
        with(binding.readerNav) {
            binding.readerNav.pageSeekbar.addOnSliderTouchListener(
                object : Slider.OnSliderTouchListener {
                    override fun onStartTrackingTouch(slider: Slider) {
                        readerNavGestureDetector.lockVertical = false
                        readerNavGestureDetector.hasScrollHorizontal = true
                        isScrollingThroughPagesOrChapters = true
                        isPointerAdjustingSeekbar = true
                    }

                    override fun onStopTrackingTouch(slider: Slider) {
                        isScrollingThroughPagesOrChapters = false
                        isPointerAdjustingSeekbar = false
                    }
                },
            )
            listOf(root, leftChapter, rightChapter, pageSeekbar).forEach {
                it.setOnTouchListener { _, event ->
                    val result = gestureDetector.onTouchEvent(event)
                    if (event?.action == MotionEvent.ACTION_UP) {
                        if (!result) {
                            val sheetBehavior = binding.chaptersSheet.root.sheetBehavior
                            if (sheetBehavior?.state != BottomSheetBehavior.STATE_SETTLING && !sheetBehavior.isCollapsed()) {
                                sheetBehavior?.collapse()
                            }
                        }
                        if (readerNavGestureDetector.lockVertical) {
                            return@setOnTouchListener true
                        }
                    } else if ((event?.action != MotionEvent.ACTION_UP || event.action != MotionEvent.ACTION_DOWN) && result) {
                        event.action = MotionEvent.ACTION_CANCEL
                        return@setOnTouchListener false
                    }
                    if (it == pageSeekbar) {
                        readerNavGestureDetector.lockVertical
                    } else {
                        result
                    }
                }
            }
        }

        // Init listeners on bottom menu
        binding.readerNav.pageSeekbar.addOnChangeListener { _, value, fromUser ->
            if (viewer != null && fromUser) {
                // setting isScrollingThroughPagesOrChapters here as well for d-pad navigation
                // as it is also from the user
                val wasScrollingThroughPagesOrChapters = isScrollingThroughPagesOrChapters
                isScrollingThroughPagesOrChapters = true
                val prevValue = (viewer as? PagerViewer)?.pager?.currentItem ?: -1
                moveToPageIndex(value.roundToInt())
                isScrollingThroughPagesOrChapters = wasScrollingThroughPagesOrChapters
                val newValue = (viewer as? PagerViewer)?.pager?.currentItem ?: -1
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O_MR1 &&
                    isPointerAdjustingSeekbar &&
                    ((prevValue > -1 && newValue != prevValue) || viewer !is PagerViewer)
                ) {
                    binding.readerNav.pageSeekbar.performHapticFeedback(HapticFeedbackConstants.TEXT_HANDLE_MOVE)
                }
            }
        }

        binding.readerNav.pageSeekbar.setLabelFormatter { value ->
            val pageNumber = (value + 1).roundToInt()
            (viewer as? PagerViewer)?.let {
                if (it.config.doublePages || it.config.splitPages) {
                    if (it.hasExtraPage(value.roundToInt(), viewModel.getCurrentChapter())) {
                        val invertDoublePage = (viewer as? PagerViewer)?.config?.invertDoublePages ?: false
                        return@setLabelFormatter if ((
                                !binding.readerNav.pageSeekbar.isRTL ||
                                    binding.readerNav.pageSeekbar.isVertical
                            ).xor(invertDoublePage)
                        ) {
                            "$pageNumber-${pageNumber + 1}"
                        } else {
                            "${pageNumber + 1}-$pageNumber"
                        }
                    }
                }
            }
            pageNumber.toString()
        }

        // Set initial visibility
        setMenuVisibility(menuVisible, false)
        binding.chaptersSheet.chaptersBottomSheet.sheetBehavior
            ?.isHideable = !menuVisible
        if (!menuVisible) {
            binding.chaptersSheet.chaptersBottomSheet.sheetBehavior
                ?.hide()
        }
        binding.chaptersSheet.root.sheetBehavior
            ?.isGestureInsetBottomIgnored = true
        val peek = if (resources.getBoolean(R.bool.v4_neon_mode)) 68.dpToPx else 50.dpToPx
        lastVis = window.decorView.rootWindowInsetsCompat?.isVisible(statusBars()) ?: false
        var firstPass = true
        binding.readerLayout.doOnApplyWindowInsetsCompat { _, insets, _ ->
            setNavColor(insets)
            val systemInsets = insets.getInsetsIgnoringVisibility(systemBars())
            val currentOrientation = resources.configuration.orientation
            val isLandscapeFully =
                currentOrientation == Configuration.ORIENTATION_LANDSCAPE &&
                    (preferences.landscapeCutoutBehavior().get() == 1 || Build.VERSION.SDK_INT < Build.VERSION_CODES.P)
            val vis = insets.isVisible(statusBars())
            val fullscreen = preferences.fullscreen().get()
            val systemCutoutInsets = insets.getInsetsIgnoringVisibility(systemBars() or displayCutout())
            val cutoutInsets = insets.getInsetsIgnoringVisibility(displayCutout())
            if (!firstPass && lastVis != vis && fullscreen && !isInMultiWindowMode) {
                onVisibilityChange(vis)
            }
            firstPass = false
            lastVis = vis
            wic.systemBarsBehavior = WindowInsetsControllerCompat.BEHAVIOR_DEFAULT
            if (!(fullscreen && !isInMultiWindowMode) && sheetManageNavColor) {
                binding.navBar.backgroundColor = if (!fullscreen) Color.TRANSPARENT else getResourceColor(R.attr.colorSurface)
            }
            binding.navBar.isVisible = insets.isVisible(navigationBars())
            if (insets.hasSideNavBar()) {
                if (!fullscreen) {
                    wic.isAppearanceLightNavigationBars = themeLightStatusBars
                }
                val tappableElement = insets.getInsetsIgnoringVisibility(tappableElement())
                val navOnLeft = tappableElement.left > tappableElement.right
                binding.navBar.updateLayoutParams<CoordinatorLayout.LayoutParams> {
                    val newGravity = if (navOnLeft) Gravity.LEFT else Gravity.RIGHT
                    if (gravity != newGravity) {
                        gravity = newGravity
                        height = ViewGroup.LayoutParams.MATCH_PARENT
                    }
                    width = if (navOnLeft) tappableElement.left else tappableElement.right
                }
            } else {
                binding.navBar.updateLayoutParams<CoordinatorLayout.LayoutParams> {
                    if (gravity != Gravity.BOTTOM) {
                        gravity = Gravity.BOTTOM
                        width = ViewGroup.LayoutParams.MATCH_PARENT
                    }
                    height = insets.getInsetsIgnoringVisibility(tappableElement()).bottom
                }
            }
            binding.appBar.updateLayoutParams<ViewGroup.MarginLayoutParams> {
                leftMargin = systemInsets.left
                rightMargin = systemInsets.right
            }
            binding.toolbar.updateLayoutParams<ViewGroup.MarginLayoutParams> {
                topMargin = systemInsets.top
            }
            binding.chaptersSheet.chaptersBottomSheet.updateLayoutParams<ViewGroup.MarginLayoutParams> {
                leftMargin = systemInsets.left
                rightMargin = systemInsets.right
                height = 280.dpToPx + systemInsets.bottom
            }
            binding.toolbar.updateLayoutParams<ViewGroup.MarginLayoutParams> {
                leftMargin = cutoutInsets.left
                rightMargin = cutoutInsets.right
            }
            binding.chaptersSheet.topbarLayout.updatePadding(
                left = cutoutInsets.left,
                right = cutoutInsets.right,
            )
            binding.chaptersSheet.chapterRecycler.updatePadding(
                left = cutoutInsets.left,
                right = cutoutInsets.right,
            )
            binding.navLayout.updateLayoutParams<ViewGroup.MarginLayoutParams> {
                leftMargin = 12.dpToPx + systemCutoutInsets.left
                rightMargin = 12.dpToPx + systemCutoutInsets.right
            }
            binding.chaptersSheet.root.sheetBehavior
                ?.peekHeight =
                peek + insets.getBottomGestureInsets()
            binding.chaptersSheet.chapterRecycler.updatePaddingRelative(bottom = systemInsets.bottom)
            val noInsetForFullScreen = fullscreen && !isInMultiWindowMode

            val insetsToUse = if (!fullscreen) systemCutoutInsets else systemInsets
            listOf(
                binding.viewerContainer,
                binding.navigationOverlay,
                binding.colorOverlay,
                binding.brightnessOverlay,
                binding.flashOverlay,
            ).forEach {
                it.updateLayoutParams<CoordinatorLayout.LayoutParams> {
                    if (!isLandscapeFully) {
                        val cutoutInsets =
                            insets.getInsetsIgnoringVisibility(displayCutout())
                        leftMargin = cutoutInsets.left
                        rightMargin = cutoutInsets.right
                    } else {
                        leftMargin = if (noInsetForFullScreen) 0 else insetsToUse.left
                        rightMargin = if (noInsetForFullScreen) 0 else insetsToUse.right
                    }
                    topMargin = if (noInsetForFullScreen) 0 else insetsToUse.top
                    bottomMargin = if (noInsetForFullScreen) 0 else insetsToUse.bottom
                }
            }
            binding.pageNumber.updateLayoutParams<CoordinatorLayout.LayoutParams> {
                bottomMargin = if (noInsetForFullScreen) 0 else systemInsets.bottom
            }
            binding.viewerContainer.requestLayout()
            reapplyVerticalSeekbarLayoutIfSizeChanged()
        }
    }

    private fun loadAdjacentChapter(rightButton: Boolean) {
        if (isLoading) {
            return
        }
        isScrollingThroughPagesOrChapters = true
        lifecycleScope.launch {
            val getNextChapter = (viewer is R2LPagerViewer && !binding.readerNav.pageSeekbar.isVertical).xor(rightButton)
            val adjChapter = viewModel.adjacentChapter(getNextChapter)
            if (adjChapter != null) {
                if (rightButton) {
                    binding.readerNav.rightChapter.isInvisible = true
                    binding.readerNav.rightProgress.isVisible = true
                } else {
                    binding.readerNav.leftChapter.isInvisible = true
                    binding.readerNav.leftProgress.isVisible = true
                }
                loadChapter(adjChapter)
            } else {
                toast(
                    if (getNextChapter) {
                        R.string.theres_no_next_chapter
                    } else {
                        R.string.theres_no_previous_chapter
                    },
                )
            }
        }
    }

    suspend fun loadChapter(chapter: Chapter) {
        loadChapter(ReaderChapter(chapter))
    }

    private suspend fun loadChapter(chapter: ReaderChapter) {
        val lastPage = viewModel.loadChapter(chapter) ?: return
        scope.launchUI {
            moveToPageIndex(lastPage, false, chapterChange = true)
        }
        refreshChapters()
    }

    fun setNavColor(insets: WindowInsetsCompat) {
        // Status bar is always transparent; navigationBarColor is deprecated on API 35+ (edge-to-edge
        // is enforced there and this setter is a no-op), kept only so pre-35 devices don't show the
        // system's default opaque nav bar behind our transparent content. The actual nav bar scrim is
        // drawn by binding.navBar instead, which works consistently across all API levels.
        sheetManageNavColor =
            when {
                isInMultiWindowMode -> {
                    binding.navBar.backgroundColor = getResourceColor(R.attr.colorSurfaceContainer)
                    false
                }
                insets.isBottomTappable() -> {
                    binding.navBar.backgroundColor = Color.TRANSPARENT
                    false
                }
                insets.hasSideNavBar() -> {
                    binding.navBar.backgroundColor =
                        ColorUtils.setAlphaComponent(
                            getResourceColor(R.attr.colorSurface),
                            200,
                        )
                    false
                }
                // if in portrait with 2/3 button mode, translucent nav bar
                else -> {
                    true
                }
            }
    }

    private fun showPageLayoutMenu() {
        with(binding.chaptersSheet.doublePage) {
            val config = (viewer as? PagerViewer)?.config
            val selectedId =
                when {
                    config?.doublePages == true -> PageLayout.DOUBLE_PAGES
                    config?.splitPages == true -> PageLayout.SPLIT_PAGES
                    else -> PageLayout.SINGLE_PAGE
                }
            popupMenu(
                items =
                    listOf(
                        PageLayout.SINGLE_PAGE,
                        PageLayout.DOUBLE_PAGES,
                        PageLayout.SPLIT_PAGES,
                    ).map { it.value to it.stringRes },
                selectedItemId = selectedId.value,
            ) {
                val newLayout = PageLayout.fromPreference(itemId)

                if (preferences.pageLayout().get() == PageLayout.AUTOMATIC.value) {
                    (viewer as? PagerViewer)?.config?.let { config ->
                        config.doublePages = newLayout == PageLayout.DOUBLE_PAGES
                        if (newLayout == PageLayout.SINGLE_PAGE) {
                            preferences.automaticSplitsPage().set(false)
                        } else if (newLayout == PageLayout.SPLIT_PAGES) {
                            preferences.automaticSplitsPage().set(true)
                        }
                        reloadChapters(config.doublePages, true)
                    }
                } else {
                    preferences.pageLayout().set(newLayout.value)
                }
            }
        }
    }

    fun hideMenu() {
        if (menuVisible && !isScrollingThroughPagesOrChapters) {
            setMenuVisibility(false)
        }
    }

    /**
     * Sets the visibility of the menu according to [visible] and with an optional parameter to
     * [animate] the views.
     */
    private fun setMenuVisibility(
        visible: Boolean,
        animate: Boolean = true,
    ) {
        val oldVisibility = menuVisible
        menuVisible = visible
        if (visible) coroutine?.cancel()
        binding.viewerContainer.requestLayout()
        if (visible) {
            snackbar?.dismiss()
            wic.show(systemBars())
            binding.appBar.isVisible = true
            wic.isAppearanceLightStatusBars = themeLightStatusBars
            wic.isAppearanceLightNavigationBars = themeLightStatusBars

            if (binding.chaptersSheet.chaptersBottomSheet.sheetBehavior
                    .isExpanded()
            ) {
                binding.chaptersSheet.chaptersBottomSheet.sheetBehavior
                    ?.isHideable = false
            }
            if (!binding.chaptersSheet.chaptersBottomSheet.sheetBehavior
                    .isExpanded() &&
                sheetManageNavColor
            ) {
                binding.navBar.backgroundColor = Color.TRANSPARENT
            }
            if (animate && oldVisibility != menuVisible) {
                if (!menuTemporarilyVisible) {
                    val toolbarAnimation = AnimationUtils.loadAnimation(this, R.anim.enter_from_top)
                    toolbarAnimation.doOnStart {
                        window.addFlags(WindowManager.LayoutParams.FLAG_DRAWS_SYSTEM_BAR_BACKGROUNDS)
                    }
                    toolbarAnimation.doOnEnd { delayTitleScroll() }
                    binding.appBar.startAnimation(toolbarAnimation)
                } else {
                    delayTitleScroll()
                }
                binding.chaptersSheet.chaptersBottomSheet.sheetBehavior
                    ?.collapse()
            }
        } else {
            if (preferences.fullscreen().get() && !isInMultiWindowMode) {
                wic.hide(systemBars())
                wic.systemBarsBehavior = WindowInsetsControllerCompat.BEHAVIOR_DEFAULT
            } else {
                wic.isAppearanceLightStatusBars = false
                wic.isAppearanceLightNavigationBars = window.decorView.rootWindowInsetsCompat?.hasSideNavBar() == true
            }

            if (animate && binding.appBar.isVisible) {
                val toolbarAnimation = AnimationUtils.loadAnimation(this, R.anim.exit_to_top)
                toolbarAnimation.doOnEnd {
                    binding.appBar.isVisible = false
                    stopTitleScroll()
                }
                binding.appBar.startAnimation(toolbarAnimation)
                binding.chaptersSheet.chaptersBottomSheet.sheetBehavior
                    ?.isHideable = true
                binding.chaptersSheet.chaptersBottomSheet.sheetBehavior
                    ?.hide()
            } else if (!animate) {
                binding.appBar.isVisible = false
                stopTitleScroll()
            }
        }
        menuTemporarilyVisible = false
    }

    /**
     * Called from the view model when a manga is ready. Used to instantiate the appropriate viewer
     * and the binding.toolbar title.
     */
    private fun setManga(manga: Manga) {
        val prevViewer = viewer
        val noDefault = manga.viewer_flags == -1
        val mangaViewer = viewModel.getMangaReadingMode()
        val newViewer =
            when (mangaViewer) {
                ReadingModeType.LEFT_TO_RIGHT.flagValue -> L2RPagerViewer(this)
                ReadingModeType.VERTICAL.flagValue -> VerticalPagerViewer(this)
                ReadingModeType.WEBTOON.flagValue -> WebtoonViewer(this)
                ReadingModeType.CONTINUOUS_VERTICAL.flagValue -> WebtoonViewer(this, hasMargins = true)
                else -> R2LPagerViewer(this)
            }

        val currentReadingMode = viewModel.manga?.readingModeType ?: 0
        if (noDefault &&
            currentReadingMode > 0 &&
            currentReadingMode != preferences.defaultReadingMode()
        ) {
            snackbar =
                binding.readerLayout.snack(
                    getString(
                        R.string.reading_,
                        getString(
                            when (mangaViewer) {
                                ReadingModeType.RIGHT_TO_LEFT.flagValue -> R.string.right_to_left_viewer
                                ReadingModeType.VERTICAL.flagValue -> R.string.vertical_viewer
                                ReadingModeType.WEBTOON.flagValue, ReadingModeType.CONTINUOUS_VERTICAL.flagValue -> R.string.long_strip
                                else -> R.string.left_to_right_viewer
                            },
                        ).lowercase(Locale.getDefault()),
                    ),
                    4000,
                ) {
                    setAction(R.string.use_default) {
                        viewModel.setMangaReadingMode(0)
                    }
                }
        }

        if (window.sharedElementEnterTransition is MaterialContainerTransform &&
            Build.VERSION.SDK_INT < Build.VERSION_CODES.S
        ) {
            // Wait until transition is complete to avoid crash on API 26
            window.sharedElementEnterTransition.addListener(
                onEnd = { setOrientation(viewModel.getMangaOrientationType()) },
            )
        } else {
            setOrientation(viewModel.getMangaOrientationType())
        }

        // Destroy previous viewer if there was one
        if (prevViewer != null) {
            prevViewer.destroy()
            binding.viewerContainer.removeAllViews()
        }
        viewer = newViewer
        binding.viewerContainer.addView(newViewer.getView())
        // Existing OCR overlays are not tied to the prior orientation/view instance.
        refreshTranslationOverlays()

        if (newViewer is R2LPagerViewer && !binding.readerNav.pageSeekbar.isVertical) {
            binding.readerNav.leftChapter.tooltipText = getString(R.string.next_chapter)
            binding.readerNav.rightChapter.tooltipText = getString(R.string.previous_chapter)
        } else {
            binding.readerNav.leftChapter.tooltipText = getString(R.string.previous_chapter)
            binding.readerNav.rightChapter.tooltipText = getString(R.string.next_chapter)
        }

        if (newViewer is PagerViewer) {
            newViewer.config.hingeGapSize = hingeGapSize
            if (preferences.pageLayout().get() == PageLayout.AUTOMATIC.value) {
                setDoublePageMode(newViewer)
            }
            lastShiftDoubleState?.let { newViewer.config.shiftDoublePage = it }
        }

        binding.navigationOverlay.isLTR = viewer !is R2LPagerViewer
        binding.viewerContainer.setBackgroundColor(
            if (viewer is WebtoonViewer) {
                Color.BLACK
            } else {
                getResourceColor(R.attr.background)
            },
        )

        supportActionBar?.title = manga.title

        binding.readerNav.pageSeekbar.isRTL =
            if (binding.readerNav.pageSeekbar.isVertical) {
                val params =
                    binding.navLayout.layoutParams as CoordinatorLayout.LayoutParams
                params.anchorGravity == Gravity.TOP or Gravity.END
            } else {
                newViewer is R2LPagerViewer
            }
        reapplyVerticalSeekbarLayout()

        binding.pleaseWait.isVisible = true
        binding.pleaseWait.startAnimation(AnimationUtils.loadAnimation(this, R.anim.fade_in_long))
        invalidateOptionsMenu()
        updateCropBordersShortcut()
        updateBottomShortcuts()
        val viewerMode =
            ReadingModeType.fromPreference(
                viewModel.state.value.manga
                    ?.readingModeType ?: 0,
            )
        binding.chaptersSheet.readingMode.setIconResource(viewerMode.iconRes)
        startPostponedEnterTransition()
    }

    override fun onPause() {
        plusForeground = false
        stopPlusPageObserver()
        viewModel.saveCurrentChapterReadingProgress()
        super.onPause()
    }

    override fun onResume() {
        super.onResume()
        plusForeground = true
        observePlusPage(translatedPage)
        viewModel.setReadStartTime()
    }

    override fun onMultiWindowModeChanged(
        isInMultiWindowMode: Boolean,
        newConfig: Configuration,
    ) {
        super.onMultiWindowModeChanged(isInMultiWindowMode, newConfig)
        config?.setFullscreen()
        (viewer as? PagerViewer)?.refreshCutoutInsets()
        if (isInMultiWindowMode) {
            wic.show(systemBars())
        } else if (!menuVisible && preferences.fullscreen().get()) {
            wic.hide(systemBars())
            wic.systemBarsBehavior = WindowInsetsControllerCompat.BEHAVIOR_DEFAULT
        }
        binding.root.requestApplyInsets()
    }

    fun reloadChapters(
        doublePages: Boolean,
        force: Boolean = false,
    ) {
        val pViewer = viewer as? PagerViewer ?: return
        pViewer.updateShifting()
        if (!force && pViewer.config.autoDoublePages) {
            setDoublePageMode(pViewer)
        } else {
            pViewer.config.doublePages = doublePages
            if (pViewer.config.autoDoublePages) {
                pViewer.config.splitPages = preferences.automaticSplitsPage().get() && !pViewer.config.doublePages
            }
        }
        if (doublePages) {
            // If we're moving from single to double, we want the current page to be the first page
            viewModel.getCurrentChapter()?.let { chapter ->
                // The slider can represent the trailing page of a spread, not its reading anchor.
                val visiblePage = translatedPage?.takeIf { it.chapter === chapter }
                chapter.requestedPage = visiblePage?.index ?: chapter.chapter.last_page_read
                chapter.pageForResume()?.let { page ->
                    pViewer.hasMoved = false
                    pViewer.config.shiftDoublePage = shouldShiftDoublePages(page.index)
                }
            }
        }
        viewModel.state.value.viewerChapters?.let {
            pViewer.setChaptersDoubleShift(it)
        }
        invalidateOptionsMenu()
    }

    private fun shouldShiftDoublePages(currentIndex: Int): Boolean {
        val currentChapter = viewModel.getCurrentChapter()
        return (
            currentIndex +
                (currentChapter?.pages?.take(currentIndex)?.count { it.alonePage } ?: 0)
        ) % 2 != 0
    }

    /**
     * Called from the view model whenever a new [viewerChapters] have been set. It delegates the
     * method to the current viewer, but also set the subtitle on the binding.toolbar.
     */
    fun setChapters(viewerChapters: ViewerChapters) {
        binding.pleaseWait.clearAnimation()
        binding.pleaseWait.isVisible = false
        if (indexChapterToShift != null && indexPageToShift != null) {
            viewerChapters.currChapter.pages?.find { it.index == indexPageToShift && it.chapter.chapter.id == indexChapterToShift }?.let {
                (viewer as? PagerViewer)?.updateShifting(it)
            }
            indexChapterToShift = null
            indexPageToShift = null
        }
        val currentChapterPageCount = viewerChapters.currChapter.pages?.size ?: 1
        binding.readerNav.root.visibility =
            when {
                currentChapterPageCount == 1 -> View.GONE
                binding.chaptersSheet.root.sheetBehavior
                    .isCollapsed() -> View.VISIBLE
                else -> View.INVISIBLE
            }
        if (lastShiftDoubleState == null) {
            manuallyShiftedPages = false
        }
        lastShiftDoubleState = null
        viewer?.setChapters(viewerChapters)
        intentPageNumber?.let { moveToPageIndex(it) }
        intentPageNumber = null
        val chapter = viewerChapters.currChapter.chapter
        binding.toolbar.subtitle = viewModel.manga?.let { manga ->
            chapter.preferredChapterName(this, manga, preferences)
        }.orEmpty()

        listOfNotNull(getTitleTextView(), getSubtitleTextView()).forEach { textView ->
            textView.ellipsize = TextUtils.TruncateAt.MARQUEE
            textView.marqueeRepeatLimit = -1
            textView.isSingleLine = true
            textView.isFocusable = true
            textView.isFocusableInTouchMode = true
            textView.isHorizontalFadingEdgeEnabled = true
            textView.setFadingEdgeLength(16.dpToPx)
            textView.setHorizontallyScrolling(true)
        }

        if (viewerChapters.nextChapter == null && viewerChapters.prevChapter == null) {
            binding.readerNav.startCell.isVisible = false
            binding.readerNav.endCell.isVisible = false
        } else if (viewer is R2LPagerViewer && !binding.readerNav.pageSeekbar.isVertical) {
            binding.readerNav.leftChapter.alpha = if (viewerChapters.nextChapter != null) 1f else 0.5f
            binding.readerNav.rightChapter.alpha = if (viewerChapters.prevChapter != null) 1f else 0.5f
        } else {
            binding.readerNav.rightChapter.alpha = if (viewerChapters.nextChapter != null) 1f else 0.5f
            binding.readerNav.leftChapter.alpha = if (viewerChapters.prevChapter != null) 1f else 0.5f
        }
        if (didTransitionFromChapter) {
            MainActivity.chapterIdToExitTo = viewerChapters.currChapter.chapter.id ?: 0L
        }
    }

    private fun getTitleTextView(): TextView? = getTextViewsWithText(binding.toolbar.title)

    private fun getSubtitleTextView(): TextView? = getTextViewsWithText(binding.toolbar.subtitle)

    private fun getTextViewsWithText(text: CharSequence?): TextView? {
        if (text.isNullOrBlank()) return null
        val viewTopComparator = Comparator<View> { view1, view2 -> view1.top - view2.top }
        val textViews =
            binding.toolbar.children
                .filterIsInstance<TextView>()
                .filter { TextUtils.equals(it.text, text) }
                .toList()
        return if (textViews.isEmpty()) null else Collections.max(textViews, viewTopComparator)
    }

    private fun delayTitleScroll() {
        val list = listOfNotNull(getTitleTextView(), getSubtitleTextView())
        if (list.isNotEmpty()) {
            scope.launchUI {
                delay(1.seconds)
                if (menuVisible) {
                    list.forEach { it.isSelected = true }
                }
            }
        }
    }

    private fun stopTitleScroll() = listOfNotNull(getTitleTextView(), getSubtitleTextView()).forEach { it.isSelected = false }

    /**
     * Called from the view model if the initial load couldn't load the pages of the chapter. In
     * this case the activity is closed and a toast is shown to the user.
     */
    private fun setInitialChapterError(error: Throwable) {
        Timber.e(error)
        finish()
        toast(error.message)
    }

    /**
     * Called from the view model whenever it's loading the next or previous chapter. It shows or
     * dismisses a non-cancellable dialog to prevent user interaction according to the value of
     * [show]. This is only used when the next/previous buttons on the binding.toolbar are clicked; the
     * other cases are handled with chapter transitions on the viewers and chapter preloading.
     */
    private fun setProgressDialog(show: Boolean) {
        if (!show) {
            binding.readerNav.startCell.isVisible = true
            binding.readerNav.endCell.isVisible = true
            binding.readerNav.leftChapter.isVisible = true
            binding.readerNav.rightChapter.isVisible = true

            binding.readerNav.leftProgress.isVisible = false
            binding.readerNav.rightProgress.isVisible = false
            binding.chaptersSheet.root.resetChapter()
        }
        if (show) {
            isLoading = true
        } else {
            scope.launchIO {
                delay(100.milliseconds)
                isLoading = false
            }
        }
    }

    /**
     * Moves the viewer to the given page [index]. It does nothing if the viewer is null or the
     * page is not found.
     */
    private fun moveToPageIndex(
        index: Int,
        animated: Boolean = true,
        chapterChange: Boolean = false,
    ) {
        val viewer = viewer ?: return
        val currentChapter = viewModel.getCurrentChapter() ?: return
        val page = currentChapter.pages?.getOrNull(index) ?: return
        viewer.moveToPage(page, animated)
        if (chapterChange) {
            isScrollingThroughPagesOrChapters = false
        }
    }

    private fun refreshChapters() {
        binding.chaptersSheet.chaptersBottomSheet.refreshList()
    }

    /**
     * Briefly flashes the screen black/white to reduce ghosting on e-ink displays.
     */
    private fun flashPage() {
        if (!preferences.flashOnPageChange().get()) return

        val interval = preferences.flashPageInterval().get().coerceAtLeast(1)
        val shouldFlash = flashTimesCalled % interval == 0
        flashTimesCalled++
        if (!shouldFlash) return

        val durationHalf = preferences.flashDurationMillis().get() / 2L
        val color = preferences.flashColor().get()

        flashJob?.cancel()
        flashJob =
            scope.launch {
                binding.flashOverlay.isVisible = true
                binding.flashOverlay.setBackgroundColor(
                    if (color == FlashColor.BLACK) Color.BLACK else Color.WHITE,
                )
                delay(durationHalf)
                if (color == FlashColor.WHITE_BLACK) {
                    binding.flashOverlay.setBackgroundColor(Color.BLACK)
                }
                delay(durationHalf)
                binding.flashOverlay.isVisible = false
            }
    }

    /**
     * Called from the viewer whenever a [page] is marked as active. It updates the values of the
     * bottom menu and delegates the change to the view model.
     */
    @SuppressLint("SetTextI18n")
    fun onPageSelected(
        page: ReaderPage,
        hasExtraPage: Boolean,
    ) {
        viewModel.onPageSelected(page, hasExtraPage)
        // A reader chapter change invalidates the prior chapter's translation work.
        val translatingId = chapterTranslator.progress.value.chapterId
        if (translatingId != null && translatingId != page.chapter.chapter.id) {
            translationJob?.cancel()
            translationBanner?.isVisible = false
        }
        (page.chapter.pageLoader as? eu.kanade.tachiyomi.ui.reader.loader.HttpPageLoader)
            ?.focusOnPage(page.index)
        val selectedKey = page.translationKey()
        if (visibleTranslationRequest?.let { it != selectedKey } == true) translationJob?.cancel()
        translatedPage = page
        refreshReaderTranslateButton()
        observePlusPage(page)
        startAutoTranslationIfConfigured(page)
        refreshTranslationBanner()
        refreshTranslationOverlays()
        flashPage()
        val pages = page.chapter.pages ?: return

        val currentPage =
            if (hasExtraPage) {
                val invertDoublePage = (viewer as? PagerViewer)?.config?.invertDoublePages ?: false
                if ((
                        !binding.readerNav.pageSeekbar.isRTL ||
                            binding.readerNav.pageSeekbar.isVertical
                    ).xor(invertDoublePage)
                ) {
                    "${page.number}-${page.number + 1}"
                } else {
                    "${page.number + 1}-${page.number}"
                }
            } else {
                "${page.number}${if (page.firstHalf == false) "*" else ""}"
            }

        val totalPages = pages.size.toString()
        if (hingeGapSize > 0) {
            binding.pageNumber.updateLayoutParams<CoordinatorLayout.LayoutParams> {
                marginStart = (binding.root.width) / 2 + hingeGapSize
            }
        }
        binding.pageNumber.text = if (resources.isLTR) "$currentPage/$totalPages" else "$totalPages/$currentPage"
        if (viewer is R2LPagerViewer && !binding.readerNav.pageSeekbar.isVertical) {
            binding.readerNav.rightPageText.text = currentPage
            binding.readerNav.leftPageText.text = totalPages
        } else {
            binding.readerNav.leftPageText.text = currentPage
            binding.readerNav.rightPageText.text = totalPages
        }
        if (binding.chaptersSheet.chaptersBottomSheet.selectedChapterId != page.chapter.chapter.id) {
            binding.chaptersSheet.chaptersBottomSheet.refreshList()
        }
        // Set seekbar progress
        binding.readerNav.pageSeekbar.valueTo = max(pages.lastIndex.toFloat(), 1f)
        val progress = page.index + if (hasExtraPage) 1 else 0
        // For a double page, show the last 2 pages as if it was the final part of the seekbar
        binding.readerNav.pageSeekbar.value = (if (progress == pages.lastIndex) progress else page.index).toFloat()
    }

    /**
     * Called from the viewer whenever a [page] is long clicked. A bottom sheet with a list of
     * actions to perform is shown.
     */
    fun onPageLongTap(
        page: ReaderPage,
        extraPage: ReaderPage? = null,
    ) {
        val items =
            if (extraPage != null) {
                listOf(
                    MaterialMenuSheet.MenuSheetItem(
                        3,
                        R.drawable.ic_outline_share_24dp,
                        R.string.share_second_page,
                    ),
                    MaterialMenuSheet.MenuSheetItem(
                        4,
                        R.drawable.ic_outline_save_24dp,
                        R.string.save_second_page,
                    ),
                    MaterialMenuSheet.MenuSheetItem(
                        5,
                        R.drawable.ic_outline_photo_24dp,
                        R.string.set_second_page_as_cover,
                    ),
                    MaterialMenuSheet.MenuSheetItem(
                        0,
                        R.drawable.ic_share_24dp,
                        R.string.share_first_page,
                    ),
                    MaterialMenuSheet.MenuSheetItem(
                        1,
                        R.drawable.ic_save_24dp,
                        R.string.save_first_page,
                    ),
                    MaterialMenuSheet.MenuSheetItem(
                        2,
                        R.drawable.ic_photo_24dp,
                        R.string.set_first_page_as_cover,
                    ),
                    MaterialMenuSheet.MenuSheetItem(
                        6,
                        R.drawable.ic_share_all_outline_24dp,
                        R.string.share_combined_pages,
                    ),
                    MaterialMenuSheet.MenuSheetItem(
                        7,
                        R.drawable.ic_save_all_outline_24dp,
                        R.string.save_combined_pages,
                    ),
                )
            } else {
                listOf(
                    MaterialMenuSheet.MenuSheetItem(
                        0,
                        R.drawable.ic_share_24dp,
                        R.string.share,
                    ),
                    MaterialMenuSheet.MenuSheetItem(
                        1,
                        R.drawable.ic_save_24dp,
                        R.string.save,
                    ),
                    MaterialMenuSheet.MenuSheetItem(
                        2,
                        R.drawable.ic_photo_24dp,
                        R.string.set_as_cover,
                    ),
                )
            }
        MaterialMenuSheet(this, items) { _, item ->
            when (item) {
                0 -> shareImage(page)
                1 -> saveImage(page)
                2 -> showSetCoverPrompt(page)
                3 -> extraPage?.let { shareImage(it) }
                4 -> extraPage?.let { saveImage(it) }
                5 -> extraPage?.let { showSetCoverPrompt(it) }
                6, 7 ->
                    extraPage?.let { secondPage ->
                        (viewer as? PagerViewer)?.let { viewer ->
                            val isLTR = (viewer !is R2LPagerViewer).xor(viewer.config.invertDoublePages)
                            val bg = ThemeUtil.readerBackgroundColor(viewer.config.readerTheme)
                            if (item == 6) {
                                viewModel.shareImages(page, secondPage, isLTR, bg)
                            } else {
                                viewModel.saveImages(page, secondPage, isLTR, bg)
                            }
                        }
                    }
            }
            true
        }.show()
        if (binding.chaptersSheet.root.sheetBehavior
                .isExpanded()
        ) {
            binding.chaptersSheet.root.sheetBehavior
                ?.collapse()
        }
    }

    /**
     * Called from the viewer when the given [chapter] should be preloaded. It should be called when
     * the viewer is reaching the beginning or end of a chapter or the transition page is active.
     */
    fun requestPreloadChapter(chapter: ReaderChapter) {
        lifecycleScope.launch {
            viewModel.preloadChapter(chapter)
        }
    }

    /**
     * Called from the viewer to toggle the visibility of the menu. It's implemented on the
     * viewer because each one implements its own touch and key events.
     */
    fun toggleMenu() {
        setMenuVisibility(!menuVisible)
    }

    /**
     * Called from the viewer to show the menu.
     */
    fun showMenu() {
        if (!menuVisible) {
            setMenuVisibility(true)
        }
    }

    /**
     * Called from the page sheet. It delegates the call to the view model to do some IO, which
     * will call [onShareImageResult] with the path the image was saved on when it's ready.
     */
    private fun shareImage(page: ReaderPage) {
        viewModel.shareImage(page)
    }

    private fun showSetCoverPrompt(page: ReaderPage) {
        if (page.status != Page.State.READY) return

        materialAlertDialog()
            .setMessage(R.string.use_image_as_cover)
            .setPositiveButton(android.R.string.ok) { _, _ ->
                setAsCover(page)
            }.setNegativeButton(android.R.string.cancel, null)
            .show()
    }

    /**
     * Called from the view model when a page is ready to be shared. It shows Android's default
     * sharing tool.
     */
    private fun onShareImageResult(
        file: File,
        page: ReaderPage,
        secondPage: ReaderPage? = null,
    ) {
        val manga = viewModel.manga ?: return
        val chapter = page.chapter.chapter

        val decimalFormat =
            DecimalFormat("#.###", DecimalFormatSymbols().apply { decimalSeparator = '.' })

        val pageNumber =
            if (secondPage != null) {
                getString(
                    R.string.pages_,
                    if (resources.isLTR) "${page.number}-${page.number + 1}" else "${page.number + 1}-${page.number}",
                )
            } else {
                getString(R.string.page_, page.number)
            }
        val text = "${manga.title}: ${if (chapter.isRecognizedNumber) {
            getString(R.string.chapter_, decimalFormat.format(chapter.chapter_number))
        } else {
            chapter.preferredChapterName(this, manga, preferences)
        }
        }, $pageNumber"

        val stream = file.getUriCompat(this)
        val intent =
            Intent(Intent.ACTION_SEND).apply {
                putExtra(Intent.EXTRA_TEXT, text)
                putExtra(Intent.EXTRA_STREAM, stream)
                flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_GRANT_READ_URI_PERMISSION
                clipData = ClipData.newRawUri(null, stream)
                type = "image/*"
            }
        startActivity(Intent.createChooser(intent, getString(R.string.share)))
    }

    override fun onProvideAssistContent(outContent: AssistContent) {
        super.onProvideAssistContent(outContent)
        val chapterUrl = viewModel.getChapterUrl() ?: return
        outContent.webUri = chapterUrl.toUri()
    }

    /**
     * Called from the page sheet. It delegates saving the image of the given [page] on external
     * storage to the viewModel.
     */
    private fun saveImage(page: ReaderPage) {
        viewModel.saveImage(page)
    }

    /**
     * Called from the view model when a page is saved or fails. It shows a message or logs the
     * event depending on the [result].
     */
    private fun onSaveImageResult(result: ReaderViewModel.SaveImageResult) {
        when (result) {
            is ReaderViewModel.SaveImageResult.Success -> {
                toast(R.string.picture_saved)
            }
            is ReaderViewModel.SaveImageResult.Error -> {
                Timber.e(result.error)
            }
        }
    }

    /**
     * Called from the page sheet. It delegates setting the image of the given [page] as the
     * cover to the viewModel.
     */
    private fun setAsCover(page: ReaderPage) {
        viewModel.setAsCover(page)
    }

    /**
     * Called from the view model when a page is set as cover or fails. It shows a different message
     * depending on the [result].
     */
    private fun onSetAsCoverResult(result: ReaderViewModel.SetAsCoverResult) {
        toast(
            when (result) {
                Success -> R.string.cover_updated
                AddToLibraryFirst -> R.string.must_be_in_library_to_edit
                Error -> R.string.failed_to_update_cover
            },
        )
    }

    private fun showTrackingError(errors: List<Pair<TrackService, String?>>) {
        if (errors.isEmpty()) return
        snackbar?.dismiss()
        val errorText =
            if (errors.size > 1) {
                getString(R.string.failed_to_update_, errors.joinToString(", ") { getString(it.first.nameRes()) })
            } else {
                val (service, errorMessage) = errors.first()
                buildSpannedString {
                    if (errorMessage != null) {
                        val icon =
                            contextCompatDrawable(service.getLogo())
                                ?.mutate()
                                ?.run {
                                    (this as? BitmapDrawable)?.run {
                                        val newBitmap =
                                            createBitmap(
                                                intrinsicWidth,
                                                intrinsicHeight,
                                                bitmap.config ?: Bitmap.Config.ARGB_8888,
                                            )
                                        val canvas = Canvas(newBitmap)
                                        val bgColor = ColorUtils.setAlphaComponent(service.getLogoColor(), 255)
                                        canvas.drawColor(bgColor)
                                        canvas.drawBitmap(bitmap, 0f, 0f, null)
                                        newBitmap.toDrawable(resources)
                                    } ?: this
                                }?.apply {
                                    val size =
                                        resources.getDimension(com.google.android.material.R.dimen.design_snackbar_text_size)
                                    val dRatio = intrinsicWidth / intrinsicHeight.toFloat()
                                    setBounds(0, 0, (size * dRatio).roundToInt(), size.roundToInt())
                                } ?: return
                        val alignment =
                            if (Build.VERSION.SDK_INT >=
                                Build.VERSION_CODES.Q
                            ) {
                                DynamicDrawableSpan.ALIGN_CENTER
                            } else {
                                DynamicDrawableSpan.ALIGN_BASELINE
                            }
                        inSpans(ImageSpan(icon, alignment)) { append("image") }
                        append(" - $errorMessage")
                    }
                }
            }
        snackbar = binding.readerLayout.snack(errorText, 5000)
    }

    private fun onVisibilityChange(visible: Boolean) {
        if (visible && !menuTemporarilyVisible && !menuVisible && !binding.appBar.isVisible) {
            menuTemporarilyVisible = true
            coroutine =
                scope.launchUI {
                    delay(2.seconds)
                    if (window.decorView.rootWindowInsetsCompat?.isVisible(statusBars()) == true) {
                        menuTemporarilyVisible = false
                        setMenuVisibility(false)
                    }
                }
            val fullscreen = preferences.fullscreen().get()
            if (sheetManageNavColor) {
                binding.navBar.backgroundColor =
                    if (!fullscreen) {
                        Color.TRANSPARENT
                    } else {
                        ColorUtils.setAlphaComponent(
                            getResourceColor(R.attr.colorSurface),
                            if (binding.root.rootWindowInsetsCompat?.hasSideNavBar() == true) {
                                255
                            } else {
                                179
                            },
                        )
                    }
            }
            binding.appBar.isVisible = true
            val toolbarAnimation = AnimationUtils.loadAnimation(this, R.anim.enter_from_top)
            toolbarAnimation.doOnStart {
                window.addFlags(WindowManager.LayoutParams.FLAG_DRAWS_SYSTEM_BAR_BACKGROUNDS)
            }
            binding.appBar.startAnimation(toolbarAnimation)
        } else if (!visible && (menuTemporarilyVisible || menuVisible)) {
            if (menuTemporarilyVisible && !menuVisible) {
                setMenuVisibility(false)
            }
            coroutine?.cancel()
        }
    }

    private fun setCutoutMode() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            binding.root.requestApplyInsets()
        }
    }

    private fun setDoublePageMode(viewer: PagerViewer) {
        val currentOrientation = resources.configuration.orientation
        viewer.config.doublePages = (currentOrientation == Configuration.ORIENTATION_LANDSCAPE)
        if (viewer.config.autoDoublePages) {
            viewer.config.splitPages = preferences.automaticSplitsPage().get() && !viewer.config.doublePages
        }
    }

    private fun handleIntentAction(intent: Intent): Boolean {
        val uri = intent.data ?: return false
        if (!viewModel.canLoadUrl(uri)) {
            openInBrowser(uri.toString(), true)
            finishAfterTransition()
            return true
        }
        setMenuVisibility(visible = false, animate = true)
        scope.launch(Dispatchers.IO) {
            try {
                intentPageNumber = viewModel.intentPageNumber(uri)
                viewModel.loadChapterURL(uri)
            } catch (e: Exception) {
                withContext(Dispatchers.Main) {
                    setInitialChapterError(e)
                }
            }
        }
        return true
    }

    private fun openMangaInBrowser() {
        val source = viewModel.getSource() ?: return
        val chapterUrl = viewModel.getChapterUrl() ?: return
        val mangaTitle = viewModel.manga?.title ?: return

        val intent =
            WebViewActivity.newIntent(
                applicationContext,
                chapterUrl,
                source.id,
                mangaTitle,
            )
        startActivity(intent)
    }

    /**
     * Forces the user preferred [orientation] on the activity.
     */
    fun setOrientation(orientation: Int) {
        val newOrientation = OrientationType.fromPreference(orientation)
        if (newOrientation.flag != requestedOrientation) {
            requestedOrientation = newOrientation.flag
        }
    }

    /**
     * Class that handles the user preferences of the reader.
     */
    private inner class ReaderConfig {
        var showNewChapter = false

        /**
         * Initializes the reader subscriptions.
         */
        init {
            preferences
                .defaultOrientationType()
                .asFlow()
                .drop(1)
                .onEach {
                    delay(250.milliseconds)
                    setOrientation(viewModel.getMangaOrientationType())
                }.launchIn(scope)

            preferences.showPageNumber().asImmediateFlowIn(scope) { setPageNumberVisibility(it) }

            preferences
                .landscapeCutoutBehavior()
                .asFlow()
                .drop(1)
                .onEach { setCutoutMode() }
                .launchIn(scope)

            preferences.fullscreen().asImmediateFlowIn(scope) { setFullscreen() }

            preferences.keepScreenOn().asImmediateFlowIn(scope) { setKeepScreenOn(it) }

            preferences.customBrightness().asImmediateFlowIn(scope) { setCustomBrightness(it) }

            preferences.colorFilter().asImmediateFlowIn(scope) { setColorFilter(it) }

            preferences.colorFilterMode().asImmediateFlowIn(scope) {
                setColorFilter(preferences.colorFilter().get())
            }

            merge(preferences.grayscale().asFlow(), preferences.invertedColors().asFlow())
                .onEach { setLayerPaint(preferences.grayscale().get(), preferences.invertedColors().get()) }
                .launchIn(lifecycleScope)

            preferences.alwaysShowChapterTransition().asImmediateFlowIn(scope) {
                showNewChapter = it
            }

            preferences.pageLayout().asImmediateFlowIn(scope) { setBottomNavButtons(it) }

            preferences
                .automaticSplitsPage()
                .asFlow()
                .drop(1)
                .onEach {
                    val isPaused = !this@ReaderActivity.lifecycle.currentState.isAtLeast(Lifecycle.State.RESUMED)
                    if (isPaused) {
                        (viewer as? PagerViewer)?.config?.let { config ->
                            reloadChapters(config.doublePages, true)
                        }
                    }
                }.launchIn(scope)

            preferences.readerBottomButtons().asImmediateFlowIn(scope) { updateBottomShortcuts() }
        }

        /**
         * Sets the visibility of the bottom page indicator according to [visible].
         */
        private fun setPageNumberVisibility(visible: Boolean) {
            binding.pageNumber.visibility = if (visible) View.VISIBLE else View.INVISIBLE
        }

        /**
         * Sets the fullscreen reading mode (immersive)
         */
        fun setFullscreen() {
            WindowCompat.setDecorFitsSystemWindows(window, false)
            wic.systemBarsBehavior = WindowInsetsControllerCompat.BEHAVIOR_DEFAULT
            binding.root.rootWindowInsetsCompat?.let { setNavColor(it) }
            binding.root.requestApplyInsets()
        }

        /**
         * Sets the keep screen on mode according to [enabled].
         */
        private fun setKeepScreenOn(enabled: Boolean) {
            if (enabled) {
                window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
            } else {
                window.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
            }
        }

        /**
         * Sets the custom brightness overlay according to [enabled].
         */
        private fun setCustomBrightness(enabled: Boolean) {
            if (enabled) {
                preferences
                    .customBrightnessValue()
                    .asFlow()
                    .sample(100.milliseconds)
                    .onEach { setCustomBrightnessValue(it) }
                    .launchIn(scope)
            } else {
                setCustomBrightnessValue(0)
            }
        }

        /**
         * Sets the color filter overlay according to [enabled].
         */
        private fun setColorFilter(enabled: Boolean) {
            if (enabled) {
                preferences
                    .colorFilterValue()
                    .asFlow()
                    .sample(100.milliseconds)
                    .onEach { setColorFilterValue(it) }
                    .launchIn(scope)
            } else {
                binding.colorOverlay.isVisible = false
            }
        }

        private fun getCombinedPaint(
            grayscale: Boolean,
            invertedColors: Boolean,
        ): Paint =
            Paint().apply {
                colorFilter =
                    ColorMatrixColorFilter(
                        ColorMatrix().apply {
                            if (grayscale) {
                                setSaturation(0f)
                            }
                            if (invertedColors) {
                                postConcat(
                                    ColorMatrix(
                                        floatArrayOf(
                                            -1f,
                                            0f,
                                            0f,
                                            0f,
                                            255f,
                                            0f,
                                            -1f,
                                            0f,
                                            0f,
                                            255f,
                                            0f,
                                            0f,
                                            -1f,
                                            0f,
                                            255f,
                                            0f,
                                            0f,
                                            0f,
                                            1f,
                                            0f,
                                        ),
                                    ),
                                )
                            }
                        },
                    )
            }

        /**
         * Sets the brightness of the screen. Range is [-75, 100].
         * From -75 to -1 a semi-transparent black view is overlaid with the minimum brightness.
         * From 1 to 100 it sets that value as brightness.
         * 0 sets system brightness and hides the overlay.
         */
        private fun setCustomBrightnessValue(value: Int) {
            // Calculate and set reader brightness.
            val readerBrightness =
                when {
                    value > 0 -> {
                        value / 100f
                    }
                    value < 0 -> {
                        0.01f
                    }
                    else -> WindowManager.LayoutParams.BRIGHTNESS_OVERRIDE_NONE
                }

            window.attributes = window.attributes.apply { screenBrightness = readerBrightness }

            // Set black overlay visibility.
            if (value < 0) {
                binding.brightnessOverlay.isVisible = true
                val alpha = (abs(value) * 2.56).toInt()
                binding.brightnessOverlay.setBackgroundColor(Color.argb(alpha, 0, 0, 0))
            } else {
                binding.brightnessOverlay.isVisible = false
            }
        }

        /**
         * Sets the color filter [value].
         */
        private fun setColorFilterValue(value: Int) {
            binding.colorOverlay.isVisible = true
            binding.colorOverlay.setFilterColor(value, preferences.colorFilterMode().get())
        }

        private fun setLayerPaint(
            grayscale: Boolean,
            invertedColors: Boolean,
        ) {
            val paint = if (grayscale || invertedColors) getCombinedPaint(grayscale, invertedColors) else null
            binding.viewerContainer.setLayerType(View.LAYER_TYPE_HARDWARE, paint)
        }
    }
}

private fun isConfirmKeyCode(keyCode: Int): Boolean =
    keyCode == KeyEvent.KEYCODE_BUTTON_A ||
        keyCode == KeyEvent.KEYCODE_DPAD_CENTER ||
        keyCode == KeyEvent.KEYCODE_ENTER ||
        keyCode == KeyEvent.KEYCODE_NUMPAD_ENTER ||
        keyCode == KeyEvent.KEYCODE_SPACE
