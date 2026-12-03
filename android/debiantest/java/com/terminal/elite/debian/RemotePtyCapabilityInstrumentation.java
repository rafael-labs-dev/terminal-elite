package com.terminal.elite.debian;
import android.app.Activity;
import android.app.Instrumentation;
import android.os.Bundle;
import java.io.*;
import java.nio.charset.StandardCharsets;
import java.util.*;
import java.util.concurrent.TimeUnit;

/** Probe only a process's own descriptors; never bind the whole host /proc. */
public final class RemotePtyCapabilityInstrumentation extends Instrumentation {
    @Override public void onCreate(Bundle args){super.onCreate(args);start();}
    @Override public void onStart(){
        Bundle out=new Bundle();int result=Activity.RESULT_CANCELED;
        try{
            if(!"com.terminal.elite.debian.audit".equals(getTargetContext().getPackageName()))throw new IOException("Audit package required");
            DebianEnvironment env=DebianEnvironment.prepare(getTargetContext());
            DebianAccount a=new DebianAccount(getTargetContext(),env);
            String py=String.join("\n",
                "import os",
                "m,s=os.openpty()",
                "try:",
                " print('ISATTY',os.isatty(s))",
                " try: print('TTYNAME',os.ttyname(s))",
                " except OSError as e: print('TTYNAME_ERROR',e)",
                " try:",
                "  name=os.readlink('/proc/self/fd/'+str(s))",
                "  print('SELF_FD',name)",
                "  assert os.stat(name).st_ino==os.fstat(s).st_ino",
                "  print('SAME_DEVICE',os.stat(name).st_rdev==os.fstat(s).st_rdev)",
                " except (OSError,AssertionError) as e: print('SELF_FD_ERROR',e)",
                "finally: os.close(s);os.close(m)");
            for(String variant:new String[]{"baseline","self-fd"}){
                ProcessBuilder pb=a.command("0:0","/root","/usr/bin/python3","-c",py);
                if(variant.equals("self-fd")){pb.command().add(1,"/proc/self/fd:/proc/self/fd!");pb.command().add(1,"-b");}
                Process p=pb.start();p.getOutputStream().close();
                if(!p.waitFor(20,TimeUnit.SECONDS)){p.destroyForcibly();throw new IOException("PTY probe timed out");}
                ByteArrayOutputStream bytes=new ByteArrayOutputStream();
                try(InputStream in=p.getInputStream()){byte[] buffer=new byte[4096];int n;while((n=in.read(buffer))!=-1){if(bytes.size()<8192)bytes.write(buffer,0,n);}}
                out.putString(variant,"exit="+p.exitValue()+"\n"+bytes.toString("UTF-8"));
            }
            result=Activity.RESULT_OK;
        }catch(Exception e){out.putString("failure",e.toString());}
        finish(result,out);
    }
}
