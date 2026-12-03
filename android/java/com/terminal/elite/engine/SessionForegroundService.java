package com.terminal.elite.engine;

import android.app.Notification;
import android.app.Service;
import android.content.Intent;
import android.content.pm.ServiceInfo;
import android.os.Build;
import android.os.Handler;
import android.os.IBinder;
import android.os.Looper;

/** Same-process lifetime support for user-started terminal sessions.
 * An Activity must start the service while visible. It never creates sessions, restarts a killed process or owns a View.
 * Energy management and explicit user actions belong to the product subclass. */
public abstract class SessionForegroundService extends Service {
    private static final int NOTIFICATION_ID=501;
    private final Handler main=new Handler(Looper.getMainLooper());
    private int startId, previousCount=-1;
    private boolean foreground;
    private long previousRevision=Long.MIN_VALUE;
    protected abstract SessionRegistry sessions();
    protected abstract Notification notification(int active);
    protected void foregroundChanged(boolean running) {}
    protected void handleAction(Intent intent) {}
    protected long notificationRevision(int active){return active;}
    private final Runnable refresh=new Runnable() {
        @Override public void run() {
            int active=sessions().activeWorkers();
            if(active==0) {
                if(stopSelfResult(startId)) leaveForeground();
                return;
            }
            if(active!=previousCount||notificationRevision(active)!=previousRevision) promote(active);
            main.postDelayed(this,1000);
        }
    };
    private void promote(int count) {
        // Capture revision before rendering. A session may transition to RUNNING
        // while building the notification; the next tick must still see that change.
        long revision=notificationRevision(count);
        Notification value=notification(count);
        if(Build.VERSION.SDK_INT>=34)
            startForeground(NOTIFICATION_ID,value,ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE);
        else startForeground(NOTIFICATION_ID,value);
        previousCount=count;previousRevision=revision;
        if(!foreground) { foreground=true;foregroundChanged(true); }
    }
    private void leaveForeground() {
        if(foreground) {
            stopForeground(STOP_FOREGROUND_REMOVE);
            foreground=false;foregroundChanged(false);
        }
    }
    @Override public final int onStartCommand(Intent intent,int flags,int id) {
        startId=id;
        main.removeCallbacks(refresh);
        // Even an empty start must satisfy Android's foreground-start contract.
        if(!foreground)promote(sessions().activeWorkers());
        handleAction(intent);
        refresh.run();
        return START_NOT_STICKY;
    }
    @Override public final IBinder onBind(Intent intent) { return null; }
    @Override public void onDestroy() {
        main.removeCallbacks(refresh);
        leaveForeground();
        super.onDestroy();
    }
}
