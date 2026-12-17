package de.kairos.tv

// Port of the direct MP4 branch in plugin.video.xstream/sites/netzkino.py.
object Netzkino {
    fun searchUrl(query: String) =
        "https://api.netzkino.de.simplecache.net/capi-2.0a/search?q=" + encode(query.trim()) + "&d=www&l=de-DE"

    fun categoryUrl(category: Category) =
        "https://api.netzkino.de.simplecache.net/capi-2.0a/categories/${category.slug}.json?d=www&l=de-DE"

    fun streamUrl(id: MediaId): String? {
        if (id.provider != "netzkino" || !validPath(id.value) || id.value.startsWith("series:")) return null
        val path = id.value
        val extension = if (path.endsWith(".mp4", ignoreCase = true)) "" else ".mp4"
        return "https://pmd.netzkino-seite.netzkino.de/" + path.split('/').joinToString("/") { encode(it) } + extension
    }

    private fun validPath(path: String) = '\\' !in path && path.none(Char::isISOControl) &&
        path.split('/').none { it.isBlank() || it.lowercase() in listOf(".", "..", "plus") }

    fun movie(title: String, year: String, path: String, drm: Boolean): Movie? {
        if (drm || title.isBlank() || !validPath(path)) return null
        return Movie(MediaId("netzkino", path), title, year)
    }
}

enum class Category(val title: String, val slug: String) {
    ACTION("Action", "actionkino"),
    THRILLER("Thriller", "thrillerkino"),
    DRAMA("Drama", "dramakino")
}
