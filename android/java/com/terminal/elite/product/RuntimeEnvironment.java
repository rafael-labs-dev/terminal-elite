package com.terminal.elite.product;

import android.content.Context;
import android.system.ErrnoException;
import android.system.Os;
import android.system.OsConstants;
import android.system.StructStat;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileDescriptor;
import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;

/** Application-owned runtime layout. Executables remain in Android's installed
 * code directory; mutable data is never treated as trusted executable code.
 * Creation is non-destructive and fails on unexpected filesystem objects. */
public final class RuntimeEnvironment {
    private static final byte[] PROFILE=(
        "# Terminal Elite — perfil inicial; personalize este arquivo.\n"+
        "umask 077\n"+
        "PS1='╭─ Terminal Elite ◆ ${PWD##*/}/\n╰─ ⟫ '\n"
    ).getBytes(StandardCharsets.UTF_8);
    private final File root,home,prefix,tmp,profile,terminfo,shell,commands;
    private final boolean lineEdit;
    private RuntimeEnvironment(File root,File home,File prefix,File tmp,File profile,File terminfo,File shell,File commands,boolean lineEdit){
        this.root=root;this.home=home;this.prefix=prefix;this.tmp=tmp;
        this.profile=profile;this.terminfo=terminfo;this.shell=shell;this.commands=commands;this.lineEdit=lineEdit;
    }
    private static StructStat stat(File f)throws IOException{
        try{return Os.lstat(f.getPath());}
        catch(ErrnoException e){if(e.errno==OsConstants.ENOENT)return null;throw new IOException("Cannot inspect runtime path",e);}
    }
    private static File directory(File parent,String name)throws IOException{
        File f=new File(parent,name);StructStat st=stat(f);
        if(st==null){if(!f.mkdir()&&stat(f)==null)throw new IOException("Cannot create runtime directory");st=stat(f);}
        if(st==null||!OsConstants.S_ISDIR(st.st_mode)||!f.getCanonicalFile().equals(f.getAbsoluteFile()))
            throw new IOException("Unexpected runtime directory");
        return f;
    }
    private static byte[] digest(InputStream in)throws IOException{
        try{
            MessageDigest md=MessageDigest.getInstance("SHA-256");
            byte[] buf=new byte[8192];int n;
            while((n=in.read(buf))!=-1)md.update(buf,0,n);
            return md.digest();
        }catch(NoSuchAlgorithmException impossible){throw new AssertionError(impossible);}
    }
    private static String hex(byte[] bytes){
        StringBuilder out=new StringBuilder(bytes.length*2);
        for(byte b:bytes){out.append(Character.forDigit((b>>>4)&15,16));out.append(Character.forDigit(b&15,16));}
        return out.toString();
    }
    private static byte[] readSmall(InputStream in,int limit)throws IOException{
        java.io.ByteArrayOutputStream out=new java.io.ByteArrayOutputStream();
        byte[] buf=new byte[4096];int n;
        while((n=in.read(buf))!=-1){if(out.size()+n>limit)throw new IOException("Runtime asset too large");out.write(buf,0,n);}
        return out.toByteArray();
    }
    /** Exclusive creation avoids hard links (denied by Android SELinux)
     * and never truncates or overwrites an existing user file. A failed write
     * leaves a detectable partial managed asset; do not replace it silently. */
    private static void install(File destination,byte[] bytes,boolean editable)throws IOException{
        StructStat old=stat(destination);
        if(old==null){
            FileDescriptor fd=null;
            try{
                fd=Os.open(destination.getPath(),OsConstants.O_WRONLY|OsConstants.O_CREAT|
                    OsConstants.O_EXCL|OsConstants.O_NOFOLLOW|OsConstants.O_CLOEXEC,0600);
                int offset=0;
                while(offset<bytes.length){
                    int n=Os.write(fd,bytes,offset,bytes.length-offset);
                    if(n<=0)throw new IOException("Runtime asset write stalled");
                    offset+=n;
                }
                Os.fsync(fd);
            }catch(ErrnoException error){
                if(error.errno!=OsConstants.EEXIST)throw new IOException("Cannot create runtime asset",error);
            }finally{
                if(fd!=null)try{Os.close(fd);}catch(ErrnoException error){throw new IOException("Cannot close runtime asset",error);}
            }
            old=stat(destination);
        }
        if(old==null||!OsConstants.S_ISREG(old.st_mode)||!destination.getCanonicalFile().equals(destination.getAbsoluteFile()))
            throw new IOException("Unexpected runtime file");
        if(!editable){
            try(FileInputStream in=new FileInputStream(destination)){
                if(!java.util.Arrays.equals(bytes,readSmall(in,bytes.length)))throw new IOException("Runtime asset mismatch; no overwrite");
            }
        }
    }
    /**
     * A managed asset generation is usable only after its complete bytes
     * verify. An interrupted or damaged generation is retained, never
     * truncated or overwritten. Try a bounded, distinct generation instead.
     * The user-editable profile is deliberately not part of this policy.
     */
    private static File prepareTerminfo(File share,byte[] bytes)throws IOException{
        File generations=directory(share,"terminfo-generations");
        String identity=hex(digest(new java.io.ByteArrayInputStream(bytes)));
        IOException last=null;
        for(int attempt=0;attempt<16;attempt++){
            String name=identity+(attempt==0?"":"-"+attempt);
            File candidate=new File(generations,name);
            try{
                File base=directory(generations,name);
                File t=directory(base,"t");
                install(new File(t,"terminal-elite"),bytes,false);
                return base;
            }catch(IOException conflict){
                // An unexpected symlink, partial asset or altered content is
                // not trusted. Keep every existing byte for diagnosis.
                last=conflict;
                if(stat(candidate)==null)throw conflict;
            }
        }
        throw new IOException("No valid managed terminfo generation; all prior data preserved",last);
    }
    /** Previous versions could leave a strict prefix of the template after a crash.
     * Preserve it in place and select a verified default until the user edits it. */
    private static File prepareProfile(File home, File etc)throws IOException{
        File profile=new File(home,".elite-shellrc");
        install(profile,PROFILE,true);
        byte[] previous=new byte[PROFILE.length];
        int length=0;
        FileDescriptor input=null;
        try{
            input=Os.open(profile.getPath(),OsConstants.O_RDONLY|OsConstants.O_NOFOLLOW|OsConstants.O_CLOEXEC|OsConstants.O_NONBLOCK,0);
            if(!OsConstants.S_ISREG(Os.fstat(input).st_mode))throw new IOException("Unexpected editable profile");
            while(length<previous.length){
                int count=Os.read(input,previous,length,previous.length-length);
                if(count<=0)break;
                length+=count;
            }
        }catch(ErrnoException error){throw new IOException("Cannot read editable profile",error);}
        finally{if(input!=null)try{Os.close(input);}catch(ErrnoException error){throw new IOException("Cannot close editable profile",error);}}
        if(length==PROFILE.length)return profile;
        for(int i=0;i<length;i++)if(previous[i]!=PROFILE[i])return profile;

        File recovery=directory(etc,"profile-recovery");
        String name="default-"+hex(digest(new java.io.ByteArrayInputStream(PROFILE)));
        IOException last=null;
        for(int attempt=0;attempt<16;attempt++){
            File fallback=new File(recovery,name+(attempt==0?"":"-"+attempt));
            try{
                install(fallback,PROFILE,false);
                return fallback;
            }catch(IOException conflict){
                last=conflict;
                if(stat(fallback)==null)throw conflict;
            }
        }
        throw new IOException("No verified default profile; editable profile preserved",last);
    }
    /** A symlink resolves to the read-only, installed executable. Never
     * replace a user-created file or accept a link to writable code. */
    private static void installAlias(File path,File target)throws IOException{
        try{
            if(stat(path)==null){
                try{Os.symlink(target.getPath(),path.getPath());}
                catch(ErrnoException error){if(error.errno!=OsConstants.EEXIST)throw error;}
            }
            StructStat st=stat(path);
            if(st==null||!OsConstants.S_ISLNK(st.st_mode)||!Os.readlink(path.getPath()).equals(target.getPath()))
                throw new IOException("Unexpected managed command alias");
        }catch(ErrnoException error){throw new IOException("Cannot publish command alias",error);}
    }
    public static synchronized RuntimeEnvironment prepare(Context context)throws IOException{
        File files=context.getFilesDir().getCanonicalFile();
        // A versioned root is intentionally separate from the existing 1033 HOME.
        File root=directory(files,"elite-runtime-v1");
        File home=directory(root,"home");
        File prefix=directory(root,"usr");
        directory(prefix,"bin");
        File share=directory(prefix,"share");
        // Keep the previous terminfo directory, if present, untouched.
        File tmp=directory(root,"tmp");
        File var=directory(root,"var");
        directory(var,"lib");directory(var,"cache");
        File etc=directory(root,"etc");
        File shell=new File(context.getApplicationInfo().nativeLibraryDir,"libelite_dash.so");
        StructStat executable=stat(shell);
        if(executable==null||!OsConstants.S_ISREG(executable.st_mode)||!shell.canExecute())
            throw new IOException("Packaged Dash executable unavailable");
        String expected;
        try(InputStream in=context.getAssets().open("runtime/dash.sha256")){
            expected=new String(readSmall(in,128),StandardCharsets.US_ASCII).trim();
        }
        try(InputStream in=new FileInputStream(shell)){
            if(!expected.matches("[a-f0-9]{64}")||!expected.equals(hex(digest(in))))
                throw new IOException("Packaged Dash hash mismatch");
        }
        // New Android installs have new nativeLibraryDir paths. Version the
        // alias directory by installed executable path; never rewrite old links.
        String installId=hex(digest(new java.io.ByteArrayInputStream(
            shell.getPath().getBytes(StandardCharsets.UTF_8))));
        File commands=directory(directory(root,"commands"),installId);
        installAlias(new File(commands,"dash"),shell);
        installAlias(new File(commands,"sh"),shell);
        File profile=prepareProfile(home,etc);
        File terminfo;
        try(InputStream in=context.getAssets().open("runtime/terminfo/terminal-elite")){
            terminfo=prepareTerminfo(share,readSmall(in,65536));
        }
        String mode;
        try(InputStream in=context.getAssets().open("runtime/line-edit")){
            mode=new String(readSmall(in,16),StandardCharsets.US_ASCII).trim();
        }
        if(!mode.equals("yes")&&!mode.equals("no"))throw new IOException("Invalid line editing asset");
        return new RuntimeEnvironment(root,home,prefix,tmp,profile,terminfo,shell,commands,mode.equals("yes"));
    }
    public File root(){return root;}
    public File home(){return home;}
    public File shell(){return shell;}
    public boolean lineEditing(){return lineEdit;}
    public String[] interactiveArguments(){
        return lineEdit?new String[]{"dash","-i","-o","emacs"}:new String[]{"dash","-i"};
    }
    public synchronized String[] withGit(String[] environment, File git, File https,
            InputStream certificateBundle) throws IOException {
        byte[] certificates = readSmall(certificateBundle, 524288);
        String generation = hex(digest(new java.io.ByteArrayInputStream(
            (git.getPath() + "\\n" + https.getPath() + "\\n" +
                hex(digest(new java.io.ByteArrayInputStream(certificates))))
                .getBytes(StandardCharsets.UTF_8))));
        File directory = directory(directory(root, "git-generations"), generation);
        File bin = directory(directory, "bin");
        installAlias(new File(bin, "git"), git);
        installAlias(new File(bin, "git-remote-https"), https);
        File bundle = new File(directory, "ca.pem");
        install(bundle, certificates, false);
        File templates = directory(directory, "templates");
        java.util.List<String> result = new java.util.ArrayList<>();
        for (String entry : environment) {
            result.add(entry.startsWith("PATH=") ? "PATH=" + bin.getPath() + ":" + entry.substring(5) : entry);
        }
        // The minimal Android runtime may not have less. User Git settings can override PAGER.
        result.add("PAGER=cat");
        result.add("GIT_EXEC_PATH=" + bin.getPath());
        result.add("GIT_SSL_CAINFO=" + bundle.getPath());
        result.add("GIT_TEMPLATE_DIR=" + templates.getPath());
        return result.toArray(new String[0]);
    }

