package com.terminal.elite.debian;

import android.content.Context;
import android.content.SharedPreferences;
import android.net.ConnectivityManager;
import android.net.LinkProperties;
import java.io.*;
import java.net.Inet4Address;
import java.net.InetAddress;
import java.nio.charset.StandardCharsets;
import java.nio.file.*;
import java.util.*;
import java.util.concurrent.TimeUnit;

/** Actual Debian account operations. PRoot identities are not an Android
 * security boundary; these settings never grant Android root. */
public final class DebianAccount {
    public static final class Profile {
        public final String name;public final int uid,gid;
        public final boolean admin,passwordless,defaultUser,home;
        Profile(String n,int u,int g,boolean a,boolean p,boolean d,boolean h){name=n;uid=u;gid=g;admin=a;passwordless=p;defaultUser=d;home=h;}
        public String guestHome(){return "/home/"+name;}
    }
    public interface Progress {void update(int done,String detail);}
    private final Context context;
    private final DebianEnvironment env;
    private final SharedPreferences prefs;
    public DebianAccount(Context c,DebianEnvironment e){context=c.getApplicationContext();env=e;prefs=context.getSharedPreferences("elite-debian-account-v1",Context.MODE_PRIVATE);}
    public static boolean validName(String n){return n!=null&&n.matches("[a-z_][a-z0-9_-]{0,30}")&&!n.equals("root");}
    public static int strength(CharSequence p){
        int count=0;boolean lower=false,upper=false,digit=false,symbol=false;
        for(int i=0;i<p.length();i++){char c=p.charAt(i);lower|=Character.isLowerCase(c);upper|=Character.isUpperCase(c);digit|=Character.isDigit(c);symbol|=!Character.isLetterOrDigit(c);}
        if(p.length()>=8)count++;if(p.length()>=12)count++;if(lower&&upper)count++;if(digit)count++;if(symbol)count++;return count;
    }
    private static void require(boolean b,String m)throws IOException{if(!b)throw new IOException(m);}
    private static void password(char[] p)throws IOException{
        require(p!=null&&p.length>=8&&p.length<=128,"Use uma senha de 8 a 128 caracteres");
        for(int i=0;i<p.length;i++){
            char c=p[i];require(!Character.isISOControl(c)&&c!=':',"A senha não pode conter dois-pontos ou caracteres de controle");
            if(Character.isHighSurrogate(c))require(++i<p.length&&Character.isLowSurrogate(p[i]),"Senha contém Unicode inválido");
            else require(!Character.isLowSurrogate(c),"Senha contém Unicode inválido");
        }
    }
    private List<String> read(String file)throws IOException{
        Path p=env.root().toPath().resolve(file);
        require(p.toFile().getCanonicalFile().equals(p.toFile().getAbsoluteFile())&&Files.isRegularFile(p,LinkOption.NOFOLLOW_LINKS)&&Files.size(p)<1024*1024,"Arquivo de contas inválido");
        return Files.readAllLines(p,StandardCharsets.UTF_8);
    }
    private String[] account(String name)throws IOException{
        String[] found=null;
        for(String line:read("etc/passwd")){
            String[] f=line.split(":",-1);
            if(f.length==7&&f[0].equals(name)){require(found==null,"Registro de usuário duplicado");found=f;}
        }
        return found;
    }
    private String[] group(String name)throws IOException{
        String[] found=null;
        for(String line:read("etc/group")){
            String[] f=line.split(":",-1);
            if(f.length==4&&f[0].equals(name)){require(found==null,"Registro de grupo duplicado");found=f;}
        }
        return found;
    }
    private void verifyIdentity(Profile p)throws IOException{
        String[] a=account(p.name);
        require(a!=null&&a[2].equals(Integer.toString(p.uid))&&a[3].equals(Integer.toString(p.gid))&&a[5].equals(p.guestHome())&&a[6].equals("/bin/bash"),"Identidade Debian divergente; recuperação necessária");
        String[] g=group(p.name);
        require(g!=null&&g[2].equals(Integer.toString(p.gid)),"Grupo pessoal divergente");
        for(String line:read("etc/passwd")){
            String[] f=line.split(":",-1);
            require(f.length!=7||f[0].equals(p.name)||!f[2].equals(Integer.toString(p.uid)),"UID compartilhado com outra conta");
        }
    }
    private void verify(Profile p)throws IOException{
        verifyIdentity(p);
        File h=new File(env.root(),p.guestHome().substring(1));
        require(Files.isDirectory(h.toPath(),LinkOption.NOFOLLOW_LINKS)&&h.getCanonicalFile().equals(h.getAbsoluteFile()),"Diretório pessoal inválido");
    }
    private Profile recorded()throws IOException{
        if(!prefs.getBoolean("complete",false))return null;
        Profile p=new Profile(prefs.getString("name",""),prefs.getInt("uid",-1),prefs.getInt("gid",-1),prefs.getBoolean("admin",false),prefs.getBoolean("passwordless",false),prefs.getBoolean("defaultUser",true),prefs.getBoolean("home",true));
        require(validName(p.name)&&p.uid>=1000&&p.uid<60000&&p.gid==p.uid&&(!p.passwordless||p.admin),"Preferências de usuário inválidas");return p;
    }
    public Profile current()throws IOException{require(prefs.getString("policyName","").isEmpty(),"Recuperação administrativa pendente");Profile p=recorded();if(p!=null)verify(p);return p;}
    public synchronized boolean canRepairHome()throws IOException{
        Profile p=recorded();if(p==null)return false;verifyIdentity(p);
        File home=new File(env.root(),p.guestHome().substring(1));
        return home.getCanonicalFile().equals(home.getAbsoluteFile())&&!Files.exists(home.toPath(),LinkOption.NOFOLLOW_LINKS);
    }
    public synchronized void repairMissingHome()throws IOException{
        require(canRepairHome(),"Não há Home ausente recuperável");
        Profile p=recorded();
        root(20,"/usr/bin/install","-d","-m","0700","-o",p.name,"-g",p.name,p.guestHome());
        verify(p);
    }
    public String pendingName(){return prefs.getString("pendingName","");}
    private int freeId()throws IOException{
        Set<Integer> used=new HashSet<>();
        for(String file:new String[]{"etc/passwd","etc/group"})for(String line:read(file)){
            String[] f=line.split(":",-1);if(f.length>2)try{used.add(Integer.parseInt(f[2]));}catch(NumberFormatException ignored){}
        }
        for(int i=1000;i<60000;i++)if(!used.contains(i))return i;
        throw new IOException("Sem UID/GID disponível");
    }
    ProcessBuilder command(String id,String home,String... command)throws IOException{
        ArrayList<String> argv=new ArrayList<>(Arrays.asList(env.executable(),"--link2symlink","-i",id,"-r",env.root().getPath(),"-w",home,
            "-b","/dev/null:/dev/null","-b","/dev/urandom:/dev/urandom","-b","/dev/zero:/dev/zero","-b","/dev/random:/dev/random",
            "-b","/dev/tty:/dev/tty","-b","/dev/pts:/dev/pts","-b","/dev/ptmx:/dev/ptmx"));
        DebianKernelAccess.appendProc(env.root(),argv);
        Collections.addAll(argv,"/usr/bin/env","-i","PATH=/usr/sbin:/usr/bin:/sbin:/bin","HOME="+home,"LANG=C.UTF-8","DEBIAN_FRONTEND=noninteractive");
        Collections.addAll(argv,command);
        ProcessBuilder pb=new ProcessBuilder(argv).directory(env.work()).redirectErrorStream(true);
        pb.environment().clear();for(String entry:env.environment()){int n=entry.indexOf('=');pb.environment().put(entry.substring(0,n),entry.substring(n+1));}
        return pb;
    }
    String run(String id,String home,int seconds,byte[] input,boolean sensitive,String... command)throws IOException{
        File log=Files.createTempFile(env.work().toPath(),"account-",".out").toFile();
        ProcessBuilder pb=command(id,home,command).redirectOutput(sensitive?new File("/dev/null"):log);
        Process p=null;
        try{
            p=pb.start();try(OutputStream out=p.getOutputStream()){if(input!=null)out.write(input);}
            if(!p.waitFor(seconds,TimeUnit.SECONDS)){p.destroyForcibly();throw new IOException("Operação excedeu o limite de tempo");}
            require(p.exitValue()==0,"Operação Debian falhou (código "+p.exitValue()+")");
            require(log.length()<=1024*1024,"Saída da operação excedeu o limite");
            return sensitive?"":new String(Files.readAllBytes(log.toPath()),StandardCharsets.UTF_8);
        }catch(InterruptedException ex){Thread.currentThread().interrupt();throw new IOException("Operação interrompida",ex);}
        finally{if(p!=null&&p.isAlive())p.destroyForcibly();Files.deleteIfExists(log.toPath());if(input!=null)Arrays.fill(input,(byte)0);}
    }
    String root(int seconds,String... args)throws IOException{return run("0:0","/root",seconds,null,false,args);}
    // Only read-only managed package queries/checks use this path. Never use
    // its timeout for a mutating transaction, sudo authentication or recovery.
    String packageQuery(int seconds,String... args)throws IOException{
        File log=Files.createTempFile(env.work().toPath(),"apt-query-",".out").toFile();
        Process p=null;
        try{
            p=command("0:0","/root",args).redirectOutput(log).start();
            p.getOutputStream().close();
            if(!p.waitFor(seconds,TimeUnit.SECONDS))throw new IOException("Consulta APT excedeu o limite de tempo.");
            require(log.length()<=1024*1024,"Saída da consulta APT excedeu o limite");
            String output=new String(Files.readAllBytes(log.toPath()),StandardCharsets.UTF_8);
            if(p.exitValue()!=0)throw new IOException(DebianAptPolicy.failureMessage(p.exitValue(),output));
            return output;
        }catch(InterruptedException e){Thread.currentThread().interrupt();throw new IOException("Consulta APT interrompida",e);}
        finally{if(p!=null&&p.isAlive())p.destroyForcibly();Files.deleteIfExists(log.toPath());}
    }
    private void setPassword(String name,char[] p)throws IOException{
        password(p);
        // Password is never passed as a process argument or written to disk by Java.
        java.nio.CharBuffer buffer=java.nio.CharBuffer.allocate(name.length()+p.length+2);
        buffer.put(name).put(':').put(p).put('\n').flip();
        java.nio.ByteBuffer bytes=StandardCharsets.UTF_8.encode(buffer);
        byte[] input=new byte[bytes.remaining()];bytes.get(input);
        try{run("0:0","/root",30,input,true,"/usr/sbin/chpasswd");}
        finally{Arrays.fill(input,(byte)0);Arrays.fill(buffer.array(),'\0');if(bytes.hasArray())Arrays.fill(bytes.array(),(byte)0);}
    }
    void network()throws IOException{
        ConnectivityManager cm=context.getSystemService(ConnectivityManager.class);
        LinkProperties lp=cm.getLinkProperties(cm.getActiveNetwork());
        require(lp!=null,"Conecte-se à internet para acessar os repositórios Debian");
        StringBuilder dns=new StringBuilder();for(InetAddress address:lp.getDnsServers())if(address instanceof Inet4Address)dns.append("nameserver ").append(address.getHostAddress()).append('\n');
        require(dns.length()>0,"DNS IPv4 indisponível");
        Path file=env.root().toPath().resolve("etc/resolv.conf");
        require(Files.isRegularFile(file,LinkOption.NOFOLLOW_LINKS)&&file.toFile().getCanonicalFile().equals(file.toFile().getAbsoluteFile()),"Configuração DNS inválida");
        Files.write(file,dns.toString().getBytes(StandardCharsets.US_ASCII));
    }
    private void sudoPackage()throws IOException{
        installPackage("sudo","usr/bin/sudo");
    }
    void installPackage(String name,String executable)throws IOException{
        if(new File(env.root(),executable).isFile()){
            String status=root(20,"/usr/bin/dpkg-query","-W","-f=${Status}",name);
            require("install ok installed".equals(status.trim()),"Pacote parcialmente configurado: "+name);
            root(30,"/usr/bin/apt-get","check");return;
        }
        network();
        root(180,"/usr/bin/apt-get","-o","Acquire::Retries=1","-o","Acquire::http::Timeout=20","-o","APT::Update::Error-Mode=any","update");
        root(180,"/usr/bin/apt-get","-o","Dpkg::Use-Pty=0","-o","Acquire::Retries=1","-o","Acquire::http::Timeout=20","install","-y","--no-install-recommends",name);
    }
    public synchronized Profile preferences(boolean defaultUser,boolean home)throws IOException{
        Profile p=current();require(p!=null,"Conta ainda não configurada");
        require(prefs.edit().putBoolean("defaultUser",defaultUser).putBoolean("home",home).commit(),"Falha ao salvar preferências");
        return current();
    }
    private boolean sudoMember(String name)throws IOException{
        return Arrays.asList(root(15,"/usr/bin/id","-Gn",name).trim().split("\\s+")).contains("sudo");
    }
    private void setSudoMember(String name,boolean desired)throws IOException{
        if(sudoMember(name)==desired)return;
        if(desired)root(20,"/usr/sbin/usermod","-aG","sudo",name);
        else root(20,"/usr/bin/gpasswd","-d",name,"sudo");
        require(sudoMember(name)==desired,"Grupo administrativo divergente");
    }
    private byte[] managedRule(Path rule,String name)throws IOException{
        require(rule.getParent().toFile().getCanonicalFile().equals(rule.getParent().toFile().getAbsoluteFile()),"Diretório sudoers inválido");
        if(!Files.exists(rule,LinkOption.NOFOLLOW_LINKS))return null;
        require(Files.isRegularFile(rule,LinkOption.NOFOLLOW_LINKS)&&Files.size(rule)<65536,"Regra sudo inválida");
        byte[] bytes=Files.readAllBytes(rule);
        String content=new String(bytes,StandardCharsets.US_ASCII),prefix="# Terminal Elite managed\n"+name+" ALL=(ALL:ALL) ";
        require(content.equals(prefix+"NOPASSWD: ALL\n")||content.equals(prefix+"PASSWD: ALL\n"),"Regra sudo existente não gerenciada");
        return bytes;
    }
    private void replaceManagedRule(Path rule,byte[] data,boolean validate)throws IOException{
        if(data==null){Files.deleteIfExists(rule);return;}
        Path temporary=Files.createTempFile(rule.getParent(),".elite-sudo-",".tmp");
        try{
            Files.write(temporary,data);
            root(15,"/bin/chmod","0440","/etc/sudoers.d/"+temporary.getFileName());
            if(validate)root(15,"/usr/sbin/visudo","-cf","/etc/sudoers.d/"+temporary.getFileName());
            Files.move(temporary,rule,StandardCopyOption.ATOMIC_MOVE,StandardCopyOption.REPLACE_EXISTING);
        }finally{Files.deleteIfExists(temporary);}
    }
    private static String ruleKind(byte[] rule){
        if(rule==null)return "none";
        return new String(rule,StandardCharsets.US_ASCII).contains("NOPASSWD:")?"nopasswd":"passwd";
    }
    private static byte[] ruleBytes(String name,String kind)throws IOException{
        if("none".equals(kind))return null;
        require("passwd".equals(kind)||"nopasswd".equals(kind),"Registro administrativo inválido");
        return ("# Terminal Elite managed\n"+name+" ALL=(ALL:ALL) "+("nopasswd".equals(kind)?"NOPASSWD":"PASSWD")+": ALL\n").getBytes(StandardCharsets.US_ASCII);
    }
    public synchronized void recoverAdministrativePolicy()throws IOException{
        String name=prefs.getString("policyName","");
        if(name.isEmpty())return;
        Profile existing=recorded();
        require(validName(name)&&(existing!=null?existing.name.equals(name):name.equals(pendingName())),"Registro administrativo incompatível");
        Path rule=env.root().toPath().resolve("etc/sudoers.d/90-terminal-elite");
        byte[] previous=ruleBytes(name,prefs.getString("policyBefore",""));
        byte[] next=ruleBytes(name,prefs.getString("policyAfter",""));
        byte[] actual=managedRule(rule,name);
        require(Arrays.equals(actual,previous)||Arrays.equals(actual,next),"Regra administrativa modificada externamente");
        boolean installed=new File(env.root(),"usr/bin/sudo").isFile();
        if(!Arrays.equals(actual,previous))replaceManagedRule(rule,previous,installed);
        setSudoMember(name,prefs.getBoolean("policyMember",false));
        if(installed)root(15,"/usr/sbin/visudo","-cf","/etc/sudoers");
        require(clearPolicy(prefs.edit()).commit(),"Não foi possível concluir a recuperação administrativa");
    }
    private SharedPreferences.Editor clearPolicy(SharedPreferences.Editor e){
        return e.remove("policyName").remove("policyBefore").remove("policyAfter").remove("policyMember");
    }
    private void privileges(Profile p)throws IOException{
        Path rule=env.root().toPath().resolve("etc/sudoers.d/90-terminal-elite");
        managedRule(rule,p.name);
        if(p.admin)sudoPackage();
        boolean installed=new File(env.root(),"usr/bin/sudo").isFile();
        if(installed)root(15,"/usr/sbin/visudo","-cf","/etc/sudoers");
        byte[] previous=managedRule(rule,p.name);
        boolean previousMember=sudoMember(p.name);
        byte[] next=ruleBytes(p.name,p.admin?(p.passwordless?"nopasswd":"passwd"):"none");
        // Persist only policy metadata, never a password or password hash.
        // Clear in the same preferences commit as the new profile.
        require(prefs.edit().putString("policyName",p.name).putString("policyBefore",ruleKind(previous))
            .putString("policyAfter",ruleKind(next)).putBoolean("policyMember",previousMember).commit(),"Não foi possível registrar a recuperação administrativa");
        if(!Arrays.equals(previous,next))replaceManagedRule(rule,next,installed);
        setSudoMember(p.name,p.admin);
        if(installed)root(15,"/usr/sbin/visudo","-cf","/etc/sudoers");
    }
    public synchronized Profile apply(String name,char[] secret,boolean admin,boolean passwordless,boolean defaultUser,boolean home,Progress progress)throws IOException{
        require(validName(name),"Nome de usuário Linux inválido");password(secret);
        require(!passwordless||admin,"Sudo sem senha exige privilégios administrativos");
        recoverAdministrativePolicy();
        Profile existing=current();require(existing==null||existing.name.equals(name),"Não é possível substituir a conta existente");
        int uid;
        if(existing!=null)uid=existing.uid;
        else if(!pendingName().isEmpty()){require(pendingName().equals(name),"Retome a configuração da conta pendente");uid=prefs.getInt("pendingUid",-1);require(uid>=1000&&uid<60000,"Registro de recuperação inválido");}
        else{
            require(account(name)==null&&group(name)==null&&!Files.exists(new File(env.root(),"home/"+name).toPath(),LinkOption.NOFOLLOW_LINKS),"Usuário, grupo ou Home já existente");
            uid=freeId();require(prefs.edit().putString("pendingName",name).putInt("pendingUid",uid).commit(),"Não foi possível gravar recuperação");
        }
        Profile next=new Profile(name,uid,uid,admin,passwordless,defaultUser,home);
        progress.update(0,"Criando usuário e diretório pessoal");
        if(account(name)==null)root(30,"/usr/sbin/useradd","--create-home","--user-group","--uid",Integer.toString(uid),"--shell","/bin/bash",name);
        // A previous useradd may have committed passwd/group before creating Home.
        String[] created=account(name);
        require(created!=null&&created[2].equals(Integer.toString(uid))&&created[3].equals(Integer.toString(uid))&&created[5].equals(next.guestHome())&&created[6].equals("/bin/bash"),"Conta parcial divergente");
        verifyIdentity(next);
        File personal=new File(env.root(),next.guestHome().substring(1));
        require(personal.getCanonicalFile().equals(personal.getAbsoluteFile()),"Diretório pessoal inválido");
        if(!Files.exists(personal.toPath(),LinkOption.NOFOLLOW_LINKS))
            root(20,"/usr/bin/install","-d","-m","0700","-o",name,"-g",name,next.guestHome());
        verify(next);
        progress.update(1,"Configurando senha");
        setPassword(name,secret);
        progress.update(2,"Configurando privilégios administrativos");
        try{
        privileges(next);
        progress.update(3,"Validando identidade e ambiente");
        String id=run(uid+":"+uid,next.guestHome(),20,null,false,"/usr/bin/id","-u");require(Integer.toString(uid).equals(id.trim()),"UID convidado divergente");
        if(admin){
            if(passwordless)require("0".equals(run(uid+":"+uid,next.guestHome(),20,null,false,"/usr/bin/sudo","-n","/usr/bin/id","-u").trim()),"Sudo sem senha não validado");
            else{
                // Verify password authentication using the same secret sent through stdin.
                java.nio.CharBuffer chars=java.nio.CharBuffer.allocate(secret.length+1);chars.put(secret).put('\n').flip();
                java.nio.ByteBuffer bytes=StandardCharsets.UTF_8.encode(chars);byte[] input=new byte[bytes.remaining()];bytes.get(input);
                try{run(uid+":"+uid,next.guestHome(),25,input,true,"/usr/bin/sudo","-S","-k","-p","","/bin/sh","-c","test \"$(/usr/bin/id -u)\" = 0");}
                finally{Arrays.fill(chars.array(),'\0');if(bytes.hasArray())Arrays.fill(bytes.array(),(byte)0);}
            }
        }
        progress.update(4,"Salvando preferências de inicialização");
        require(clearPolicy(prefs.edit().putBoolean("complete",true).putString("name",name).putInt("uid",uid).putInt("gid",uid).putBoolean("admin",admin).putBoolean("passwordless",passwordless).putBoolean("defaultUser",defaultUser).putBoolean("home",home).remove("pendingName").remove("pendingUid")).commit(),"Falha ao salvar preferências");
        }catch(IOException|RuntimeException failure){
            try{recoverAdministrativePolicy();}
            catch(IOException|RuntimeException recovery){
                failure.addSuppressed(recovery);
                throw new IOException("Recuperação administrativa pendente; tente novamente. A senha pode ter sido alterada.",failure);
            }
            throw new IOException("Configuração administrativa não concluída; política anterior restaurada. A senha pode ter sido alterada.",failure);
        }
        progress.update(5,"Configuração concluída");return next;
    }
}
