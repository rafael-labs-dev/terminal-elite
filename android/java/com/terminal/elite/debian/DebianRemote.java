package com.terminal.elite.debian;

import android.content.Context;
import android.content.SharedPreferences;
import android.net.ConnectivityManager;
import android.net.LinkAddress;
import android.net.LinkProperties;
import java.io.*;
import java.net.*;
import java.nio.charset.StandardCharsets;
import java.nio.file.*;
import java.util.*;
import java.util.concurrent.TimeUnit;

/** One explicitly authorized OpenSSH listener, never Android root.
 * The guest's Unix identities are emulated; do not expose this to untrusted users. */
public final class DebianRemote {
    public static final class Options {
        public final boolean enabled,keyOnly,autostart,local;
        public final int port;
        public final String publicKey;
        public Options(boolean enabled,int port,boolean keyOnly,boolean autostart,boolean local,String publicKey){
            this.enabled=enabled;this.port=port;this.keyOnly=keyOnly;this.autostart=autostart;this.local=local;this.publicKey=publicKey==null?"":publicKey.trim();
        }
    }
    private final Context context;private final DebianEnvironment env;private final DebianAccount account;
    private final SharedPreferences prefs;
    private Process daemon;
    private Path lease;
    private Thread heartbeat;
    private String endpoint="";
    public DebianRemote(Context c,DebianEnvironment e,DebianAccount a){
        context=c.getApplicationContext();env=e;account=a;prefs=context.getSharedPreferences("elite-debian-ssh-v1",Context.MODE_PRIVATE);
    }
    private static void require(boolean ok,String message)throws IOException{if(!ok)throw new IOException(message);}
    public Options options(){return new Options(prefs.getBoolean("enabled",false),prefs.getInt("port",8022),prefs.getBoolean("keyOnly",true),prefs.getBoolean("autostart",false),prefs.getBoolean("local",true),prefs.getString("publicKey",""));}
    public static boolean validKey(String key){
        if(key==null||key.length()>8192||key.codePoints().anyMatch(c->Character.isISOControl(c)&&c!='\t'))return false;
        String[] fields=key.trim().split("\\s+",3);
        if(fields.length<2||!Arrays.asList("ssh-ed25519","ssh-rsa","ecdsa-sha2-nistp256","ecdsa-sha2-nistp384","ecdsa-sha2-nistp521").contains(fields[0]))return false;
        try{
            byte[] encoded=java.util.Base64.getDecoder().decode(fields[1]);
            if(encoded.length<32)return false;
            java.nio.ByteBuffer data=java.nio.ByteBuffer.wrap(encoded);
            int n=data.getInt();
            if(n<1||n>64||n>data.remaining())return false;
            byte[] algorithm=new byte[n];data.get(algorithm);
            return fields[0].equals(new String(algorithm,StandardCharsets.US_ASCII));
        }catch(IllegalArgumentException|java.nio.BufferUnderflowException e){return false;}
    }
    public static boolean validKeys(String keys){
        if(keys==null||keys.length()>32768)return false;
        String[] lines=keys.trim().split("\\r?\\n",-1);
        if(lines.length>16)return false;
        Set<String> seen=new HashSet<>();
        for(String line:lines){
            if(!validKey(line))return false;
            String[] fields=line.trim().split("\\s+",3);
            if(!seen.add(fields[0]+" "+fields[1]))return false;
        }
        return true;
    }
    public static void validate(Options o)throws IOException{
        require(o.port>=1024&&o.port<=65535,"Porta deve estar entre 1024 e 65535 (Android sem root)");
        if(o.enabled)require(!o.keyOnly||validKeys(o.publicKey),"Importe ao menos uma chave pública SSH válida");
        require(o.publicKey.isEmpty()||validKeys(o.publicKey),"Chaves públicas SSH inválidas ou duplicadas");
    }
    private static final class Address{
        final String ip,cidr;
        Address(String ip,String cidr){this.ip=ip;this.cidr=cidr;}
    }
    private Address address(boolean local)throws IOException{
        ConnectivityManager cm=context.getSystemService(ConnectivityManager.class);
        LinkProperties lp=cm.getLinkProperties(cm.getActiveNetwork());
        require(lp!=null,"Nenhuma rede ativa");
        for(LinkAddress link:lp.getLinkAddresses()){
            InetAddress addr=link.getAddress();
            if(!(addr instanceof Inet4Address)||addr.isLoopbackAddress())continue;
            if(local&&!addr.isSiteLocalAddress())continue;
            int prefix=link.getPrefixLength();require(prefix>=1&&prefix<=32,"Rede IPv4 inválida");
            byte[] b=addr.getAddress();
            long value=((b[0]&255L)<<24)|((b[1]&255L)<<16)|((b[2]&255L)<<8)|(b[3]&255L);
            long network=value&(0xffffffffL<<(32-prefix));
            String cidr=((network>>24)&255)+"."+((network>>16)&255)+"."+((network>>8)&255)+"."+(network&255)+"/"+prefix;
            return new Address(addr.getHostAddress(),cidr);
        }
        throw new IOException("Nenhum endereço IPv4 compatível na rede atual");
    }
    private Path target(String name)throws IOException{
        Path p=env.root().toPath().resolve(name);
        require(p.getParent().toFile().getCanonicalFile().equals(p.getParent().toFile().getAbsoluteFile()),"Diretório SSH inválido");
        require(!Files.exists(p,LinkOption.NOFOLLOW_LINKS)||Files.isRegularFile(p,LinkOption.NOFOLLOW_LINKS),"Arquivo SSH inválido");
        return p;
    }
    private void write(Path p,String text,String mode)throws IOException{
        Path tmp=Files.createTempFile(p.getParent(),".elite-ssh-",".tmp");
        try{
            Files.write(tmp,text.getBytes(StandardCharsets.UTF_8));
            account.root(20,"/bin/chmod",mode,"/"+env.root().toPath().relativize(tmp).toString());
            Files.move(tmp,p,StandardCopyOption.ATOMIC_MOVE,StandardCopyOption.REPLACE_EXISTING);
        }finally{Files.deleteIfExists(tmp);}
    }
    public synchronized boolean running(){return daemon!=null&&daemon.isAlive();}
    public synchronized String endpoint(){return running()?endpoint:"";}
    public synchronized void stop(){
        Process p=daemon;
        if(heartbeat!=null){heartbeat.interrupt();heartbeat=null;}
        try{
            if(lease!=null)Files.deleteIfExists(lease);
            if(p!=null&&p.isAlive()&&!p.waitFor(12,TimeUnit.SECONDS))
                throw new IllegalStateException("Não foi possível confirmar o encerramento do SSH");
        }catch(IOException e){throw new IllegalStateException("Falha ao encerrar SSH",e);}
        catch(InterruptedException e){Thread.currentThread().interrupt();throw new IllegalStateException("Encerramento interrompido",e);}
        daemon=null;lease=null;endpoint="";
    }
    private void refreshLease(Process p,Path path,Address bound,boolean local){
        heartbeat=new Thread(()->{
            try{
                while(p.isAlive()){
                    Thread.sleep(2000);
                    Address current=address(local);
                    if(!bound.ip.equals(current.ip)||!bound.cidr.equals(current.cidr))break;
                    Files.setLastModifiedTime(path,java.nio.file.attribute.FileTime.fromMillis(System.currentTimeMillis()));
                }
            }catch(IOException e){/* Missing lease or IO failure: guest supervisor expires. */}
            catch(InterruptedException e){Thread.currentThread().interrupt();}
            finally{try{Files.deleteIfExists(path);}catch(IOException ignored){/* Lease expiration remains fail-closed. */}}
        },"elite-ssh-lease");heartbeat.setDaemon(true);heartbeat.start();
    }
    public synchronized void configure(DebianAccount.Profile profile,Options o)throws IOException{
        validate(o);stop();
        // Disable before modifications so an interruption never auto-starts a partial config.
        require(prefs.edit().putBoolean("enabled",false).putBoolean("autostart",false).commit(),"Falha ao salvar estado SSH");
        if(!o.enabled){
            // Disabled access must not leave previously authorized keys on disk.
            // Do not create SSH configuration on devices without OpenSSH.
            Path authorization=env.root().toPath().resolve("etc/ssh/elite_authorized_keys");
            if(!Files.notExists(authorization,LinkOption.NOFOLLOW_LINKS))
                write(target("etc/ssh/elite_authorized_keys"),"","0600");
            require(prefs.edit().putInt("port",o.port).putBoolean("keyOnly",o.keyOnly).putBoolean("local",o.local).putString("publicKey",o.publicKey).commit(),"Falha ao salvar SSH");
            return;
        }
        account.root(15,"/bin/sh","-c","test -x /usr/sbin/policy-rc.d && { /usr/sbin/policy-rc.d ssh start; test $? = 101; }");
        account.installPackage("openssh-server","usr/sbin/sshd");
        account.root(30,"/usr/bin/ssh-keygen","-A");
        account.root(15,"/bin/mkdir","-p","/run/sshd");
        Path auth=target("etc/ssh/elite_authorized_keys");
        // Validate each authorized key using OpenSSH before replacing the list.
        if(!o.publicKey.isEmpty()){
            Path fixture=Files.createTempFile(auth.getParent(),".elite-key-check-",".pub");
            try{
                for(String line:o.publicKey.split("\\r?\\n")){
                    Files.write(fixture,(line.trim()+"\n").getBytes(StandardCharsets.US_ASCII));
                    account.root(15,"/usr/bin/ssh-keygen","-l","-f","/etc/ssh/"+fixture.getFileName());
                }
            }finally{Files.deleteIfExists(fixture);}
        }
        write(auth,o.publicKey.isEmpty()?"":o.publicKey+"\n","0600");
        Address a=address(o.local);
        try(ServerSocket socket=new ServerSocket()){
            socket.setReuseAddress(false);socket.bind(new InetSocketAddress(a.ip,o.port));
        }catch(IOException e){throw new IOException("Porta indisponível na rede atual",e);}
        config(profile,o,a);
        require(prefs.edit().putBoolean("enabled",true).putInt("port",o.port).putBoolean("keyOnly",o.keyOnly).putBoolean("autostart",o.autostart).putBoolean("local",o.local).putString("publicKey",o.publicKey).commit(),"Falha ao salvar SSH");
    }
    private void config(DebianAccount.Profile profile,Options o,Address a)throws IOException{
        String content="Port "+o.port+"\nListenAddress "+a.ip+"\nAddressFamily inet\nHostKey /etc/ssh/ssh_host_ed25519_key\n"
            +"PermitRootLogin no\nAllowUsers "+profile.name+(o.local?"@"+a.cidr:"")+"\n"
            +"PasswordAuthentication "+(o.keyOnly?"no":"yes")+"\nPubkeyAuthentication "+(o.keyOnly?"yes":"no")+"\nKbdInteractiveAuthentication no\nUsePAM no\n"
            +"AuthorizedKeysFile /etc/ssh/elite_authorized_keys\nPermitEmptyPasswords no\n"
            +"DisableForwarding yes\nAllowStreamLocalForwarding no\nAllowTcpForwarding no\nAllowAgentForwarding no\nX11Forwarding no\nPermitTunnel no\nGatewayPorts no\n"
            +"LoginGraceTime 30\nMaxAuthTries 3\nSubsystem sftp internal-sftp\nPidFile /run/elite-sshd.pid\n";
        write(target("etc/ssh/elite_sshd_config"),content,"0600");
        account.root(20,"/usr/sbin/sshd","-t","-f","/etc/ssh/elite_sshd_config");
    }
    public synchronized void start(DebianAccount.Profile profile)throws IOException{start(profile,null);}
    synchronized void start(DebianAccount.Profile profile,File diagnostic)throws IOException{
        require(diagnostic==null||("com.terminal.elite.debian.audit".equals(context.getPackageName())&&diagnostic.getParentFile().equals(env.work())&&!diagnostic.exists()),"Diagnóstico SSH restrito à auditoria");
        Options o=options();require(o.enabled,"SSH está desabilitado");if(running())return;stop();
        Address a=address(o.local);
        config(profile,o,a);
        try(ServerSocket socket=new ServerSocket()){
            socket.setReuseAddress(false);socket.bind(new InetSocketAddress(a.ip,o.port));
        }catch(IOException e){throw new IOException("Porta indisponível na rede atual",e);}
        // An exclusively created lease in the private guest /run. The
        // supervisor exits if the owner removes it or stops renewing it.
        Path token=Files.createTempFile(target("run/elite-sshd.pid").getParent(),"elite-ssh-",".lease");
        lease=token;
        String supervisor="/usr/sbin/sshd -D -e -f /etc/ssh/elite_sshd_config </dev/null & child=$!; "
            +"while [ -f \"$1\" ] && kill -0 \"$child\" 2>/dev/null; do "
            +"now=$(date +%s); tick=$(stat -c %Y \"$1\") || break; "
            +"[ \"$now\" -ge \"$tick\" ] && [ \"$((now-tick))\" -lt 15 ] || break; sleep 1; "
            +"done; exit 0";
        ProcessBuilder builder=account.command("0:0","/root","/bin/bash","--noprofile","--norc","-c",supervisor,"elite-ssh","/run/"+token.getFileName());
        builder.command().add(1,"--kill-on-exit");
        // glibc ttyname() needs the tracee's own descriptor symlinks when
        // Android denies listing devpts. Keep the explicit descriptor bind
        // until remote PTY equivalence is demonstrated with the general procfs bind.
        builder.command().add(1,"/proc/self/fd:/proc/self/fd!");
        builder.command().add(1,"-b");
        Process p;
        try{p=builder.redirectOutput(diagnostic==null?new File("/dev/null"):diagnostic).start();}
        catch(IOException|RuntimeException e){Files.deleteIfExists(token);lease=null;throw e;}
        daemon=p;
        try{
            p.getOutputStream().close();
            refreshLease(p,token,a,o.local);
            boolean ready=false;
            for(int i=0;i<50&&p.isAlive();i++){
                try(Socket socket=new Socket()){socket.connect(new InetSocketAddress(a.ip,o.port),200);socket.setSoTimeout(500);
                    // TCP may deliver even the four-byte identification prefix
                    // in several segments; a partial read is not a startup failure.
                    byte[] banner=new byte[4];new DataInputStream(socket.getInputStream()).readFully(banner);
                    if("SSH-".equals(new String(banner,StandardCharsets.US_ASCII))){ready=true;break;}}
                catch(IOException ex){/* Wait for the actual SSH banner. */}
                Thread.sleep(100);
            }
            require(ready&&p.isAlive(),"Servidor SSH não iniciou");
            endpoint=a.ip+":"+o.port;
        }catch(InterruptedException e){stop();Thread.currentThread().interrupt();throw new IOException("Início SSH interrompido");}
        catch(IOException|RuntimeException e){stop();throw e;}
    }
    public synchronized String info(DebianAccount.Profile p)throws IOException{
        Options o=options();
        if(!o.enabled)return "SSH/SFTP desabilitado";
        Address a=address(o.local);
        String host=running()?endpoint.substring(0,endpoint.lastIndexOf(':')):a.ip;return (running()?"Em execução":"Parado")+"\nIP: "+host+"\nPorta: "+o.port+"\nUsuário: "+p.name+"\nssh -p "+o.port+" "+p.name+"@"+host+"\nsftp -P "+o.port+" "+p.name+"@"+host+"\nChave do servidor: "+account.root(15,"/usr/bin/ssh-keygen","-lf","/etc/ssh/ssh_host_ed25519_key.pub").trim();
    }
}
