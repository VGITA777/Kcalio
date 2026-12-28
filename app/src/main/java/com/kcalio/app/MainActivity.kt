package com.kcalio.app

import android.graphics.Color
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.material3.ContainedLoadingIndicator
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.kcalio.app.di.AppContainerState
import com.kcalio.app.ui.navigation.AppNavDisplay
import com.kcalio.app.ui.theme.KcalioTheme

class MainActivity : ComponentActivity() {
    @OptIn(ExperimentalMaterial3ExpressiveApi::class)
    override fun onCreate(savedInstanceState: Bundle?) {
        enableEdgeToEdge()
        super.onCreate(savedInstanceState)

        val appContainer = (application as KcalioApplication).appContainer

        setContent {
            val themePreferences by appContainer.themePreferences.collectAsStateWithLifecycle()
            val systemDark = isSystemInDarkTheme()
            val darkTheme = themePreferences.resolveDarkTheme(systemDark)

            DisposableEffect(darkTheme) {
                enableEdgeToEdge(
                    statusBarStyle = SystemBarStyle.auto(
                        lightScrim = Color.TRANSPARENT,
                        darkScrim = Color.TRANSPARENT,
                    ) { darkTheme },
                    navigationBarStyle = SystemBarStyle.auto(
                        lightScrim = DEFAULT_LIGHT_SCRIM,
                        darkScrim = DEFAULT_DARK_SCRIM,
                    ) { darkTheme },
                )
                onDispose {}
            }

            KcalioTheme(themePreferences = themePreferences) {
                val containerState by appContainer.state.collectAsStateWithLifecycle()
                val motionScheme = MaterialTheme.motionScheme

                Surface(
                    color = MaterialTheme.colorScheme.surface,
                    modifier = Modifier.fillMaxSize(),
                ) {
                    AnimatedContent(
                        targetState = containerState,
                        contentKey = { state ->
                            when (state) {
                                is AppContainerState.Loading -> "loading"
                                is AppContainerState.Failed -> "failed"
                                is AppContainerState.Ready -> "ready"
                            }
                        },
                        transitionSpec = {
                            fadeIn(motionScheme.defaultEffectsSpec()) togetherWith
                                fadeOut(motionScheme.fastEffectsSpec())
                        },
                        label = "app_root_state",
                    ) { state ->
                        when (state) {
                            is AppContainerState.Loading -> {
                                Box(
                                    modifier = Modifier
                                        .fillMaxSize()
                                        .safeDrawingPadding(),
                                    contentAlignment = Alignment.Center,
                                ) {
                                    Column(
                                        horizontalAlignment = Alignment.CenterHorizontally,
                                        verticalArrangement = Arrangement.spacedBy(16.dp),
                                    ) {
                                        ContainedLoadingIndicator()
                                        Text(
                                            text = stringResource(R.string.loading_diary),
                                            style = MaterialTheme.typography.bodyMedium,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                                        )
                                    }
                                }
                            }

                            is AppContainerState.Failed -> {
                                Box(
                                    modifier = Modifier
                                        .fillMaxSize()
                                        .safeDrawingPadding()
                                        .padding(24.dp),
                                    contentAlignment = Alignment.Center,
                                ) {
                                    Column(
                                        horizontalAlignment = Alignment.CenterHorizontally,
                                        verticalArrangement = Arrangement.spacedBy(8.dp),
                                    ) {
                                        Text(
                                            text = stringResource(R.string.init_error_title),
                                            style = MaterialTheme.typography.titleMedium,
                                            color = MaterialTheme.colorScheme.error,
                                        )
                                        Text(
                                            text = state.error.localizedMessage ?: "Unknown error",
                                            style = MaterialTheme.typography.bodyMedium,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                                        )
                                    }
                                }
                            }

                            is AppContainerState.Ready -> {
                                AppNavDisplay(
                                    dependencies = state.dependencies,
                                    databaseGeneration = state.databaseGeneration,
                                    geminiNanoClient = appContainer.geminiNanoClient,
                                    networkMonitor = appContainer.networkMonitor,
                                    consumePendingRestoreMessage = appContainer::consumePendingRestoreMessage,
                                )
                            }
                        }
                    }
                }
            }
        }
    }

    override fun onStart() {
        super.onStart()
        (application as KcalioApplication).appContainer.setAppInForeground(true)
    }

    override fun onStop() {
        (application as KcalioApplication).appContainer.setAppInForeground(false)
        super.onStop()
    }

    private companion object {
        val DEFAULT_LIGHT_SCRIM = Color.argb(0xe6, 0xFF, 0xFF, 0xFF)
        val DEFAULT_DARK_SCRIM = Color.argb(0x80, 0x1b, 0x1b, 0x1b)
    }
}
