package hu.reelee81.reepdf.core

object WordPunctuation {
    private val PUNCTUATION = setOf(
        CharCategory.CONNECTOR_PUNCTUATION,
        CharCategory.DASH_PUNCTUATION,
        CharCategory.START_PUNCTUATION,
        CharCategory.END_PUNCTUATION,
        CharCategory.INITIAL_QUOTE_PUNCTUATION,
        CharCategory.FINAL_QUOTE_PUNCTUATION,
        CharCategory.OTHER_PUNCTUATION
    )
    private val KEPT_SIGNS = setOf('%', '‰', '‱', '٪', '﹪', '％')

    fun trimmed(char: Char): Boolean = char !in KEPT_SIGNS && char.category in PUNCTUATION
}
