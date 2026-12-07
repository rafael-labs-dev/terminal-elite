package com.terminal.elite.debian;

public final class EliteSystemMonitorSmoke {
    private static final long M=1024L*1024L;
    private static int passed;
    private static void check(boolean ok,String label){
        if(!ok)throw new AssertionError(label);
        passed++;
        System.out.println("ELITE_RESOURCE_CASE_OK "+label);
    }
    static final class Fixture implements EliteSystemMonitor.Source {
        EliteSystemMonitor.Memory mem=new EliteSystemMonitor.Memory(8192*M,4096*M,256*M,false);
        EliteSystemMonitor.Storage disk=new EliteSystemMonitor.Storage(64000*M,16000*M);
        Integer cores=8,thermal=0;
        Long pss=100*M;
        boolean denied;
        public EliteSystemMonitor.Memory memory(){if(denied)throw new SecurityException("test");return mem;}
        public EliteSystemMonitor.Storage storage(){return disk;}
        public Integer availableProcessors(){return cores;}
        public Integer thermalStatus(){return thermal;}
        public Long processPssBytes(){return pss;}
    }
    public static void main(String[] args){
        Fixture f=new Fixture();
        EliteSystemMonitor.Snapshot s=EliteSystemMonitor.collect(f);
        check(s.suggestedJobs==7,"balanced");
        check(s.toJson().contains("\"app_process_pss\"")&&s.toJson().contains("\"app_process_only\""),"scope");
        f.mem=new EliteSystemMonitor.Memory(8192*M,256*M,512*M,true);
        check(EliteSystemMonitor.collect(f).suggestedJobs==1,"low_memory");
        f.mem=new EliteSystemMonitor.Memory(8192*M,4096*M,256*M,false);
        f.thermal=3;check(EliteSystemMonitor.collect(f).suggestedJobs==1,"thermal_pressure");
        f.thermal=null;check(EliteSystemMonitor.collect(f).suggestedJobs==1,"thermal_unknown");
        f.thermal=0;f.cores=2;check(EliteSystemMonitor.collect(f).suggestedJobs==2,"cpu_bound");
        f.denied=true;s=EliteSystemMonitor.collect(f);
        check(s.memory==null&&s.suggestedJobs==1&&s.storage!=null,"permission_denied_isolated");
        f.denied=false;f.mem=new EliteSystemMonitor.Memory(1024*M,2048*M,0,false);
        check(EliteSystemMonitor.collect(f).memory==null,"invalid_memory");
        f.disk=new EliteSystemMonitor.Storage(100,101);
        check(EliteSystemMonitor.collect(f).storage==null,"invalid_storage");
        f.cores=0;f.thermal=99;f.pss=-1L;s=EliteSystemMonitor.collect(f);
        check(s.processors==null&&s.thermalStatus==null&&s.processPssBytes==null,"invalid_values");
        check(s.toJson().contains("\"state\":\"unavailable\"")&&s.toJson().contains("\"advisory\":true"),"json_unavailable");
        System.out.println("ELITE_RESOURCE_POLICY_OK "+passed);
    }
}
