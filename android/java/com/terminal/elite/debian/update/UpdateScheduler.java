package com.terminal.elite.debian.update;
import android.content.Context;
import androidx.work.*;
import java.util.concurrent.TimeUnit;

/** Official AndroidX WorkManager; one periodic job with network/battery
 * constraints. The OS chooses the actual execution time. */
public final class UpdateScheduler {
    static final String NAME="elite-update-periodic-v1";
    private UpdateScheduler(){}
    static Constraints constraints(){return new Constraints.Builder().setRequiredNetworkType(NetworkType.CONNECTED).setRequiresBatteryNotLow(true).build();}
    static PeriodicWorkRequest request(){
        return new PeriodicWorkRequest.Builder(UpdateWorker.class,24,TimeUnit.HOURS)
            .setConstraints(constraints()).setBackoffCriteria(BackoffPolicy.EXPONENTIAL,1,TimeUnit.HOURS)
            .addTag(NAME).build();
    }
    public static void sync(Context c,boolean automatic){
        if(!ReleaseManifest.PACKAGE.equals(c.getPackageName()))return;
        WorkManager manager=WorkManager.getInstance(c);
        if(automatic)manager.enqueueUniquePeriodicWork(NAME,ExistingPeriodicWorkPolicy.KEEP,request());
        else manager.cancelUniqueWork(NAME);
    }
}
