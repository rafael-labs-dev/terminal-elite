package com.terminal.elite.engine;

public final class SelectionSmoke {
    private static void check(boolean ok,String msg) {
        if(!ok) throw new AssertionError(msg);
    }
    private static void fixture() {
        TerminalSelection.Cells cells=new TerminalSelection.Cells() {
            final int[] cp={'A',0x4e2d,0,'e',' ',0x1f680,0,'Z'};
            final int[] w={1,2,0,1,1,2,0,1};
            public int rows() { return 2; }
            public int columns() { return 4; }
            public int width(int r,int c) { return w[r*4+c]; }
            public int codepoint(int r,int c) { return cp[r*4+c]; }
            public int mark(int r,int c,int i) { return r==0 && c==3 && i==0?0x301:0; }
        };
        TerminalSelection s=new TerminalSelection(cells,0,2);
        check(s.contains(0,1)&&s.contains(0,2)&&!s.contains(0,0),"whole wide glyph");
        check(s.text().equals("\u4e2d"),"continuation not copied");
        s.extend(1,2);
        check(s.text().equals("\u4e2de\u0301\n \ud83d\ude80"),"marks, surrogate and line breaks");
        s.extend(0,0);
        check(s.text().equals("A\u4e2d"),"reverse selection");
        s=new TerminalSelection(cells,1,3);
        s.extend(0,0);
        check(s.text().equals("A\u4e2de\u0301\n \ud83d\ude80Z"),"reverse multiline");
        try { s.extend(2,0);throw new AssertionError("out-of-range accepted"); }
        catch(IndexOutOfBoundsException expected) {}
    }
    private static void token() {
        final String line="ls '/mnt/dados/relatório-01.txt' tail";
        TerminalSelection.Cells cells=new TerminalSelection.Cells() {
            public int rows(){return 1;}
            public int columns(){return line.length();}
            public int width(int row,int col){return 1;}
            public int codepoint(int row,int col){return line.charAt(col);}
            public int mark(int row,int col,int index){return 0;}
        };
        TerminalSelection selected=new TerminalSelection(cells,0,line.indexOf("relatório")+3);
        selected.selectToken();
        check(selected.text().equals("/mnt/dados/relatório-01.txt"),"hold selects path without shell quotes");
        selected.extend(0,0);
        check(selected.text().equals("ls '/mnt/dados/relatório-01.txt"),"reverse drag retains initial token");
        selected.extend(0,line.length()-1);
        check(selected.text().equals("/mnt/dados/relatório-01.txt' tail"),"forward drag starts at original token");
        selected=new TerminalSelection(cells,0,2);
        selected.selectToken();
        check(selected.text().equals(" "),"hold on blank does not capture neighboring text");
    }
    private static void realPty() throws Exception {
        String[] env={"PATH=/usr/bin:/bin","TERM=xterm"};
        String command="printf 'e\\314\\201\\344\\270\\255\\nX\\nY\\n'";
        SessionController controller=new SessionController("/bin/sh",new String[]{"sh","-c",command},env,"/",2,8);
        try {
            check(controller.awaitTermination(5000),"exit");
            check(controller.state()==SessionController.State.EXITED,"state");
            SessionController.Frame f=controller.frame();
            SessionController.HistoryFrame h=controller.historyFrame();
            check(h!=null && h.historyRows()==2,"history");
            TerminalSelection s=new TerminalSelection(TerminalSelection.viewport(f,h,2),0,0);
            s.extend(0,2);
            check(s.text().equals("e\u0301\u4e2d"),"real historical glyphs");
            check(f.compatible(f),"compatible frame");
            s=new TerminalSelection(TerminalSelection.viewport(f,null,0),0,0);
            check(s.text().equals("Y"),"live snapshot");
            try { TerminalSelection.viewport(f,h,3);throw new AssertionError("bad viewport accepted"); }
            catch(IllegalArgumentException expected) {}
        } finally { controller.close(); }
    }
    private static void wrappedPty() throws Exception {
        String[] env={"PATH=/usr/bin:/bin","TERM=xterm"};
        // Wide glyph at the last column must wrap without a phantom space.
        String command="printf 'abc\\344\\270\\255e\\314\\201Z\\nQ'";
        SessionController c=new SessionController("/bin/sh",new String[]{"sh","-c",command},env,"/",2,4);
        try {
            check(c.awaitTermination(5000),"wrapped exit");
            check(c.state()==SessionController.State.EXITED,"wrapped state");
            SessionController.Frame f=c.frame();
            SessionController.HistoryFrame h=c.historyFrame();
            check(h!=null && h.historyRows()==1,"wrapped history");
            check(h.rowInfo(1,0)==(NativeSession.ROW_SOFT_WRAP|3),"wide padding metadata");
            TerminalSelection s=new TerminalSelection(TerminalSelection.viewport(f,h,1),0,0);
            s.extend(1,3);
            check(s.text().equals("abc\u4e2de\u0301Z"),"soft wrap without phantom space");
            s=new TerminalSelection(TerminalSelection.viewport(f,null,0),0,0);
            s.extend(1,0);
            check(s.text().equals("\u4e2de\u0301Z\nQ"),"hard break remains");
        } finally {c.close();}
    }
    private static void concealedPty() throws Exception {
        String[] env={"PATH=/usr/bin:/bin","TERM=xterm"};
        SessionController c=new SessionController("/bin/sh",new String[]{"sh","-c","printf 'A\\033[8msecret\\033[28mZ'"},env,"/",2,16);
        try {
            check(c.awaitTermination(5000),"conceal exit");
            check(c.state()==SessionController.State.EXITED,"conceal state");
            TerminalSelection selection=new TerminalSelection(TerminalSelection.viewport(c.frame(),null,0),0,0);
            selection.extend(0,7);
            check(selection.text().equals("A      Z"),"concealed glyphs masked in copy");
        } finally {c.close();}
    }
    private static void emojiPty() throws Exception {
        String[] env={"PATH=/usr/bin:/bin","TERM=xterm"};
        String command="printf '\\360\\237\\221\\215\\360\\237\\217\\275\\360\\237\\221\\251\\342\\200\\215\\360\\237\\222\\273X\\nZ\\nQ'";
        SessionController c=new SessionController("/bin/sh",new String[]{"sh","-c",command},env,"/tmp",2,8);
        try {
            check(c.awaitTermination(5000),"emoji exit");
            check(c.state()==SessionController.State.EXITED,"emoji state");
            SessionController.Frame f=c.frame();
            SessionController.HistoryFrame h=c.historyFrame();
            check(h!=null && h.historyRows()==1,"emoji history");
            TerminalSelection selection=new TerminalSelection(TerminalSelection.viewport(f,h,1),0,1);
            selection.extend(0,4);
            check(selection.text().equals("\ud83d\udc4d\ud83c\udffd\ud83d\udc69\u200d\ud83d\udcbbX"),"exact emoji copy through history/JNI");
        } finally {c.close();}
    }
    private static void flagPty() throws Exception {
        String[] env={"PATH=/usr/bin:/bin","TERM=xterm"};
        String command="printf '\\360\\237\\207\\247\\360\\237\\207\\267X\\nZ\\nQ'";
        SessionController c=new SessionController("/bin/sh",new String[]{"sh","-c",command},env,"/tmp",2,8);
        try {
            check(c.awaitTermination(5000),"flag exit");
            check(c.state()==SessionController.State.EXITED,"flag state");
            SessionController.Frame f=c.frame();
            SessionController.HistoryFrame h=c.historyFrame();
            check(h!=null && h.historyRows()==1,"flag history");
            TerminalSelection selection=new TerminalSelection(TerminalSelection.viewport(f,h,1),0,1);
            selection.extend(0,2);
            check(selection.text().equals("\ud83c\udde7\ud83c\uddf7X"),"exact regional indicator pair in JNI history");
        } finally {c.close();}
    }
    private static void keycapPty() throws Exception {
        String[] env={"PATH=/usr/bin:/bin","TERM=xterm"};
        String command="printf 'abc9\\357\\270\\217\\342\\203\\243X\\nZ\\nQ'";
        SessionController c=new SessionController("/bin/sh",new String[]{"sh","-c",command},env,"/tmp",2,4);
        try {
            check(c.awaitTermination(5000),"keycap exit");
            check(c.state()==SessionController.State.EXITED,"keycap state");
            SessionController.Frame f=c.frame();
            SessionController.HistoryFrame h=c.historyFrame();
            check(h!=null && h.historyRows()==2,"keycap history");
            TerminalSelection selection=new TerminalSelection(TerminalSelection.viewport(f,h,2),0,0);
            selection.extend(1,2);
            check(selection.text().equals("abc9\ufe0f\u20e3X"),"keycap and synthetic wrap gap in JNI history");
        } finally {c.close();}
    }
    private static void presentationPty() throws Exception {
        String[] env={"PATH=/usr/bin:/bin","TERM=xterm"};
        String command="printf 'abc\\342\\235\\244\\357\\270\\217X\\nZ\\nQ'";
        SessionController c=new SessionController("/bin/sh",new String[]{"sh","-c",command},env,"/tmp",2,4);
        try {
            check(c.awaitTermination(5000),"presentation exit");
            check(c.state()==SessionController.State.EXITED,"presentation state");
            SessionController.Frame f=c.frame();
            SessionController.HistoryFrame h=c.historyFrame();
            check(h!=null && h.historyRows()==2,"presentation history");
            TerminalSelection selection=new TerminalSelection(TerminalSelection.viewport(f,h,2),0,0);
            selection.extend(1,2);
            check(selection.text().equals("abc\u2764\ufe0fX"),"presentation and synthetic wrap gap in JNI history");
        } finally {c.close();}
    }
    private static void longEmojiPty() throws Exception {
        String[] env={"PATH=/usr/bin:/bin","TERM=xterm"};
        String command="printf '\\360\\237\\221\\250\\360\\237\\217\\273\\342\\200\\215\\342\\235\\244\\357\\270\\217\\342\\200\\215\\360\\237\\222\\213\\342\\200\\215\\360\\237\\221\\250\\360\\237\\217\\273X\\nZ\\nQ'";
        SessionController c=new SessionController("/bin/sh",new String[]{"sh","-c",command},env,"/tmp",2,8);
        try {
            check(c.awaitTermination(5000),"long emoji exit");
            check(c.state()==SessionController.State.EXITED,"long emoji state");
            SessionController.Frame f=c.frame();
            SessionController.HistoryFrame h=c.historyFrame();
            check(h!=null && h.historyRows()==1,"long emoji history");
            TerminalSelection selection=new TerminalSelection(TerminalSelection.viewport(f,h,1),0,1);
            selection.extend(0,2);
            check(selection.text().equals("\ud83d\udc68\ud83c\udffb\u200d\u2764\ufe0f\u200d\ud83d\udc8b\u200d\ud83d\udc68\ud83c\udffbX"),"ten-scalar RGI emoji exact JNI copy");
        } finally {c.close();}
    }
    /** The primary grid can be conservatively addressed without making
     * unwritten blank cells into printed spaces. Keep explicit spaces and
     * interior positional gaps; preserve the full-width alternate screen. */
    private static void addressedCopyPty() throws Exception {
        String[] env={"PATH=/usr/bin:/bin","TERM=xterm"};
        String command="printf '\\033[H\\033[2J\\033[2;1HA  \\nB\\033[4;5HC\\nD'";
        SessionController c=new SessionController("/bin/sh",new String[]{"sh","-c",command},env,"/",6,16);
        try {
            check(c.awaitTermination(5000),"addressed exit");
            check(c.state()==SessionController.State.EXITED,"addressed state");
            SessionController.Frame f=c.frame();
            TerminalSelection s=new TerminalSelection(TerminalSelection.viewport(f,null,0),1,0);
            s.extend(2,0);
            check(s.text().equals("A  \nB"),"explicit spaces vs padding: "+s.text().replace(" ","."));
            s=new TerminalSelection(TerminalSelection.viewport(f,null,0),3,0);
            s.extend(4,0);
            check(s.text().equals("    C\nD"),"interior position preserved: "+s.text().replace(" ","."));
        } finally {c.close();}
        c=new SessionController("/bin/sh",new String[]{"sh","-c","printf '\\033[?1049h\\033[HA\\nB'"},env,"/",4,8);
        try {
            check(c.awaitTermination(5000),"alternate exit");
            TerminalSelection s=new TerminalSelection(TerminalSelection.viewport(c.frame(),null,0),0,0);
            s.extend(1,0);
            check(s.text().equals("A       \nB"),"alternate physical grid preserved");
        } finally {c.close();}
    }
    private static void allHistory() throws Exception {
        for(int columns:new int[]{12,40,88})for(int rows:new int[]{4,17}) {
            StringBuilder expected=new StringBuilder();
            StringBuilder command=new StringBuilder("printf '");
            for(int i=0;i<100;i++){
                String line=String.format("  R%03d  texto  ",i);
                if(i>0){expected.append('\n');command.append("\\n");}
                expected.append(line);command.append(line);
            }
            command.append("'");
            SessionController c=new SessionController("/bin/sh",new String[]{"sh","-c",command.toString()},
                new String[]{"PATH=/usr/bin:/bin","TERM=xterm"},"/",rows,columns);
            try {
                check(c.awaitTermination(10000)&&c.state()==SessionController.State.EXITED,"selection exit");
                SessionController.Frame f=c.frame();SessionController.HistoryFrame h=c.historyFrame();
                check(h!=null&&h.historyRows()>0,"selection history");
                TerminalSelection all=new TerminalSelection(TerminalSelection.document(f,h),0,0);
                all.selectAll();
                check(all.text().equals(expected.toString()),"whole retained document "+rows+"x"+columns+" length="+all.text().length());
                TerminalSelection live=new TerminalSelection(TerminalSelection.viewport(f,null,0),0,0);
                String before=live.text();
                live.rebase(TerminalSelection.document(f,h),h.historyRows());
                check(before.equals(live.text()),"range moved into history document");
                live.moveStart(0,0);live.moveEnd(h.historyRows()+rows-1,columns-1);
                check(live.text().equals(expected.toString()),"manual range spans history");
            }finally{c.close();}
        }
        // Short last row and blank unused rows: preserve real trailing spaces.
        SessionController c=new SessionController("/bin/sh",new String[]{"sh","-c","printf '  A  \\n\\nB  '"},new String[]{"PATH=/usr/bin:/bin","TERM=xterm"},"/",12,40);
        try{
            check(c.awaitTermination(5000),"short copy exit");
            TerminalSelection all=new TerminalSelection(TerminalSelection.document(c.frame(),c.historyFrame()),0,0);
            all.selectAll();check(all.text().equals("  A  \n\nB  "),"no trailing padding; explicit spaces and blank line");
            all.moveEnd(11,39);check(all.text().equals("  A  \n\nB  "),"manual blank tail trimmed");
        }finally{c.close();}
        System.out.println("ELITE_SELECTION_FULL_HISTORY_PADDING_OK");
    }
    private static void clipboardSensitivity() {
        String[] plain={"echo hello", "apt update", "ls /root", "Texto comum", "password", "password:", "printf 'one\\ntwo'", "sha256sum file", "https://example.org/file", "echo E92_FINISHED"};
        for(String value:plain)check(!ClipboardSensitivity.isSensitive(value),"ordinary clipboard classified as secret");
        String[] sensitive={"PASSWORD=fixture-only", "Senha: fixture-only", "--password fixture-only", "Authorization: Bearer fixture-only", "https://user:fixture-only@example.invalid", "-----BEGIN OPENSSH PRIVATE KEY-----", "API_TOKEN=fixture-only", "ghp_aaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaa", "{\"password\": \"fixture-only\"}"};
        for(String value:sensitive)check(ClipboardSensitivity.isSensitive(value),"credential format missed");
        final String line="Senha: fixture-only";
        TerminalSelection.Cells cells=new TerminalSelection.Cells(){
            public int rows(){return 1;}
            public int columns(){return line.length();}
            public int width(int row,int col){return 1;}
            public int codepoint(int row,int col){return line.charAt(col);}
            public int mark(int row,int col,int index){return 0;}
        };
        TerminalSelection s=new TerminalSelection(cells,0,7);
        s.extend(0,line.length()-1);
        check(s.text().equals("fixture-only")&&s.isSensitive(s.text()),"credential context and exact payload");
    }
    public static void main(String[] args) throws Exception {
        allHistory();clipboardSensitivity();fixture();token();realPty();wrappedPty();concealedPty();emojiPty();flagPty();keycapPty();presentationPty();longEmojiPty();addressedCopyPty();
        System.out.println("Selection: complete wide glyphs, combining marks, surrogate pairs, reverse ranges, physical line breaks, bounds and real history passed.");
    }
}
