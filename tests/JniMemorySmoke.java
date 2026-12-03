import com.terminal.elite.engine.NativeSession;

/** Run with a JVM heap smaller than the maximum v5 snapshot (14 MiB). */
public final class JniMemorySmoke {
    public static void main(String[] args) throws Exception {
        try(NativeSession session=NativeSession.open("/bin/sh",
            new String[]{"sh","-c","read x"},new String[]{"PATH=/usr/bin:/bin"},"/",512,512)) {
            boolean rejected=false;
            try { session.snapshot(); }
            catch(OutOfMemoryError expected) { rejected=true; }
            if(!rejected) throw new AssertionError("Run with -Xmx12m to force snapshot allocation failure");
            session.resize(4,40);
            if(session.snapshot()[0]!=4 || session.snapshot()[1]!=40)
                throw new AssertionError("Native lease retained after OOM");
        }
        System.out.println("JNI memory: real Java snapshot OOM, resize recovery and close passed.");
    }
}
