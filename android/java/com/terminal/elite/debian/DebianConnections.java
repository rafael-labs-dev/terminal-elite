package com.terminal.elite.debian;

import android.content.Context;
import android.content.SharedPreferences;
import org.json.*;
import java.io.*;
import java.nio.file.*;
import java.util.*;

/** Metadata only. OpenSSH owns credentials and host verification in the
 * active Debian identity. Never save a password or read a private key here. */
public final class DebianConnections {
    public static final int LIMIT=40;
    public static final class Favorite {
        public final String id,label,host,user,key;
        public final int port;
        public final boolean sftp;
        public Favorite(String id,String label,String host,int port,String user,boolean sftp,String key)throws IOException{
            this.id=id==null?UUID.randomUUID().toString():id;
            this.label=label==null?"":label.trim();
            this.host=host==null?"":host.trim().toLowerCase(Locale.ROOT);
            this.user=user==null?"":user.trim();
            this.port=port;this.sftp=sftp;this.key=key==null?"":key.trim();
            require(this.id.matches("[a-f0-9-]{36}"),"Identificador inválido");
            require(!this.label.isEmpty()&&this.label.length()<=48&&!this.label.codePoints().anyMatch(Character::isISOControl),"Nome de conexão inválido");
            require(this.host.length()<=253&&this.host.matches("[a-z0-9](?:[a-z0-9.-]*[a-z0-9])?")&&!this.host.contains(".."),"Informe um nome DNS ou IPv4 válido");
            require(this.user.matches("[A-Za-z0-9_][A-Za-z0-9_.-]{0,63}"),"Usuário remoto inválido");
            require(port>=1&&port<=65535,"Porta inválida");
            require(this.key.isEmpty()||this.key.matches("[A-Za-z0-9_][A-Za-z0-9_.-]{0,95}")&&!this.key.endsWith(".pub"),"Informe apenas o nome da chave privada em ~/.ssh");
        }
        public String protocol(){return sftp?"SFTP":"SSH";}
        public String endpoint(){return user+"@"+host+":"+port;}
        private JSONObject json()throws JSONException{return new JSONObject().put("id",id).put("label",label).put("host",host).put("port",port).put("user",user).put("sftp",sftp).put("key",key);}
        private static Favorite read(JSONObject o)throws JSONException,IOException{return new Favorite(o.getString("id"),o.getString("label"),o.getString("host"),o.getInt("port"),o.getString("user"),o.getBoolean("sftp"),o.getString("key"));}
    }
    private final Context context;private final DebianEnvironment env;private final DebianAccount account;private final SharedPreferences prefs;
    public DebianConnections(Context c,DebianEnvironment e,DebianAccount a){context=c.getApplicationContext();env=e;account=a;prefs=context.getSharedPreferences("elite-connection-favorites-v1",Context.MODE_PRIVATE);}
    private static void require(boolean ok,String msg)throws IOException{if(!ok)throw new IOException(msg);}
    public synchronized List<Favorite> list()throws IOException{
        try{
            JSONArray rows=new JSONArray(prefs.getString("favorites","[]"));
            require(rows.length()<=LIMIT,"Limite de conexões excedido");
            List<Favorite> result=new ArrayList<>();Set<String> ids=new HashSet<>();
            for(int i=0;i<rows.length();i++){Favorite f=Favorite.read(rows.getJSONObject(i));require(ids.add(f.id),"Conexão duplicada");result.add(f);}
            return result;
        }catch(JSONException e){throw new IOException("Conexões salvas inválidas",e);}
    }
    private void store(List<Favorite> rows)throws IOException{
        try{JSONArray json=new JSONArray();for(Favorite f:rows)json.put(f.json());require(prefs.edit().putString("favorites",json.toString()).commit(),"Não foi possível salvar conexões");}
        catch(JSONException e){throw new IOException("Não foi possível registrar conexão",e);}
    }
    public synchronized void save(Favorite f)throws IOException{
        List<Favorite> rows=list();int pos=-1;
        for(int i=0;i<rows.size();i++){Favorite old=rows.get(i);if(old.id.equals(f.id))pos=i;else require(!old.label.equalsIgnoreCase(f.label),"Já existe uma conexão com esse nome");}
        if(pos>=0)rows.set(pos,f);else{require(rows.size()<LIMIT,"Limite de conexões atingido");rows.add(f);}store(rows);
    }
    public synchronized void remove(String id)throws IOException{List<Favorite> rows=list();require(rows.removeIf(f->f.id.equals(id)),"Conexão não encontrada");store(rows);}
    public boolean available(boolean sftp){return new File(env.root(),sftp?"usr/bin/sftp":"usr/bin/ssh").canExecute();}
    public static final class ClientLaunch {
        public final String[] argv;public final String cwd,protocol,endpoint;
        ClientLaunch(String[] a,String c,Favorite f){argv=a;cwd=c;protocol=f.protocol();endpoint=f.endpoint();}
    }
    public ClientLaunch launch(Favorite f)throws IOException{
        require(available(f.sftp),"Instale openssh-client na central de pacotes antes de conectar");
        DebianAccount.Profile p=account.current();
        boolean personal=p!=null&&p.defaultUser;
        String home=personal?p.guestHome():"/root",identity=personal?p.uid+":"+p.gid:"0:0";
        File h=env.sessionHome(p).getAbsoluteFile();
        File ssh=new File(h,".ssh"),known=new File(ssh,"elite_known_hosts");
        require(h.getCanonicalFile().equals(h),"Diretório pessoal inválido");
        require(ssh.getCanonicalFile().equals(ssh),"Diretório SSH simbólico não permitido");
        if(!ssh.exists())account.run(identity,home,15,null,false,"/bin/mkdir","-m","0700",home+"/.ssh");
        require(Files.isDirectory(ssh.toPath(),LinkOption.NOFOLLOW_LINKS)&&ssh.getCanonicalFile().equals(ssh),"Diretório SSH inválido");
        require(known.getCanonicalFile().equals(known),"Arquivo de confiança inválido");
        // Restrict managed SSH directory and trust file, do not modify other files.
        require(account.run(identity,home,15,null,false,"/usr/bin/stat","-c","%a",home+"/.ssh").trim().equals("700"),"Proteja ~/.ssh com chmod 700 antes de conectar");
        // Never chmod or replace an existing trust file: a hard link could
        // change another user's file. Reject ambiguous or unsafe metadata.
        Path trust=known.toPath();
        if(!Files.notExists(trust,LinkOption.NOFOLLOW_LINKS)){
            require(Files.isRegularFile(trust,LinkOption.NOFOLLOW_LINKS),"Arquivo de confiança inválido");
            String metadata=account.run(identity,home,15,null,false,"/usr/bin/stat","-c","%a:%h",home+"/.ssh/elite_known_hosts").trim();
            require(metadata.equals("600:1")||metadata.equals("644:1"),"Proteja elite_known_hosts com modo 600 ou 644 e sem links físicos antes de conectar");
            require(Files.isRegularFile(trust,LinkOption.NOFOLLOW_LINKS)&&known.getCanonicalFile().equals(known),"Arquivo de confiança alterado");
        }
        List<String> args=new ArrayList<>();
        Collections.addAll(args,f.sftp?"/usr/bin/sftp":"/usr/bin/ssh","-F","/dev/null",
            "-o","StrictHostKeyChecking=ask","-o","UpdateHostKeys=no","-o","HashKnownHosts=yes","-o","VerifyHostKeyDNS=no",
            "-o","UserKnownHostsFile="+home+"/.ssh/elite_known_hosts","-o","GlobalKnownHostsFile=/dev/null",
            "-o","IdentityAgent=none","-o","IdentitiesOnly=yes","-o","AddKeysToAgent=no",
            "-o","ForwardAgent=no","-o","ForwardX11=no","-o","ClearAllForwardings=yes",
            "-o","PermitLocalCommand=no","-o","ControlMaster=no","-o","ControlPath=none",
            "-o","ConnectTimeout=10","-o","ServerAliveInterval=15","-o","ServerAliveCountMax=2");
        if(f.key.isEmpty())Collections.addAll(args,"-o","PubkeyAuthentication=no","-o","PreferredAuthentications=password,keyboard-interactive");
        else{
            File key=new File(ssh,f.key);
            require(key.getCanonicalFile().equals(key)&&Files.isRegularFile(key.toPath(),LinkOption.NOFOLLOW_LINKS),"Chave privada não encontrada no diretório ~/.ssh");
            String mode=account.run(identity,home,15,null,false,"/usr/bin/stat","-c","%a",home+"/.ssh/"+f.key).trim();
            require(mode.equals("600")||mode.equals("400"),"Proteja a chave privada com chmod 600 ou 400 antes de conectar");
            Collections.addAll(args,"-o","PreferredAuthentications=publickey","-i",home+"/.ssh/"+f.key);
        }
        Collections.addAll(args,f.sftp?"-P":"-p",Integer.toString(f.port),"--",f.user+"@"+f.host);
        DebianEnvironment.Launch shell=env.interactive(context,h,p);
        List<String> launch=new ArrayList<>(Arrays.asList(shell.argv).subList(0,shell.argv.length-4));
        launch.addAll(args);
        return new ClientLaunch(launch.toArray(new String[0]),shell.cwd,f);
    }
}
