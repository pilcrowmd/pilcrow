// SPDX-License-Identifier: GPL-3.0-or-later
// Copyright (C) 2026 pleree

package com.pilcrowmd

import android.content.Intent
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.SystemClock
import android.util.Log
import androidx.activity.compose.setContent
import androidx.appcompat.app.AppCompatActivity
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.State
import androidx.compose.runtime.mutableStateOf
import androidx.core.content.IntentCompat
import androidx.core.splashscreen.SplashScreen.Companion.installSplashScreen
import androidx.core.view.WindowCompat
import androidx.lifecycle.viewmodel.compose.viewModel
import com.pilcrowmd.BuildConfig
import com.pilcrowmd.ui.screen.MainScreen
import com.pilcrowmd.viewmodel.FilePanelViewModel
import com.pilcrowmd.viewmodel.ImageFolderViewModel
import com.pilcrowmd.viewmodel.MarkdownViewModel
import com.pilcrowmd.viewmodel.NoteLinksViewModel
import com.pilcrowmd.viewmodel.NotesFoldersViewModel
import com.pilcrowmd.viewmodel.WelcomePromptsViewModel

/** How long the branded splash stays up so its lines→¶ morph plays, and the most it may ever stay. */
private const val SPLASH_DISPLAY_MS = 900L

/** Saved-state key: the Activity's current intent has already been handed to the app (M-139). */
private const val KEY_INTENT_HANDLED = "com.pilcrowmd.INTENT_HANDLED"

/**
 * Pilcrow main activity.
 * Single-activity Compose app. No Hilt — manual ViewModel construction (simplicity-first).
 *
 * Dependency injection: contentResolver → LocalFileRepository → MarkdownViewModel, LocalStorageManager
 * Essential safeguards and hard constraints:
 * - No data loss: LocalFileRepository uses atomic write via sync()
 * - Content fidelity: UTF-8 round-trip without normalization
 * - Render never crashes: MarkwonRenderer handles unsupported syntax gracefully
 * - Design fidelity: All colors from token layer, no hardcoded hex
 */
class MainActivity : AppCompatActivity() {
    // The most recent intent-provided file URI, held as Compose *state* so the app
    // reacts both at launch (cold) and while already running (warm). The earlier version stored
    // a plain field read once by a LaunchedEffect(Unit), so a file opened while running never
    // loaded. The composable observes this state and loads on each change.
    private val _intentFileUri = mutableStateOf<Uri?>(null)
    val intentFileUri: State<Uri?> get() = _intentFileUri

    // S8-A115: text shared with no file, opened as a new unsaved document.
    private val _intentSharedText = mutableStateOf<String?>(null)
    val intentSharedText: State<String?> get() = _intentSharedText

    // True once the current intent's file has been consumed by the app. Saved across recreation,
    // because getIntent() survives recreation too: without this, every rotation re-published the
    // launch file and loaded it over whatever the user had opened since (M-139). Set only on
    // consumption, not on publish, so a recreation that lands before the first composition still
    // opens the file.
    private var intentHandled = false

    override fun onCreate(savedInstanceState: Bundle?) {
        // Install the system splash before super.onCreate so the OS draws the branded launch frame
        // (Theme.Pilcrow.Splash) and then hands back to Theme.Pilcrow. Presentation chrome only —
        // no save-path contact.
        val splashScreen = installSplashScreen()
        super.onCreate(savedInstanceState)
        // Whether this process was launched to open a specific file (vs a plain launcher start).
        // Gates the stranded-WAL-slot dialog: auto-pop only on a launcher start, never on a file open.
        val launchedToOpenFile = isFileOpenIntent(intent)
        // Hold the splash so the lines→¶ morph actually plays before it dismisses. On a fast device
        // first-frame-ready is near-instant, so without this the animation was imperceptible ("too
        // quick / unfinished"). Whoever opens a note from another app wants the note, not the morph:
        // there the splash goes as soon as MainScreen has something to show (S8-A206). SPLASH_DISPLAY_MS
        // is an *upper bound* in both cases, regardless of app state, so the splash can never hang.
        // A return after the system ended the app opens no file, so it keeps the whole time. A rotation
        // has no splash: there the hold only leaves the screen black, so it ends with the content too.
        val alreadyHandled = savedInstanceState?.getBoolean(KEY_INTENT_HANDLED) == true
        val rotated = lastNonConfigurationInstance != null
        val endsWithContent = launchedToOpenFile && (rotated || !alreadyHandled)
        val splashStart = SystemClock.uptimeMillis()
        var contentReady = false
        var lightBars = false
        splashScreen.setKeepOnScreenCondition {
            !(endsWithContent && contentReady) && SystemClock.uptimeMillis() - splashStart < SPLASH_DISPLAY_MS
        }
        // Without this Android 12 and later play the logo for a minimum time of their own, then fade to the note.
        if (endsWithContent && Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            splashScreen.setOnExitAnimationListener { splash ->
                splash.remove()
                // The splash leaves the bars with white icons, which cannot be read on Light's pale bars.
                val bars = WindowCompat.getInsetsController(window, window.decorView)
                bars.isAppearanceLightStatusBars = lightBars
                bars.isAppearanceLightNavigationBars = lightBars
            }
        }
        setContent {
            PilcrowApp(
                context = this,
                intentUri = intentFileUri,
                onIntentConsumed = ::consumeIntentFileUri,
                sharedText = intentSharedText,
                launchedToOpenFile = launchedToOpenFile,
                onContentReady = { contentReady = true },
                onBarsStyled = { light -> lightBars = light },
            )
        }

        // Handle intent-opened file (ACTION_VIEW from file manager, ACTION_SEND from share sheet),
        // unless a previous instance of this Activity already consumed it (M-139).
        if (alreadyHandled) {
            intentHandled = true
        } else {
            handleIntentFile(intent)
        }
    }

