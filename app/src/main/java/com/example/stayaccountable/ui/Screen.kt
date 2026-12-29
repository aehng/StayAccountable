package com.example.stayaccountable.ui

import android.graphics.Typeface
import android.text.InputType
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast
import androidx.activity.enableEdgeToEdge
import androidx.appcompat.app.AppCompatActivity
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import com.example.stayaccountable.R
import com.google.android.material.button.MaterialButton
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import com.google.android.material.textfield.TextInputEditText
import com.google.android.material.textfield.TextInputLayout
import com.google.firebase.firestore.ListenerRegistration

/** The three places in the bottom bar. */
enum class Tab(val label: String, val icon: Int) {
    HOME("Home", R.drawable.ic_tab_home), PEOPLE("People", R.drawable.ic_tab_people), ACCOUNT("Account", R.drawable.ic_tab_account),
}

/** Base for every screen: a scrolling column built from the pieces in the mockup. */
abstract class Screen : AppCompatActivity() {
    private val listeners = mutableListOf<ListenerRegistration>()
    private var content: LinearLayout? = null
    private var bar: LinearLayout? = null

    protected val scrolled get() = (content?.parent as? ScrollView)?.scrollY ?: 0

    protected fun scrollTo(y: Int) {
        (content?.parent as? ScrollView)?.post { (content?.parent as? ScrollView)?.smoothScrollTo(0, y) }
    }

    // The field being typed in, so that a redraw can give it the cursor back.
    private var typingIn: Any? = null

