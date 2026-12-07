package com.terminal.elite.debian;

import java.io.*;
import java.nio.channels.FileChannel;
import java.nio.channels.FileLock;
import java.nio.file.*;
import java.nio.file.attribute.PosixFilePermissions;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.Arrays;
import java.util.Collections;
import java.util.Map;
import java.util.TreeMap;
import java.util.Objects;
import java.util.UUID;

/**
 * Private journal of operations managed by the package central, not a package
 * database. Only records verified observations supplied by its owner; it
 * never invokes APT, releases APT locks, authenticates users or repairs DPKG.
 * PRoot shares the Android app UID; this is crash detection, not a sandbox.
 */
public final class DebianPackageJournal {
    public enum Action { INSTALL, REMOVE, UPGRADE, REFRESH, RECOVER, LEGACY }
    public enum Phase { PLANNED, AUTHORIZED, RUNNING, VERIFYING, PENDING, RECOVERING, RECOVERY_VERIFYING, VALIDATED, RECONCILED }
    public enum Observation { UNKNOWN, MATCHED, NOT_MATCHED, NOT_APPLICABLE }
    public static final class Entry {
        public final String id,name,previous,candidate;
        public final Action action;
        public final Phase phase;
        public final long started,updated;
        public final Integer exitCode,recoveryExitCode;
        public final int recoveryAttempts;
        public final boolean auditClean,dependencyCheck;
        public final Observation observation;
        /** Empty for historical schema 2 removals, whose full plan is unknown. */
        public final Map<String,String> removalPlan;
        private Entry(String id,Action action,String name,String previous,String candidate,
                Phase phase,long started,long updated,Integer exitCode,boolean auditClean,
                boolean dependencyCheck,Observation observation,int recoveryAttempts,Integer recoveryExitCode,Map<String,String> removalPlan){
            this.id=id;this.action=action;this.name=name;this.previous=previous;this.candidate=candidate;
            this.phase=phase;this.started=started;this.updated=updated;this.exitCode=exitCode;
            this.auditClean=auditClean;this.dependencyCheck=dependencyCheck;this.observation=observation;
            this.recoveryAttempts=recoveryAttempts;this.recoveryExitCode=recoveryExitCode;
            this.removalPlan=Collections.unmodifiableMap(new TreeMap<>(removalPlan));
        }
        public boolean unresolved(){return phase!=Phase.VALIDATED&&phase!=Phase.RECONCILED;}
    }
    private static final int MAGIC=0x45415054, SCHEMA=3, LEGACY_SCHEMA=2, MAX_BYTES=65536, MAX_PLAN=100;
    private static final Object PROCESS_LOCK=new Object();
    private static final java.nio.file.attribute.FileAttribute<java.util.Set<java.nio.file.attribute.PosixFilePermission>>
        FILE_MODE=PosixFilePermissions.asFileAttribute(PosixFilePermissions.fromString("rw-------")),
        DIR_MODE=PosixFilePermissions.asFileAttribute(PosixFilePermissions.fromString("rwx------"));
    public interface DirectorySync {void sync(Path directory)throws IOException;}
    private final Path directory,current,lock;
    private final DirectorySync directorySync;
    public DebianPackageJournal(File privateFiles)throws IOException{
        this(privateFiles,dir->{try(FileChannel channel=FileChannel.open(dir,StandardOpenOption.READ)){channel.force(true);}});
    }
    public DebianPackageJournal(File privateFiles,DirectorySync directorySync)throws IOException{
        this.directorySync=Objects.requireNonNull(directorySync);
        Path parent=privateFiles.toPath().toAbsolutePath().normalize();
        require(Files.isDirectory(parent,LinkOption.NOFOLLOW_LINKS)&&parent.equals(parent.toRealPath()),
            "Diretório privado do journal inválido");
        directory=parent.resolve("elite-apt-journal-v1");
        try{Files.createDirectory(directory,DIR_MODE);}catch(FileAlreadyExistsException ignored){}
        require(Files.isDirectory(directory,LinkOption.NOFOLLOW_LINKS)&&directory.equals(directory.toRealPath()),
            "Diretório do journal inválido");
        require(Files.getPosixFilePermissions(directory,LinkOption.NOFOLLOW_LINKS).equals(DIR_MODE.value()),
            "Permissões do journal inválidas");
        current=directory.resolve("current");lock=directory.resolve("lock");
        // A newly created directory entry must also survive process/power loss.
        directorySync.sync(parent);
        directorySync.sync(directory);
    }
    private static void require(boolean yes,String message)throws IOException{if(!yes)throw new IOException(message);}
    private static boolean named(Action a){return a==Action.INSTALL||a==Action.REMOVE||a==Action.UPGRADE;}
    private static boolean version(String s){return s!=null&&s.matches("[0-9][0-9A-Za-z.+:~\\-]{0,255}");}
    private static boolean packageName(String s){return s!=null&&s.matches("[a-z0-9][a-z0-9+.-]{1,127}(:[a-z0-9][a-z0-9-]{0,31})?");}
    private static void plan(Action a,String n,String p,String c)throws IOException{
        require(a!=null&&n!=null&&p!=null&&c!=null,"Plano APT inválido");
        if(!named(a)){require(n.isEmpty()&&p.isEmpty()&&c.isEmpty(),"Plano sem pacote inválido");return;}
        require(packageName(n),"Pacote do journal inválido");
        switch(a){
            case INSTALL:require(p.isEmpty()&&version(c),"Plano de instalação inválido");break;
            case REMOVE:require(version(p)&&c.isEmpty(),"Plano de remoção inválido");break;
            case UPGRADE:require(version(p)&&version(c)&&!p.equals(c),"Plano de atualização inválido");break;
            default:throw new IOException("Ação inválida");
        }
    }
    /** Interpret the same complete native inventory used at finalization.
     * Unqualified selectors are conservative: ambiguity never counts as success.
     * An explicit :architecture is compared with the architecture field.
     */
    public static Observation observeInventory(Action action,String name,String candidate,String inventory)throws IOException{
        if(action==Action.LEGACY)return Observation.UNKNOWN;
        if(!named(action))return Observation.NOT_APPLICABLE;
        require(packageName(name)&&candidate!=null&&(action==Action.REMOVE?candidate.isEmpty():version(candidate)),
            "Pós-condição APT inválida");
        require(inventory!=null&&!inventory.isEmpty()&&inventory.length()<=1024*1024,"Inventário DPKG indisponível");
        int found=0;boolean matched=false;
        for(String line:inventory.split("\n")){
            String[] f=line.split("\t",-1);
            require(f.length==4&&packageName(f[1])&&f[2].matches("[a-z0-9][a-z0-9-]{0,31}"),"Inventário DPKG inválido");
            String base=f[1].split(":",2)[0],full=base+":"+f[2];
            require(f[1].equals(base)||f[1].equals(full),"Arquitetura DPKG divergente");
            if(!"installed".equals(f[0])){
                require("config-files".equals(f[0])||"not-installed".equals(f[0]),
                    "Inventário DPKG contém estado não final; verifique e recupere");
                continue;
            }
            require(version(f[3]),"Versão DPKG inválida");
            if(name.equals(base)||name.equals(full)){
                require(++found==1,"Identidade ambígua no inventário DPKG");
                matched=candidate.equals(f[3]);
            }
        }
        return (action==Action.REMOVE?found==0:found==1&&matched)?Observation.MATCHED:Observation.NOT_MATCHED;
    }
    /** Compare the entire persisted removal plan, not just its primary selector.
     * Historical schema 2 removals have no complete plan; do not invent one.
     */
    public static Observation observe(Entry entry,String inventory)throws IOException{
        if(entry.action!=Action.REMOVE)return observeInventory(entry.action,entry.name,entry.candidate,inventory);
        if(entry.removalPlan.isEmpty()){
            observeInventory(entry.action,entry.name,entry.candidate,inventory);
            return Observation.UNKNOWN;
        }
        boolean allAbsent=true;
        for(String target:entry.removalPlan.keySet()){
            if(observeInventory(Action.REMOVE,target,"",inventory)!=Observation.MATCHED)allAbsent=false;
        }
        return allAbsent?Observation.MATCHED:Observation.NOT_MATCHED;
    }
    private static void validateRemovalPlan(Action action,String name,String previous,Map<String,String> targets,boolean legacyAllowed)throws IOException{
        require(targets!=null&&targets.size()<=MAX_PLAN,"Plano de remoção excede limite do journal");
        if(action!=Action.REMOVE){require(targets.isEmpty(),"Plano de remoção em ação incompatível");return;}
        if(targets.isEmpty()&&legacyAllowed)return;
        require(previous.equals(targets.get(name)),"Plano de remoção não corresponde ao pacote principal");
        for(Map.Entry<String,String> target:targets.entrySet()){
            require(packageName(target.getKey())&&version(target.getValue()),"Item do plano de remoção inválido");
        }
    }
    private static byte[] sha(byte[] data)throws IOException{
        try{return MessageDigest.getInstance("SHA-256").digest(data);}
        catch(NoSuchAlgorithmException e){throw new IOException("SHA-256 indisponível",e);}
    }
    private static boolean observationAllowed(Entry e,Observation o){
        if(e.action==Action.REMOVE&&e.removalPlan.isEmpty()&&o==Observation.UNKNOWN)return true;
        return named(e.action)?o==Observation.MATCHED||o==Observation.NOT_MATCHED:
            e.action==Action.LEGACY?o==Observation.UNKNOWN:o==Observation.NOT_APPLICABLE;
    }
    private static void validate(Entry e)throws IOException{
        require(e.id!=null&&e.id.matches("[0-9a-f]{8}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{12}"),
            "Identificador do journal inválido");
        plan(e.action,e.name,e.previous,e.candidate);
        validateRemovalPlan(e.action,e.name,e.previous,e.removalPlan,true);
        require(e.started>0&&e.updated>0&&e.phase!=null&&e.observation!=null,"Estado do journal inválido");
        require(e.exitCode==null||(e.exitCode>=0&&e.exitCode<=255),"Código de saída inválido");
        require(e.recoveryAttempts>=0&&e.recoveryAttempts<=1000000&&
            (e.recoveryExitCode==null||(e.recoveryAttempts>0&&e.recoveryExitCode>=0&&e.recoveryExitCode<=255)),
            "Retorno de recuperação inválido");
        if(e.phase==Phase.RECOVERING)require(e.recoveryAttempts>0&&e.recoveryExitCode==null,"Recuperação não iniciada");
        if(e.phase==Phase.RECOVERY_VERIFYING||e.phase==Phase.RECONCILED)
            require(e.recoveryAttempts>0&&Integer.valueOf(0).equals(e.recoveryExitCode),"Recuperação sem retorno zero");
        if(e.phase==Phase.VALIDATED){
            require(e.action!=Action.LEGACY&&Integer.valueOf(0).equals(e.exitCode)&&e.auditClean&&e.dependencyCheck
                &&(named(e.action)?e.observation==Observation.MATCHED:e.observation==Observation.NOT_APPLICABLE),
                "Validação sem evidência");
        }else if(e.phase==Phase.RECONCILED){
            require(e.auditClean&&e.dependencyCheck&&observationAllowed(e,e.observation),"Reconciliação sem evidência");
        }else{
            require(!e.auditClean&&!e.dependencyCheck&&e.observation==Observation.UNKNOWN,"Evidência prematura");
            if(e.phase==Phase.VERIFYING)require(Integer.valueOf(0).equals(e.exitCode),"Verificação sem retorno zero");
            if(e.phase==Phase.PLANNED||e.phase==Phase.AUTHORIZED||e.phase==Phase.RUNNING)
                require(e.exitCode==null,"Retorno prematuro");
            if(e.action==Action.LEGACY)require(e.phase==Phase.PENDING||e.phase==Phase.RECOVERING||e.phase==Phase.RECOVERY_VERIFYING,"Estado legado inválido");
        }
    }
    private static byte[] encode(Entry e)throws IOException{
        validate(e);
        ByteArrayOutputStream payload=new ByteArrayOutputStream();
        try(DataOutputStream out=new DataOutputStream(payload)){
            out.writeInt(MAGIC);out.writeInt(SCHEMA);out.writeUTF(e.id);out.writeUTF(e.action.name());
            out.writeUTF(e.name);out.writeUTF(e.previous);out.writeUTF(e.candidate);out.writeUTF(e.phase.name());
            out.writeLong(e.started);out.writeLong(e.updated);out.writeInt(e.exitCode==null?-1:e.exitCode);
            out.writeBoolean(e.auditClean);out.writeBoolean(e.dependencyCheck);out.writeUTF(e.observation.name());
            out.writeInt(e.recoveryAttempts);out.writeInt(e.recoveryExitCode==null?-1:e.recoveryExitCode);
            out.writeInt(e.removalPlan.size());
            for(Map.Entry<String,String> target:e.removalPlan.entrySet()){out.writeUTF(target.getKey());out.writeUTF(target.getValue());}
        }
        byte[] bytes=payload.toByteArray(),digest=sha(bytes);
        require(bytes.length+digest.length<=MAX_BYTES,"Journal excede limite");
        payload.write(digest);return payload.toByteArray();
    }
    private static Entry decode(byte[] all)throws IOException{
        require(all.length>32&&all.length<=MAX_BYTES,"Registro APT inválido");
        byte[] data=Arrays.copyOf(all,all.length-32);
        require(MessageDigest.isEqual(sha(data),Arrays.copyOfRange(all,data.length,all.length)),"Integridade do journal inválida");
        try(DataInputStream in=new DataInputStream(new ByteArrayInputStream(data))){
            require(in.readInt()==MAGIC,"Registro APT inválido");
            int schema=in.readInt();
            require(schema==SCHEMA||(schema==LEGACY_SCHEMA&&all.length<=4096),"Versão do journal desconhecida");
            String id=in.readUTF();Action a=Action.valueOf(in.readUTF());
            String n=in.readUTF(),p=in.readUTF(),c=in.readUTF();Phase phase=Phase.valueOf(in.readUTF());
            long start=in.readLong(),updated=in.readLong();int code=in.readInt();
            boolean audit=in.readBoolean(),check=in.readBoolean();Observation observation=Observation.valueOf(in.readUTF());
            int attempts=in.readInt(),recovery=in.readInt();
            Map<String,String> targets=new TreeMap<>();
            if(schema==SCHEMA){
                int count=in.readInt();require(count>=0&&count<=MAX_PLAN,"Plano de remoção excede limite do journal");
                for(int i=0;i<count;i++)require(targets.put(in.readUTF(),in.readUTF())==null,"Item duplicado no plano de remoção");
            }
            Entry e=new Entry(id,a,n,p,c,phase,start,updated,code==-1?null:code,
                audit,check,observation,attempts,recovery==-1?null:recovery,targets);
            require(in.read()==-1,"Conteúdo inesperado no journal");validate(e);return e;
        }catch(IllegalArgumentException e){throw new IOException("Registro APT inválido",e);}
    }
    private static void regular(Path p)throws IOException{
        require(Files.isRegularFile(p,LinkOption.NOFOLLOW_LINKS)&&
            Files.getPosixFilePermissions(p,LinkOption.NOFOLLOW_LINKS).equals(FILE_MODE.value()),
            "Arquivo do journal inválido");
    }
    private byte[] read(Path p)throws IOException{
        regular(p);
        try(InputStream in=Files.newInputStream(p,StandardOpenOption.READ,LinkOption.NOFOLLOW_LINKS);
                ByteArrayOutputStream out=new ByteArrayOutputStream()){
            byte[] buffer=new byte[512];int n;
            while((n=in.read(buffer))!=-1){require(out.size()+n<=MAX_BYTES,"Registro APT excede limite");out.write(buffer,0,n);}
            return out.toByteArray();
        }
    }
    private Entry load()throws IOException{
        if(Files.notExists(current,LinkOption.NOFOLLOW_LINKS))return null;
        return decode(read(current));
    }
    private void syncDirectory()throws IOException{
        directorySync.sync(directory);
    }
    private void write(Path destination,byte[] data)throws IOException{
        if(!Files.notExists(destination,LinkOption.NOFOLLOW_LINKS))regular(destination);
        Path tmp=Files.createTempFile(directory,"record-",".tmp",FILE_MODE);
        try{
            try(FileOutputStream out=new FileOutputStream(tmp.toFile())){
                out.write(data);out.getFD().sync();
            }
            Files.move(tmp,destination,StandardCopyOption.ATOMIC_MOVE,StandardCopyOption.REPLACE_EXISTING);
            syncDirectory();
        }finally{Files.deleteIfExists(tmp);}
    }
    private void archive(Entry e)throws IOException{
        require(!e.unresolved(),"Operação APT ainda pendente");
        Path destination=directory.resolve(e.id+".record");
        byte[] data=encode(e);
        if(Files.notExists(destination,LinkOption.NOFOLLOW_LINKS))write(destination,data);
        else require(Arrays.equals(encode(decode(read(destination))),data),"Histórico do journal conflitante");
    }
    private interface Task<T>{T run()throws IOException;}
    private <T> T locked(Task<T> task)throws IOException{
        synchronized(PROCESS_LOCK){return lockedInProcess(task);}
    }
    private <T> T lockedInProcess(Task<T> task)throws IOException{
        try{Files.createFile(lock,FILE_MODE);}catch(FileAlreadyExistsException ignored){}
        regular(lock);
        try(FileChannel channel=FileChannel.open(lock,StandardOpenOption.WRITE,LinkOption.NOFOLLOW_LINKS);
                FileLock held=channel.tryLock()){
            require(held!=null&&held.isValid(),"Journal APT ocupado");
            syncDirectory();
            return task.run();
        }catch(java.nio.channels.OverlappingFileLockException e){throw new IOException("Journal APT ocupado",e);}
    }
    public Entry current()throws IOException{return locked(this::load);}
    private static long refreshTime(Entry entry){
        return entry!=null&&entry.action==Action.REFRESH&&entry.phase==Phase.VALIDATED?entry.updated:0;
    }
    /** Reuse the durable audit history. A repaired refresh is not a proven
     * successful index acquisition. Refuse corrupt history and bound the scan. */
    public long lastValidatedRefresh()throws IOException{
        return locked(()->{
            long latest=refreshTime(load());int count=0;
            try(DirectoryStream<Path> entries=Files.newDirectoryStream(directory,"*.record")){
                for(Path path:entries){
                    require(++count<=2048,"Histórico APT excede limite de consulta");
                    Entry entry=decode(read(path));
                    require(!entry.unresolved()&&path.getFileName().toString().equals(entry.id+".record"),"Histórico APT inválido");
                    latest=Math.max(latest,refreshTime(entry));
                }
            }
            return latest;
        });
    }
    public Entry begin(Action action,String name,String previous,String candidate)throws IOException{
        require(action!=Action.LEGACY,"Importação legada exige caminho explícito");
        if(action==Action.REMOVE){plan(action,name,previous,candidate);return beginRemoval(name,previous,Collections.singletonMap(name,previous));}
        return locked(()->beginLocked(action,name,previous,candidate,Phase.PLANNED,Collections.emptyMap()));
    }
    public Entry beginRemoval(String name,String previous,Map<String,String> targets)throws IOException{
        require(targets!=null,"Plano de remoção inválido");
        // Validate before copying to avoid accepting null keys, oversized plans or a missing primary.
        plan(Action.REMOVE,name,previous,"");
        validateRemovalPlan(Action.REMOVE,name,previous,targets,false);
        Map<String,String> snapshot=new TreeMap<>(targets);
        return locked(()->beginLocked(Action.REMOVE,name,previous,"",Phase.PLANNED,snapshot));
    }
    public Entry importLegacyPending()throws IOException{
        return locked(()->{
            Entry old=load();
            if(old!=null&&old.unresolved())return old;
            return beginLocked(Action.LEGACY,"","","",Phase.PENDING,Collections.emptyMap());
        });
    }
    private Entry beginLocked(Action action,String name,String previous,String candidate,Phase phase,Map<String,String> targets)throws IOException{
        plan(action,name,previous,candidate);validateRemovalPlan(action,name,previous,targets,false);Entry old=load();
        if(old!=null){require(!old.unresolved(),"Operação APT pendente; verifique e recupere antes de continuar");archive(old);}
        long now=System.currentTimeMillis();
        Entry next=new Entry(UUID.randomUUID().toString(),action,name,previous,candidate,phase,now,now,
            null,false,false,Observation.UNKNOWN,0,null,targets);
        write(current,encode(next));return next;
    }
    private Entry owned(String id)throws IOException{
        Entry e=load();require(e!=null&&Objects.equals(e.id,id)&&e.unresolved(),"Operação APT não corresponde ao journal");return e;
    }
    private Entry save(Entry e,Phase phase,Integer code,boolean audit,boolean check,Observation observation)throws IOException{
        return save(e,phase,code,audit,check,observation,e.recoveryAttempts,e.recoveryExitCode);
    }
    private Entry save(Entry e,Phase phase,Integer code,boolean audit,boolean check,Observation observation,int recoveryAttempts,Integer recoveryExitCode)throws IOException{
        Entry next=new Entry(e.id,e.action,e.name,e.previous,e.candidate,phase,e.started,System.currentTimeMillis(),code,audit,check,observation,recoveryAttempts,recoveryExitCode,e.removalPlan);
        write(current,encode(next));return next;
    }
    private Entry advance(String id,Phase from,Phase to)throws IOException{
        return locked(()->{
            Entry e=owned(id);require(e.phase==from,"Transição APT inválida");
            return save(e,to,e.exitCode,false,false,Observation.UNKNOWN);
        });
    }
    public Entry authorize(String id)throws IOException{return advance(id,Phase.PLANNED,Phase.AUTHORIZED);}
    public Entry running(String id)throws IOException{return advance(id,Phase.AUTHORIZED,Phase.RUNNING);}
    public Entry exited(String id,int code)throws IOException{
        return locked(()->{
            Entry e=owned(id);require(e.phase==Phase.RUNNING,"Retorno de operação APT inválido");
            return save(e,code==0?Phase.VERIFYING:Phase.PENDING,code,false,false,Observation.UNKNOWN);
        });
    }
    public Entry pending(String id)throws IOException{
        return locked(()->{
            Entry e=owned(id);return save(e,Phase.PENDING,e.exitCode,false,false,Observation.UNKNOWN);
        });
    }
    /** Only the owner which observed the native exit and postconditions may call this. */
    public Entry validated(String id,boolean audit,boolean check,Observation observed)throws IOException{
        return locked(()->{
            Entry e=owned(id);require(e.phase==Phase.VERIFYING,"Operação APT não está em verificação");
            return save(e,Phase.VALIDATED,e.exitCode,audit,check,observed);
        });
    }
    /** Explicit consent for a recovery attempt linked to the original pending ID.
     * The owner must establish that no previous process is still executing.
     */
    public Entry recovering(String id)throws IOException{
        return locked(()->{
            Entry e=owned(id);require(e.phase==Phase.PENDING,"Operação APT deve estar pendente");
            return save(e,Phase.RECOVERING,e.exitCode,false,false,Observation.UNKNOWN,e.recoveryAttempts+1,null);
        });
    }
    public Entry recoveryExited(String id,int code)throws IOException{
        return locked(()->{
            Entry e=owned(id);require(e.phase==Phase.RECOVERING,"Recuperação APT não está em execução");
            return save(e,code==0?Phase.RECOVERY_VERIFYING:Phase.PENDING,e.exitCode,false,false,Observation.UNKNOWN,e.recoveryAttempts,code);
        });
    }
    /** Explicit recovery of the same pending ID, never success of the original action.
     * The owner must first prove the process has ended and observe actual audit/check.
     */
    public Entry reconciled(String id,boolean audit,boolean check,Observation observed)throws IOException{
        return locked(()->{
            Entry e=owned(id);require(e.phase==Phase.RECOVERY_VERIFYING,"Recuperação ainda não verificada");
            return save(e,Phase.RECONCILED,e.exitCode,audit,check,observed);
        });
    }
}