    override fun onSaveInstanceState(outState: Bundle) {
        super.onSaveInstanceState(outState)
        outState.putBoolean(KEY_INTENT_HANDLED, intentHandled)
    }

    /** True if [intent] launched the app to open a specific file (ACTION_VIEW data / ACTION_SEND stream). */
    private fun isFileOpenIntent(intent: Intent?): Boolean =
        intent != null && (handedOverUri(intent) != null || sharedText(intent) != null)

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent) // keep getIntent() current for the running Activity
        // Handle intent when app is already running
        // (e.g., user taps a .md file while Pilcrow is open).
        handleIntentFile(intent)
    }

    /**
     * Extract URI from intent (ACTION_VIEW or ACTION_SEND), take persistent permission,
     * and store for the app to load.
     */
    private fun handleIntentFile(intent: Intent) {
        val uri = handedOverUri(intent)
        if (uri == null) {
            // S8-A115: a share of plain text with no file opens as a new unsaved document.
            sharedText(intent)?.let {
                intentHandled = false
                _intentSharedText.value = it
            }
            return
        }
        // Persist the grant so the file can be reopened later — only when the sender offered a
        // persistable one (S8-A115); a one-off grant lasts while this task lives. Taken here, before
        // the URI is published, so the load sees a persisted write grant and opens writable.
        if (intent.flags and Intent.FLAG_GRANT_PERSISTABLE_URI_PERMISSION != 0) {
            takePermission(uri, write = intent.flags and Intent.FLAG_GRANT_WRITE_URI_PERMISSION != 0)
        }
        // Publish for PilcrowApp to observe and load. A new file is not handled until consumed.
        intentHandled = false
        _intentFileUri.value = uri
    }

    /** The file another app handed over: "Open with" / Edit (data) or Share (stream). */
    private fun handedOverUri(intent: Intent): Uri? = when (intent.action) {
        Intent.ACTION_VIEW, Intent.ACTION_EDIT -> intent.data
        Intent.ACTION_SEND -> IntentCompat.getParcelableExtra(intent, Intent.EXTRA_STREAM, Uri::class.java)
        else -> null
    }

    /** Plain text shared with no file attached, or null. */
    private fun sharedText(intent: Intent): String? =
        if (intent.action == Intent.ACTION_SEND && intent.type?.startsWith("text/") == true) {
            intent.getCharSequenceExtra(Intent.EXTRA_TEXT)?.toString()?.takeIf { it.isNotEmpty() }
        } else {
            null
        }

    /**
     * Take persistent read permission for the given URI so it remains accessible after restart.
     * Some content providers don't support this; fail gracefully. A provider that refuses read and
     * write together may still persist the read, as `LocalFileRepository` does (S8-A128).
     */
    private fun takePermission(uri: Uri, write: Boolean) {
        val read = Intent.FLAG_GRANT_READ_URI_PERMISSION
        try {
            contentResolver.takePersistableUriPermission(
                uri,
                if (write) read or Intent.FLAG_GRANT_WRITE_URI_PERMISSION else read,
            )
        } catch (e: SecurityException) {
            if (write) takePermission(uri, write = false) else Log.w("MainActivity", "No persistent read for $uri", e)
        } catch (e: Exception) {
            // Some file managers don't support persistent permissions; fail gracefully.
            // File still loads in this session but won't be re-openable after app restart.
            Log.w("MainActivity", "Could not take persistent permission for $uri", e)
        }
    }

    /**
     * Mark the intent's file as handled. Clearing the Compose mirror stops a re-load on the next
     * recomposition; [intentHandled], saved in [onSaveInstanceState], stops one on the next
     * Activity *recreation*, which is the case that mattered (M-139).
     */
    fun consumeIntentFileUri() {
        _intentFileUri.value = null
        _intentSharedText.value = null // S8-A115: or the shared text, whichever the intent carried
        intentHandled = true
    }
}

