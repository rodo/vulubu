package org.quiedeville.vulubu.core.model

/** ISBN checks (OEU-2) and the barcode rule of OEU-3. */
object Isbn {
    private fun clean(value: String) =
        value.filterNot { it == '-' || it.isWhitespace() }.uppercase()

    fun isValidIsbn13(isbn: String): Boolean {
        if (isbn.length != 13 ||
            !isbn.all(Char::isDigit) ||
            !(isbn.startsWith("978") || isbn.startsWith("979"))
        ) {
            return false
        }
        val sum = isbn.take(12).mapIndexed { i, c ->
            c.digitToInt() * if (i % 2 ==
                0
            ) {
                1
            } else {
                3
            }
        }.sum()
        return (10 - sum % 10) % 10 == isbn[12].digitToInt()
    }

    fun isValidIsbn10(isbn: String): Boolean {
        if (isbn.length != 10 ||
            !isbn.take(9).all(Char::isDigit) ||
            !(isbn[9].isDigit() || isbn[9] == 'X')
        ) {
            return false
        }
        val sum = isbn.mapIndexed { i, c -> (10 - i) * if (c == 'X') 10 else c.digitToInt() }.sum()
        return sum % 11 == 0
    }

    /** The ISBN-13 of a valid ISBN-10 or ISBN-13, or null. */
    fun toIsbn13(value: String): String? {
        val isbn = clean(value)
        return when {
            isValidIsbn13(isbn) -> isbn
            isValidIsbn10(isbn) -> {
                val body = "978" + isbn.take(9)
                val sum = body.mapIndexed { i, c ->
                    c.digitToInt() * if (i % 2 ==
                        0
                    ) {
                        1
                    } else {
                        3
                    }
                }.sum()
                body + (10 - sum % 10) % 10
            }
            else -> null
        }
    }

    /**
     * A scanned EAN-13 is a book only if it starts with 978 or 979 and its check
     * digit is right (OEU-3, rule 3). The 5-digit add-on is never part of [code].
     */
    fun fromBarcode(code: String): String? = clean(code).takeIf { isValidIsbn13(it) }
}
