package org.quiedeville.vulubu.core.model

/**
 * Independent bookshop platforms where a book can be bought (issue #42).
 * Data, not UI: adding a platform is one entry. Names are brand names, not translated.
 */
data class Bookshop(val name: String, val urlTemplate: String) {
    fun url(isbn13: String) = urlTemplate.replace("{isbn13}", isbn13)
}

data class BookshopLink(val name: String, val url: String)

object Bookshops {
    val all = listOf(
        Bookshop(
            "Librairies indépendantes",
            "https://www.librairiesindependantes.com/product/{isbn13}/"
        ),
        Bookshop("Place des Libraires", "https://www.placedeslibraires.fr/livre/{isbn13}")
    )

    /** The purchase links of a book: from its ISBN-13, else its ISBN-10; none without a valid ISBN. */
    fun links(
        isbn13: String?,
        isbn10: String? = null,
        platforms: List<Bookshop> = all
    ): List<BookshopLink> {
        val isbn =
            listOfNotNull(isbn13, isbn10).firstNotNullOfOrNull(Isbn::toIsbn13) ?: return emptyList()
        return platforms.map { BookshopLink(it.name, it.url(isbn)) }
    }
}
