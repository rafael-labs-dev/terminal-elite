package com.terminal.elite.debian.update;
import android.content.Context;
import androidx.work.Worker;
import androidx.work.WorkerParameters;
import com.terminal.elite.debian.test.DebianTestApplication;
import com.terminal.elite.debian.test.DebianTestActivity;

public final class UpdateWorker extends Worker {
    public UpdateWorker(Context c,WorkerParameters p){super(c,p);}
    @Override public Result doWork(){
        Context c=getApplicationContext();
        if(!ReleaseManifest.PACKAGE.equals(c.getPackageName()))return Result.success();
        DebianTestApplication app=(DebianTestApplication)c;
        UpdateCoordinator coordinator=app.updates();
        if(!coordinator.automatic()||isStopped())return Result.success();
        UpdateCoordinator.State s=coordinator.scheduledCheck();
        if(isStopped())return Result.retry();
        if(s.phase==UpdateCoordinator.Phase.AVAILABLE)UpdateNotifier.post(c,DebianTestActivity.class,s);
        return s.phase==UpdateCoordinator.Phase.ERROR?Result.retry():Result.success();
    }
}
