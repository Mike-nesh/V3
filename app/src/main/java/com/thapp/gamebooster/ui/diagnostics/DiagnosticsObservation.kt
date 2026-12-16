package com.thapp.gamebooster.ui.diagnostics

import android.widget.Toast
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.ui.platform.LocalContext
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.repeatOnLifecycle

@Composable
internal fun DiagnosticsObserveEffects(viewModel: DiagnosticsViewModel) {
    val owner = LocalLifecycleOwner.current
    val context = LocalContext.current
    LaunchedEffect(viewModel, context) {
        viewModel.uiEffect.collect { effect ->
            when (effect) {
                is DiagnosticsEffect.ShowMessage ->
                    Toast.makeText(context, effect.message, Toast.LENGTH_LONG).show()
            }
        }
    }
    LaunchedEffect(owner, viewModel) {
        owner.lifecycle.repeatOnLifecycle(Lifecycle.State.STARTED) {
            viewModel.observeChanges()
        }
    }
}
