package id.apu.musecontrol

import android.animation.ObjectAnimator
import android.animation.ValueAnimator
import android.content.Context
import android.graphics.drawable.GradientDrawable
import android.view.View
import android.widget.LinearLayout

/** Placeholder bars shown while the proxy is being checked. */
fun skeleton(context: Context): View {
    val d = context.resources.displayMetrics.density
    val box = LinearLayout(context).apply {
        orientation = LinearLayout.VERTICAL
        setPadding((20 * d).toInt(), (24 * d).toInt(), (20 * d).toInt(), 0)
    }
    for ((width, height) in listOf(180 to 24, 320 to 72, 260 to 16, 300 to 16, 320 to 120, 200 to 16)) {
        val bar = View(context)
        bar.background = GradientDrawable().apply { setColor(0xFF2D2938.toInt()); cornerRadius = 14 * d }
        box.addView(bar, LinearLayout.LayoutParams((width * d).toInt(), (height * d).toInt())
            .apply { bottomMargin = (16 * d).toInt() })
    }
    val anim = ObjectAnimator.ofFloat(box, View.ALPHA, 1f, 0.4f).apply {
        duration = 800
        repeatMode = ValueAnimator.REVERSE
        repeatCount = ValueAnimator.INFINITE
    }
    box.addOnAttachStateChangeListener(object : View.OnAttachStateChangeListener {
        override fun onViewAttachedToWindow(v: View) { anim.start() }
        override fun onViewDetachedFromWindow(v: View) { anim.cancel() }
    })
    return box
}
