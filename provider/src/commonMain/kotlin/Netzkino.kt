package de.kairos.tv

data class Movie(val title: String, val year: String, val url: String)

// Port of the direct MP4 branch in plugin.video.xstream/sites/netzkino.py.
object Netzkino {
    private fun encode(value: String) = buildString {
        for (byte in value.encodeToByteArray()) {
            val n = byte.toInt() and 255
            if (n.toChar() in "abcdefghijklmnopqrstuvwxyzABCDEFGHIJKLMNOPQRSTUVWXYZ0123456789-._~") append(n.toChar())
            else append("%" + n.toString(16).uppercase().padStart(2, '0'))
        }
    }

    fun searchUrl(query: String) =
        "https://api.netzkino.de.simplecache.net/capi-2.0a/search?q=" + encode(query.trim()) + "&d=www&l=de-DE"

    fun movie(title: String, year: String, path: String, drm: Boolean): Movie? {
        val parts = path.split('/')
        if (drm || title.isBlank() || parts.any { it.isBlank() || it in listOf(".", "..", "plus") }) return null
        return Movie(title, year, "https://pmd.netzkino-seite.netzkino.de/" +
            parts.joinToString("/") { encode(it) } + ".mp4")
    }
}

enum class Category(val title: String, val slug: String) {
    ACTION("Action", "actionkino"),
    THRILLER("Thriller", "thrillerkino"),
    DRAMA("Drama", "dramakino")
}

class StreamService(private val load: (String) -> List<Movie>) {
    fun catalog(category: Category?, query: String): List<Movie> {
        val url = if (category != null)
            "https://api.netzkino.de.simplecache.net/capi-2.0a/categories/${category.slug}.json?d=www&l=de-DE"
        else Netzkino.searchUrl(query)
        return load(url).distinctBy { it.url }
    }
}
