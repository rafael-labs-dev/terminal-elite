package com.terminal.elite.engine;

/**
 * Groups adjacent cells with the same resolved paint. Adapted from the
 * style-run splitting in Termux TerminalRenderer.render at
 * 8629e632fcb95da272221be327db653fb24befe9 by the Termux contributors.
 * Input colors and coordinates come from the Elite frame.
 */
final class TerminalBackgroundRuns {
    private TerminalBackgroundRuns() {}

    static int end(int[] colors, int start, int columns) {
        int lastRunColor = colors[start];
        int column = start + 1;
        while (column < columns && colors[column] == lastRunColor) ++column;
        return column;
    }
}