    public synchronized String[] withNode(String[] environment, File node, File npm,
            File npmCli) throws IOException {
        String generation = hex(digest(new java.io.ByteArrayInputStream(
            (node.getPath() + "\n" + npm.getPath()).getBytes(StandardCharsets.UTF_8))));
        File bin = directory(directory(root, "node-commands"), generation);
        installAlias(new File(bin, "node"), node);
        installAlias(new File(bin, "npm"), npm);
        java.util.List<String> result = new java.util.ArrayList<>();
        for (String entry : environment) {
            result.add(entry.startsWith("PATH=") ? "PATH=" + bin.getPath() + ":" + entry.substring(5) : entry);
        }
        result.add("ELITE_NODE_EXECUTABLE=" + node.getPath());
        result.add("ELITE_NPM_CLI=" + npmCli.getPath());
        result.add("npm_config_script_shell=" + shell.getPath());
        return result.toArray(new String[0]);
    }

    public synchronized String[] withPackageClient(Context context, String[] environment,
            String endpoint) throws IOException {
        File client = new File(context.getApplicationInfo().nativeLibraryDir, "libelite_pkg.so");
        StructStat st = stat(client);
        if (st == null || !OsConstants.S_ISREG(st.st_mode) || !client.canExecute())
            throw new IOException("Package client unavailable");
        String expected;
        try (InputStream in = context.getAssets().open("runtime/pkg.sha256")) {
            expected = new String(readSmall(in, 128), StandardCharsets.US_ASCII).trim();
        }
        try (InputStream in = new FileInputStream(client)) {
            if (!expected.matches("[a-f0-9]{64}") || !expected.equals(hex(digest(in))))
                throw new IOException("Package client hash mismatch");
        }
        installAlias(new File(commands, "elite-pkg"), client);
        String[] result = java.util.Arrays.copyOf(environment, environment.length + 1);
        result[environment.length] = "ELITE_PKG_SOCKET=" + endpoint;
        return result;
    }

    public String[] environment(File cwd)throws IOException{
        return environment(cwd, null);
    }
    public synchronized String[] environment(File cwd, File verifiedTree)throws IOException{
        String path=commands.getPath()+":"+new File(prefix,"bin").getPath()+":/system/bin";
        if(verifiedTree!=null){
            String toolId=hex(digest(new java.io.ByteArrayInputStream(
                verifiedTree.getPath().getBytes(StandardCharsets.UTF_8))));
            File toolCommands=directory(directory(root,"tool-commands"),toolId);
            installAlias(new File(toolCommands,"tree"),verifiedTree);
            path=toolCommands.getPath()+":"+path;
        }
        File canonical=cwd.getCanonicalFile();
        if(!canonical.isDirectory()||!canonical.canExecute())throw new IOException("Working directory unavailable");
        return new String[]{"HOME="+home.getPath(),"SHELL="+shell.getPath(),"ELITE_PREFIX="+prefix.getPath(),
            "TMPDIR="+tmp.getPath(),"TERM=terminal-elite","TERMINFO="+terminfo.getPath(),
            "ENV="+profile.getPath(),"LANG=C.UTF-8","PATH="+path,
            "PWD="+canonical.getPath()};
    }
}
