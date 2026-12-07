#include "elite_screen.h"
#include "elite_reflow.h"

#include <errno.h>
#include <stdbool.h>
#include <stdlib.h>
#include <stdio.h>
#include <string.h>

struct interval { uint32_t first, last; };
#include "elite_unicode_data.inc"
static bool contains(const struct interval *a, size_t n, uint32_t cp) {
    size_t lo = 0, hi = n;
    while (lo < hi) {
        size_t m = lo + (hi - lo)/2;
        if (cp < a[m].first) hi = m;
        else if (cp > a[m].last) lo = m + 1;
        else return true;
    }
    return false;
}
#define IN_TABLE(a, cp) contains(a, sizeof(a)/sizeof((a)[0]), cp)

enum parser_state { TEXT, ESCAPE, ESCAPE_INTERMEDIATE, CSI, CONTROL_STRING, CONTROL_STRING_ESCAPE };
enum { PARAMETER_LIMIT = 16, DIMENSION_LIMIT = ELITE_SCREEN_DIMENSION_LIMIT, PARAMETER_MAX = 10000, REPLY_LIMIT = 4096 };

struct cursor_save {
    unsigned row, column;
    uint32_t foreground, background;
    uint8_t attributes;
    bool wrap, origin, valid;
    bool g0_graphics, g1_graphics, use_g1;
};

/* Physical row metadata: occupied columns (including printed spaces) and
 * whether the next row continues this logical line. Fixed, bounded storage. */


/* A temporary one-row footer (e.g. package-manager progress) can
 * reserve the bottom row, paint it using saved cursor excursions and
 * release it. Only the verified sequence may restore logical reflow. */
enum footer_phase {
    FOOTER_NONE, FOOTER_PREPARE, FOOTER_ENTER, FOOTER_ENTER_RETURN,
    FOOTER_OUTPUT, FOOTER_SAVED, FOOTER_PAINT, FOOTER_PAINT_CLIPPED,
    FOOTER_RELEASE, FOOTER_RELEASE_RETURN, FOOTER_RELEASE_UP
};

struct elite_screen {
    unsigned rows, columns, row, column;
    uint32_t foreground, background;
    uint8_t attributes;
    bool wrap, autowrap, origin, insert;
    bool application_cursor, application_keypad, bracketed_paste;
    bool g0_graphics, g1_graphics, use_g1;
    bool primary_g0_graphics, primary_g1_graphics, primary_use_g1;
    uint8_t escape_intermediate;
    bool tab_stops[DIMENSION_LIMIT];
    unsigned top, bottom;
    struct cursor_save saved, primary_saved;
    unsigned primary_top, primary_bottom;
    bool primary_origin, primary_autowrap, primary_insert;
    bool cursor_visible, private_csi, csi_parameter_started;
    bool alternate_active;
    unsigned primary_row, primary_column;
    uint32_t primary_foreground, primary_background;
    uint8_t primary_attributes;
    bool primary_wrap;
    enum parser_state state;
    unsigned parameters[PARAMETER_LIMIT];
    unsigned parameter_count;
    bool ignore_csi;
    bool osc;
    uint32_t unicode, minimum;
    unsigned continuation;
    uint8_t continuation_low, continuation_high;
    bool last_valid, pending_joiner;
    size_t last_cell;
    uint8_t replies[REPLY_LIMIT];
    size_t reply_count;
    struct elite_cell *history;
    unsigned history_capacity, history_count, history_start, history_lines;
    uint32_t history_epoch;
    bool linear, primary_linear;
    enum footer_phase footer;
    unsigned previous_rows, footer_guest_rows;
    struct elite_reflow_edit_region input_region;
    /* A pure relative cursor excursion can return to the logical tail.
     * Any intervening edit, mode change or resize cancels this proof. */
    bool cursor_excursion;
    unsigned excursion_row, excursion_column;
    struct row_meta meta[DIMENSION_LIMIT], primary_meta[DIMENSION_LIMIT];
    struct row_meta history_meta[ELITE_HISTORY_LINE_LIMIT];
    struct elite_cell cells[];
};

static struct elite_cell blank_cell(uint32_t fg, uint32_t bg) {
    return (struct elite_cell){.codepoint=' ', .foreground=fg, .background=bg, .width=1};
}
static struct elite_cell erase_cell(uint32_t fg,uint32_t bg,uint8_t attrs) {
    struct elite_cell cell=blank_cell(fg,bg);
    cell.attributes=attrs&ELITE_INVERSE;
    return cell;
}
static void blank_range(struct elite_screen *s, size_t start, size_t end) {
    struct elite_cell blank = erase_cell(s->foreground,s->background,s->attributes);
    for (size_t i = start; i < end; ++i) s->cells[i] = blank;
}
/* An erase of either half erases the complete glyph, never across rows. */
static void erase(struct elite_screen *s, size_t start, size_t end) {
    size_t count = (size_t)s->rows*s->columns;
    if (start >= end) return;
    if (start % s->columns && s->cells[start].width == 0) --start;
    if (end < count && end % s->columns && s->cells[end-1].width == 2) ++end;
    blank_range(s,start,end);
    s->last_valid = s->pending_joiner = false;
}
/* Repair only cut pairs after edits or clipped resizes. */
static void repair_row(struct elite_cell *line, unsigned columns, struct elite_cell blank) {
    for (unsigned i=0;i<columns;++i) {
        if (line[i].width == 2) {
            if (i+1 >= columns || line[i+1].width != 0) line[i]=blank;
            else { ++i; }
        } else if (line[i].width != 1) line[i]=blank;
    }
}

struct elite_screen *elite_screen_create(unsigned rows, unsigned columns) {
    if (rows == 0 || rows > DIMENSION_LIMIT || columns == 0 || columns > DIMENSION_LIMIT) {
        errno = EINVAL;
        return NULL;
    }
    size_t count = (size_t)rows * columns;
    struct elite_screen *s = calloc(1, sizeof(*s) + 2 * count * sizeof(s->cells[0]));
    if (!s) return NULL;
    s->rows = rows;
    s->columns = columns;
    s->history_lines = ELITE_HISTORY_DEFAULT_LINES;
    s->foreground = s->background = ELITE_DEFAULT_COLOR;
    s->cursor_visible = true;
    s->autowrap = true;
    s->linear = true;
    s->bottom = rows - 1;
    for(unsigned c=8;c<DIMENSION_LIMIT;c+=8) s->tab_stops[c]=true;
    s->saved.foreground = s->saved.background = ELITE_DEFAULT_COLOR;
    blank_range(s, 0, count);
    return s;
}

void elite_screen_destroy(struct elite_screen *s) {
    if (s) free(s->history);
    free(s);
}

bool elite_screen_application_cursor(const struct elite_screen *s) {
    return s && s->application_cursor;
}

unsigned elite_screen_input_modes(const struct elite_screen *s) {
    return s ? (s->application_cursor ? 1u : 0u) |
               (s->application_keypad ? 2u : 0u) |
               (s->bracketed_paste ? 4u : 0u) : 0u;
}

bool elite_screen_cursor_visible(const struct elite_screen *s) {
    return s->cursor_visible;
}

static void alternate_screen(struct elite_screen *s, bool enter) {
    size_t count = (size_t)s->rows * s->columns;
    size_t bytes = count * sizeof(s->cells[0]);
    struct elite_cell *snapshot = s->cells + count;
    s->footer=FOOTER_NONE;
    s->input_region=(struct elite_reflow_edit_region){0};
    if (enter) {
        if (s->alternate_active) return;
        memcpy(snapshot, s->cells, bytes);
        s->alternate_active = true;
        s->history_epoch++;
        s->primary_row = s->row;
        s->primary_column = s->column;
        s->primary_foreground = s->foreground;
        s->primary_background = s->background;
        s->primary_attributes = s->attributes;
        s->primary_wrap = s->wrap;
        s->primary_linear = s->linear;
        memcpy(s->primary_meta,s->meta,sizeof(s->meta));
        memset(s->meta,0,sizeof(s->meta));
        s->linear=false;
        s->primary_saved = s->saved;
        s->primary_top = s->top;
        s->primary_bottom = s->bottom;
        s->primary_origin = s->origin;
        s->primary_autowrap = s->autowrap;
        s->primary_insert = s->insert;
        s->primary_g0_graphics=s->g0_graphics;
        s->primary_g1_graphics=s->g1_graphics;
        s->primary_use_g1=s->use_g1;
        s->top = 0;
        s->bottom = s->rows - 1;
        s->origin = s->insert = false;
        s->autowrap = true;
        s->saved = (struct cursor_save){.foreground=ELITE_DEFAULT_COLOR, .background=ELITE_DEFAULT_COLOR};
        s->row = s->column = 0;
        s->wrap = false;
        erase(s, 0, count);
    } else {
        if (!s->alternate_active) return;
        memcpy(s->cells, snapshot, bytes);
        s->alternate_active = false;
        s->history_epoch++;
        s->row = s->primary_row;
        s->column = s->primary_column;
        s->foreground = s->primary_foreground;
        s->background = s->primary_background;
        s->attributes = s->primary_attributes;
        s->wrap = s->primary_wrap;
        s->linear = s->primary_linear;
        memcpy(s->meta,s->primary_meta,sizeof(s->meta));
        s->saved = s->primary_saved;
        s->top = s->primary_top;
        s->bottom = s->primary_bottom;
        s->origin = s->primary_origin;
        s->autowrap = s->primary_autowrap;
        s->insert = s->primary_insert;
        s->g0_graphics=s->primary_g0_graphics;
        s->g1_graphics=s->primary_g1_graphics;
        s->use_g1=s->primary_use_g1;
    }
}

const struct elite_cell *elite_screen_cells(const struct elite_screen *s) {
    return s->cells;
}

void elite_screen_cursor(const struct elite_screen *s, unsigned *row, unsigned *column) {
    *row = s->row;
    *column = s->column;
}

static unsigned min(unsigned a, unsigned b) { return a < b ? a : b; }

/* Lazily allocate a bounded primary-buffer history. At most 8 MiB
 * of cells and at most 8000 physical lines, with a configurable retention ceiling per screen. No UI dependency. */
static unsigned history_limit(unsigned columns) {
    return min(ELITE_HISTORY_LINE_LIMIT, (unsigned)ELITE_HISTORY_BYTE_LIMIT / (columns * sizeof(struct elite_cell)));
}

