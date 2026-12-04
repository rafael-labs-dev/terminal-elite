package com.terminal.elite.debian;

import android.app.Activity;
import android.app.Instrumentation;
import android.content.Context;
import android.os.Bundle;
import android.os.SystemClock;
import com.terminal.elite.engine.NativeSession;
import java.util.concurrent.TimeUnit;
import java.io.*;
import java.net.*;
import java.nio.charset.StandardCharsets;
import java.nio.file.*;
import java.util.*;

/** Exercise the actual product backend with a disposable account and one
 * ephemeral client key and disposable password. No personal data or public bind. */
public final class RemoteLifecycleInstrumentation extends Instrumentation {
    @Override public void onCreate(Bundle b){super.onCreate(b);start();}
    private static void check(boolean yes,String reason)throws IOException{if(!yes)throw new IOException(reason);}
    private static boolean reachable(String ip,int port){
        try(Socket s=new Socket()){s.connect(new InetSocketAddress(ip,port),300);return true;}
        catch(IOException e){return false;}
    }
    private static String screen(NativeSession s){
        int[] cells=s.snapshot();StringBuilder text=new StringBuilder();
        for(int i=5;i<cells.length;i+=NativeSession.CELL_FIELDS){
            int cp=cells[i];if(cp>=32&&Character.isValidCodePoint(cp))text.appendCodePoint(cp);
        }
        return text.toString();
    }
    private static void passwordLogin(DebianAccount account,DebianEnvironment env,String ip,int port,char[] secret,boolean expected)throws Exception{
        String[] command={"/usr/bin/ssh","-o","StrictHostKeyChecking=yes","-o","UserKnownHostsFile=/root/elite-known-fixture","-o","PreferredAuthentications=password","-o","PubkeyAuthentication=no","-o","NumberOfPasswordPrompts=1","-o","ConnectTimeout=5","-p",Integer.toString(port),"elitefixture@"+ip,"test \"$(id -un)\" = elitefixture && test \"$(pwd)\" = /home/elitefixture"};
        List<String> args=account.command("0:0","/root",command).command();
        try(NativeSession session=NativeSession.open(env.executable(),args.toArray(new String[0]),env.environment(),env.work().getPath(),24,120)){
            long deadline=SystemClock.elapsedRealtime()+15000;
            boolean prompt=false;
            while(SystemClock.elapsedRealtime()<deadline&&session.exitCode()==-1){
                session.poll(100);
                if(screen(session).contains("password:")){prompt=true;break;}
            }
            check(prompt,"SSH password prompt unavailable");
            java.nio.CharBuffer chars=java.nio.CharBuffer.allocate(secret.length+1);chars.put(secret).put('\n').flip();
            java.nio.ByteBuffer b=StandardCharsets.UTF_8.encode(chars);byte[] bytes=new byte[b.remaining()];b.get(bytes);
            try{check(session.write(bytes)==bytes.length,"Incomplete password input");}
            finally{Arrays.fill(bytes,(byte)0);Arrays.fill(chars.array(),'\0');if(b.hasArray())Arrays.fill(b.array(),(byte)0);}
            deadline=SystemClock.elapsedRealtime()+15000;
            while(SystemClock.elapsedRealtime()<deadline&&session.exitCode()==-1)session.poll(100);
            int exit=session.exitCode();
            check(exit!=-1&&(expected?exit==0:exit!=0),"Unexpected SSH password authentication result");
        }
    }
    @Override public void onStart(){
        Bundle out=new Bundle();int code=Activity.RESULT_CANCELED;String phase="prepare";
        DebianRemote remote=null;char[] password=null;
        try{
            Context c=getTargetContext();
            DebianEnvironment env=DebianEnvironment.prepare(c);
            DebianAccount account=new DebianAccount(c,env);
            remote=new DebianRemote(c,env,account);
            check(!remote.options().enabled&&!remote.running(),"SSH enabled before consent");
            password=(UUID.randomUUID()+"!Aa9").toCharArray();
            DebianAccount.Profile p=account.apply("elitefixture",password,false,false,true,true,(n,t)->{});
            phase="key fixture";
            account.installPackage("openssh-server","usr/sbin/sshd");
            account.root(20,"/usr/bin/ssh-keygen","-q","-t","ed25519","-N","","-f","/root/elite-client-fixture");
            String pub=new String(Files.readAllBytes(env.root().toPath().resolve("root/elite-client-fixture.pub")),StandardCharsets.US_ASCII).trim();
            check(DebianRemote.validKey(pub),"Test key invalid");
            account.root(20,"/usr/bin/ssh-keygen","-q","-t","ed25519","-N","","-f","/root/elite-client-second");
            String second=new String(Files.readAllBytes(env.root().toPath().resolve("root/elite-client-second.pub")),StandardCharsets.US_ASCII).trim();
            check(DebianRemote.validKeys(pub+"\n"+second)&&!DebianRemote.validKeys(pub+"\n"+pub)&&!DebianRemote.validKeys(pub+"\ninvalid"),"Authorized key validation failed");
            int port;try(ServerSocket s=new ServerSocket(0)){port=s.getLocalPort();}
            phase="configure";
            DebianRemote.Options options=new DebianRemote.Options(true,port,true,false,true,pub+"\n"+second);
            remote.configure(p,options);
            check(!remote.running()&&remote.options().enabled&&!remote.options().autostart,"Unexpected automatic launch");
            phase="start";
            remote.start(p);
            String endpoint=remote.endpoint();
            check(endpoint.endsWith(":"+port),"Unexpected listener endpoint");
            String ip=endpoint.substring(0,endpoint.lastIndexOf(':'));
            check(InetAddress.getByName(ip).isSiteLocalAddress(),"Non-private listener");
            Path known=env.root().toPath().resolve("root/elite-known-fixture");
            String hostkey=new String(Files.readAllBytes(env.root().toPath().resolve("etc/ssh/ssh_host_ed25519_key.pub")),StandardCharsets.US_ASCII).trim();
            Files.write(known,("["+ip+"]:"+port+" "+hostkey+"\n").getBytes(StandardCharsets.US_ASCII));
            List<String> opts=Arrays.asList("-o","BatchMode=yes","-o","StrictHostKeyChecking=yes","-o","UserKnownHostsFile=/root/elite-known-fixture","-o","IdentitiesOnly=yes","-i","/root/elite-client-fixture","-o","ConnectTimeout=5");
            phase="authenticated connection";
            ArrayList<String> ssh=new ArrayList<>();ssh.add("/usr/bin/ssh");ssh.addAll(opts);Collections.addAll(ssh,"-p",Integer.toString(port),"elitefixture@"+ip,"id -un; pwd; printf ELITE_REMOTE_FIXTURE > remote-proof.txt");
            String proof=account.root(25,ssh.toArray(new String[0]));
            check(proof.contains("elitefixture")&&proof.contains("/home/elitefixture"),"SSH identity mismatch");
            ArrayList<String> sftp=new ArrayList<>();sftp.add("/usr/bin/sftp");sftp.addAll(opts);Collections.addAll(sftp,"-P",Integer.toString(port),"-b","-","elitefixture@"+ip);
            account.run("0:0","/root",25,"get remote-proof.txt /root/elite-sftp-fixture.txt\n".getBytes(StandardCharsets.US_ASCII),false,sftp.toArray(new String[0]));
            check("ELITE_REMOTE_FIXTURE".equals(new String(Files.readAllBytes(env.root().toPath().resolve("root/elite-sftp-fixture.txt")),StandardCharsets.US_ASCII)),"SFTP data mismatch");
            phase="second key";
            ArrayList<String> secondClient=new ArrayList<>(ssh);
            secondClient.set(secondClient.indexOf("/root/elite-client-fixture"),"/root/elite-client-second");
            secondClient.set(secondClient.size()-1,"id -un");
            check("elitefixture".equals(account.root(25,secondClient.toArray(new String[0])).trim()),"Second authorized key failed");
            phase="root login guard";
            ssh.set(ssh.size()-2,"root@"+ip);
            boolean denied=false;
            try{account.root(15,ssh.toArray(new String[0]));}catch(IOException e){denied=true;}
            check(denied,"Root login unexpectedly allowed");
            phase="stop with live session";
            ssh.set(ssh.size()-2,"elitefixture@"+ip);
            ssh.set(ssh.size()-1,"printf READY > active-fixture; sleep 60; printf UNEXPECTED > after-stop-fixture");
            Path active=env.root().toPath().resolve("home/elitefixture/active-fixture");
            Process client=account.command("0:0","/root",ssh.toArray(new String[0])).redirectOutput(new File("/dev/null")).start();
            try{
                client.getOutputStream().close();
                long deadline=SystemClock.elapsedRealtime()+10000;
                while(!Files.isRegularFile(active)&&client.isAlive()&&SystemClock.elapsedRealtime()<deadline)Thread.sleep(100);
                check(Files.isRegularFile(active)&&client.isAlive(),"Active connection fixture did not start");
                remote.stop();
                check(!remote.running()&&!reachable(ip,port),"Listener persisted after stop");
                check(client.waitFor(10,TimeUnit.SECONDS),"Active connection persisted after stop");
                check(!Files.exists(env.root().toPath().resolve("home/elitefixture/after-stop-fixture")),"Remote process survived shutdown");
            }finally{if(client.isAlive())client.destroyForcibly();}
            out.putString("active_shutdown","ELITE_REMOTE_ACTIVE_SHUTDOWN_OK");
            phase="restart";
            remote.start(p);check(remote.running()&&reachable(ip,port),"Restart failed");
            remote.stop();check(!reachable(ip,port),"Restarted listener persisted");
            phase="key revocation";
            remote.configure(p,new DebianRemote.Options(true,port,true,false,true,pub));
            remote.start(p);
            boolean revoked=false;try{account.root(15,secondClient.toArray(new String[0]));}catch(IOException e){revoked=true;}
            check(revoked,"Revoked key still authenticated");
            ssh.set(ssh.size()-1,"id -un");
            check("elitefixture".equals(account.root(25,ssh.toArray(new String[0])).trim()),"Remaining authorized key failed");
            remote.stop();
            out.putString("key_management","ELITE_REMOTE_KEYS_REVOCATION_OK");
            phase="disable clears authorization";
            remote.configure(p,new DebianRemote.Options(false,port,true,false,true,""));
            check(!remote.running()&&!remote.options().enabled&&remote.options().publicKey.isEmpty(),"Disable failed");
            check(Files.size(env.root().toPath().resolve("etc/ssh/elite_authorized_keys"))==0,"Disabled server retained authorized keys");
            out.putString("disabled_keys","ELITE_REMOTE_DISABLED_KEYS_CLEARED_OK");
            phase="password authentication";
            remote.configure(p,new DebianRemote.Options(true,port,false,false,true,""));
            remote.start(p);
            char[] incorrect=(UUID.randomUUID()+"!Wrong").toCharArray();
            try{passwordLogin(account,env,ip,port,incorrect,false);passwordLogin(account,env,ip,port,password,true);}
            finally{Arrays.fill(incorrect,'\0');}
            out.putString("password_auth","ELITE_REMOTE_PASSWORD_AUTH_OK");
            remote.stop();check(!reachable(ip,port),"Password listener persisted");
            remote.configure(p,new DebianRemote.Options(false,port,true,false,true,""));
            check(!remote.running()&&!remote.options().enabled,"Disable failed");
            out.putString("stream","ELITE_REMOTE_LIFECYCLE_KEY_SFTP_OK\n");
            code=Activity.RESULT_OK;
        }catch(Exception e){out.putString("stream","ELITE_REMOTE_LIFECYCLE_FAILED "+phase+": "+e.getMessage()+"\n");}
        finally{try{if(remote!=null)remote.stop();}catch(RuntimeException e){out.putString("cleanup","SSH cleanup not confirmed");code=Activity.RESULT_CANCELED;}if(password!=null)Arrays.fill(password,'\0');}
        finish(code,out);
    }
}
