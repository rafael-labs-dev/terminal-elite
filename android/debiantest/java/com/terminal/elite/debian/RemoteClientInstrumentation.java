package com.terminal.elite.debian;

import android.app.Activity;
import android.app.Instrumentation;
import android.os.Bundle;
import com.terminal.elite.debian.test.DebianTestApplication;
import com.terminal.elite.engine.SessionRegistry;
import com.terminal.elite.engine.SessionController;
import java.io.*;
import java.net.*;
import java.nio.charset.StandardCharsets;
import java.nio.file.*;
import java.util.*;
import java.util.concurrent.TimeUnit;

/** Exercise the real client launch path with an isolated, disposable peer. */
public final class RemoteClientInstrumentation extends Instrumentation {
    @Override public void onCreate(Bundle b){super.onCreate(b);start();}
    private static void check(boolean v,String m)throws IOException{if(!v)throw new IOException(m);}
    private static String screen(SessionController c){
        SessionController.Frame f=c.frame();if(f==null)return "";
        StringBuilder s=new StringBuilder();
        for(int r=0;r<f.rows();r++){for(int col=0;col<f.columns();col++)if(f.width(r,col)!=0)s.appendCodePoint(f.codepoint(r,col));s.append('\n');}
        return s.toString();
    }
    private static void waitText(SessionController c,String text)throws Exception{
        long end=System.nanoTime()+TimeUnit.SECONDS.toNanos(25);
        while(System.nanoTime()<end){if(screen(c).contains(text))return;if(c.isTerminated())break;Thread.sleep(80);}
        throw new IOException("Expected terminal marker missing: "+text+"; exit="+c.exitCode()+"; screen="+screen(c).trim());
    }
    private static void waitLine(SessionController c,String text)throws Exception{
        long end=System.nanoTime()+TimeUnit.SECONDS.toNanos(25);
        while(System.nanoTime()<end){
            for(String row:screen(c).split("\n"))if(row.trim().equals(text))return;
            if(c.isTerminated())break;Thread.sleep(80);
        }
        throw new IOException("Expected exact output missing: "+text+"; exit="+c.exitCode()+"; screen="+screen(c).trim());
    }
    private static void send(SessionController c,String command)throws IOException{
        check(c.send((command+"\n").getBytes(StandardCharsets.UTF_8)),"PTY input refused");
    }
    private static void end(SessionRegistry.Entry e,DebianTestApplication app,int expected)throws Exception{
        check(e.controller().awaitTermination(30000),"PTY exit not observed");
        check(Integer.valueOf(expected).equals(e.controller().exitCode()),"Unexpected exit "+e.controller().exitCode()+"; screen="+screen(e.controller()).trim());
        check(app.closesExitedShell(e)==(expected==0),"Remote exit retention policy mismatch: "+expected);
        check(app.sessions().get(e.id())!=null,"Remote session output unavailable before explicit close");
        app.sessions().remove(e.id());
    }
    private static void bad(String host,String user,String key)throws Exception{
        try{new DebianConnections.Favorite(null,"invalid",host,22,user,false,key);}catch(IOException expected){return;}
        throw new IOException("Invalid connection accepted");
    }
    @Override public void onStart(){
        Bundle out=new Bundle();int code=Activity.RESULT_CANCELED;String phase="prepare";
        DebianTestApplication app=(DebianTestApplication)getTargetContext().getApplicationContext();
        DebianRemote r=null;DebianRemote.Options before=null;DebianAccount.Profile p=null;
        DebianConnections store=null;String saved=null;
        List<Path> cleanup=new ArrayList<>();
        Path known=null;boolean ownKnown=false;File diagnostic=null;
        try{
            check("com.terminal.elite.debian.audit".equals(app.getPackageName()),"Audit package required");
            DebianEnvironment env=app.prepare();DebianAccount a=app.account();
            p=a.current();check(p!=null&&"aptfixture".equals(p.name)&&p.defaultUser&&!p.admin,"Expected existing audit profile");
            r=app.remote();before=r.options();check(!before.enabled&&!r.running(),"Remote service already enabled");
            store=app.connections();
            check(store.available(false)&&store.available(true),"OpenSSH client missing");
            String id=p.uid+":"+p.gid,home=p.guestHome(),suffix=UUID.randomUUID().toString().substring(0,8);
            String key="elite_client_audit_"+suffix;
            Path h=env.root().toPath().resolve(home.substring(1)),ssh=h.resolve(".ssh");known=ssh.resolve("elite_known_hosts");
            check(!Files.exists(known,LinkOption.NOFOLLOW_LINKS),"Existing client trust must be preserved");
            check(ssh.toFile().getCanonicalFile().equals(ssh.toFile().getAbsoluteFile()),"Unsafe key directory");
            if(!Files.exists(ssh))a.run(id,home,15,null,false,"/bin/mkdir","-m","0700",home+"/.ssh");
            Path privateKey=ssh.resolve(key),publicKey=ssh.resolve(key+".pub");cleanup.add(privateKey);cleanup.add(publicKey);
            a.run(id,home,30,null,false,"/usr/bin/ssh-keygen","-q","-t","ed25519","-N","","-f",home+"/.ssh/"+key);
            String pub=new String(Files.readAllBytes(publicKey),StandardCharsets.US_ASCII).trim();
            int port;try(ServerSocket s=new ServerSocket(0)){port=s.getLocalPort();}
            r.configure(p,new DebianRemote.Options(true,port,true,false,true,pub));
            diagnostic=new File(env.work(),"elite-ssh-audit-"+suffix+".out");r.start(p,diagnostic);
            String endpoint=r.endpoint(),ip=endpoint.substring(0,endpoint.lastIndexOf(':'));
            check(InetAddress.getByName(ip).isSiteLocalAddress(),"Private endpoint required");
            phase="validation";
            bad("-oProxyCommand=x",p.name,"");bad(ip,"-invalid","");bad(ip,p.name,"../secret");
            DebianConnections.Favorite f=new DebianConnections.Favorite(null,"Audit "+suffix,ip,port,p.name,false,key);
            store.save(f);saved=f.id;
            DebianConnections fresh=new DebianConnections(app,env,a);
            check(fresh.list().stream().anyMatch(x->x.id.equals(f.id)&&x.endpoint().equals(f.endpoint())&&x.key.equals(key)),"Favorite persistence failed");
            DebianConnections.Favorite changed=new DebianConnections.Favorite(f.id,f.label+" edited",ip,port,p.name,true,key);
            store.save(changed);
            check(fresh.list().stream().anyMatch(x->x.id.equals(f.id)&&x.sftp),"Favorite update failed");
            try{store.save(new DebianConnections.Favorite(null,changed.label,ip,port,p.name,false,key));throw new AssertionError("Duplicate label accepted");}
            catch(IOException expected){}
            store.save(f);
            out.putString("favorites","ELITE_CONNECTION_FAVORITES_PERSIST_EDIT_GUARD_OK");
            phase="unsafe key";
            a.run(id,home,15,null,false,"/bin/chmod","0644",home+"/.ssh/"+key);
            try{store.launch(f);throw new AssertionError("Unsafe key accepted");}catch(IOException expected){}
            a.run(id,home,15,null,false,"/bin/chmod","0600",home+"/.ssh/"+key);
            phase="unsafe trust metadata";
            ownKnown=true;
            // Only synthetic files in this disposable audit profile.
            Path fixture=ssh.resolve("elite_trust_fixture_"+suffix);
            cleanup.add(fixture);
            byte[] marker="fixture-not-a-key\n".getBytes(StandardCharsets.US_ASCII);
            Files.write(fixture,marker,StandardOpenOption.CREATE_NEW);
            a.run(id,home,15,null,false,"/bin/chmod","0644",home+"/.ssh/"+fixture.getFileName());
            Files.createLink(known,fixture);
            try{store.launch(f);throw new AssertionError("Hard-linked trust accepted");}catch(IOException expected){}
            check(Arrays.equals(marker,Files.readAllBytes(fixture)),"Linked fixture changed");
            check(a.run(id,home,15,null,false,"/usr/bin/stat","-c","%a",home+"/.ssh/"+fixture.getFileName()).trim().equals("644"),"Linked fixture mode changed");
            Files.delete(known);
            a.run(id,home,15,null,false,"/bin/chmod","0600",home+"/.ssh/"+fixture.getFileName());
            Files.createLink(known,fixture);
            try{store.launch(f);throw new AssertionError("Hard-linked trust with safe mode accepted");}catch(IOException expected){}
            check(Arrays.equals(marker,Files.readAllBytes(fixture)),"Linked fixture changed");
            Files.delete(known);
            Files.createSymbolicLink(known,fixture.getFileName());
            try{store.launch(f);throw new AssertionError("Symbolic trust accepted");}catch(IOException expected){}
            Files.delete(known);
            Files.write(known,marker,StandardOpenOption.CREATE_NEW);
            a.run(id,home,15,null,false,"/bin/chmod","0664",home+"/.ssh/elite_known_hosts");
            try{store.launch(f);throw new AssertionError("Unsafe trust mode accepted");}catch(IOException expected){}
            check(Arrays.equals(marker,Files.readAllBytes(known)),"Unsafe trust content changed");
            check(a.run(id,home,15,null,false,"/usr/bin/stat","-c","%a",home+"/.ssh/elite_known_hosts").trim().equals("664"),"Unsafe trust mode changed");
            a.run(id,home,15,null,false,"/bin/chmod","0644",home+"/.ssh/elite_known_hosts");
            store.launch(f);
            check(Arrays.equals(marker,Files.readAllBytes(known)),"Safe trust content changed");
            check(a.run(id,home,15,null,false,"/usr/bin/stat","-c","%a",home+"/.ssh/elite_known_hosts").trim().equals("644"),"Safe trust mode changed");
            Files.delete(known);
            out.putString("trust_metadata","ELITE_SSH_TRUST_NO_MUTATION_GUARDS_OK");
            phase="first host";
            SessionRegistry.Entry session=app.connect(f);
            check(app.sessionKind(session).contains("SSH"),"Wrong session context");
            waitText(session.controller(),"Are you sure you want to continue connecting");
            check(!Files.exists(known)||Files.size(known)==0,"Unknown host trusted before consent");
            String fingerprint=a.root(15,"/usr/bin/ssh-keygen","-lf","/etc/ssh/ssh_host_ed25519_key.pub").split("\\s+")[1];
            check(screen(session.controller()).contains(fingerprint),"Displayed fingerprint mismatch");
            send(session.controller(),"yes");
            waitText(session.controller(),"aptfixture@");
            send(session.controller(),"test \"$(id -un)\" = aptfixture && printf '\\n%s\\n' ELITE_REMOTE_CLIENT_SSH_OK");
            waitLine(session.controller(),"ELITE_REMOTE_CLIENT_SSH_OK");
            send(session.controller(),"exit");end(session,app,0);
            check(Files.isRegularFile(known)&&Files.size(known)>0,"Host trust missing");
            byte[] trusted=Files.readAllBytes(known);
            phase="changed host";
            Files.write(known,("["+ip+"]:"+port+" "+pub+"\n").getBytes(StandardCharsets.US_ASCII));
            SessionRegistry.Entry wrong=app.connect(f);
            end(wrong,app,255);
            check(!Arrays.equals(trusted,Files.readAllBytes(known)),"Unexpected replacement of changed host");
            Files.write(known,trusted);
            phase="sftp";
            String local="elite-client-upload-"+suffix+".txt",remote="elite-client-remote-"+suffix+".txt",download="elite-client-download-"+suffix+".txt";
            Path localPath=h.resolve(local),remotePath=h.resolve(remote),downloadPath=h.resolve(download);
            cleanup.add(localPath);cleanup.add(remotePath);cleanup.add(downloadPath);
            Files.write(localPath,("fixture-"+suffix).getBytes(StandardCharsets.UTF_8),StandardOpenOption.CREATE_NEW);
            SessionRegistry.Entry transfer=app.connect(changed);
            waitText(transfer.controller(),"sftp>");
            send(transfer.controller(),"put "+local+" "+remote);
            long until=System.nanoTime()+TimeUnit.SECONDS.toNanos(20);
            while(!Files.isRegularFile(remotePath)&&System.nanoTime()<until)Thread.sleep(80);
            check(Files.isRegularFile(remotePath),"Upload did not arrive");
            send(transfer.controller(),"get "+remote+" "+download);
            until=System.nanoTime()+TimeUnit.SECONDS.toNanos(20);
            while((!Files.isRegularFile(downloadPath)||Files.size(downloadPath)!=Files.size(localPath))&&System.nanoTime()<until)Thread.sleep(80);
            check(Files.isRegularFile(downloadPath)&&Arrays.equals(Files.readAllBytes(localPath),Files.readAllBytes(downloadPath)),"SFTP roundtrip mismatch");
            send(transfer.controller(),"rm "+remote);
            send(transfer.controller(),"bye");end(transfer,app,0);
            check(!Files.exists(remotePath),"Remote fixture not removed");
            out.putString("client","ELITE_CLIENT_SSH_CONSENT_SFTP_SESSION_OK");
            phase="disconnect";
            r.stop();
            SessionRegistry.Entry failed=app.connect(f);end(failed,app,255);
            r.start(p);SessionRegistry.Entry retry=app.connect(f);
            waitText(retry.controller(),"aptfixture@");
            send(retry.controller(),"printf '\\n%s\\n' ELITE_CLIENT_RECONNECT_OK");
            waitLine(retry.controller(),"ELITE_CLIENT_RECONNECT_OK");
            send(retry.controller(),"exit");end(retry,app,0);
            out.putString("retry","ELITE_CLIENT_DISCONNECT_RECONNECT_OK");
            store.remove(saved);saved=null;
            check(fresh.list().stream().noneMatch(x->x.id.equals(f.id)),"Favorite removal failed");
            code=Activity.RESULT_OK;
        }catch(Exception|AssertionError e){out.putString("failure",phase+": "+e);}
        finally{
            try{for(SessionRegistry.Entry e:app.sessions().entries())app.sessions().remove(e.id());
                if(r!=null&&before!=null&&p!=null){r.stop();r.configure(p,before);check(!r.running()&&!r.options().enabled,"Remote state not restored");}
                if(saved!=null&&store!=null)store.remove(saved);
                if(diagnostic!=null&&diagnostic.isFile()){
                    if(code!=Activity.RESULT_OK&&diagnostic.length()<32768)out.putString("server_diagnostic",new String(Files.readAllBytes(diagnostic.toPath()),StandardCharsets.UTF_8));
                    Files.delete(diagnostic.toPath());
                }
                if(ownKnown&&known!=null)Files.deleteIfExists(known);
                for(Path file:cleanup)Files.deleteIfExists(file);
            }catch(Exception e){out.putString("cleanup","Fixture cleanup failed: "+e.getMessage());code=Activity.RESULT_CANCELED;}
        }
        finish(code,out);
    }
}
