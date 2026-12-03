package com.terminal.elite.engine;

/** Selection of complete glyphs in a frozen, visible physical-line viewport.
 * Coordinates are inclusive. Join only recorded soft wraps, never guessed ones. */
final class TerminalSelection {
    interface Cells {
        int rows();
        int columns();
        int width(int row,int col);
        int codepoint(int row,int col);
        int mark(int row,int col,int index);
        default int attributes(int row,int col) { return 0; }
        default int rowInfo(int row) { return columns(); }
    }
    private final Cells cells;
    private int anchor;
    private int end;
    TerminalSelection(Cells cells,int row,int col) {
        this.cells=cells;
        anchor=end=index(row,col);
    }
    private int index(int row,int col) {
        if(row<0 || row>=cells.rows() || col<0 || col>=cells.columns())
            throw new IndexOutOfBoundsException("Selection cell");
        if(col>0 && cells.width(row,col)==0) --col;
        return row*cells.columns()+col;
    }
    void extend(int row,int col) { end=index(row,col); }
    int first() { return Math.min(anchor,end); }
    int last() {
        int last=Math.max(anchor,end);
        int col=last%cells.columns();
        return cells.width(last/cells.columns(),col)==2 && col+1<cells.columns()?last+1:last;
    }
    void selectAll(){anchor=0;end=index(cells.rows()-1,cells.columns()-1);}
    void moveStart(int row,int col){int fixed=Math.max(anchor,end);anchor=fixed;end=Math.min(index(row,col),fixed);}
    void moveEnd(int row,int col){int fixed=first();anchor=fixed;end=Math.max(index(row,col),fixed);}
    boolean contains(int row,int col) {
        int i=row*cells.columns()+col;
        return i>=first() && i<=last();
    }
    String text() {
        StringBuilder result=new StringBuilder();
        int columns=cells.columns(), start=first(), finish=last();
        for(int i=start;i<=finish;i++) {
            int row=i/columns,col=i%columns;
            if(i!=start && col==0 && (cells.rowInfo(row-1)&NativeSession.ROW_SOFT_WRAP)==0)
                result.append('\n');
            int info=cells.rowInfo(row);
            // Strip only unoccupied cells in completed physical rows. Written
            // trailing spaces and unknown/addressed layouts retain their extent.
            if(row<finish/columns && col>=(info&NativeSession.ROW_USED_MASK)) continue;
            if(cells.width(row,col)==0) continue;
            // Copy visible text, not SGR-concealed content.
            if((cells.attributes(row,col)&TerminalPalette.CONCEAL)!=0) {
                result.append(' ');
                if(cells.width(row,col)==2) result.append(' ');
                continue;
            }
            append(result,cells.codepoint(row,col));
            for(int k=0;k<NativeSession.MARK_LIMIT;k++) {
                int mark=cells.mark(row,col,k);
                if(mark==0) break;
                append(result,mark);
            }
        }
        return result.toString();
    }
    private static void append(StringBuilder result,int cp) {
        result.appendCodePoint(Character.isValidCodePoint(cp) && !(cp>=0xd800 && cp<=0xdfff) && cp!=0?cp:0xfffd);
    }
    static Cells viewport(final SessionController.Frame frame,final SessionController.HistoryFrame history,final int back) {
        if(frame==null || back<0 || (history==null && back!=0) ||
           (history!=null && (!history.compatible(frame) || back>history.historyRows())))
            throw new IllegalArgumentException("Invalid selection viewport");
        return new Cells() {
            public int rows() { return frame.rows(); }
            public int columns() { return frame.columns(); }
            public int width(int r,int c) { return history==null?frame.width(r,c):history.width(back,r,c); }
            public int codepoint(int r,int c) { return history==null?frame.codepoint(r,c):history.codepoint(back,r,c); }
            public int mark(int r,int c,int i) { return history==null?frame.mark(r,c,i):history.mark(back,r,c,i); }
            public int attributes(int r,int c) { return history==null?frame.attributes(r,c):history.attributes(back,r,c); }
            public int rowInfo(int r) { return history==null?frame.rowInfo(r):history.rowInfo(back,r); }
        };
    }
}
