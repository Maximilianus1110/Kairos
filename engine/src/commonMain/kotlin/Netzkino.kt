package de.kairos.tv

// Port of the direct MP4 branch in plugin.video.xstream/sites/netzkino.py.
object Netzkino {
    fun searchUrl(query: String) =
        "https://api.netzkino.de.simplecache.net/capi-2.0a/search?q=" + encode(query.trim()) + "&d=www&l=de-DE"

    fun categoryUrl(category: Category) =
        "https://api.netzkino.de.simplecache.net/capi-2.0a/categories/${category.slug}.json?d=www&l=de-DE"

    fun streamUrl(id: MediaId): String? {
        if (id.provider != "netzkino" || !validPath(id.value)) return null
        return "https://pmd.netzkino-seite.netzkino.de/" +
            id.value.split('/').joinToString("/") { encode(it) } + ".mp4"
    }

    private fun validPath(path: String) = path.split('/').none { it.isBlank() || it in listOf(".", "..", "plus") }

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
