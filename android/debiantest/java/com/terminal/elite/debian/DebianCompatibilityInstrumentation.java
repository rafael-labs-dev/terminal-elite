package com.terminal.elite.debian;

import android.app.Activity;
import android.app.Instrumentation;
import android.os.Bundle;
import java.io.*;
import java.nio.charset.StandardCharsets;
import java.nio.file.*;
import java.util.*;
import java.util.regex.*;

/** Read-only capabilities and real guest operations in a disposable /tmp
 * directory. No package installation, credentials, or actual projects. */
public final class DebianCompatibilityInstrumentation extends Instrumentation {
    @Override public void onCreate(Bundle b){super.onCreate(b);start();}
    private static void check(boolean b,String s)throws IOException{if(!b)throw new IOException(s);}
    private static String total(InputStream input)throws IOException{
        try(BufferedReader r=new BufferedReader(new InputStreamReader(input,StandardCharsets.US_ASCII))){
            for(int i=0;i<128;i++){
                String line=r.readLine();if(line==null)break;
                Matcher m=Pattern.compile("^MemTotal:\\s+([0-9]+)\\s+kB\\s*$").matcher(line);
                if(m.matches())return m.group(1);
            }
        }
        throw new IOException("MemTotal absent");
    }
    @Override public void onStart(){
        Bundle out=new Bundle();int status=Activity.RESULT_CANCELED;
        Path fixture=null;
        try{
            check("com.terminal.elite.debian.audit".equals(getTargetContext().getPackageName()),"Audit only");
            DebianEnvironment e=DebianEnvironment.prepare(getTargetContext());
            DebianAccount a=new DebianAccount(getTargetContext(),e);
            DebianAccount.Profile p=a.current();
            check(p!=null&&"aptfixture".equals(p.name)&&!p.admin,"Audit profile required");
            String identity=p.uid+":"+p.gid,home=p.guestHome();
            out.putString("android_uid",Integer.toString(android.os.Process.myUid()));
            String host=null;
            try{host=total(new FileInputStream("/proc/meminfo"));out.putString("android_memtotal_kib",host);}
            catch(IOException|SecurityException x){out.putString("android_meminfo","Unavailable: "+x.getClass().getSimpleName()+": "+x.getMessage());}
            StringBuilder caps=new StringBuilder();
            for(String path:new String[]{"/proc/meminfo","/proc/stat","/proc/uptime","/proc/loadavg","/proc/cpuinfo","/proc/self/status"})
                caps.append(path).append('=').append(DebianKernelAccess.readable(path)).append('\n');
            out.putString("android_kernel_access",caps.toString());
            List<String> args=new ArrayList<>();DebianKernelAccess.appendProc(e.root(),args);
            check(args.equals(Arrays.asList("-b","/proc:/proc!")),"Unexpected proc bind");
            check(Arrays.asList(e.interactive(getTargetContext(),null,p).argv).contains("/proc:/proc!"),"PTY missing proc");
            check(a.command(identity,home,"/bin/true").command().contains("/proc:/proc!"),"Command launch missing proc");
            String fs=a.run(identity,home,20,null,false,"/usr/bin/stat","-f","-c","%T","/proc").trim();
            check(fs.equals("proc"),"Guest procfs type: "+fs);
            out.putString("procfs","ELITE_REAL_PROCFS_TYPE_OK");
            String guestCaps=a.run(identity,home,20,null,false,"/bin/sh","-c",
                "for p in /proc/meminfo /proc/stat /proc/uptime /proc/loadavg /proc/cpuinfo /proc/self/status; do if head -c 1 \"$p\" >/dev/null 2>&1; then printf '%s=true\\n' \"$p\"; else printf '%s=false\\n' \"$p\"; fi; done");
            out.putString("guest_kernel_access",guestCaps);
            // Compare stable, kernel-provided total, not changing free/available figures.
            if(host!=null){
                String guest=a.run(identity,home,20,null,false,"/bin/cat","/proc/meminfo");
                String got=total(new ByteArrayInputStream(guest.getBytes(StandardCharsets.US_ASCII)));
                check(host.equals(got),"Kernel MemTotal mismatch");
                String free=a.run(identity,home,20,null,false,"/usr/bin/free","-b");
                Matcher m=Pattern.compile("(?m)^Mem:\\s+(\\d+)").matcher(free);
                check(m.find()&&Long.parseLong(m.group(1))==Long.parseLong(host)*1024L,"free total is not kernel total");
                String human=a.run(identity,home,20,null,false,"/usr/bin/free","-h");
                check(human.contains("Mem:")&&human.contains("Swap:"),"free output missing");
                String rootFree=a.root(20,"/usr/bin/free","-h");
                check(rootFree.contains("Mem:")&&rootFree.contains("Swap:"),"Root free output missing");
                out.putString("free",human.trim());
                out.putString("memory","ELITE_REAL_KERNEL_MEMINFO_AND_FREE_OK");
            }else{
                String result=a.run(identity,home,20,null,false,"/bin/sh","-c",
                    "free -h; rc=$?; printf '\\nELITE_FREE_EXIT_%s\\n' \"$rc\"");
                check(!result.contains("ELITE_FREE_EXIT_0"),"Unexpected free success with denied procfs");
                out.putString("free",result);
                out.putString("memory","ELITE_ANDROID_MEMINFO_DENIED_NO_SIMULATION");
            }
            fixture=Files.createTempDirectory(e.root().toPath().resolve("tmp"),"elite-linux-probe-");
            String guestDir="/tmp/"+fixture.getFileName();
            String probe=String.join("\n",
                "set -eu",
                "test \"$(id -u)\" = "+p.uid,
                "test \"$(dpkg --print-architecture)\" = arm64",
                "test \"$(uname -m)\" = aarch64",
                "test \"$(getconf GNU_LIBC_VERSION | cut -d ' ' -f1)\" = glibc",
                "test \"$HOME\" = '"+home+"'",
                "cd '"+guestDir+"'",
                "printf '%s\\n' ELITE_REAL_FILE > source",
                "chmod 600 source",
                "ln -s source link",
                "test \"$(stat -c %a source)\" = 600",
                "test \"$(cat link)\" = ELITE_REAL_FILE",
                "tar -czf archive.tar.gz source",
                "mkdir restored",
                "tar -xzf archive.tar.gz -C restored",
                "cmp source restored/source",
                "printf 'ELITE_POSIX_FILE_SHELL_GLIBC_OK\\n'",
                "for cmd in 'df -h .' 'ps -e' 'uptime' 'node --version' 'npm --version' 'git --version' 'python3 --version' 'apt --version' 'dpkg --version'; do",
                " if /bin/sh -c \"$cmd\" > result 2>&1; then rc=0; else rc=$?; fi",
                " printf '%s => exit %s: ' \"$cmd\" \"$rc\"; head -n 1 result",
                "done",
                "if command -v node >/dev/null; then node -e 'if(6*7!==42)process.exit(1);console.log(\"ELITE_NODE_EXEC_OK\")'; fi",
                "if command -v python3 >/dev/null; then python3 -I -B -c 'assert sum([20,22])==42; print(\"ELITE_PYTHON_EXEC_OK\")'; fi",
                "if command -v git >/dev/null; then GIT_CONFIG_GLOBAL=/dev/null GIT_CONFIG_SYSTEM=/dev/null git init --quiet local-repo; test -d local-repo/.git; printf 'ELITE_GIT_LOCAL_EXEC_OK\\n'; fi");
            String results=a.run(identity,home,60,null,false,"/bin/bash","--noprofile","--norc","-c",probe);
            check(results.contains("ELITE_POSIX_FILE_SHELL_GLIBC_OK"),"File operations failed");
            out.putString("commands",results);
            check(a.root(30,"/usr/bin/dpkg","--audit").trim().isEmpty(),"DPKG audit not empty");
            a.root(30,"/usr/bin/apt-get","check");
            out.putString("packages","ELITE_REAL_APT_DPKG_CONSISTENCY_OK");
            status=Activity.RESULT_OK;
        }catch(Exception|AssertionError e){out.putString("failure",e.toString());}
        finally{
            if(fixture!=null)try{
                Files.walkFileTree(fixture,new SimpleFileVisitor<Path>(){
                    @Override public FileVisitResult visitFile(Path f,java.nio.file.attribute.BasicFileAttributes a)throws IOException{Files.delete(f);return FileVisitResult.CONTINUE;}
                    @Override public FileVisitResult postVisitDirectory(Path d,IOException e)throws IOException{if(e!=null)throw e;Files.delete(d);return FileVisitResult.CONTINUE;}
                });
            }catch(IOException e){out.putString("cleanup","Fixture cleanup failed");status=Activity.RESULT_CANCELED;}
        }
        finish(status,out);
    }
}
