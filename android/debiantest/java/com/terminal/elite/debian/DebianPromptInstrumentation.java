package com.terminal.elite.debian;

import android.app.Activity;
import android.app.Instrumentation;
import android.os.Bundle;
import com.terminal.elite.engine.SessionController;
import com.terminal.elite.engine.TerminalPalette;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.concurrent.TimeUnit;

/** Real guest Bash, terminfo, ls and terminal-cell color proof; isolated APK only. */
public final class DebianPromptInstrumentation extends Instrumentation {
    @Override public void onCreate(Bundle args){super.onCreate(args);start();}
    private static void check(boolean ok,String msg)throws IOException{if(!ok)throw new IOException(msg);}
    private interface Condition{boolean ok();}
    private static void waitFor(Condition c,String message)throws Exception{
        long end=System.nanoTime()+TimeUnit.SECONDS.toNanos(15);
        while(System.nanoTime()<end){if(c.ok())return;Thread.sleep(50);}
        throw new IOException(message);
    }
    private static String row(SessionController.Frame f,int r){
        StringBuilder b=new StringBuilder();
        for(int c=0;c<f.columns();c++)if(f.width(r,c)!=0)b.appendCodePoint(f.codepoint(r,c));
        return b.toString();
    }
    private static int findColor(SessionController.Frame f,String text){
        if(f==null)return -1;
        for(int r=0;r<f.rows();r++){
            String line=row(f,r);int c=line.indexOf(text);
            if(line.trim().equals(text)&&c>=0&&c<f.columns())return f.foreground(r,c);
        }
        return -1;
    }
    private static boolean prompt(SessionController.Frame f,String dir){
        if(f==null)return false;
        for(int r=0;r+1<f.rows();r++)if(row(f,r).trim().equals("╭─ Terminal Elite ◆ "+dir)&&row(f,r+1).startsWith("╰─ ⟫ "))return true;
        return false;
    }
    private static void send(SessionController c,String s)throws IOException{
        check(c.send((s+"\n").getBytes(StandardCharsets.UTF_8)),"PTY input refused");
    }
    private void verifyUserStartup(DebianEnvironment e,Bundle out)throws Exception{
        // Only the disposable audit rootfs is touched, never a real user's HOME.
        java.io.File rc=new java.io.File(e.home(),".bashrc");
        check(rc.getCanonicalFile().equals(rc.getAbsoluteFile()),"Unexpected startup file alias");
        boolean existed=rc.exists();
        check(!existed||rc.isFile(),"Startup fixture must be a regular file");
        byte[] original=existed?java.nio.file.Files.readAllBytes(rc.toPath()):new byte[0];
        String extra="\nexport ELITE_STARTUP_FIXTURE=loaded\nELITE_STARTUP_COUNT=$((${ELITE_STARTUP_COUNT:-0}+1))\nPS1='WRONG_PROMPT'\nalias elite_startup_probe='true'\n";
        try{
            java.nio.file.Files.write(rc.toPath(),extra.getBytes(StandardCharsets.UTF_8),java.nio.file.StandardOpenOption.CREATE,java.nio.file.StandardOpenOption.APPEND);
            DebianEnvironment.Launch l=e.interactive(getTargetContext(),null);
            try(SessionController c=new SessionController(e.executable(),l.argv,e.environment(),e.work().getPath(),30,120)){
                waitFor(()->prompt(c.frame(),"/root"),"Elite prompt not preserved after user startup");
                send(c,"test \"$ELITE_STARTUP_FIXTURE\" = loaded && test \"$ELITE_STARTUP_COUNT\" = 1 && alias elite_startup_probe >/dev/null && printf '\\nELITE_STARTUP_RC_OK\\n'");
                waitFor(()->findColor(c.frame(),"ELITE_STARTUP_RC_OK")>=0&&prompt(c.frame(),"/root"),"User startup not loaded");
                send(c,"test \"$ELITE_STARTUP_COUNT\" = 1 && printf '\\nELITE_STARTUP_ONCE_OK\\n'");
                waitFor(()->findColor(c.frame(),"ELITE_STARTUP_ONCE_OK")>=0&&prompt(c.frame(),"/root"),"Startup repeated or prompt changed");
            }
            out.putString("startup","ELITE_USER_STARTUP_ONCE_PROMPT_OK");
        }finally{
            if(existed)java.nio.file.Files.write(rc.toPath(),original);
            else java.nio.file.Files.deleteIfExists(rc.toPath());
        }
    }
    @Override public void onStart(){
        Bundle out=new Bundle();int status=Activity.RESULT_CANCELED;
        try{
            check("com.terminal.elite.debian.audit".equals(getTargetContext().getPackageName()),"Audit package required");
            DebianEnvironment e=DebianEnvironment.prepare(getTargetContext());
            verifyUserStartup(e,out);
            DebianEnvironment.Launch l=e.interactive(getTargetContext(),null);
            try(SessionController c=new SessionController(e.executable(),l.argv,e.environment(),e.work().getPath(),30,120)){
                waitFor(()->prompt(c.frame(),"/root"),"Root two-line prompt missing");
                send(c,"cd /tmp && test \"$TERM\" = xterm-256color && test \"$COLORTERM\" = truecolor && test -n \"$LS_COLORS\" && test \"$(tput colors)\" = 256 && infocmp \"$TERM\" >/dev/null && alias ls | grep -q -- '--color=auto' && printf '\\nELITE_ENV_COLOR_OK\\n'");
                waitFor(()->prompt(c.frame(),"/tmp")&&findColor(c.frame(),"ELITE_ENV_COLOR_OK")>=0,"Dynamic prompt or guest color environment failed");
                // Use an isolated unique fixture in /tmp, not any user path.
                send(c,"d=$(mktemp -d) && cd \"$d\" && mkdir DIRECTORY_FIXTURE && touch FILE_FIXTURE EXEC_FIXTURE ARCHIVE_FIXTURE.tar.gz && chmod +x EXEC_FIXTURE && ln -s FILE_FIXTURE LINK_FIXTURE && printf '\\033[H\\033[2J' && ls -1");
                waitFor(()->findColor(c.frame(),"ARCHIVE_FIXTURE.tar.gz")>=0&&findColor(c.frame(),"DIRECTORY_FIXTURE")>=0&&findColor(c.frame(),"EXEC_FIXTURE")>=0&&findColor(c.frame(),"LINK_FIXTURE")>=0,"ls output missing");
                SessionController.Frame f=c.frame();
                int directory=findColor(f,"DIRECTORY_FIXTURE"),executable=findColor(f,"EXEC_FIXTURE"),link=findColor(f,"LINK_FIXTURE"),archive=findColor(f,"ARCHIVE_FIXTURE.tar.gz"),plain=findColor(f,"FILE_FIXTURE");
                check(directory==4&&executable==2&&link==6&&archive==1&&plain==16,"Unexpected native dircolors palette codes: "+directory+","+executable+","+link+","+archive+","+plain);
                out.putString("ls","ELITE_NATIVE_LS_COLORS_OK directory="+directory+" executable="+executable+" link="+link+" archive="+archive+" plain="+plain);
                send(c,"printf '\\033[H\\033[2J\\033[31mANSI_RED\\033[0m\\n\\033[38;5;196mINDEXED_RED\\033[0m\\n\\033[38;2;18;52;86mRGB_SAMPLE\\033[0m\\n'");
                waitFor(()->findColor(c.frame(),"RGB_SAMPLE")== (TerminalPalette.RGB|0x123456),"True color frame missing");
                f=c.frame();
                check(findColor(f,"ANSI_RED")==1&&findColor(f,"INDEXED_RED")==197,"ANSI indexed colors missing");
                check(TerminalPalette.color(findColor(f,"RGB_SAMPLE"),true)==0xff123456,"True color rendering mapping");
                out.putString("colors","ELITE_ANSI_16_256_RGB_OK");
                send(c,"cd / && printf '\\033[H\\033[2J'");
                waitFor(()->prompt(c.frame(),"/"),"Prompt not updated after cd");
                f=c.frame();
                check(f.cursorColumn()==5,"Readline cursor column mismatch: "+f.cursorColumn());
                out.putString("prompt","ELITE_DYNAMIC_TWO_LINE_PROMPT_CURSOR_OK");
                out.putString("environment","ELITE_TERM_COLORTERM_TERMINFO_DIRCOLORS_OK");
            }
            DebianAccount.Profile profile=new DebianAccount(getTargetContext(),e).current();
            if(profile!=null&&profile.defaultUser){
                l=e.interactive(getTargetContext(),null,profile);
                try(SessionController c=new SessionController(e.executable(),l.argv,e.environment(),e.work().getPath(),30,120)){
                    waitFor(()->prompt(c.frame(),lHome(profile)),"User home prompt missing");
                    out.putString("user","ELITE_USER_HOME_PROMPT_OK");
                    send(c,"printf '\\033[H\\033[2J'; free -h; rc=$?; printf '\\nELITE_FREE_EXIT_%s\\n' \"$rc\"; if test -r /proc/meminfo; then echo ELITE_MEMINFO_READABLE; else echo ELITE_MEMINFO_UNAVAILABLE; fi");
                    waitFor(()->findColor(c.frame(),"ELITE_MEMINFO_READABLE")>=0||findColor(c.frame(),"ELITE_MEMINFO_UNAVAILABLE")>=0,"free probe did not finish");
                    StringBuilder proof=new StringBuilder();
                    SessionController.Frame memory=c.frame();
                    for(int r=0;r<memory.rows();r++){
                        String line=row(memory,r).trim();
                        if(line.startsWith("ELITE_FREE_EXIT_")||line.startsWith("ELITE_MEMINFO_")
                            ||line.startsWith("Mem:")||line.startsWith("Swap:")||line.startsWith("total")||line.startsWith("bash: free:")||line.startsWith("free:"))
                            proof.append(line).append("\\n");
                    }
                    out.putString("free_probe",proof.toString());
                }
            }
            status=Activity.RESULT_OK;
        }catch(Exception|AssertionError error){out.putString("failure",error.toString());}
        finish(status,out);
    }
    private static String lHome(DebianAccount.Profile p){return p.home?p.guestHome():"/";}
}
