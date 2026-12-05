package com.ric.scantoutv5

import android.os.Handler
import android.os.Looper
import androidx.camera.core.CameraControl

/**
 * Point d'accès global pour éteindre la torche depuis n'importe quel écran
 * (historique, fiche groupe, WO, détail capture) sans référence directe à la caméra.
 * CameraScreen attache son CameraControl ; [off] coupe la torche et notifie l'UI (retour flash auto).
 */
object TorchController {
    @Volatile private var control: CameraControl? = null
    @Volatile var onOff: (() -> Unit)? = null
    private val main = Handler(Looper.getMainLooper())

    fun attach(control: CameraControl?) { this.control = control }

    fun off() {
        val c = control ?: return
        main.post { runCatching { c.enableTorch(false) } }
        onOff?.invoke()
    }
}
