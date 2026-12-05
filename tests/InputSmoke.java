import com.terminal.elite.engine.TerminalInput;
import com.terminal.elite.engine.TerminalPalette;
import java.nio.charset.StandardCharsets;
import java.util.Arrays;

public final class InputSmoke {
    private static void check(boolean ok,String label) {
        if(!ok) throw new AssertionError(label);
    }
    private static void equal(byte[] actual,int... expected) {
        check(actual.length==expected.length,"length");
        for(int i=0;i<expected.length;i++) check((actual[i]&255)==expected[i],"byte "+i);
    }
    public static void main(String[] args) {
        equal(TerminalInput.key(TerminalInput.Key.ENTER),13);
        equal(TerminalInput.key(TerminalInput.Key.BACKSPACE),127);
        equal(TerminalInput.key(TerminalInput.Key.TAB),9);
        equal(TerminalInput.key(TerminalInput.Key.ESCAPE),27);
        equal(TerminalInput.key(TerminalInput.Key.UP),27,91,65);
        equal(TerminalInput.key(TerminalInput.Key.DOWN),27,91,66);
        equal(TerminalInput.key(TerminalInput.Key.LEFT),27,91,68);
        equal(TerminalInput.key(TerminalInput.Key.RIGHT),27,91,67);
        equal(TerminalInput.key(TerminalInput.Key.HOME),27,91,72);
        equal(TerminalInput.key(TerminalInput.Key.END),27,91,70);
        equal(TerminalInput.key(TerminalInput.Key.INSERT),27,91,50,126);
        equal(TerminalInput.key(TerminalInput.Key.DELETE),27,91,51,126);
        equal(TerminalInput.key(TerminalInput.Key.PAGE_UP),27,91,53,126);
        equal(TerminalInput.key(TerminalInput.Key.PAGE_DOWN),27,91,54,126);
        for(int i=1;i<=12;i++) {
            TerminalInput.Key k=TerminalInput.Key.valueOf("F"+i);
            String raw=i<=4?"\033O"+(char)('P'+i-1):"\033["+new int[]{15,17,18,19,20,21,23,24}[i-5]+"~";
            check(Arrays.equals(TerminalInput.key(k),raw.getBytes(StandardCharsets.US_ASCII)),"F"+i);
        }
        equal(TerminalInput.key(TerminalInput.Key.UP,true,false,false,false),27,79,65);
        equal(TerminalInput.key(TerminalInput.Key.HOME,true,false,false,false),27,79,72);
        equal(TerminalInput.key(TerminalInput.Key.LEFT,true,true,true,true),27,91,49,59,56,68);
        equal(TerminalInput.key(TerminalInput.Key.F2,false,false,false,true),27,91,49,59,53,81);
        equal(TerminalInput.key(TerminalInput.Key.F12,false,true,false,false),27,91,50,52,59,50,126);
        equal(TerminalInput.key(TerminalInput.Key.TAB,false,true,false,false),27,91,90);
        equal(TerminalInput.keypad('0',true,false),27,79,112);
        equal(TerminalInput.keypad('9',true,false),27,79,121);
        equal(TerminalInput.keypad('+',true,false),27,79,107);
        equal(TerminalInput.keypad('\r',true,false),27,79,77);
        equal(TerminalInput.keypad('2',false,false),50);
        equal(TerminalInput.paste("abc",false),97,98,99);
        check(Arrays.equals(TerminalInput.paste("  café\r\n\t世界\n",true),
            "\033[200~  café\n\t世界\n\033[201~".getBytes(StandardCharsets.UTF_8)),"exact Unicode indentation and CRLF");
        for(String bad:new String[]{"\033[201~","\u009b","\u0000","\u007f"}) {
            try { TerminalInput.paste(bad,true); throw new AssertionError("control accepted"); }
            catch(TerminalInput.PasteException expected){check(expected.reason==TerminalInput.PasteError.UNSAFE_CONTROL,"control reason");}
        }
        try { TerminalInput.paste("a\nb",false); throw new AssertionError("unsafe multiline"); }
        catch(TerminalInput.PasteException expected){check(expected.reason==TerminalInput.PasteError.MODE_UNAVAILABLE,"mode reason");}
        try { TerminalInput.paste(new String(new char[65525]).replace('\0','a'),true);throw new AssertionError("oversize framed paste");}
        catch(TerminalInput.PasteException expected){check(expected.reason==TerminalInput.PasteError.INVALID_OR_TOO_LARGE,"size reason");}
        check(TerminalInput.paste(new String(new char[65524]).replace('\0','a'),true).length==65536,"capacity boundary");
        equal(TerminalInput.paste("a\r\nb\t",true),27,91,50,48,48,126,97,10,98,9,27,91,50,48,49,126);
        for(String bad:new String[]{"a\n","a\t","\033[201~","\000","\u009b","\177"}) {
            try { TerminalInput.paste(bad,false); throw new AssertionError("unsafe paste"); } catch(IllegalArgumentException expected) {}
        }
        try { TerminalInput.paste("\033[201~",true); throw new AssertionError("embedded delimiter"); } catch(IllegalArgumentException expected) {}
        equal(TerminalInput.character('2',true,false),0);
        equal(TerminalInput.character('8',true,false),127);
        equal(TerminalInput.character('c',true,false),3);
        equal(TerminalInput.character('D',true,false),4);
        equal(TerminalInput.character(' ',true,false),0);
        equal(TerminalInput.character('?',true,false),127);
        equal(TerminalInput.character('a',false,true),27,97);
        equal(TerminalInput.character(0x1f680,false,false),0xf0,0x9f,0x9a,0x80);
        equal(TerminalInput.backspaces(3),127,127,127);
        check(Arrays.equals(TerminalInput.text("Terminal \u00e9"),"Terminal \u00e9".getBytes(StandardCharsets.UTF_8)),"UTF-8");
        try { TerminalInput.text("\ud800"); throw new AssertionError("Malformed surrogate"); } catch(IllegalArgumentException expected) {}
        try { TerminalInput.text(new String(new char[65537])); throw new AssertionError("Oversize"); } catch(IllegalArgumentException expected) {}
        try { TerminalInput.backspaces(-1); throw new AssertionError("Invalid deletion"); } catch(IllegalArgumentException expected) {}
        check(TerminalPalette.color(16,true)==TerminalPalette.DEFAULT_FOREGROUND,"default fg");
        check(TerminalPalette.color(16,false)==TerminalPalette.DEFAULT_BACKGROUND,"default bg");
        for(int i=0;i<16;i++) check((TerminalPalette.color(i,true)>>>24)==255,"opaque color");
        for(int i=0;i<256;i++) {
            int code=i<16?i:i+1;
            check((TerminalPalette.color(code,true)>>>24)==255,"indexed opaque");
        }
        check(TerminalPalette.color(17,true)==0xff000000,"cube black");
        check(TerminalPalette.color(197,true)==0xffff0000,"cube red");
        check(TerminalPalette.color(232,true)==0xffffffff,"cube white");
        check(TerminalPalette.color(233,true)==0xff080808,"gray start");
        check(TerminalPalette.color(256,true)==0xffeeeeee,"gray end");
        check(TerminalPalette.color(TerminalPalette.RGB|0x123456,true)==0xff123456,"RGB");
        check(TerminalPalette.background(16,16,TerminalPalette.INVERSE)==TerminalPalette.DEFAULT_FOREGROUND,"inverse bg");
        check(TerminalPalette.foreground(16,16,TerminalPalette.INVERSE)==TerminalPalette.DEFAULT_BACKGROUND,"inverse fg");
        check(TerminalPalette.foreground(TerminalPalette.RGB|0xffffff,17,TerminalPalette.FAINT)==0xff7f7f7f,"faint");
        check(TerminalPalette.foreground(1,2,TerminalPalette.CONCEAL|TerminalPalette.INVERSE)==TerminalPalette.background(1,2,TerminalPalette.INVERSE),"conceal");
        System.out.println("Input: 14 terminal keys, control/alt, UTF-8, bounds, deletion and ANSI palette passed.");
    }
}
