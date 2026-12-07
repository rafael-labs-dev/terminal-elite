package com.terminal.elite.debian.update;

import android.app.PendingIntent;
import android.content.*;
import android.content.pm.PackageInstaller;
import android.os.Build;
import android.net.Uri;
import java.io.*;
import org.json.*;

/** Only accepts the pinned production APK and never requests a silent install. */
public final class UpdateInstaller {
    private UpdateInstaller(){}
    // Eligibility is independent of the user's Android consent. Never expose
    // installation to another package or a non-production signing identity.
    // Distribution of this candidate still requires end-to-end acceptance.
    public static boolean available(Context c){
        try{
            if(!ReleaseManifest.PACKAGE.equals(c.getPackageName())||Build.VERSION.SDK_INT<29
                ||!java.util.Arrays.asList(Build.SUPPORTED_ABIS).contains("arm64-v8a"))return false;
            UpdateArtifact.requireInstalled(c);
            android.content.pm.PackageInfo info=c.getPackageManager().getPackageInfo(c.getPackageName(),
                android.content.pm.PackageManager.GET_PERMISSIONS);
            return info.requestedPermissions!=null&&java.util.Arrays.asList(info.requestedPermissions)
                .contains(android.Manifest.permission.REQUEST_INSTALL_PACKAGES);
        }catch(IOException|android.content.pm.PackageManager.NameNotFoundException|RuntimeException e){return false;}
    }
    private static volatile Intent confirmation;
    private static volatile String result;
    static final String ACTION="com.terminal.elite.UPDATE_RESULT";
    public static boolean allowed(Context c){return c.getPackageManager().canRequestPackageInstalls();}
    public static Intent permissionIntent(Context c){
        return new Intent(android.provider.Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES,Uri.fromParts("package",c.getPackageName(),null));
    }
    static void submit(Context c,File apk,ReleaseManifest manifest,String notes)throws IOException{
        UpdateMigration.require(available(c),"Instalador indisponível para esta identidade ou dispositivo");
        UpdateArtifact.verifyOfficial(c,apk,manifest);
        UpdateMigration.require(allowed(c),"Autorize a instalação no Android");
        long source=UpdateArtifact.requireInstalled(c).getLongVersionCode();
        JSONObject tx=UpdateMigration.begin(c,source,manifest.versionCode,manifest.versionName,notes);
        PackageInstaller installer=c.getPackageManager().getPackageInstaller();
        int id=-1;boolean submitted=false;result=null;confirmation=null;
        try{
            PackageInstaller.SessionParams params=new PackageInstaller.SessionParams(PackageInstaller.SessionParams.MODE_FULL_INSTALL);
            params.setAppPackageName(ReleaseManifest.PACKAGE);params.setSize(manifest.size);
            if(Build.VERSION.SDK_INT>=31)params.setRequireUserAction(PackageInstaller.SessionParams.USER_ACTION_REQUIRED);
            id=installer.createSession(params);
            UpdateMigration.phase(c,tx,"submitted",id);
            Intent callback=new Intent(c,UpdateInstallReceiver.class).setAction(ACTION)
                .setData(Uri.parse("elite-update://result/"+tx.optString("token")));
            int flags=PendingIntent.FLAG_UPDATE_CURRENT|(Build.VERSION.SDK_INT>=31?PendingIntent.FLAG_MUTABLE:0);
            PendingIntent receiver=PendingIntent.getBroadcast(c,id,callback,flags);
            try(PackageInstaller.Session session=installer.openSession(id);
                InputStream in=new FileInputStream(apk)){
                try(OutputStream out=session.openWrite("base.apk",0,manifest.size)){
                    UpdateArtifact.copyVerified(in,out,manifest.size,manifest.sha256,(n,t)->{});session.fsync(out);
                }
                UpdateMigration.verify(c,tx);
                session.commit(receiver.getIntentSender());submitted=true;
            }
        }finally{
            if(!submitted){
                if(id>=0)abandonOwned(c,id);
                UpdateMigration.phase(c,tx,"failed",id);
            }
        }
    }
    static synchronized void receive(Context c,Intent i){
        try{
            JSONObject tx=UpdateMigration.read(c);
            if(tx==null||!ACTION.equals(i.getAction())||!ReleaseManifest.PACKAGE.equals(c.getPackageName())
                ||!Uri.parse("elite-update://result/"+tx.optString("token")).equals(i.getData())
                ||tx.optInt("session",-1)<0||i.getIntExtra(PackageInstaller.EXTRA_SESSION_ID,-2)!=tx.optInt("session"))return;
            String phase=tx.optString("phase");
            if(!"submitted".equals(phase)&&!"pending_user".equals(phase))return;
            int status=i.getIntExtra(PackageInstaller.EXTRA_STATUS,PackageInstaller.STATUS_FAILURE);
            if(status==PackageInstaller.STATUS_PENDING_USER_ACTION){
                @SuppressWarnings("deprecation") Intent nativeUi=i.getParcelableExtra(Intent.EXTRA_INTENT);
                if(nativeUi==null){abandonOwned(c,tx.optInt("session"));UpdateMigration.phase(c,tx,"failed",tx.optInt("session"));result="Confirmação Android indisponível";return;}
                UpdateMigration.phase(c,tx,"pending_user",tx.optInt("session"));confirmation=nativeUi;
            }else if(status==PackageInstaller.STATUS_SUCCESS){
                UpdateMigration.phase(c,tx,"installed",tx.optInt("session"));result="APK instalado; validação do ambiente pendente";
            }else{
                UpdateMigration.phase(c,tx,"failed",tx.optInt("session"));result="Instalação cancelada ou recusada pelo Android (código "+status+")";
            }
        }catch(IOException|RuntimeException ignored){result="Não foi possível registrar o resultado da instalação";}
    }
    private static void abandonOwned(Context c,int id)throws IOException{
        PackageInstaller installer=c.getPackageManager().getPackageInstaller();
        PackageInstaller.SessionInfo info=installer.getSessionInfo(id);
        if(info==null)return;
        UpdateMigration.require(ReleaseManifest.PACKAGE.equals(info.getAppPackageName()),"Sessão de instalação incompatível");
        UpdateMigration.require(c.getPackageName().equals(info.getInstallerPackageName()),"Instalador incompatível");
        try{installer.abandonSession(id);}
        catch(RuntimeException e){throw new IOException("Não foi possível confirmar o cancelamento da instalação",e);}
    }
    static synchronized void cancel(Context c)throws IOException{
        UpdateMigration.require(ReleaseManifest.PACKAGE.equals(c.getPackageName()),"Identidade incompatível");
        JSONObject tx=UpdateMigration.read(c);
        UpdateMigration.require(tx!=null&&("submitted".equals(tx.optString("phase"))||"pending_user".equals(tx.optString("phase"))),"Não há instalação cancelável");
        int id=tx.optInt("session",-1);
        UpdateMigration.require(id>=0,"Sessão inválida");
        abandonOwned(c,id);
        UpdateMigration.phase(c,tx,"failed",id);confirmation=null;result="Instalação cancelada";
    }
    public static synchronized Intent takeConfirmation(){Intent i=confirmation;confirmation=null;return i;}
    static String result(){return result;}
    static boolean failed(Context c)throws IOException{
        JSONObject tx=UpdateMigration.read(c);return tx!=null&&"failed".equals(tx.optString("phase"));
    }
    /** Process replacement or interruption. Only the verified target can be
     * validated. If the source is still installed, abandon our own pending
     * session; never touch unrelated installers or user data. */
    public static JSONObject recover(Context c)throws IOException{
        if(!ReleaseManifest.PACKAGE.equals(c.getPackageName()))return null;
        JSONObject tx=UpdateMigration.read(c);if(tx==null||"complete".equals(tx.optString("phase"))||"failed".equals(tx.optString("phase")))return null;
        long version=UpdateArtifact.requireInstalled(c).getLongVersionCode();
        if(version==tx.optLong("source")){
            int id=tx.optInt("session",-1);
            if(id>=0)abandonOwned(c,id);
            UpdateMigration.phase(c,tx,"failed",id);return null;
        }
        return UpdateMigration.installed(c,version);
    }
    public static void complete(Context c,JSONObject tx)throws IOException{
        if(tx!=null)UpdateMigration.phase(c,tx,"complete",tx.optInt("session"));
    }
    public static String whatsNew(Context c)throws IOException{
        if(!ReleaseManifest.PACKAGE.equals(c.getPackageName()))return null;
        JSONObject tx=UpdateMigration.read(c);
        if(tx==null||!"complete".equals(tx.optString("phase")))return null;
        long version=UpdateArtifact.requireInstalled(c).getLongVersionCode();
        if(version!=tx.optLong("target")||c.getSharedPreferences("elite-update-v1",0).getLong("lastNews",0)>=version)return null;
        if(!c.getSharedPreferences("elite-update-v1",0).edit().putLong("lastNews",version).commit())return null;
        return "Terminal Elite "+tx.optString("name")+"\n\n"+tx.optString("notes");
    }
}
