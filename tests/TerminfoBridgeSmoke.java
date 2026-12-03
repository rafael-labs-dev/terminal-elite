package com.terminal.elite.engine;

import java.nio.file.Paths;
import java.util.concurrent.TimeUnit;
import java.util.function.BooleanSupplier;

public final class TerminfoBridgeSmoke {
    private static void check(boolean ok,String msg) {
        if(!ok) throw new AssertionError(msg);
    }
    private static void waitFor(BooleanSupplier ready,String msg) throws Exception {
        long deadline=System.nanoTime()+TimeUnit.SECONDS.toNanos(5);
        while(!ready.getAsBoolean() && System.nanoTime()<deadline) Thread.sleep(5);
        check(ready.getAsBoolean(),msg);
    }
    private static boolean text(SessionController.Frame f,int row,int col,String text) {
        if(f==null || row>=f.rows() || col+text.length()>f.columns()) return false;
        for(int i=0;i<text.length();i++) if(f.codepoint(row,col+i)!=text.charAt(i)) return false;
        return true;
    }
    public static void main(String[] args) throws Exception {
        if(args.length!=2) throw new IllegalArgumentException("terminfo directory and fixture path");
        String[] env={"PATH=/usr/bin:/bin","TERM=terminal-elite","TERMINFO="+Paths.get(args[0]).toAbsolutePath(),
                      "LC_ALL=C","PYTHONDONTWRITEBYTECODE=1"};
        SessionController s=new SessionController("/usr/bin/python3",new String[]{"python3",Paths.get(args[1]).toAbsolutePath().toString()},env,"/tmp",8,40);
        try {
            waitFor(()->s.frame()!=null && s.frame().applicationCursor() && text(s.frame(),1,2,"ELITE READY"),"ncurses startup");
            SessionController.Frame f=s.frame();
            check(f.foreground(1,2)==197 && f.background(1,2)==18 &&
                (f.attributes(1,2)&TerminalPalette.BOLD)!=0,"ncurses styles");
            check(f.codepoint(5,2)==0x250c && f.codepoint(5,3)==0x2500 &&
                f.codepoint(5,4)==0x2510 && f.codepoint(6,2)==0x2502,"ncurses DEC borders");
            TerminalInput.Key[] keys={TerminalInput.Key.UP,TerminalInput.Key.F1,TerminalInput.Key.F12,TerminalInput.Key.HOME};
            for(int i=0;i<keys.length;i++) {
                final String marker="PASS "+(i+1);
                check(s.send(TerminalInput.key(keys[i],s.frame().applicationCursor(),false,false,false)),"send "+keys[i]);
                waitFor(()->text(s.frame(),3,2,marker),"ncurses "+marker);
            }
            check(s.send(TerminalInput.text("q")),"quit");
            check(s.awaitTermination(5000),"exit timeout");
            check(s.state()==SessionController.State.EXITED && s.exitCode()!=null && s.exitCode()==0,
                "ncurses exit: "+s.exitCode()+" "+s.failure());
            check(!s.frame().applicationCursor(),"restore normal mode");
            check(text(s.frame(),0,0,"ELITE NCURSES OK"),"primary screen restored");
        } finally {s.close();}
        System.out.println("Terminfo bridge: actual ncurses colors, positioning, alternate screen, arrows, F1/F12, Home and exit passed.");
    }
}
