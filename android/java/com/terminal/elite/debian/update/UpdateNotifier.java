package com.terminal.elite.debian.update;

import android.app.*;
import android.content.*;
import android.os.Build;

/** The separate channel never installs an APK or starts an external URL. */
public final class UpdateNotifier {
    public static final String CHANNEL="elite_updates";
    public static final String OPEN="com.terminal.elite.OPEN_UPDATES";
    private static final int ID=714;
    private UpdateNotifier(){}
    public static boolean post(Context c,Class<? extends Activity> activity,UpdateCoordinator.State state){
        if(!ReleaseManifest.PACKAGE.equals(c.getPackageName())||state.phase!=UpdateCoordinator.Phase.AVAILABLE||state.manifest==null)return false;
        return notifyVersion(c,activity,state.manifest.versionCode,state.manifest.versionName);
    }
    static synchronized boolean notifyVersion(Context c,Class<? extends Activity> activity,long code,String name){
        SharedPreferences prefs=c.getSharedPreferences("elite-update-v1",Context.MODE_PRIVATE);
        if(!prefs.getBoolean("notifications",true)||
            !UpdateReminder.canShow(prefs,"lastNotified",code,System.currentTimeMillis()))return false;
        NotificationManager nm=c.getSystemService(NotificationManager.class);
        if(nm==null||!nm.areNotificationsEnabled())return false;
        if(Build.VERSION.SDK_INT>=33&&c.checkSelfPermission(android.Manifest.permission.POST_NOTIFICATIONS)!=android.content.pm.PackageManager.PERMISSION_GRANTED)return false;
        NotificationChannel channel=new NotificationChannel(CHANNEL,"Atualizações do Terminal Elite",NotificationManager.IMPORTANCE_DEFAULT);
        channel.setDescription("Avisos de novas versões verificadas");nm.createNotificationChannel(channel);
        if(nm.getNotificationChannel(CHANNEL).getImportance()==NotificationManager.IMPORTANCE_NONE)return false;
        int icon=c.getResources().getIdentifier("ic_elite_notification","drawable",c.getPackageName());
        if(icon==0)return false;
        Intent open=new Intent(c,activity).setAction(OPEN).addFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP|Intent.FLAG_ACTIVITY_SINGLE_TOP);
        PendingIntent pi=PendingIntent.getActivity(c,ID,open,PendingIntent.FLAG_UPDATE_CURRENT|PendingIntent.FLAG_IMMUTABLE);
        Notification n=new Notification.Builder(c,CHANNEL).setSmallIcon(icon).setContentTitle("Atualização do Terminal Elite")
            .setContentText("Nova versão "+name+" disponível.").setContentIntent(pi)
            .setAutoCancel(true).setOnlyAlertOnce(true).setVisibility(Notification.VISIBILITY_PRIVATE).build();
        try{nm.notify(ID,n);return UpdateReminder.shown(prefs,"lastNotified",code,System.currentTimeMillis());}
        catch(SecurityException denied){return false;}
    }
    public static synchronized void clear(Context c){NotificationManager nm=c.getSystemService(NotificationManager.class);if(nm!=null)nm.cancel(ID);}
}
