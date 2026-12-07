package com.terminal.elite.engine;

import java.nio.charset.StandardCharsets;
import java.util.concurrent.TimeUnit;

public final class HistoryBridgeSmoke {
    private static final String[] ENV={"PATH=/usr/bin:/bin","TERM=xterm"};
    private static void check(boolean ok,String msg) { if(!ok) throw new AssertionError(msg); }
    private static byte[] bytes(String s) { return s.getBytes(StandardCharsets.UTF_8); }
    private static void waitFor(java.util.function.BooleanSupplier condition,String label) throws Exception {
        long deadline=System.nanoTime()+TimeUnit.SECONDS.toNanos(5);
        while(!condition.getAsBoolean() && System.nanoTime()<deadline) Thread.sleep(5);
        check(condition.getAsBoolean(),label);
    }
    private static void drain(NativeSession s) throws Exception {
        for(int i=0;i<50;i++) if(s.poll(100)==NativeSession.EOF) return;
        throw new AssertionError("EOF missing");
    }
    private static void nativeBridge() throws Exception {
        NativeSession s=NativeSession.open("/bin/sh",new String[]{"sh","-c",
            "printf '\\033[31mAAAA\\033[0m\\nBBBB\\nCCCC\\n'"},
            ENV,"/",2,4);
        try {
            drain(s);
            long info=s.historyInfo();
            int[] h=s.historySnapshot();
            check((int)info==2 && h[0]==2 && h[1]==4 && h.length==2+2*4*NativeSession.CELL_FIELDS+2,"native metadata");
            check(h[2]=='A' && h[3]==1 && h[2+4*NativeSession.CELL_FIELDS]=='B',"ordered history and color");
            h[2]='X';
            check(s.historySnapshot()[2]=='A',"independent copy");
            check(s.snapshot().length==5+2*4*NativeSession.CELL_FIELDS+2,"snapshot protocol v5");
        } finally {s.close();}
        try {s.historySnapshot();throw new AssertionError("closed history accepted");}
        catch(IllegalStateException expected) {}
    }
    private static void unicodeBridge() throws Exception {
        String command="printf 'e\\314\\201\\344\\270\\255\\nX\\nY\\n'";
        NativeSession s=NativeSession.open("/bin/sh",new String[]{"sh","-c",command},ENV,"/",2,8);
        try {
            drain(s);
            int[] h=s.historySnapshot();
            check(h[0]==2 && h[1]==8,"Unicode history dimensions");
            check(h[2]=='e' && h[5]==1 && h[6]==0x301,"combining through JNI");
            int wide=2+NativeSession.CELL_FIELDS;
            check(h[wide]==0x4e2d && h[wide+3]==2 &&
                h[wide+NativeSession.CELL_FIELDS+3]==0,"wide through JNI");
        } finally {s.close();}
        SessionController controller=new SessionController("/bin/sh",new String[]{"sh","-c",command},ENV,"/",2,8);
        try {
            check(controller.awaitTermination(5000),"Unicode history exit");
            check(controller.state()==SessionController.State.EXITED,"Unicode controller exit");
            SessionController.HistoryFrame h=controller.historyFrame();
            check(h!=null && h.historyRows()==2 && h.codepoint(2,0,0)=='e' &&
                h.mark(2,0,0,0)==0x301 && h.width(2,0,1)==2 &&
                h.width(2,0,2)==0,"Unicode history frame");
        } finally {controller.close();}
    }
    private static void sgrBridge() throws Exception {
        String command="printf '\\033[38;2;12;34;56;48;5;200;1;4mA\\033[0m\\nB\\nC'";
        SessionController c=new SessionController("/bin/sh",new String[]{"sh","-c",command},ENV,"/",2,8);
        try {
            check(c.awaitTermination(5000),"SGR exit");
            check(c.state()==SessionController.State.EXITED,"SGR state");
            SessionController.HistoryFrame h=c.historyFrame();
            check(h!=null && h.historyRows()==1,"SGR history");
            check(h.codepoint(1,0,0)=='A' && h.foreground(1,0,0)==(TerminalPalette.RGB|0x0c2238) &&
                h.background(1,0,0)==201 && h.attributes(1,0,0)==(TerminalPalette.BOLD|TerminalPalette.UNDERLINE),"SGR history data");
            check(c.frame().attributes(0,0)==0,"SGR reset");
        } finally {c.close();}
    }
    private static void controller() throws Exception {
        String command="stty -echo; printf 'AAAA\\nBBBB\\nCCCC\\n'; read x; "+
            "printf '\\033[?1049hALT'; read x; printf '\\033[?1049l'; read x; "+
            "printf '\\033[3J\\033[2J\\033[HDDDD\\nEEEE\\nFFFF\\n'; read x";
        SessionController s=new SessionController("/bin/sh",new String[]{"sh","-c",command},ENV,"/",2,4);
        try {
            waitFor(()->s.frame()!=null && s.frame().historyRows()==2,"initial history");
            long r=s.requestHistory();
            waitFor(()->s.historyFrame()!=null && s.historyFrame().request()>=r,"capture");
            SessionController.HistoryFrame first=s.historyFrame();
            check(first.compatible(s.frame()),"compatible capture");
            check(first.codepoint(2,0,0)=='A' && first.codepoint(1,0,0)=='B',"older viewport");
            check(first.codepoint(0,0,0)=='C',"live part");
            try {first.codepoint(3,0,0);throw new AssertionError("out-of-range history");}
            catch(IndexOutOfBoundsException expected) {}
            check(s.send(bytes("x\n")),"alternate input");
            waitFor(()->s.frame().historyRows()==0 && !first.compatible(s.frame()),"alternate invalidation");
            waitFor(()->s.historyFrame()==null,"alternate removes cached capture");
            check(s.send(bytes("x\n")),"leave alternate");
            waitFor(()->s.frame().historyRows()==2,"restore primary");
            check(s.send(bytes("x\n")),"clear input");
            waitFor(()->s.frame().codepoint(0,0)=='F' && s.frame().historyRows()==2,"clear and new output");
            long r2=s.requestHistory();
            waitFor(()->s.historyFrame()!=null && s.historyFrame().request()>=r2,"second capture");
            SessionController.HistoryFrame second=s.historyFrame();
            check(second.codepoint(2,0,0)=='D' && second.codepoint(1,0,0)=='E',"cleared old history");
            check(first.codepoint(2,0,0)=='A',"snapshot remains immutable");
            check(s.resize(2,6),"resize accepted");
            waitFor(()->s.frame().columns()==6 && !second.compatible(s.frame()),"resize invalidation");
            check(s.send(bytes("x\n")),"exit input");
            check(s.awaitTermination(5000),"natural exit");
            check(s.state()==SessionController.State.EXITED,"exit state "+s.failure());
            SessionController.HistoryFrame last=s.historyFrame();
            check(last!=null && last.columns()==6 && last.compatible(s.frame()),"final capture");
            check(s.requestHistory()>0,"final capture request");
            check(last.codepoint(last.historyRows(),0,0)=='D',"final history after native close");
        } finally {s.close();}
        check(s.historyFrame()==null,"explicit close clears controller reference");
    }
    /* Exercise the expanded native/JNI budget with all eight workers.
     * More than the former 2 MiB must be exported without rejecting
     * the history frame, changing its order or mixing session output. */
    private static void expandedHistory() throws Exception {
        SessionController[] sessions=new SessionController[8];
        try {
            for(int i=0;i<sessions.length;i++)
                sessions[i]=new SessionController("/bin/sh",new String[]{"sh","-c",
                    "i=0; while [ \"$i\" -lt 2200 ]; do printf 'S"+i+"_%04d_ABCDEFGHIJKLMNOPQRSTUVWXYZ_FIM\\n' \"$i\"; i=$((i+1)); done"},
                    ENV,"/",17,88);
            for(int i=0;i<sessions.length;i++) {
                SessionController s=sessions[i];
                check(s.awaitTermination(15000)&&s.state()==SessionController.State.EXITED,
                    "expanded history exit "+s.failure());
                SessionController.HistoryFrame h=s.historyFrame();
                check(h!=null&&h.historyRows()==1833&&h.columns()==88,"expanded history dimensions");
                String oldest=String.format("S%d_%04d_ABCDEFGHIJKLMNOPQRSTUVWXYZ_FIM",i,351);
                String newest=String.format("S%d_%04d_ABCDEFGHIJKLMNOPQRSTUVWXYZ_FIM",i,2199);
                for(int c=0;c<oldest.length();c++)
                    check(h.codepoint(1833,0,c)==oldest.charAt(c),"expanded history oldest "+i+" cell "+c);
                for(int c=0;c<newest.length();c++)
                    check(h.codepoint(0,15,c)==newest.charAt(c),"expanded history newest "+i+" cell "+c);
                TerminalSelection all=new TerminalSelection(TerminalSelection.document(s.frame(),h),0,0);
                all.selectAll();
                StringBuilder expected=new StringBuilder();
                for(int n=351;n<=2199;n++){
                    if(n>351)expected.append('\n');
                    expected.append(String.format(java.util.Locale.ROOT,"S%d_%04d_ABCDEFGHIJKLMNOPQRSTUVWXYZ_FIM",i,n));
                }
                check(all.text().equals(expected.toString()),"expanded full document exact "+i);
            }
        } finally {
            for(SessionController s:sessions)if(s!=null)s.close();
            for(SessionController s:sessions)if(s!=null)check(s.awaitTermination(5000),"worker cleanup");
        }
        System.out.println("HISTORY_8M_JNI_8_SESSIONS_OK");
    }
    private static void configurableHistory() throws Exception {
        SessionController c=new SessionController("/bin/sh",new String[]{"sh","-c",
            "stty -echo; read x; i=0; while [ $i -lt 250 ]; do printf 'R%03d\\n' $i; i=$((i+1)); done; read x; i=250; while [ $i -lt 500 ]; do printf 'R%03d\\n' $i; i=$((i+1)); done; read x"},ENV,"/",4,20);
        try{
            waitFor(()->c.state()==SessionController.State.RUNNING&&c.frame()!=null,"configurable ready");
            check(c.setHistoryLines(100),"limit request");
            check(c.send(bytes("x\n")),"start first burst");
            waitFor(()->c.frame().historyRows()==100&&c.frame().codepoint(2,3)=='9',"first burst");
            long request=c.requestHistory();
            waitFor(()->c.historyFrame()!=null&&c.historyFrame().request()>=request,"limited capture");
            check(c.historyFrame().historyRows()==100,"limited count");
            check(c.setHistoryLines(400),"increase limit");
            check(c.send(bytes("x\n")),"start second burst");
            waitFor(()->c.frame().historyRows()==350,"expanded count");
            check(c.setHistoryLines(150),"lower limit");
            waitFor(()->c.frame().historyRows()==150,"trim live");
            check(c.send(bytes("x\n")),"exit");
            check(c.awaitTermination(5000)&&c.state()==SessionController.State.EXITED,"configurable exit");
        }finally{c.close();}
        System.out.println("ELITE_HISTORY_CONFIGURABLE_OK");
    }
    public static void main(String[] args) throws Exception {
        nativeBridge();unicodeBridge();sgrBridge();controller();expandedHistory();configurableHistory();
        System.out.println("History bridge: metadata, immutable snapshots, viewports, alternate/clear/resize invalidation, natural exit and explicit close passed.");
    }
}
