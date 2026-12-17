package de.kairos.tv
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.*
import androidx.compose.foundation.text.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.*
import androidx.compose.ui.graphics.*
import androidx.compose.ui.text.*
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.unit.*
import kotlinx.coroutines.*

private val gold = Color(0xffffcc80)
private val ink = Color(0xff091321)
private val panel = Color(0xff192b40)

@Composable
private fun label(text: String, size: Int, color: Color = Color.White) =
    BasicText(text, style = TextStyle(color, size.sp, FontWeight.Medium))

@Composable
private fun tile(title: String, modifier: Modifier = Modifier, click: () -> Unit) {
    var focus by remember { mutableStateOf(false) }
    Box(modifier.onFocusChanged { focus = it.isFocused }.background(if (focus) gold else panel)
        .clickable(onClick = click).padding(11.dp)) {
        label(title, 18, if (focus) ink else Color.White)
    }
}

@Composable
fun Catalog(service: StreamService, error: String?, update: suspend () -> String, editToken: () -> Unit, play: (String) -> Unit) {
    var query by remember { mutableStateOf("") }
    var category by remember { mutableStateOf<Category?>(Category.ACTION) }
    var notice by remember { mutableStateOf("") }
    var resolving by remember { mutableStateOf(false) }
    var checking by remember { mutableStateOf(false) }
    val scope = rememberCoroutineScope()
    var request by remember { mutableStateOf(0) }
    var movies by remember { mutableStateOf(emptyList<Movie>()) }

    var status by remember { mutableStateOf("") }
    val focus = remember { FocusRequester() }
    val list = rememberLazyListState()
    LaunchedEffect(request) {
        val selected = category
        val term = selected?.title ?: query.trim()
        notice = ""
        list.scrollToItem(0)
        movies = emptyList()
        status = "Suche läuft …"
        try {
            val result = service.catalog(selected, term)
            movies = result.movies
            status = if (movies.isEmpty()) "Keine direkten Treffer für „$term“" else "$term   /   ${movies.size} Filme"
            if (result.unavailable.isNotEmpty()) status += "   ·   Nicht erreichbar: ${result.unavailable.joinToString()}"
        } catch (e: Exception) {
            if (e is CancellationException) throw e
            status = "Suche fehlgeschlagen. Bitte erneut suchen."
        }
    }
    Column(Modifier.fillMaxSize().background(ink).padding(horizontal = 36.dp, vertical = 24.dp),
        verticalArrangement = Arrangement.spacedBy(11.dp)) {
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
            label("K A I R O S", 30, gold)
            Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                tile("GitHub-Token", click = editToken)
                tile(if (checking) "Prüfe …" else "Update prüfen") {
                    if (!checking) scope.launch {
                        checking = true
                        try { notice = update() } finally { checking = false }
                    }
                }
            }
        }
        Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            Category.entries.forEach { entry ->
                tile((if (category == entry) "●  " else "") + entry.title,
                    if (entry == Category.ACTION) Modifier.focusRequester(focus) else Modifier) {
                    category = entry
                    request++
                }
            }
        }
        Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            var editing by remember { mutableStateOf(false) }
            BasicTextField(query, { query = it }, Modifier.weight(1f).onFocusChanged { editing = it.isFocused }
                .background(panel).border(2.dp, if (editing) gold else panel).padding(11.dp),
                textStyle = TextStyle(Color.White, 18.sp), singleLine = true, cursorBrush = SolidColor(gold),
                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                keyboardActions = KeyboardActions(onSearch = { focus.requestFocus(); if (query.isNotBlank()) { category = null; request++ } }))
            tile("Suchen") { if (query.isNotBlank()) { category = null; request++ } }
        }
        label(notice.ifEmpty { error ?: status }, 15, gold)
        LazyColumn(state = list, verticalArrangement = Arrangement.spacedBy(7.dp)) {
            items(movies, key = { "${it.id.provider}:${it.id.value}" }) { movie ->
                tile("▶    ${movie.title}    ${movie.year}    ·    ${service.sourceName(movie.id)}",
                    Modifier.fillMaxWidth()) {
                    if (!resolving) scope.launch {
                        resolving = true
                        notice = "Lade Stream …"
                        try {
                            val url = service.resolve(movie.id)
                            notice = if (url == null) "Dieser Stream ist nicht verfügbar." else ""
                            if (url != null) play(url)
                        } catch (e: CancellationException) {
                            throw e
                        } catch (_: Exception) {
                            notice = "Der Anbieter konnte den Stream nicht laden."
                        } finally {
                            resolving = false
                        }
                    }
                }
            }
        }
    }
    LaunchedEffect(Unit) { focus.requestFocus() }
}
