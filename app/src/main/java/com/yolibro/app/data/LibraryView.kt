package com.yolibro.app.data

import com.yolibro.app.text.SearchText

/** How the library list is ordered. */
enum class LibrarySort(val label: String) {
    RECENT("Recently read"),
    TITLE("Title"),
    AUTHOR("Author"),
    PROGRESS("Progress"),
}

/** Which books the library list shows. */
enum class LibraryFilter(val label: String) {
    ALL("All"),
    NEW("New"),
    READING("Reading"),
    FINISHED("Finished"),
}

/** The library list: [books] searched (title and author), filtered and sorted. Plain logic, unit-tested. */
object LibraryView {
    /** Progress from which a book counts as finished (as the library's "Finished" label). */
    const val FINISHED_AT = 0.995f

    fun isNew(b: Book) = b.lastOpenedAt == null && b.progress == 0f

    fun isFinished(b: Book) = b.progress >= FINISHED_AT

    fun apply(books: List<Book>, query: String, filter: LibraryFilter, sort: LibrarySort): List<Book> {
        val words = SearchText.normalize(query).split(' ').filter { it.isNotBlank() }
        val found = books.filter { b ->
            val text = SearchText.normalize(b.title + " " + b.authors)
            words.all { it in text } && when (filter) {
                LibraryFilter.ALL -> true
                LibraryFilter.NEW -> isNew(b)
                LibraryFilter.READING -> !isNew(b) && !isFinished(b)
                LibraryFilter.FINISHED -> isFinished(b)
            }
        }
        return when (sort) {
            // The order the database gives: most recently read, then most recently added.
            LibrarySort.RECENT -> found
            LibrarySort.TITLE -> found.sortedBy { sortKey(it.title) }
            LibrarySort.AUTHOR -> found.sortedWith(compareBy({ sortKey(it.authors.ifBlank { "￿" }) }, { sortKey(it.title) }))
            LibrarySort.PROGRESS -> found.sortedWith(compareByDescending<Book> { it.progress }.thenBy { sortKey(it.title) })
        }
    }

    /** Sorts "El faro" under F and "The Keeper" under K, ignoring accents and case. */
    private fun sortKey(s: String): String =
        SearchText.normalize(s).trim().replace(ARTICLE, "")

    private val ARTICLE = Regex("^(the|a|an|el|la|los|las|un|una|le|les|l')\\s+")
}
