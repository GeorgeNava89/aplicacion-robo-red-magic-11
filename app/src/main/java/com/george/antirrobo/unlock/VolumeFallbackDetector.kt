package com.george.antirrobo.unlock

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.database.ContentObserver
import android.media.AudioManager
import android.net.Uri
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.provider.Settings
import com.george.antirrobo.util.EventLog

/**
 * v0.1.8 — Detección de volumen de RESPALDO.
 *
 * Si Nubia no entrega las teclas de volumen a onKeyEvent mientras hay un
 * overlay (o si el servicio no las ve), el sistema SÍ cambia el volumen y
 * emite `android.media.VOLUME_CHANGED_ACTION` y cambia las claves
 * `volume_*` de Settings.System. Aquí se usan ambas como señal de "volumen
 * presionado hace poco" (UnlockComboDetector.onFallbackVolume) y, si hay un
 * overlay nuestro cubriendo, se regresa el volumen a su valor anterior.
 *
 * NO VERIFICADO en Red Magic: VOLUME_CHANGED_ACTION no es API pública
 * documentada. En la bitácora queda qué vía detectó cada vez.
 */
class VolumeFallbackDetector(
    private val context: Context,
    private val covering: () -> Boolean,
) {
    private val main = Handler(Looper.getMainLooper())
    private val audio = context.getSystemService(AudioManager::class.java)
    private var registered = false
    @Volatile private var selfTarget: Int? = null
    @Volatile private var selfAt = 0L

    private val receiver = object : BroadcastReceiver() {
        override fun onReceive(c: Context, intent: Intent) {
            if (intent.action != ACTION) return
            val type = intent.getIntExtra(EXTRA_STREAM_TYPE, -1)
            val value = intent.getIntExtra(EXTRA_STREAM_VALUE, -1).takeIf { it >= 0 }
            val prev = intent.getIntExtra(EXTRA_PREV_VALUE, -1).takeIf { it >= 0 }
            handle("VOLUME_CHANGED_ACTION stream=$type $prev→$value", type, value, prev)
        }
    }

    private val observer = object : ContentObserver(main) {
        override fun onChange(selfChange: Boolean, uri: Uri?) {
            val seg = uri?.lastPathSegment.orEmpty()
            if (!seg.contains("volume", ignoreCase = true)) return
            handle("ContentObserver $seg", -1, null, null)
        }
    }

    fun register() {
        if (registered) return
        try {
            val f = IntentFilter(ACTION)
            if (Build.VERSION.SDK_INT >= 33) {
                context.registerReceiver(receiver, f, Context.RECEIVER_NOT_EXPORTED)
            } else {
                context.registerReceiver(receiver, f)
            }
            context.contentResolver.registerContentObserver(Settings.System.CONTENT_URI, true, observer)
            registered = true
            EventLog.i(TAG, "Respaldo de volumen registrado (VOLUME_CHANGED_ACTION + ContentObserver)")
        } catch (t: Throwable) {
            EventLog.w(TAG, "No se pudo registrar el respaldo de volumen", t)
        }
    }

    fun unregister() {
        if (!registered) return
        try { context.unregisterReceiver(receiver) } catch (_: Throwable) {}
        try { context.contentResolver.unregisterContentObserver(observer) } catch (_: Throwable) {}
        registered = false
    }

    private fun handle(source: String, stream: Int, value: Int?, prev: Int?) {
        val now = SystemClock.uptimeMillis()
        val ok = VolumeFallbackLogic.shouldCount(
            covering = covering(), now = now, quietUntil = quietUntil,
            newValue = value, prevValue = prev, selfTarget = selfTarget, selfAt = selfAt,
        )
        if (!ok) return
        UnlockComboDetector.onFallbackVolume(source)
        // Regresar el volumen (solo la vía del broadcast sabe el valor anterior).
        val target = VolumeFallbackLogic.restoreTarget(prev, value)
        if (stream >= 0 && target != null) {
            try {
                selfTarget = target
                selfAt = SystemClock.uptimeMillis()
                audio?.setStreamVolume(stream, target, AudioManager.FLAG_REMOVE_SOUND_AND_VIBRATE)
                EventLog.i(TAG, "Volumen restaurado: stream=$stream $value→$target")
            } catch (t: Throwable) {
                EventLog.w(TAG, "No se pudo restaurar el volumen (stream=$stream)", t)
            }
        }
    }

    companion object {
        private const val TAG = "VolumeFallback"
        const val ACTION = "android.media.VOLUME_CHANGED_ACTION"
        private const val EXTRA_STREAM_TYPE = "android.media.EXTRA_VOLUME_STREAM_TYPE"
        private const val EXTRA_STREAM_VALUE = "android.media.EXTRA_VOLUME_STREAM_VALUE"
        private const val EXTRA_PREV_VALUE = "android.media.EXTRA_PREV_VOLUME_STREAM_VALUE"

        @Volatile private var quietUntil = 0L

        /** Llamar al entrar/salir de apagado falso: la propia app cambia volúmenes (silencio / restauración). */
        fun markOwnChanges() {
            quietUntil = SystemClock.uptimeMillis() + VolumeFallbackLogic.QUIET_AFTER_OWN_CHANGES_MS
        }
    }
}
