package com.terminal.elite.debian;

import android.app.ActivityManager;
import android.content.Context;
import android.os.Build;
import android.os.Debug;
import android.os.PowerManager;
import android.os.StatFs;

/** Public Android APIs only; never reads other apps' process data. */
public final class AndroidResourceSource implements EliteSystemMonitor.Source {
    private final Context context;
    public AndroidResourceSource(Context context){
        if(context==null)throw new IllegalArgumentException("Context required");
        this.context=context.getApplicationContext();
    }
    public EliteSystemMonitor.Memory memory(){
        ActivityManager manager=context.getSystemService(ActivityManager.class);
        if(manager==null)return null;
        ActivityManager.MemoryInfo info=new ActivityManager.MemoryInfo();
        manager.getMemoryInfo(info);
        return new EliteSystemMonitor.Memory(info.totalMem,info.availMem,info.threshold,info.lowMemory);
    }
    public EliteSystemMonitor.Storage storage(){
        StatFs fs=new StatFs(context.getFilesDir().getAbsolutePath());
        return new EliteSystemMonitor.Storage(fs.getTotalBytes(),fs.getAvailableBytes());
    }
    public Integer availableProcessors(){return Runtime.getRuntime().availableProcessors();}
    public Integer thermalStatus(){
        if(Build.VERSION.SDK_INT<29)return null;
        PowerManager manager=context.getSystemService(PowerManager.class);
        return manager==null?null:manager.getCurrentThermalStatus();
    }
    public Long processPssBytes(){
        long kib=Debug.getPss();
        return kib>0&&kib<=Long.MAX_VALUE/1024?kib*1024:null;
    }
    public EliteSystemMonitor.Snapshot collect(){return EliteSystemMonitor.collect(this);}
}
