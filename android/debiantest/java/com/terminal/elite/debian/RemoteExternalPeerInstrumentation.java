package com.terminal.elite.debian;
import android.app.Activity;
import android.app.Instrumentation;
import android.os.Bundle;
import com.terminal.elite.debian.test.DebianTestApplication;
import java.io.*;
import java.net.*;
import java.nio.charset.StandardCharsets;
import java.nio.file.*;
import java.util.concurrent.TimeUnit;

/** One disposable server-side LAN test. No production credentials. */
public final class RemoteExternalPeerInstrumentation extends Instrumentation {
    private String publicKey,nonce;
    @Override public void onCreate(Bundle b){super.onCreate(b);publicKey=b.getString("clientkey","");nonce=b.getString("nonce","");start();}
    private static void check(boolean b,String m)throws IOException{if(!b)throw new IOException(m);}
    @Override public void onStart(){
        Bundle out=new Bundle();int result=Activity.RESULT_CANCELED;
        DebianTestApplication app=(DebianTestApplication)getTargetContext().getApplicationContext();
        DebianRemote remote=null;DebianRemote.Options before=null;DebianAccount.Profile p=null;Path done=null,remoteFile=null;
        try{
            check("com.terminal.elite.debian.audit".equals(app.getPackageName()),"Audit only");
            check(nonce.matches("[a-f0-9]{16}")&&DebianRemote.validKey(publicKey),"Invalid fixture");
            DebianEnvironment env=app.prepare();DebianAccount account=app.account();p=account.current();
            check(p!=null&&"aptfixture".equals(p.name)&&!p.admin,"Expected fixture account");
            remote=app.remote();before=remote.options();check(!before.enabled&&!remote.running(),"Service must be disabled");
            Path home=env.root().toPath().resolve(p.guestHome().substring(1));
            done=home.resolve("elite-lan-done-"+nonce);remoteFile=home.resolve("elite-lan-file-"+nonce);
            check(!Files.exists(done,LinkOption.NOFOLLOW_LINKS)&&!Files.exists(remoteFile,LinkOption.NOFOLLOW_LINKS),"Fixture conflict");
            int port;try(ServerSocket s=new ServerSocket(0)){port=s.getLocalPort();}
            remote.configure(p,new DebianRemote.Options(true,port,true,false,true,publicKey));remote.start(p);
            String endpoint=remote.endpoint();
            String hostKey=new String(Files.readAllBytes(env.root().toPath().resolve("etc/ssh/ssh_host_ed25519_key.pub")),StandardCharsets.US_ASCII).trim();
            String[] fields=hostKey.split("\\s+",3);check(fields.length>=2&&DebianRemote.validKey(hostKey),"Host key invalid");
            Bundle ready=new Bundle();ready.putString("endpoint",endpoint);ready.putString("hostkey",fields[0]+" "+fields[1]);sendStatus(1,ready);
            long deadline=System.nanoTime()+TimeUnit.SECONDS.toNanos(90);
            while(!Files.isRegularFile(done,LinkOption.NOFOLLOW_LINKS)&&System.nanoTime()<deadline&&remote.running())Thread.sleep(100);
            check(Files.isRegularFile(done,LinkOption.NOFOLLOW_LINKS),"External peer did not complete");
            check(new String(Files.readAllBytes(done),StandardCharsets.US_ASCII).equals(nonce),"Unexpected external marker");
            check(!Files.exists(remoteFile,LinkOption.NOFOLLOW_LINKS),"Remote transfer fixture not removed");
            out.putString("lan","ELITE_EXTERNAL_LAN_PEER_OK");result=Activity.RESULT_OK;
        }catch(Exception|AssertionError e){out.putString("failure",e.getMessage());}
        finally{
            try{
                if(remote!=null&&before!=null&&p!=null){remote.stop();remote.configure(p,before);check(!remote.options().enabled&&!remote.running(),"Listener not restored");}
                if(done!=null)Files.deleteIfExists(done);if(remoteFile!=null)Files.deleteIfExists(remoteFile);
            }catch(Exception e){out.putString("cleanup","Fixture cleanup failed");result=Activity.RESULT_CANCELED;}
        }
        finish(result,out);
    }
}
