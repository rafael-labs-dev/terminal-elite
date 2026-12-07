package com.terminal.elite.debian;

/** One-shot resource policy. No polling, scheduling, process enumeration or side effects. */
public final class EliteSystemMonitor {
    private static final long WORKER_BYTES=512L*1024*1024;
    private EliteSystemMonitor(){}
    public interface Source {
        Memory memory();
        Storage storage();
        Integer availableProcessors();
        Integer thermalStatus();
        Long processPssBytes();
    }
    public static final class Memory {
        public final long totalBytes,availableBytes,thresholdBytes;
        public final boolean low;
        public Memory(long total,long available,long threshold,boolean low){
            totalBytes=total;availableBytes=available;thresholdBytes=threshold;this.low=low;
        }
    }
    public static final class Storage {
        public final long totalBytes,availableBytes;
        public Storage(long total,long available){totalBytes=total;availableBytes=available;}
    }
    public static final class Snapshot {
        public final long collectedUnixMillis;
        public final Memory memory;
        public final Storage storage;
        public final Integer processors,thermalStatus;
        public final Long processPssBytes;
        public final int suggestedJobs;
        public final String recommendationBasis;
        private Snapshot(Memory m,Storage s,Integer p,Integer t,Long pss){
            collectedUnixMillis=System.currentTimeMillis();
            memory=m;storage=s;processors=p;thermalStatus=t;processPssBytes=pss;
            if(m==null||p==null||t==null){
                suggestedJobs=1;recommendationBasis="conservative_unknown";
            }else if(m.low||m.availableBytes<=m.thresholdBytes||t>=3){
                suggestedJobs=1;recommendationBasis="memory_or_thermal_pressure";
            }else{
                long reserve=Math.max(WORKER_BYTES,m.thresholdBytes);
                long available=Math.max(0L,m.availableBytes-reserve);
                suggestedJobs=(int)Math.max(1L,Math.min((long)p,available/WORKER_BYTES));
                recommendationBasis="memory_cpu_thermal_heuristic";
            }
        }
        private static String metric(Long v,String source,String scope,String unit){
            return "{\"value\":"+(v==null?"null":v)+",\"state\":\""+(v==null?"unavailable":"available")+"\",\"source\":\""+source+"\",\"scope\":\""+scope+"\",\"unit\":\""+unit+"\"}";
        }
        public String toJson(){
            return "{\"schema\":1,\"collected_unix_millis\":"+collectedUnixMillis+",\"metrics\":{"
                +"\"memory_total\":"+metric(memory==null?null:memory.totalBytes,"ActivityManager.MemoryInfo","device","bytes")
                +",\"memory_available\":"+metric(memory==null?null:memory.availableBytes,"ActivityManager.MemoryInfo","device","bytes")
                +",\"memory_threshold\":"+metric(memory==null?null:memory.thresholdBytes,"ActivityManager.MemoryInfo","device","bytes")
                +",\"memory_low\":"+(memory==null?"null":Boolean.toString(memory.low))
                +",\"cpu_available\":"+metric(processors==null?null:processors.longValue(),"Runtime.availableProcessors","app_process","count")
                +",\"thermal_status\":"+metric(thermalStatus==null?null:thermalStatus.longValue(),"PowerManager.getCurrentThermalStatus","device","android_thermal_status")
                +",\"filesystem_total\":"+metric(storage==null?null:storage.totalBytes,"StatFs","app_private_filesystem","bytes")
                +",\"filesystem_available\":"+metric(storage==null?null:storage.availableBytes,"StatFs","app_private_filesystem","bytes")
                +",\"app_process_pss\":"+metric(processPssBytes,"Debug.getPss","app_process_only","bytes")
                +"},\"recommendation\":{\"jobs\":"+suggestedJobs+",\"basis\":\""+recommendationBasis+"\",\"advisory\":true}}";
        }
    }
    private interface Query<T>{T read();}
    private static <T> T optional(Query<T> q){
        try{return q.read();}catch(RuntimeException unavailable){return null;}
    }
    public static Snapshot collect(Source source){
        if(source==null)throw new IllegalArgumentException("Source required");
        Memory m=optional(source::memory);
        if(m!=null&&(m.totalBytes<=0||m.availableBytes<0||m.availableBytes>m.totalBytes
            ||m.thresholdBytes<0||m.thresholdBytes>m.totalBytes))m=null;
        Storage s=optional(source::storage);
        if(s!=null&&(s.totalBytes<=0||s.availableBytes<0||s.availableBytes>s.totalBytes))s=null;
        Integer p=optional(source::availableProcessors);
        if(p!=null&&p<=0)p=null;
        Integer t=optional(source::thermalStatus);
        if(t!=null&&(t<0||t>6))t=null;
        Long pss=optional(source::processPssBytes);
        if(pss!=null&&pss<=0)pss=null;
        return new Snapshot(m,s,p,t,pss);
    }
}
