import com.terminal.elite.engine.NativeSession;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.lang.reflect.InvocationTargetException;
import java.io.File;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicReference;

public final class JniSmoke {
    private static final String[] ENV = {"PATH=/usr/bin:/bin", "TERM=xterm"};
    private static void check(boolean ok, String message) {
        if (!ok) throw new AssertionError(message);
    }
    private static void drain(NativeSession s) throws Exception {
        for (int i = 0; i < 40; i++) if (s.poll(100) == NativeSession.EOF) return;
        throw new AssertionError("PTY never reached EOF");
    }
    private interface Checked { void run() throws Exception; }
    private static void expect(Class<? extends Throwable> type,Checked action) throws Exception {
        try { action.run(); }
        catch(Throwable error) {
            if(error instanceof InvocationTargetException) error=error.getCause();
            if(type.isInstance(error)) return;
            throw new AssertionError("Unexpected exception: "+error,error);
        }
        throw new AssertionError("Expected "+type.getSimpleName());
    }
    private static Method nativeMethod(String name,Class<?>... types) throws Exception {
        Method method=NativeSession.class.getDeclaredMethod(name,types);
        method.setAccessible(true);return method;
    }
    private static long id(NativeSession session) throws Exception {
        Field field=NativeSession.class.getDeclaredField("handle");
        field.setAccessible(true);return field.getLong(session);
    }
    private static NativeSession waiting() throws IOException {
        return NativeSession.open("/bin/sh",new String[]{"sh","-c","read x"},ENV,"/",4,40);
    }
    private static int ptyDescriptors() throws IOException {
        File[] entries=new File("/proc/self/fd").listFiles();
        if(entries==null) throw new IOException("No fd inventory");
        int count=0;
        for(File f:entries) {
            try {
                String target=java.nio.file.Files.readSymbolicLink(f.toPath()).toString();
                if(target.equals("/dev/ptmx") || target.equals("/dev/pts/ptmx")) count++;
            } catch(java.nio.file.NoSuchFileException transientFd) { /* enumeration descriptor */ }
        }
        return count;
    }
    @SuppressWarnings("try") // Explicit close inside the ownership scope is the race under test.
    private static void handleSafety() throws Exception {
        Method snapshot=nativeMethod("snapshot5",long.class);
        Method close=nativeMethod("close0",long.class);
        Method resize=nativeMethod("resize0",long.class,int.class,int.class);
        Method write=nativeMethod("write0",long.class,byte[].class);
        Method poll=nativeMethod("poll0",long.class,int.class);
        for(long invalid:new long[]{0,-1,Long.MAX_VALUE}) {
            expect(IllegalStateException.class,()->snapshot.invoke(null,invalid));
            expect(IllegalStateException.class,()->close.invoke(null,invalid));
        }
        long stale;
        try(NativeSession session=waiting()) {
            stale=id(session);
            check(stale>0,"opaque positive id");
            expect(IllegalArgumentException.class,()->resize.invoke(null,stale,0,513));
            expect(IllegalArgumentException.class,()->write.invoke(null,stale,(Object)null));
            expect(IllegalArgumentException.class,()->poll.invoke(null,stale,1001));
            expect(IllegalArgumentException.class,()->write.invoke(null,stale,new byte[65537]));
            check(session.write(new byte[0])==0,"empty write");
            check(session.snapshot()[0]==4,"slot released after native argument exceptions");
        }
        try(NativeSession session=waiting()) {
            check(id(session)>stale,"never reuse id");
            expect(IllegalStateException.class,()->snapshot.invoke(null,stale));
            expect(IllegalStateException.class,()->close.invoke(null,stale));
            check(session.snapshot()[1]==40,"stale id cannot close new session");
        }
        // Direct private JNI calls intentionally bypass the Java monitor.
        try(NativeSession session=waiting()) {
            long token=id(session);
            CountDownLatch entered=new CountDownLatch(1);
            AtomicReference<Throwable> failure=new AtomicReference<>();
            Thread other=new Thread(()->{
                entered.countDown();
                try {
                    for(int i=0;;i++) {
                        try { poll.invoke(null,token,1000); break; }
                        catch(InvocationTargetException ex) {
                            if(!(ex.getCause() instanceof IllegalStateException) || i>=100) throw ex;
                            Thread.sleep(2);
                        }
                    }
                } catch(Throwable t) { failure.set(t); }
            });
            other.start();
            check(entered.await(2,TimeUnit.SECONDS),"poll thread started");
            boolean rejected=false;
            long deadline=System.nanoTime()+TimeUnit.SECONDS.toNanos(2);
            while(other.isAlive() && System.nanoTime()<deadline) {
                try { snapshot.invoke(null,token); }
                catch(InvocationTargetException t) {
                    if(!(t.getCause() instanceof IllegalStateException)) throw t;
                    rejected=true;break;
                }
                Thread.sleep(1);
            }
            try {
                check(rejected,"native busy rejection");
                expect(IllegalStateException.class,()->close.invoke(null,token));
            }
            finally { other.join(2500); }
            check(!other.isAlive() && failure.get()==null,"poll finished independently");
            check(session.snapshot()[0]==4,"native lease released");
        }
        try(NativeSession session=waiting(); NativeSession independent=waiting()) {
            AtomicReference<Throwable> failure=new AtomicReference<>();
            CountDownLatch started=new CountDownLatch(1);
            Thread reader=new Thread(()->{
                started.countDown();
                try {
                    for(int i=0;i<20;i++) session.poll(20);
                } catch(IllegalStateException closed) { /* expected if close won */ }
                catch(Throwable error) { failure.set(error); }
            });
            reader.start();
            check(started.await(2,TimeUnit.SECONDS),"public reader");
            session.close();
            reader.join(3000);
            check(!reader.isAlive() && failure.get()==null,"public close/poll serialization");
            expect(IllegalStateException.class,session::snapshot);
            check(independent.snapshot()[0]==4,"unrelated owner survives close");
        }
        System.out.println("JNI handles: invalid/stale/busy rejection and independent live owner passed.");
    }
    private static void capacityAndCleanup() throws Exception {
        int before=ptyDescriptors();
        NativeSession[] sessions=new NativeSession[8];
        try {
            for(int i=0;i<sessions.length;i++) sessions[i]=waiting();
            check(ptyDescriptors()==before+8,"eight owned PTY descriptors");
            expect(IOException.class,()->{try(NativeSession ignored=waiting()){ignored.snapshot();}});
            sessions[3].close();sessions[3]=null;
            // Failed startup must return the reserved slot.
            expect(IOException.class,()->{
                try(NativeSession ignored=NativeSession.open("/missing-elite-shell",new String[]{"sh"},ENV,"/",4,40)){
                    ignored.snapshot();
                }
            });
            sessions[3]=waiting();
            for(NativeSession session:sessions) check(session.snapshot()[0]==4,"session isolation");
        } finally {
            for(NativeSession session:sessions) if(session!=null) session.close();
        }
        for(int i=0;i<30;i++) {
            try(NativeSession session=waiting()) {
                session.resize(5,41);
                check(session.snapshot()[1]==41,"repeated resize");
            }
        }
        check(ptyDescriptors()==before,"no retained PTY master descriptors");
        System.out.println("JNI capacity: 8 owners, rejection, failed-start rollback, 30 lifecycle cycles, PTY descriptors restored.");
    }
    public static void main(String[] args) throws Exception {
        try {
            NativeSession.open("/missing-elite-shell", new String[]{"sh"}, ENV, "/", 4, 40);
            throw new AssertionError("Missing executable accepted");
        } catch (IOException expected) {}
        try {
            NativeSession.open("/bin/sh", new String[]{"sh\0"}, ENV, "/", 4, 40);
            throw new AssertionError("Embedded NUL accepted");
        } catch (IllegalArgumentException expected) {}
        try (NativeSession s = NativeSession.open("/bin/sh",
                new String[]{"sh", "-c",
                "IFS= read -r value; printf '\\033[2J\\033[H\\033[32m%s\\033[0m' \"$value\"; exit 7"},
                ENV, "/", 4, 40)) {
            s.resize(7, 17);
            int[] initial = s.snapshot();
            check(initial.length == 5 + 7*17*NativeSession.CELL_FIELDS + 7 && initial[0] == 7 && initial[1] == 17, "resize");
            byte[] input = "Elite \u00e9 \ud83d\ude80\n".getBytes(StandardCharsets.UTF_8);
            check(s.write(input) == input.length, "input");
            drain(s);
            int[] cells = s.snapshot();
            int[] expected = {'E','l','i','t','e',' ',0xe9,' ',0x1f680};
            for (int i = 0; i < expected.length; i++)
                check(cells[5+NativeSession.CELL_FIELDS*i] == expected[i] && cells[6+NativeSession.CELL_FIELDS*i] == 2, "UTF-8/color");
            int exit = -1;
            for (int i = 0; i < 100 && exit == -1; i++) {
                exit = s.exitCode();
                if (exit == -1) Thread.sleep(10);
            }
            check(exit == 7 && s.exitCode() == 7, "exit status");
        }
        NativeSession s = NativeSession.open("/bin/sh",
            new String[]{"sh", "-c", "read x"}, ENV, "/", 4, 40);
        s.close();
        s.close();
        try {
            s.snapshot();
            throw new AssertionError("Closed session accessed");
        } catch (IllegalStateException expected) {}
        handleSafety();capacityAndCleanup();
        System.out.println("JNI: startup failure, validation, real PTY, Unicode, resize, exit and close passed.");
    }
}
