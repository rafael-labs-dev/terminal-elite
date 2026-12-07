import com.terminal.elite.debian.update.UpdateFlowPolicy;
import com.terminal.elite.debian.update.UpdateFlowPolicy.Step;
public final class UpdateFlowPolicySmoke {
    private static void check(boolean ok,String name){if(!ok)throw new AssertionError(name);}
    public static void main(String[] args){
        int cases=0;
        for(boolean available:new boolean[]{false,true})for(boolean verified:new boolean[]{false,true})
            for(boolean eligible:new boolean[]{false,true})for(boolean allowed:new boolean[]{false,true}){
                Step expected=!eligible||available==verified?Step.UNAVAILABLE:!allowed?Step.REQUEST_PERMISSION:verified?Step.SUBMIT:Step.DOWNLOAD;
                check(UpdateFlowPolicy.next(available,verified,eligible,allowed)==expected,"step");cases++;
            }
        for(int mask=0;mask<8;mask++){
            check(UpdateFlowPolicy.keepOpen((mask&1)!=0,(mask&2)!=0,(mask&4)!=0)==(mask!=0),"last session");cases++;
        }
        check(UpdateFlowPolicy.next(true,false,true,false)==Step.REQUEST_PERMISSION,"permission before download");
        check(UpdateFlowPolicy.next(true,false,true,true)==Step.DOWNLOAD,"resume after permission");
        check(UpdateFlowPolicy.next(false,true,true,true)==Step.SUBMIT,"verified APK goes directly to installer");
        System.out.println("ELITE_UPDATE_FLOW_POLICY_OK "+(cases+3));
    }
}
