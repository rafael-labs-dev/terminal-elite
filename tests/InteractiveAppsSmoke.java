package com.terminal.elite.engine;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.concurrent.TimeUnit;
import java.util.function.BooleanSupplier;

public final class InteractiveAppsSmoke {
    private static void check(boolean ok,String msg) { if(!ok) throw new AssertionError(msg); }
    private static String screen(SessionController s) {
        SessionController.Frame f=s.frame();
        if(f==null) return "";
        StringBuilder b=new StringBuilder();
        for(int r=0;r<f.rows();r++) {
            for(int c=0;c<f.columns();c++) {
                int cp=f.codepoint(r,c);
                if(cp>0 && Character.isValidCodePoint(cp)) b.appendCodePoint(cp);
            }
            b.append('\n');
        }
        return b.toString();
    }
    private static void waitFor(SessionController s,BooleanSupplier ready,String msg) throws Exception {
        long end=System.nanoTime()+TimeUnit.SECONDS.toNanos(5);
        while(!ready.getAsBoolean() && System.nanoTime()<end) {
            if(s.state()==SessionController.State.FAILED || s.state()==SessionController.State.EXITED) break;
            Thread.sleep(10);
        }
        check(ready.getAsBoolean(),msg+" state="+s.state()+"\n"+screen(s));
    }
    private static void key(SessionController s,TerminalInput.Key k) {
        SessionController.Frame f=s.frame();
        check(s.send(TerminalInput.key(k,f!=null && f.applicationCursor(),false,false,false)),"send "+k);
    }
    private static void type(SessionController s,String text) {
        check(s.send(TerminalInput.text(text)),"send text");
    }
    private static void exit(SessionController s) throws Exception {
        check(s.awaitTermination(5000),"exit timeout");
        check(s.state()==SessionController.State.EXITED && s.exitCode()!=null && s.exitCode()==0,
            "exit "+s.exitCode()+" "+s.failure()+"\n"+screen(s));
    }
    private static String[] env(Path terminfo,Path work) {
        return new String[]{"PATH=/usr/bin:/bin","TERM=terminal-elite","TERMINFO="+terminfo,
            "HOME="+work,"HISTFILE=/dev/null","INPUTRC=/dev/null","LC_ALL=C",
            "PS1=ELITE> ","PS2=MORE> ","LESSHISTFILE=-","LESSSECURE=1","LESS="};
    }
    private static void bash(Path t,Path work) throws Exception {
        SessionController s=new SessionController("/usr/bin/bash",new String[]{"bash","--noprofile","--norc","-i"},env(t,work),work.toString(),12,60);
        try {
            waitFor(s,()->screen(s).contains("ELITE> "),"bash prompt");
            type(s,"printf '%s\\n' ELITX");
            waitFor(s,()->screen(s).contains("ELITX"),"readline input");
            key(s,TerminalInput.Key.BACKSPACE);
            type(s,"E");
            key(s,TerminalInput.Key.HOME);
            key(s,TerminalInput.Key.END);
            key(s,TerminalInput.Key.ENTER);
            waitFor(s,()->screen(s).contains("\nELITE "),"edited command result");
            key(s,TerminalInput.Key.UP);
            waitFor(s,()->screen(s).contains("ELITE> printf '%s\\n' ELITE"),"history recall");
            check(s.send(TerminalInput.character('u',true,false)),"clear line");
            type(s,"exit");
            key(s,TerminalInput.Key.ENTER);
            exit(s);
        } finally {s.close();}
    }
    private static void less(Path t,Path work) throws Exception {
        Path file=work.resolve("pager.txt");
        StringBuilder lines=new StringBuilder();
        for(int i=1;i<=80;i++) lines.append(String.format(java.util.Locale.ROOT,"LINE %03d sample text%n",i));
        Files.write(file,lines.toString().getBytes(StandardCharsets.US_ASCII));
        SessionController s=new SessionController("/usr/bin/less",new String[]{"less","-N",file.toString()},env(t,work),work.toString(),12,60);
        try {
            waitFor(s,()->screen(s).contains("LINE 001 sample text"),"less first page");
            key(s,TerminalInput.Key.PAGE_DOWN);
            waitFor(s,()->screen(s).contains("LINE 020 sample text"),"less next page");
            type(s,"/LINE 065");
            key(s,TerminalInput.Key.ENTER);
            waitFor(s,()->screen(s).contains("LINE 065 sample text"),"less search");
            type(s,"g");
            waitFor(s,()->screen(s).contains("LINE 001 sample text"),"less top");
            type(s,"q");
            exit(s);
            check(Files.readAllBytes(file).length==lines.length(),"pager input size");
            check(new String(Files.readAllBytes(file),StandardCharsets.US_ASCII).equals(lines.toString()),"pager input unchanged");
        } finally {s.close();}
    }
    private static void editor(Path t,Path work) throws Exception {
        Path file=work.resolve("editor.txt");
        Files.write(file,"original line\n".getBytes(StandardCharsets.US_ASCII));
        SessionController s=new SessionController("/usr/bin/nvim",
            new String[]{"nvim","-u","NONE","-i","NONE","-n","--noplugin",file.toString()},
            env(t,work),work.toString(),12,60);
        try {
            waitFor(s,()->screen(s).contains("original line"),"editor initial content");
            type(s,"Go");
            type(s,"elite saved");
            key(s,TerminalInput.Key.ESCAPE);
            waitFor(s,()->screen(s).contains("elite saved"),"editor changed content");
            type(s,":wq");
            key(s,TerminalInput.Key.ENTER);
            exit(s);
            check(new String(Files.readAllBytes(file),StandardCharsets.US_ASCII)
                .equals("original line\nelite saved\n"),"editor persisted content");
        } finally {s.close();}
    }
    public static void main(String[] args) throws Exception {
        if(args.length!=2) throw new IllegalArgumentException("terminfo and isolated test directory");
        Path t=Paths.get(args[0]).toAbsolutePath(),work=Paths.get(args[1]).toAbsolutePath();
        bash(t,work);
        System.out.println("Bash/Readline: editing, Home/End, history recall and exit passed.");
        less(t,work);
        System.out.println("Less: paging, search, return to top, exit and unchanged input passed.");
        editor(t,work);
        System.out.println("Neovim: open, insert, save, quit and exact file contents passed.");
    }
}
