package com.terminal.elite.debian;

import java.nio.charset.StandardCharsets;

/** Query contract only: no Android runtime, no device data. */
public final class EliteMonitorQuerySmoke {
    private static int cases;
    private static void check(boolean ok,String name){
        if(!ok)throw new AssertionError(name);
        cases++;
        System.out.println("ELITE_MONITOR_QUERY_CASE_OK "+name);
    }
    static final class Source implements EliteSystemMonitor.Source {
        int calls;
        public EliteSystemMonitor.Memory memory(){calls++;return new EliteSystemMonitor.Memory(8192L<<20,4096L<<20,256L<<20,false);}
        public EliteSystemMonitor.Storage storage(){calls++;return new EliteSystemMonitor.Storage(1000,600);}
        public Integer availableProcessors(){calls++;return 4;}
        public Integer thermalStatus(){calls++;return 0;}
        public Long processPssBytes(){calls++;return 100L<<20;}
    }
    public static void main(String[] args)throws Exception{
        Source source=new Source();
        String out=EliteMonitorQuery.query(source,new String[]{"info","system-monitor-v1"});
        check(source.calls==5,"one_collection");
        check(out.contains("\"schema\":1")&&out.endsWith("\n")&&out.getBytes(StandardCharsets.UTF_8).length<=EliteMonitorQuery.MAX_RESPONSE,"bounded_schema");
        check(out.contains("\"jobs\":4")&&out.contains("\"advisory\":true"),"recommendation");
        String[][] invalid={null,{},{"info"},{"info","system-monitor-v2"},{"help","system-monitor-v1"},{"plan","system-monitor-v1"},{"info","system-monitor-v1","extra"},{"info","/proc/meminfo"},{"info",null}};
        for(int i=0;i<invalid.length;i++){
            int before=source.calls;boolean rejected=false;
            try{EliteMonitorQuery.query(source,invalid[i]);}
            catch(IllegalArgumentException expected){rejected=true;}
            check(rejected&&source.calls==before,"reject_"+i);
        }
        System.out.println("ELITE_MONITOR_QUERY_OK "+cases);
    }
}
