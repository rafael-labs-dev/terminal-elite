#ifndef ELITE_REFLOW_H
#define ELITE_REFLOW_H

#include "elite_screen.h"
#include <string.h>

/*
 * Elite Reflow — logical layout engine, independent of ANSI parser, PTY,
 * JNI, font metrics and Linux distribution. No process-global state.
 * A row is an ordered sequence of complete glyph cells with an explicit
 * continuation bit. The caller decides which physical regions are text.
 * Layout is streamed through bounded scratch storage; the destination
 * owns its allocation, history eviction and commit/rollback.
 */
struct row_meta { unsigned used; bool soft; bool fixed; };

/* A highlighted, contiguous input region may be repainted by Readline
 * without altering its logical text. Relative motion is bounded to the
 * region; earlier completed output is not part of the transaction.
 * This is a provenance record, not a switch enabling arbitrary TUI
 * cursor addressing. Unsupported edits invalidate the proof. */
struct elite_reflow_edit_region {
    bool active,repainting;
    unsigned row,column;
};
static inline bool elite_reflow_edit_contains(
        const struct elite_reflow_edit_region *edit,
        unsigned row,unsigned column,unsigned end_row) {
    return edit->active && row<=end_row &&
        (row>edit->row || (row==edit->row && column>=edit->column));
}
static inline bool elite_reflow_same_glyph(const struct elite_cell *cell,
        uint32_t codepoint,unsigned width) {
    return cell->written && cell->codepoint==codepoint &&
        cell->width==width && !cell->mark_count;
}


struct elite_reflow_source_row {
    const struct elite_cell *cells;
    struct row_meta meta;
};
struct elite_reflow_source {
    void *context;
    bool (*row_at)(void *,size_t,struct elite_reflow_source_row *);
    size_t count;
    size_t live_start;
    unsigned columns;
    size_t cursor_row;
    unsigned cursor_column;
    bool cursor_wrap,autowrap;
    bool has_target;
    size_t target_row;
    unsigned target_column;
};
struct elite_reflow_position {
    size_t row;
    unsigned column;
    bool mapped,wrap;
};
struct elite_reflow_layout {
    size_t count,live_start_row;
    struct elite_reflow_position cursor,target;
};
typedef bool (*elite_reflow_sink)(void *,size_t,const struct elite_cell *,
                                  struct row_meta);

/* The last physical fragment can be edited in place; earlier fragments
 * and unrelated addressed regions are not an implicit part of that edit.
 * Pending autowrap is an append, not an overwrite of the final cell. */
static inline bool elite_reflow_tail(const struct row_meta *meta,unsigned row,
                                    unsigned bottom,bool wrap) {
    if(row>bottom || meta[row].soft)return false;
    for(unsigned r=row+1;r<=bottom;++r)
        if(meta[r].used || meta[r].soft)return false;
    (void)wrap;
    return true;
}

struct elite_reflow_writer {
    struct elite_cell *scratch;
    unsigned width,used;
    size_t row;
    elite_reflow_sink emit;
    void *context;
};
static inline bool elite_reflow_finish_row(struct elite_reflow_writer *w,bool soft) {
    if(w->emit) {
        const struct elite_cell blank={.codepoint=' ',.foreground=ELITE_DEFAULT_COLOR,
            .background=ELITE_DEFAULT_COLOR,.width=1};
        for(unsigned c=w->used;c<w->width;++c)w->scratch[c]=blank;
        if(!w->emit(w->context,w->row,w->scratch,
                    (struct row_meta){.used=w->used,.soft=soft}))return false;
    }
    ++w->row;w->used=0;return true;
}

/* Count and emit use the identical layout algorithm. Each wide cluster
 * is copied atomically and soft continuations never invent spaces.
 * Hard breaks are explicit, including empty rows. Cursor and combining
 * target are mapped from source coordinates to destination coordinates. */
