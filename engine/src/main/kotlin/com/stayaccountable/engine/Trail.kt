package com.stayaccountable.engine

/** A very short outline of where on the screen a match sat, such as "web page › list › button". */
object Trail {
    fun of(classNames: List<String>, editable: Boolean): String {
        val roles = classNames.mapNotNull(::role).fold(emptyList<String>()) { all, role ->
            if (all.lastOrNull() == role) all else all + role
        }.takeLast(4)
        val path = roles.joinToString(" › ")
        return when {
            !editable -> path.ifEmpty { "text" }
            path.isEmpty() || path == "text box" -> "typed in a text box"
            else -> "typed: $path"
        }
    }

    private fun role(className: String): String? {
        val name = className.substringAfterLast('.')
        return when {
            "WebView" in name -> "web page"
            "EditText" in name -> "text box"
            "Button" in name -> "button"
            name == "ListView" || name == "RecyclerView" -> "list"
            "ImageView" in name -> "image"
            "Toolbar" in name -> "toolbar"
            else -> null
        }
    }
}
