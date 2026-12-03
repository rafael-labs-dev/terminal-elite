package com.terminal.elite.debian.update;

import android.content.Context;
import android.system.Os;
import android.util.AtomicFile;
import java.io.*;
import java.nio.charset.StandardCharsets;
import java.nio.file.*;
import java.security.*;
import java.util.*;
import org.json.*;

/** Same-schema APK upgrade: preserve the active Debian generation, never
 * overwrite user data. Back up critical mutable metadata in private storage;
 * the OS preserves the remaining application data on a same-UID upgrade. */
final class UpdateMigration {
    private static final long LIMIT=32L*1024*1024;
    private static final String[] REQUIRED={
        "files/elite-debian-v1/active/ready",
        "files/elite-debian-v1/active/rootfs/var/lib/dpkg/status",
        "files/elite-debian-v1/active/rootfs/etc/passwd",
        "files/elite-debian-v1/active/rootfs/etc/group",
        "files/elite-debian-v1/active/rootfs/etc/shadow",
        "files/elite-debian-v1/active/rootfs/etc/gshadow"
    };
    private static final String[] OPTIONAL={
        "shared_prefs/elite-debian-account-v1.xml","shared_prefs/elite-debian-ssh-v1.xml",
        "shared_prefs/elite-connection-favorites-v1.xml","shared_prefs/elite-command-favorites-v1.xml",
        "shared_prefs/elite-terminal-appearance.xml","shared_prefs/elite-wizard.xml"
    };
    private static final Set<String> ALLOWED;
    static{Set<String> names=new HashSet<>(Arrays.asList(REQUIRED));names.addAll(Arrays.asList(OPTIONAL));ALLOWED=Collections.unmodifiableSet(names);}
    private UpdateMigration(){}
    static void require(boolean ok,String msg)throws IOException{if(!ok)throw new IOException(msg);}
    static Path directory(Context c)throws IOException{
        Path root=c.getFilesDir().getCanonicalFile().toPath().resolve("elite-update-transaction-v1");
        if(!Files.exists(root,LinkOption.NOFOLLOW_LINKS)){
            Files.createDirectory(root);
            try{Os.chmod(root.toString(),0700);}catch(android.system.ErrnoException e){throw new IOException(e);}
        }
        require(Files.isDirectory(root,LinkOption.NOFOLLOW_LINKS)&&root.toRealPath().equals(root),"Diretório de atualização inválido");
        return root;
    }
    private static Path original(Context c,String name)throws IOException{
        require(ALLOWED.contains(name),"Arquivo fora do escopo de atualização");
        Path data=new File(c.getApplicationInfo().dataDir).getCanonicalFile().toPath();
        Path path=data.resolve(name);
        require(Files.isRegularFile(path,LinkOption.NOFOLLOW_LINKS)&&path.toRealPath().equals(path),"Metadado do ambiente indisponível");
        return path;
    }
    private static String copy(Path source,Path destination,long size)throws IOException{
        try{
            MessageDigest digest=MessageDigest.getInstance("SHA-256");long count=0;
            try(InputStream in=Files.newInputStream(source,StandardOpenOption.READ,LinkOption.NOFOLLOW_LINKS);
                FileOutputStream out=destination==null?null:new FileOutputStream(destination.toFile())){
                byte[] buf=new byte[65536];int n;
                while((n=in.read(buf))!=-1){count+=n;require(count<=size&&size<=LIMIT,"Metadado alterado ou muito grande");digest.update(buf,0,n);if(out!=null)out.write(buf,0,n);}
                if(out!=null){out.getFD().sync();Os.chmod(destination.toString(),0600);}
            }
            require(count==size,"Metadado alterado durante backup");
            return UpdateArtifact.hex(digest.digest());
        }catch(GeneralSecurityException|android.system.ErrnoException e){throw new IOException("Backup não verificável",e);}
    }
    static synchronized JSONObject read(Context c)throws IOException{
        Path file=directory(c).resolve("transaction.json");
        if(!Files.exists(file,LinkOption.NOFOLLOW_LINKS)&&!Files.exists(file.resolveSibling("transaction.json.bak"),LinkOption.NOFOLLOW_LINKS))return null;
        for(String suffix:new String[]{"",".bak",".new"}){
            Path part=file.resolveSibling("transaction.json"+suffix);
            require(!Files.exists(part,LinkOption.NOFOLLOW_LINKS)||Files.isRegularFile(part,LinkOption.NOFOLLOW_LINKS),"Registro de atualização inválido");
        }
        try(FileInputStream in=new AtomicFile(file.toFile()).openRead()){
            ByteArrayOutputStream out=new ByteArrayOutputStream();byte[] buf=new byte[4096];int n;
            while((n=in.read(buf))!=-1){require(out.size()+n<=65536,"Registro excede limite");out.write(buf,0,n);}
            JSONObject j=new JSONObject(new String(out.toByteArray(),StandardCharsets.UTF_8));
            require(j.getInt("schema")==1&&j.getString("backup").matches("backup-[0-9]+")&&j.getLong("source")>0&&j.getLong("target")>j.getLong("source")
                &&Arrays.asList("prepared","submitted","pending_user","installed","failed","complete").contains(j.getString("phase"))
                &&j.getString("token").matches("[a-f0-9-]{36}"),"Registro incompatível");
            return j;
        }catch(JSONException e){throw new IOException("Registro de atualização inválido",e);}
    }
    static synchronized void save(Context c,JSONObject j)throws IOException{
        Path path=directory(c).resolve("transaction.json");
        for(String suffix:new String[]{"",".bak",".new"}){
            Path part=path.resolveSibling("transaction.json"+suffix);
            require(!Files.exists(part,LinkOption.NOFOLLOW_LINKS)||Files.isRegularFile(part,LinkOption.NOFOLLOW_LINKS),"Registro de atualização inválido");
        }
        AtomicFile atomic=new AtomicFile(path.toFile());
        byte[] data=j.toString().getBytes(StandardCharsets.UTF_8);require(data.length<=65536,"Registro excede limite");
        FileOutputStream out=atomic.startWrite();
        try{out.write(data);atomic.finishWrite(out);}
        catch(IOException|RuntimeException e){atomic.failWrite(out);throw e;}
    }
    static synchronized JSONObject begin(Context c,long source,long target,String name,String notes)throws IOException{
        JSONObject old=read(c);
        require(old==null||"failed".equals(old.optString("phase"))||"complete".equals(old.optString("phase")),"Há uma atualização pendente");
        require(target>source,"Versão incompatível");
        com.terminal.elite.debian.DebianEnvironment.requireExistingForUpdate(c);
        Path root=directory(c);
        // Never discard old backups automatically; bound the number until a
        // separately approved retention flow is available.
        try(DirectoryStream<Path> backups=Files.newDirectoryStream(root,"backup-*")){
            int count=0;for(Path item:backups)require(++count<8,"Limite de backups; solicite recuperação antes de continuar");
        }
        Path backup=Files.createTempDirectory(root,"backup-");
        try{Os.chmod(backup.toString(),0700);}catch(android.system.ErrnoException e){throw new IOException(e);}
        try{
            JSONArray entries=new JSONArray();long total=0;List<String> paths=new ArrayList<>(Arrays.asList(REQUIRED));
            Path data=new File(c.getApplicationInfo().dataDir).getCanonicalFile().toPath();
            for(String path:OPTIONAL)if(Files.exists(data.resolve(path),LinkOption.NOFOLLOW_LINKS))paths.add(path);
            for(String path:paths){
                Path from=original(c,path);long size=Files.size(from);
                require(size>=0&&size<=LIMIT-total&&root.toFile().getUsableSpace()>size+256L*1024*1024,"Espaço insuficiente para backup");
                total+=size;String filename="metadata-"+entries.length();
                Path to=backup.resolve(filename);Files.createFile(to);
                String sha=copy(from,to,size);
                require(sha.equals(copy(from,null,size))&&sha.equals(copy(to,null,size)),"Backup divergente");
                entries.put(new JSONObject().put("path",path).put("file",filename).put("size",size).put("sha256",sha));
            }
            JSONObject j=new JSONObject().put("schema",1).put("source",source).put("target",target).put("name",name)
                .put("notes",ReleaseRepository.clean(notes,4000)).put("backup",backup.getFileName().toString()).put("entries",entries)
                .put("phase","prepared").put("session",-1).put("token",UUID.randomUUID().toString());
            verify(c,j);save(c,j);return j;
        }catch(JSONException e){throw new IOException("Backup não registrado",e);}
    }
    static void verify(Context c,JSONObject j)throws IOException{verify(c,j,true);}
    static void verifyBackup(Context c,JSONObject j)throws IOException{verify(c,j,false);}
    private static void verify(Context c,JSONObject j,boolean originals)throws IOException{
        try{
            String backupName=j.getString("backup");
            require(backupName.matches("backup-[0-9]+"),"Nome de backup inválido");
            Path backup=directory(c).resolve(backupName);
            require(Files.isDirectory(backup,LinkOption.NOFOLLOW_LINKS)&&backup.toRealPath().equals(backup),"Backup ausente");
            JSONArray entries=j.getJSONArray("entries");
            require(entries.length()>=REQUIRED.length&&entries.length()<=ALLOWED.size(),"Inventário de backup inválido");
            Set<String> paths=new HashSet<>();long total=0;
            for(int i=0;i<entries.length();i++){
                JSONObject item=entries.getJSONObject(i);String path=item.getString("path"),file=item.getString("file"),sha=item.getString("sha256");long size=item.getLong("size");
                require(ALLOWED.contains(path)&&paths.add(path)&&file.equals("metadata-"+i)&&sha.matches("[a-f0-9]{64}")&&size>=0&&size<=LIMIT-total,"Inventário inválido");
                total+=size;Path stored=backup.resolve(file);
                require(Files.isRegularFile(stored,LinkOption.NOFOLLOW_LINKS)&&stored.toRealPath().equals(stored),"Backup inválido");
                require(sha.equals(copy(stored,null,size)),"Backup divergente; arquivos originais preservados");
                if(originals)require(sha.equals(copy(original(c,path),null,size)),"Metadados divergentes; dados e backup preservados");
            }
            require(paths.containsAll(Arrays.asList(REQUIRED)),"Backup incompleto");
        }catch(JSONException e){throw new IOException("Inventário inválido",e);}
    }
    /** Recover verified copies into an inert, new private directory only.
     * Never overwrite an active account, DPKG database or preference file. */
    static synchronized Path recoverCopies(Context c,JSONObject j)throws IOException{
        verifyBackup(c,j);
        Path root=directory(c);
        Path dest=Files.createTempDirectory(root,"recovery-");
        try{
            Os.chmod(dest.toString(),0700);
            JSONArray entries=j.getJSONArray("entries");
            Path backup=root.resolve(j.getString("backup"));
            long total=0;
            for(int i=0;i<entries.length();i++){
                JSONObject entry=entries.getJSONObject(i);
                long size=entry.getLong("size");
                require(size<=LIMIT-total&&root.toFile().getUsableSpace()>size+256L*1024*1024,"Espaço insuficiente para recuperação");
                total+=size;
                String file=entry.getString("file");
                Path output=dest.resolve(file);Files.createFile(output);
                require(entry.getString("sha256").equals(copy(backup.resolve(file),output,size))
                    &&entry.getString("sha256").equals(copy(output,null,size)),"Recuperação divergente");
            }
            Path inventory=dest.resolve("inventory.json");
            Files.write(inventory,entries.toString().getBytes(StandardCharsets.UTF_8),StandardOpenOption.CREATE_NEW);
            Os.chmod(inventory.toString(),0600);
            return dest;
        }catch(JSONException|android.system.ErrnoException e){throw new IOException("Recuperação incompleta; originais preservados",e);}
    }
    static synchronized void phase(Context c,JSONObject j,String phase,int session)throws IOException{
        try{j.put("phase",phase).put("session",session);save(c,j);}
        catch(JSONException e){throw new IOException(e);}
    }
    static synchronized JSONObject installed(Context c,long version)throws IOException{
        JSONObject j=read(c);
        if(j==null||"failed".equals(j.optString("phase"))||"complete".equals(j.optString("phase")))return null;
        require(j.optLong("target")==version,"Versão instalada não corresponde à transação");
        com.terminal.elite.debian.DebianEnvironment.requireExistingForUpdate(c);
        verify(c,j);return j;
    }
}
