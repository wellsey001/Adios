package com.wellsey.adios

import android.Manifest
import android.app.PictureInPictureParams
import android.content.pm.PackageManager
import android.os.Build
import android.content.Intent
import android.content.pm.ActivityInfo
import android.content.res.Configuration
import android.net.Uri
import android.os.Bundle
import android.util.Rational
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.IntentSenderRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.activity.viewModels
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.List
import androidx.compose.material.icons.filled.Home
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalConfiguration
import androidx.core.content.ContextCompat
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import com.google.android.gms.auth.api.identity.AuthorizationRequest
import com.google.android.gms.auth.api.identity.AuthorizationResult
import com.google.android.gms.auth.api.identity.Identity
import com.google.android.gms.common.api.ApiException
import com.google.android.gms.common.api.CommonStatusCodes
import com.google.android.gms.common.api.Scope
import com.wellsey.adios.data.YouTubeSync
import com.wellsey.adios.data.YtIds
import com.wellsey.adios.ui.AppViewModel
import com.wellsey.adios.ui.ChannelScreen
import com.wellsey.adios.ui.LibraryScreen
import com.wellsey.adios.ui.MiniPlayer
import com.wellsey.adios.ui.FeedScreen
import com.wellsey.adios.ui.AdiosTheme
import com.wellsey.adios.ui.PlayerScreen
import com.wellsey.adios.ui.SearchScreen
import com.wellsey.adios.ui.SettingsScreen
import com.wellsey.adios.ui.VideoSurface

class MainActivity : ComponentActivity() {

    private val vm: AppViewModel by viewModels()

    private var fullscreen by mutableStateOf(false)
    private var inPip by mutableStateOf(false)

    private val importLauncher =
        registerForActivityResult(ActivityResultContracts.OpenDocument()) { uri: Uri? ->
            uri?.let { vm.importFile(it) }
        }

    private val exportLauncher =
        registerForActivityResult(ActivityResultContracts.CreateDocument("application/json")) { uri: Uri? ->
            uri?.let { vm.exportTo(it) }
        }

    private val authLauncher =
        registerForActivityResult(ActivityResultContracts.StartIntentSenderForResult()) { result ->
            if (result.data == null) {
                vm.toast("Sign-in cancelled")
                return@registerForActivityResult
            }
            try {
                val auth = Identity.getAuthorizationClient(this)
                    .getAuthorizationResultFromIntent(result.data)
                handleAuth(auth)
            } catch (e: ApiException) {
                vm.toast(describeAuthError(e.statusCode))
            } catch (e: Exception) {
                vm.toast("Sign-in failed: ${e.message}")
            }
        }

    override fun onCreate(savedInstanceState: Bundle?) {
        enableEdgeToEdge()
        super.onCreate(savedInstanceState)
        Opening.play(this, savedInstanceState, R.raw.opening, 0xFF0F2B28.toInt())
        handleIntent(intent)

        setContent {
        androidx.compose.foundation.layout.Box(androidx.compose.ui.Modifier.fillMaxSize()) {
            AdiosTheme {
com.wellsey.adios.SeasonalTheme {
                val np by vm.nowPlaying.collectAsState()
                val expandedPlayer by vm.playerExpanded.collectAsState()
                val landscape = LocalConfiguration.current.orientation == Configuration.ORIENTATION_LANDSCAPE
                val immersive = np != null && expandedPlayer && (fullscreen || landscape)

                LaunchedEffect(immersive) { setSystemBarsHidden(immersive) }

                when {
                    inPip && np != null -> VideoSurface(
                        vm, Modifier.fillMaxSize(),
                        showControls = false, onFullscreenToggle = {},
                    )
                    immersive -> {
                        BackHandler { exitFullscreen() }
                        VideoSurface(
                            vm, Modifier.fillMaxSize(),
                            showControls = true,
                            onFullscreenToggle = { if (!it) exitFullscreen() else enterFullscreen() },
                        )
                    }
                    else -> MainScaffold()
                }
            }
}
        
            if (!inPip) com.wellsey.adios.SeasonalLayer()
        }
    }
    }

    @Composable
    private fun MainScaffold() {
        val np by vm.nowPlaying.collectAsState()
        val expandedPlayer by vm.playerExpanded.collectAsState()
        val channel by vm.channel.collectAsState()
        val busy by vm.busy.collectAsState()
        var tab by rememberSaveable { mutableStateOf(0) }
        val snackbar = remember { SnackbarHostState() }
        val showFullPlayer = np != null && expandedPlayer

        LaunchedEffect(Unit) {
            vm.messages.collect { snackbar.showSnackbar(it) }
        }
        LaunchedEffect(np?.videoId) {
            if (np != null) askForNotificationPermission()
        }

        Scaffold(
            snackbarHost = { SnackbarHost(snackbar) },
            bottomBar = {
                if (!showFullPlayer) {
                    Column {
                        if (np != null) MiniPlayer(vm)
                        NavigationBar {
                            listOf(
                                Triple("Feed", Icons.Filled.Home, 0),
                                Triple("Search", Icons.Filled.Search, 1),
                                Triple("Library", Icons.Filled.List, 2),
                                Triple("Settings", Icons.Filled.Settings, 3),
                            ).forEach { (label, icon, index) ->
                                NavigationBarItem(
                                    selected = tab == index && channel == null,
                                    onClick = { vm.closeChannel(); tab = index },
                                    icon = { Icon(icon, contentDescription = label) },
                                    label = { Text(label) },
                                )
                            }
                        }
                    }
                }
            },
        ) { padding ->
            Box(Modifier.fillMaxSize().padding(padding)) {
                when {
                    showFullPlayer -> {
                        BackHandler { vm.collapsePlayer() }
                        PlayerScreen(
                            vm,
                            onFullscreenToggle = { if (it) enterFullscreen() else exitFullscreen() },
                            onShare = ::shareLink,
                        )
                    }
                    channel != null -> {
                        BackHandler { vm.closeChannel() }
                        ChannelScreen(vm)
                    }
                    else -> when (tab) {
                        0 -> FeedScreen(vm, onImport = ::launchImport, onSync = ::startYouTubeSync)
                        1 -> SearchScreen(vm)
                        2 -> LibraryScreen(vm, onImport = ::launchImport, onSync = ::startYouTubeSync)
                        else -> SettingsScreen(
                            vm,
                            onImport = ::launchImport,
                            onExport = { exportLauncher.launch("adios-subscriptions.json") },
                            onSync = ::startYouTubeSync,
                            onOpenUrl = ::openUrl,
                        )
                    }
                }
            }
        }

        busy?.let { message ->
            AlertDialog(
                onDismissRequest = {},
                confirmButton = {},
                icon = { CircularProgressIndicator() },
                text = { Text(message) },
            )
        }
    }

