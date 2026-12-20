package dev.hopline.client.ui

/** Packs buttons left to right into rows no wider than [maxRowWidth]; a row always takes at least one button. */
internal object ButtonFlow {
    fun pack(widths: List<Int>, maxRowWidth: Int, gap: Int): List<IntRange> {
        if (widths.isEmpty()) return emptyList()
        val rows = ArrayList<IntRange>()
        var start = 0
        var rowWidth = 0
        for ((i, w) in widths.withIndex()) {
            if (i == start) {
                rowWidth = w
            } else if (rowWidth + gap + w <= maxRowWidth) {
                rowWidth += gap + w
            } else {
                rows.add(start until i)
                start = i
                rowWidth = w
            }
        }
        rows.add(start until widths.size)
        return rows
    }
}