static inline bool elite_reflow_layout_rows(const struct elite_reflow_source *src,
        unsigned width,struct elite_cell *scratch,elite_reflow_sink emit,
        void *context,struct elite_reflow_layout *result) {
    if(!src || !src->row_at || !width || !scratch || !result ||
       !src->count || src->cursor_row>=src->count)return false;
    *result=(struct elite_reflow_layout){0};
    struct elite_reflow_writer w={.scratch=scratch,.width=width,
        .emit=emit,.context=context};
    for(size_t i=0;i<src->count;++i) {
        struct elite_reflow_source_row line;
        if(!src->row_at(src->context,i,&line)||!line.cells)return false;
        /* An addressed row is a local physical region. It cannot join
         * neighboring logical paragraphs or invalidate their layout.
         * Only this row follows physical-grid clipping. */
        if(line.meta.fixed) {
            if(w.used && !elite_reflow_finish_row(&w,false))return false;
            if(i==src->live_start)result->live_start_row=w.row;
            unsigned copy=src->columns<width?src->columns:width;
            if(i==src->cursor_row)
                result->cursor=(struct elite_reflow_position){
                    .row=w.row,.column=src->cursor_column<width?src->cursor_column:width-1,
                    .mapped=true,.wrap=src->cursor_wrap&&width==src->columns};
            if(src->has_target && i==src->target_row && src->target_column<copy &&
               line.cells[src->target_column].width>0 &&
               src->target_column+line.cells[src->target_column].width<=copy)
                result->target=(struct elite_reflow_position){
                    .row=w.row,.column=src->target_column,.mapped=true};
            if(emit) {
                const struct elite_cell blank={.codepoint=' ',.foreground=ELITE_DEFAULT_COLOR,
                    .background=ELITE_DEFAULT_COLOR,.width=1};
                memcpy(w.scratch,line.cells,copy*sizeof(*scratch));
                for(unsigned c=copy;c<width;++c)w.scratch[c]=blank;
                for(unsigned c=0;c<copy;++c) {
                    if(w.scratch[c].width==2) {
                        if(c+1<copy && w.scratch[c+1].width==0)++c;
                        else w.scratch[c]=blank;
                    } else if(w.scratch[c].width!=1)w.scratch[c]=blank;
                }
                if(!emit(context,w.row,w.scratch,
                    (struct row_meta){.used=width,.fixed=true}))return false;
            }
            ++w.row;continue;
        }
        unsigned used=line.meta.used;
        if(i==src->cursor_row && !src->cursor_wrap && src->cursor_column>used)
            used=src->cursor_column;
        if(used>src->columns)return false;
        if(i==src->live_start)
            result->live_start_row=w.row+(w.used==width && used?1U:0U);
        /* Styled trailing blank cells are visible geometry, not padding. */
        for(unsigned c=used;c<src->columns;++c)
            if(line.cells[c].background!=ELITE_DEFAULT_COLOR ||
               (line.cells[c].attributes&ELITE_INVERSE))return false;
        for(unsigned c=0;c<used;) {
            const struct elite_cell *glyph=&line.cells[c];
            unsigned n=glyph->width;
            if(n<1||n>2||n>width||c+n>used ||
               (n==2&&line.cells[c+1].width!=0))return false;
            if(w.used+n>width && !elite_reflow_finish_row(&w,true))return false;
            if(i==src->cursor_row && !src->cursor_wrap &&
               src->cursor_column>=c && src->cursor_column<c+n)
                result->cursor=(struct elite_reflow_position){
                    .row=w.row,.column=w.used+src->cursor_column-c,.mapped=true};
            if(src->has_target && i==src->target_row && c==src->target_column)
                result->target=(struct elite_reflow_position){
                    .row=w.row,.column=w.used,.mapped=true};
            if(emit)memcpy(w.scratch+w.used,glyph,n*sizeof(*glyph));
            w.used+=n;c+=n;
        }
        if(i==src->cursor_row && !result->cursor.mapped)
            result->cursor=(struct elite_reflow_position){
                .row=w.row,.column=w.used<width?w.used:width-1,
                .mapped=true,.wrap=w.used==width&&src->autowrap};
        if(!line.meta.soft || i+1==src->count)
            if(!elite_reflow_finish_row(&w,false))return false;
    }
    result->count=w.row;
    return result->cursor.mapped;
}
#endif