static bool history_allocate(struct elite_screen *s) {
    if (s->history) return true;
    unsigned capacity = history_limit(s->columns);
    s->history = malloc((size_t)capacity * s->columns * sizeof(s->cells[0]));
    if (!s->history) return false;
    s->history_capacity = capacity;
    return true;
}

bool elite_screen_set_history_lines(struct elite_screen *s,unsigned lines) {
    if(!s || lines<ELITE_HISTORY_MIN_LINES || lines>ELITE_HISTORY_LINE_LIMIT)return false;
    if(s->history_lines==lines)return true;
    s->history_lines=lines;
    if(s->history_count>lines){
        s->history_start=(s->history_start+s->history_count-lines)%s->history_capacity;
        s->history_count=lines;
    }
    s->history_epoch++;
    return true;
}
size_t elite_screen_history_count(const struct elite_screen *s) {
    return s && !s->alternate_active ? s->history_count : 0;
}

uint32_t elite_screen_history_epoch(const struct elite_screen *s) {
    return s ? s->history_epoch : 0;
}

const struct elite_cell *elite_screen_history_row(const struct elite_screen *s, size_t index) {
    if (!s || s->alternate_active || index >= s->history_count) return NULL;
    size_t slot = (s->history_start + index) % s->history_capacity;
    return s->history + slot * s->columns;
}

/* Packed metadata for a coherent snapshot: used columns (bits 0-9),
 * soft break (bit 10). Unknown/addressed layout exposes physical lines. */
static unsigned pack_row_info(const struct elite_screen *s,struct row_meta meta) {
    if(meta.fixed || s->alternate_active) return s->columns;
    return min(meta.used,s->columns) | (meta.soft?1024U:0U);
}
unsigned elite_screen_row_info(const struct elite_screen *s,unsigned row) {
    if(!s || row>=s->rows) return 0;
    return pack_row_info(s,s->meta[row]);
}
unsigned elite_screen_history_row_info(const struct elite_screen *s,size_t index) {
    if(!s || s->alternate_active || index>=s->history_count) return 0;
    struct row_meta m=s->history_meta[(s->history_start+index)%s->history_capacity];
    /* Completed rows have independent provenance, regardless of which
     * kind of viewport is currently active. */
    return m.fixed?s->columns:(min(m.used,s->columns)|(m.soft?1024U:0U));
}
/* Copying completed primary rows need not serialize unwritten grid padding
 * even when arbitrary addressing makes logical reflow unsafe. Keep explicit
 * spaces, wide continuations, concealed glyphs and visible styled blanks.
 * Do not infer logical wraps or alter full-width alternate-screen copying. */
static unsigned selection_info(const struct elite_screen *s,const struct elite_cell *line,unsigned info,bool fixed) {
    if(!fixed || s->alternate_active || !line) return info;
    unsigned used=s->columns;
    while(used) {
        const struct elite_cell *cell=&line[used-1];
        if(cell->written || cell->codepoint!=' ' || cell->mark_count ||
           cell->width!=1 || cell->background!=ELITE_DEFAULT_COLOR ||
           cell->attributes) break;
        --used;
    }
    return info | (1U<<21) | (used<<11);
}
unsigned elite_screen_selection_row_info(const struct elite_screen *s,unsigned row) {
    if(!s || row>=s->rows) return 0;
    return selection_info(s,s->cells+(size_t)row*s->columns,elite_screen_row_info(s,row),s->meta[row].fixed);
}
unsigned elite_screen_history_selection_row_info(const struct elite_screen *s,size_t index) {
    const struct elite_cell *line=elite_screen_history_row(s,index);
    return line?selection_info(s,line,elite_screen_history_row_info(s,index),
        s->history_meta[(s->history_start+index)%s->history_capacity].fixed):0;
}
static bool history_append(struct elite_screen *s, const struct elite_cell *line, struct row_meta meta) {
    if (!history_allocate(s)) return false;
    unsigned slot = (s->history_start + s->history_count) % s->history_capacity;
    memcpy(s->history + (size_t)slot * s->columns, line,
           (size_t)s->columns * sizeof(s->cells[0]));
    s->history_meta[slot] = meta;
    if (s->history_count >= min(s->history_capacity,s->history_lines))
        s->history_start = (s->history_start + 1) % s->history_capacity;
    else s->history_count++;
    return true;
}

static void history_clear(struct elite_screen *s) {
    free(s->history);
    s->history = NULL;
    s->history_start = s->history_count = s->history_capacity = 0;
    s->history_epoch++;
}

static void scroll(struct elite_screen *s, unsigned top, unsigned bottom,
                   unsigned distance, bool down) {
    s->last_valid = s->pending_joiner = false;
    unsigned lines = bottom - top + 1;
    distance = min(distance, lines);
    if(s->input_region.active) {
        if(!down && top==0 && bottom==s->rows-1) {
            if(s->input_region.row>=distance)s->input_region.row-=distance;
            else s->input_region=(struct elite_reflow_edit_region){0};
        } else s->input_region=(struct elite_reflow_edit_region){0};
    }
    size_t base = (size_t)top * s->columns;
    size_t shift = (size_t)distance * s->columns;
    size_t retained = (size_t)(lines - distance) * s->columns;
    if (down) {
        memmove(s->meta+top+distance,s->meta+top,(lines-distance)*sizeof(s->meta[0]));
        memset(s->meta+top,0,distance*sizeof(s->meta[0]));
        memmove(s->cells + base + shift, s->cells + base,
                retained * sizeof(s->cells[0]));
        blank_range(s, base, base + shift);
    } else {
        memmove(s->meta+top,s->meta+top+distance,(lines-distance)*sizeof(s->meta[0]));
        memset(s->meta+bottom+1-distance,0,distance*sizeof(s->meta[0]));
        memmove(s->cells + base, s->cells + base + shift,
                retained * sizeof(s->cells[0]));
        blank_range(s, base + retained, base + retained + shift);
    }
}

/* Cursor addressing and mutations affect individual rows, not the
 * layout eligibility of the entire primary buffer. */
static void fixed_row(struct elite_screen *s,unsigned row) {
    if(row>=s->rows || s->alternate_active)return;
    if(row)s->meta[row-1].soft=false;
    else if(s->history_count)
        s->history_meta[(s->history_start+s->history_count-1)%s->history_capacity].soft=false;
    s->meta[row].fixed=true;
    s->meta[row].soft=false;
}
static void fixed_range(struct elite_screen *s,unsigned first,unsigned last) {
    for(unsigned r=first;r<=last&&r<s->rows;++r)fixed_row(s,r);
}
static bool normal_primary(const struct elite_screen *s) {
    return !s->alternate_active&&!s->origin&&!s->insert&&s->autowrap&&
        s->top==0&&s->bottom==s->rows-1;
}
static void advance_line(struct elite_screen *s, bool soft) {
    if(s->input_region.repainting && s->row+1<s->rows &&
       (s->meta[s->row+1].used || s->meta[s->row+1].soft) &&
       s->meta[s->row].soft!=soft) {
        s->linear=false;s->input_region=(struct elite_reflow_edit_region){0};
    }
    bool physical=s->meta[s->row].fixed;
    s->meta[s->row].soft = soft&&!physical;
    s->last_valid = s->pending_joiner = false;
    s->wrap = false;
    if (s->row == s->bottom) {
        if (!s->alternate_active && s->top == 0 &&
            (s->bottom == s->rows - 1 ||
             (s->footer==FOOTER_OUTPUT && s->bottom+2==s->rows))) {
            struct row_meta completed=s->meta[0];
            if(completed.fixed)
                completed=(struct row_meta){.used=s->columns,.fixed=true};
            (void)history_append(s,s->cells,completed);
        }
        scroll(s, s->top, s->bottom, 1, false);
    }
    else if (s->row + 1 < s->rows) s->row++;
    else s->linear=false;
    if(soft&&physical)fixed_row(s,s->row);
    /* A fresh hard-break append row is independent of earlier addressed
     * output. Recover the parser's tail-edit proof locally. */
    if(!soft&&s->column==0&&normal_primary(s)&&s->footer==FOOTER_NONE&&
       !s->meta[s->row].used&&!s->meta[s->row].fixed) {
        bool empty_tail=true;
        for(unsigned r=s->row+1;r<s->rows;++r)
            if(s->meta[r].used||s->meta[r].fixed)empty_tail=false;
        if(empty_tail)s->linear=true;
    }
}
/* Horizontal editing by Readline on its single physical input row.
 * The earlier transcript is still sequential. Do not extend this to
 * wrapped input, arbitrary addressed layouts, or alternate screens. */
/* A successful reflow can put the cursor inside an already written
 * logical line. The cursor is not an end-of-transcript marker. */
static unsigned linear_end_row(const struct elite_screen *s) {
    unsigned end=s->row;
    for(unsigned row=s->row+1;row<s->rows;++row)
        if(s->meta[row].used || s->meta[row].soft || s->meta[row].fixed) end=row;
    return end;
}

static bool sequential_tail_row(const struct elite_screen *s) {
    return s->linear && !s->alternate_active &&
           !s->origin && !s->insert && s->autowrap && !s->top &&
           s->bottom==s->rows-1 && !s->meta[s->row].soft && !s->meta[s->row].fixed &&
           s->row==linear_end_row(s);
}

/* A resize may place the cursor inside the final logical line. CR-based
 * overwrites stay within that paragraph as long as every intervening row
 * is a soft continuation. Addressed grids and hard breaks end the proof. */
static bool sequential_tail_paragraph(const struct elite_screen *s) {
    if(!s->linear || !normal_primary(s))return false;
    unsigned end=linear_end_row(s);
    for(unsigned r=s->row;r<=end;++r)
        if(s->meta[r].fixed || (r<end && !s->meta[r].soft))return false;
    return true;
}

static bool readline_tail_row(const struct elite_screen *s) {
    return s->bracketed_paste && sequential_tail_row(s);
}

/* The independent final physical row can be cleared by ordinary shell
 * output (e.g. progress indicators) even without bracketed paste. */
static bool independent_tail(const struct elite_screen *s) {
    if(!sequential_tail_row(s)) return false;
    if(s->row) return !s->meta[s->row-1].soft;
    if(s->history_count) {
        size_t last=(s->history_start+s->history_count-1)%s->history_capacity;
        return !s->history_meta[last].soft;
    }
    return true;
}

