package com.terminal.elite.debian.test;

import android.app.*;
import android.content.Intent;
import android.os.PowerManager;
import android.widget.RemoteViews;
import com.terminal.elite.engine.SessionForegroundService;
import com.terminal.elite.engine.SessionRegistry;
import com.terminal.elite.engine.SessionController;

public final class DebianTestService extends SessionForegroundService {
    public static final String ACTION_CONFIRM_END="com.terminal.elite.debian.test.CONFIRM_END";
    private static final String ACTION_WAKE="com.terminal.elite.debian.test.ACQUIRE_WAKE";
    private static final String ACTION_RELEASE="com.terminal.elite.debian.test.RELEASE_WAKE";
    private static final String TOKEN_EXTRA="elite_notification_token";
    private static final String TOKEN=java.util.UUID.randomUUID().toString();
    private static final long WAKE_LIMIT_MS=30L*60*1000;
    static boolean authenticEnd(Intent i){
        return i!=null&&ACTION_CONFIRM_END.equals(i.getAction())&&TOKEN.equals(i.getStringExtra(TOKEN_EXTRA));
    }
    private static final String CHANNEL="elite_sessions";
    private PowerManager.WakeLock wake;
    @Override protected SessionRegistry sessions(){return ((DebianTestApplication)getApplication()).sessions();}
    private int res(String type,String name){
        int id=getResources().getIdentifier(name,type,getPackageName());
        if(id==0)throw new IllegalStateException("Missing "+name);return id;
    }
    private int running(){
        int count=0;for(SessionRegistry.Entry e:sessions().entries())
            if(e.controller().state()==SessionController.State.RUNNING)count++;
        return count;
    }
    private boolean awake(){return wake!=null&&wake.isHeld();}
    @Override protected long notificationRevision(int active){
        int running=running();
        if(running==0)releaseWake();
        return running*2L+(awake()?1:0);
    }
    @Override protected void handleAction(Intent intent){
        if(intent==null||!TOKEN.equals(intent.getStringExtra(TOKEN_EXTRA)))return;
        if(ACTION_RELEASE.equals(intent.getAction())){releaseWake();return;}
        if(!ACTION_WAKE.equals(intent.getAction())||awake()||running()==0)return;
        PowerManager pm=getSystemService(PowerManager.class);
        if(pm==null)return;
        wake=acquireTimedWake(pm,"TerminalElite:sessions",WAKE_LIMIT_MS);
    }
    static PowerManager.WakeLock acquireTimedWake(PowerManager pm,String tag,long duration){
        if(duration<=0||duration>WAKE_LIMIT_MS)throw new IllegalArgumentException("Invalid wake duration");
        PowerManager.WakeLock lock=pm.newWakeLock(PowerManager.PARTIAL_WAKE_LOCK,tag);
        lock.setReferenceCounted(false);lock.acquire(duration);return lock;
    }
    private void releaseWake(){if(awake())wake.release();wake=null;}
    @Override protected void foregroundChanged(boolean running){if(!running){releaseWake();((DebianTestApplication)getApplication()).stopRemote();}}
    @Override public void onDestroy(){releaseWake();super.onDestroy();}
    private PendingIntent activity(int code,String action){
        Intent i=new Intent(this,DebianTestActivity.class).setAction(action).putExtra(TOKEN_EXTRA,TOKEN)
            .addFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP|Intent.FLAG_ACTIVITY_SINGLE_TOP);
        return PendingIntent.getActivity(this,code,i,PendingIntent.FLAG_IMMUTABLE|PendingIntent.FLAG_UPDATE_CURRENT);
    }
    @Override protected Notification notification(int active){
        NotificationManager manager=getSystemService(NotificationManager.class);
        NotificationChannel channel=new NotificationChannel(CHANNEL,"Sessões do Terminal Elite",NotificationManager.IMPORTANCE_LOW);
        channel.setDescription("Sessões de terminal em execução");channel.setShowBadge(false);manager.createNotificationChannel(channel);
        int n=running();
        String count=n==1?"1 sessão ativa":n+" sessões ativas";
        String state=n>0?"Ambiente Debian pronto para uso":active>0?"Preparando ou encerrando sessões":"Nenhuma sessão em execução";
        PendingIntent open=activity(501,Intent.ACTION_MAIN),end=activity(502,ACTION_CONFIRM_END);
        PendingIntent power=PendingIntent.getService(this,awake()?504:503,new Intent(this,DebianTestService.class).setAction(awake()?ACTION_RELEASE:ACTION_WAKE).putExtra(TOKEN_EXTRA,TOKEN),PendingIntent.FLAG_IMMUTABLE|PendingIntent.FLAG_UPDATE_CURRENT);
        RemoteViews compact=new RemoteViews(getPackageName(),res("layout","elite_notification_compact"));
        compact.setTextViewText(res("id","elite_notification_status"),count+(awake()?" · CPU ativa":""));
        RemoteViews expanded=new RemoteViews(getPackageName(),res("layout","elite_notification_expanded"));
        expanded.setTextViewText(res("id","elite_notification_status"),count);
        expanded.setTextViewText(res("id","elite_notification_environment"),state+(awake()?" · CPU ativa por até 30 min":""));
        return new Notification.Builder(this,CHANNEL).setSmallIcon(res("drawable","ic_elite_notification"))
            .setContentTitle("Terminal Elite em execução").setContentText(count+" · "+state)
            .setStyle(new Notification.DecoratedCustomViewStyle())
            .setCustomContentView(compact).setCustomBigContentView(expanded)
            .setColor(0xff58b8ff).setCategory(Notification.CATEGORY_SERVICE)
            .setVisibility(Notification.VISIBILITY_PRIVATE).setShowWhen(false)
            .setOngoing(true).setOnlyAlertOnce(true).setContentIntent(open)
            .addAction(new Notification.Action.Builder(android.graphics.drawable.Icon.createWithResource(this,res("drawable","ic_elite_folder")),"Abrir",open).build())
            .addAction(new Notification.Action.Builder(android.graphics.drawable.Icon.createWithResource(this,res("drawable","ic_elite_shield")),awake()?"Liberar dispositivo":"Manter dispositivo ativo",power).build())
            .addAction(new Notification.Action.Builder(android.graphics.drawable.Icon.createWithResource(this,res("drawable","ic_elite_exit")),"Encerrar",end).build()).build();
    }
}
