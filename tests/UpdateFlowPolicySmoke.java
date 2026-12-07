import com.terminal.elite.debian.update.UpdateFlowPolicy;
import com.terminal.elite.debian.update.UpdateFlowPolicy.Step;
public final class UpdateFlowPolicySmoke {
    private static void check(boolean ok,String name){if(!ok)throw new AssertionError(name);}
    public static void main(String[] args){
        int cases=0;
        for(boolean verified:new boolean[]{false,true})for(boolean eligible:new boolean[]{false,true})
            for(int workers:new int[]{0,1,8})for(boolean allowed:new boolean[]{false,true}){
                check(UpdateFlowPolicy.showInstall(verified,eligible)==(verified&&eligible),"button");
                Step expected=!verified||!eligible?Step.UNAVAILABLE:workers!=0?Step.WAIT_FOR_SESSIONS:allowed?Step.SUBMIT:Step.REQUEST_PERMISSION;
                check(UpdateFlowPolicy.next(verified,eligible,workers,allowed)==expected,"step");cases++;
            }
        for(int mask=0;mask<8;mask++){
            check(UpdateFlowPolicy.keepOpen((mask&1)!=0,(mask&2)!=0,(mask&4)!=0)==(mask!=0),"last session");cases++;
        }
        check(UpdateFlowPolicy.showInstall(true,true),"verified APK button remains available");
        check(UpdateFlowPolicy.next(true,true,1,true)==Step.WAIT_FOR_SESSIONS,"permission already granted with session");
        check(UpdateFlowPolicy.next(true,true,0,true)==Step.SUBMIT,"after last session");
        System.out.println("ELITE_UPDATE_FLOW_POLICY_OK "+(cases+3));
    }
}
