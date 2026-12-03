package com.terminal.elite.debian;

import android.system.Os;
import android.system.StructStat;
import android.system.ErrnoException;
import java.io.*;
import java.nio.ByteBuffer;
import java.nio.channels.FileChannel;
import java.nio.charset.StandardCharsets;
import java.nio.file.*;
import java.nio.file.attribute.BasicFileAttributes;
import java.security.*;
import java.util.*;
import org.json.*;

/**
 * Private, inert backup of the old product's files/home and files/usr.
 * No legacy program or profile is executed, and no symlink is followed or
 * materialized in the backup. Link text and original modes are inventory data.
 * The caller must quiesce the previous runtime and hold the provision lock.
 * This is a migration safeguard, not an additional Android security boundary.
 */
final class DebianLegacyBackup {
    private static final String BACKUP="legacy-backup-v1";
    private static final int MAX_ENTRIES=200000;
    private static final long MAX_MANIFEST=64L*1024*1024;
    private static final long RESERVE=256L*1024*1024;
    private static final LinkOption NOFOLLOW=LinkOption.NOFOLLOW_LINKS;

    private static void require(boolean yes,String message)throws IOException{
        if(!yes)throw new IOException(message);
    }
    static boolean exists(File files){
        return Files.exists(files.toPath().resolve("home"),NOFOLLOW)
            ||Files.exists(files.toPath().resolve("usr"),NOFOLLOW);
    }
    private static StructStat stat(Path path)throws IOException{
        try{return Os.lstat(path.toString());}
        catch(ErrnoException e){throw new IOException("Não foi possível verificar metadados da migração",e);}
    }
    private static void mode(Path path,int value)throws IOException{
        try{Os.chmod(path.toString(),value);}
        catch(ErrnoException e){throw new IOException("Não foi possível proteger o backup",e);}
    }
    private static void directory(Path path)throws IOException{
        require(Files.isDirectory(path,NOFOLLOW)&&path.toRealPath().equals(path),
            "Diretório de migração inválido");
    }
    private static String hex(byte[] data){
        StringBuilder result=new StringBuilder(data.length*2);
        for(byte b:data)result.append(String.format(Locale.ROOT,"%02x",b&255));
        return result.toString();
    }
    private static MessageDigest digest()throws IOException{
        try{return MessageDigest.getInstance("SHA-256");}
        catch(NoSuchAlgorithmException e){throw new IOException(e);}
    }
    private static String hash(Path source,Path copy,long size)throws IOException{
        directory(source.getParent());
        MessageDigest sha=digest();
        long count=0;
        try(InputStream in=Files.newInputStream(source,StandardOpenOption.READ,NOFOLLOW);
            FileChannel out=copy==null?null:FileChannel.open(copy,StandardOpenOption.WRITE,
                StandardOpenOption.CREATE_NEW,NOFOLLOW)){
            byte[] buffer=new byte[65536];int n;
            while((n=in.read(buffer))!=-1){
                count+=n;require(count<=size,"Arquivo legado mudou durante o backup");
                sha.update(buffer,0,n);
                if(out!=null){ByteBuffer b=ByteBuffer.wrap(buffer,0,n);while(b.hasRemaining())out.write(b);}
            }
            if(out!=null)out.force(true);
        }
        require(count==size,"Arquivo legado mudou durante o backup");
        if(copy!=null)mode(copy,0600);
        return hex(sha.digest());
    }
    private static final class Entry {
        final String name,kind,sha,link;final long size,modified,device,inode,links;
        final int mode;
        Entry(String name,String kind,String sha,String link,StructStat stat){
            this.name=name;this.kind=kind;this.sha=sha;this.link=link;
            size=stat.st_size;modified=stat.st_mtime;device=stat.st_dev;inode=stat.st_ino;
            links=stat.st_nlink;mode=stat.st_mode&07777;
        }
        JSONObject json()throws JSONException{
            return new JSONObject().put("path",name).put("kind",kind).put("sha256",sha)
                .put("target",link).put("size",size).put("mtime",modified)
                .put("device",device).put("inode",inode).put("links",links).put("mode",mode);
        }
    }
    private static final class Inventory {
        final TreeMap<String,Entry> entries=new TreeMap<>();long bytes;
        void add(Entry e)throws IOException{
            require(entries.size()<MAX_ENTRIES&&entries.put(e.name,e)==null,
                "Inventário legado excedeu o limite ou possui duplicidade");
            if(e.kind.equals("file")){
                require(e.size>=0&&bytes<=Long.MAX_VALUE-e.size,"Tamanho de backup inválido");
                bytes+=e.size;
            }
        }
        byte[] encoded()throws IOException{
            try{
                JSONArray array=new JSONArray();for(Entry e:entries.values())array.put(e.json());
                byte[] raw=new JSONObject().put("schema",1).put("entries",array)
                    .toString().getBytes(StandardCharsets.UTF_8);
                require(raw.length<=MAX_MANIFEST,"Inventário legado excedeu o limite");
                return raw;
            }catch(JSONException e){throw new IOException("Inventário de backup inválido",e);}
        }
    }
    private static boolean same(StructStat a,StructStat b){
        return a.st_dev==b.st_dev&&a.st_ino==b.st_ino&&a.st_mode==b.st_mode
            &&a.st_size==b.st_size&&a.st_mtime==b.st_mtime&&a.st_ctime==b.st_ctime
            &&a.st_nlink==b.st_nlink;
    }
    private static Inventory scan(Path files,Path destination)throws IOException{
        directory(files);
        Inventory inventory=new Inventory();
        for(String name:new String[]{"home","usr"}){
            Path root=files.resolve(name);
            if(!Files.exists(root,NOFOLLOW))continue;
            directory(root);
            Files.walkFileTree(root,new SimpleFileVisitor<Path>(){
                @Override public FileVisitResult preVisitDirectory(Path dir,BasicFileAttributes attrs)throws IOException{
                    directory(dir);
                    String relative=files.relativize(dir).toString();
                    inventory.add(new Entry(relative,"dir","","",stat(dir)));
                    if(destination!=null){
                        Path target=destination.resolve(relative);
                        directory(target.getParent());Files.createDirectory(target);mode(target,0700);
                    }
                    return FileVisitResult.CONTINUE;
                }
                @Override public FileVisitResult visitFile(Path path,BasicFileAttributes attrs)throws IOException{
                    directory(path.getParent());
                    StructStat before=stat(path);
                    String relative=files.relativize(path).toString();
                    Entry e;
                    if(attrs.isSymbolicLink()){
                        e=new Entry(relative,"link","",Files.readSymbolicLink(path).toString(),before);
                    }else if(attrs.isRegularFile()){
                        Path target=destination==null?null:destination.resolve(relative);
                        if(target!=null)directory(target.getParent());
                        e=new Entry(relative,"file",hash(path,target,before.st_size),"",before);
                    }else throw new IOException("Entrada especial legada não suportada; migração interrompida");
                    require(same(before,stat(path)),"Origem legada mudou durante o backup");
                    inventory.add(e);return FileVisitResult.CONTINUE;
                }
            });
        }
        return inventory;
    }
    private static void verifyData(Path data,Inventory expected)throws IOException{
        directory(data);
        Set<String> actual=new HashSet<>();
        Files.walkFileTree(data,new SimpleFileVisitor<Path>(){
            private Entry entry(Path path,String type)throws IOException{
                String relative=data.relativize(path).toString();
                Entry e=expected.entries.get(relative);
                require(e!=null&&e.kind.equals(type)&&actual.add(relative),"Conteúdo inesperado no backup");
                return e;
            }
            @Override public FileVisitResult preVisitDirectory(Path dir,BasicFileAttributes attrs)throws IOException{
                directory(dir);
                if(!dir.equals(data))entry(dir,"dir");
                require((stat(dir).st_mode&0777)==0700,"Diretório de backup desprotegido");
                return FileVisitResult.CONTINUE;
            }
            @Override public FileVisitResult visitFile(Path file,BasicFileAttributes attrs)throws IOException{
                require(attrs.isRegularFile()&&!attrs.isSymbolicLink(),"Arquivo de backup inválido");
                Entry e=entry(file,"file");
                require((stat(file).st_mode&0777)==0600&&attrs.size()==e.size&&hash(file,null,e.size).equals(e.sha),
                    "Integridade do backup legado divergente");
                return FileVisitResult.CONTINUE;
            }
        });
        for(Entry e:expected.entries.values())if(!e.kind.equals("link"))
            require(actual.contains(e.name),"Entrada legada ausente no backup");
    }
    private static void verify(Path files,Path backup,Inventory expected)throws IOException{
        directory(backup);
        require((stat(backup).st_mode&0777)==0700,"Backup legado desprotegido");
        Path manifest=backup.resolve("manifest.json");
        require(Files.isRegularFile(manifest,NOFOLLOW)&&(stat(manifest).st_mode&0777)==0600
            &&Files.size(manifest)<=MAX_MANIFEST,"Manifesto de backup inválido");
        require(Arrays.equals(expected.encoded(),Files.readAllBytes(manifest)),
            "Origem e inventário de backup divergentes");
        verifyData(backup.resolve("data"),expected);
        // Verify source again after hashing the backup, not just before the copy.
        require(Arrays.equals(expected.encoded(),scan(files,null).encoded()),
            "Origem legada mudou durante a verificação");
    }
    static File create(File files,File base)throws IOException{
        Path origin=files.toPath(),target=base.toPath().resolve(BACKUP);
        directory(origin);directory(base.toPath());
        if(!exists(files))return null;
        Inventory first=scan(origin,null);
        require(!first.entries.isEmpty(),"Inventário legado vazio");
        if(Files.exists(target,NOFOLLOW)){
            verify(origin,target,first);return target.toFile();
        }
        require(base.getUsableSpace()>RESERVE&&first.bytes<base.getUsableSpace()-RESERVE,
            "Espaço insuficiente para preservar o ambiente antigo");
        Path stage=Files.createTempDirectory(base.toPath(),"legacy-backup-staging-");
        mode(stage,0700);
        Path data=Files.createDirectory(stage.resolve("data"));mode(data,0700);
        Inventory copied=scan(origin,data);
        byte[] manifest=first.encoded();
        require(Arrays.equals(manifest,copied.encoded()),"Origem legada mudou durante a cópia");
        Path inventory=stage.resolve("manifest.json");
        try(FileChannel out=FileChannel.open(inventory,StandardOpenOption.WRITE,
                StandardOpenOption.CREATE_NEW,NOFOLLOW)){
            ByteBuffer b=ByteBuffer.wrap(manifest);while(b.hasRemaining())out.write(b);out.force(true);
        }
        mode(inventory,0600);
        verify(origin,stage,first);
        require(!Files.exists(target,NOFOLLOW),"Backup legado já existe");
        Files.move(stage,target,StandardCopyOption.ATOMIC_MOVE);
        verify(origin,target,first);
        return target.toFile();
    }
    static void requireVerified(File files,File base)throws IOException{
        if(!exists(files))return;
        Path backup=base.toPath().resolve(BACKUP);
        require(Files.exists(backup,NOFOLLOW),
            "Ambiente anterior detectado. Backup de migração verificado necessário antes da ativação.");
        verify(files.toPath(),backup,scan(files.toPath(),null));
    }
}
