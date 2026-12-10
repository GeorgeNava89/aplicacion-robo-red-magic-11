package com.george.antirrobo.unlock

import android.os.SystemClock
import android.view.KeyEvent
import com.george.antirrobo.util.EventLog

/**
 * Combinación de desbloqueo: VOLUMEN (arriba o abajo) + deslizar hacia arriba
 * en el overlay.
 *
 * v0.1.3: antes se exigía que el volumen siguiera presionado EXACTAMENTE al
 * levantar el dedo (margen de 120 ms). Ahora tecla y toque usan el mismo
 * reloj (eventTime = uptimeMillis) y basta con que el volumen haya estado
 * activo en algún momento del deslizamiento (VolumeHoldTracker).
 */
object UnlockComboDetector {

    private val tracker = VolumeHoldTracker()

    /** v0.1.3: para el indicador de "volumen detectado" de los gestos fantasma. */
    @Volatile var listener: (() -> Unit)? = null

    @Synchronized
    fun onVolumeKey(event: KeyEvent) {
        val t = event.eventTime.takeIf { it > 0 } ?: SystemClock.uptimeMillis()
        when (event.action) {
            KeyEvent.ACTION_DOWN -> {
                if (event.repeatCount == 0) EventLog.i(TAG, "Volumen DOWN (${KeyEvent.keyCodeToString(event.keyCode)})")
                tracker.onDown(t)
                if (event.repeatCount == 0) listener?.invoke()
            }
            KeyEvent.ACTION_UP -> {
                EventLog.i(TAG, "Volumen UP")
                tracker.onUp(t)
                listener?.invoke()
            }
        }
    }

    /** v0.1.8: volumen detectado por la vía de RESPALDO (broadcast / observador). */
    @Synchronized
    fun onFallbackVolume(source: String) {
        val t = SystemClock.uptimeMillis()
        val keysRecent = tracker.held || (tracker.lastDownAt != Long.MIN_VALUE && t - tracker.lastDownAt < 1_500L)
        tracker.onPulse(t)
        lastFallbackSource = source
        EventLog.i(TAG, "Volumen detectado por RESPALDO ($source)" + if (keysRecent) " [onKeyEvent también lo vio]" else " [onKeyEvent NO lo vio]")
        listener?.invoke()
    }

    @Volatile private var lastFallbackSource = ""

    @Synchronized
    fun volumeActiveDuring(from: Long, to: Long): Boolean = tracker.activeDuring(from, to)

    /** Para la bitácora: qué vía detectó el volumen en la ventana. */
    @Synchronized
    fun volumeSource(from: Long, to: Long): String = when {
        tracker.activeByKeys(from, to) -> "teclas (onKeyEvent)"
        tracker.activeByPulse(from, to) -> "respaldo ($lastFallbackSource)"
        else -> "NINGUNA"
    }

    @Synchronized
    fun isVolumeHeld(): Boolean = tracker.held || tracker.pulseRecent(SystemClock.uptimeMillis())

    @Synchronized
    fun reset() = tracker.reset()

    private const val TAG = "Combo"
}
