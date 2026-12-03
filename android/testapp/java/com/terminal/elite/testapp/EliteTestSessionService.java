package com.terminal.elite.testapp;

import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.content.Intent;
import android.os.Build;
import com.terminal.elite.engine.SessionForegroundService;
import com.terminal.elite.engine.SessionRegistry;

/** Minimal experimental notification; final visual work belongs to stage 12. */
public final class EliteTestSessionService extends SessionForegroundService {
    private static final String CHANNEL="elite_test_sessions";
    private EliteTestApplication owner() { return (EliteTestApplication)getApplication(); }
    @Override protected SessionRegistry sessions() { return owner().sessions(); }
    @Override protected void foregroundChanged(boolean running) { owner().serviceRunning(running); }
    @SuppressWarnings("deprecation")
    @Override protected Notification notification(int active) {
        NotificationManager manager=getSystemService(NotificationManager.class);
        if(Build.VERSION.SDK_INT>=26) {
            NotificationChannel channel=new NotificationChannel(CHANNEL,"Sessões de teste",NotificationManager.IMPORTANCE_LOW);
            manager.createNotificationChannel(channel);
        }
        Intent open=new Intent(this,EliteTestActivity.class)
            .addFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP|Intent.FLAG_ACTIVITY_SINGLE_TOP);
        PendingIntent tap=PendingIntent.getActivity(this,0,open,PendingIntent.FLAG_IMMUTABLE|PendingIntent.FLAG_UPDATE_CURRENT);
        Notification.Builder b=Build.VERSION.SDK_INT>=26?new Notification.Builder(this,CHANNEL):new Notification.Builder(this);
        return b.setSmallIcon(android.R.drawable.ic_menu_manage)
            .setContentTitle("Terminal Elite — teste")
            .setContentText(active+" sessão(ões) em execução")
            .setPriority(Notification.PRIORITY_LOW).setOngoing(true).setOnlyAlertOnce(true)
            .setVisibility(Notification.VISIBILITY_PRIVATE).setContentIntent(tap).build();
    }
}