static bool readline_tail(const struct elite_screen *s) {
    return s->bracketed_paste && independent_tail(s);
}
static bool input_region_at(const struct elite_screen *s,unsigned row,unsigned column) {
    return s->linear && s->bracketed_paste && !s->alternate_active &&
        !s->origin && !s->insert && s->autowrap && !s->top &&
        s->bottom==s->rows-1 &&
        elite_reflow_edit_contains(&s->input_region,row,column,linear_end_row(s));
}

/* During a reserved footer, the transcript excludes the last row.
 * A rewrite is safe only on its independent final physical line. */
static bool footer_tail(const struct elite_screen *s) {
    /* The top-anchored text region may end in a wrapped continuation.
     * The footer is independent and must not determine text eligibility. */
    return s->footer==FOOTER_OUTPUT &&
        elite_reflow_tail(s->meta,s->row,s->bottom,s->wrap);
}

static void line_feed(struct elite_screen *s) {
    if(s->footer!=FOOTER_NONE && (s->footer!=FOOTER_OUTPUT || s->column!=0))
        s->footer=FOOTER_NONE;
    if(s->column!=0) {s->linear=false;fixed_row(s,s->row);}
    advance_line(s,false);
}

static void reverse_index(struct elite_screen *s) {
    s->linear=false;
    if(s->row==s->top)fixed_range(s,s->top,s->bottom);
    else if(s->row)fixed_row(s,s->row-1);
    s->last_valid = s->pending_joiner = false;
    s->wrap = false;
    if (s->row == s->top) scroll(s, s->top, s->bottom, 1, true);
    else if (s->row) s->row--;
}

static void edit_chars(struct elite_screen *s, unsigned n, bool insert) {
    s->linear=false;fixed_row(s,s->row);
    size_t cursor = (size_t)s->row * s->columns + s->column;
    unsigned available = s->columns - s->column;
    n = min(n, available);
    if (s->cells[cursor].width == 0) erase(s,cursor,cursor+1);
    if (!insert && n < available && s->cells[cursor+n].width == 0)
        erase(s,cursor+n,cursor+n+1);
    size_t retained = (size_t)(available - n);
    if (insert) {
        memmove(s->cells + cursor + n, s->cells + cursor,
                retained * sizeof(s->cells[0]));
        blank_range(s, cursor, cursor + n);
    } else {
        memmove(s->cells + cursor, s->cells + cursor + n,
                retained * sizeof(s->cells[0]));
        blank_range(s, cursor + retained, cursor + available);
    }
    repair_row(s->cells + (size_t)s->row*s->columns, s->columns,
               erase_cell(s->foreground,s->background,s->attributes));
    s->last_valid=s->pending_joiner=false;
}

static void save_cursor(struct elite_screen *s) {
    if(s->footer==FOOTER_OUTPUT && footer_tail(s) && !s->column && !s->wrap)
        s->footer=FOOTER_SAVED;
    else if(independent_tail(s) && !s->column && !s->wrap &&
            s->rows>=2 && !s->meta[s->rows-1].used)
        s->footer=FOOTER_PREPARE;
    else s->footer=FOOTER_NONE;
    s->linear=false;
    s->saved = (struct cursor_save){.row=s->row,.column=s->column,.valid=true,.foreground=s->foreground,
        .background=s->background,.attributes=s->attributes,.wrap=s->wrap,.origin=s->origin,
        .g0_graphics=s->g0_graphics,.g1_graphics=s->g1_graphics,.use_g1=s->use_g1};
}

static void restore_cursor(struct elite_screen *s) {
    if(s->footer==FOOTER_ENTER)s->footer=FOOTER_ENTER_RETURN;
    else if(s->footer==FOOTER_PAINT || s->footer==FOOTER_PAINT_CLIPPED)s->footer=FOOTER_OUTPUT;
    else if(s->footer==FOOTER_RELEASE)s->footer=FOOTER_RELEASE_RETURN;
    else s->footer=FOOTER_NONE;
    s->linear=false;
    s->origin = s->saved.origin;
    s->row = min(s->saved.row, s->rows - 1);
    if (s->origin) {
        if (s->row < s->top) s->row = s->top;
        s->row = min(s->row, s->bottom);
    }
    s->column = min(s->saved.column, s->columns - 1);
    s->foreground = s->saved.foreground;
    s->background = s->saved.background;
    s->attributes = s->saved.attributes;
    s->g0_graphics=s->saved.g0_graphics;
    s->g1_graphics=s->saved.g1_graphics;
    s->use_g1=s->saved.use_g1;
    s->wrap = s->saved.wrap && s->autowrap && s->column == s->columns - 1;
}

static void home_cursor(struct elite_screen *s) {
    s->row = s->origin ? s->top : 0;
    s->column = 0;
    s->wrap = false;
}

/* A bounded subset of emoji clusters: a wide pictograph may retain a skin
 * modifier or a wide pictographic ZWJ continuation in its existing marks.
 * Unsupported/oversized sequences fall back to separate visible glyphs.
 * This grouping alone never changes a previously emitted glyph's width. */
/* Regional indicators reserve two columns individually. A consecutive pair
 * shares those columns, keeping the same bounded cell/JNI representation.
 * A third indicator starts a new pair. No country-code validity claim. */
static bool regional_indicator(uint32_t cp) { return cp>=0x1f1e6 && cp<=0x1f1ff; }
static bool emoji_modifier(uint32_t cp) { return cp>=0x1f3fb && cp<=0x1f3ff; }
static bool emoji_tail(const struct elite_cell *cell,uint32_t *tail) {
    if(cell->width!=2 || !IN_TABLE(extended_pictographic,cell->codepoint)) return false;
    *tail=cell->codepoint;
    for(unsigned i=0;i<cell->mark_count;++i) {
        uint32_t cp=cell->marks[i];
        if(cp==0x200d) {
            if(++i>=cell->mark_count || !IN_TABLE(extended_pictographic,cell->marks[i])) return false;
            *tail=cell->marks[i];
        } else if(cp!=0xfe0f && !emoji_modifier(cp)) return false;
    }
    return true;
}

/* Keycap sequences (#, *, 0..9 + optional VS16 + U+20E3) are
 * promoted only while the original glyph is still the immediate target.
 * At the right edge, move a sequential glyph intact to the next row.
 * An addressed/insert-mode edge or a one-column grid stays narrow. */
static bool keycap_base(uint32_t cp) {
    return cp=='#' || cp=='*' || (cp>='0' && cp<='9');
}
/* Shared promotion for a completed keycap or an eligible emoji VS16.
 * The caller has already retained the selector/combining scalar. */
static bool promote_last(struct elite_screen *s) {
    if(!s->last_valid) return false;
    size_t offset=s->last_cell;
    struct elite_cell cell=s->cells[offset];
    if(cell.width!=1) return false;
    unsigned row=(unsigned)(offset/s->columns),col=(unsigned)(offset%s->columns);
    if(s->columns<2 || row!=s->row) return true;
    if(col+1==s->columns) {
        if(!s->wrap || !s->linear || s->insert || s->alternate_active || s->origin ||
           s->top!=0 || s->bottom!=s->rows-1 ||
           s->background!=ELITE_DEFAULT_COLOR || cell.background!=ELITE_DEFAULT_COLOR ||
           (cell.attributes&ELITE_INVERSE)) return true;
        /* The previous narrow glyph occupied the final column; reclaim
         * that column as a synthetic wide-wrap gap, not a printed space. */
        s->cells[offset]=blank_cell(ELITE_DEFAULT_COLOR,ELITE_DEFAULT_COLOR);
        s->meta[row].used=col;
        s->column=0;
        advance_line(s,true);
        offset=(size_t)s->row*s->columns;
        col=0;
    } else if(s->wrap || s->column!=col+1) return true;
    else {
        if(col+1<s->meta[row].used) s->linear=false;
        if(s->insert) edit_chars(s,1,true);
        erase(s,offset+1,offset+2);
    }
    cell.width=2;
    s->cells[offset]=cell;
    s->cells[offset+1]=(struct elite_cell){.foreground=cell.foreground,
        .background=cell.background,.attributes=cell.attributes,.written=cell.written};
    unsigned end=col+2;
    if(end>s->meta[s->row].used) s->meta[s->row].used=end;
    s->last_cell=offset;
    s->last_valid=true;
    s->column=min(end,s->columns-1);
    s->wrap=end==s->columns && s->autowrap;
    return true;
}

static bool complete_keycap(struct elite_screen *s) {
    if(!s->last_valid) return false;
    struct elite_cell *cell=&s->cells[s->last_cell];
    if(cell->width!=1 || !keycap_base(cell->codepoint) ||
       (cell->mark_count && (cell->mark_count!=1 || cell->marks[0]!=0xfe0f))) return false;
    cell->marks[cell->mark_count++]=0x20e3;
    return promote_last(s);
}
static bool complete_emoji_presentation(struct elite_screen *s) {
    if(!s->last_valid) return false;
    struct elite_cell *cell=&s->cells[s->last_cell];
    /* Digits, # and * remain narrow until the actual keycap is complete.
     * VS15 never retroactively contracts a wide cell. */
    if(cell->width!=1 || cell->mark_count || keycap_base(cell->codepoint) ||
       !IN_TABLE(emoji_vs16,cell->codepoint)) return false;
    cell->marks[cell->mark_count++]=0xfe0f;
    return promote_last(s);
}

/* A narrow pictographic modifier base can become emoji-wide without VS16. */
static bool complete_narrow_modifier(struct elite_screen *s,uint32_t codepoint) {
    if(!s->last_valid || !emoji_modifier(codepoint)) return false;
    struct elite_cell *cell=&s->cells[s->last_cell];
    if(cell->width!=1 || !IN_TABLE(emoji_modifier_base,cell->codepoint) ||
       (cell->mark_count && (cell->mark_count!=1 || cell->marks[0]!=0xfe0f))) return false;
    cell->marks[cell->mark_count++]=codepoint;
    return promote_last(s);
}

