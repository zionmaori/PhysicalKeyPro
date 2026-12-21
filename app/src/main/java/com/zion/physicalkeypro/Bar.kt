package com.zion.physicalkeypro

import android.content.Context
import android.graphics.drawable.GradientDrawable
import android.util.TypedValue
import android.view.Gravity
import android.view.View
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView

internal fun Context.dp(v: Int) =
    TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_DIP, v.toFloat(), resources.displayMetrics).toInt()

/** "text before ┃ text after": the cursor as an accent bar, text after it muted. */
internal fun buildPreview(before: CharSequence, after: CharSequence, emptyHint: String): CharSequence {
    val caret = "\u2009\u2503\u2009" // thin space, heavy bar, thin space
    val sb = android.text.SpannableStringBuilder()
    if (before.isEmpty() && after.isEmpty()) {
        sb.append(caret).append(emptyHint)
        sb.setSpan(android.text.style.ForegroundColorSpan(Style.accent), 0, caret.length, 0)
        sb.setSpan(android.text.style.ForegroundColorSpan(Style.muted), caret.length, sb.length, 0)
    } else {
        sb.append(before)
        val c = sb.length
        sb.append(caret)
        sb.setSpan(android.text.style.ForegroundColorSpan(Style.accent), c, sb.length, 0)
        val a = sb.length
        sb.append(after)
        sb.setSpan(android.text.style.ForegroundColorSpan(Style.muted), a, sb.length, 0)
    }
    return sb
}

/** One-line mirror of the text around the cursor, styled like the bar. */
internal fun previewLine(context: Context) = TextView(context).apply {
    isSingleLine = true
    ellipsize = android.text.TextUtils.TruncateAt.START
    gravity = Gravity.CENTER_VERTICAL
    textDirection = View.TEXT_DIRECTION_FIRST_STRONG
    Style.styleText(this, 16f)
    background = rounded(Style.bgActive, context.dp(10))
    setPadding(context.dp(12), 0, context.dp(12), 0)
}

internal fun rounded(color: Int, radiusPx: Int) = GradientDrawable().apply { setColor(color); cornerRadius = radiusPx.toFloat() }

/**
 * The strip above the app. Two modes:
 *   normal: [emoji] [mic] [3 suggestions, or the language name] [#?]
 *   voice:  [● mic] [level bars] [language] [✕]
 * Colors, font and size come from [Style].
 */
