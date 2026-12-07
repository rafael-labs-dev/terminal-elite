#ifndef ELITE_SCREEN_H
#define ELITE_SCREEN_H

#include <stdbool.h>
#include <stddef.h>
#include <stdint.h>

enum { ELITE_DEFAULT_COLOR = 16, ELITE_MARK_LIMIT = 9, ELITE_CELL_FIELDS = 5 + ELITE_MARK_LIMIT };

/* Codes 0..15: original palette; 16: default; 17..256: indices 16..255;
 * bit 24 marks a direct 24-bit RGB value. */
enum { ELITE_RGB = 0x1000000, ELITE_BOLD=1, ELITE_FAINT=2, ELITE_ITALIC=4,
       ELITE_UNDERLINE=8, ELITE_INVERSE=16, ELITE_CONCEAL=32, ELITE_STRIKE=64 };
struct elite_cell {
    uint32_t codepoint;
    uint32_t foreground;
    uint32_t background;
    uint8_t attributes;
    uint8_t width; /* 0: continuation, 1: narrow, 2: wide lead */
    uint8_t mark_count;
    uint8_t written; /* Explicit glyph, including printed spaces; fills existing padding. */
    uint32_t marks[ELITE_MARK_LIMIT];
};

struct elite_screen;

struct elite_screen *elite_screen_create(unsigned rows, unsigned columns);
void elite_screen_destroy(struct elite_screen *screen);
/* Returns a new screen, reflowing eligible sequential primary output, otherwise preserving clipped cells and parser state.
 * The original remains valid on failure and until the caller destroys it. */
struct elite_screen *elite_screen_resize_copy(const struct elite_screen *screen,
                                               unsigned rows, unsigned columns);
/* A recognized application-owned progress region uses its existing
 * geometry until its save/restore and margin-release transaction ends. */
bool elite_screen_resize_barrier(const struct elite_screen *screen);
/* DECSC at a fresh output row alone does not establish scrolling margins. */
bool elite_screen_resize_barrier_tentative(const struct elite_screen *screen);
bool elite_screen_resize_would_hide_cursor(const struct elite_screen *screen,
                                           unsigned rows,unsigned columns);
enum { ELITE_SCREEN_DIMENSION_LIMIT = 512, ELITE_HISTORY_LINE_LIMIT = 8000,
       ELITE_HISTORY_DEFAULT_LINES = 4000, ELITE_HISTORY_MIN_LINES = 100,
       ELITE_HISTORY_BYTE_LIMIT = 8 * 1024 * 1024 };
void elite_screen_dimensions(const struct elite_screen *screen,
                             unsigned *rows, unsigned *columns);
void elite_screen_feed(struct elite_screen *screen, const uint8_t *bytes, size_t length);
/* Natural stream end: finish an incomplete UTF-8 prefix once. */
void elite_screen_finish(struct elite_screen *screen);
/* Borrowed pending reply bytes; consume only bytes accepted by PTY. */
size_t elite_screen_reply(const struct elite_screen *screen,const uint8_t **bytes);
void elite_screen_reply_consume(struct elite_screen *screen,size_t count);
const struct elite_cell *elite_screen_cells(const struct elite_screen *screen);
/* Primary history: oldest to newest, current column width.
 * Hidden in the alternate buffer. Borrowed row pointers are invalidated
 * by subsequent mutations or destruction. History is best effort on OOM. */
/* Set a retention ceiling without changing PTY geometry or parser state. */
bool elite_screen_set_history_lines(struct elite_screen *screen,unsigned lines);
size_t elite_screen_history_count(const struct elite_screen *screen);
/* Changes on history clear, alternate transition and resize. */
uint32_t elite_screen_history_epoch(const struct elite_screen *screen);
const struct elite_cell *elite_screen_history_row(const struct elite_screen *screen, size_t index);
/* Row info: occupied columns (low 10 bits), soft continuation (bit 10).
 * Unknown/addressed layouts report full width and hard breaks. */
unsigned elite_screen_row_info(const struct elite_screen *screen,unsigned row);
unsigned elite_screen_history_row_info(const struct elite_screen *screen,size_t index);
/* Snapshot-only copy extent: bit 21 valid; bits 11-20 occupied columns.
 * Low row-info bits and conservative reflow semantics remain unchanged. */
unsigned elite_screen_selection_row_info(const struct elite_screen *screen,unsigned row);
unsigned elite_screen_history_selection_row_info(const struct elite_screen *screen,size_t index);
unsigned elite_screen_input_modes(const struct elite_screen *screen);
bool elite_screen_application_cursor(const struct elite_screen *screen);
bool elite_screen_cursor_visible(const struct elite_screen *screen);
void elite_screen_cursor(const struct elite_screen *screen, unsigned *row, unsigned *column);

#endif