static void put(struct elite_screen *s, uint32_t codepoint) {
    if(s->footer==FOOTER_PAINT_CLIPPED)return;
    bool join=s->pending_joiner;
    s->pending_joiner=false;
    if(codepoint==0x20e3 && !join && complete_keycap(s)) return;
    if(codepoint==0xfe0f && !join && complete_emoji_presentation(s)) return;
    if(!join && complete_narrow_modifier(s,codepoint)) return;
    if(s->last_valid && regional_indicator(codepoint)) {
        struct elite_cell *base=&s->cells[s->last_cell];
        if(base->width==2 && regional_indicator(base->codepoint) && !base->mark_count) {
            base->marks[base->mark_count++]=codepoint;
            return;
        }
    }
    if(s->last_valid && (join || codepoint==0x200d || emoji_modifier(codepoint))) {
        struct elite_cell *base=&s->cells[s->last_cell];
        uint32_t tail;
        if(emoji_tail(base,&tail)) {
            if(join && IN_TABLE(extended_pictographic,codepoint) &&
               base->mark_count+2<=ELITE_MARK_LIMIT) {
                base->marks[base->mark_count++]=0x200d;
                base->marks[base->mark_count++]=codepoint;
                return;
            }
            if(!join && codepoint==0x200d && base->mark_count+2<=ELITE_MARK_LIMIT) {
                s->pending_joiner=true;
                return;
            }
            if(!join && emoji_modifier(codepoint) && IN_TABLE(emoji_modifier_base,tail) &&
               base->mark_count<ELITE_MARK_LIMIT &&
               (!base->mark_count || !emoji_modifier(base->marks[base->mark_count-1]))) {
                base->marks[base->mark_count++]=codepoint;
                return;
            }
        }
    }
    if (IN_TABLE(format_controls, codepoint)) {
        if(s->last_valid && regional_indicator(s->cells[s->last_cell].codepoint))
            s->last_valid=false;
        return;
    }
    if (IN_TABLE(marks, codepoint)) {
        if (!s->last_valid) put(s, 0x25cc);
        struct elite_cell *base = &s->cells[s->last_cell];
        if (base->mark_count < ELITE_MARK_LIMIT)
            base->marks[base->mark_count++] = codepoint;
        return;
    }
    unsigned width = (IN_TABLE(wide, codepoint) || regional_indicator(codepoint)) ? 2U : 1U;
    if (width > s->columns || (width == 2 && !s->autowrap && s->column+1 == s->columns)) {
        width=1;
        codepoint=0xfffd;
    }
    if(s->footer==FOOTER_PAINT) {
        /* The saved-cursor paint owns exactly one row. A guest can
         * still send a bar measured for a wider terminal. */
        if(s->wrap || s->column+width>s->columns) {
            s->footer=FOOTER_PAINT_CLIPPED;
            s->last_valid=s->pending_joiner=false;
            return;
        }
    } else if(s->footer==FOOTER_OUTPUT) {
        if(s->row>s->bottom || (!s->wrap && s->column<s->meta[s->row].used && !footer_tail(s)))
            s->footer=FOOTER_NONE;
    } else if(s->footer!=FOOTER_NONE)s->footer=FOOTER_NONE;
    if (s->wrap || (width==2 && s->column+1==s->columns)) {
        s->column = 0;
        advance_line(s,true);
    }
    size_t offset = (size_t)s->row * s->columns + s->column;
    /* Readline highlights pasted text with inverse video, then navigates
     * back over its own input and repaints it without highlighting. A
     * region starts only at the append boundary, never in older output. */
    if(!s->input_region.active && (s->attributes&ELITE_INVERSE) &&
       readline_tail_row(s) && s->column>=s->meta[s->row].used) {
        s->input_region=(struct elite_reflow_edit_region){
            .active=true,.row=s->row,.column=s->column};
    }
    if (s->column<s->meta[s->row].used) {
        /* Readline commonly emits CR followed by an identical prompt
         * redraw. Replacing the same complete glyph is not addressed
         * layout; keep logical rows and their reflow metadata intact.
         * Real edits, split wide glyphs and marked cells remain conservative. */
        const struct elite_cell *previous=&s->cells[offset];
        bool identical=!s->insert && !s->meta[s->row].soft &&
            previous->width==width && previous->codepoint==codepoint &&
            !previous->mark_count && previous->foreground==s->foreground &&
            previous->background==s->background && previous->attributes==s->attributes &&
            s->column+width<=s->meta[s->row].used &&
            (width==1 || s->cells[offset+1].width==0);
        /* CR-based progress updates use the same independent physical
         * tail as Readline, including when bracketed paste is disabled. */
        bool tail_replace=(sequential_tail_paragraph(s) || footer_tail(s)) && previous->width==width &&
            s->column+width<=s->meta[s->row].used &&
            (width==1 || s->cells[offset+1].width==0);
        /* Readline forces autowrap with a space and CR at the margin.
         * Its first real glyph replaces that placeholder, not prior text. */
        bool wrap_placeholder=readline_tail_row(s) && !readline_tail(s) &&
            s->column==0 && s->meta[s->row].used==1 &&
            previous->codepoint==' ' && previous->width==1 &&
            previous->written && !previous->mark_count;
        /* A repaint replaces the base first, then sends its combining
         * marks. Equal base and width keep the edit in this logical row. */
        bool repaint_same=s->input_region.repainting &&
            input_region_at(s,s->row,s->column) &&
            elite_reflow_same_base(previous,codepoint,width) &&
            s->column+width<=s->meta[s->row].used &&
            (width==1 || s->cells[offset+1].width==0);
        if(!identical && !tail_replace && !wrap_placeholder && !repaint_same) {
            s->linear=false;
            s->input_region=(struct elite_reflow_edit_region){0};
            if(s->footer==FOOTER_OUTPUT)s->footer=FOOTER_NONE;
        }
    }
    if(!s->linear && s->footer==FOOTER_NONE)fixed_row(s,s->row);
    if (s->insert) edit_chars(s, width, true);
    erase(s,offset,offset+width);
    s->cells[offset] = (struct elite_cell){.codepoint=codepoint,.foreground=s->foreground,
                                            .background=s->background,.attributes=s->attributes,.width=width,.written=1};
    if (width==2)
        s->cells[offset+1]=(struct elite_cell){.foreground=s->foreground,.background=s->background,.attributes=s->attributes,.written=1};
    unsigned end=s->column+width;
    if(end>s->meta[s->row].used) s->meta[s->row].used=end;
    s->last_cell=offset;
    s->last_valid=true;
    if (s->column + width == s->columns) {
        s->column=s->columns-1;
        s->wrap=s->autowrap;
    } else s->column+=width;
}

bool elite_screen_resize_barrier_tentative(const struct elite_screen *s) {
    return s && !s->alternate_active && s->footer==FOOTER_PREPARE &&
        !s->meta[s->row].used && (s->row || s->history_count);
}

bool elite_screen_resize_barrier(const struct elite_screen *s) {
    return (s && !s->alternate_active && s->footer>=FOOTER_ENTER) ||
        elite_screen_resize_barrier_tentative(s);
}

void elite_screen_dimensions(const struct elite_screen *s, unsigned *rows, unsigned *columns) {
    if (rows) *rows = s->rows;
    if (columns) *columns = s->columns;
}

/* Stream logical lines twice: count first, then retain the newest physical
 * rows in bounded history and the viewport. Only one row of scratch data;
 * never allocate a flattened transcript. The old screen stays untouched. */
/* Screen adapter: region-aware parser retains ownership of the cells.
 * The independent Elite Reflow engine receives immutable rows and emits
 * a new layout; it does not mutate ANSI or process state. */
struct reflow_source_context {
    const struct elite_screen *screen;
    bool saved_primary;
};
static bool reflow_source_row(void *context,size_t i,struct elite_reflow_source_row *row) {
    const struct reflow_source_context *src=context;
    const struct elite_screen *s=src->screen;
    if(i<s->history_count) {
        size_t slot=(s->history_start+i)%s->history_capacity;
        row->meta=s->history_meta[slot];
        row->cells=s->history+slot*s->columns;
    } else {
        size_t r=i-s->history_count;
        if(r>=s->rows)return false;
        row->meta=src->saved_primary?s->primary_meta[r]:s->meta[r];
        row->cells=s->cells+(src->saved_primary?(size_t)s->rows*s->columns:0)+r*s->columns;
    }
    return true;
}
struct reflow_destination {
    struct elite_screen *screen;
    size_t first_live;
    bool saved_primary;
};
static bool reflow_emit(void *context,size_t physical,const struct elite_cell *cells,struct row_meta meta) {
    struct reflow_destination *dst=context;
    struct elite_screen *s=dst->screen;
    if(physical<dst->first_live)return history_append(s,cells,meta);
    size_t r=physical-dst->first_live;
    if(r>=s->rows)return false;
    size_t base=dst->saved_primary?(size_t)s->rows*s->columns:0;
    memcpy(s->cells+base+r*s->columns,cells,s->columns*sizeof(*cells));
    if(dst->saved_primary)s->primary_meta[r]=meta;
    else s->meta[r]=meta;
    return true;
}
static struct elite_reflow_source reflow_source(struct reflow_source_context *ctx) {
    const struct elite_screen *s=ctx->screen;
    bool primary=ctx->saved_primary;
    unsigned cursor=primary?s->primary_row:s->row;
    const struct row_meta *meta=primary?s->primary_meta:s->meta;
    unsigned end=cursor;
    for(unsigned r=cursor+1;r<s->rows;++r)
        if(meta[r].used||meta[r].soft||meta[r].fixed)end=r;
    return (struct elite_reflow_source){
        .context=ctx,.row_at=reflow_source_row,
        .count=(size_t)s->history_count+end+1,
        .live_start=s->history_count,
        .columns=s->columns,.cursor_row=(size_t)s->history_count+cursor,
        .cursor_column=primary?s->primary_column:s->column,
        .cursor_wrap=primary?s->primary_wrap:s->wrap,
        .autowrap=primary?s->primary_autowrap:s->autowrap,
        .has_target=!primary&&s->last_valid,
        .target_row=(size_t)s->history_count+s->last_cell/s->columns,
        .target_column=(unsigned)(s->last_cell%s->columns)};
}

/* A pending overwrite (CR followed by output, including Readline redraw)
 * must keep its cursor and the cells to its right together. If the next
 * viewport cannot hold that suffix, let the PTY finish the edit before
 * committing the requested geometry. A later request supersedes it. */
