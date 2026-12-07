package com.terminal.elite.engine;

/** Selection of complete glyphs in a frozen physical-line document.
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
    private Cells cells;
    private int anchor;
    private int end;
    private int tokenStart=-1,tokenEnd=-1;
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
    void selectToken(){
        int columns=cells.columns();
        int row=anchor/columns,left=anchor%columns,right=left;
        if(!tokenCell(row,left))return;
        while(left>0){
            int previous=index(row,left-1)%columns;
            if(!tokenCell(row,previous))break;
            left=previous;
        }
        for(int next=right+cells.width(row,right);next<columns&&tokenCell(row,next);next=right+cells.width(row,right))
            right=next;
        tokenStart=anchor=row*columns+left;
        tokenEnd=end=row*columns+right;
    }
    private boolean tokenCell(int row,int column){
        if(cells.width(row,column)==0||(cells.attributes(row,column)&TerminalPalette.CONCEAL)!=0)return false;
        int cp=cells.codepoint(row,column);
        return cp>0&&!Character.isWhitespace(cp)&&!Character.isSpaceChar(cp)&&"\"'()[]{}<>|;&".indexOf(cp)<0;
    }
    void extend(int row,int col){
        int current=index(row,col);
        if(tokenStart<0){end=current;return;}
        if(current<tokenStart){anchor=tokenEnd;end=current;}
        else{anchor=tokenStart;end=Math.max(tokenEnd,current);}
    }
    int first() { return Math.min(anchor,end); }
    int last() {
        int last=Math.max(anchor,end);
        int col=last%cells.columns();
        return cells.width(last/cells.columns(),col)==2 && col+1<cells.columns()?last+1:last;
    }
    private int used(int row) {
        int info=cells.rowInfo(row);
        return Math.min(cells.columns(),(info&NativeSession.ROW_COPY_VALID)!=0
            ? (info>>>NativeSession.ROW_COPY_SHIFT)&NativeSession.ROW_USED_MASK
            : info&NativeSession.ROW_USED_MASK);
    }
    void selectAll(){
        tokenStart=tokenEnd=-1;anchor=0;
        int row=cells.rows()-1;
        while(row>0&&used(row)==0)row--;
        end=index(row,Math.max(0,used(row)-1));
    }
    // Shift a viewport range into the coherent full-history snapshot.
    void rebase(Cells full,int addedRows){
        if(addedRows<0||full.columns()!=cells.columns()||addedRows+cells.rows()>full.rows())
            throw new IllegalArgumentException("Incompatible selection document");
        int shift=addedRows*cells.columns();
        anchor+=shift;end+=shift;
        if(tokenStart>=0){tokenStart+=shift;tokenEnd+=shift;}
        cells=full;
    }
    void moveStart(int row,int col){tokenStart=-1;int fixed=Math.max(anchor,end);anchor=fixed;end=Math.min(index(row,col),fixed);}
    void moveEnd(int row,int col){tokenStart=-1;int fixed=first();anchor=fixed;end=Math.max(index(row,col),fixed);}
    boolean contains(int row,int col) {
        int i=row*cells.columns()+col;
        return i>=first() && i<=last();
    }
    String text() { return text(first(),last()); }
    boolean isSensitive(String selectedText) {
        if(ClipboardSensitivity.isSensitive(selectedText))return true;
        // Inspect only visible text on selected rows, not unrelated history or hidden cells.
        int columns=cells.columns(), start=(first()/columns)*columns, finish=(last()/columns+1)*columns-1;
        // Fail closed if the bounded contextual scan would be too large.
        if(finish-start+1>65536)return true;
        return ClipboardSensitivity.isSensitive(text(start,finish));
    }
    private String text(int start,int finish) {
        StringBuilder result=new StringBuilder();
        int columns=cells.columns();
        // Ignore unoccupied rows at the end of the range, not intentional
        // blank lines between content. Explicit spaces are in the copy extent.
        while(finish/columns>start/columns && used(finish/columns)==0)
            finish=(finish/columns)*columns-1;
        for(int i=start;i<=finish;i++) {
            int row=i/columns,col=i%columns;
            if(i!=start && col==0 && (cells.rowInfo(row-1)&NativeSession.ROW_SOFT_WRAP)==0)
                result.append('\n');
            if(col>=used(row)) continue;
            if(cells.width(row,col)==0) continue;
            // Copy visible text, not SGR-concealed content.
            if((cells.attributes(row,col)&TerminalPalette.CONCEAL)!=0) {
                result.append(' ');
                if(cells.width(row,col)==2) result.append(' ');
                continue;
            }
            int cp=cells.codepoint(row,col);
            if(cp==0)result.append(' ');else append(result,cp);
            for(int k=0;k<NativeSession.MARK_LIMIT;k++) {
                int mark=cells.mark(row,col,k);
                if(mark==0) break;
                append(result,mark);
            }
        }
        return result.toString();
    }
    private static void append(StringBuilder result,int cp) {
        if(Character.isISOControl(cp))return;
        result.appendCodePoint(Character.isValidCodePoint(cp) && !(cp>=0xd800 && cp<=0xdfff) && cp!=0?cp:0xfffd);
    }
    static Cells document(final SessionController.Frame frame,final SessionController.HistoryFrame history) {
        if(history==null)return viewport(frame,null,0);
        if(!history.compatible(frame))throw new IllegalArgumentException("Invalid selection history");
        final int count=history.historyRows();
        return new Cells(){
            private int back(int r){return Math.max(0,count-r);}
            private int row(int r){return Math.max(0,r-count);}
            public int rows(){return count+history.rows();}
            public int columns(){return history.columns();}
            public int width(int r,int c){return history.width(back(r),row(r),c);}
            public int codepoint(int r,int c){return history.codepoint(back(r),row(r),c);}
            public int mark(int r,int c,int i){return history.mark(back(r),row(r),c,i);}
            public int attributes(int r,int c){return history.attributes(back(r),row(r),c);}
            public int rowInfo(int r){return history.rowInfo(back(r),row(r));}
        };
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
