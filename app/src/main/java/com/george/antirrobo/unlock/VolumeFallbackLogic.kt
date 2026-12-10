package com.george.antirrobo.unlock

/**
 * v0.1.8 — Decisiones puras (con pruebas) de la vía de RESPALDO del volumen.
 * Si Nubia no entrega las teclas de volumen al servicio de accesibilidad
 * mientras hay un overlay, el sistema sí cambia el volumen y avisa; con eso
 * se registra "volumen presionado recientemente" y se regresa el volumen.
 */
object VolumeFallbackLogic {

    /** Ventana (ms) tras entrar/salir de apagado falso en la que ignoramos cambios de volumen (los hace la propia app). */
    const val QUIET_AFTER_OWN_CHANGES_MS = 2_000L

    /** Ventana (ms) para ignorar el eco del volumen que NOSOTROS restauramos. */
    const val SELF_ECHO_MS = 600L

    /**
     * ¿Cuenta este cambio de volumen como "se presionó volumen"?
     * Solo si hay un overlay nuestro cubriendo y no es un cambio hecho por la propia app.
     */
    fun shouldCount(
        covering: Boolean,
        now: Long,
        quietUntil: Long,
        newValue: Int?,
        prevValue: Int?,
        selfTarget: Int?,
        selfAt: Long,
    ): Boolean {
        if (!covering) return false
        if (now < quietUntil) return false
        if (newValue != null && prevValue != null && newValue == prevValue) return false
        if (newValue != null && selfTarget != null && newValue == selfTarget && now - selfAt in 0..SELF_ECHO_MS) return false
        return true
    }

    /** Valor al que se regresa el volumen: el anterior reportado por el sistema (solo si es válido). */
    fun restoreTarget(prevValue: Int?, newValue: Int?): Int? =
        if (prevValue != null && prevValue >= 0 && prevValue != newValue) prevValue else null
}
