package com.thapp.gamebooster

import com.thapp.gamebooster.engines.display.DisplayEngine
import android.os.Bundle
import androidx.activity.SystemBarStyle
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.appcompat.app.AppCompatActivity
import androidx.compose.material3.windowsizeclass.ExperimentalMaterial3WindowSizeClassApi
import androidx.compose.material3.windowsizeclass.calculateWindowSizeClass
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.lifecycleScope
import com.thapp.gamebooster.ads.AdsManager
import com.thapp.gamebooster.ads.RewardedAdController
import com.thapp.gamebooster.infrastructure.adb_wireless.AdbTunnelOrchestrator
import com.thapp.gamebooster.infrastructure.persistence.normal.AppearancePreferences
import com.thapp.gamebooster.legal.LegalConsentRepository
import com.thapp.gamebooster.presentation.EXTRA_DESTINATION
import com.thapp.gamebooster.presentation.ExternalDestination
import com.thapp.gamebooster.presentation.LEGACY_EXTRA_DESTINATION
import com.thapp.gamebooster.ui.design.components.ProvideWindowLayout
import com.thapp.gamebooster.ui.design.tokens.ObsidianTheme
import com.thapp.gamebooster.ui.shell.AppShell
import dagger.hilt.android.AndroidEntryPoint
import javax.inject.Inject
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.receiveAsFlow
import kotlinx.coroutines.launch

@AndroidEntryPoint
class MainActivity : AppCompatActivity() {

    private val externalDestinations = Channel<ExternalDestination>(Channel.BUFFERED)
    private val externalDestinationFlow = externalDestinations.receiveAsFlow()

    @Inject
    lateinit var adsManager: AdsManager

    @Inject
    lateinit var rewardedAdController: RewardedAdController

    @Inject
    lateinit var legalConsentRepository: LegalConsentRepository

    @Inject
    lateinit var appearancePreferences: AppearancePreferences

    @Inject
    lateinit var displayEngine: DisplayEngine

    @Inject
    lateinit var adbTunnel: AdbTunnelOrchestrator

    @OptIn(ExperimentalMaterial3WindowSizeClassApi::class)
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        dispatchExternalDestination(intent)
        enableEdgeToEdge(
            statusBarStyle = SystemBarStyle.dark(android.graphics.Color.TRANSPARENT),
            navigationBarStyle = SystemBarStyle.dark(android.graphics.Color.TRANSPARENT),
        )

        rewardedAdController.attachActivity(this)
        lifecycleScope.launch {
            legalConsentRepository.state.first { it.isCurrentVersionAccepted }
            runCatching {
                adsManager.initializeAdsSdk(this@MainActivity)
            }
        }

        lifecycleScope.launch {
            displayEngine.requestedRefreshRateHz.collect { hz ->
                val info = displayEngine.readRefreshRateInfo()
                val modeId = if (hz != null && info != null) displayEngine.findModeIdForRefreshRate(info, hz) else null
                displayEngine.applyPreferredModeToWindow(window, modeId)
            }
        }

        setContent {
            val appearance by appearancePreferences.state.collectAsStateWithLifecycle()
            LaunchedEffect(appearance.immersiveMode) {
                val controller = WindowCompat.getInsetsController(window, window.decorView)
                controller.systemBarsBehavior =
                    WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
                if (appearance.immersiveMode) {
                    controller.hide(WindowInsetsCompat.Type.systemBars())
                } else {
                    controller.show(WindowInsetsCompat.Type.systemBars())
                }
            }
            ObsidianTheme(
                fontScalePercent = appearance.fontScalePercent,
                reduceAnimations = appearance.reduceAnimations,
            ) {
                ProvideWindowLayout(calculateWindowSizeClass(this@MainActivity).widthSizeClass) {
                    AppShell(externalNavigation = externalDestinationFlow)
                }
            }
        }
    }

    override fun onNewIntent(intent: android.content.Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        dispatchExternalDestination(intent)
    }

    private fun dispatchExternalDestination(intent: android.content.Intent?) {
        val received = intent ?: return
        val externalValue = received.getStringExtra(EXTRA_DESTINATION)
            ?: received.getStringExtra(LEGACY_EXTRA_DESTINATION)
            ?: return
        received.removeExtra(EXTRA_DESTINATION)
        received.removeExtra(LEGACY_EXTRA_DESTINATION)
        setIntent(received)
        val destination = ExternalDestination.fromExternalValue(externalValue) ?: return
        externalDestinations.trySend(destination)
    }

    override fun onResume() {
        super.onResume()
        rewardedAdController.attachActivity(this)
        lifecycleScope.launch(Dispatchers.IO) {
            runCatching { adbTunnel.ensureConnectedIfPaired() }
        }
    }

    override fun onDestroy() {
        rewardedAdController.detachActivity(this)
        super.onDestroy()
    }
}
