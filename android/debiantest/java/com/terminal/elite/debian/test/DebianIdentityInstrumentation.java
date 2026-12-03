package com.terminal.elite.debian.test;

import android.app.Activity;
import android.app.Instrumentation;
import android.content.Context;
import android.net.ConnectivityManager;
import android.net.LinkProperties;
import android.os.Bundle;
import com.terminal.elite.debian.DebianEnvironment;
import java.io.*;
import java.net.Inet4Address;
import java.net.InetAddress;
import java.nio.charset.StandardCharsets;
import java.nio.file.*;
import java.util.*;
import java.util.concurrent.TimeUnit;

/** Disposable capability test, not account provisioning for the product.
 * Never exports a listener or logs the password/hash/key. */
public final class DebianIdentityInstrumentation extends Instrumentation {
    private Context context;
    private DebianEnvironment env;
    @Override public void onCreate(Bundle b){super.onCreate(b);start();}
    private static void check(boolean ok,String reason)throws IOException{if(!ok)throw new IOException(reason);}
    private Process process(String id,String cwd,File output,String... command)throws IOException{
        ArrayList<String> args=new ArrayList<>(Arrays.asList(env.executable(),"--link2symlink","-i",id,
            "-r",env.root().getPath(),"-w",cwd,"-b","/dev/null:/dev/null","-b","/dev/urandom:/dev/urandom",
            "-b","/dev/random:/dev/random","-b","/dev/zero:/dev/zero","-b","/dev/tty:/dev/tty","-b","/dev/pts:/dev/pts",
            "/usr/bin/env","-i","PATH=/usr/sbin:/usr/bin:/sbin:/bin","HOME="+(id.equals("0:0")?"/root":"/home/eliteprobe"),
            "USER="+(id.equals("0:0")?"root":"eliteprobe"),"LANG=C.UTF-8","DEBIAN_FRONTEND=noninteractive"));
        Collections.addAll(args,command);
        ProcessBuilder pb=new ProcessBuilder(args).directory(env.work()).redirectErrorStream(true).redirectOutput(output);
        pb.environment().clear();
        for(String entry:env.environment()){int n=entry.indexOf('=');pb.environment().put(entry.substring(0,n),entry.substring(n+1));}
        return pb.start();
    }
    private String run(String label,String id,String cwd,int seconds,byte[] input,String... command)throws Exception{
        File log=new File(env.work(),label+".log");
        Process p=process(id,cwd,log,command);
        try{
            try(OutputStream out=p.getOutputStream()){if(input!=null)out.write(input);}
            if(!p.waitFor(seconds,TimeUnit.SECONDS)){p.destroyForcibly();p.waitFor(5,TimeUnit.SECONDS);throw new IOException(label+" timeout");}
            String result=new String(Files.readAllBytes(log.toPath()),StandardCharsets.UTF_8);
            // Output from credential commands deliberately excluded even on failure.
            if(p.exitValue()!=0)throw new IOException(label+" exit="+p.exitValue()+(input==null?" "+result.substring(Math.max(0,result.length()-1000)):""));
            return result;
        }finally{if(p.isAlive())p.destroyForcibly();}
    }
    private String root(String label,int timeout,String... args)throws Exception{return run(label,"0:0","/root",timeout,null,args);}
    @Override public void onStart(){
        Bundle result=new Bundle();int code=Activity.RESULT_CANCELED;String phase="initial";
        byte[] password=null;
        try{
            context=getTargetContext();env=DebianEnvironment.prepare(context);
            check(android.os.Process.myUid()>=10000,"Expected Android app UID");
            phase="account";
            root("account",30,"/usr/sbin/useradd","--create-home","--user-group","--uid","1000","--shell","/bin/bash","eliteprobe");
            password=("eliteprobe:"+UUID.randomUUID()+"!Aa9\n").getBytes(StandardCharsets.UTF_8);
            run("password","0:0","/root",30,password,"/usr/sbin/chpasswd");

            String identity=run("identity","1000:1000","/home/eliteprobe",30,null,"/bin/sh","-c","id; pwd; test \"$(id -u)\" = 1000 && test \"$(id -un)\" = eliteprobe && test \"$HOME\" = /home/eliteprobe && printf ELITE_HOME_OK > proof.txt");
            check(identity.contains("uid=1000")&&identity.contains("/home/eliteprobe"),"Unexpected identity");
            check("ELITE_HOME_OK".equals(new String(Files.readAllBytes(new File(env.root(),"home/eliteprobe/proof.txt").toPath()),StandardCharsets.US_ASCII)),"Home write failed");
            result.putString("account","ELITE_REAL_ACCOUNT_HOME_OK "+identity.trim());
            phase="apt";
            ConnectivityManager cm=context.getSystemService(ConnectivityManager.class);
            LinkProperties lp=cm.getLinkProperties(cm.getActiveNetwork());
            check(lp!=null,"No active network");
            StringBuilder dns=new StringBuilder();
            for(InetAddress address:lp.getDnsServers())if(address instanceof Inet4Address)dns.append("nameserver ").append(address.getHostAddress()).append('\n');
            check(dns.length()>0,"No IPv4 DNS");
            Path resolv=new File(env.root(),"etc/resolv.conf").toPath();
            check(Files.isRegularFile(resolv,LinkOption.NOFOLLOW_LINKS),"Unexpected resolver");
            Files.write(resolv,dns.toString().getBytes(StandardCharsets.US_ASCII));
            // Debian image policy-rc.d must explicitly prevent automatic starts.
            root("policy",10,"/bin/sh","-c","test -f /usr/sbin/policy-rc.d && test -x /usr/sbin/policy-rc.d && { /usr/sbin/policy-rc.d ssh start; test $? = 101; }");
            root("apt-update",120,"/usr/bin/apt-get","-o","Acquire::Retries=1","-o","Acquire::http::Timeout=20","-o","APT::Update::Error-Mode=any","update");
            root("apt-install",120,"/usr/bin/apt-get","-o","Dpkg::Use-Pty=0","-o","Acquire::Retries=1","-o","Acquire::http::Timeout=20","install","-y","--no-install-recommends","sudo","openssh-server");
            result.putString("packages",root("versions",20,"/usr/bin/dpkg-query","-W","sudo","openssh-server","openssh-sftp-server").trim());
            phase="sudo";
            root("sudo-group",20,"/usr/sbin/usermod","-aG","sudo","eliteprobe");
            // Native sudo rules only; no shell interception and no fake sudo.
            root("sudo-rule",20,"/bin/sh","-c","umask 077; printf 'eliteprobe ALL=(ALL:ALL) NOPASSWD: ALL\\n' > /etc/sudoers.d/90-eliteprobe; chmod 0440 /etc/sudoers.d/90-eliteprobe; visudo -cf /etc/sudoers");
            try{
                String elevated=run("sudo", "1000:1000","/home/eliteprobe",20,null,"/usr/bin/sudo","-n","/usr/bin/id","-u");
                check("0".equals(elevated.trim()),"Unexpected sudo identity");
                result.putString("sudo","ELITE_SUDO_NATIVE_OK");
            }catch(Exception e){result.putString("sudo","BLOCKED "+e.getMessage());}
            phase="sudo-password";
            root("sudo-password-rule",20,"/bin/sh","-c","printf 'eliteprobe ALL=(ALL:ALL) PASSWD: ALL\n' > /etc/sudoers.d/90-eliteprobe; visudo -cf /etc/sudoers");
            byte[] secret=Arrays.copyOfRange(password,"eliteprobe:".length(),password.length);
            try{
                String elevated=run("sudo-password","1000:1000","/home/eliteprobe",25,secret,"/usr/bin/sudo","-S","-k","-p","","/usr/bin/id","-u");
                check("0".equals(elevated.trim()),"Unexpected password sudo identity");
                result.putString("sudo_password","ELITE_SUDO_PASSWORD_OK");
            }catch(Exception e){result.putString("sudo_password","BLOCKED "+e.getMessage());}
            finally{Arrays.fill(secret,(byte)0);}
            phase="sshd-check";
            root("sshd-dir",20,"/bin/mkdir","-p","/run/sshd");
            // Dedicated loopback test; never use a network-facing default config.
            root("sshd-config",20,"/usr/sbin/sshd","-t","-o","ListenAddress=127.0.0.1","-o","Port=22222","-o","PermitRootLogin=no","-o","PasswordAuthentication=no","-o","PubkeyAuthentication=yes");
            result.putString("sshd_config","ELITE_SSHD_CONFIG_CHECK_OK");
            phase="ssh-loopback";
            int port;
            try(java.net.ServerSocket socket=new java.net.ServerSocket(0,1,InetAddress.getByName("127.0.0.1"))){port=socket.getLocalPort();}
            root("keys",30,"/bin/sh","-c","umask 077; mkdir -p /home/eliteprobe/.ssh; ssh-keygen -q -t ed25519 -N '' -f /root/eliteprobe-client; cp /root/eliteprobe-client.pub /home/eliteprobe/.ssh/authorized_keys; chown -R eliteprobe:eliteprobe /home/eliteprobe/.ssh; chmod 0700 /home/eliteprobe/.ssh; chmod 0600 /home/eliteprobe/.ssh/authorized_keys");
            // Pin the freshly generated host key, never disable verification.
            root("known-host",20,"/bin/sh","-c","umask 077; printf '[127.0.0.1]:"+port+" ' > /root/eliteprobe-known; cut -d ' ' -f1,2 /etc/ssh/ssh_host_ed25519_key.pub >> /root/eliteprobe-known");
            File daemonLog=new File(env.work(),"sshd-loopback.log");
            Process daemon=process("0:0","/root",daemonLog,"/usr/sbin/sshd","-D","-e","-f","/dev/null","-o","ListenAddress=127.0.0.1","-o","Port="+port,"-o","HostKey=/etc/ssh/ssh_host_ed25519_key","-o","PermitRootLogin=no","-o","AllowUsers=eliteprobe","-o","PasswordAuthentication=no","-o","KbdInteractiveAuthentication=no","-o","PubkeyAuthentication=yes","-o","UsePAM=no","-o","Subsystem=sftp internal-sftp","-o","PidFile=/run/eliteprobe-sshd.pid");
            try{
                daemon.getOutputStream().close();
                boolean ready=false;
                for(int i=0;i<40&&daemon.isAlive();i++){
                    try(java.net.Socket socket=new java.net.Socket()){socket.connect(new java.net.InetSocketAddress("127.0.0.1",port),250);ready=true;break;}catch(IOException e){Thread.sleep(100);}
                }
                check(ready,"Loopback sshd failed to bind");
                String[] opts={"-o","BatchMode=yes","-o","StrictHostKeyChecking=yes","-o","UserKnownHostsFile=/root/eliteprobe-known","-o","IdentitiesOnly=yes","-i","/root/eliteprobe-client","-o","ConnectTimeout=5"};
                ArrayList<String> ssh=new ArrayList<>();ssh.add("/usr/bin/ssh");Collections.addAll(ssh,opts);Collections.addAll(ssh,"-p",Integer.toString(port),"eliteprobe@127.0.0.1","id -un; pwd");
                String remote=root("ssh-session",25,ssh.toArray(new String[0]));
                check(remote.contains("eliteprobe"),"Unexpected remote identity");
                result.putString("ssh","ELITE_SSH_LOOPBACK_KEY_OK");
                ArrayList<String> sftp=new ArrayList<>();sftp.add("/usr/bin/sftp");Collections.addAll(sftp,opts);Collections.addAll(sftp,"-P",Integer.toString(port),"-b","-","eliteprobe@127.0.0.1");
                run("sftp","0:0","/root",25,"get proof.txt /root/eliteprobe-sftp.txt\n".getBytes(StandardCharsets.US_ASCII),sftp.toArray(new String[0]));
                check("ELITE_HOME_OK".equals(new String(Files.readAllBytes(new File(env.root(),"root/eliteprobe-sftp.txt").toPath()),StandardCharsets.US_ASCII)),"SFTP file mismatch");
                result.putString("sftp","ELITE_SFTP_LOOPBACK_OK");
            }finally{
                daemon.destroy();if(!daemon.waitFor(5,TimeUnit.SECONDS)){daemon.destroyForcibly();daemon.waitFor(5,TimeUnit.SECONDS);}
            }

            result.putString("stream","ELITE_IDENTITY_CAPABILITY_PROBE_FINISHED\n");code=Activity.RESULT_OK;
        }catch(Exception e){result.putString("stream","ELITE_IDENTITY_CAPABILITY_BLOCKED phase="+phase+" "+e.getMessage()+"\n");}
        finally{if(password!=null)Arrays.fill(password,(byte)0);}
        finish(code,result);
    }
}
