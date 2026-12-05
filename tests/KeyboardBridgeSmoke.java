package com.terminal.elite.engine;
import java.util.concurrent.TimeUnit;
import java.util.function.BooleanSupplier;

public final class KeyboardBridgeSmoke {
    private static void check(boolean ok,String msg) { if(!ok) throw new AssertionError(msg); }
    private static void waitFor(BooleanSupplier ready,String msg) throws Exception {
        long end=System.nanoTime()+TimeUnit.SECONDS.toNanos(5);
        while(!ready.getAsBoolean() && System.nanoTime()<end) Thread.sleep(5);
        check(ready.getAsBoolean(),msg);
    }
    public static void main(String[] args) throws Exception {
        String command="stty -icanon -echo min 1 time 0; printf '\\033[?1h'; "+
            "a=$(dd bs=1 count=3 2>/dev/null | od -An -tx1 | tr -d ' \\n'); "+
            "[ \"$a\" = 1b4f41 ] || exit 41; printf '\\033[?1l'; "+
            "b=$(dd bs=1 count=3 2>/dev/null | od -An -tx1 | tr -d ' \\n'); "+
            "[ \"$b\" = 1b5b41 ] || exit 42; "+
            "c=$(dd bs=1 count=3 2>/dev/null | od -An -tx1 | tr -d ' \\n'); "+
            "[ \"$c\" = 1b4f51 ] || exit 43; "+
            "d=$(dd bs=1 count=13 2>/dev/null | od -An -v -tx1 | tr -d ' \\n'); "+
            "[ \"$d\" = 6364202e2e2f2f2d2d61613131 ] || exit 44; printf OK";
        String[] env={"PATH=/usr/bin:/bin","TERM=xterm"};
        SessionController s=new SessionController("/bin/sh",new String[]{"sh","-c",command},env,"/",4,40);
        try {
            waitFor(()->s.frame()!=null && s.frame().applicationCursor(),"application mode");
            check(s.send(TerminalInput.key(TerminalInput.Key.UP,s.frame().applicationCursor(),false,false,false)),"application up");
            waitFor(()->s.frame()!=null && !s.frame().applicationCursor(),"normal mode");
            check(s.send(TerminalInput.key(TerminalInput.Key.UP,s.frame().applicationCursor(),false,false,false)),"normal up");
            check(s.send(TerminalInput.key(TerminalInput.Key.F2)),"F2");
            for(char ch:"cd ..//--aa11".toCharArray())
                check(s.send(TerminalInput.character(ch,false,false)),"literal character "+ch);
            check(s.awaitTermination(5000),"exit timeout");
            check(s.state()==SessionController.State.EXITED && s.exitCode()!=null && s.exitCode()==0,"exit "+s.exitCode()+" "+s.failure());
        } finally {s.close();}
        System.out.println("Keyboard bridge: application/normal cursor transitions F2 and consecutive literal characters through real PTY passed.");
    }
}
