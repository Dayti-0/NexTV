package tv.nextv.app.ui.components

import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp

/**
 * Rangée de boutons qui passe à la ligne quand ils ne tiennent pas, comme un `FlowRow`, mais sans laisser un bouton seul
 * sur la dernière ligne : l'étoile des favoris s'y retrouvait seule sous « Reprendre », « Depuis le début » et
 * « Bande-annonce » (fiche d'un film, audit de la 3.0) ; le bouton d'avant la rejoint alors.
 */
@Composable
fun ButtonRow(
    modifier: Modifier = Modifier,
    spacing: Dp = 10.dp,
    lineSpacing: Dp = 10.dp,
    content: @Composable () -> Unit,
) {
    Layout(content, modifier) { measurables, constraints ->
        val placeables = measurables.map { it.measure(constraints.copy(minWidth = 0, minHeight = 0)) }
        val gap = spacing.roundToPx()
        val lines = buttonLines(placeables.map { it.width }, constraints.maxWidth, gap)
        val lineGap = lineSpacing.roundToPx()
        val heights = lines.map { line -> line.maxOfOrNull { placeables[it].height } ?: 0 }
        val widths = lines.map { line -> line.sumOf { placeables[it].width } + gap * (line.size - 1).coerceAtLeast(0) }
        val width = (widths.maxOrNull() ?: 0).coerceIn(constraints.minWidth, constraints.maxWidth)
        val height = (heights.sum() + lineGap * (lines.size - 1).coerceAtLeast(0)).coerceIn(constraints.minHeight, constraints.maxHeight)
        layout(width, height) {
            var y = 0
            lines.forEachIndexed { index, line ->
                var x = 0
                for (child in line) {
                    val placeable = placeables[child]
                    // Boutons de hauteurs différentes (étoile ronde) : centrés sur la ligne.
                    placeable.placeRelative(x, y + (heights[index] - placeable.height) / 2)
                    x += placeable.width + gap
                }
                y += heights[index] + lineGap
            }
        }
    }
}

/**
 * Lignes de boutons (indices) : autant que possible sur chaque ligne ; si la dernière n'en a qu'un et que celle d'avant
 * en a plusieurs, le dernier de celle d'avant descend avec lui.
 */
internal fun buttonLines(widths: List<Int>, maxWidth: Int, gap: Int): List<List<Int>> {
    val lines = mutableListOf<MutableList<Int>>()
    var used = 0
    widths.forEachIndexed { index, width ->
        val line = lines.lastOrNull()
        if (line == null || (maxWidth != Constraints.Infinity && used + gap + width > maxWidth)) {
            lines += mutableListOf(index)
            used = width
        } else {
            line += index
            used += gap + width
        }
    }
    if (lines.size >= 2 && lines.last().size == 1 && lines[lines.size - 2].size >= 2) {
        val moved = lines[lines.size - 2].removeAt(lines[lines.size - 2].lastIndex)
        val last = lines.last()
        val joined = widths[moved] + gap + widths[last.single()]
        if (maxWidth == Constraints.Infinity || joined <= maxWidth) last.add(0, moved) else lines[lines.size - 2] += moved
    }
    return lines
}
