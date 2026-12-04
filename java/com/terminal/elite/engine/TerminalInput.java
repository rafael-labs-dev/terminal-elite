package com.terminal.elite.engine;

import java.nio.charset.StandardCharsets;
import java.util.Objects;

/** Byte encodings for the initial ANSI terminal input contract. */
public final class TerminalInput {
    private TerminalInput() {}
    public enum Key { ENTER, BACKSPACE, TAB, ESCAPE, UP, DOWN, LEFT, RIGHT, HOME, END, DELETE, INSERT, PAGE_UP, PAGE_DOWN,
        F1,F2,F3,F4,F5,F6,F7,F8,F9,F10,F11,F12 }
    public static byte[] key(Key key) { return key(key,false,false,false,false); }
    /** Standard xterm-style modifier parameter (Shift=1, Alt=2, Ctrl=4). */
    public static byte[] key(Key key,boolean applicationCursor,boolean shift,boolean alt,boolean ctrl) {
        int modifier=1+(shift?1:0)+(alt?2:0)+(ctrl?4:0);
        char letter=0;
        int number=0;
        switch(Objects.requireNonNull(key)) {
            case ENTER: return alt?new byte[]{27,13}:new byte[]{13};
            case BACKSPACE: return alt?new byte[]{27,(byte)(ctrl?8:127)}:new byte[]{(byte)(ctrl?8:127)};
            case TAB:
                if(shift) return ascii(modifier==2?"\033[Z":"\033[1;"+modifier+"Z");
                return alt?new byte[]{27,9}:new byte[]{9};
            case ESCAPE: return alt?new byte[]{27,27}:new byte[]{27};
            case UP: letter='A';break;
            case DOWN: letter='B';break;
            case RIGHT: letter='C';break;
            case LEFT: letter='D';break;
            case HOME: letter='H';break;
            case END: letter='F';break;
            case DELETE: number=3;break;
            case INSERT: number=2;break;
            case PAGE_UP: number=5;break;
            case PAGE_DOWN: number=6;break;
            case F1: letter='P';break;
            case F2: letter='Q';break;
            case F3: letter='R';break;
            case F4: letter='S';break;
            case F5: number=15;break;
            case F6: number=17;break;
            case F7: number=18;break;
            case F8: number=19;break;
            case F9: number=20;break;
            case F10: number=21;break;
            case F11: number=23;break;
            case F12: number=24;break;
            default: throw new IllegalArgumentException("Unknown terminal key");
        }
        if(letter!=0) {
            if(modifier!=1) return ascii("\033[1;"+modifier+letter);
            boolean ss3=applicationCursor || (letter>='P' && letter<='S');
            return ascii((ss3?"\033O":"\033[")+letter);
        }
        return ascii("\033["+number+(modifier==1?"":";"+modifier)+"~");
    }
    private static byte[] ascii(String value) { return value.getBytes(StandardCharsets.US_ASCII); }
    public static byte[] text(CharSequence value) {
        String s = Objects.requireNonNull(value).toString();
        if(s.length() > SessionController.INPUT_CAPACITY) throw new IllegalArgumentException("Input exceeds queue capacity");
        for(int i=0;i<s.length();i++) {
            char c=s.charAt(i);
            if(Character.isHighSurrogate(c)) {
                if(++i>=s.length() || !Character.isLowSurrogate(s.charAt(i)))
                    throw new IllegalArgumentException("Malformed Unicode");
            } else if(Character.isLowSurrogate(c)) throw new IllegalArgumentException("Malformed Unicode");
        }
        byte[] bytes=s.getBytes(StandardCharsets.UTF_8);
        if(bytes.length>SessionController.INPUT_CAPACITY) throw new IllegalArgumentException("Input exceeds queue capacity");
        return bytes;
    }
    /** Numeric keypad in application mode; normal input retains literal characters. */
    public static byte[] keypad(char value,boolean application,boolean alt) {
        String normal="0123456789*+,-./=\r";
        String ss3="pqrstuvwxyjklmnoXM";
        int i=normal.indexOf(value);
        if(i<0) throw new IllegalArgumentException("Invalid keypad key");
        if(application) return ascii("\033O"+ss3.charAt(i));
        return character(value,false,alt);
    }
    public enum PasteError { MODE_UNAVAILABLE, UNSAFE_CONTROL, INVALID_OR_TOO_LARGE }
    public static final class PasteException extends IllegalArgumentException {
        private static final long serialVersionUID = 1L;
        public final PasteError reason;
        PasteException(PasteError reason){super(reason.name());this.reason=reason;}
    }
    /** Explicit paste only. Reject embedded controls rather than silently changing content. */
    public static byte[] paste(CharSequence value,boolean bracketed) {
        String s=Objects.requireNonNull(value).toString();
        if(s.length()>SessionController.INPUT_CAPACITY) throw new PasteException(PasteError.INVALID_OR_TOO_LARGE);
        s=s.replace("\r\n","\n").replace('\r','\n');
        for(int i=0;i<s.length();i++) {
            char c=s.charAt(i);
            if(c=='\n' || c=='\t') {
                if(!bracketed) throw new PasteException(PasteError.MODE_UNAVAILABLE);
            } else if(c<32 || (c>=127 && c<=159))
                throw new PasteException(PasteError.UNSAFE_CONTROL);
        }
        if(s.isEmpty()) return new byte[0];
        try { return text(bracketed?"\033[200~"+s+"\033[201~":s); }
        catch(IllegalArgumentException invalid){throw new PasteException(PasteError.INVALID_OR_TOO_LARGE);}
    }
    public static byte[] character(int cp, boolean control, boolean alt) {
        if(!Character.isValidCodePoint(cp) || (cp>=0xd800 && cp<=0xdfff))
            throw new IllegalArgumentException("Invalid code point");
        if(control) {
            if(cp>='a' && cp<='z') cp-=32;
            if(cp==' ' || cp=='@' || cp=='2') cp=0;
            else if(cp>='3' && cp<='7') cp=cp-'3'+27;
            else if(cp=='8') cp=127;
            else if(cp>='A' && cp<='_') cp &= 31;
            else if(cp=='?') cp=127;
            else return new byte[0];
        }
        byte[] raw=text(new String(Character.toChars(cp)));
        if(!alt) return raw;
        byte[] result=new byte[raw.length+1];
        result[0]=27;
        System.arraycopy(raw,0,result,1,raw.length);
        return result;
    }
    public static byte[] backspaces(int count) {
        if(count<0 || count>1024) throw new IllegalArgumentException("Invalid delete count");
        byte[] bytes=new byte[count];
        java.util.Arrays.fill(bytes,(byte)127);
        return bytes;
    }
}
