package com.acelerador.android

import android.content.Context
import android.content.res.ColorStateList
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.graphics.drawable.RippleDrawable
import android.view.Gravity
import android.os.Build
import android.view.View
import android.view.WindowInsets
import android.widget.Button
import android.widget.LinearLayout
import android.widget.ProgressBar
import android.widget.ScrollView
import android.widget.TextView

/** Pequeno kit de interface feito em código (sem bibliotecas extras = APK mínimo e rápido). */
object Ui {
    const val BG = 0xFF0E1116.toInt()
    const val CARD = 0xFF1A1F27.toInt()
    const val ACCENT = 0xFF00E5A0.toInt()
    const val WARN = 0xFFFFB547.toInt()
    const val BAD = 0xFFFF5C6C.toInt()
    const val TEXT = 0xFFE8EDF2.toInt()
    const val SUB = 0xFF9AA4B2.toInt()
    const val BTN = 0xFF262D38.toInt()

    fun Context.dp(v: Int): Int = (v * resources.displayMetrics.density).toInt()

    fun rounded(color: Int, radius: Float): GradientDrawable =
        GradientDrawable().apply { setColor(color); cornerRadius = radius }

    fun column(ctx: Context) = LinearLayout(ctx).apply {
        orientation = LinearLayout.VERTICAL
        setPadding(ctx.dp(16), ctx.dp(20), ctx.dp(16), ctx.dp(32))
    }

    /** Tela com rolagem que respeita a barra de status e a de navegação (Android 15 desenha atrás delas). */
    fun screen(ctx: Context, content: View): ScrollView = ScrollView(ctx).apply {
        setBackgroundColor(BG)
        clipToPadding = false
        addView(content)
        setOnApplyWindowInsetsListener { v, i ->
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                val b = i.getInsets(WindowInsets.Type.systemBars() or WindowInsets.Type.displayCutout())
                v.setPadding(b.left, b.top, b.right, b.bottom)
            }
            i
        }
    }

    fun card(ctx: Context, title: String, subtitle: String? = null): LinearLayout =
        LinearLayout(ctx).apply {
            orientation = LinearLayout.VERTICAL
            background = rounded(CARD, ctx.dp(18).toFloat())
            setPadding(ctx.dp(18), ctx.dp(16), ctx.dp(18), ctx.dp(16))
            layoutParams = LinearLayout.LayoutParams(-1, -2).apply { bottomMargin = ctx.dp(14) }
            addView(text(ctx, title, 18f, TEXT, bold = true))
            if (subtitle != null) addView(text(ctx, subtitle, 13f, SUB).apply { setPadding(0, ctx.dp(4), 0, ctx.dp(6)) })
        }

    fun text(ctx: Context, s: CharSequence, size: Float, color: Int, bold: Boolean = false): TextView =
        TextView(ctx).apply {
            text = s
            textSize = size
            setTextColor(color)
            if (bold) typeface = Typeface.DEFAULT_BOLD
            setLineSpacing(0f, 1.15f)
        }

    fun button(ctx: Context, label: String, primary: Boolean = false, onClick: (View) -> Unit): Button =
        Button(ctx, null, 0, android.R.style.Widget_DeviceDefault_Button_Borderless).apply {
            text = label
            isAllCaps = false
            textSize = 15f
            typeface = Typeface.DEFAULT_BOLD
            setTextColor(if (primary) BG else TEXT)
            val base = rounded(if (primary) ACCENT else BTN, ctx.dp(14).toFloat())
            background = RippleDrawable(ColorStateList.valueOf(0x33FFFFFF), base, null)
            setPadding(ctx.dp(14), ctx.dp(12), ctx.dp(14), ctx.dp(12))
            layoutParams = LinearLayout.LayoutParams(-1, -2).apply { topMargin = ctx.dp(8) }
            setOnClickListener(onClick)
        }

    fun row(ctx: Context, vararg views: View): LinearLayout =
        LinearLayout(ctx).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            views.forEachIndexed { i, v ->
                addView(v, LinearLayout.LayoutParams(0, -2, 1f).apply {
                    topMargin = ctx.dp(8)
                    if (i > 0) leftMargin = ctx.dp(8)
                })
            }
        }

    fun bar(ctx: Context): ProgressBar =
        ProgressBar(ctx, null, android.R.attr.progressBarStyleHorizontal).apply {
            max = 100
            progressBackgroundTintList = ColorStateList.valueOf(BTN)
            layoutParams = LinearLayout.LayoutParams(-1, ctx.dp(10)).apply { topMargin = ctx.dp(6); bottomMargin = ctx.dp(4) }
        }

    fun setBar(bar: ProgressBar, percent: Int) {
        bar.progress = percent
        val c = when { percent >= 85 -> BAD; percent >= 70 -> WARN; else -> ACCENT }
        bar.progressTintList = ColorStateList.valueOf(c)
    }

}
