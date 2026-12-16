@file:Suppress("MagicNumber")

package com.thapp.gamebooster.ui.design.tokens

import android.content.ContentResolver
import android.database.ContentObserver
import android.os.Handler
import android.os.Looper
import android.provider.Settings
import androidx.compose.animation.core.CubicBezierEasing
import androidx.compose.animation.core.Easing
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.FiniteAnimationSpec
import androidx.compose.animation.core.snap
import androidx.compose.animation.core.tween
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.platform.LocalContext

/**
 * Movimiento `Obsidian Precision`: tres duraciones y dos curvas.
 * Con [reduce] activo toda animacion se vuelve instantanea (`snap`).
 */
@Immutable
class ObsidianMotion(val reduce: Boolean = false) {
    fun <T> fast(): FiniteAnimationSpec<T> = spec(Fast, StandardEasing)
    fun <T> standard(): FiniteAnimationSpec<T> = spec(Standard, StandardEasing)
    fun <T> emphasized(): FiniteAnimationSpec<T> = spec(Emphasized, EmphasizedEasing)

    private fun <T> spec(millis: Int, easing: Easing): FiniteAnimationSpec<T> =
        if (reduce) snap() else tween(durationMillis = millis, easing = easing)

    companion object {
        const val Fast = 120
        const val Standard = 220
        const val Emphasized = 320
        val StandardEasing: Easing = FastOutSlowInEasing
        val EmphasizedEasing: Easing = CubicBezierEasing(0.2f, 0f, 0f, 1f)
    }
}

/** `true` si la app (AppearancePreferences.reduceAnimations) o el sistema piden menos movimiento. */
val LocalReduceMotion = staticCompositionLocalOf { false }

val LocalObsidianMotion = staticCompositionLocalOf { ObsidianMotion() }

private fun animationsDisabled(resolver: ContentResolver): Boolean =
    Settings.Global.getFloat(resolver, Settings.Global.ANIMATOR_DURATION_SCALE, 1f) == 0f

/**
 * Observa `Settings.Global.ANIMATOR_DURATION_SCALE` (Opciones de desarrollador / ahorro de bateria).
 * Escala 0 = animaciones desactivadas por el sistema.
 */
@Composable
fun rememberSystemAnimationsDisabled(): Boolean {
    val resolver = LocalContext.current.contentResolver
    var disabled by remember(resolver) { mutableStateOf(animationsDisabled(resolver)) }
    DisposableEffect(resolver) {
        val observer = object : ContentObserver(Handler(Looper.getMainLooper())) {
            override fun onChange(selfChange: Boolean) {
                disabled = animationsDisabled(resolver)
            }
        }
        resolver.registerContentObserver(
            Settings.Global.getUriFor(Settings.Global.ANIMATOR_DURATION_SCALE),
            false,
            observer,
        )
        onDispose { resolver.unregisterContentObserver(observer) }
    }
    return disabled
}