class KeyBar(
    context: Context,
    private val onEmoji: () -> Unit,
    private val onMic: () -> Unit,
    private val onPick: (String) -> Unit,
    private val onSymbols: () -> Unit,
) : FrameLayout(context) {

    private val h = context.dp((44 * Style.scale).toInt().coerceAtLeast(40))

    // ----- normal mode -----
    private val normal = LinearLayout(context).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL }
    private val slots = List(3) { suggestionCell() }
    private val langChip = TextView(context)
    private var words: List<String> = emptyList()

    // ----- voice mode -----
    private val voice = LinearLayout(context).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL; visibility = View.GONE }
    private val levels = List(16) { View(context) }
    private val voiceLang = TextView(context)

    init {
        setBackgroundColor(Style.bg)
        layoutDirection = View.LAYOUT_DIRECTION_LTR

        normal.addView(iconButton(R.drawable.ic_emoji, "Emoji", Style.fg) { onEmoji() })
        normal.addView(iconButton(R.drawable.ic_mic, "Voice typing", Style.fg) { onMic() })
        val cells = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        slots.forEachIndexed { i, s ->
            if (i > 0) cells.addView(View(context).apply { setBackgroundColor(Style.bgActive) },
                LinearLayout.LayoutParams(context.dp(1), context.dp(20)))
            cells.addView(s)
            s.setOnClickListener { if (words.isNotEmpty() && s.text.isNotEmpty()) onPick(s.text.toString()) }
        }
        normal.addView(cells, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.MATCH_PARENT, 1f))
        // Small language chip, so the language name never takes a suggestion slot.
        normal.addView(langChip.apply {
            Style.styleText(this, 11f, Style.muted)
            gravity = Gravity.CENTER
            background = GradientDrawable().apply { cornerRadius = context.dp(6).toFloat(); setStroke(context.dp(1), Style.bgActive) }
            setPadding(context.dp(6), 0, context.dp(6), 0)
            layoutParams = LinearLayout.LayoutParams(LinearLayout.LayoutParams.WRAP_CONTENT, context.dp(22)).apply { marginEnd = context.dp(6) }
        })
        normal.addView(TextView(context).apply {
            text = "#?"
            contentDescription = "Symbols"
            Style.styleText(this, 14f, Style.accent, boldFace = true)
            gravity = Gravity.CENTER
            background = rounded(Style.bgActive, context.dp(8))
            setPadding(context.dp(10), 0, context.dp(10), 0)
            layoutParams = LinearLayout.LayoutParams(LinearLayout.LayoutParams.WRAP_CONTENT, context.dp(30)).apply { marginEnd = context.dp(6) }
            setOnClickListener { onSymbols() }
        })
        addView(normal, FrameLayout.LayoutParams(FrameLayout.LayoutParams.MATCH_PARENT, h))

        // Voice row: red mic dot, level meter, language, stop
        voice.addView(FrameLayout(context).apply {
            background = GradientDrawable().apply { shape = GradientDrawable.OVAL; setColor(0xFFE5484D.toInt()) }
            addView(ImageView(context).apply { setImageResource(R.drawable.ic_mic); setColorFilter(0xFFFFFFFF.toInt()) },
                FrameLayout.LayoutParams(context.dp(18), context.dp(18), Gravity.CENTER))
            layoutParams = LinearLayout.LayoutParams(context.dp(32), context.dp(32)).apply { marginStart = context.dp(10); marginEnd = context.dp(10) }
        })
        val meter = LinearLayout(context).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL }
        levels.forEach { bar ->
            bar.background = rounded(0xFFFF8A9A.toInt(), context.dp(2))
            meter.addView(bar, LinearLayout.LayoutParams(context.dp(3), context.dp(4)).apply { marginEnd = context.dp(3) })
        }
        voice.addView(meter, LinearLayout.LayoutParams(0, h, 1f))
        Style.styleText(voiceLang, 13f, Style.muted)
        voice.addView(voiceLang, LinearLayout.LayoutParams(LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT).apply { marginEnd = context.dp(8) })
        voice.addView(iconButton(R.drawable.ic_close, "Stop voice typing", Style.fg) { onMic() })
        addView(voice, FrameLayout.LayoutParams(FrameLayout.LayoutParams.MATCH_PARENT, h))

        setSuggestions(emptyList())
    }

    private fun suggestionCell() = TextView(context).apply {
        gravity = Gravity.CENTER
        isSingleLine = true
        ellipsize = android.text.TextUtils.TruncateAt.END // long words end in "…" instead of being cut mid-letter
        textDirection = View.TEXT_DIRECTION_FIRST_STRONG
        setPadding(context.dp(4), 0, context.dp(4), 0)
        layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.MATCH_PARENT, 1f)
        Style.styleText(this, 15f)
    }

    private fun iconButton(icon: Int, label: String, tint: Int, click: () -> Unit) = ImageView(context).apply {
        setImageResource(icon)
        setColorFilter(tint)
        contentDescription = label
        scaleType = ImageView.ScaleType.CENTER_INSIDE
        val p = context.dp(11)
        setPadding(p, p, p, p)
        layoutParams = LinearLayout.LayoutParams(context.dp(44), context.dp(44))
        setOnClickListener { click() }
    }

    fun setLanguage(hebrew: Boolean) {
        langChip.text = if (hebrew) "עב" else "EN"
        langChip.contentDescription = if (hebrew) "Hebrew" else "English"
    }

    /** [autoPick]: the first suggestion replaces the word on Space, so it's shown bold. */
    fun setSuggestions(list: List<String>, autoPick: Boolean = false) {
        words = list
        slots.forEachIndexed { i, s ->
            s.text = list.getOrNull(i) ?: ""
            Style.styleText(s, 15f, Style.fg, boldFace = autoPick && i == 0)
        }
    }

    fun showVoice(on: Boolean, languageLabel: String = "") {
        normal.visibility = if (on) View.GONE else View.VISIBLE
        voice.visibility = if (on) View.VISIBLE else View.GONE
        voiceLang.text = languageLabel
        if (on) setLevel(0f)
    }

    /** Level meter: bars rise with your voice, with a gentle ripple across them. */
    fun setLevel(level: Float) {
        val maxH = context.dp(26)
        levels.forEachIndexed { i, v ->
            val wave = if (level <= 0f) 0.15f else level * (0.55f + 0.45f * kotlin.math.abs(kotlin.math.sin((i + System.nanoTime() / 9e7).toDouble())).toFloat())
            val lp = v.layoutParams
            lp.height = (context.dp(4) + wave * maxH).toInt()
            v.layoutParams = lp
        }
    }
}
