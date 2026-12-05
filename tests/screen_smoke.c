#include "../native/elite_screen.h"

#include <assert.h>
#include <stdio.h>
#include <string.h>

static void feed(struct elite_screen *s, const char *text) {
    elite_screen_feed(s, (const uint8_t *)text, strlen(text));
}

int main(void) {
    assert(!elite_screen_create(0, 20));
    assert(!elite_screen_create(20, 513));
    struct elite_screen *s = elite_screen_create(3, 5);
    assert(s);
    const struct elite_cell *cells = elite_screen_cells(s);
    feed(s, "abcd");
    feed(s, "\xc3");
    assert(cells[4].codepoint == ' ');
    feed(s, "\xa9Z");
    assert(cells[4].codepoint == 0xe9 && cells[5].codepoint == 'Z');
    feed(s, "\033[");
    feed(s, "1;2H\033[31;104mX\033[0m");
    assert(cells[1].codepoint == 'X' && cells[1].foreground == 1 && cells[1].background == 12);
    feed(s, "\033[2K");
    assert(cells[1].codepoint == ' ' && cells[1].foreground == ELITE_DEFAULT_COLOR);
    feed(s, "\033]0;hidden title\033");
    feed(s, "\\Y\xe2Q");
    assert(cells[2].codepoint == 'Y' && cells[3].codepoint == 0xfffd && cells[4].codepoint == 'Q');
    unsigned row, column;
    elite_screen_cursor(s, &row, &column);
    assert(row == 0 && column == 4);
    feed(s, "\033[3;1Hbottomnext");
    assert(cells[5].codepoint == 'b' && cells[10].codepoint == 'm');
    elite_screen_destroy(s);

    s = elite_screen_create(2, 4);
    assert(s);
    cells = elite_screen_cells(s);
    assert(elite_screen_cursor_visible(s));
    feed(s, "\033[31mABCD");
    feed(s, "\033[?10");
    feed(s, "49h");
    assert(cells == elite_screen_cells(s));
    for (unsigned i = 0; i < 8; i++) assert(cells[i].codepoint == ' ');
    elite_screen_cursor(s, &row, &column);
    assert(row == 0 && column == 0);
    feed(s, "\033[32mXY\033[?1049h");
    assert(cells[0].codepoint == 'X' && cells[0].foreground == 2);
    feed(s, "\033[?25l");
    assert(!elite_screen_cursor_visible(s));
    feed(s, "\033[?1049;25l");
    assert(!elite_screen_cursor_visible(s));
    assert(cells[0].codepoint == 'A' && cells[3].codepoint == 'D');
    assert(cells[3].foreground == 1);
    elite_screen_cursor(s, &row, &column);
    assert(row == 0 && column == 3);
    feed(s, "E\033[?25h\033[?1049l");
    assert(cells[4].codepoint == 'E' && cells[4].foreground == 1);
    assert(elite_screen_cursor_visible(s));
    feed(s, "\033[0?1049h\033[??1049h\033[?1049J");
    assert(cells[0].codepoint == 'A' && cells[4].codepoint == 'E');
    feed(s, "\033[?1049h");
    elite_screen_destroy(s);
    /* Resize both buffers without consuming an unfinished UTF-8 sequence. */
    s = elite_screen_create(2, 4);
    assert(s);
    feed(s, "ABCD");
    feed(s, "\033[?1049hxy");
    feed(s, "\xc3");
    assert(!elite_screen_resize_copy(s, 0, 8));
    struct elite_screen *resized = elite_screen_resize_copy(s, 3, 5);
    assert(resized);
    unsigned rows, columns;
    elite_screen_dimensions(resized, &rows, &columns);
    assert(rows == 3 && columns == 5);
    assert(elite_screen_cells(s)[0].codepoint == 'x');
    elite_screen_destroy(s);
    s = resized;
    feed(s, "\xa9");
    cells = elite_screen_cells(s);
    assert(cells[0].codepoint == 'x' && cells[1].codepoint == 'y' && cells[2].codepoint == 0xe9);
    feed(s, "\033[?1049l");
    assert(cells[0].codepoint == 'A' && cells[3].codepoint == 'D' && cells[4].codepoint == ' ');
    elite_screen_cursor(s, &row, &column);
    /* The saved logical cursor is the insertion point after D, not the
       previously saturated physical column. It must append, not overwrite. */
    assert(row == 0 && column == 4);
    feed(s,"E");
    assert(cells[3].codepoint=='D' && cells[4].codepoint=='E');
    feed(s, "\033[3;5H");
    resized = elite_screen_resize_copy(s, 1, 2);
    assert(resized);
    elite_screen_destroy(s);
    s = resized;
    elite_screen_cursor(s, &row, &column);
    assert(row == 0 && column == 1);
    /* Addressed primary shrink preserves the actual cursor row, even
       when it is blank. The displaced top content is still recoverable. */
    assert(elite_screen_cells(s)[0].codepoint == ' ' && elite_screen_cells(s)[1].codepoint == ' ');
    /* The earlier logical line is not clipped by the later CUP.
       ABCDE reflows into three rows, followed by the original blank row. */
    assert(elite_screen_history_count(s)==4);
    const struct elite_cell *displaced=elite_screen_history_row(s,0);
    assert(displaced && displaced[0].codepoint=='A' && displaced[1].codepoint=='B');
    displaced=elite_screen_history_row(s,1);
    assert(displaced && displaced[0].codepoint=='C' && displaced[1].codepoint=='D');
    displaced=elite_screen_history_row(s,2);
    assert(displaced && displaced[0].codepoint=='E');
    elite_screen_destroy(s);
    puts("Redimensionamento: recorte, buffers principal/alternativo e UTF-8 fragmentado verificados.");
    puts("Tela alternativa: entrada, restauração, cursor, fragmentação e modos inválidos verificados.");
    puts("Tela: UTF-8 incremental, cursor, cores, limpeza, rolagem e controles verificados.");
}