bool elite_screen_resize_would_hide_cursor(const struct elite_screen *s,
                                           unsigned rows,unsigned columns) {
    /* Relative cursor motion can suspend the linear-tail proof without
     * making the row physical. A valid logical layout must still defer
     * rather than fall back to clipping when the cursor cannot fit. */
    if(!s || !normal_primary(s) || (!s->linear && s->meta[s->row].fixed) || columns<2 ||
       (s->row==linear_end_row(s) && (s->wrap || s->column>=s->meta[s->row].used)))
        return false;
    struct reflow_source_context ctx={.screen=s};
    struct elite_reflow_source source=reflow_source(&ctx);
    struct elite_reflow_layout plan;
    struct elite_cell scratch[DIMENSION_LIMIT];
    return elite_reflow_layout_rows(&source,columns,scratch,NULL,NULL,&plan) &&
           plan.count-plan.cursor.row>rows;
}

/* The alternate grid has its own geometry; it must never select the
 * layout policy of the dormant primary transcript. On allocation or
 * emission failure the outer resize transaction retains the old screen. */
static bool fixed_viewport(const struct row_meta *meta,unsigned rows) {
    for(unsigned r=0;r<rows;++r)if(meta[r].fixed)return true;
    return false;
}
static bool logical_viewport(const struct row_meta *meta,unsigned rows,unsigned cursor) {
    for(unsigned r=0;r<rows;++r)
        if(!meta[r].fixed&&(meta[r].used||meta[r].soft||r==cursor))return true;
    return false;
}
static int reflow_saved_primary(const struct elite_screen *old,struct elite_screen *next) {
    if(!old->alternate_active || next->columns<2 ||
       old->primary_origin||old->primary_insert||!old->primary_autowrap||
       old->primary_top||old->primary_bottom!=old->rows-1||
       !logical_viewport(old->primary_meta,old->rows,old->primary_row))return 0;
    struct reflow_source_context ctx={.screen=old,.saved_primary=true};
    struct elite_reflow_source source=reflow_source(&ctx);
    struct elite_cell scratch[DIMENSION_LIMIT];
    struct elite_reflow_layout plan;
    if(!elite_reflow_layout_rows(&source,next->columns,scratch,NULL,NULL,&plan) ||
       plan.cursor.row>=plan.count || plan.count-plan.cursor.row>next->rows)return 0;
    size_t first=plan.count>next->rows?plan.count-next->rows:0;
    /* A dormant primary buffer retains the scrollback boundary when
     * its new viewport has spare rows. Only the logical fragment that
     * crosses that boundary may migrate into the viewport. */
    if(plan.live_start_row>first && plan.live_start_row<=plan.cursor.row)
        first=plan.live_start_row;
    size_t count=(size_t)next->rows*next->columns;
    const struct elite_cell blank=blank_cell(ELITE_DEFAULT_COLOR,ELITE_DEFAULT_COLOR);
    for(size_t i=0;i<count;++i)next->cells[count+i]=blank;
    memset(next->primary_meta,0,sizeof(next->primary_meta));
    struct reflow_destination dst={.screen=next,.first_live=first,.saved_primary=true};
    struct elite_reflow_layout emitted;
    if(!elite_reflow_layout_rows(&source,next->columns,scratch,reflow_emit,&dst,&emitted) ||
       emitted.count!=plan.count || emitted.cursor.row!=plan.cursor.row ||
       emitted.cursor.column!=plan.cursor.column || emitted.cursor.wrap!=plan.cursor.wrap ||
       emitted.cursor.row<first || emitted.cursor.row>=emitted.count)return -1;
    next->primary_row=(unsigned)(emitted.cursor.row-first);
    next->primary_column=emitted.cursor.column;
    next->primary_wrap=emitted.cursor.wrap;
    next->primary_linear=!next->primary_meta[next->primary_row].fixed;
    return 1;
}

/* A fixed viewport cannot revoke the layout proof of completed lines.
 * Reflow each contiguous logical history region separately; never merge
 * it with a fixed row or with the currently addressed live grid. */
struct history_slice {
    const struct elite_screen *screen;
    size_t first,count;
};
static bool history_source_row(void *context,size_t i,struct elite_reflow_source_row *row) {
    const struct history_slice *slice=context;
    const struct elite_screen *s=slice->screen;
    if(i>=slice->count)return false;
    size_t slot=(s->history_start+slice->first+i)%s->history_capacity;
    row->meta=s->history_meta[slot];
    if(i+1==slice->count)row->meta.soft=false;
    row->cells=s->history+slot*s->columns;
    return true;
}
static bool history_reflow_emit(void *context,size_t index,const struct elite_cell *cells,struct row_meta meta) {
    (void)index;
    return history_append(context,cells,meta);
}
static bool copy_fixed_history_row(const struct elite_screen *old,struct elite_screen *next,size_t index) {
    struct elite_cell cells[DIMENSION_LIMIT];
    struct elite_cell blank=blank_cell(ELITE_DEFAULT_COLOR,ELITE_DEFAULT_COLOR);
    size_t slot=(old->history_start+index)%old->history_capacity;
    for(unsigned c=0;c<next->columns;++c)cells[c]=blank;
    memcpy(cells,old->history+slot*old->columns,
           min(next->columns,old->columns)*sizeof(*cells));
    repair_row(cells,next->columns,blank);
    return history_append(next,cells,(struct row_meta){.used=next->columns,.fixed=true});
}
static bool resize_history_regions(const struct elite_screen *old,struct elite_screen *next) {
    size_t first=0;
    struct elite_cell scratch[DIMENSION_LIMIT];
    while(first<old->history_count) {
        size_t slot=(old->history_start+first)%old->history_capacity;
        if(old->history_meta[slot].fixed || next->columns<2) {
            if(!copy_fixed_history_row(old,next,first++))return false;
            continue;
        }
        size_t end=first+1;
        while(end<old->history_count &&
              !old->history_meta[(old->history_start+end)%old->history_capacity].fixed)++end;
        struct history_slice slice={.screen=old,.first=first,.count=end-first};
        struct elite_reflow_source source={.context=&slice,.row_at=history_source_row,
            .count=slice.count,.columns=old->columns,.cursor_row=slice.count-1,
            .autowrap=true};
        struct elite_reflow_layout plan;
        if(elite_reflow_layout_rows(&source,next->columns,scratch,NULL,NULL,&plan)) {
            struct elite_reflow_layout emitted;
            if(!elite_reflow_layout_rows(&source,next->columns,scratch,history_reflow_emit,next,&emitted) ||
                emitted.count!=plan.count)return false;
        } else {
            for(size_t i=first;i<end;++i)
                if(!copy_fixed_history_row(old,next,i))return false;
        }
        first=end;
    }
    return true;
}

