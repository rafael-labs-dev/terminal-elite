package com.terminal.elite.debian;

import android.content.Context;
import android.os.Build;
import android.os.Environment;
import android.system.Os;
import com.terminal.elite.product.DirectoryPicker;
import com.terminal.elite.product.StorageLocations;
import java.io.*;
import java.nio.channels.FileLock;
import java.nio.charset.StandardCharsets;
import java.nio.file.*;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.*;
import java.util.concurrent.TimeUnit;

/** Provision a hash-pinned, pre-audited rootfs once. Existing environments
 * are never automatically replaced, including damaged or incomplete ones. */
public final class DebianEnvironment {
    public static final String ROOTFS_SHA = "f4174763674745d5aa978ea067da5da0c9d9bf0d9e780f3a5d12d6379f99de0a";
    private static final byte[] READY_V1 = ("debian-arm64-v1\n"+ROOTFS_SHA+"\n").getBytes(StandardCharsets.US_ASCII);
    private static final byte[] READY = ("debian-arm64-v1\n"+ROOTFS_SHA+"\n"+DebianSecurityBootstrap.ID+"\n").getBytes(StandardCharsets.US_ASCII);
    private final File base, root, work, proot, loader, libs, tmp;
    private DebianEnvironment(File base, File root, File work, File proot, File loader, File libs, File tmp) {
        this.base=base;this.root=root;this.work=work;this.proot=proot;this.loader=loader;this.libs=libs;this.tmp=tmp;
    }
    private static void require(boolean yes,String msg)throws IOException {if(!yes)throw new IOException(msg);}
    private static File directory(File parent,String name)throws IOException {
        File f=new File(parent,name);
        if(!f.exists()&&!f.mkdir())throw new IOException("Cannot create "+name);
        require(f.isDirectory()&&f.getCanonicalFile().equals(f.getAbsoluteFile()),"Invalid directory: "+name);
        return f;
    }
    private static void validate(File generation)throws IOException {
        require(generation.isDirectory()&&generation.getCanonicalFile().equals(generation.getAbsoluteFile()),"Invalid generation");
        Path mark=generation.toPath().resolve("ready");
        require(Files.isRegularFile(mark,LinkOption.NOFOLLOW_LINKS)&&(Files.size(mark)==READY.length||Files.size(mark)==READY_V1.length),"O ambiente existente precisa de recuperação; não foi substituído");
        byte[] marker=Files.readAllBytes(mark);
        require(Arrays.equals(marker,READY)||Arrays.equals(marker,READY_V1),"O ambiente existente precisa de recuperação; não foi substituído");
        File root=new File(generation,"rootfs");
        require(root.isDirectory()&&root.getCanonicalFile().equals(root.getAbsoluteFile()),"Invalid rootfs");
        for(String name:new String[]{"usr/bin/bash","usr/bin/apt","usr/bin/dpkg","etc/debian_version","var/lib/dpkg/status"}) {
            File f=new File(root,name);
            require(f.isFile()&&f.getCanonicalPath().startsWith(root.getPath()+"/"),"Missing essential file: "+name);
        }
    }
    public static void requireExistingForUpdate(Context c)throws IOException{
        File base=new File(c.getFilesDir().getCanonicalFile(),"elite-debian-v1");
        require(base.isDirectory()&&base.getCanonicalFile().equals(base.getAbsoluteFile()),"Ambiente existente indisponível");
        validate(new File(base,"active"));
    }
    public void verifyUpdateHealth(Context c)throws IOException{
        requireExistingForUpdate(c);
        DebianAccount account=new DebianAccount(c,this);
        account.current();
        require("arm64".equals(account.root(20,"/usr/bin/dpkg","--print-architecture").trim()),"Arquitetura Debian incompatível");
        require(account.root(30,"/usr/bin/dpkg","--audit").trim().isEmpty(),"DPKG requer recuperação");
        account.root(30,"/usr/bin/apt-get","check");
    }
    /** Hold the same advisory lock files used by APT/DPKG before closing any PTY. */
    public static final class PackageUpdateGuard implements AutoCloseable {
        private final List<java.nio.channels.FileChannel> channels=new ArrayList<>();
        private final List<FileLock> locks=new ArrayList<>();
        private PackageUpdateGuard(){}
        public void requireHeld()throws IOException{
            require(locks.size()==4,"Proteção APT/DPKG incompleta");
            for(FileLock lock:locks)require(lock.isValid(),"Proteção APT/DPKG perdida");
        }
        @Override public void close()throws IOException{
            IOException failure=null;
            for(int i=channels.size()-1;i>=0;i--)try{channels.get(i).close();}catch(IOException e){if(failure==null)failure=e;else failure.addSuppressed(e);}
            if(failure!=null)throw failure;
        }
    }
    public PackageUpdateGuard guardPackageTransactions()throws IOException{
        PackageUpdateGuard guard=new PackageUpdateGuard();
        try{
            for(String name:new String[]{"var/lib/dpkg/lock-frontend","var/lib/dpkg/lock","var/lib/apt/lists/lock","var/cache/apt/archives/lock"}){
                File file=new File(root,name);
                require(file.getCanonicalFile().equals(file.getAbsoluteFile())&&file.getParentFile().isDirectory(),"Caminho de lock APT inválido");
                java.nio.channels.FileChannel channel=java.nio.channels.FileChannel.open(file.toPath(),StandardOpenOption.WRITE,StandardOpenOption.CREATE,LinkOption.NOFOLLOW_LINKS);
                guard.channels.add(channel);
                require(Files.isRegularFile(file.toPath(),LinkOption.NOFOLLOW_LINKS),"Lock APT inválido");
                FileLock lock=channel.tryLock();
                require(lock!=null,"Operação APT/DPKG em execução; aguarde sua conclusão");
                guard.locks.add(lock);
            }
            guard.requireHeld();return guard;
        }catch(IOException|RuntimeException e){
            try{guard.close();}catch(IOException close){e.addSuppressed(close);}
            throw new IOException("Não foi possível reservar os locks APT/DPKG sem interromper operações críticas",e);
        }
    }
    public interface Progress {void update(int completed,String detail);}
    private static final Progress SILENT=(completed,detail)->{};
    public static boolean needsPreparation(Context c){
        return !Files.exists(new File(c.getFilesDir(),"elite-debian-v1/active").toPath(),LinkOption.NOFOLLOW_LINKS);
    }
    private static void provision(Context c,File base,File generation,File work,File p,File l,File libs,File tmp,Progress progress)throws IOException {
        DebianProvisionJournal journal=new DebianProvisionJournal(base);
        try {
            milestone(journal,progress,0,"Verificando espaço e infraestrutura Android");
            requireSpace(base.getUsableSpace());
            milestone(journal,progress,1,"Verificando integridade do ambiente Debian");
            File stage=Files.createTempDirectory(base.toPath(),"staging-").toFile();
            File root=directory(stage,"rootfs");
            File archive=new File(stage,"rootfs.tar.gz");
            MessageDigest digest=MessageDigest.getInstance("SHA-256");
            long size=0;
            try(InputStream in=c.getAssets().open("rootfs.tar.gz");FileOutputStream out=new FileOutputStream(archive)){
                byte[] buf=new byte[65536];int n;
                while((n=in.read(buf))!=-1){size+=n;require(size<=40L*1024*1024,"Rootfs size limit");digest.update(buf,0,n);out.write(buf,0,n);}
                out.getFD().sync();
            }
            StringBuilder hash=new StringBuilder();
            for(byte b:digest.digest())hash.append(String.format(Locale.ROOT,"%02x",b&255));
            requireArchiveHash(hash.toString());
            milestone(journal,progress,2,"Extraindo os pacotes essenciais do Debian");
            ProcessBuilder pb=new ProcessBuilder("/system/bin/toybox","tar","-xzof",archive.getPath(),"-C",root.getPath());
            pb.environment().clear();pb.environment().put("PATH","/system/bin");
            pb.redirectErrorStream(true).redirectOutput(new File(stage,"extract.log"));
            Process process=pb.start();process.getOutputStream().close();
            try {
                if(!process.waitFor(90,TimeUnit.SECONDS)){process.destroyForcibly();throw new IOException("Tempo limite de extração excedido");}
                require(process.exitValue()==0,"Falha na extração; preparação incompleta preservada");
            }catch(InterruptedException e){process.destroyForcibly();Thread.currentThread().interrupt();throw new IOException(e);}
            milestone(journal,progress,3,"Configurando e verificando os componentes essenciais");
            require(archive.delete(),"Archive cleanup failed");
            // Only new staging generations receive the authenticated offline updates.
            DebianEnvironment staged=new DebianEnvironment(base,root,work,p,l,libs,tmp);
            milestone(journal,progress,3,"Aplicando correções essenciais de segurança");
            DebianSecurityBootstrap.apply(c,staged);
            staged.verifyEssential(c,new File(stage,"verify.log"));
            try(FileOutputStream out=new FileOutputStream(new File(stage,"ready"))){out.write(READY);out.getFD().sync();}
            validate(stage);
            milestone(journal,progress,4,"Finalizando a preparação do ambiente");
            require(!Files.exists(generation.toPath(),LinkOption.NOFOLLOW_LINKS),"Generation appeared during provisioning");
            Files.move(stage.toPath(),generation.toPath(),StandardCopyOption.ATOMIC_MOVE);
            milestone(journal,progress,5,"Ambiente Debian pronto para uso");
        }catch(NoSuchAlgorithmException|IOException|RuntimeException e){
            try{journal.failed();}catch(IOException ignored){e.addSuppressed(ignored);}
            if(e instanceof IOException)throw (IOException)e;
            if(e instanceof RuntimeException)throw (RuntimeException)e;
            throw new IOException(e);
        }
        // Failed staging is deliberately retained for diagnosis; never recursively
        // delete an unverified directory or follow guest symlinks during recovery.
    }
    static void requireSpace(long available)throws IOException{
        require(available>256L*1024*1024,"Espaço privado insuficiente: libere pelo menos 256 MiB para a preparação.");
    }
    static void requireArchiveHash(String actual)throws IOException{
        require(ROOTFS_SHA.equals(actual),"Falha de integridade do ambiente Debian");
    }
    private static void milestone(DebianProvisionJournal journal,Progress progress,int done,String detail)throws IOException{
        journal.record(done,done==5?"ready":"running",detail);
        progress.update(done,detail);
    }
    public static boolean interruptedPreparation(Context c){
        return needsPreparation(c)&&Files.exists(new File(c.getFilesDir(),"elite-debian-v1/provision-state.json").toPath(),LinkOption.NOFOLLOW_LINKS);
    }
    public static boolean needsLegacyConsent(Context c){
        return needsPreparation(c)&&DebianLegacyBackup.exists(c.getFilesDir());
    }
    /** Explicit migration preparation, only after the caller has quiesced
     * the old runtime and obtained the user's consent. No activation/import. */
    public static synchronized File backupLegacy(Context c)throws IOException {
        File files=c.getFilesDir().getCanonicalFile();
        File base=directory(files,"elite-debian-v1");
        File lock=new File(base,"provision.lock");
        require(!Files.isSymbolicLink(lock.toPath()),"Invalid lock");
        try(RandomAccessFile handle=new RandomAccessFile(lock,"rw");FileLock guard=handle.getChannel().lock()){
            require(guard.isValid(),"Lock unavailable");
            require(!Files.exists(new File(base,"active").toPath(),LinkOption.NOFOLLOW_LINKS),
                "Migração exige ambiente novo ainda não ativado");
            return DebianLegacyBackup.create(files,base);
        }
    }
    public static DebianEnvironment prepare(Context c)throws IOException{return prepare(c,SILENT);}
    public static synchronized DebianEnvironment prepare(Context c,Progress progress)throws IOException {
        require(Arrays.asList(Build.SUPPORTED_ABIS).contains("arm64-v8a"),"ARM64 required");
        File base=directory(c.getFilesDir().getCanonicalFile(),"elite-debian-v1");
        File gen=new File(base,"active");File lock=new File(base,"provision.lock");
        require(!Files.isSymbolicLink(lock.toPath()),"Invalid lock");
        File work=Files.createTempDirectory(c.getCacheDir().getCanonicalFile().toPath(),"debian-run-").toFile();
        File libs=directory(work,"libs"),tmp=directory(work,"tmp");
        File nd=new File(c.getApplicationInfo().nativeLibraryDir);
        File p=new File(nd,"libprobe_proot.so"),l=new File(nd,"libprobe_loader.so"),t=new File(nd,"libtalloc.so");
        require(p.canExecute()&&l.canExecute()&&t.isFile(),"Missing Android compatibility components");
        try{
            Os.chmod(tmp.getPath(),0700);
            Os.symlink(t.getPath(),new File(libs,"libtalloc.so.2").getPath());
        }
        catch(android.system.ErrnoException e){throw new IOException(e);}
        try(RandomAccessFile handle=new RandomAccessFile(lock,"rw");FileLock guard=handle.getChannel().lock()){
            require(guard.isValid(),"Lock unavailable");
            if(!Files.exists(gen.toPath(),LinkOption.NOFOLLOW_LINKS)){
                DebianLegacyBackup.requireVerified(c.getFilesDir().getCanonicalFile(),base);
                provision(c,base,gen,work,p,l,libs,tmp,progress);
            }
            validate(gen);
        }
        return new DebianEnvironment(base,new File(gen,"rootfs"),work,p,l,libs,tmp);
    }
    private void verifyEssential(Context c,File log)throws IOException {
        Launch launch=interactive(c,home());
        ArrayList<String> args=new ArrayList<>(Arrays.asList(launch.argv));
        args.subList(args.size()-4,args.size()).clear();
        Collections.addAll(args,"/bin/sh","-c","test \"$(cat /etc/debian_version)\" = 13.8 && test \"$(dpkg --print-architecture)\" = arm64 && apt --version && dpkg --audit && apt-get check");
        ProcessBuilder pb=new ProcessBuilder(args).directory(work).redirectErrorStream(true).redirectOutput(log);
        pb.environment().clear();
        for(String entry:environment()){int split=entry.indexOf('=');pb.environment().put(entry.substring(0,split),entry.substring(split+1));}
        Process process=pb.start();process.getOutputStream().close();
        try{
            if(!process.waitFor(30,TimeUnit.SECONDS)){process.destroyForcibly();throw new IOException("Validação dos componentes excedeu o limite");}
            require(process.exitValue()==0,"Falha na validação do shell e APT");
        }catch(InterruptedException e){process.destroyForcibly();Thread.currentThread().interrupt();throw new IOException(e);}
    }
    public File base(){return base;}
    public File root(){return root;}
    public File home(){return new File(root,"root");}
    public File work(){return work;}
    public String executable(){return proot.getPath();}
    public String[] environment(){
        return new String[]{"PATH=/system/bin","HOME="+work.getPath(),"TMPDIR="+tmp.getPath(),
            "PROOT_TMP_DIR="+tmp.getPath(),"PROOT_LOADER="+loader.getPath(),
            "LD_LIBRARY_PATH="+libs.getPath()+":"+proot.getParent(),"TERM=xterm-256color"};
    }
    /** A session's initial guest directory and argument vector are derived
     * from one validated host selection. No shell interpolation or automatic shared-root bind. */
    public static final class Launch {
        public final String cwd;
        public final String[] argv;
        private Launch(String cwd,String[] argv){this.cwd=cwd;this.argv=argv;}
    }
    public Launch interactive(Context context,File requested)throws IOException {
        return interactive(context,requested,null);
    }
    public File sessionHome(DebianAccount.Profile profile){
        return profile!=null&&profile.defaultUser?new File(root,profile.guestHome().substring(1)):home();
    }
    public Launch interactive(Context context,File requested,DebianAccount.Profile profile)throws IOException {
        boolean personal=profile!=null&&profile.defaultUser;
        String login=personal?profile.name:"root",guestHome=personal?profile.guestHome():"/root";
        String identity=personal?profile.uid+":"+profile.gid:"0:0";
        File h=sessionHome(profile).getAbsoluteFile();
        require(h.isDirectory()&&h.getCanonicalFile().equals(h),"Invalid Debian home");
        boolean startAtRoot=requested==null&&profile!=null&&!profile.home;
        if(requested==null)requested=h;
        File dir=requested.getCanonicalFile();
        // Refuse symbolic aliases, including paths that resolve back inside the root.
        require(dir.equals(requested.getAbsoluteFile()),"Symbolic or noncanonical selection");
        String cwd;
        String bind=null;
        if(dir.equals(h)||dir.getPath().startsWith(h.getPath()+"/")){
            dir=DirectoryPicker.requireDirectory(h,dir);
            cwd=startAtRoot?"/":guestHome+dir.getPath().substring(h.getPath().length());
        }else{
            File external=StorageLocations.appExternal(context);
            File mount=directory(root,"mnt");
            if(external!=null&&(dir.equals(external)||dir.getPath().startsWith(external.getPath()+"/"))){
                dir=DirectoryPicker.requireDirectory(external,dir);
                require(!external.getPath().contains(":"),"Unsupported bind source");
                File destination=directory(mount,"elite-external");
                require(destination.list()!=null&&destination.list().length==0,"External bind destination not empty");
                bind=external.getPath()+":/mnt/elite-external";
                cwd="/mnt/elite-external"+dir.getPath().substring(external.getPath().length());
            }else{
                require(StorageLocations.sharedGranted(context),"Shared storage permission not granted");
                @SuppressWarnings("deprecation")
                File shared=Environment.getExternalStorageDirectory().getCanonicalFile();
                dir=DirectoryPicker.requireDirectory(shared,dir);
                require(!dir.equals(shared),"Choose a subdirectory, not the entire shared root");
                String relative=dir.getPath().substring(shared.getPath().length()+1);
                require(!relative.equalsIgnoreCase("Android")&&!relative.toLowerCase(Locale.ROOT).startsWith("android/"),"Android private directories excluded");
                require(!dir.getPath().contains(":")&&!dir.getPath().endsWith("!"),"Unsupported bind source");
                File destination=directory(mount,"elite-shared");
                require(destination.list()!=null&&destination.list().length==0,"Shared bind destination not empty");
                require(StorageLocations.sharedGranted(context),"Shared storage permission revoked");
                bind=dir.getPath()+":/mnt/elite-shared";
                cwd="/mnt/elite-shared";
            }
        }
        ArrayList<String> args=new ArrayList<>(Arrays.asList(executable(),"--link2symlink","-i",identity,"-r",root.getPath(),"-w",cwd,
            "-b","/dev/null:/dev/null","-b","/dev/urandom:/dev/urandom","-b","/dev/zero:/dev/zero",
            "-b","/dev/random:/dev/random","-b","/dev/tty:/dev/tty","-b","/dev/pts:/dev/pts","-b","/dev/ptmx:/dev/ptmx"));
        DebianKernelAccess.appendProc(root,args);
        if(bind!=null){args.add("-b");args.add(bind);}
        Collections.addAll(args,"/usr/bin/env","-i","PATH=/usr/sbin:/usr/bin:/sbin:/bin","HOME="+guestHome,"USER="+login,"LOGNAME="+login,
            "TMPDIR=/tmp","LANG=C.UTF-8","TERM=xterm-256color","COLORTERM=truecolor",
            // Readline excludes ANSI spans from cursor-width calculation.
            // PWD is expanded at each prompt; control characters are displayed safely.
            "PS1=\\[\\e[96m\\]╭─ \\[\\e[1;97m\\]Terminal Elite \\[\\e[96m\\]◆ \\[\\e[94m\\]${PWD//[[:cntrl:]]/?}\\[\\e[0m\\]\\n\\[\\e[96m\\]╰─ ⟫\\[\\e[0m\\] ",
            // Load the guest user startup once, then restore the approved Elite prompt.
            // Preserve user aliases/hooks and use native Debian colors as a fallback.
            // No modifications to user startup files or installed rootfs.
            "PROMPT_COMMAND=__elite_saved_ps1=$PS1; unset PROMPT_COMMAND; if [ -r \"$HOME/.bashrc\" ]; then . \"$HOME/.bashrc\"; fi; PS1=$__elite_saved_ps1; unset __elite_saved_ps1; if [ -x /usr/bin/dircolors ] && [ -z \"${LS_COLORS:-}\" ]; then eval \"$(/usr/bin/dircolors -b)\"; fi; if ! alias ls >/dev/null 2>&1; then alias ls='ls --color=auto'; fi",
            "/bin/bash","--noprofile","--norc","-i");
        return new Launch(cwd,args.toArray(new String[0]));
    }
}
