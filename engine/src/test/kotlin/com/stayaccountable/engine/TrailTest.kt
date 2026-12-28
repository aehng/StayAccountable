package com.stayaccountable.engine

import org.junit.Assert.assertEquals
import org.junit.Test

class TrailTest {
    @Test fun `names the kinds of view from the outside in`() = assertEquals(
        "web page › list › button",
        Trail.of(listOf("android.widget.FrameLayout", "android.webkit.WebView", "android.view.View", "android.widget.ListView", "android.widget.Button"), editable = false),
    )

    @Test fun `says when the person typed it`() =
        assertEquals("typed in a text box", Trail.of(listOf("android.widget.LinearLayout", "android.widget.EditText"), editable = true))

    @Test fun `plain screen text is just text`() = assertEquals("text", Trail.of(listOf("android.widget.TextView"), editable = false))
}