struct elite_screen *elite_screen_resize_copy(const struct elite_screen *old,
                                               unsigned rows, unsigned columns) {
    if (!old) {
        errno = EINVAL;
        return NULL;
    }
    struct elite_screen *next = elite_screen_create(rows, columns);
    if (!next) return NULL;
    *next = *old;
    /* Never share ring ownership across a resize transaction. */
    next->history = NULL;
    next->history_capacity = next->history_count = next->history_start = 0;
    next->history_epoch++;
    next->last_valid=next->pending_joiner=false;
    next->cursor_excursion=false;
    next->input_region=(struct elite_reflow_edit_region){0};
    next->footer=FOOTER_NONE;
    next->footer_guest_rows=0;
    if(rows!=old->rows)next->previous_rows=old->rows;
    next->rows = rows;
    next->columns = columns;
    next->row = min(old->row, rows - 1);
    next->column = min(old->column, columns - 1);
    next->wrap = old->wrap && columns == old->columns && old->row < rows;
    next->primary_row = min(old->primary_row, rows - 1);
    next->primary_column = min(old->primary_column, columns - 1);
    next->primary_wrap = old->primary_wrap && columns == old->columns && old->primary_row < rows;
    /* A resize resets scrolling margins for both buffers. */
    next->top = next->primary_top = 0;
    next->bottom = next->primary_bottom = rows - 1;
    next->saved.row = min(next->saved.row, rows - 1);
    next->saved.column = min(next->saved.column, columns - 1);
    next->primary_saved.row = min(next->primary_saved.row, rows - 1);
    next->primary_saved.column = min(next->primary_saved.column, columns - 1);
    if (columns != old->columns) next->saved.wrap = next->primary_saved.wrap = false;

    size_t count = (size_t)rows * columns;
    /* Reflow a proven sequential transcript, including content after
     * a temporarily repositioned cursor. Addressed layouts and cases
     * that cannot retain the cursor in the viewport keep the grid policy. */
    if(normal_primary(old)&&columns>=2&&
       logical_viewport(old->meta,old->rows,old->row)) {
        struct reflow_source_context ctx={.screen=old};
        struct elite_reflow_source source=reflow_source(&ctx);
        struct elite_cell scratch[DIMENSION_LIMIT];
        struct elite_reflow_layout plan;
        if(elite_reflow_layout_rows(&source,columns,scratch,NULL,NULL,&plan) &&
           plan.cursor.row<plan.count && plan.count-plan.cursor.row<=rows) {
            size_t first=plan.count>rows?plan.count-rows:0;
            /* Mixed physical/logical viewports retain their history
             * boundary when the new viewport has spare space. */
            if(fixed_viewport(old->meta,old->rows) &&
               plan.live_start_row>first && plan.live_start_row<=plan.cursor.row)
                first=plan.live_start_row;
            memset(next->meta,0,sizeof(next->meta));
            blank_range(next,0,count);
            struct reflow_destination dst={.screen=next,.first_live=first};
            struct elite_reflow_layout emitted;
            if(!elite_reflow_layout_rows(&source,columns,scratch,reflow_emit,&dst,&emitted) ||
               emitted.count!=plan.count || emitted.cursor.row!=plan.cursor.row ||
               emitted.cursor.column!=plan.cursor.column || emitted.cursor.wrap!=plan.cursor.wrap ||
               emitted.cursor.row<first || emitted.cursor.row>=emitted.count) {
                elite_screen_destroy(next);return NULL;
            }
            next->row=(unsigned)(emitted.cursor.row-first);
            next->column=emitted.cursor.column;
            next->wrap=emitted.cursor.wrap;
            next->linear=!next->meta[next->row].fixed;
            /* When both cursors identify the same cell, keep the saved
             * anchor across the entire sequence of resizes. */
            if(old->saved.valid && old->saved.row==old->row &&
               old->saved.column==old->column && old->saved.wrap==old->wrap &&
               old->saved.origin==old->origin) {
                next->saved.row=next->row;
                next->saved.column=next->column;
                next->saved.wrap=next->wrap;
            }
            if(emitted.target.mapped && emitted.target.row>=first &&
               emitted.target.row-first<rows) {
                next->last_cell=(emitted.target.row-first)*columns+emitted.target.column;
                next->last_valid=true;
                next->pending_joiner=old->pending_joiner;
            }
            return next;
        }
    }
    /* Height shrink with full primary margins: preserve the actual
     * cursor line instead of clamping it onto an unrelated older row.
     * Moved top rows enter bounded history as physical (hard-break) rows.
     * Alternate screens and partial scrolling regions retain grid clipping. */
    unsigned shift=0;
    if(!old->alternate_active && !old->origin && old->top==0 &&
       old->bottom==old->rows-1 &&
       rows<old->rows && old->row>=rows) {
        shift=old->row-(rows-1);
        next->row=old->row-shift;
        next->wrap=old->wrap && columns==old->columns;
        next->saved.row=old->saved.row>=shift?
            min(old->saved.row-shift,rows-1):0;
    }
    /* Metadata from a clipped screen cannot be used as a logical transcript. */
    next->linear=next->primary_linear=false;
    memset(next->meta,0,sizeof(next->meta));
    memset(next->primary_meta,0,sizeof(next->primary_meta));
    memset(next->history_meta,0,sizeof(next->history_meta));
    size_t old_count = (size_t)old->rows * old->columns;
    blank_range(next, 0, count);
    struct elite_cell primary_blank = erase_cell(old->primary_foreground, old->primary_background,old->primary_attributes);
    if (old->alternate_active)
        for (size_t i = 0; i < count; ++i) next->cells[count + i] = primary_blank;
    size_t width = (size_t)min(columns, old->columns) * sizeof(next->cells[0]);
    for (unsigned r = 0; r < min(rows, old->rows-shift); ++r) {
        memcpy(next->cells + (size_t)r * columns,
               old->cells + (size_t)(r+shift) * old->columns, width);
        next->meta[r]=(struct row_meta){.used=columns,.fixed=true};
        if(old->alternate_active)next->primary_meta[r]=(struct row_meta){.used=columns,.fixed=true};
        if (old->alternate_active)
            memcpy(next->cells + count + (size_t)r * columns,
                   old->cells + old_count + (size_t)r * old->columns, width);
    }
    for (unsigned r=0;r<rows;++r) {
        repair_row(next->cells+(size_t)r*columns,columns,erase_cell(next->foreground,next->background,next->attributes));
        if (old->alternate_active) repair_row(next->cells+count+(size_t)r*columns,columns,primary_blank);
    }
    /* Preserve a combining target in a retained, complete physical cell.
     * The target is never revived if clipping removed either half. */
    if(old->last_valid) {
        size_t r=old->last_cell/old->columns,c=old->last_cell%old->columns;
        unsigned w=old->cells[old->last_cell].width;
        if(r>=shift && r-shift<rows && c<columns && w>=1 && w<=2 && c+w<=columns) {
            next->last_cell=(r-shift)*columns+c;
            next->last_valid=true;
            next->pending_joiner=old->pending_joiner;
        }
    }
    int primary_result=reflow_saved_primary(old,next);
    if(primary_result<0){elite_screen_destroy(next);return NULL;}
    if(primary_result>0)return next;
    if(!resize_history_regions(old,next)) {
        elite_screen_destroy(next);return NULL;
    }
    /* Use a destination-width scratch row for simultaneous width changes;
     * never read beyond the source row or leave a clipped wide half. */
    struct elite_cell displaced[DIMENSION_LIMIT];
    struct elite_cell history_blank=blank_cell(ELITE_DEFAULT_COLOR,ELITE_DEFAULT_COLOR);
    for(unsigned r=0;r<shift;++r) {
        struct row_meta physical={.used=columns,.fixed=true};
        for(unsigned c=0;c<columns;++c) displaced[c]=history_blank;
        memcpy(displaced,old->cells+(size_t)r*old->columns,width);
        repair_row(displaced,columns,history_blank);
        if(!history_append(next,displaced,physical)) {
            elite_screen_destroy(next);
            return NULL;
        }
    }
    return next;
}

/* SGR semicolon form. Reject incomplete/out-of-range color groups rather
 * than interpreting their components as independent style commands. */
static void colors(struct elite_screen *s) {
    for (unsigned i=0;i<s->parameter_count;++i) {
        unsigned option=s->parameters[i];
        if(option==38 || option==48 || option==58) {
            if(i+1>=s->parameter_count) return;
            unsigned mode=s->parameters[++i], value;
            if(mode==5) {
                if(i+1>=s->parameter_count) return;
                unsigned index=s->parameters[++i];
                if(index>255) continue;
                value=index<16?index:index+1;
            } else if(mode==2) {
                if(i+3>=s->parameter_count) return;
                unsigned r=s->parameters[i+1],g=s->parameters[i+2],b=s->parameters[i+3];
                i+=3;
                if(r>255 || g>255 || b>255) continue;
                value=ELITE_RGB|(r<<16)|(g<<8)|b;
            } else return;
            if(option==38) s->foreground=value;
            else if(option==48) s->background=value;
            /* Underline-specific colors are consumed, not implemented. */
        } else if(option==0) {
            s->foreground=s->background=ELITE_DEFAULT_COLOR;
            s->attributes=0;
        } else if(option==1) s->attributes|=ELITE_BOLD;
        else if(option==2) s->attributes|=ELITE_FAINT;
        else if(option==3) s->attributes|=ELITE_ITALIC;
        else if(option==4) s->attributes|=ELITE_UNDERLINE;
        else if(option==7) s->attributes|=ELITE_INVERSE;
        else if(option==8) s->attributes|=ELITE_CONCEAL;
        else if(option==9) s->attributes|=ELITE_STRIKE;
        else if(option==22) s->attributes&=~(ELITE_BOLD|ELITE_FAINT);
        else if(option==23) s->attributes&=~ELITE_ITALIC;
        else if(option==24) s->attributes&=~ELITE_UNDERLINE;
        else if(option==27) s->attributes&=~ELITE_INVERSE;
        else if(option==28) s->attributes&=~ELITE_CONCEAL;
        else if(option==29) s->attributes&=~ELITE_STRIKE;
        else if(option==39) s->foreground=ELITE_DEFAULT_COLOR;
        else if(option==49) s->background=ELITE_DEFAULT_COLOR;
        else if(option>=30 && option<=37) s->foreground=option-30;
        else if(option>=40 && option<=47) s->background=option-40;
        else if(option>=90 && option<=97) s->foreground=option-90+8;
        else if(option>=100 && option<=107) s->background=option-100+8;
    }
}

/* Only fixed terminal protocol replies, never environment or user data.
 * Drop a whole new reply on saturation, never a partial escape sequence. */
static void reply(struct elite_screen *s,const char *text) {
    size_t n=strlen(text);
    if(n<=sizeof(s->replies)-s->reply_count) {
        memcpy(s->replies+s->reply_count,text,n);
        s->reply_count+=n;
    }
}
size_t elite_screen_reply(const struct elite_screen *s,const uint8_t **bytes) {
    if(bytes) *bytes=s?s->replies:NULL;
    return s?s->reply_count:0;
}
void elite_screen_reply_consume(struct elite_screen *s,size_t count) {
    if(!s) return;
    if(count>s->reply_count) count=s->reply_count;
    memmove(s->replies,s->replies+count,s->reply_count-count);
    s->reply_count-=count;
}
static void cursor_report(struct elite_screen *s,bool private_report) {
    unsigned row=s->row;
    if(s->origin && row>=s->top) row-=s->top;
    char text[32];
    int n=snprintf(text,sizeof(text),"\033[%s%u;%uR",private_report?"?":"",row+1,s->column+1);
    if(n>0 && (size_t)n<sizeof(text)) reply(s,text);
}

