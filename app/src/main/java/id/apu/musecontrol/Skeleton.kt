package id.apu.musecontrol

import android.animation.ObjectAnimator
import android.animation.ValueAnimator
import android.content.Context
import android.graphics.drawable.GradientDrawable
import android.content.res.Configuration
import android.graphics.Color
import android.os.Build
import android.view.View
import android.widget.LinearLayout
import android.widget.TextView
import android.widget.ImageView
import android.graphics.Bitmap
import android.provider.Settings

/** Warna Material You buat layar View (slot/skeleton): dynamic color
 *  sistem Android 12+, fallback terang/gelap ikut uiMode. */
fun materialYouColor(context: Context, role: String): Int {
    val dark = (context.resources.configuration.uiMode and
        Configuration.UI_MODE_NIGHT_MASK) == Configuration.UI_MODE_NIGHT_YES
    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
        val res = when (role) {
            "primary" -> if (dark) android.R.color.system_accent1_200
                else android.R.color.system_accent1_600
            "onPrimary" -> if (dark) android.R.color.system_accent1_800
                else android.R.color.system_accent1_0
            "surface" -> if (dark) android.R.color.system_neutral2_800
                else android.R.color.system_neutral2_100
            "onSurface" -> if (dark) android.R.color.system_neutral1_50
                else android.R.color.system_neutral1_900
            else -> if (dark) android.R.color.system_neutral1_900
                else android.R.color.system_neutral1_50
        }
        return context.getColor(res)
    }
    return when (role) {
        "primary" -> if (dark) Color.rgb(255,181,155) else Color.rgb(138,59,18)
        "onPrimary" -> if (dark) Color.rgb(74,23,0) else Color.WHITE
        "surface" -> if (dark) Color.rgb(36,33,45) else Color.rgb(239,235,244)
        "onSurface" -> if (dark) Color.rgb(242,239,247) else Color.rgb(28,26,36)
        else -> if (dark) Color.rgb(16,15,20) else Color.rgb(250,248,252)
    }
}

/** Placeholder tujuan: nama+inisial avatar akun tujuan sejak awal,
 *  anti kedip putih/halaman lama/layout lompat. */
fun skeleton(context: Context, accountLabel: String = "",
             statusLine: String = "", avatar: Bitmap? = null): View {
    val d = context.resources.displayMetrics.density
    val box = LinearLayout(context).apply {
        orientation = LinearLayout.VERTICAL
        setPadding((20 * d).toInt(), (24 * d).toInt(), (20 * d).toInt(), 0)
        // Loop6: satu simpul TalkBack (nama+sebab), anak visual
        // saja; Kembali/Coba lagi tetap tombol terpisah 48dp.
        importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_YES
        contentDescription = skeletonGateNodeLabel(accountLabel, statusLine)
    }
    if (accountLabel.isNotBlank()) {
        val head = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = android.view.Gravity.CENTER_VERTICAL
            contentDescription = "Memuat akun $accountLabel"
        }
        if (avatar != null) head.addView(ImageView(context).apply {
            setImageBitmap(avatar)
            scaleType = ImageView.ScaleType.CENTER_CROP
            contentDescription = "Avatar $accountLabel"
            background = GradientDrawable().apply {
                shape = GradientDrawable.OVAL
                setColor(materialYouColor(context, "surface")) }
            clipToOutline = true
        }, LinearLayout.LayoutParams((48 * d).toInt(), (48 * d).toInt()))
        else head.addView(TextView(context).apply {
            text = accountInitials(accountLabel); textSize = 18f
            setTextColor(materialYouColor(context, "onSurface"))
            gravity = android.view.Gravity.CENTER
            background = GradientDrawable().apply {
                shape = GradientDrawable.OVAL
                setColor(materialYouColor(context, "surface")) }
        }, LinearLayout.LayoutParams((48 * d).toInt(), (48 * d).toInt()))
        head.addView(TextView(context).apply {
            text = accountLabel; textSize = 16f
            setTextColor(materialYouColor(context, "onSurface"))
            maxLines = 1; ellipsize = android.text.TextUtils.TruncateAt.END
            setPadding((12 * d).toInt(), 0, 0, 0)
        })
        box.addView(head, LinearLayout.LayoutParams(-1, -2)
            .apply { bottomMargin = (16 * d).toInt() })
    }
    if (statusLine.isNotBlank()) box.addView(TextView(context).apply {
        text = statusLine; textSize = 13f; maxLines = 1
        ellipsize = android.text.TextUtils.TruncateAt.END
        contentDescription = "Status terakhir $accountLabel: $statusLine"
        setTextColor(materialYouColor(context, "onSurface"))
    }, LinearLayout.LayoutParams(-1, -2)
        .apply { bottomMargin = (16 * d).toInt() })
    for ((width, height) in listOf(180 to 24, 320 to 72, 260 to 16, 300 to 16, 320 to 120, 200 to 16)) {
        val bar = View(context)
        bar.background = GradientDrawable().apply { setColor(materialYouColor(context, "surface")); cornerRadius = 14 * d }
        box.addView(bar, LinearLayout.LayoutParams((width * d).toInt(), (height * d).toInt())
            .apply { bottomMargin = (16 * d).toInt() })
    }
    for (i in 0 until box.childCount) box.getChildAt(i)
        .importantForAccessibility =
        View.IMPORTANT_FOR_ACCESSIBILITY_NO_HIDE_DESCENDANTS
    val anim = ObjectAnimator.ofFloat(box, View.ALPHA, 1f, 0.4f).apply {
        duration = 800
        repeatMode = ValueAnimator.REVERSE
        repeatCount = ValueAnimator.INFINITE
    }
    val reduceMotion = runCatching { Settings.Global.getFloat(
        context.contentResolver, Settings.Global.ANIMATOR_DURATION_SCALE, 1f) == 0f
    }.getOrDefault(false)
    box.addOnAttachStateChangeListener(object : View.OnAttachStateChangeListener {
        override fun onViewAttachedToWindow(v: View) { if (!reduceMotion) anim.start() }
        override fun onViewDetachedFromWindow(v: View) { anim.cancel() }
    })
    return box
}
