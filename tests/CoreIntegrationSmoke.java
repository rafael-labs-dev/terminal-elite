package com.terminal.elite.engine;

import java.nio.charset.StandardCharsets;
import java.util.Arrays;
import java.util.concurrent.TimeUnit;
import java.util.function.BooleanSupplier;

/** Real PTY + JNI + controller + registry. No Android UI or production logging. */
public final class CoreIntegrationSmoke {
    private static final String[] ENV={"PATH=/usr/bin:/bin","TERM=xterm-256color","LANG=C.UTF-8"};
    private static void check(boolean ok,String msg){if(!ok)throw new AssertionError(msg);}
    private static void await(BooleanSupplier done,String msg) throws InterruptedException {
        long deadline=System.nanoTime()+TimeUnit.SECONDS.toNanos(10);
        while(!done.getAsBoolean()&&System.nanoTime()<deadline)Thread.sleep(2);
        check(done.getAsBoolean(),msg);
    }
    private static boolean line(SessionController.Frame f,String value) {
        if(f==null||f.columns()<value.length())return false;
        for(int r=0;r<f.rows();r++){
            boolean same=true;
            for(int c=0;c<value.length();c++)if(f.codepoint(r,c)!=value.charAt(c)){same=false;break;}
            if(same)return true;
        }
        return false;
    }
    private static boolean line(SessionController.HistoryFrame h,String value) {
        if(h==null||h.columns()<value.length())return false;
        for(int i=0;i<h.historyRows()+h.rows();i++){
            int back=i<h.historyRows()?h.historyRows()-i:0;
            int row=i<h.historyRows()?0:i-h.historyRows();
            boolean same=true;
            for(int c=0;c<value.length();c++)if(h.codepoint(back,row,c)!=value.charAt(c)){same=false;break;}
            if(same)return true;
        }
        return false;
    }
    private static String expected(int id,int round,int rows,int cols) {
        return "S"+id+"_"+round+"_"+rows+" "+cols;
    }
    private static boolean applied(SessionController s,long revision,int rows,int cols) {
        SessionController.Frame f=s.frame();
        if(f==null)return false;
        SessionController.Geometry g=f.geometry();
        return g!=null&&g.status()==SessionController.Geometry.Status.APPLIED&&
            g.requestedRevision()==revision&&g.appliedRevision()==revision&&
            f.rows()==rows&&f.columns()==cols;
    }
    public static void main(String[] args)throws Exception {
        final int n=8,rounds=20;
        int[][] sizes={{4,20},{8,24},{12,44},{6,32},{32,88},{5,28},{17,64},{8,40}};
        SessionRegistry registry=new SessionRegistry();
        SessionRegistry.Entry[] entries=new SessionRegistry.Entry[n];
        SessionController[] sessions=new SessionController[n];
        long[] revisions=new long[n],started=new long[n],latency=new long[n*rounds];
        try {
            for(int i=0;i<n;i++){
                entries[i]=registry.create("Core "+i,"/bin/sh",new String[]{"sh","-c",
                    "stty -echo; printf 'READY_%s\\n' \"$1\"; "+
                    "while IFS= read -r line; do [ \"$line\" = quit ] && exit 0; "+
                    "printf 'S%s_%s_' \"$1\" \"$line\"; stty size; done","fixture",Integer.toString(i)},
                    ENV,"/",8,44);
                sessions[i]=entries[i].controller();
            }
            for(int i=0;i<n;i++){
                final int id=i;await(()->line(sessions[id].frame(),"READY_"+id),"PTY startup "+id);
            }
            try{
                registry.create("overflow","/bin/sh",new String[]{"sh"},ENV,"/",8,44);
                throw new AssertionError("ninth session admitted");
            }catch(IllegalStateException expected){}
            for(int round=0;round<rounds;round++){
                for(int j=0;j<n;j++){
                    int i=(j+round)%n;
                    int[] d=sizes[(i+round)%sizes.length];
                    check(registry.select(entries[i].id())&&registry.selected().controller()==sessions[i],"selection owner");
                    started[i]=System.nanoTime();
                    check(sessions[i].resize(7,35)&&sessions[i].resize(d[0],d[1]),"resize accepted");
                    revisions[i]=sessions[i].requestedGeometryRevision();
                }
                for(int i=0;i<n;i++){
                    final int id=i;int[] d=sizes[(i+round)%sizes.length];
                    await(()->applied(sessions[id],revisions[id],d[0],d[1]),"geometry "+id+" round "+round);
                    latency[round*n+i]=System.nanoTime()-started[i];
                    check(sessions[i].send((round+"\n").getBytes(StandardCharsets.UTF_8)),"command accepted");
                }
                for(int i=0;i<n;i++){
                    final int id=i;int[] d=sizes[(i+round)%sizes.length];
                    String marker=expected(i,round,d[0],d[1]);
                    await(()->line(sessions[id].frame(),marker),"kernel geometry "+marker);
                    SessionController.Frame f=sessions[i].frame();
                    check(f.geometry().appliedAtOutputByte()<=f.geometry().outputBytes(),"stream order");
                    for(int other=0;other<n;other++)if(other!=i)
                        check(!line(f,expected(other,round,d[0],d[1])),"foreign frame");
                }
            }
            for(int i=0;i<n;i++){
                final int id=i;
                check(sessions[i].resize(32,88),"restore wide");
                long rev=sessions[i].requestedGeometryRevision();
                await(()->applied(sessions[id],rev,32,88),"restore confirmation");
                long request=sessions[i].requestHistory();
                await(()->sessions[id].historyFrame()!=null&&sessions[id].historyFrame().request()>=request,"history capture");
                SessionController.HistoryFrame h=sessions[i].historyFrame();
                check(h.compatible(sessions[i].frame()),"history geometry");
                check(line(h,"READY_"+i),"initial marker");
                for(int r=0;r<rounds;r++){
                    int[] d=sizes[(i+r)%sizes.length];
                    check(line(h,expected(i,r,d[0],d[1])),"history marker "+i+"/"+r);
                    for(int other=0;other<n;other++)if(other!=i){
                        int[] od=sizes[(other+r)%sizes.length];
                        check(!line(h,expected(other,r,od[0],od[1])),"foreign history");
                    }
                }
            }
            for(SessionController s:sessions)check(s.send("quit\n".getBytes(StandardCharsets.UTF_8)),"exit accepted");
            for(SessionController s:sessions)check(s.awaitTermination(10000)&&s.state()==SessionController.State.EXITED&&s.exitCode()==0,"natural exit "+s.failure());
        }finally{
            registry.close();
            for(SessionController s:sessions)if(s!=null)check(s.awaitTermination(10000),"worker cleanup");
        }
        check(registry.occupiedSlots()==0&&registry.activeWorkers()==0,"registry cleanup");
        Arrays.sort(latency);
        System.out.printf(java.util.Locale.ROOT,"CORE_INTEGRATION sessions=%d confirmed=%d kernel_matches=%d markers=%d cleanup=PASS observed_p50_ms=%.3f observed_p95_ms=%.3f observed_p99_ms=%.3f%n",
            n,n*rounds,n*rounds,n*(rounds+1),latency[latency.length/2]/1e6,latency[(int)Math.ceil(latency.length*.95)-1]/1e6,latency[(int)Math.ceil(latency.length*.99)-1]/1e6);
    }
}
