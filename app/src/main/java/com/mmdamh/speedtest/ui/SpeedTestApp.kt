package com.mmdamh.speedtest.ui

import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.Crossfade
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.widthIn
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.mmdamh.speedtest.AppViewModel
import com.mmdamh.speedtest.TestPhase

@Composable
fun SpeedTestApp(vm: AppViewModel = viewModel()) {
    val settings by vm.settings.collectAsStateWithLifecycle()
    val state by vm.state.collectAsStateWithLifecycle()
    val history by vm.history.collectAsStateWithLifecycle()
    var tab by rememberSaveable { mutableStateOf(Tab.TEST) }
    val view = LocalView.current
    val haptics = remember(view, settings.haptics) { Haptics(view, settings.haptics) }

    // The screen stays on while a test runs, and only then.
    DisposableEffect(state.running) {
        view.keepScreenOn = state.running
        onDispose { view.keepScreenOn = false }
    }
    LaunchedEffect(state.phase) {
        when (state.phase) {
            TestPhase.DONE -> haptics.confirm()
            TestPhase.ERROR -> haptics.reject()
            else -> Unit
        }
    }
    BackHandler(enabled = tab != Tab.TEST) { tab = Tab.TEST }

    SpeedTestTheme(settings.accent, settings.background) {
        CompositionLocalProvider(LocalHaptics provides haptics) {
            val top = WindowInsets.statusBars.asPaddingValues().calculateTopPadding()
            val bottomInset = WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding()
            // Room for the dock (60) + tab bar (62) + gaps, so nothing scrolls under them.
            val content = PaddingValues(top = top + 12.dp, bottom = bottomInset + 168.dp)

            Box(Modifier.fillMaxSize()) {
                Aurora(running = state.running)

                Crossfade(tab, animationSpec = tween(200), label = "tab", modifier = Modifier.fillMaxSize()) { current ->
                    when (current) {
                        Tab.TEST -> TestScreen(
                            state = state,
                            settings = settings,
                            onBudgetChange = { mb -> vm.updateSettings { it.copy(dataBudgetMb = mb) } },
                            contentPadding = content
                        )
                        Tab.HISTORY -> HistoryScreen(history, settings.unit, vm::clearHistory, content)
                        Tab.SETTINGS -> SettingsScreen(settings, vm::updateSettings, content)
                    }
                }

                // Bottom-aligned column: the tab bar never moves when the dock appears above it.
                Column(
                    Modifier
                        .align(Alignment.BottomCenter)
                        .widthIn(max = 480.dp)
                        .padding(horizontal = 20.dp)
                        .padding(bottom = bottomInset + 12.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    AnimatedVisibility(
                        visible = tab == Tab.TEST || state.running,
                        enter = fadeIn(tween(200)) + slideInVertically(tween(260)) { it / 2 },
                        exit = fadeOut(tween(140)) + slideOutVertically(tween(200)) { it / 2 }
                    ) {
                        StartDock(running = state.running, onStart = vm::start, onStop = vm::stop)
                    }
                    TabBar(selected = tab, onSelect = { tab = it })
                }
            }
        }
    }
}
