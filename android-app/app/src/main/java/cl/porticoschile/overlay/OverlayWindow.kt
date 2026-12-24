package cl.porticoschile.overlay

import android.content.Context
import android.content.res.Configuration
import android.graphics.PixelFormat
import android.view.Gravity
import android.view.MotionEvent
import android.view.ViewConfiguration
import android.view.WindowManager
import android.widget.FrameLayout
import androidx.compose.runtime.Composable
import androidx.compose.ui.platform.ComposeView
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleOwner
import androidx.lifecycle.LifecycleRegistry
import androidx.lifecycle.setViewTreeLifecycleOwner
import androidx.savedstate.SavedStateRegistry
import androidx.savedstate.SavedStateRegistryController
import androidx.savedstate.SavedStateRegistryOwner
import androidx.savedstate.setViewTreeSavedStateRegistryOwner
import kotlin.math.hypot

/** Ventana flotante que aloja contenido Compose fuera de una actividad. */
class OverlayWindow(private val context: Context) : LifecycleOwner, SavedStateRegistryOwner {
    private val lifecycleRegistry = LifecycleRegistry(this)
    private val savedState = SavedStateRegistryController.create(this)
    override val lifecycle: Lifecycle get() = lifecycleRegistry
    override val savedStateRegistry: SavedStateRegistry get() = savedState.savedStateRegistry

    private val manager = context.getSystemService(WindowManager::class.java)
    private val density = context.resources.displayMetrics.density
    private val params = WindowManager.LayoutParams(
        WindowManager.LayoutParams.WRAP_CONTENT,
        WindowManager.LayoutParams.WRAP_CONTENT,
        WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
        WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE,
        PixelFormat.TRANSLUCENT,
    ).apply {
        gravity = Gravity.TOP or Gravity.START
        x = (4 * density).toInt()
        y = (148 * density).toInt()
    }
    private var view: DragFrame? = null

    fun show(content: @Composable () -> Unit) {
        if (view != null) return
        savedState.performRestore(null)
        val v = DragFrame(context, ::moveBy).apply {
            setViewTreeLifecycleOwner(this@OverlayWindow)
            setViewTreeSavedStateRegistryOwner(this@OverlayWindow)
            addView(ComposeView(context).apply { setContent(content) })
        }
        manager.addView(v, params)
        lifecycleRegistry.currentState = Lifecycle.State.RESUMED
        view = v
    }

    private fun moveBy(dx: Float, dy: Float) {
        val v = view ?: return
        val screen = context.resources.displayMetrics
        params.x = (params.x + dx.toInt()).coerceIn(0, (screen.widthPixels - v.width).coerceAtLeast(0))
        params.y = (params.y + dy.toInt()).coerceIn(0, (screen.heightPixels - v.height).coerceAtLeast(0))
        manager.updateViewLayout(v, params)
    }

    fun close() {
        val v = view ?: return
        lifecycleRegistry.currentState = Lifecycle.State.DESTROYED
        manager.removeView(v)
        view = null
    }
}

/**
 * Arrastra la ventana con las coordenadas de la pantalla. Medir el dedo respecto de la propia ventana,
 * que se mueve debajo de él, la hace saltar.
 */
private class DragFrame(context: Context, private val onDrag: (Float, Float) -> Unit) : FrameLayout(context) {
    private val slop = ViewConfiguration.get(context).scaledTouchSlop
    private var lastX = 0f
    private var lastY = 0f

    override fun onInterceptTouchEvent(event: MotionEvent): Boolean = when (event.actionMasked) {
        MotionEvent.ACTION_DOWN -> {
            lastX = event.rawX
            lastY = event.rawY
            false
        }
        MotionEvent.ACTION_MOVE -> hypot(event.rawX - lastX, event.rawY - lastY) > slop
        else -> false
    }

    override fun onTouchEvent(event: MotionEvent): Boolean {
        if (event.actionMasked == MotionEvent.ACTION_MOVE) {
            // Se guarda la fracción que no alcanza a un píxel, o el arrastre lento se quedaría atrás
            val dx = (event.rawX - lastX).toInt()
            val dy = (event.rawY - lastY).toInt()
            onDrag(dx.toFloat(), dy.toFloat())
            lastX += dx
            lastY += dy
        }
        return true
    }

    override fun onConfigurationChanged(newConfig: Configuration?) {
        super.onConfigurationChanged(newConfig)
        post { onDrag(0f, 0f) } // al girar la pantalla puede quedar fuera
    }
}
