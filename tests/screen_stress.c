#include "../native/elite_screen.h"
#include <assert.h>
#include <stdint.h>
#include <stdio.h>
#include <string.h>

static uint32_t state = UINT32_C(0xb2e17a91);
static uint32_t next(void) {
    state ^= state << 13;
    state ^= state >> 17;
    state ^= state << 5;
    return state;
}

int main(void) {
    struct elite_screen *s = elite_screen_create(24, 80);
    assert(s);
    static const char *const sequences[] = {
        "\033[?1049h", "\033[?1049l", "\033[?25h", "\033[?25l",
        "\033[99999;99999H", "\033[2J", "\033[2K", "\033[31;104m",
        "\033[38;2;255;123;0;48;5;255;1;4;7m", "\033[38;5;999m", "\033[0m", "\033]title\007", "\033Pignored\033\\",
        "\033[1;2;3;4;5;6;7;8;9;10;11;12;13;14;15;16;17m",
        "\033[", "\xc3", "\xa9", "\r\n", "\030", "\032", "\xe4\xb8\xad", "e\xcc\x81", "\033[1P", "\033[2@", "1\xef\xb8\x8f\xe2\x83\xa3", "#\xe2\x83\xa3", "\xe2\x9d\xa4\xef\xb8\x8f", "\xe2\x9d\xa4\xef\xb8\x8e"
    };
    unsigned rows = 24, cols = 80;
    for (unsigned i = 0; i < 20000; i++) {
        if (i % 37 == 0) {
            unsigned r = 1 + next() % 48, c = 1 + next() % 120;
            struct elite_screen *replacement = elite_screen_resize_copy(s, r, c);
            assert(replacement);
            elite_screen_destroy(s);
            s = replacement;
            rows = r;
            cols = c;
        } else if (i % 3 == 0) {
            const char *seq = sequences[next() % (sizeof(sequences)/sizeof(sequences[0]))];
            elite_screen_feed(s, (const uint8_t *)seq, strlen(seq));
        } else {
            uint8_t bytes[17];
            for (size_t j = 0; j < sizeof(bytes); j++) bytes[j] = (uint8_t)next();
            elite_screen_feed(s, bytes, sizeof(bytes));
        }
        unsigned r, c, row, col;
        elite_screen_dimensions(s, &r, &c);
        elite_screen_cursor(s, &row, &col);
        assert(r == rows && c == cols && row < rows && col < cols);
        const struct elite_cell *cells = elite_screen_cells(s);
        for (size_t j = 0; j < (size_t)rows * cols; j++) {
            assert(cells[j].codepoint <= 0x10ffff);
            assert(cells[j].codepoint < 0xd800 || cells[j].codepoint > 0xdfff);
            assert(cells[j].width <= 2);
            if(cells[j].width==2) assert(j%cols+1<cols && cells[j+1].width==0);
            if(cells[j].width==0) assert(j%cols && cells[j-1].width==2 && cells[j].codepoint==0);
            assert(cells[j].mark_count<=ELITE_MARK_LIMIT);
            if(cells[j].width==0) assert(cells[j].mark_count==0);
            assert(cells[j].foreground <= 256 || (cells[j].foreground >= ELITE_RGB && cells[j].foreground <= 0x1ffffff));
            assert(cells[j].background <= 256 || (cells[j].background >= ELITE_RGB && cells[j].background <= 0x1ffffff));
            assert(cells[j].attributes<=127);
        }
    }
    elite_screen_destroy(s);
    puts("Stress: 20000 deterministic parser and resize operations passed.");
}