/* DEC special graphics applies only to GL ASCII bytes, never UTF-8. */
static uint32_t graphic_codepoint(const struct elite_screen *s,uint8_t byte) {
    static const uint32_t map[]={
        0x20,0x25c6,0x2592,0x2409,0x240c,0x240d,0x240a,0x00b0,
        0x00b1,0x2424,0x240b,0x2518,0x2510,0x250c,0x2514,0x253c,
        0x23ba,0x23bb,0x2500,0x23bc,0x23bd,0x251c,0x2524,0x2534,
        0x252c,0x2502,0x2264,0x2265,0x03c0,0x2260,0x00a3,0x00b7};
    if(byte>=0x5f && byte<=0x7e && (s->use_g1?s->g1_graphics:s->g0_graphics))
        return map[byte-0x5f];
    return byte;
}
static void move_tabs(struct elite_screen *s,unsigned count,bool backward) {
    while(count && (backward?s->column>0:s->column+1<s->columns)) {
        if(backward) --s->column;
        else ++s->column;
        if(s->tab_stops[s->column]) --count;
    }
    s->wrap=false;
}
static void dispatch_csi(struct elite_screen *s, uint8_t command) {
    if (s->ignore_csi) {s->footer=FOOTER_NONE;return;}
    if(s->footer==FOOTER_PREPARE && command!='r' && command!='m')
        s->footer=FOOTER_NONE;
    /* Queries do not edit the screen or invalidate logical reflow. */
    if(command=='n') {
        if(s->parameter_count!=1) return;
        if(s->parameters[0]==6) cursor_report(s,s->private_csi);
        else if(s->parameters[0]==5 && !s->private_csi) reply(s,"\033[0n");
        return;
    }
    if(command=='c') {
        /* Conservative primary DA: VT100 without optional features. */
        if(!s->private_csi && s->parameter_count==1 && s->parameters[0]==0)
            reply(s,"\033[?1;0c");
        return;
    }
    if(command=='t') {
        if(!s->private_csi && s->parameter_count==1 && s->parameters[0]==18) {
            char text[32];
            int n=snprintf(text,sizeof(text),"\033[8;%u;%ut",s->rows,s->columns);
            if(n>0 && (size_t)n<sizeof(text)) reply(s,text);
        }
        return;
    }
    if (s->private_csi) {
        s->footer=FOOTER_NONE;
        if (command != 'h' && command != 'l') return;
        bool enable = command == 'h';
        for (unsigned i = 0; i < s->parameter_count; i++) {
            if (s->parameters[i] == 1) s->application_cursor=enable;
            else if (s->parameters[i] == 2004) {
                s->bracketed_paste=enable;
                s->input_region=(struct elite_reflow_edit_region){0};
            }
            else if (s->parameters[i] == 66) s->application_keypad=enable;
            else if (s->parameters[i] == 1049) alternate_screen(s, enable);
            else if (s->parameters[i] == 25) s->cursor_visible = enable;
            else if (s->parameters[i] == 6) { s->linear=false; s->origin = enable; home_cursor(s); }
            else if (s->parameters[i] == 7) { s->linear=false; s->autowrap = enable; s->wrap = false; }
        }
        return;
    }
    unsigned mode = s->parameters[0];
    unsigned distance = mode ? mode : 1;
    /* Recognize only the reversible one-row reservation protocol.
     * Any other addressed mutation abandons the proof; alternate/TUI
     * screens retain their existing physical grid semantics. */
    bool footer_erase=false;
    if(s->footer!=FOOTER_NONE && command!='m') {
        enum footer_phase phase=s->footer;
        /* APT can reapply the reservation after its SIGWINCH handler
         * runs, including at the same size during the first paint. */
        unsigned margin=s->parameters[1];
        /* APT samples TIOCGWINSZ before writing the save/margin
         * sequence. Resize can commit between that sample and the read.
         * Normalize the zero-based top used by its footer protocol when
         * the requested bottom matches the last committed height. */
        unsigned guest_rows=phase==FOOTER_SAVED ? s->footer_guest_rows : s->previous_rows;
        bool stale_margin=mode==0 && guest_rows>=2 && margin==guest_rows-1;
        if((phase==FOOTER_PREPARE || phase==FOOTER_SAVED) && command=='r' &&
           distance==1 && s->rows>=2 && (margin==s->rows-1 || stale_margin)) {
            s->footer_guest_rows=margin+1;
            s->footer=FOOTER_ENTER;
        } else if(phase==FOOTER_ENTER_RETURN && command=='A' &&
                distance==1 && (s->row>0 || s->rows==2) && !s->column)
            s->footer=FOOTER_OUTPUT;
        else if(phase==FOOTER_SAVED && (command=='H'||command=='f') &&
                distance==s->footer_guest_rows && s->parameters[1]<=1)
            s->footer=FOOTER_PAINT;
        else if(phase==FOOTER_SAVED && command=='r' &&
                distance==1 && (!margin || margin==s->rows || (mode==0 && margin==s->footer_guest_rows)))
            s->footer=FOOTER_RELEASE;
        else if(phase==FOOTER_RELEASE_RETURN && command=='A' &&
                distance==1 && (s->row>0 || s->rows==2) && !s->column)
            s->footer=FOOTER_RELEASE_UP;
        else if(phase==FOOTER_RELEASE_UP && command=='J' && mode==0 &&
                !s->column && s->top==0 && s->bottom==s->rows-1 &&
                !s->origin && !s->insert && s->autowrap &&
                s->background==ELITE_DEFAULT_COLOR && !(s->attributes&ELITE_INVERSE))
            footer_erase=true;
        else if(command!='s' && command!='u')s->footer=FOOTER_NONE;
    }
    if(command=='g') {
        if(mode==0) s->tab_stops[s->column]=false;
        else if(mode==3) memset(s->tab_stops,0,sizeof(s->tab_stops));
        return;
    }
    size_t line = (size_t)s->row * s->columns;
    size_t cursor = line + s->column;
    size_t count = (size_t)s->rows * s->columns;
    /* Addressed editing may make physical layout significant. Keep the
     * existing clip policy rather than guessing a logical flow. */
    /* Erase-to-end on the current terminal tail is a normal Readline
     * refresh (CR, EL, CR, prompt). It cannot invalidate preceding
     * logical lines when the erased suffix is a default blank region. */
    bool tail_erase=command=='K' && sequential_tail_row(s) &&
        (mode==0 || (mode==2 && independent_tail(s))) &&
        s->background==ELITE_DEFAULT_COLOR && !(s->attributes&ELITE_INVERSE);
    /* Readline horizontal motion and a return to column one on an
     * independent sequential tail preserve its occupied extent. Node's
     * readline.cursorTo(0) uses CHA even when a progress spinner has
     * already written a glyph and bracketed paste is disabled.
     * Only the current independent row is eligible: vertical/addressed
     * layouts, wrapped continuations and alternate screens stay conservative. */
    bool tail_motion=(readline_tail(s) &&
        (command=='C' || command=='a' || command=='D' || command=='G' || command=='`')) ||
        (independent_tail(s) && distance==1 &&
         (command=='G' || command=='`'));
    /* Relative vertical motion alone does not edit any row. Preserve the
     * proof only while the cursor makes an unmodified excursion from the
     * independent Readline tail; all other addressed layouts stay fixed. */
    bool input_motion=false;
    if(s->parameter_count==1 && s->input_region.active && !s->wrap) {
        unsigned target_row=s->row,target_col=s->column;
        if(command=='A')target_row-=min(target_row,distance);
        else if(command=='B')target_row=min(s->rows-1,target_row+distance);
        else if(command=='C')target_col=min(s->columns-1,target_col+distance);
        else if(command=='D')target_col-=min(target_col,distance);
        /* Readline returns to column zero and walks across the prompt
         * before repainting its input. Cursor motion does not edit cells.
         * Writes still check the actual column against the edit region. */
        unsigned proof_col=target_col;
        if(s->input_region.repainting && (command=='C'||command=='D') &&
           target_row==s->input_region.row && proof_col<s->input_region.column)
            proof_col=s->input_region.column;
        if((command=='A'||command=='B'||command=='C'||command=='D') &&
           input_region_at(s,target_row,proof_col)) {
            input_motion=true;
            s->input_region.repainting=true;
        }
    }
    if(!input_motion && command=='A' && s->parameter_count==1 && readline_tail(s) &&
       !s->wrap && s->row>0) {
        s->cursor_excursion=true;
        s->excursion_row=s->row;
        s->excursion_column=s->column;
    }
    if (command!='m' && !(command=='J' && mode==3) && !tail_erase && !tail_motion && !input_motion) {
        s->linear=false;
        s->input_region=(struct elite_reflow_edit_region){0};
    }
    switch (command) {
        case 'A': case 'F': {
            unsigned top = s->row >= s->top ? s->top : 0;
            s->row -= min(s->row - top, distance);
            if (command == 'F') s->column = 0;
            break;
        }
        case 'B': case 'E': case 'e': {
            unsigned bottom = s->row <= s->bottom ? s->bottom : s->rows - 1;
            s->row = min(s->row + distance, bottom);
            if (command == 'E') s->column = 0;
            break;
        }
        case 'C': case 'a': s->column = min(s->column + distance, s->columns - 1); break;
        case 'D': s->column -= min(s->column, distance); break;
        case 'I': move_tabs(s,distance,false); break;
        case 'Z': move_tabs(s,distance,true); break;
        case 'G': case '`': s->column = min(distance - 1, s->columns - 1); break;
        case 'd':
            s->row = s->origin ? min(s->top + distance - 1, s->bottom)
                              : min(distance - 1, s->rows - 1);
            if(s->footer==FOOTER_NONE)fixed_row(s,s->row);
            break;
        case 'H': case 'f': {
            unsigned column = s->parameters[1];
            s->row = s->footer==FOOTER_PAINT ? s->rows-1 :
                (s->origin ? min(s->top + distance - 1, s->bottom) : min(distance - 1, s->rows - 1));
            s->column = min(column ? column - 1 : 0, s->columns - 1);
            if(s->footer==FOOTER_NONE)fixed_row(s,s->row);
            break;
        }
        case 'r': {
            unsigned top = distance - 1;
            unsigned bottom = s->parameters[1] ? s->parameters[1] - 1 : s->rows - 1;
            if(s->footer==FOOTER_ENTER)bottom=s->rows-2;
            else if(s->footer==FOOTER_RELEASE)bottom=s->rows-1;
            /* Only a recognized footer can reserve the second row of a
             * two-row screen. Its one scrolling row still feeds history. */
            bool single_row_footer=s->footer==FOOTER_ENTER && s->rows==2 &&
                top==0 && bottom==0;
            if ((top >= bottom && !single_row_footer) || bottom >= s->rows) return;
            s->top = top;
            s->bottom = bottom;
            home_cursor(s);
            return;
        }
        case '@': edit_chars(s, distance, true); break;
        case 'P': edit_chars(s, distance, false); break;
        case 'X': fixed_row(s,s->row);erase(s, cursor, cursor + min(distance, s->columns - s->column)); break;
        case 'L': case 'M':
            if (s->row >= s->top && s->row <= s->bottom) {
                fixed_range(s,s->row,s->bottom);
                scroll(s, s->row, s->bottom, distance, command == 'L');
                fixed_range(s,s->row,s->bottom);
            }
            break;
        case 'S': case 'T':
            fixed_range(s,s->top,s->bottom);
            scroll(s,s->top,s->bottom,distance,command=='T');
            fixed_range(s,s->top,s->bottom);break;
        case 's': save_cursor(s); return;
        case 'u': restore_cursor(s); return;
        case 'h': case 'l':
            for (unsigned i = 0; i < s->parameter_count; ++i)
                if (s->parameters[i] == 4) s->insert = command == 'h';
            return;
        case 'J':
            if (mode == 0) {
                erase(s, cursor, count);
                if(!footer_erase) {
                    fixed_row(s,s->row);
                    memset(s->meta+s->row+1,0,(s->rows-s->row-1)*sizeof(s->meta[0]));
                }
                if(footer_erase) {
                    memset(s->meta+s->row,0,(s->rows-s->row)*sizeof(s->meta[0]));
                    if(s->row)s->meta[s->row-1].soft=false;
                    s->linear=true;
                    s->footer=FOOTER_NONE;
                }
            }
            if (mode == 1) {
                erase(s,0,cursor+1);
                memset(s->meta,0,s->row*sizeof(s->meta[0]));
                fixed_row(s,s->row);
            }
            if (mode == 2) {
                erase(s,0,count);
                memset(s->meta,0,sizeof(s->meta));
                /* A home-position clear with no older transcript is a new,
                 * unambiguous sequential screen, even after addressed edits. */
                if(!s->alternate_active && !s->history_count && !s->row && !s->column &&
                   !s->origin && !s->insert && s->autowrap && s->top==0 &&
                   s->bottom==s->rows-1 && s->background==ELITE_DEFAULT_COLOR &&
                   !(s->attributes&ELITE_INVERSE))
                    s->linear=true;
            }
            if (mode == 3 && !s->alternate_active) {
                history_clear(s);
                /* ncurses clear emits CUP, ED2, ED3. ED2 could not restore
                 * linear mode while old history existed. ED3 completes
                 * that reset only if the primary viewport is actually
                 * blank and the cursor/modes describe a fresh screen. */
                if(!s->linear && !s->row && !s->column && !s->origin &&
                   !s->insert && s->autowrap && !s->top &&
                   s->bottom==s->rows-1 && s->background==ELITE_DEFAULT_COLOR &&
                   !(s->attributes&ELITE_INVERSE)) {
                    bool empty=true;
                    for(size_t i=0;i<count;++i) {
                        const struct elite_cell *cell=&s->cells[i];
                        if(cell->codepoint!=' ' || cell->width!=1 || cell->mark_count ||
                           cell->background!=ELITE_DEFAULT_COLOR || cell->attributes) {
                            empty=false;
                            break;
                        }
                    }
                    if(empty) {
                        memset(s->meta,0,sizeof(s->meta));
                        s->linear=true;
                        s->last_valid=s->pending_joiner=false;
                    }
                }
            }
            break;
        case 'K':
            if(!tail_erase&&s->footer==FOOTER_NONE)fixed_row(s,s->row);
            if (mode == 0) {
                unsigned retained=s->column;
                if(retained && s->cells[cursor].width==0) --retained;
                erase(s, cursor, line + s->columns);
                if(tail_erase) s->meta[s->row].used=min(s->meta[s->row].used,retained);
            }
            if (mode == 1) erase(s, line, cursor + 1);
            if (mode == 2) {
                erase(s, line, line + s->columns);
                if(tail_erase) s->meta[s->row].used=0;
            }
            break;
        case 'm': colors(s); return;
        default: return;
    }
    if((tail_motion||input_motion) && s->cells[(size_t)s->row*s->columns+s->column].width==0) {
        s->linear=false;
        s->input_region=(struct elite_reflow_edit_region){0};
    }
    if(s->cursor_excursion && (command=='A' || command=='B')) {
        if(s->row==s->excursion_row && s->column==s->excursion_column) {
            s->linear=true;
            s->cursor_excursion=false;
        } else if(s->row>s->excursion_row) s->cursor_excursion=false;
    }
    s->wrap = false;
}

