package com.terminal.elite.debian.update;

import android.content.Context;
import android.content.SharedPreferences;
import java.io.*;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/** Process-owned, serialized update discovery/download. Installation
 * advances automatically only after explicit update consent. A real, compatible manifest is required before an offer.
 * Installation requires the production identity, verified APK, Android
 * consent, quiescent sessions and a verified migration journal. */
public final class UpdateCoordinator {
    public enum Phase { IDLE, CHECKING, AVAILABLE, DOWNLOADING, VERIFIED, INSTALLING, ERROR }
    public static final class State {
        public final Phase phase;
        public final ReleaseRepository.Release release;
        public final ReleaseManifest manifest;
        public final long received,total;
        public final String message;
        private State(Phase p,ReleaseRepository.Release r,ReleaseManifest m,long received,long total,String message){
            phase=p;release=r;manifest=m;this.received=received;this.total=total;this.message=message;
        }
    }
    private final Context app;
    private final ReleaseRepository repository;
    private final SharedPreferences preferences;
    private final ExecutorService executor=Executors.newSingleThreadExecutor(r->new Thread(r,"elite-update-worker"));
    private volatile State state=new State(Phase.IDLE,null,null,0,0,"Nenhuma atualização verificada");
    private boolean busy,installRequested;
    private volatile Thread downloadThread;
    private volatile boolean cancel;
    private File verified;
    private long lastCheck;
    private boolean checkFailed;
    public UpdateCoordinator(Context context,ReleaseRepository repository){
        app=context.getApplicationContext();this.repository=repository;
        preferences=app.getSharedPreferences("elite-update-v1",Context.MODE_PRIVATE);
    }
    public State state(){return state;}
    public boolean automatic(){return preferences.getBoolean("automatic",true);}
    public boolean notifications(){return preferences.getBoolean("notifications",true);}
    public boolean preferences(boolean automatic,boolean notifications){
        return preferences.edit().putBoolean("automatic",automatic).putBoolean("notifications",notifications).commit();
    }
    public boolean offerOnOpen(State s){
        return (s.phase==Phase.AVAILABLE||s.phase==Phase.VERIFIED)&&s.manifest!=null&&
            UpdateReminder.canShow(preferences,"lastOffer",s.manifest.versionCode,System.currentTimeMillis());
    }
    public boolean offered(long version){return UpdateReminder.shown(preferences,"lastOffer",version,System.currentTimeMillis());}
    public boolean postpone(long version){
        return UpdateReminder.postpone(preferences,version,System.currentTimeMillis());
    }
    public boolean postponed(long version){
        return UpdateReminder.postponed(preferences,version,System.currentTimeMillis());
    }
    private synchronized boolean beginCheck(boolean manual,boolean opening){
        long now=android.os.SystemClock.elapsedRealtime();
        if(busy||installRequested||(state.phase==Phase.VERIFIED||state.phase==Phase.INSTALLING)||(!manual&&(!automatic()||!ReleaseManifest.PACKAGE.equals(app.getPackageName())))||(lastCheck!=0&&now-lastCheck<(manual?30000L:checkFailed?3600000L:opening?30000L:86400000L)))return false;
        lastCheck=now;busy=true;
        state=new State(Phase.CHECKING,null,null,0,0,"Consultando o canal oficial");
        return true;
    }
    public boolean check(boolean manual){
        if(!beginCheck(manual,false))return false;
        executor.execute(()->performCheck(manual));return true;
    }
    public boolean checkOnOpen(){
        if(!beginCheck(false,true))return false;
        executor.execute(()->performCheck(true));return true;
    }
    public State scheduledCheck(){
        if(beginCheck(false,false))performCheck(false);
        return state;
    }
    private void performCheck(boolean manual){
            try{
                ReleaseRepository.Snapshot snapshot=repository.check(manual);
                if(!ReleaseManifest.PACKAGE.equals(app.getPackageName())){
                    state=new State(Phase.IDLE,null,null,0,0,"Versão de avaliação; instalação oficial bloqueada");
                    return;
                }
                UpdateArtifact.requireInstalled(app);
                if(snapshot.synced<=0||snapshot.retryAfter>System.currentTimeMillis()||snapshot.status.startsWith("Não foi possível")){
                    state=new State(Phase.ERROR,null,null,0,0,snapshot.status);return;
                }
                ReleaseRepository.Release best=null;ReleaseManifest manifest=null;
                int attempted=0;
                // Bound per-check asset traffic and do not treat release tags as version codes.
                for(ReleaseRepository.Release r:snapshot.releases){
                    if(r.manifestUrl==null||r.apkUrl==null)continue;
                    if(attempted++>=5)break;
                    try{
                        ReleaseManifest m=UpdateArtifact.manifest(app,r);
                        if(manifest==null||m.versionCode>manifest.versionCode){best=r;manifest=m;}
                    }catch(IOException invalid){/* No update offer from invalid or unavailable metadata. */}
                }
                if(manifest==null)state=new State(Phase.IDLE,null,null,0,0,"Nenhuma atualização compatível verificada");
                else state=new State(Phase.AVAILABLE,best,manifest,0,manifest.size,"Nova versão compatível");
            }catch(IOException|RuntimeException e){state=new State(Phase.ERROR,null,null,0,0,"Não foi possível verificar atualizações");}
            finally{synchronized(this){checkFailed=state.phase==Phase.ERROR;busy=false;}}
    }
    public synchronized boolean download(){return download(false);}
    public synchronized boolean downloadForInstall(){
        if(!installRequested||!UpdateInstaller.allowed(app))return false;
        return download(true);
    }
    private boolean download(boolean authorized){
        State current=state;
        if(busy||current.phase!=Phase.AVAILABLE||current.manifest==null||!ReleaseManifest.PACKAGE.equals(app.getPackageName()))return false;
        busy=true;cancel=false;installRequested=authorized;
        state=new State(Phase.DOWNLOADING,current.release,current.manifest,0,current.manifest.size,"Baixando e verificando APK");
        executor.execute(()->{
            downloadThread=Thread.currentThread();
            try{
                File f=UpdateArtifact.download(app,current.release,current.manifest,(n,t)->{
                    if(cancel)throw new IOException("Download cancelado");
                    state=new State(Phase.DOWNLOADING,current.release,current.manifest,n,t,"Baixando e verificando APK");
                });
                if(cancel){if(!f.delete())throw new IOException("Não foi possível remover o arquivo temporário");throw new IOException("Download cancelado");}
                verified=f;
                state=new State(Phase.VERIFIED,current.release,current.manifest,current.manifest.size,current.manifest.size,
                    "APK verificado. Preparando instalação segura.");
            }catch(IOException|RuntimeException e){
                synchronized(this){
                    installRequested=false;
                    state=new State(Phase.AVAILABLE,current.release,current.manifest,0,current.manifest.size,cancel?"Download cancelado":"Falha no download ou na verificação");
                }
            }finally{Thread.interrupted();downloadThread=null;synchronized(this){busy=false;}}
        });
        return true;
    }
    public synchronized boolean installRequested(){return installRequested;}
    public synchronized boolean readyToAdvance(){return !busy&&installRequested&&(state.phase==Phase.AVAILABLE||state.phase==Phase.VERIFIED);}
    public synchronized boolean requestInstall(){
        if(busy||!UpdateInstaller.available(app)||!((state.phase==Phase.AVAILABLE&&state.manifest!=null)||(state.phase==Phase.VERIFIED&&verified!=null)))return false;
        installRequested=true;return true;
    }
    public synchronized void cancelInstallRequest(){installRequested=false;}
    public synchronized void cancelInstallRequest(String reason){
        installRequested=false;
        State current=state;
        if(current.phase==Phase.VERIFIED||current.phase==Phase.AVAILABLE)
            state=new State(current.phase,current.release,current.manifest,current.received,current.total,reason);
    }
    public synchronized boolean readyForConfirmation(){return !busy&&state.phase==Phase.INSTALLING;}
    public synchronized boolean install(com.terminal.elite.debian.test.DebianTestApplication owner){
        if(!UpdateInstaller.available(app))return false;
        State current=state;
        if(busy||!installRequested||current.phase!=Phase.VERIFIED||verified==null||!ReleaseManifest.PACKAGE.equals(app.getPackageName())||!UpdateInstaller.allowed(app))return false;
        busy=true;installRequested=false;
        state=new State(Phase.INSTALLING,current.release,current.manifest,current.total,current.total,"Preparando backup e instalador Android");
        executor.execute(()->{
            try{
                UpdateArtifact.verifyOfficial(app,verified,current.manifest);
                owner.quiesceForUpdate();
                UpdateInstaller.submit(app,verified,current.manifest,current.release.notes);
                state=new State(Phase.INSTALLING,current.release,current.manifest,current.total,current.total,"Aguardando confirmação no Android");
            }catch(IOException|RuntimeException e){
                boolean safe=false;
                try{
                    org.json.JSONObject tx=UpdateMigration.read(app);
                    safe=tx==null||"failed".equals(tx.optString("phase"))||"complete".equals(tx.optString("phase"));
                }catch(IOException|RuntimeException ignored){}
                if(safe)owner.releaseUpdateFreeze();
                state=new State(safe?Phase.VERIFIED:Phase.INSTALLING,current.release,current.manifest,current.total,current.total,
                    safe?"Instalação não iniciada; ambiente preservado":"Transação pendente; ambiente bloqueado para proteção dos dados");
            }finally{synchronized(this){busy=false;}}
        });return true;
    }
    public synchronized boolean cancelInstall(){
        if(busy||state.phase!=Phase.INSTALLING)return false;
        try{UpdateInstaller.cancel(app);return true;}catch(IOException|RuntimeException e){return false;}
    }
    public synchronized void observeInstall(com.terminal.elite.debian.test.DebianTestApplication owner){
        if(busy||state.phase!=Phase.INSTALLING)return;
        try{
            if(UpdateInstaller.failed(app)){
                State current=state;owner.releaseUpdateFreeze();
                state=new State(Phase.VERIFIED,current.release,current.manifest,current.total,current.total,
                    UpdateInstaller.result()==null?"Instalação interrompida":UpdateInstaller.result());
            }
        }catch(IOException ignored){/* Keep session closed on ambiguous transaction state. */}
    }
    public synchronized void cancelDownload(){if(state.phase==Phase.DOWNLOADING){installRequested=false;cancel=true;Thread t=downloadThread;if(t!=null)t.interrupt();}}
    public synchronized boolean discard(){
        if(busy||state.phase!=Phase.VERIFIED||verified==null)return false;
        if(!verified.delete())return false;
        verified=null;installRequested=false;state=new State(Phase.IDLE,null,null,0,0,"Download descartado");return true;
    }
}
