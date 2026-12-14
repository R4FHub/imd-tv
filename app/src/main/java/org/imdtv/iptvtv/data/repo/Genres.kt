package org.imdtv.iptvtv.data.repo

import org.imdtv.iptvtv.R

/** #124: kinds of channel, found from words in the playlist's category names (any language the words cover). */
enum class Genre(@get:androidx.annotation.StringRes val titleRes: Int, private vararg val words: String) {
    ENTERTAINMENT(R.string.live_genre_entertainment, "ENTERTAIN", "GENERAL", "VARIETY", "REALITY", "COMEDY", "24/7"),
    MOVIES(R.string.live_genre_movies, "MOVIE", "CINEMA", "FILM", "KINO", "PELICUL"),
    SPORTS(R.string.live_genre_sports, "SPORT", "FOOTBALL", "SOCCER", "NFL", "NBA", "NHL", "MLB", "UFC", "PPV", "F1", "CRICKET", "RUGBY", "GOLF", "TENNIS", "BOXING", "WWE", "DAZN", "FUTBOL"),
    NEWS(R.string.live_genre_news, "NEWS", "NOTICIAS", "NACHRICHTEN", "ACTUALIT"),
    DOCUMENTARIES(R.string.live_genre_documentaries, "DOCU", "DOKU", "DOCS", "NATURE", "HISTORY", "SCIENCE"),
    KIDS(R.string.live_genre_kids, "KID", "CHILD", "CARTOON", "JUNIOR", "KINDER", "ENFANT", "INFANTIL"),
    MUSIC(R.string.live_genre_music, "MUSIC", "MUSIK", "MUSIQUE"),
    RELIGION(R.string.live_genre_religion, "RELIGIO", "FAITH", "CHRISTIAN", "ISLAM", "GOSPEL", "CHURCH"),
    SHOPPING(R.string.live_genre_shopping, "SHOP");

    /** A word of [name] starts with one of this genre's words ("UK| SPORTS HD", "Kids & Family"); 24/7 anywhere. */
    fun matches(name: String): Boolean {
        val up = name.uppercase()
        val tokens = up.split(Regex("[^\\p{L}\\p{N}]+"))
        return words.any { w -> if ('/' in w) w in up else tokens.any { it.startsWith(w) && (w.length > 3 || it.length <= w.length + 1) } }
    }
}

/** The genres found in [items]' playlist categories, after Catch-up (or first), each holding every matching category's channels. */
fun withGenres(items: List<RailItem>): List<RailItem> {
    val cats = items.mapNotNull { i -> (i.entry as? RailEntry.Provider)?.let { it to i.count } }
    val genres = Genre.entries.mapNotNull { g ->
        val hit = cats.filter { (e, _) -> g.matches(e.category.name) }
        if (hit.isEmpty()) null else RailItem(RailEntry.Genres(g, hit.map { it.first.category.id }), hit.sumOf { it.second })
    }
    if (genres.isEmpty()) return items
    val at = items.indexOfLast { it.entry == RailEntry.CatchUp || it.entry == RailEntry.Recent || it.entry == RailEntry.Favourites } + 1
    return items.take(at) + genres + items.drop(at)
}