static void control(struct elite_screen *s, uint8_t byte) {
    s->last_valid=s->pending_joiner=false;
    if(s->footer!=FOOTER_NONE && byte!=0x1b &&
       !(s->footer==FOOTER_OUTPUT && (byte=='\r'||byte=='\n')))
        s->footer=FOOTER_NONE;
    switch (byte) {
        case 0x1b: s->state = ESCAPE; break;
        case '\r': s->column = 0; s->wrap = false; break;
        case '\n': case '\v': case '\f': line_feed(s); break;
        case '\b':
            if(!readline_tail(s) &&
               !(s->input_region.repainting && s->column>0 &&
                 input_region_at(s,s->row,s->column-1))) {
                s->linear=false;
                s->input_region=(struct elite_reflow_edit_region){0};
            }
            if (s->column) s->column--;
            if(s->cells[(size_t)s->row*s->columns+s->column].width==0) s->linear=false;
            s->wrap = false;
            break;
        case '\t': move_tabs(s,1,false); break;
        case 0x0e: s->use_g1=true; break;
        case 0x0f: s->use_g1=false; break;
    }
}

static bool parse_escape(struct elite_screen *s, uint8_t byte) {
    if(s->footer==FOOTER_PREPARE &&
       ((s->state==ESCAPE && byte!='[' && byte!=0x1b) ||
        (s->state==CSI && (byte==0x18 || byte==0x1a))))
        s->footer=FOOTER_NONE;
    switch (s->state) {
        case TEXT: return false;
        case ESCAPE:
            if (byte == '[') {
                memset(s->parameters, 0, sizeof(s->parameters));
                s->parameter_count = 1;
                s->ignore_csi = false;
                s->private_csi = false;
                s->csi_parameter_started = false;
                s->state = CSI;
            } else if (byte == ']' || byte == 'P' || byte == '_' || byte == '^' || byte == 'X') {
                s->osc = byte == ']';
                s->state = CONTROL_STRING;
            } else if (byte >= 0x20 && byte <= 0x2f) {
                s->escape_intermediate=byte;
                s->state = ESCAPE_INTERMEDIATE;
            } else if (byte == 0x18 || byte == 0x1a) s->state = TEXT;
            else if (byte < 0x20) control(s, byte);
            else {
                if(byte!='7' && byte!='8')s->footer=FOOTER_NONE;
                if (byte == 'D') line_feed(s);
                else if (byte == 'E') { s->column = 0; line_feed(s); }
                else if (byte == 'M') reverse_index(s);
                else if (byte == 'H') s->tab_stops[s->column]=true;
                else if (byte == '=') s->application_keypad=true;
                else if (byte == '>') s->application_keypad=false;
                else if (byte == '7') save_cursor(s);
                else if (byte == '8') restore_cursor(s);
                s->state = TEXT;
            }
            break;
        case ESCAPE_INTERMEDIATE:
            if (byte == 0x1b) s->state = ESCAPE;
            else if (byte == 0x18 || byte == 0x1a) s->state = TEXT;
            else if (byte < 0x20) control(s, byte);
            else if (byte>=0x20 && byte<=0x2f) s->escape_intermediate=0;
            else if (byte >= 0x30) {
                if(byte=='0' || byte=='B') {
                    if(s->escape_intermediate=='(') s->g0_graphics=byte=='0';
                    if(s->escape_intermediate==')') s->g1_graphics=byte=='0';
                }
                s->state=TEXT;
            }
            break;
        case CSI:
            if (byte == 0x1b) s->state = ESCAPE;
            else if (byte == 0x18 || byte == 0x1a) s->state = TEXT;
            else if (byte < 0x20) control(s, byte);
            else if (byte >= 0x40 && byte <= 0x7e) {
                dispatch_csi(s, byte);
                s->state = TEXT;
            } else if (!s->ignore_csi) {
                if (byte == '?' && !s->private_csi && !s->csi_parameter_started) {
                    s->private_csi = true;
                } else if (byte >= '0' && byte <= '9') {
                    s->csi_parameter_started = true;
                    unsigned *parameter = &s->parameters[s->parameter_count - 1];
                    *parameter = min(*parameter * 10 + byte - '0', PARAMETER_MAX);
                } else if (byte == ';' && s->parameter_count < PARAMETER_LIMIT) {
                    s->csi_parameter_started = true;
                    s->parameter_count++;
                } else s->ignore_csi = true;
            }
            break;
        case CONTROL_STRING:
            if ((s->osc && byte == 7) || byte == 0x18 || byte == 0x1a) s->state = TEXT;
            else if (byte == 0x1b) s->state = CONTROL_STRING_ESCAPE;
            break;
        case CONTROL_STRING_ESCAPE:
            if (byte == '\\' || (s->osc && byte == 7) || byte == 0x18 || byte == 0x1a) s->state = TEXT;
            else if (byte != 0x1b) s->state = CONTROL_STRING;
            break;
    }
    return true;
}

static void feed_byte(struct elite_screen *s, uint8_t byte) {
    /* Only complete, ordinary CSI A/B sequences may extend an excursion.
     * Reject everything else before parsing, including partial UTF-8,
     * mode changes, edits, CR, other ESC commands and private CSI. */
    if(s->cursor_excursion) {
        bool motion=(s->state==TEXT && byte==0x1b) ||
            (s->state==ESCAPE && byte=='[') ||
            (s->state==CSI && !s->ignore_csi && !s->private_csi &&
             s->parameter_count==1 && ((byte>='0' && byte<='9') || byte=='A' || byte=='B'));
        if(!motion || s->continuation) s->cursor_excursion=false;
    }
    if (s->continuation) {
        if (byte >= s->continuation_low && byte <= s->continuation_high) {
            s->unicode = (s->unicode << 6) | (byte & 0x3f);
            s->continuation_low=0x80;
            s->continuation_high=0xbf;
            if (--s->continuation == 0) {
                uint32_t value = s->unicode;
                bool invalid = value < s->minimum || value > 0x10ffff ||
                    (value >= 0xd800 && value <= 0xdfff);
                put(s, invalid ? 0xfffd : value);
            }
            return;
        }
        /* Replace the valid prefix and reprocess the offending byte. */
        s->continuation = 0;
        put(s, 0xfffd);
    }
    if (parse_escape(s, byte)) return;
    if (byte < 0x20 || byte == 0x7f) control(s, byte);
    else if (byte < 0x80) put(s, graphic_codepoint(s,byte));
    else if (byte >= 0xc2 && byte <= 0xdf) {
        s->unicode = byte & 0x1f;
        s->minimum = 0x80;
        s->continuation = 1;
        s->continuation_low=0x80; s->continuation_high=0xbf;
    } else if (byte >= 0xe0 && byte <= 0xef) {
        s->unicode = byte & 0x0f;
        s->minimum = 0x800;
        s->continuation = 2;
        s->continuation_low=byte==0xe0?0xa0:0x80;
        s->continuation_high=byte==0xed?0x9f:0xbf;
    } else if (byte >= 0xf0 && byte <= 0xf4) {
        s->unicode = byte & 0x07;
        s->minimum = 0x10000;
        s->continuation = 3;
        s->continuation_low=byte==0xf0?0x90:0x80;
        s->continuation_high=byte==0xf4?0x8f:0xbf;
    } else put(s, 0xfffd);
}

void elite_screen_feed(struct elite_screen *s, const uint8_t *bytes, size_t length) {
    for (size_t i = 0; i < length; i++) feed_byte(s, bytes[i]);
}

/* End of a natural output stream: a truncated UTF-8 prefix is visible once.
 * Incomplete escape/control strings are discarded, never printed or replayed. */
void elite_screen_finish(struct elite_screen *s) {
    if (!s) return;
    s->cursor_excursion=false;
    if (s->continuation) {
        s->continuation=0;
        put(s,0xfffd);
    }
    s->pending_joiner=false;
    s->state=TEXT;
}

