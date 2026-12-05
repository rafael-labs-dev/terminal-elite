package com.terminal.elite.debian.update;

import android.app.*;
import android.content.*;
import android.os.Bundle;
import androidx.work.*;
import java.io.IOException;
import java.util.List;
import java.util.concurrent.TimeUnit;

public final class UpdateSchedulerInstrumentation extends Instrumentation {
    private static final String TEST="elite-audit-scheduler";
    @Override public void onCreate(Bundle b){super.onCreate(b);start();}
    public static final class ProbeWorker extends Worker {
        public ProbeWorker(Context c,WorkerParameters p){super(c,p);}
        @Override public Result doWork(){
            if(!"com.terminal.elite.debian.audit".equals(getApplicationContext().getPackageName()))return Result.failure();
            return getApplicationContext().getSharedPreferences(TEST,0).edit().putBoolean("ran",true).commit()?Result.success():Result.failure();
        }
    }
    private static void check(boolean ok,String msg)throws IOException{if(!ok)throw new IOException(msg);}
    @Override public void onStart(){
        Bundle out=new Bundle();int result=Activity.RESULT_CANCELED;WorkManager wm=null;
        try{
            Context c=getTargetContext();
            check("com.terminal.elite.debian.audit".equals(c.getPackageName()),"Audit only");
            wm=WorkManager.getInstance(c);
            wm.cancelUniqueWork(TEST).getResult().get(15,TimeUnit.SECONDS);
            wm.cancelUniqueWork(UpdateScheduler.NAME).getResult().get(15,TimeUnit.SECONDS);
            wm.enqueueUniquePeriodicWork(UpdateScheduler.NAME,ExistingPeriodicWorkPolicy.KEEP,UpdateScheduler.request()).getResult().get(15,TimeUnit.SECONDS);
            wm.enqueueUniquePeriodicWork(UpdateScheduler.NAME,ExistingPeriodicWorkPolicy.KEEP,UpdateScheduler.request()).getResult().get(15,TimeUnit.SECONDS);
            List<WorkInfo> jobs=wm.getWorkInfosForUniqueWork(UpdateScheduler.NAME).get(15,TimeUnit.SECONDS);
            long active=jobs.stream().filter(j->!j.getState().isFinished()).count();
            check(active==1,"Duplicate periodic job");
            WorkInfo periodic=jobs.stream().filter(j->!j.getState().isFinished()).findFirst().get();
            check(periodic.getConstraints().getRequiredNetworkType()==NetworkType.CONNECTED&&periodic.getConstraints().requiresBatteryNotLow(),"Constraints changed");
            check(periodic.getPeriodicityInfo()!=null&&periodic.getPeriodicityInfo().getRepeatIntervalMillis()==86400000L,"Interval changed");
            out.putString("periodic","ELITE_WORKMANAGER_REAL_UNIQUE_PERIODIC_AND_CONSTRAINTS_OK");
            c.getSharedPreferences(TEST,0).edit().clear().commit();
            SharedPreferences reminder=c.getSharedPreferences(TEST,0);
            long now=1700000000000L,version=1421;
            for(String channel:new String[]{"lastOffer","lastNotified"})
                check(UpdateReminder.shown(reminder,channel,version,now),"Initial update notification");
            check(UpdateReminder.postpone(reminder,version,now),"Update snooze not persisted");
            for(String channel:new String[]{"lastOffer","lastNotified"}){
                check(!UpdateReminder.canShow(reminder,channel,version,now+UpdateReminder.DELAY_MS-1),"Reminder shown before deadline");
                check(UpdateReminder.canShow(reminder,channel,version+1,now+1000),"A newer update was silenced");
                check(UpdateReminder.shown(reminder,channel,version,now+UpdateReminder.DELAY_MS),"Reminder unavailable after deadline");
                check(!UpdateReminder.canShow(reminder,channel,version,now+UpdateReminder.DELAY_MS+1),"Reminder repeated");
            }
            out.putString("reminder","ELITE_RELEASE_REMINDER_24H_AND_NEW_VERSION_OK");
            OneTimeWorkRequest one=new OneTimeWorkRequest.Builder(ProbeWorker.class).build();
            wm.enqueueUniqueWork(TEST,ExistingWorkPolicy.REPLACE,one).getResult().get(15,TimeUnit.SECONDS);
            long end=android.os.SystemClock.elapsedRealtime()+45000;boolean success=false;
            while(android.os.SystemClock.elapsedRealtime()<end){
                WorkInfo info=wm.getWorkInfoById(one.getId()).get(10,TimeUnit.SECONDS);
                if(info!=null&&info.getState().isFinished()){success=info.getState()==WorkInfo.State.SUCCEEDED;break;}
                Thread.sleep(200);
            }
            check(success&&c.getSharedPreferences(TEST,0).getBoolean("ran",false),"Actual Worker did not run");
            out.putString("worker","ELITE_WORKMANAGER_REAL_WORKER_EXECUTION_OK");
            result=Activity.RESULT_OK;
        }catch(Exception|AssertionError|LinkageError e){out.putString("failure",e.toString());}
        finally{
            if(wm!=null)try{
                wm.cancelUniqueWork(TEST).getResult().get(15,TimeUnit.SECONDS);
                wm.cancelUniqueWork(UpdateScheduler.NAME).getResult().get(15,TimeUnit.SECONDS);
            }catch(Exception e){result=Activity.RESULT_CANCELED;}
            getTargetContext().getSharedPreferences(TEST,0).edit().clear().commit();
        }
        finish(result,out);
    }
}
