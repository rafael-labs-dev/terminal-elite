package com.terminal.elite.debian.test;

import android.app.Activity;
import android.app.Instrumentation;
import android.os.Bundle;
import android.os.Environment;
import android.os.SystemClock;
import com.terminal.elite.debian.DebianEnvironment;
import com.terminal.elite.engine.NativeSession;
import com.terminal.elite.product.StorageLocations;
import java.io.*;
import java.nio.charset.StandardCharsets;
import java.nio.file.*;
import java.util.Arrays;

/** Uses only disposable fixtures. Permission is granted/revoked by the owner
 * through Android Settings, never by this instrumentation. */
@SuppressWarnings("deprecation")
public final class DebianSharedStorageInstrumentation extends Instrumentation {
    private boolean granted;
    @Override public void onCreate(Bundle args){super.onCreate(args);granted="true".equals(args.getString("granted"));start();}
    private static void check(boolean condition,String message)throws IOException{if(!condition)throw new IOException(message);}
    private static void reject(DebianEnvironment env,android.content.Context c,File f)throws Exception{
        boolean denied=false;try{env.interactive(c,f);}catch(IOException expected){denied=true;}
        check(denied,"Unexpected accepted directory");
    }
    @Override public void onStart(){
        Bundle r=new Bundle();int code=Activity.RESULT_CANCELED;
        try{
            android.content.Context c=getTargetContext();
            check(StorageLocations.sharedGranted(c)==granted,"Unexpected Android permission state");
            DebianEnvironment env=DebianEnvironment.prepare(c);
            File shared=Environment.getExternalStorageDirectory().getCanonicalFile();
            File downloads=Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOWNLOADS).getCanonicalFile();
            reject(env,c,shared);
            reject(env,c,new File(shared,"Android"));
            if(!granted){
                reject(env,c,downloads);
                check(StorageLocations.canRequestShared(c),"Request capability missing");
                check(StorageLocations.available(c,env.home()).size()==2,"Shared root exposed");
                r.putString("stream","ELITE_DEBIAN_SHARED_DENIED_OK\n");
            }else{
                check(StorageLocations.available(c,env.home()).size()==3,"Granted root missing");
                Path fixture=Files.createTempDirectory(downloads.toPath(),"elite-debian-proof-");
                Path original=fixture.resolve("android.txt"),written=fixture.resolve("debian.txt");
                Path result=Files.createTempFile(env.home().toPath(),"shared-proof-",".log");
                try{
                    Files.write(original,"ANDROID_ORIGIN".getBytes(StandardCharsets.US_ASCII));
                    DebianEnvironment.Launch launch=env.interactive(c,fixture.toFile());
                    check("/mnt/elite-shared".equals(launch.cwd),"Guest cwd mismatch");
                    check(Arrays.asList(launch.argv).contains(fixture.toString()+":/mnt/elite-shared"),"Selected subtree not bound");
                    try(NativeSession s=NativeSession.open(env.executable(),launch.argv,env.environment(),env.work().getPath(),24,80)){
                        String command="pwd && test -t 0 && test \"$(cat android.txt)\" = ANDROID_ORIGIN && printf DEBIAN_ORIGIN > debian.txt && printf SHARED_OK > /root/"+result.getFileName()+"\n";
                        byte[] bytes=command.getBytes(StandardCharsets.UTF_8);
                        int off=0;long end=SystemClock.elapsedRealtime()+15000;
                        while(off<bytes.length&&SystemClock.elapsedRealtime()<end){off+=s.write(Arrays.copyOfRange(bytes,off,bytes.length));s.poll(20);}
                        check(off==bytes.length,"Input not sent");
                        while(SystemClock.elapsedRealtime()<end&&Files.size(result)==0)s.poll(50);
                        check("SHARED_OK".equals(new String(Files.readAllBytes(result),StandardCharsets.US_ASCII)),"Guest write or cwd failed");
                        check("DEBIAN_ORIGIN".equals(new String(Files.readAllBytes(written),StandardCharsets.US_ASCII)),"Native readback failed");
                        s.write("exit 0\n".getBytes(StandardCharsets.US_ASCII));
                        long deadline=SystemClock.elapsedRealtime()+5000;
                        while(s.exitCode()==-1&&SystemClock.elapsedRealtime()<deadline)s.poll(50);
                        check(s.exitCode()==0,"Guest exit failed");
                    }
                }finally{
                    Files.deleteIfExists(written);Files.deleteIfExists(original);Files.deleteIfExists(fixture);Files.deleteIfExists(result);
                }
                r.putString("stream","ELITE_DEBIAN_SHARED_GRANTED_OK\n");
            }
            code=Activity.RESULT_OK;
        }catch(Exception|AssertionError e){r.putString("stream","ELITE_SHARED_FAILED "+e+"\n");}
        finish(code,r);
    }
}