/**
 * Root composable for Pilcrow app.
 * Constructs ViewModel with repository and storage implementations.
 * Wires up MainScreen with full state management and SAF integration.
 * Handles intent-opened files via PilcrowApp initialization.
 */
@Suppress("LongParameterList") // what the Activity hands over, and what it hears back
@Composable
fun PilcrowApp(
    context: android.content.Context,
    intentUri: androidx.compose.runtime.State<android.net.Uri?>,
    onIntentConsumed: () -> Unit,
    launchedToOpenFile: Boolean = false,
    sharedText: androidx.compose.runtime.State<String?> = androidx.compose.runtime.mutableStateOf(null),
    onContentReady: () -> Unit = {},
    onBarsStyled: (light: Boolean) -> Unit = {},
) {
    MaterialTheme {
        // Obtain the composition root (AppContainer) from the Application instance.
        // applicationContext is always available and never destroyed until process death,
        // so this is safe for retained ViewModels (Safeguard: ViewModel never holds
        // an Activity reference, only applicationContext-derived dependencies).
        val appContext = context.applicationContext
        val container = (appContext as PilcrowApplication).container

        // Obtain the ViewModel from the factory, which injects dependencies from the container.
        // viewModel() retains the instance across recomposition and Activity recreation
        // (device rotation, etc.), so open file/mode/scroll survive.
        val viewModel: MarkdownViewModel = viewModel(
            factory = MarkdownViewModel.provideFactory(container),
        )
        val prompts: WelcomePromptsViewModel = viewModel(
            factory = WelcomePromptsViewModel.provideFactory(container),
        )

        // Evaluate stranded WAL slots once per process start. Detection always
        // runs; the dialog auto-pops only on a launcher start with slots — never on a file open.
        androidx.compose.runtime.LaunchedEffect(Unit) {
            viewModel.evaluateStrandedSlotsOnStart(openingFileFromIntent = launchedToOpenFile)
        }

        // Intent-opened files (cold start + warm intent while running).
        // The Activity owns intentUri as Compose state and passes it down. The app observes
        // it without needing to downcast the context to MainActivity.
        androidx.compose.runtime.LaunchedEffect(intentUri.value) {
            if (intentUri.value != null) {
                val uri = intentUri.value!!
                // The grant was persisted by the Activity, only as far as the sender's flags
                // allow (S8-A115). openFromIntent guards against losing unsaved edits in the
                // current file (Safeguard 1).
                viewModel.openFromIntent(uri)
                onIntentConsumed()
            }
        }

        androidx.compose.runtime.LaunchedEffect(sharedText.value) {
            sharedText.value?.let {
                viewModel.newDocumentFromSharedText(it)
                onIntentConsumed()
            }
        }

        // Main screen: toolbar + welcome/preview/editor content.
        // Thread the MarkwonRenderer to MainScreen so it doesn't construct one in the UI layer.
        MainScreen(
            viewModel = viewModel,
            prompts = prompts,
            context = context,
            onContentReady = onContentReady,
            onBarsStyled = onBarsStyled,
            renderer = container.markwonRenderer,
            mermaidRenderer = container.mermaidRenderer,
            // M-93: the banner and folder picker for a note's pictures.
            imageFolderViewModel = viewModel(factory = ImageFolderViewModel.provideFactory(container)),
            // M-162b: the Files screen and its New and Updated marks.
            notesFoldersViewModel = viewModel(factory = NotesFoldersViewModel.provideFactory(container)),
            noteLinksViewModel = viewModel(factory = NoteLinksViewModel.provideFactory(container)),
            // S8-A142: the file panel's Favorites; built only when the panel can show.
            filePanelViewModel = if (BuildConfig.FILE_PANEL) {
                viewModel(factory = FilePanelViewModel.provideFactory(container))
            } else {
                null
            },
        )
    }
}
