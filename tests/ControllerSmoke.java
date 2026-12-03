package com.terminal.elite.engine;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.Arrays;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;

public final class ControllerSmoke {
    private static final String[] ENV = {"PATH=/usr/bin:/bin","TERM=xterm"};
    private static void check(boolean ok,String message) {
        if(!ok) throw new AssertionError(message);
    }
    private static void waitRunning(SessionController s) throws Exception {
        long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(5);
        while(s.frame() == null && System.nanoTime() < deadline) {
            if(s.state() == SessionController.State.FAILED) throw new AssertionError(s.failure());
            Thread.sleep(5);
        }
        check(s.frame() != null,"initial frame");
    }
    private static void realPty() throws Exception {
        SessionController s = new SessionController("/bin/sh",new String[]{"sh","-c",
            "IFS= read -r line; printf '\\033[2J\\033[H\\033[32m%s' \"$line\"; exit 9"},
            ENV,"/",4,40);
        try {
            waitRunning(s);
            check(s.resize(7,19),"resize accepted");
            byte[] value = "Elite \u00e9 \ud83d\ude80\n".getBytes(StandardCharsets.UTF_8);
            check(s.send(value),"input accepted");
            Arrays.fill(value,(byte)'x');
            check(s.awaitTermination(6000),"natural termination");
            check(s.state() == SessionController.State.EXITED && s.exitCode() == 9,"exit: "+s.failure());
            SessionController.Frame f = s.frame();
            check(f.rows()==7 && f.columns()==19,"actual dimensions");
            int[] expected = {'E','l','i','t','e',' ',0xe9,' ',0x1f680};
            for(int i=0;i<expected.length;i++)
                check(f.codepoint(0,i)==expected[i] && f.foreground(0,i)==2,"cell "+i);
            check(f.width(0,8)==2 && f.width(0,9)==0,"wide rocket");
            int[] copy = f.copyCells();
            copy[5]='X';
            check(f.codepoint(0,0)=='E',"immutable frame");
            check(!s.send(new byte[]{1}),"exit rejects input");
        } finally { s.close(); }
    }
    private static void partialWrite() throws Exception {
        CountDownLatch opened = new CountDownLatch(1), allow = new CountDownLatch(1);
        ByteArrayOutputStream received = new ByteArrayOutputStream();
        byte[] expected = new byte[SessionController.INPUT_CAPACITY];
        for(int i=0;i<expected.length;i++) expected[i]=(byte)i;
        final int[] attempts = {0};
        final int[] closes = {0};
        SessionController s = new SessionController(() -> {
            opened.countDown();
            try { if(!allow.await(5,TimeUnit.SECONDS)) throw new IOException("test timeout"); }
            catch(InterruptedException e) { throw new IOException(e); }
            return new SessionController.Driver() {
                public int poll(int timeout) {
                    return received.size()==expected.length ? NativeSession.EOF : NativeSession.IDLE;
                }
                public int write(byte[] bytes) {
                    if(++attempts[0]%3==0) return 0;
                    int n=Math.min(73,bytes.length);
                    received.write(bytes,0,n); return n;
                }
                public void resize(int r,int c) {}
                public int[] snapshot() { int[] frame=new int[6+NativeSession.CELL_FIELDS]; frame[0]=frame[1]=frame[4]=frame[8]=frame[frame.length-1]=1; frame[5]=' '; frame[6]=frame[7]=16; return frame; }
                public int exitCode() { return 0; }
                public void close() { closes[0]++; }
            };
        },1,1);
        try {
            check(opened.await(2,TimeUnit.SECONDS),"factory entered");
            check(s.send(expected),"full queue accepted");
            check(s.queuedBytes()==expected.length,"queue size");
            check(!s.send(new byte[]{0}),"backpressure");
            allow.countDown();
            check(s.awaitTermination(6000),"partial write termination");
            check(Arrays.equals(expected,received.toByteArray()),"partial writes lossless and ordered");
            check(s.queuedBytes()==0 && s.exitCode()==0 && closes[0]==1,"drained and closed once");
        } finally { allow.countDown(); s.close(); }
    }
    private static void closeAndFailure() throws Exception {
        SessionController s = new SessionController("/bin/sh",new String[]{"sh","-c","read x"},ENV,"/",4,40);
        waitRunning(s);
        s.close(); s.close();
        check(s.awaitTermination(3000),"close bounded");
        check(s.state()==SessionController.State.CLOSED && !s.send(new byte[]{1}),"closed");
        SessionController bad = new SessionController("/missing-elite",new String[]{"sh"},ENV,"/",4,40);
        check(bad.awaitTermination(3000),"failed startup terminates");
        check(bad.state()==SessionController.State.FAILED && bad.failure()!=null,"startup failure recorded");
        bad.close();
    }
    private static void closeDuringStartup() throws Exception {
        CountDownLatch entered = new CountDownLatch(1), allow = new CountDownLatch(1);
        final int[] closes = {0};
        SessionController s = new SessionController(() -> {
            entered.countDown();
            try { if(!allow.await(5,TimeUnit.SECONDS)) throw new IOException("test timeout"); }
            catch(InterruptedException e) { throw new IOException(e); }
            return new SessionController.Driver() {
                public int poll(int timeout) { throw new AssertionError("poll after close"); }
                public int write(byte[] bytes) { throw new AssertionError("write after close"); }
                public void resize(int r,int c) { throw new AssertionError("resize after close"); }
                public int[] snapshot() { throw new AssertionError("snapshot after close"); }
                public int exitCode() { throw new AssertionError("exit after close"); }
                public void close() { closes[0]++; }
            };
        },1,1);
        try {
            check(entered.await(2,TimeUnit.SECONDS),"startup entered");
            check(s.send(new byte[]{1}),"startup enqueue");
            s.close();
            check(!s.send(new byte[]{2}) && s.queuedBytes()==0,"close clears queue");
            allow.countDown();
            check(s.awaitTermination(3000),"startup close");
            check(s.state()==SessionController.State.CLOSED && closes[0]==1,"startup resource closed");
        } finally { allow.countDown(); s.close(); }
    }
    private static void independentSessions() throws Exception {
        String[] args = {"sh","-c","IFS= read -r line; printf '\\033[2J\\033[H%s' \"$line\""};
        SessionController a = new SessionController("/bin/sh",args,ENV,"/",3,20);
        SessionController b = new SessionController("/bin/sh",args,ENV,"/",3,20);
        try {
            waitRunning(a); waitRunning(b);
            check(a.send("alpha\n".getBytes(StandardCharsets.UTF_8)),"input A");
            check(b.send("beta\n".getBytes(StandardCharsets.UTF_8)),"input B");
            check(a.awaitTermination(3000) && b.awaitTermination(3000),"independent exit");
            check(a.state()==SessionController.State.EXITED && b.state()==SessionController.State.EXITED,"states");
            check(a.frame().codepoint(0,0)=='a' && b.frame().codepoint(0,0)=='b',"no shared screen");
        } finally { a.close(); b.close(); }
    }
    private static void invalidSnapshotAndMemoryFailure() throws Exception {
        for(boolean oom:new boolean[]{false,true}) {
            final int[] closes={0};
            SessionController session=new SessionController(()->new SessionController.Driver() {
                public int poll(int timeout) { throw new AssertionError("poll after failure"); }
                public int write(byte[] b) { throw new AssertionError("write after failure"); }
                public void resize(int r,int c) { throw new AssertionError("resize after failure"); }
                public int[] snapshot() {
                    if(oom) throw new OutOfMemoryError("injected snapshot allocation failure");
                    int[] frame=new int[6+NativeSession.CELL_FIELDS];
                    frame[0]=frame[1]=frame[4]=1;frame[2]=1; // cursor out of bounds
                    return frame;
                }
                public int exitCode() { return -1; }
                public void close() { closes[0]++; }
            },1,1);
            try {
                check(session.awaitTermination(3000),"failure termination");
                check(session.state()==SessionController.State.FAILED && session.failure()!=null,
                    "failure reported");
                check(closes[0]==1 && session.frame()==null && session.historyFrame()==null &&
                    session.queuedBytes()==0,"failed owner and snapshots released");
            } finally {session.close();}
        }
        System.out.println("Controller: malformed snapshot and injected allocation failure release owner.");
    }
    public static void main(String[] args) throws Exception {
        realPty(); partialWrite(); closeAndFailure(); closeDuringStartup(); independentSessions(); invalidSnapshotAndMemoryFailure();
        System.out.println("Controller: real PTY, immutable frames, bounded queue, partial/zero writes, resize, natural exit, close and startup failure passed.");
    }
}
