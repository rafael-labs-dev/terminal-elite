package com.terminal.elite.debian;

import android.app.Activity;
import android.app.Instrumentation;
import android.content.Context;
import android.os.Bundle;
import java.io.*;
import java.net.*;
import java.nio.charset.StandardCharsets;
import java.nio.file.*;
import java.util.*;

/** Trust and bidirectional SFTP proof on the existing disposable account.
 * Never changes the account secret, never touches Android host credentials. */
public final class RemoteTrustInstrumentation extends Instrumentation {
    @Override public void onCreate(Bundle args){super.onCreate(args);start();}
    private static void check(boolean ok,String message)throws IOException{if(!ok)throw new IOException(message);}
    private static String run(DebianAccount a,String[] argv)throws IOException{return a.root(30,argv);}
    private static String[] ssh(String ip,int port,String user,String key,String known,String command){
        return new String[]{"/usr/bin/ssh","-F","/dev/null","-o","BatchMode=yes","-o","StrictHostKeyChecking=yes","-o","GlobalKnownHostsFile=/dev/null","-o","UserKnownHostsFile="+known,"-o","IdentitiesOnly=yes","-o","IdentityAgent=none","-o","ConnectTimeout=5","-i",key,"-p",Integer.toString(port),user+"@"+ip,command};
    }
    private static void reject(DebianAccount a,String[] command)throws IOException{
        try{run(a,command);}catch(IOException expected){return;}
        throw new IOException("Unexpected successful SSH authentication");
    }
    private static boolean reachable(String ip,int port){
        try(Socket s=new Socket()){s.connect(new InetSocketAddress(ip,port),400);return true;}
        catch(IOException expected){return false;}
    }
    private static void cleanFixtures(Path root)throws IOException{
        // Only files produced by this instrumentation in its private audit
        // directory; never follow a symbolic link or remove an unknown file.
        Set<String> names=new HashSet<>(Arrays.asList("client","client.pub","other","other.pub","known","upload.txt","download.txt"));
        try(DirectoryStream<Path> dirs=Files.newDirectoryStream(root,"elite-remote-trust.*")){
            for(Path dir:dirs){
                check(dir.getFileName().toString().matches("elite-remote-trust[.][A-Za-z0-9]+")&&Files.isDirectory(dir,LinkOption.NOFOLLOW_LINKS),"Unexpected trust fixture directory");
                ArrayList<Path> children=new ArrayList<>();
                try(DirectoryStream<Path> files=Files.newDirectoryStream(dir)){for(Path f:files){
                    check(names.contains(f.getFileName().toString())&&Files.isRegularFile(f,LinkOption.NOFOLLOW_LINKS),"Unknown trust fixture entry");
                    children.add(f);
                }}
                for(Path f:children)Files.delete(f);
                Files.delete(dir);
            }
        }
    }
    @Override public void onStart(){
        Bundle out=new Bundle();int code=Activity.RESULT_CANCELED;String phase="prepare";
        DebianRemote remote=null;DebianRemote.Options before=null;DebianAccount.Profile profile=null;DebianAccount account=null;Path fixtureRoot=null;
        try{
            Context c=getTargetContext();
            check("com.terminal.elite.debian.audit".equals(c.getPackageName()),"Audit package required");
            DebianEnvironment env=DebianEnvironment.prepare(c);
            account=new DebianAccount(c,env);
            profile=account.current();
            check(profile!=null&&"aptfixture".equals(profile.name)&&!profile.admin,"Existing non-administrative audit account required");
            remote=new DebianRemote(c,env,account);before=remote.options();
            check(!before.enabled&&!remote.running(),"Remote consent state must be disabled");
            fixtureRoot=env.root().toPath().resolve("root");
            cleanFixtures(fixtureRoot);
            account.installPackage("openssh-server","usr/sbin/sshd");
            String base=account.root(20,"/usr/bin/mktemp","-d","/root/elite-remote-trust.XXXXXX").trim();
            check(base.matches("/root/elite-remote-trust[.][A-Za-z0-9]+"),"Fixture directory invalid");
            String key=base+"/client",other=base+"/other",known=base+"/known";
            account.root(30,"/usr/bin/ssh-keygen","-q","-t","ed25519","-N","","-f",key);
            account.root(30,"/usr/bin/ssh-keygen","-q","-t","ed25519","-N","","-f",other);
            String pub=new String(Files.readAllBytes(env.root().toPath().resolve(key.substring(1)+".pub")),StandardCharsets.US_ASCII).trim();
            String wrong=new String(Files.readAllBytes(env.root().toPath().resolve(other.substring(1)+".pub")),StandardCharsets.US_ASCII).trim();
            int port;try(ServerSocket s=new ServerSocket(0)){port=s.getLocalPort();}
            phase="configure";
            remote.configure(profile,new DebianRemote.Options(true,port,true,false,true,pub));
            check(!remote.running(),"Unexpected auto-start");
            remote.start(profile);
            String endpoint=remote.endpoint(),ip=endpoint.substring(0,endpoint.lastIndexOf(':'));
            check(InetAddress.getByName(ip).isSiteLocalAddress(),"Not a private listener");
            Path knownPath=env.root().toPath().resolve(known.substring(1));
            String hostkey=new String(Files.readAllBytes(env.root().toPath().resolve("etc/ssh/ssh_host_ed25519_key.pub")),StandardCharsets.US_ASCII).trim();
            String prefix="["+ip+"]:"+port+" ";
            phase="unknown host";
            reject(account,ssh(ip,port,profile.name,key,known,"id -un"));
            check(!Files.exists(knownPath),"Unknown host automatically trusted");
            phase="changed host";
            Files.write(knownPath,(prefix+wrong+"\n").getBytes(StandardCharsets.US_ASCII));
            reject(account,ssh(ip,port,profile.name,key,known,"id -un"));
            check(new String(Files.readAllBytes(knownPath),StandardCharsets.US_ASCII).equals(prefix+wrong+"\n"),"Changed host automatically replaced");
            phase="pinned host";
            Files.write(knownPath,(prefix+hostkey+"\n").getBytes(StandardCharsets.US_ASCII));
            check(profile.name.equals(run(account,ssh(ip,port,profile.name,key,known,"id -un")).trim()),"Verified SSH identity failed");
            reject(account,ssh(ip,port,profile.name,other,known,"id -un"));
            reject(account,ssh(ip,port,"root",key,known,"id -un"));
            out.putString("trust","ELITE_SSH_UNKNOWN_CHANGED_PINNED_HOST_OK");
            out.putString("guards","ELITE_SSH_UNAUTHORIZED_KEY_ROOT_DENIED_OK");
            phase="sftp roundtrip";
            String marker="elite-stage9-"+UUID.randomUUID()+".txt";
            String payload="ELITE_SFTP_ROUNDTRIP_"+UUID.randomUUID();
            Path upload=env.root().toPath().resolve(base.substring(1)+"/upload.txt");
            Files.write(upload,payload.getBytes(StandardCharsets.US_ASCII));
            String[] sftp={"/usr/bin/sftp","-F","/dev/null","-o","BatchMode=yes","-o","StrictHostKeyChecking=yes","-o","GlobalKnownHostsFile=/dev/null","-o","UserKnownHostsFile="+known,"-o","IdentitiesOnly=yes","-o","IdentityAgent=none","-o","ConnectTimeout=5","-i",key,"-P",Integer.toString(port),"-b","-",profile.name+"@"+ip};
            String batch="put "+base+"/upload.txt "+marker+"\nget "+marker+" "+base+"/download.txt\nrm "+marker+"\n";
            account.run("0:0","/root",30,batch.getBytes(StandardCharsets.US_ASCII),false,sftp);
            check(Arrays.equals(Files.readAllBytes(upload),Files.readAllBytes(env.root().toPath().resolve(base.substring(1)+"/download.txt"))),"SFTP content mismatch");
            check(!Files.exists(env.root().toPath().resolve(profile.guestHome().substring(1)+"/"+marker)),"Remote fixture not removed");
            out.putString("sftp","ELITE_SFTP_UPLOAD_DOWNLOAD_INTEGRITY_OK");
            phase="stop and reconnect";
            remote.stop();check(!reachable(ip,port),"Listener persisted");
            remote.start(profile);
            check(profile.name.equals(run(account,ssh(ip,port,profile.name,key,known,"id -un")).trim()),"Pinned reconnect failed");
            remote.stop();check(!reachable(ip,port),"Restarted listener persisted");
            out.putString("reconnect","ELITE_SSH_PINNED_RECONNECT_STOP_OK");
            code=Activity.RESULT_OK;
        }catch(Exception|AssertionError e){out.putString("failure",phase+": "+e.getMessage());}
        finally{
            try{if(remote!=null&&before!=null&&profile!=null){remote.stop();remote.configure(profile,before);check(!remote.options().enabled&&!remote.running(),"Remote consent state not restored");}if(fixtureRoot!=null){cleanFixtures(fixtureRoot);out.putString("cleanup","ELITE_REMOTE_TEST_KEYS_REMOVED_OK");}}
            catch(Exception e){out.putString("cleanup","Remote state restoration failed");code=Activity.RESULT_CANCELED;}
        }
        finish(code,out);
    }
}