    /** The column, emptied. The first call builds the page around it. */
    protected fun column(): LinearLayout {
        content?.let { typingIn = (currentFocus as? EditText)?.tag; it.removeAllViews(); return it }
        enableEdgeToEdge()
        val page = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setBackgroundColor(color(R.color.surface)) }
        val inner = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setPadding(dp(20), dp(12), dp(20), dp(24)) }
        val scroll = ScrollView(this).apply { isFillViewport = true; addView(inner) }
        page.addView(scroll, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f))
        bar = LinearLayout(this).apply { setPadding(dp(10), dp(8), dp(10), dp(8)); setBackgroundColor(color(R.color.card)); visibility = View.GONE }
        page.addView(bar)
        setContentView(page)
        ViewCompat.setOnApplyWindowInsetsListener(page) { view, insets ->
            val bars = insets.getInsets(WindowInsetsCompat.Type.systemBars() or WindowInsetsCompat.Type.ime())
            view.setPadding(bars.left, bars.top, bars.right, bars.bottom)
            insets
        }
        return inner.also { content = it }
    }

    protected fun bottomBar(tabs: List<Tab>, selected: Tab, onPick: (Tab) -> Unit) {
        val bar = bar ?: return
        bar.removeAllViews()
        bar.visibility = View.VISIBLE
        for (tab in tabs) {
            val item = TextView(this).apply {
                text = tab.label
                gravity = Gravity.CENTER
                textSize = 12f
                val ink = color(if (tab == selected) R.color.primary else R.color.text_muted)
                setTextColor(ink)
                val icon = androidx.appcompat.content.res.AppCompatResources.getDrawable(context, tab.icon)?.mutate()
                icon?.setTint(ink)
                icon?.setBounds(0, 0, dp(24), dp(24))
                setCompoundDrawables(null, icon, null, null)
                setPadding(0, dp(4), 0, dp(4))
                typeface = Typeface.DEFAULT_BOLD
                minHeight = dp(52)
                if (tab == selected) background = box(R.color.selected, 18)
                isSelected = tab == selected
                setOnClickListener { onPick(tab) }
            }
            bar.addView(item, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
        }
    }

    /** Keeps a live query until the screen is hidden. */
    protected fun listen(registration: ListenerRegistration?) {
        registration?.let(listeners::add)
    }

    protected fun stopListening() {
        listeners.forEach { it.remove() }
        listeners.clear()
    }

    override fun onStop() {
        stopListening()
        super.onStop()
    }

    protected fun dp(value: Int) = px(value)

    fun <T : View> ViewGroup.add(view: T, top: Int = 12, width: Int = ViewGroup.LayoutParams.MATCH_PARENT): T {
        addView(view, LinearLayout.LayoutParams(width, ViewGroup.LayoutParams.WRAP_CONTENT).apply { topMargin = dp(top) })
        return view
    }

    fun ViewGroup.text(value: CharSequence, size: Float = 15f, colorId: Int = R.color.text, bold: Boolean = false, top: Int = 6): TextView =
        add(TextView(context).apply {
            text = value
            textSize = size
            setTextColor(context.color(colorId))
            if (bold) typeface = Typeface.DEFAULT_BOLD
        }, top)

    fun ViewGroup.muted(value: CharSequence, top: Int = 6, size: Float = 14f) = text(value, size, R.color.text_muted, top = top)

    fun ViewGroup.title(value: CharSequence, top: Int = 8) = text(value, 28f, bold = true, top = top)

    fun ViewGroup.heading(value: CharSequence, top: Int = 22) = text(value, 17f, bold = true, top = top)

    /** A rounded panel. */
    fun ViewGroup.card(fill: Int = R.color.card, top: Int = 12, edge: Int? = null): LinearLayout =
        add(LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(16), dp(12), dp(16), dp(14))
            background = context.box(fill, 18, edge, 2)
        }, top)

    fun ViewGroup.group(top: Int = 0): LinearLayout = add(LinearLayout(context).apply { orientation = LinearLayout.VERTICAL }, top)

    /** A tappable line: an optional tag, a title with a line under it, and an arrow when it leads somewhere. */
    fun ViewGroup.row(title: CharSequence, sub: CharSequence = "", tag: Tag? = null, top: Int = 8, onClick: (() -> Unit)? = null): LinearLayout {
        val row = LinearLayout(context).apply {
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(14), dp(10), dp(14), dp(10))
            minimumHeight = dp(60)
            background = context.box(R.color.card, 16)
        }
        if (tag != null) {
            val label = TextView(context).apply {
                text = tag.label
                textSize = 12f
                typeface = Typeface.DEFAULT_BOLD
                gravity = Gravity.CENTER
                minWidth = dp(64)
                setPadding(dp(8), dp(3), dp(8), dp(3))
                setTextColor(context.color(tag.text))
                background = if (tag == Tag.GAP) context.missingDrawable(8, tag.fill) else context.box(tag.fill, 8)
            }
            row.addView(label, LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { marginEnd = dp(12) })
        }
        val words = LinearLayout(context).apply { orientation = LinearLayout.VERTICAL }
        words.text(title, bold = true, top = 0)
        if (sub.isNotEmpty()) words.muted(sub, top = 1, size = 13f)
        row.addView(words, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
        if (onClick != null) {
            row.addView(TextView(context).apply { text = "›"; textSize = 22f; setTextColor(context.color(R.color.text_muted)) })
            row.setOnClickListener { onClick() }
        }
        return add(row, top)
    }

    enum class Kind { FILLED, OUTLINED, QUIET }

    fun ViewGroup.button(label: CharSequence, kind: Kind = Kind.FILLED, top: Int = 12, onClick: () -> Unit): MaterialButton {
        val style = when (kind) {
            Kind.FILLED -> com.google.android.material.R.attr.materialButtonStyle
            Kind.OUTLINED -> com.google.android.material.R.attr.materialButtonOutlinedStyle
            Kind.QUIET -> androidx.appcompat.R.attr.borderlessButtonStyle
        }
        return add(MaterialButton(context, null, style).apply {
            text = label
            isAllCaps = false
            minHeight = dp(52)
            cornerRadius = dp(26)
            setOnClickListener { onClick() }
        }, top)
    }

    /** "‹ People" at the top of a screen that was opened from another. */
    fun ViewGroup.back(label: String, onClick: () -> Unit = { finish() }) =
        add(TextView(context).apply {
            text = "‹  $label"
            textSize = 16f
            typeface = Typeface.DEFAULT_BOLD
            setTextColor(context.color(R.color.primary))
            gravity = Gravity.CENTER_VERTICAL
            minHeight = dp(44)
            setOnClickListener { onClick() }
        }, 0, ViewGroup.LayoutParams.WRAP_CONTENT)

    /** Buttons side by side where one is chosen. */
    fun ViewGroup.choices(labels: List<String>, selected: Int, top: Int = 12, onPick: (Int) -> Unit) {
        val row = add(LinearLayout(context), top)
        labels.forEachIndexed { i, label ->
            val pill = TextView(context).apply {
                text = label
                textSize = 13f
                typeface = Typeface.DEFAULT_BOLD
                gravity = Gravity.CENTER
                minHeight = dp(44)
                setTextColor(context.color(if (i == selected) R.color.on_primary else R.color.text))
                background = if (i == selected) context.box(R.color.primary, 12) else context.box(R.color.card, 12, R.color.outline)
                isSelected = i == selected
                setOnClickListener { onPick(i) }
            }
            row.addView(pill, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f).apply { if (i > 0) marginStart = dp(6) })
        }
    }

    /** A title with something to tap at the end of its line. */
    fun ViewGroup.titleWith(value: CharSequence, action: String, onAction: () -> Unit) {
        val row = add(LinearLayout(context).apply { gravity = Gravity.CENTER_VERTICAL }, 8)
        row.addView(TextView(context).apply { text = value; textSize = 26f; typeface = Typeface.DEFAULT_BOLD; setTextColor(context.color(R.color.text)) },
            LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
        row.addView(TextView(context).apply {
            text = action
            textSize = 16f
            typeface = Typeface.DEFAULT_BOLD
            gravity = Gravity.CENTER
            minHeight = dp(48)
            minWidth = dp(64)
            setTextColor(context.color(R.color.primary))
            setOnClickListener { onAction() }
        })
    }

    /** A warning that stays until it is dealt with. */
    fun ViewGroup.warning(heading: String, detail: String, action: String, onAction: () -> Unit) {
        val card = card(edge = R.color.bad)
        card.text(heading, 16f, bold = true, top = 0)
        card.muted(detail)
        card.button(action) { onAction() }
    }

    /** One of a set of choices, with what it means underneath. */
    fun ViewGroup.option(label: String, about: String, chosen: Boolean, onPick: () -> Unit) {
        val row = add(LinearLayout(context).apply { minimumHeight = dp(48) }, 4)
        val radio = com.google.android.material.radiobutton.MaterialRadioButton(context).apply {
            isChecked = chosen
            isClickable = false
            isFocusable = false
        }
        row.addView(radio, LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT))
        val words = LinearLayout(context).apply { orientation = LinearLayout.VERTICAL }
        // A label on its own sits level with its button.
        if (about.isEmpty()) row.gravity = Gravity.CENTER_VERTICAL
        words.text(label, bold = true, top = if (about.isEmpty()) 0 else 6)
        if (about.isNotEmpty()) words.muted(about, top = 1, size = 13f)
        row.addView(words, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
        row.contentDescription = "$label. $about ${if (chosen) "Selected." else ""}"
        row.setOnClickListener { onPick() }
    }

    fun ViewGroup.field(hint: String, inputType: Int = InputType.TYPE_CLASS_TEXT, top: Int = 12): EditText {
        val layout = add(TextInputLayout(context, null, com.google.android.material.R.attr.textInputOutlinedStyle), top)
        layout.hint = hint
        val input = TextInputEditText(layout.context)
        input.inputType = inputType
        layout.addView(input)
        input.tag = hint
        if (hint == typingIn) input.post { input.requestFocus(); input.setSelection(input.length()) }
        return input
    }

    protected fun confirm(title: CharSequence, message: CharSequence, action: CharSequence, onConfirm: () -> Unit) {
        MaterialAlertDialogBuilder(this)
            .setTitle(title)
            .setMessage(message)
            .setPositiveButton(action) { _, _ -> onConfirm() }
            .setNegativeButton("Cancel", null)
            .show()
    }

    fun toast(message: CharSequence) = Toast.makeText(this, message, Toast.LENGTH_LONG).show()

    fun failed(error: Exception) = toast(getString(R.string.failed, error.localizedMessage))
}
