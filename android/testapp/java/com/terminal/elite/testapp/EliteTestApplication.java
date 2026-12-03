package com.terminal.elite.testapp;

import android.app.Application;
import android.content.Intent;
import android.os.Build;
import java.io.File;
import java.io.IOException;
import com.terminal.elite.engine.SessionRegistry;
import com.terminal.elite.product.StorageLocations;
import com.terminal.elite.product.RuntimeEnvironment;
import java.util.HashMap;
import java.util.Map;

/** Process-local owner; Activity instances are only consumers. */
public final class EliteTestApplication extends Application {
    private final SessionRegistry sessions = new SessionRegistry();
    private long nextName = 1;
    private final Map<Long,String> initialPaths=new HashMap<>();

    private boolean initialized;
    private RuntimeEnvironment runtime;
    private com.terminal.elite.packages.PackageQuerySocket packageSocket;
    private volatile boolean foreground;
    private volatile String serviceFailure;

    /** Called only by a visible Activity; no implicit shell on process/service start. */
    public void initializeFromActivity() {
        if(!initialized) { newSession(); initialized=true; }
    }
    public void ensureForegroundFromActivity() {
        if(sessions.activeWorkers()==0) return;
        try {
            Intent intent=new Intent(this,EliteTestSessionService.class);
            if(Build.VERSION.SDK_INT>=26) startForegroundService(intent);
            else startService(intent);
            serviceFailure=null;
        } catch(IllegalStateException | SecurityException failure) {
            serviceFailure="Serviço em primeiro plano indisponível";
        }
    }
    void serviceRunning(boolean value) {
        foreground=value;
        if (!value && sessions.activeWorkers() == 0) closePackageSocket();
    }
    synchronized void closePackageSocket() {
        if (packageSocket != null) { packageSocket.close(); packageSocket = null; }
    }
    synchronized String packageEndpoint() throws IOException {
        if (packageSocket == null || packageSocket.isClosed())
            packageSocket = new com.terminal.elite.packages.PackageQuerySocket(this,
                tokens -> EliteToolTestActivity.query(this, tokens));
        return packageSocket.endpoint();
    }
    public boolean foregroundRunning() { return foreground; }
    public String serviceFailure() { return serviceFailure; }

    public SessionRegistry sessions() { return sessions; }

    public SessionRegistry.Entry newSession() { return newSession(null,false); }
    public void initializeProductFromActivity() {
        if(!initialized) { newSession(null,true); initialized=true; }
    }
    public SessionRegistry.Entry newProductSession(String name) { return newSession(name,true); }
    public RuntimeEnvironment productRuntime(){
        if(runtime==null){
            try{runtime=RuntimeEnvironment.prepare(this);}
            catch(IOException failure){throw new IllegalStateException("Independent runtime unavailable",failure);}
        }
        return runtime;
    }
    public File productHome(){return productRuntime().home();}
    public SessionRegistry.Entry newProductSessionInDirectory(File directory)throws IOException {
        return newSession(null,true,StorageLocations.resolve(this,productHome(),directory));
    }
    public String initialDirectory(SessionRegistry.Entry entry){
        return initialPaths.getOrDefault(entry.id(),"~");
    }
    private SessionRegistry.Entry newSession(String name,boolean product) {
        return newSession(name,product,null);
    }
    private SessionRegistry.Entry newSession(String name,boolean product,File chosen) {
        String home=getFilesDir().getAbsolutePath();
        String tmp=getCacheDir().getAbsolutePath();
        String[] env;
        String executable="/system/bin/sh";
        String[] args={"sh","-i"};
        if(product){
            RuntimeEnvironment r=productRuntime();
            home=r.home().getPath();
            executable=r.shell().getPath();
            args=r.interactiveArguments();
            File tree=null;
            if(EliteToolTestActivity.available(this)&&!EliteToolTestActivity.hasGitCatalog(this)
                    &&!EliteToolTestActivity.hasNodeCatalog(this)){
                try{tree=EliteToolTestActivity.installedTree(this);}
                catch(IOException | java.security.GeneralSecurityException unavailable){
                    android.util.Log.i("EliteTools","Tree is unavailable for the new session");
                }
            }
            try{env=r.environment(chosen==null?r.home():chosen,tree);}
            catch(IOException error){throw new IllegalStateException("Working directory unavailable",error);}
            if (Build.VERSION.SDK_INT >= 29) {
                try { env = r.withPackageClient(this, env, packageEndpoint()); }
                catch (IOException unavailable) {
                    android.util.Log.w("EliteTools", "Package IPC unavailable", unavailable);
                }
            }
            if(EliteToolTestActivity.hasGitCatalog(this)){
                try(java.io.InputStream ca=getAssets().open("tool-test/git-ca.pem")){
                    File git=EliteToolTestActivity.installedExecutable(this,"libelite_git.so");
                    File https=EliteToolTestActivity.installedExecutable(this,"libelite_git_remote_https.so");
                    env=r.withGit(env,git,https,ca);
                }catch(IOException | java.security.GeneralSecurityException unavailable){
                    android.util.Log.i("EliteTools","Git is unavailable for the new session");
                }
            }
            if(EliteToolTestActivity.hasNodeCatalog(this)){
                try{
                    env=EliteNodeTool.environment(this,r,env);
                }catch(IOException | java.security.GeneralSecurityException unavailable){
                    android.util.Log.i("EliteTools","Node.js and npm are unavailable for the new session",unavailable);
                }
            }
        }else{
            env=new String[]{"PATH=/system/bin:/system/xbin","TERM=xterm","HOME="+home,
                "TMPDIR="+tmp,"LANG=C.UTF-8","PS1=\033[36mTerminal Elite · teste\033[0m\n$ "};
        }
        String cwd=chosen==null?home:chosen.getAbsolutePath();
        SessionRegistry.Entry entry=sessions.create(name==null?"Sessão "+nextName:name,
            executable,args,env,cwd,24,80);
        initialPaths.keySet().removeIf(id->sessions.get(id)==null);
        initialPaths.put(entry.id(),cwd.equals(home)?"~":cwd.startsWith(home+File.separator)?"~"+cwd.substring(home.length()):cwd);
        nextName++;
        return entry;
    }
}