    private var askedForNotifications = false

    private val notificationPermission =
        registerForActivityResult(ActivityResultContracts.RequestPermission()) { }

    /** Android 13+: the playback and download notifications need permission. Asked once per launch. */
    private fun askForNotificationPermission() {
        if (askedForNotifications || Build.VERSION.SDK_INT < 33) return
        askedForNotifications = true
        if (ContextCompat.checkSelfPermission(this, Manifest.permission.POST_NOTIFICATIONS) !=
            PackageManager.PERMISSION_GRANTED
        ) {
            notificationPermission.launch(Manifest.permission.POST_NOTIFICATIONS)
        }
    }

    // ------------------------------------------------------------ intents

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        handleIntent(intent)
    }

    private fun handleIntent(intent: Intent?) {
        val link = when (intent?.action) {
            Intent.ACTION_VIEW -> intent.dataString
            Intent.ACTION_SEND -> YtIds.firstYoutubeLink(intent.getStringExtra(Intent.EXTRA_TEXT))
            else -> null
        } ?: return
        vm.playUrl(link)
    }

    private fun launchImport() = importLauncher.launch(arrayOf("*/*"))

    private fun shareLink(url: String) {
        startActivity(
            Intent.createChooser(
                Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_TEXT, url),
                null,
            )
        )
    }

    private fun openUrl(url: String) {
        runCatching { startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url))) }
    }

    // ------------------------------------------------------------ YouTube sync

    private fun startYouTubeSync() {
        val request = AuthorizationRequest.Builder()
            .setRequestedScopes(listOf(Scope(YouTubeSync.SCOPE)))
            .build()
        Identity.getAuthorizationClient(this)
            .authorize(request)
            .addOnSuccessListener { result ->
                if (result.hasResolution()) {
                    val pending = result.pendingIntent
                    if (pending != null) {
                        authLauncher.launch(IntentSenderRequest.Builder(pending.intentSender).build())
                    }
                } else {
                    handleAuth(result)
                }
            }
            .addOnFailureListener { e ->
                val code = (e as? ApiException)?.statusCode
                vm.toast(if (code != null) describeAuthError(code) else "Sign-in failed: ${e.message}")
            }
    }

    private fun describeAuthError(code: Int): String = when (code) {
        CommonStatusCodes.DEVELOPER_ERROR ->
            "Google sign-in isn't set up for this build (error 10). See the README: the OAuth client " +
                "needs package com.wellsey.adios and the SHA-1 of the key this APK was signed with."
        CommonStatusCodes.CANCELED, 12501 -> "Sign-in cancelled"
        CommonStatusCodes.NETWORK_ERROR -> "Sign-in failed: no connection to Google"
        else -> "Sign-in failed: ${CommonStatusCodes.getStatusCodeString(code)} ($code)"
    }

    private fun handleAuth(result: AuthorizationResult) {
        val token = result.accessToken
        if (token.isNullOrBlank()) vm.toast("No access granted") else vm.syncWithToken(token)
    }

    // ------------------------------------------------------------ fullscreen + PiP

    private fun enterFullscreen() {
        fullscreen = true
        requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE
    }

    private fun exitFullscreen() {
        fullscreen = false
        requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_PORTRAIT
        // Hand rotation back to the sensor once we're upright again.
        window.decorView.postDelayed({
            if (!fullscreen) requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_UNSPECIFIED
        }, 1500)
    }

    private fun setSystemBarsHidden(hidden: Boolean) {
        val controller = WindowCompat.getInsetsController(window, window.decorView)
        if (hidden) {
            controller.systemBarsBehavior = WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
            controller.hide(WindowInsetsCompat.Type.systemBars())
        } else {
            controller.show(WindowInsetsCompat.Type.systemBars())
        }
    }

    override fun onUserLeaveHint() {
        super.onUserLeaveHint()
        // Pressing Home while a video plays pops it into a floating window.
        if (vm.nowPlaying.value != null && vm.player.isPlaying && vm.playerExpanded.value) {
            runCatching {
                enterPictureInPictureMode(
                    PictureInPictureParams.Builder().setAspectRatio(Rational(16, 9)).build()
                )
            }
        }
    }

    override fun onPictureInPictureModeChanged(isInPictureInPictureMode: Boolean, newConfig: Configuration) {
        super.onPictureInPictureModeChanged(isInPictureInPictureMode, newConfig)
        inPip = isInPictureInPictureMode
    }
}
