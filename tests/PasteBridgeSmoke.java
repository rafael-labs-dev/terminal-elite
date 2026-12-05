package com.terminal.elite.engine;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.function.BooleanSupplier;

public final class PasteBridgeSmoke {
    private static void check(boolean ok,String msg) { if(!ok) throw new AssertionError(msg); }
    private static void waitFor(BooleanSupplier ready,String msg) throws Exception {
        long end=System.nanoTime()+TimeUnit.SECONDS.toNanos(5);
        while(!ready.getAsBoolean() && System.nanoTime()<end) Thread.sleep(5);
        check(ready.getAsBoolean(),msg);
    }
    private static void realPty() throws Exception {
        String command="stty -icanon -echo -icrnl min 1 time 0; printf '\\033[?2004h\\033='; "+
            "a=$(dd bs=1 count=15 2>/dev/null | od -An -tx1 | tr -d ' \\n'); "+
            "[ \"$a\" = 1b5b3230307e610a621b5b3230317e ] || exit 51; "+
            "b=$(dd bs=1 count=3 2>/dev/null | od -An -tx1 | tr -d ' \\n'); "+
            "[ \"$b\" = 1b4f72 ] || exit 52; printf '\\033[?2004l\\033>'; "+
            "c=$(dd bs=1 count=1 2>/dev/null); [ \"$c\" = x ] || exit 53; printf OK";
        SessionController s=new SessionController("/bin/sh",new String[]{"sh","-c",command},
            new String[]{"PATH=/usr/bin:/bin","TERM=terminal-elite"},"/tmp",4,40);
        try {
            waitFor(()->s.frame()!=null && s.frame().bracketedPaste() && s.frame().applicationKeypad(),"modes");
            check(s.sendPaste("a\r\nb"),"paste enqueue");
            check(s.send(TerminalInput.keypad('2',true,false)),"keypad enqueue");
            waitFor(()->s.frame()!=null && !s.frame().bracketedPaste() && !s.frame().applicationKeypad(),"normal modes");
            try { s.sendPaste("a\nb"); throw new AssertionError("unbracketed multiline"); } catch(IllegalArgumentException expected) {}
            check(s.sendPaste("x"),"normal paste");
            check(s.awaitTermination(5000),"exit timeout");
            check(s.state()==SessionController.State.EXITED && s.exitCode()==0,"exit "+s.exitCode()+" "+s.failure());
        } finally {s.close();}
    }
    private static void rejectedAfterModeChange() throws Exception {
        CountDownLatch polling=new CountDownLatch(1), allow=new CountDownLatch(1);
        SessionController s=new SessionController(()->new SessionController.Driver() {
            private boolean enabled=true;
            public int poll(int timeout) throws IOException {
                polling.countDown();
                try { if(!allow.await(5,TimeUnit.SECONDS)) throw new IOException("timeout"); }
                catch(InterruptedException e) { throw new IOException(e); }
                enabled=false; return NativeSession.IDLE;
            }
            public int inputModes() { return enabled?NativeSession.MODE_PASTE:0; }
            public int write(byte[] b) { throw new AssertionError("unsafe bytes sent"); }
            public void resize(int r,int c) {}
            public int[] snapshot() { int[] frame=new int[6+NativeSession.CELL_FIELDS]; frame[0]=frame[1]=frame[4]=frame[8]=frame[frame.length-1]=1; frame[5]=' '; frame[6]=frame[7]=16; return frame; }
            public int exitCode() { return -1; }
            public void close() {}
        },1,1);
        try {
            check(polling.await(5,TimeUnit.SECONDS),"poll entered");
            check(s.frame().bracketedPaste(),"initial mode");
            check(s.sendPaste("a\nb"),"queue while enabled");
            allow.countDown();
            waitFor(()->s.rejectedPastes()==1,"stale paste rejected");
            check(s.queuedBytes()==0,"queue accounting");
        } finally {allow.countDown();s.close();check(s.awaitTermination(5000),"close");}
    }
    private static void modeTransition(boolean initiallyEnabled,boolean enabledAfterPoll,boolean zeroFirst,
            String value,String expected,boolean reject) throws Exception {
        CountDownLatch polling=new CountDownLatch(1),allow=new CountDownLatch(1);
        java.io.ByteArrayOutputStream received=new java.io.ByteArrayOutputStream();
        SessionController s=new SessionController(()->new SessionController.Driver() {
            private boolean enabled=initiallyEnabled,firstPoll=true,firstWrite=true;
            public int poll(int timeout) throws IOException {
                if(firstPoll){
                    firstPoll=false;polling.countDown();
                    try {if(!allow.await(5,TimeUnit.SECONDS))throw new IOException("timeout");}
                    catch(InterruptedException e){throw new IOException(e);}
                    if(!zeroFirst)enabled=enabledAfterPoll;
                } else if(zeroFirst&&!firstWrite&&received.size()==0)enabled=enabledAfterPoll;
                return NativeSession.IDLE;
            }
            public int inputModes(){return enabled?NativeSession.MODE_PASTE:0;}
            public int write(byte[] b){
                if(firstWrite&&zeroFirst){firstWrite=false;return 0;}
                firstWrite=false;
                int n=Math.min(b.length,137);
                received.write(b,0,n);return n;
            }
            public void resize(int r,int c){}
            public int[] snapshot(){int[] f=new int[6+NativeSession.CELL_FIELDS]; f[0]=f[1]=f[4]=f[8]=f[f.length-1]=1; f[5]=' '; f[6]=f[7]=16; return f;}
            public int exitCode(){return -1;}
            public void close(){}
        },1,1);
        try{
            check(polling.await(5,TimeUnit.SECONDS),"transition poll");
            check(s.frame().bracketedPaste()==initiallyEnabled,"initial mode");
            check(s.sendPaste(value),"transition enqueue");
            if(!reject)check(s.send(TerminalInput.key(TerminalInput.Key.ENTER)),"enter enqueue");
            allow.countDown();
            waitFor(()->s.queuedBytes()==0,"transition queue drain");
            check(s.rejectedPastes()==(reject?1:0),"transition rejection count");
            check(java.util.Arrays.equals(received.toByteArray(),expected.getBytes(StandardCharsets.UTF_8)),
                "transition/partial-write bytes differ (initial="+initiallyEnabled+", final="+enabledAfterPoll+", retry="+zeroFirst+")");
        }finally{allow.countDown();s.close();check(s.awaitTermination(5000),"transition close");}
    }
    private static void deliveryModes() throws Exception {
        modeTransition(false,true,false,"abc","\033[200~abc\033[201~\r",false);
        modeTransition(true,false,false,"abc","abc\r",false);
        modeTransition(false,true,true,"abc","\033[200~abc\033[201~\r",false);
        modeTransition(true,false,true,"a\nb","",true);
        String large="  "+new String(new char[9000]).replace('\0','x')+"\n\tend\n";
        modeTransition(true,true,false,large,"\033[200~"+large+"\033[201~\r",false);
    }
    private static void realBash(Path terminfo,Path root) throws Exception {
        Path work=Files.createTempDirectory(root,"paste-");
        Path result=work.resolve("paste.txt");
        SessionController s=new SessionController("/usr/bin/bash",
            new String[]{"bash","--noprofile","--norc","-i"},
            new String[]{"PATH=/usr/bin:/bin","TERM=terminal-elite","TERMINFO="+terminfo,
                "HOME="+work,"HISTFILE=/dev/null","INPUTRC=/dev/null","LC_ALL=C","PS1=ELITE> "},
            work.toString(),12,80);
        try {
            waitFor(()->s.frame()!=null && s.frame().bracketedPaste(),"bash bracketed mode");
            String script="printf one > paste.txt\r\ncat >> paste.txt <<'EOF'\r\n  two\r\n\tthree\r\nEOF\r\nprintf four >> paste.txt";
            check(s.sendPaste(script),"bash paste");
            waitFor(()->s.queuedBytes()==0,"paste delivered");
            Thread.sleep(250);
            check(!Files.exists(result),"paste executed before enter");
            check(s.send(TerminalInput.key(TerminalInput.Key.ENTER)),"explicit enter");
            waitFor(()->{
                try { return Files.exists(result) && new String(Files.readAllBytes(result),
                    StandardCharsets.US_ASCII).equals("one  two\n\tthree\nfour"); }
                catch(IOException e) { return false; }
            },"confirmed command result");
            check(s.send(TerminalInput.text("exit\n")),"exit");
            check(s.awaitTermination(5000) && s.state()==SessionController.State.EXITED &&
                s.exitCode()==0,"bash exit");
        } finally {s.close();}
    }
    public static void main(String[] args) throws Exception {
        if(args.length!=2) throw new IllegalArgumentException("terminfo and isolated fixture directory");
        realPty(); rejectedAfterModeChange(); deliveryModes(); realBash(Paths.get(args[0]),Paths.get(args[1]));
        System.out.println("Paste bridge: exact delimiters, keypad mode, live mode transitions, zero/partial writes, large paste, heredoc indentation and Bash explicit-enter protection passed.");
    }
}
