package io.github.thejohnd0e.fotolan.ui.tv

/** A row of cards, as far as focus is concerned: the keys in it from left to right, none while it loads. */
internal data class FocusRow(val key: String, val cards: List<String>)

/**
 * The card to give focus to: [wanted] itself, or the first card of the row with that key, or else the
 * very first card. Null when that row is still loading: wait for it.
 */
internal fun focusTarget(rows: List<FocusRow>, wanted: String?): String? {
    if (wanted != null && rows.any { wanted in it.cards }) return wanted
    return (rows.firstOrNull { it.key == wanted } ?: rows.firstOrNull())?.cards?.firstOrNull()
}

/**
 * Where focus goes when the card [removed] disappears while [focused] has it: to the next card in the row,
 * the previous one, or the row below. Any other card simply keeps focus.
 */
internal fun neighbour(rows: List<FocusRow>, removed: String, focused: String?): String? {
    if (focused != removed) return focused
    val row = rows.indexOfFirst { removed in it.cards }
    if (row < 0) return focused
    val cards = rows[row].cards
    val index = cards.indexOf(removed)
    return cards.getOrNull(index + 1) ?: cards.getOrNull(index - 1) ?: rows.getOrNull(row + 1)?.key
}
