package com.zion.physicalkeypro

import android.content.Context
import android.text.SpannableString
import android.text.SpannableStringBuilder
import android.text.TextUtils
import android.text.style.ForegroundColorSpan
import android.text.style.RelativeSizeSpan
import android.util.TypedValue
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.AbsListView
import android.widget.BaseAdapter
import android.widget.FrameLayout
import android.widget.GridView
import android.widget.HorizontalScrollView
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.PopupMenu
import android.widget.TextView

/**
 * Panel above the bar:
 *  • one bar: emoji search (type on the keys; ✕ clears), or a hint on other tabs, plus Send
 *  • tabs: 📋 clipboard history · symbol sheets · 🕘 recent emoji · emoji categories
 *  • emoji search: on an emoji tab, just type (Hebrew or English) and matches replace the grid.
 *    Once you've picked an emoji, the next letter goes back to your message instead.
 *  • symbol sheets: a map of the physical key rows, with recent symbols on top
 *  • the panel replaces the suggestion bar while it's open, so there is one set of controls
 */
class PickerPanel(
    context: Context,
    private val recents: () -> List<String>,
    private val recentSymbols: () -> List<String>,
    private val clipEnabled: () -> Boolean,
    private val clips: () -> List<ClipboardStore.Clip>,
    private val searchEmoji: (String) -> List<String>,
    private val onEmoji: (String) -> Unit,
    private val onSymbol: (String) -> Unit,
    private val onPaste: (String) -> Unit,
    private val onPinClip: (String) -> Unit,
    private val onDeleteClip: (String) -> Unit,
    private val onBackspace: () -> Unit,
    private val onClose: () -> Unit,
    private val onSend: () -> Unit,
) : LinearLayout(context) {

    private enum class Kind { CLIP, SYMBOLS, EMOJI, SEARCH }

    // Tab numbers: 0 = clipboard, then symbol pages, then recent emoji, then emoji categories.
    private val symCount = Symbols.PAGES.size
    private val clipTab = 0
    private val symTab0 = 1
    private val recentTab = symTab0 + symCount
    private val emojiTab0 = recentTab + 1
    private val searchTab = -1

    private var current = emojiTab0
    private var lastEmojiTab = emojiTab0
    private val query = StringBuilder()

    private val tabs = LinearLayout(context).apply { orientation = LinearLayout.HORIZONTAL }
    private val tabViews = ArrayList<TextView>()
    private val grid = GridView(context)
    private val dots = LinearLayout(context).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER }
    private val searchLine = previewLine(context)
    private val symbolBoard = LinearLayout(context).apply { orientation = LinearLayout.VERTICAL; visibility = View.GONE }

    /** An emoji was picked since the panel opened (or since the search bar was last tapped). */
    private var pickedOne = false

    /** Shown for a moment after the search bar is tapped: there's no on-screen keyboard, so say where to type. */
    private var tapHint = false
    private val clearButton = ImageView(context).apply {
        setImageResource(R.drawable.ic_close)
        setColorFilter(Style.muted)
        contentDescription = "Clear search"
        val p = context.dp(11)
        setPadding(p, p, p, p)
        visibility = View.GONE
        setOnClickListener { clearSearch() }
    }
    private var items: List<String> = emptyList()
    private var clipItems: List<ClipboardStore.Clip> = emptyList()

    private val kind: Kind
        get() = when {
            current == searchTab -> Kind.SEARCH
            current == clipTab -> Kind.CLIP
            current in symTab0 until symTab0 + symCount -> Kind.SYMBOLS
            else -> Kind.EMOJI
        }

    /** Symbol page shown, or -1 when another tab is showing. */
    val symbolPage: Int get() = if (kind == Kind.SYMBOLS) current - symTab0 else -1

    /** An emoji tab (or emoji search) is showing: typed letters go to the search. */
    val isEmojiMode: Boolean get() = kind == Kind.EMOJI || kind == Kind.SEARCH

    val hasQuery: Boolean get() = query.isNotEmpty()

    /**
     * Typed letters go to the emoji search. After you've picked an emoji they go back to your
     * message (and the panel closes); tap the search bar to search again.
     */
    val lettersSearch: Boolean get() = isEmojiMode && (query.isNotEmpty() || !pickedOne)

    private val adapter = object : BaseAdapter() {
        override fun getCount() = if (kind == Kind.CLIP) maxOf(clipItems.size, 1) else items.size
        override fun getItem(p: Int): Any = if (kind == Kind.CLIP) (clipItems.getOrNull(p) ?: "") else items[p]
        override fun getItemId(p: Int) = p.toLong()
        override fun getView(p: Int, convert: View?, parent: ViewGroup?): View {
            val tv = (convert as? TextView) ?: TextView(context)
            tv.setShadowLayer(0f, 0f, 0f, 0)
            if (kind == Kind.CLIP) {
                tv.layoutParams = AbsListView.LayoutParams(AbsListView.LayoutParams.MATCH_PARENT, AbsListView.LayoutParams.WRAP_CONTENT)
                tv.gravity = Gravity.CENTER_VERTICAL or Gravity.START
                tv.textDirection = View.TEXT_DIRECTION_FIRST_STRONG
                tv.maxLines = 2
                tv.ellipsize = TextUtils.TruncateAt.END
                tv.minHeight = context.dp(44)
                tv.setPadding(context.dp(14), context.dp(8), context.dp(14), context.dp(8))
                val clip = clipItems.getOrNull(p)
                if (clip == null) {
                    Style.styleText(tv, 14f, Style.muted)
                    tv.text = if (clipEnabled()) "Copy text anywhere and it shows up here. Tap to paste, hold to pin or delete."
                        else "Clipboard history is off. Turn it on in PhysicalKeyPro settings → Typing."
                } else {
                    Style.styleText(tv, 15f)
                    tv.text = (if (clip.pinned) "📌 " else "") + clip.text.replace('\n', ' ')
                }
                tv.background = rounded(Style.bgActive, context.dp(10))
                return tv
            }
            tv.layoutParams = AbsListView.LayoutParams(AbsListView.LayoutParams.MATCH_PARENT, context.dp(42))
            tv.gravity = Gravity.CENTER
            tv.maxLines = 2
            tv.minHeight = 0
            tv.background = null
            tv.setPadding(0, 0, 0, 0)
            tv.setTextSize(TypedValue.COMPLEX_UNIT_SP, 26f) // emoji keep their own colors
            tv.text = items[p]
            return tv
        }
    }

    init {
        orientation = LinearLayout.VERTICAL
        setBackgroundColor(Style.bg)
        layoutDirection = View.LAYOUT_DIRECTION_LTR

        // One bar: emoji search (or a short hint on other tabs), a clear button, and Send.
        addView(LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(context.dp(8), context.dp(8), context.dp(8), context.dp(4))
            addView(searchLine, LinearLayout.LayoutParams(0, context.dp(40), 1f))
            addView(clearButton, LinearLayout.LayoutParams(context.dp(40), context.dp(40)).apply { marginStart = context.dp(2) })
            addView(FrameLayout(context).apply {
                background = android.graphics.drawable.GradientDrawable().apply {
                    shape = android.graphics.drawable.GradientDrawable.OVAL; setColor(Style.accent)
                }
                contentDescription = "Send"
                addView(ImageView(context).apply { setImageResource(R.drawable.ic_send); setColorFilter(0xFFFFFFFF.toInt()) },
                    FrameLayout.LayoutParams(context.dp(20), context.dp(20), Gravity.CENTER))
                setOnClickListener { pop(this); onSend() }
            }, LinearLayout.LayoutParams(context.dp(44), context.dp(44)).apply { marginStart = context.dp(6) })
        })

        val tabRow = LinearLayout(context).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL }
        // ABC: back to typing (the suggestion bar comes back)
        tabRow.addView(TextView(context).apply {
            text = "ABC"
            contentDescription = "Back to typing"
            Style.styleText(this, 12f, Style.fg, boldFace = true)
            gravity = Gravity.CENTER
            background = android.graphics.drawable.GradientDrawable().apply {
                cornerRadius = context.dp(7).toFloat(); setStroke(context.dp(1), Style.muted)
            }
            setOnClickListener { onClose() }
        }, LinearLayout.LayoutParams(context.dp(44), context.dp(28)).apply { marginStart = context.dp(8); marginEnd = context.dp(4) })
        tabRow.addView(HorizontalScrollView(context).apply {
            isHorizontalScrollBarEnabled = false
            addView(tabs)
        }, LinearLayout.LayoutParams(0, context.dp(40), 1f))
        tabRow.addView(TextView(context).apply {
            text = "⌫"
            contentDescription = "Delete"
            Style.styleText(this, 18f)
            gravity = Gravity.CENTER
            layoutParams = LinearLayout.LayoutParams(context.dp(44), context.dp(40))
            setOnClickListener { if (!backspaceSearch()) onBackspace() }
        })
        addView(tabRow)

        addTab("📋", clipTab)
        Symbols.PAGES.forEachIndexed { i, p -> addTab(p.icon, symTab0 + i) }
        addTab("🕘", recentTab)
        Emojis.CATEGORIES.forEachIndexed { i, c -> addTab(c.icon, emojiTab0 + i) }

        searchLine.setOnClickListener { onSearchBarTapped() }
        searchLine.contentDescription = "Search emoji. Type on the keys."

        grid.stretchMode = GridView.STRETCH_COLUMN_WIDTH
        grid.verticalSpacing = 0
        grid.adapter = adapter
        grid.setOnItemClickListener { _, view, pos, _ ->
            when (kind) {
                Kind.CLIP -> clipItems.getOrNull(pos)?.let { pop(view); onPaste(it.text) }
                Kind.SYMBOLS -> { pop(view); onSymbol(items[pos]) }
                else -> {
                    pop(view)
                    onEmoji(items[pos])
                    pickedOne = true
                    if (kind == Kind.SEARCH) clearSearch()
                }
            }
        }
        grid.setOnItemLongClickListener { _, view, pos, _ ->
            val clip = if (kind == Kind.CLIP) clipItems.getOrNull(pos) else null
            if (clip == null) return@setOnItemLongClickListener false
            PopupMenu(context, view).apply {
                menu.add(0, 1, 0, if (clip.pinned) "Unpin" else "Pin")
                menu.add(0, 2, 1, "Delete")
                setOnMenuItemClickListener { m ->
                    if (m.itemId == 1) onPinClip(clip.text) else onDeleteClip(clip.text)
                    refreshClipboard()
                    true
                }
                show()
            }
            true
        }
        // Exactly three full emoji rows: no half-cut row at the bottom.
        addView(grid, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, context.dp(EMOJI_ROW * 3)))
        addView(symbolBoard, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT))
        addView(dots, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, context.dp(14)))
    }

    // ================================================================ public

    @Suppress("UNUSED_PARAMETER")
    fun setPreview(before: CharSequence, after: CharSequence) {
        // No separate preview line any more: with "Use on-screen keyboard" on, the app keeps its
        // own text box visible above the keyboard.
    }

    /** Opens on the first emoji category (recently used emoji are one tap away under 🕘). */
    fun showEmoji() { query.setLength(0); pickedOne = false; select(emojiTab0) }

    fun showSymbols(page: Int) { query.setLength(0); pickedOne = false; select(symTab0 + page.coerceIn(0, symCount - 1)) }

    fun showClipboard() { query.setLength(0); pickedOne = false; select(clipTab) }

    /** Long sideways swipe on the keys: next symbol page, or next emoji tab. */
    fun nextTab() {
        when (kind) {
            Kind.SYMBOLS -> select(symTab0 + (current - symTab0 + 1) % symCount)
            Kind.EMOJI, Kind.SEARCH -> {
                val last = emojiTab0 + Emojis.CATEGORIES.size - 1
                val from = if (kind == Kind.SEARCH) lastEmojiTab else current
                query.setLength(0)
                select(if (from >= last) recentTab else from + 1)
            }
            else -> {}
        }
    }

    /** Enter picked the top search result. */
    fun notePicked() { pickedOne = true }

    /** New copy arrived or an item changed: redraw if the clipboard tab is showing. */
    fun refreshClipboard() { if (kind == Kind.CLIP) select(clipTab) }

    /** A typed character goes into the emoji search. */
    fun typeSearch(c: Char) {
        if (query.isEmpty() && c == ' ') return
        query.append(c)
        runSearch()
    }

    /** ⌫ in the search: delete one letter. Returns false if there was nothing to delete. */
    fun backspaceSearch(): Boolean {
        if (query.isEmpty()) return false
        query.deleteCharAt(query.length - 1)
        if (query.isEmpty()) select(lastEmojiTab) else runSearch()
        return true
    }

    fun clearSearch() { if (query.isNotEmpty()) { query.setLength(0); select(lastEmojiTab) } }

    /** Best search match, for Enter. */
    fun firstResult(): String? = if (kind == Kind.SEARCH) items.firstOrNull() else null

    // ================================================================ internal

    private fun runSearch() {
        current = searchTab
        items = searchEmoji(query.toString())
        showList(emojiGrid = true)
    }

    private fun select(index: Int) {
        current = index
        when (kind) {
            Kind.CLIP -> { clipItems = clips(); items = emptyList() }
            Kind.SYMBOLS -> items = Symbols.PAGES[symbolPage].symbols
            Kind.EMOJI -> {
                lastEmojiTab = index
                items = if (index == recentTab) recents() else Emojis.CATEGORIES[index - emojiTab0].items
            }
            Kind.SEARCH -> {}
        }
        showList(emojiGrid = kind == Kind.EMOJI)
    }

    private fun showList(emojiGrid: Boolean) {
        val symbols = kind == Kind.SYMBOLS
        grid.visibility = if (symbols) View.GONE else View.VISIBLE
        symbolBoard.visibility = if (symbols) View.VISIBLE else View.GONE
        when (kind) {
            Kind.CLIP -> { grid.numColumns = 1; grid.verticalSpacing = context.dp(6); setGridHeight(150) }
            Kind.SYMBOLS -> drawSymbolBoard(Symbols.PAGES[symbolPage])
            else -> { grid.numColumns = GridView.AUTO_FIT; grid.columnWidth = context.dp(44); grid.verticalSpacing = 0; setGridHeight(EMOJI_ROW * 3) }
        }
        tabViews.forEach { it.background = if (it.tag == current) rounded(Style.bgActive, context.dp(8)) else null }
        drawSearchLine()
        drawDots()
        adapter.notifyDataSetChanged()
        grid.setSelection(0)
    }

    private fun drawSearchLine() {
        val sb = SpannableStringBuilder()
        fun muted(text: String) { val st = sb.length; sb.append(text); sb.setSpan(ForegroundColorSpan(Style.muted), st, sb.length, 0) }
        when {
            kind == Kind.SYMBOLS -> muted("Press the key under a symbol · Sym = next page")
            kind == Kind.CLIP -> muted("Tap to paste · hold to pin or delete")
            query.isEmpty() -> {
                sb.append("🔍 ")
                if (tapHint) {
                    val st = sb.length
                    sb.append("Type on the keys to search")
                    sb.setSpan(ForegroundColorSpan(Style.accent), st, sb.length, 0)
                } else muted("Find an emoji: type a word (smile, חתול)")
            }
            else -> {
                sb.append("🔍 ").append(query)
                val c = sb.length
                sb.append("\u2009\u2503")
                sb.setSpan(ForegroundColorSpan(Style.accent), c, sb.length, 0)
                if (items.isEmpty()) muted("   nothing found")
            }
        }
        searchLine.text = sb
        searchLine.background = android.graphics.drawable.GradientDrawable().apply {
            setColor(Style.bgActive)
            cornerRadius = context.dp(10).toFloat()
            if (tapHint) setStroke(context.dp(2), Style.accent) // outline after a tap
        }
        clearButton.visibility = if (query.isNotEmpty()) View.VISIBLE else View.GONE
    }

    /** Tapping the search bar: highlight it for a moment and say to type on the keys. */
    private fun onSearchBarTapped() {
        if (!isEmojiMode) return
        pickedOne = false // tapping the bar means: I want to search
        tapHint = true
        drawSearchLine()
        searchLine.postDelayed({ tapHint = false; drawSearchLine() }, 2000)
    }

    private fun setGridHeight(dp: Int) {
        val lp = grid.layoutParams ?: return
        if (lp.height != context.dp(dp)) { lp.height = context.dp(dp); grid.layoutParams = lp }
    }

    /**
     * Symbol sheet as a map of the physical keys: a recent-symbols strip, then three staggered
     * rows (Q–P, A–L, Z–M). Each key shows its symbol big and its letter small underneath.
     */
    private fun drawSymbolBoard(page: Symbols.Page) {
        symbolBoard.removeAllViews()
        symbolBoard.setPadding(context.dp(6), 0, context.dp(6), context.dp(2))

        val recent = recentSymbols()
        if (recent.isNotEmpty()) {
            symbolBoard.addView(LinearLayout(context).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
                addView(TextView(context).apply {
                    text = "Recent"
                    Style.styleText(this, 11f, Style.muted)
                    setPadding(context.dp(2), 0, context.dp(6), 0)
                })
                recent.forEach { sym ->
                    addView(TextView(context).apply {
                        text = sym
                        Style.styleText(this, 15f)
                        gravity = Gravity.CENTER
                        minWidth = context.dp(32)
                        setPadding(context.dp(6), 0, context.dp(6), 0)
                        background = rounded(Style.bgActive, context.dp(6))
                        contentDescription = sym
                        setOnClickListener { pop(this); onSymbol(sym) }
                    }, LinearLayout.LayoutParams(LinearLayout.LayoutParams.WRAP_CONTENT, context.dp(28)).apply { marginEnd = context.dp(4) })
                }
            }, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, context.dp(34)))
        }

        // Stagger like the real keys: row 2 starts half a key in, row 3 a key and a half in.
        val indents = floatArrayOf(0f, 0.5f, 1.5f)
        page.rows.forEachIndexed { r, row ->
            val line = LinearLayout(context).apply { orientation = LinearLayout.HORIZONTAL; weightSum = 10f }
            if (indents[r] > 0f) line.addView(View(context), LinearLayout.LayoutParams(0, 1, indents[r]))
            row.forEach { (key, sym) -> line.addView(symbolKey(key, sym), LinearLayout.LayoutParams(0, context.dp(SYMBOL_ROW - 4), 1f).apply {
                marginStart = context.dp(2); marginEnd = context.dp(2)
            }) }
            symbolBoard.addView(line, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, context.dp(SYMBOL_ROW)).apply {
                topMargin = context.dp(2)
            })
        }
    }

    private fun symbolKey(key: Char, sym: String) = TextView(context).apply {
        val sp = SpannableString(sym + "\n" + key.uppercaseChar())
        sp.setSpan(RelativeSizeSpan(0.55f), sym.length + 1, sp.length, 0)
        sp.setSpan(ForegroundColorSpan(Style.muted), sym.length + 1, sp.length, 0)
        Style.styleText(this, 16f, if (sym == "0") Style.accent else Style.fg, boldFace = sym == "0")
        text = sp
        gravity = Gravity.CENTER
        maxLines = 2
        setLineSpacing(0f, 0.9f)
        background = rounded(Style.bgActive, context.dp(6))
        contentDescription = "$sym, key ${key.uppercaseChar()}"
        setOnClickListener { pop(this); onSymbol(sym) }
    }

    private fun addTab(label: String, index: Int) {
        val tv = TextView(context).apply {
            text = label
            Style.styleText(this, 16f)
            gravity = Gravity.CENTER
            setPadding(context.dp(10), 0, context.dp(10), 0)
            layoutParams = LinearLayout.LayoutParams(LinearLayout.LayoutParams.WRAP_CONTENT, context.dp(34)).apply { marginEnd = context.dp(2) }
            tag = index
            setOnClickListener { query.setLength(0); select(index) }
        }
        tabViews.add(tv)
        tabs.addView(tv)
    }

    /** Quick grow-and-settle so you can see which emoji or symbol you tapped. */
    private fun pop(v: View) {
        v.animate().cancel()
        v.scaleX = 1f; v.scaleY = 1f
        v.animate().scaleX(1.35f).scaleY(1.35f).setDuration(90).withEndAction {
            v.animate().scaleX(1f).scaleY(1f).setDuration(120).start()
        }.start()
    }

    /** Page dots under the symbol sheets: the current page is a wider accent pill. */
    private fun drawDots() {
        dots.removeAllViews()
        val page = symbolPage
        if (page < 0) return
        for (i in 0 until symCount) {
            dots.addView(View(context).apply {
                background = rounded(if (i == page) Style.accent else Style.bgActive, context.dp(2))
            }, LinearLayout.LayoutParams(context.dp(if (i == page) 14 else 5), context.dp(4)).apply { marginEnd = context.dp(4) })
        }
    }

    private companion object {
        const val EMOJI_ROW = 42  // dp, height of one emoji row
        const val SYMBOL_ROW = 44 // dp, height of one symbol-key row
    }
}
