package com.terminal.elite.engine;

import java.util.Arrays;
import java.util.Random;

public final class BackgroundRunsSmoke {
    private static int redraw(int[] colors, int columns) {
        int[] drawn = new int[columns];
        int calls = 0;
        for (int start = 0; start < columns;) {
            int end = TerminalBackgroundRuns.end(colors,start,columns);
            if (end <= start || end > columns) throw new AssertionError("Invalid span");
            if (colors[start] != 0) {
                Arrays.fill(drawn,start,end,colors[start]);
                ++calls;
            }
            start = end;
        }
        if (!Arrays.equals(drawn,Arrays.copyOf(colors,columns)))
            throw new AssertionError("Different pixel color or transparent cell");
        return calls;
    }

    public static void main(String[] args) {
        int[] row = new int[512];
        int[] colors = {0,0xff010408,0xff010409,0x8040bfd4,0xfff1f5fa};
        Arrays.fill(row,0,88,colors[1]);
        int uniform = redraw(row,88);
        Arrays.fill(row,8,48,colors[3]);
        int selected = redraw(row,88);
        if (uniform != 1 || selected != 3) throw new AssertionError("Unexpected span count");
        Random random = new Random(20261206);
        for (int iteration = 0; iteration < 10000; ++iteration) {
            int cols = random.nextInt(row.length + 1);
            for (int c = 0; c < cols; ++c) row[c] = colors[random.nextInt(colors.length)];
            redraw(row,cols);
        }
        System.out.println("BACKGROUND_RUNS_OK uniform=88->1 mixed=88->3 rows=10000");
    }
}
