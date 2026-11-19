package app.dumbmode

import android.app.Activity
import android.content.Context
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.Switch
import android.widget.TextView

/** Small helpers so the screens can be built in plain code. */
object Palette {
    const val BG = Color.BLACK
    val FG = 0xFFEDEDED.toInt()
    val DIM = 0xFF8A8A8A.toInt()
    val ACCENT = 0xFF7FD1AE.toInt()
    val WARN = 0xFFE8A04C.toInt()
    val BAD = 0xFFE06C6C.toInt()
    val LINE = 0xFF2A2A2A.toInt()
}

const val MATCH = ViewGroup.LayoutParams.MATCH_PARENT
const val WRAP = ViewGroup.LayoutParams.WRAP_CONTENT

fun Context.dp(v: Int): Int = (v * resources.displayMetrics.density).toInt()

fun Context.text(
    s: CharSequence,
    size: Float = 16f,
    color: Int = Palette.FG,
    bold: Boolean = false,
): TextView = TextView(this).apply {
    text = s
    textSize = size
    setTextColor(color)
    if (bold) typeface = Typeface.DEFAULT_BOLD
    setLineSpacing(0f, 1.15f)
}

/** A rounded outline button. */
fun Context.pill(s: CharSequence, color: Int = Palette.FG, onClick: () -> Unit): TextView =
    text(s, 16f, color).apply {
        gravity = Gravity.CENTER
        setPadding(dp(18), dp(13), dp(18), dp(13))
        background = GradientDrawable().apply {
            cornerRadius = dp(28).toFloat()
            setStroke(dp(1), color)
            setColor(Color.TRANSPARENT)
        }
        isClickable = true
        isFocusable = true
        setOnClickListener { onClick() }
    }

fun TextView.setPillEnabled(on: Boolean) {
    isEnabled = on
    alpha = if (on) 1f else 0.35f
}

/** A plain text link. */
fun Context.link(s: CharSequence, size: Float = 15f, color: Int = Palette.DIM, onClick: () -> Unit): TextView =
    text(s, size, color).apply {
        setPadding(dp(4), dp(10), dp(4), dp(10))
        isClickable = true
        isFocusable = true
        setOnClickListener { onClick() }
    }

fun Context.column(): LinearLayout = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }

fun Context.row(): LinearLayout = LinearLayout(this).apply {
    orientation = LinearLayout.HORIZONTAL
    gravity = Gravity.CENTER_VERTICAL
}

fun <T : View> LinearLayout.add(
    v: T,
    top: Int = 0,
    width: Int = MATCH,
    height: Int = WRAP,
    weight: Float = 0f,
): T {
    val lp = LinearLayout.LayoutParams(width, height, weight)
    if (orientation == LinearLayout.VERTICAL) lp.topMargin = context.dp(top) else lp.leftMargin = context.dp(top)
    addView(v, lp)
    return v
}

fun Context.divider(): View = View(this).apply { setBackgroundColor(Palette.LINE) }

fun LinearLayout.addDivider(top: Int = 20) {
    add(context.divider(), top = top, height = context.dp(1))
}

fun Context.heading(s: CharSequence): TextView = text(s, 13f, Palette.DIM, bold = true).apply {
    isAllCaps = true
    letterSpacing = 0.08f
}

/** Title on the left, switch on the right. */
fun Context.switchRow(title: CharSequence, checked: Boolean, onChange: (Boolean) -> Unit): LinearLayout =
    row().apply {
        add(text(title, 17f), width = 0, weight = 1f)
        val sw = Switch(context)
        sw.isChecked = checked
        sw.setOnCheckedChangeListener { _, v -> onChange(v) }
        add(sw, width = WRAP)
        minimumHeight = dp(48)
    }

/** Title on the left, then  −  value  +  on the right. */
fun Context.stepperRow(
    title: CharSequence,
    value: Int,
    min: Int,
    max: Int,
    step: Int,
    show: (Int) -> String,
    onChange: (Int) -> Unit,
): LinearLayout = row().apply {
    add(text(title, 16f, Palette.DIM), width = 0, weight = 1f)
    add(
        link("−", 24f, Palette.FG) { if (value - step >= min) onChange(value - step) },
        width = dp(44),
    ).gravity = Gravity.CENTER
    add(text(show(value), 16f), width = WRAP).apply {
        gravity = Gravity.CENTER
        minWidth = dp(72)
    }
    add(
        link("+", 24f, Palette.FG) { if (value + step <= max) onChange(value + step) },
        width = dp(44),
    ).gravity = Gravity.CENTER
    minimumHeight = dp(48)
}

/** Put [content] on a black, scrolling, padded screen. */
fun Activity.setScreen(content: View) {
    val root = FrameLayout(this)
    root.setBackgroundColor(Palette.BG)
    root.fitsSystemWindows = true
    val scroll = ScrollView(this)
    scroll.isFillViewport = true
    content.setPadding(dp(24), dp(24), dp(24), dp(32))
    scroll.addView(content, FrameLayout.LayoutParams(MATCH, WRAP))
    root.addView(scroll, FrameLayout.LayoutParams(MATCH, MATCH))
    setContentView(root)
}
