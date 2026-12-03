package com.terminal.elite.engine;

/** Original Black Neon defaults and ANSI indexed/direct color decoding. */
public final class TerminalPalette {
    private static final int[] ANSI = {
        0xff101418,0xffd75459,0xff7fc97f,0xffe5c07b,
        0xff68a5e8,0xffbd93e8,0xff50cddc,0xffd7dce2,
        0xff626c78,0xffff7479,0xffa5ed92,0xffffdb90,
        0xff8cbcff,0xffd5afff,0xff8ceaf3,0xfff4f7fa
    };
    public static final int DEFAULT_FOREGROUND=0xffe1e7ed;
    public static final int DEFAULT_BACKGROUND=0xff090e14;
    private TerminalPalette() {}
    public static final int RGB=0x1000000, BOLD=1, FAINT=2, ITALIC=4,
        UNDERLINE=8, INVERSE=16, CONCEAL=32, STRIKE=64;
    public static int color(int code,boolean foreground) {
        if(code>=0 && code<16) return ANSI[code];
        if(code>=RGB && code<=0x1ffffff) return 0xff000000|(code&0xffffff);
        if(code>=17 && code<=256) {
            int index=code-1;
            if(index>=232) {
                int v=8+10*(index-232);
                return rgb(v,v,v);
            }
            int cube=index-16;
            return rgb(level(cube/36),level((cube/6)%6),level(cube%6));
        }
        return foreground?DEFAULT_FOREGROUND:DEFAULT_BACKGROUND;
    }
    private static int level(int n) { return n==0?0:55+40*n; }
    private static int rgb(int r,int g,int b) { return 0xff000000|(r<<16)|(g<<8)|b; }
    public static int background(int fg,int bg,int attrs) {
        return (attrs&INVERSE)!=0?color(fg,true):color(bg,false);
    }
    public static int foreground(int fg,int bg,int attrs) {
        int c=(attrs&INVERSE)!=0?color(bg,false):color(fg,true);
        int back=background(fg,bg,attrs);
        if((attrs&CONCEAL)!=0) return back;
        if((attrs&FAINT)!=0)
            return rgb((((c>>16)&255)+((back>>16)&255))/2,
                       (((c>>8)&255)+((back>>8)&255))/2,((c&255)+(back&255))/2);
        return c;
    }
}
