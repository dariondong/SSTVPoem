package dev.dariondong.sstvpoem.ui

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import kotlin.math.min

/**
 * Block-built glyphs. We intentionally do not use the Material icon font: every
 * icon here is drawn from a tiny bitmap mask so it shares the pixel language and
 * can never look like a stock Android icon.
 */
enum class PixelGlyph(val rows: List<String>) {
    ArrowRight(
        listOf(
            "...#...",
            "....#..",
            "#####..",
            "....#..",
            "...#...",
        ),
    ),
    ArrowLeft(
        listOf(
            "...#...",
            "..#....",
            "..#####",
            "..#....",
            "...#...",
        ),
    ),
    Play(
        listOf(
            "##.....",
            "####...",
            "######.",
            "#######",
            "######.",
            "####...",
            "##.....",
        ),
    ),
    Stop(
        listOf(
            "#####",
            "#####",
            "#####",
            "#####",
            "#####",
        ),
    ),
    Close(
        listOf(
            "##...##",
            ".##.##.",
            "..###..",
            ".##.##.",
            "##...##",
        ),
    ),
    Star(
        listOf(
            "...#...",
            "...#...",
            "#######",
            ".#####.",
            "..###..",
            ".##.##.",
            "##...##",
        ),
    ),
    Plus(
        listOf(
            "..##..",
            "..##..",
            "######",
            "######",
            "..##..",
            "..##..",
        ),
    ),
    Move(
        listOf(
            "...#...",
            "..###..",
            ".#.#.#.",
            "#######",
            ".#.#.#.",
            "..###..",
            "...#...",
        ),
    ),
    Brush(
        listOf(
            "......#",
            ".....##",
            "....##.",
            "...##..",
            "..##...",
            ".##....",
            "##.....",
        ),
    ),
    Text(
        listOf(
            "#######",
            "...#...",
            "...#...",
            "...#...",
            "...#...",
            "...#...",
            "...#...",
        ),
    ),
    Square(
        listOf(
            "#######",
            "#.....#",
            "#.....#",
            "#.....#",
            "#.....#",
            "#.....#",
            "#######",
        ),
    ),
    Eraser(
        listOf(
            "....###",
            "...###.",
            "..###..",
            ".###...",
            "###....",
            "##.....",
            "#......",
        ),
    ),
    Crop(
        listOf(
            "##......",
            "#.......",
            "#.......",
            "#..#####",
            "#..#....",
            "#..#....",
            "####....",
            "........",
        ),
    ),
    Rotate(
        listOf(
            "..###..",
            ".#...#.",
            "#......",
            "#......",
            "#.....#",
            ".#...#.",
            "..###..",
        ),
    ),
    ChevronDown(
        listOf(
            "#.....#",
            ".#...#.",
            "..#.#..",
            "...#...",
        ),
    ),
    Check(
        listOf(
            "......#",
            ".....##",
            "#...##.",
            ".#.##..",
            "..##...",
            "..#....",
        ),
    ),
}

@Composable
fun PixelGlyph(
    glyph: PixelGlyph,
    modifier: Modifier = Modifier,
    size: Dp = 14.dp,
    tint: Color = Ink,
) {
    Canvas(modifier = modifier.size(size)) {
        val rows = glyph.rows
        val cols = rows.maxOf { it.length }
        val cell = min(this.size.width / cols, this.size.height / rows.size)
        val originX = (this.size.width - cell * cols) / 2f
        val originY = (this.size.height - cell * rows.size) / 2f
        rows.forEachIndexed { y, row ->
            row.forEachIndexed { x, ch ->
                if (ch != '.' && ch != ' ') {
                    drawRect(
                        color = tint,
                        topLeft = Offset(originX + x * cell, originY + y * cell),
                        size = Size(cell + 0.4f, cell + 0.4f),
                    )
                }
            }
        }
    }
}

/** A plain red block; the live/selected mark used all over the app. */
@Composable
fun SignalMark(modifier: Modifier = Modifier, size: Dp = 8.dp, color: Color = Signal) {
    Canvas(modifier = modifier.size(size)) {
        drawRect(color = color)
    }
}
