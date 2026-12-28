package com.example.stayaccountable.ui

import android.content.res.ColorStateList
import android.view.View
import android.view.ViewGroup
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.TextView
import android.widget.Toast
import androidx.activity.enableEdgeToEdge
import androidx.annotation.ColorRes
import androidx.annotation.StringRes
import androidx.annotation.StyleRes
import androidx.appcompat.app.AppCompatActivity
import androidx.core.content.ContextCompat
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import com.example.stayaccountable.R
import com.google.android.material.button.MaterialButton
import com.google.android.material.card.MaterialCardView
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import com.google.android.material.textfield.TextInputEditText
import com.google.android.material.textfield.TextInputLayout
import com.google.firebase.firestore.ListenerRegistration

/** Base for every screen: a scrolling column built from a few shared pieces. */
abstract class Screen : AppCompatActivity() {
    private val listeners = mutableListOf<ListenerRegistration>()

    protected fun column(): LinearLayout {
        enableEdgeToEdge()
        setContentView(R.layout.screen)
        ViewCompat.setOnApplyWindowInsetsListener(findViewById(R.id.screen)) { view, insets ->
            val bars = insets.getInsets(WindowInsetsCompat.Type.systemBars() or WindowInsetsCompat.Type.ime())
            view.setPadding(bars.left, bars.top, bars.right, bars.bottom)
            insets
        }
        return findViewById(R.id.content)
    }

    /** Keeps a live query until the screen is hidden. */
    protected fun listen(registration: ListenerRegistration?) {
        registration?.let(listeners::add)
    }

    override fun onStop() {
        listeners.forEach { it.remove() }
        listeners.clear()
        super.onStop()
    }

    protected fun dp(value: Int) = (value * resources.displayMetrics.density).toInt()

    private fun <T : View> ViewGroup.addSpaced(view: T, top: Int): T {
        addView(view, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { topMargin = dp(top) })
        return view
    }

    protected fun ViewGroup.text(value: CharSequence, @StyleRes style: Int = R.style.Muted, top: Int = 4, @ColorRes color: Int? = null): TextView =
        addSpaced(TextView(context), top).apply {
            setTextAppearance(style)
            text = value
            color?.let { setTextColor(ContextCompat.getColor(context, it)) }
        }

    protected fun ViewGroup.title(@StringRes value: Int) = text(getString(value), R.style.Title, 8)

    protected fun ViewGroup.section(@StringRes value: Int) = text(getString(value), R.style.Section, 24)

    protected fun ViewGroup.button(@StringRes label: Int, kind: Kind = Kind.FILLED, top: Int = 12, onClick: () -> Unit): MaterialButton {
        val style = when (kind) {
            Kind.FILLED -> com.google.android.material.R.attr.materialButtonStyle
            Kind.OUTLINED -> com.google.android.material.R.attr.materialButtonOutlinedStyle
            Kind.QUIET -> androidx.appcompat.R.attr.borderlessButtonStyle
        }
        return addSpaced(MaterialButton(context, null, style), top).apply {
            setText(label)
            minHeight = dp(52)
            setOnClickListener { onClick() }
        }
    }

    protected enum class Kind { FILLED, OUTLINED, QUIET }

    protected fun ViewGroup.card(top: Int = 12, @ColorRes accent: Int? = null): LinearLayout {
        val card = addSpaced(MaterialCardView(context), top)
        accent?.let {
            card.strokeWidth = dp(2)
            card.setStrokeColor(ColorStateList.valueOf(ContextCompat.getColor(context, it)))
        }
        val inner = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(18), dp(14), dp(18), dp(14))
        }
        card.addView(inner)
        return inner
    }

    /** A group of rows that live queries can clear and refill. */
    protected fun ViewGroup.group(): LinearLayout =
        addSpaced(LinearLayout(context).apply { orientation = LinearLayout.VERTICAL }, 0)

    protected fun ViewGroup.field(@StringRes hint: Int, inputType: Int, top: Int = 12): EditText {
        val layout = addSpaced(
            TextInputLayout(context, null, com.google.android.material.R.attr.textInputOutlinedStyle),
            top,
        )
        layout.hint = getString(hint)
        val input = TextInputEditText(layout.context)
        input.inputType = inputType
        layout.addView(input)
        return input
    }

    protected fun confirm(message: CharSequence, @StringRes action: Int, onConfirm: () -> Unit) {
        MaterialAlertDialogBuilder(this)
            .setMessage(message)
            .setPositiveButton(action) { _, _ -> onConfirm() }
            .setNegativeButton(R.string.cancel, null)
            .show()
    }

    protected fun toast(message: CharSequence) = Toast.makeText(this, message, Toast.LENGTH_LONG).show()

    protected fun failed(error: Exception) = toast(getString(R.string.failed, error.localizedMessage))
}
