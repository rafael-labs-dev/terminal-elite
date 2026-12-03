package com.terminal.elite.debian.probe;

import android.app.Activity;
import android.app.Instrumentation;
import android.content.Context;
import android.os.Bundle;
import android.os.SystemClock;
import android.system.Os;
import com.terminal.elite.engine.NativeSession;
import java.io.File;
import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.MessageDigest;
import java.util.concurrent.TimeUnit;

/** Isolated experimental bridge; never accesses the installed product or its data. */
public final class PtyProbe extends Instrumentation {
    private File work, root, libs, tmp, proot, loader;
    private static final String ROOTFS_SHA =
        "f4174763674745d5aa978ea067da5da0c9d9bf0d9e780f3a5d12d6379f99de0a";

    private static void check(boolean ok, String message) throws IOException {
        if (!ok) throw new IOException(message);
    }
    private static String hex(byte[] data) {
        StringBuilder s = new StringBuilder();
        for (byte b : data) s.append(String.format(java.util.Locale.ROOT, "%02x", b & 255));
        return s.toString();
    }
    private void prepare(Context c) throws Exception {
        work = Files.createTempDirectory(c.getFilesDir().toPath(), "debian-pty-").toFile();
        root = new File(work, "rootfs"); libs = new File(work, "libs"); tmp = new File(work, "tmp");
        check(root.mkdir() && libs.mkdir() && tmp.mkdir(), "mkdir");
        File nativeDir = new File(c.getApplicationInfo().nativeLibraryDir);
        proot = new File(nativeDir, "libprobe_proot.so"); loader = new File(nativeDir, "libprobe_loader.so");
        Os.symlink(new File(nativeDir, "libtalloc.so").getPath(), new File(libs, "libtalloc.so.2").getPath());
        File archive = new File(work, "rootfs.tar.gz");
        try (InputStream in = c.getAssets().open("rootfs.tar.gz")) { Files.copy(in, archive.toPath()); }
        MessageDigest digest = MessageDigest.getInstance("SHA-256");
        try (InputStream in = Files.newInputStream(archive.toPath())) {
            byte[] b = new byte[65536]; int n;
            while ((n = in.read(b)) != -1) digest.update(b, 0, n);
        }
        check(ROOTFS_SHA.equals(hex(digest.digest())), "rootfs hash mismatch");
        File log = new File(work, "extract.log");
        ProcessBuilder pb = new ProcessBuilder("/system/bin/toybox", "tar", "-xzof",
            archive.getPath(), "-C", root.getPath()).redirectErrorStream(true).redirectOutput(log);
        pb.environment().clear(); pb.environment().put("PATH", "/system/bin");
        Process proc = pb.start();
        proc.getOutputStream().close();
        if (!proc.waitFor(90, TimeUnit.SECONDS)) { proc.destroyForcibly(); throw new IOException("extract timeout"); }
        check(proc.exitValue() == 0, "extract failed: " + new String(Files.readAllBytes(log.toPath()), StandardCharsets.UTF_8));
        check(archive.delete(), "archive cleanup failed");
    }
    private NativeSession open(int rows, int cols) throws IOException {
        String[] argv = {proot.getPath(), "--link2symlink", "-0", "-r", root.getPath(), "-w", "/root",
            "-b", "/dev/null:/dev/null", "-b", "/dev/urandom:/dev/urandom",
            "-b", "/dev/zero:/dev/zero", "-b", "/dev/random:/dev/random",
            "-b", "/dev/tty:/dev/tty", "-b", "/dev/pts:/dev/pts",
            "/usr/bin/env", "-i", "PATH=/usr/sbin:/usr/bin:/sbin:/bin", "HOME=/root",
            "TMPDIR=/tmp", "LANG=C", "TERM=xterm-256color", "PS1=elite-debian$ ",
            "/bin/bash", "--noprofile", "--norc", "-i"};
        String[] env = {"PATH=/system/bin", "HOME="+work.getPath(), "TMPDIR="+tmp.getPath(),
            "PROOT_TMP_DIR="+tmp.getPath(), "PROOT_LOADER="+loader.getPath(),
            "LD_LIBRARY_PATH="+libs.getPath()+":"+proot.getParent(), "TERM=xterm-256color"};
        return NativeSession.open(proot.getPath(), argv, env, work.getPath(), rows, cols);
    }
    private static void send(NativeSession s, String input) throws Exception {
        byte[] b = input.getBytes(StandardCharsets.UTF_8);
        int i = 0; long end = SystemClock.elapsedRealtime() + 5000;
        while (i < b.length && SystemClock.elapsedRealtime() < end) {
            int n = s.write(java.util.Arrays.copyOfRange(b, i, b.length));
            i += n; s.poll(20);
        }
        check(i == b.length, "PTY write timeout");
    }
    private String screen(NativeSession s) {
        int[] snap = s.snapshot(); StringBuilder b = new StringBuilder();
        int count = snap[0]*snap[1];
        for (int i=0;i<count;i++) {
            int cp = snap[5+i*NativeSession.CELL_FIELDS];
            if (cp > 0 && Character.isValidCodePoint(cp)) b.appendCodePoint(cp);
            if ((i+1)%snap[1]==0) b.append('\n');
        }
        return b.toString();
    }
    private String await(NativeSession a, NativeSession other, String name) throws Exception {
        Path done = root.toPath().resolve("root").resolve(name+".done");
        long end = SystemClock.elapsedRealtime()+20000;
        while (SystemClock.elapsedRealtime()<end) {
            a.poll(30); if(other!=null)other.poll(10);
            if(Files.isRegularFile(done)) return new String(Files.readAllBytes(done),StandardCharsets.UTF_8).trim();
            if(a.exitCode()!=-1)throw new IOException("PTY exited: "+a.exitCode()+" "+screen(a));
        }
        throw new IOException("Timeout: "+name+" screen="+screen(a));
    }
    private void exit(NativeSession a) throws Exception {
        send(a,"exit 0\n");
        long end = SystemClock.elapsedRealtime()+10000;
        while(a.exitCode()==-1 && SystemClock.elapsedRealtime()<end)a.poll(50);
        check(a.exitCode()==0,"PTY exit not clean");
    }
    @Override public void onCreate(Bundle args) { super.onCreate(args); start(); }
    @Override public void onStart() {
        Bundle result=new Bundle(); int code=Activity.RESULT_CANCELED; String phase="init";
        try {
            Context c=getTargetContext(); int uid=android.os.Process.myUid();
            check(uid>=10000 && c.getApplicationInfo().targetSdkVersion==35,"wrong app UID/target");
            result.putString("app_uid",Integer.toString(uid)); result.putString("target_sdk","35");
            prepare(c); phase="interactive";
            try(NativeSession a=open(24,80); NativeSession b=open(30,90)) {
                send(a,"{ cat /etc/debian_version; dpkg --print-architecture; apt --version; stty size; printf '%s\\n' session-a > /root/shared-proof; } > /root/a.tmp && mv /root/a.tmp /root/a.done\n");
                String first=await(a,b,"a");
                check(first.contains("13.8")&&first.contains("arm64")&&first.contains("apt 3.0.4")&&first.contains("24 80"),"Unexpected first PTY: "+first);
                result.putString("session_a",first);
                send(b,"{ cat /root/shared-proof; stty size; } >/root/b.tmp && mv /root/b.tmp /root/b.done\n");
                String second=await(b,a,"b");
                check(second.contains("session-a")&&second.contains("30 90"),"Unexpected concurrent PTY: "+second);
                result.putString("session_b",second);
                phase="resize";
                a.resize(32,100);
                send(a,"stty size >/root/resize.tmp && mv /root/resize.tmp /root/resize.done\n");
                check("32 100".equals(await(a,b,"resize")),"resize failed");
                result.putString("resize","32 100");
                phase="exit";
                exit(a);
                send(b,"cat /root/shared-proof >/root/after.tmp && mv /root/after.tmp /root/after.done\n");
                check("session-a".equals(await(b,null,"after")),"second session failed after first exit");
                exit(b);
            }
            phase="reopen";
            try(NativeSession c3=open(24,80)){
                send(c3,"cat /root/shared-proof >/root/reopen.tmp && mv /root/reopen.tmp /root/reopen.done\n");
                check("session-a".equals(await(c3,null,"reopen")),"persistent data missing");
                exit(c3);
            }
            result.putString("stream","ELITE_DEBIAN_NATIVE_PTY_OK\n");
            code=Activity.RESULT_OK;
        } catch(Exception | AssertionError e) {
            result.putString("stream","ELITE_DEBIAN_NATIVE_PTY_FAILED phase="+phase+" error="+e+"\n");
        }
        finish(code,result);
    }
}
