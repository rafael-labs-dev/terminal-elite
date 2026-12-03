package com.terminal.elite.debian;

import android.app.*;
import android.os.Bundle;
import com.terminal.elite.debian.test.DebianTestApplication;
import java.io.*;
import java.nio.charset.StandardCharsets;
import java.nio.file.*;
import java.util.concurrent.TimeUnit;

/** Optional PRoot SysV IPC test, no production option or new package install.
 * Existing audit Python is used for an in-memory synthetic shared segment. */
public final class DebianIpcInstrumentation extends Instrumentation {
    @Override public void onCreate(Bundle b){super.onCreate(b);start();}
    private static void check(boolean b,String s)throws IOException{if(!b)throw new IOException(s);}
    @Override public void onStart(){
        Bundle out=new Bundle();int code=Activity.RESULT_CANCELED;Path log=null;Process process=null;
        try{
            DebianTestApplication app=(DebianTestApplication)getTargetContext().getApplicationContext();
            check("com.terminal.elite.debian.audit".equals(app.getPackageName()),"Audit only");
            DebianEnvironment env=app.prepare();DebianAccount a=app.account();DebianAccount.Profile p=a.current();
            check(p!=null&&"aptfixture".equals(p.name)&&!p.admin,"Disposable audit account required");
            String script=String.join("\n",
                "import ctypes as c, os, subprocess, sys, secrets",
                "lib=c.CDLL(None,use_errno=True)",
                "lib.shmget.argtypes=[c.c_int,c.c_size_t,c.c_int];lib.shmget.restype=c.c_int",
                "lib.shmat.argtypes=[c.c_int,c.c_void_p,c.c_int];lib.shmat.restype=c.c_void_p",
                "lib.shmdt.argtypes=[c.c_void_p];lib.shmdt.restype=c.c_int",
                "lib.shmctl.argtypes=[c.c_int,c.c_int,c.c_void_p];lib.shmctl.restype=c.c_int",
                "bad=c.c_void_p(-1).value",
                "key=secrets.randbelow(0x3fffffff)+1",
                "id=lib.shmget(key,4096,0o1000|0o2000|0o600)",
                "assert id>=0, ('shmget',c.get_errno())",
                "ptr=None",
                "try:",
                " ptr=lib.shmat(id,None,0)",
                " assert ptr not in (None,bad), ('shmat',c.get_errno())",
                " c.memmove(ptr,b'ELITE_IPC_PARENT',16)",
                " child=os.fork()",
                " if child==0:",
                "  try:",
                "   other=lib.shmget(key,4096,0o600)",
                "   assert other==id",
                "   addr=lib.shmat(other,None,0)",
                "   assert addr not in (None,bad)",
                "   assert c.string_at(addr,16)==b'ELITE_IPC_PARENT'",
                "   c.memmove(addr,b'ELITE_IPC_CHILD!',16)",
                "   assert lib.shmdt(addr)==0",
                "   os._exit(0)",
                "  except BaseException: os._exit(91)",
                " _,status=os.waitpid(child,0)",
                " assert os.WIFEXITED(status) and os.WEXITSTATUS(status)==0, ('child',status)",
                " assert c.string_at(ptr,16)==b'ELITE_IPC_CHILD!'",
                "finally:",
                " if ptr not in (None,bad): assert lib.shmdt(ptr)==0",
                " assert lib.shmctl(id,0,None)==0",
                "print('ELITE_SYSV_IPC_KEYED_SHARED_MEMORY_OK')"
            );
            ProcessBuilder pb=a.command(p.uid+":"+p.gid,p.guestHome(),"/usr/bin/python3","-I","-B","-c",script);
            pb.command().add(1,"--sysvipc");
            log=Files.createTempFile(env.work().toPath(),"ipc-fixture-",".log");
            pb.redirectOutput(log.toFile());process=pb.start();process.getOutputStream().close();
            if(!process.waitFor(35,TimeUnit.SECONDS)){process.destroyForcibly();throw new IOException("IPC test timed out");}
            check(Files.size(log)<65536,"IPC test log too large");
            String response=new String(Files.readAllBytes(log),StandardCharsets.UTF_8);
            if(process.exitValue()!=0||!response.contains("ELITE_SYSV_IPC_KEYED_SHARED_MEMORY_OK")){
                out.putString("detail",response.substring(0,Math.min(response.length(),2000)));
                throw new IOException("IPC test exited "+process.exitValue());
            }
            out.putString("ipc","ELITE_SYSV_IPC_KEYED_SHARED_MEMORY_OK");code=Activity.RESULT_OK;
        }catch(Exception|AssertionError e){out.putString("failure",e.toString());}
        finally{
            if(process!=null&&process.isAlive())process.destroyForcibly();
            if(log!=null)try{Files.deleteIfExists(log);}catch(IOException e){code=Activity.RESULT_CANCELED;}
        }
        finish(code,out);
    }
}
