package com.terminal.elite.debian;
import java.util.*;
public final class DebianAptPolicySmoke {
    private static int n;
    private static void check(boolean yes,String label){
        if(!yes)throw new AssertionError(label);
        n++;System.out.println("ELITE_APT_POLICY_CASE_OK "+label);
    }
    private static List<String> get(String mode){
        switch(mode){
            case "install":return DebianAptPolicy.install("elite-fixture","1.0",false,true);
            case "interactive":return DebianAptPolicy.install("elite-fixture","1.0",false,false);
            case "upgrade":return DebianAptPolicy.install("elite-fixture","1:2.0~rc1-1",true,false);
            case "upgrade-background":return DebianAptPolicy.install("elite-fixture","2.0",true,true);
            case "remove":return DebianAptPolicy.remove("elite-fixture",true);
            case "refresh":return DebianAptPolicy.refresh();
            case "refresh-background":return DebianAptPolicy.refresh(true);
            case "check":return DebianAptPolicy.check();
            case "check-background":return DebianAptPolicy.check(true);
            case "recover":return DebianAptPolicy.recover();
            case "recover-background":return DebianAptPolicy.recover(true);
            case "remove-simulate":return DebianAptPolicy.simulateRemoval("elite-fixture");
            default:throw new AssertionError(mode);
        }
    }
    public static void main(String[] args)throws Exception{
        if(args.length==1&&args[0].equals("inventory-format")){
            System.out.print(DebianAptPolicy.INVENTORY_FORMAT);return;
        }
        if(args.length==1&&args[0].equals("inventory")){
            try(java.util.Scanner in=new java.util.Scanner(System.in,"UTF-8")){
                in.useDelimiter("\\A");
                for(DebianAptPolicy.InventoryItem item:DebianAptPolicy.inventory(in.hasNext()?in.next():"").values())
                    System.out.println(item.name+"\t"+item.version);
            }
            return;
        }
        if(args.length>1&&args[0].equals("native-owner")){
            Process process=new ProcessBuilder(Arrays.copyOfRange(args,1,args.length)).redirectErrorStream(true).start();
            try(java.io.BufferedReader output=new java.io.BufferedReader(new java.io.InputStreamReader(process.getInputStream(),"UTF-8"))){
                String line;boolean started=false;
                while((line=output.readLine())!=null){
                    System.out.println(line);
                    if(line.equals("ELITE_FIXTURE_POSTINST_START")){started=true;break;}
                }
                if(!started)throw new AssertionError("native postinst marker missing");
                Thread.currentThread().interrupt();
                int code=DebianAptPolicy.awaitOwnedProcess(process,output);
                if(code!=0||process.isAlive()||!Thread.interrupted())throw new AssertionError("owner did not retain native process");
                System.out.println("ELITE_NATIVE_OWNER_NATURAL_EXIT");
            }
            return;
        }
        if(args.length==1&&args[0].equals("diagnostic")){
            try(java.util.Scanner in=new java.util.Scanner(System.in,"UTF-8")){
                in.useDelimiter("\\A");System.out.print(DebianAptPolicy.classifyFailure(in.hasNext()?in.next():"").name());
            }
            return;
        }
        if(args.length==1&&args[0].equals("index-inventory")){
            for(String arg:DebianAptPolicy.indexInventory())System.out.print(arg+"\0");
            return;
        }
        if(args.length==4&&args[0].equals("detail-policy")){
            try(java.util.Scanner in=new java.util.Scanner(System.in,"UTF-8")){
                in.useDelimiter("\\A");
                System.out.print(DebianAptPolicy.detailPolicy(in.hasNext()?in.next():"",args[2],args[3],args[1]).candidate);
            }
            return;
        }
        if(args.length>=4&&args.length%2==0&&args[0].equals("batch-policy")){
            Map<String,String> expected=new LinkedHashMap<>();
            for(int i=2;i<args.length;i+=2)expected.put(args[i],args[i+1]);
            try(java.util.Scanner in=new java.util.Scanner(System.in,"UTF-8")){
                in.useDelimiter("\\A");
                Map<String,DebianAptPolicy.PolicyVersion> policies=DebianAptPolicy.policies(in.hasNext()?in.next():"",expected,args[1]);
                for(String arg:DebianAptPolicy.compareCandidates(policies))System.out.print(arg+"\0");
            }
            return;
        }
        if(args.length==1&&args[0].equals("candidate")){
            try(java.util.Scanner in=new java.util.Scanner(System.in,"UTF-8")){
                in.useDelimiter("\\A");String v=DebianAptPolicy.candidate(in.hasNext()?in.next():"");
                System.out.print(v==null?"(none)":v);
            }
            return;
        }
        if(args.length>=3&&args[0].equals("validate-removal-set")){
            try(java.util.Scanner in=new java.util.Scanner(System.in,"UTF-8")){
                in.useDelimiter("\\A");
                Set<String> installed=new HashSet<>(Arrays.asList(Arrays.copyOfRange(args,2,args.length)));
                for(String name:DebianAptPolicy.removalTargets(in.hasNext()?in.next():"",args[1],installed))
                    System.out.println(name);
            }
            return;
        }
        if(args.length==2&&args[0].equals("validate-removal")){
            try(java.util.Scanner in=new java.util.Scanner(System.in,"UTF-8")){
                in.useDelimiter("\\A");
                System.out.print(DebianAptPolicy.singleRemoval(in.hasNext()?in.next():"",args[1]));
            }
            return;
        }
        if(args.length==1){
            for(String token:get(args[0]))System.out.print(token+"\0");
            return;
        }
        for(String mode:new String[]{"install","interactive","upgrade","upgrade-background","remove","refresh","refresh-background","check","check-background","recover"}){
            List<String> a=get(mode);
            check(a.contains("/usr/bin/apt-get")&&a.contains("Debug::NoLocking=false")&&
                a.contains("DPkg::Lock::Timeout=0")&&a.contains("APT::Get::AutomaticRemove=false")&&
                a.contains("APT::Get::Allow-Change-Held-Packages=false")&&a.contains("APT::Get::Allow-Downgrades=false")&&
                a.contains("APT::Get::AllowUnauthenticated=false")&&a.contains("Acquire::AllowInsecureRepositories=false")&&
                a.contains("Acquire::AllowDowngradeToInsecureRepositories=false")&&a.contains("APT::Get::Assume-Yes=false"),mode+"_guards");
            check(a.contains("--assume-yes")==("install".equals(mode)||"upgrade-background".equals(mode)),mode+"_confirmation");
            check(a.contains("LC_ALL=C")&&(a.contains("DEBIAN_FRONTEND=noninteractive")==("install".equals(mode)||"remove".equals(mode)||"upgrade-background".equals(mode)||"refresh-background".equals(mode)||"check-background".equals(mode))),mode+"_locale");
        }
        check(get("install").contains("--no-remove")&&get("interactive").contains("--no-remove")&&get("upgrade").contains("--no-remove"),"no_remove");
        check(get("upgrade").contains("--only-upgrade")&&get("upgrade").contains("elite-fixture=1:2.0~rc1-1"),"upgrade_pin");
        check(get("upgrade-background").containsAll(Arrays.asList("--only-upgrade","--no-remove","--assume-yes","elite-fixture=2.0")),"background_upgrade_pin");
        check(get("refresh-background").contains("APT::Update::Error-Mode=any")&&get("refresh-background").get(get("refresh-background").size()-1).equals("update")&&!get("refresh-background").contains("install"),"background_refresh_only_indexes");
        check(get("remove").contains("elite-fixture-")&&!get("remove").contains("--no-remove"),"explicit_remove");
        check(get("refresh").contains("APT::Update::Error-Mode=any"),"refresh_fail_closed");
        check(get("check").get(2).contains("dpkg --audit"),"audit_gate");
        check(get("check-background").get(2).equals(get("check").get(2))&&get("check-background").get(2).endsWith("check")&&!get("check-background").contains("--assume-yes")&&!get("check-background").contains("--fix-broken"),"background_check_diagnostic_only");
        check(get("recover").get(2).contains("--no-remove --fix-broken install || exit $?")&&
            get("recover").get(2).contains("dpkg --audit")&&get("recover").get(2).endsWith("check"),"recover_postcondition");
        for(String bad:new String[]{"--help","x;id","foo=1","foo bar"}){
            boolean rejected=false;try{DebianAptPolicy.remove(bad,true);}catch(IllegalArgumentException e){rejected=true;}
            check(rejected,"invalid_package_"+n);
        }
        boolean bad=false;try{DebianAptPolicy.install("elite-fixture","1;id",false,true);}catch(IllegalArgumentException e){bad=true;}
        check(bad,"invalid_version");
        check(Arrays.equals(DebianAptPolicy.nativeQuery("/usr/bin/dpkg-query","-W"),new String[]{"/usr/bin/env","LC_ALL=C","/usr/bin/dpkg-query","-W"}),"native_query_locale");
        check("1:2.0~rc1-1".equals(DebianAptPolicy.candidate("elite-fixture:\n  Installed: 1.0\n  Candidate: 1:2.0~rc1-1\n")),"candidate_epoch");
        check(DebianAptPolicy.candidate("elite-fixture:\n  Candidate: (none)\n")==null,"candidate_none");
        check(DebianAptPolicy.candidate("")==null,"unknown_package");
        for(String badPolicy:new String[]{"Candidate: 1.0\nCandidate: 2.0\n","Candidate: 1;id\n","Candidate: 1\\bad\n","Candidato: 1.0\n"}){
            boolean refused=false;try{DebianAptPolicy.candidate(badPolicy);}catch(java.io.IOException e){refused=true;}
            check(refused,"ambiguous_or_invalid_policy_"+n);
        }
        DebianAptPolicy.requireUnchanged("1.0","2.0",false,"1.0","2.0",false);
        check(true,"unchanged_plan");
        for(int i=0;i<3;i++){
            boolean refused=false;
            try{DebianAptPolicy.requireUnchanged("1.0","2.0",false,i==0?"1.1":"1.0",i==1?"3.0":"2.0",i==2);}
            catch(java.io.IOException e){refused=true;}
            check(refused,"changed_plan_"+i);
        }
        Map<String,String> expected=new LinkedHashMap<>();
        expected.put("libc6:arm64","1:2.0~rc1-1");expected.put("apt","3.0");
        String nativePolicy="libc6:arm64:\n  Installed: 1:2.0~rc1-1\n  Candidate: 1:2.0-1\n  Version table:\n     1:2.0-1 500\napt:\n  Installed: 3.0\n  Candidate: 3.0\n";
        Map<String,DebianAptPolicy.PolicyVersion> policies=DebianAptPolicy.policies(nativePolicy,expected,"arm64");
        check(policies.size()==2&&"1:2.0-1".equals(policies.get("libc6:arm64").candidate),"batch_policy_multiarch");
        check(Arrays.asList(DebianAptPolicy.compareCandidates(policies)).subList(4,7).equals(Arrays.asList("libc6:arm64","1:2.0~rc1-1","1:2.0-1")),"native_version_comparison_args");
        for(String invalid:new String[]{nativePolicy.replace("Installed: 3.0","Installed: 3.1"),nativePolicy.substring(0,nativePolicy.indexOf("apt:\n")),nativePolicy+nativePolicy,nativePolicy.replace("libc6:arm64:","libc6:armhf:")}){
            boolean refused=false;try{DebianAptPolicy.policies(invalid,expected,"arm64");}catch(java.io.IOException e){refused=true;}
            check(refused,"batch_policy_fail_closed_"+n);
        }
        check(DebianAptPolicy.policies(nativePolicy.replace("libc6:arm64:","libc6:"),expected,"arm64").containsKey("libc6:arm64"),"native_header_alias");
        boolean foreignRefused=false;
        try{DebianAptPolicy.policies(nativePolicy.replace("libc6:arm64:","libc6:"),expected,"armhf");}
        catch(java.io.IOException e){foreignRefused=true;}
        check(foreignRefused,"foreign_alias_refused");
        Set<String> nativeNames=new HashSet<>(Arrays.asList("libc6:arm64","libc6:armhf","apt"));
        check("libc6:arm64".equals(DebianAptPolicy.installedIdentity("libc6",nativeNames,"arm64")),"search_native_alias");
        check("libc6:armhf".equals(DebianAptPolicy.installedIdentity("libc6:armhf",nativeNames,"arm64")),"explicit_foreign_identity");
        check("apt".equals(DebianAptPolicy.installedIdentity("apt:arm64",nativeNames,"arm64")),"explicit_native_alias");
        check(DebianAptPolicy.installedIdentity("apt:armhf",nativeNames,"arm64")==null,"foreign_not_native");
        check(DebianAptPolicy.installedIdentity("libc6",Collections.singleton("libc6:armhf"),"arm64")==null,"foreign_only_not_native");
        boolean ambiguous=false;
        try{DebianAptPolicy.installedIdentity("apt",new HashSet<>(Arrays.asList("apt","apt:arm64")),"arm64");}
        catch(java.io.IOException e){ambiguous=true;}
        check(ambiguous,"ambiguous_inventory_refused");
        String detail="libc6:\n  Installed: 1.0\n  Candidate: 2.0\n";
        check("2.0".equals(DebianAptPolicy.detailPolicy(detail,"libc6:arm64","1.0","arm64").candidate),"detail_native_alias");
        check(DebianAptPolicy.detailPolicy("","unknown-pkg",null,"arm64").candidate==null,"detail_unknown");
        boolean divergent=false;try{DebianAptPolicy.detailPolicy(detail,"libc6:arm64",null,"arm64");}
        catch(java.io.IOException e){divergent=true;}
        check(divergent,"detail_detects_installed_race");
        String removal="The following packages will be REMOVED:\n  libc6\n0 upgraded, 0 newly installed, 1 to remove and 0 not upgraded.\n";
        check(DebianAptPolicy.singleRemoval(removal,"libc6:arm64","arm64"),"native_removal_alias");
        check(!DebianAptPolicy.singleRemoval(removal,"libc6:armhf","arm64"),"foreign_removal_refused");
        check(!DebianAptPolicy.singleRemoval(removal.replace("  libc6\n","  libc6 apt\n"),"libc6:arm64","arm64"),"alias_no_cascade");
        String multi="The following packages will be REMOVED:\n  nodejs node-acorn\n  node-corepack libnode115\n0 upgraded, 0 newly installed, 4 to remove and 0 not upgraded.\n";
        Set<String> affected=new HashSet<>(Arrays.asList("nodejs","node-acorn","node-corepack","libnode115:arm64"));
        check(DebianAptPolicy.removalTargets(multi,"arm64",affected).equals(affected),"approved_cascade_exact_set");
        for(String invalidPlan:new String[]{multi.replace("4 to remove","3 to remove"),multi.replace("0 upgraded","1 upgraded"),multi.replace("node-acorn","nodejs"),multi+"WARNING: essential packages\n",multi.replace("libnode115","libnode115*")}){
            boolean rejected=false;try{DebianAptPolicy.removalTargets(invalidPlan,"arm64",affected);}catch(java.io.IOException|IllegalArgumentException e){rejected=true;}
            check(rejected,"unsafe_cascade_"+n);
        }
        check(get("remove-simulate").contains("--simulate")&&!get("remove-simulate").contains("--assume-yes"),"simulation_no_mutation");
        check(get("recover-background").contains("--assume-yes")&&get("recover-background").contains("DEBIAN_FRONTEND=noninteractive")&&get("recover-background").get(2).contains("--no-remove --fix-broken install"),"background_recovery_guards");
        check(Arrays.equals(DebianAptPolicy.indexCounts("0 0\n"),new int[]{0,0}),"index_absent");
        check(Arrays.equals(DebianAptPolicy.indexCounts("1 2\n"),new int[]{1,2}),"index_partial");
        for(String badCounts:new String[]{"2 1","warning\n1 1","-1 2","1000000 1000000"}){
            boolean refused=false;try{DebianAptPolicy.indexCounts(badCounts);}catch(java.io.IOException e){refused=true;}
            check(refused,"index_invalid_"+n);
        }
        check(DebianAptPolicy.indexDescription(0,0,0,1000).contains("desconhecida"),"index_freshness_unknown");
        check(DebianAptPolicy.indexDescription(1,1,1,86400001L).contains("24 h"),"index_advisory_age");
        check(DebianAptPolicy.indexDescription(1,1,2000,1000).contains("desconhecida"),"index_future_clock");
        String[][] failures={
            {"E: Could not get lock /var/lib/dpkg/lock-frontend","LOCK"},
            {"sudo: a password is required","AUTH"},
            {"W: GPG error: NO_PUBKEY 1234","TRUST"},
            {"E: You don't have enough free space in /var/cache/apt/archives/.","SPACE"},
            {"Temporary failure resolving 'example.invalid'","NETWORK"},
            {"E: dpkg was interrupted, you must manually run 'dpkg --configure -a'","INTEGRITY"},
            {"The following packages have unmet dependencies:","DEPENDENCY"},
            {"E: Package example has no installation candidate","CANDIDATE"},
            {"E: Packages need to be removed but remove is disabled.","POLICY"},
            {"Unknown native error","UNKNOWN"}};
        for(String[] item:failures)check(DebianAptPolicy.classifyFailure(item[0]).name().equals(item[1]),"diagnostic_"+item[1]);
        check(!DebianAptPolicy.failureMessage(100,"secret fixture text").contains("secret fixture text"),"diagnostic_not_raw_output");
        check(DebianAptPolicy.failureMessage(100,"unknown").contains("100"),"diagnostic_preserves_exit");
        // Real subprocess, deliberately interrupted Java owner. The command
        // must reach its natural exit; the caller's interruption is restored.
        Process child=new ProcessBuilder("/bin/sh","-c","sleep 0.1; printf 'complete\\n'; exit 23").redirectErrorStream(true).start();
        Thread.currentThread().interrupt();
        int exit;
        try(java.io.Reader output=new java.io.InputStreamReader(child.getInputStream(),"UTF-8")){
            exit=DebianAptPolicy.awaitOwnedProcess(child,output);
        }
        check(exit==23&&!child.isAlive()&&Thread.interrupted(),"owner_interruption_preserves_native_exit");
        Process refused=new ProcessBuilder("/bin/sh","-c","if read answer; then exit 9; else exit 17; fi").start();
        try(java.io.Reader output=new java.io.InputStreamReader(refused.getInputStream(),"UTF-8")){
            check(DebianAptPolicy.awaitOwnedProcess(refused,output)==17,"owner_closes_unapproved_input");
        }
        check(DebianAptPolicy.indexDescription(1,2,0,1000).contains("opcionais"),"index_optional_targets_not_failure");
        String row="ii \tapt\t3.0\tyes\t\timportant\tAPT\n";
        check(DebianAptPolicy.inventory(row).get("apt").protectedPackage,"inventory_essential");
        check(DebianAptPolicy.inventory(row.replace("ii ","hi ")).get("apt").protectedPackage,"inventory_hold");
        for(String invalidInventory:new String[]{"",row+row,row.replace("ii ","iU "),row.replace("ii ","iiR"),row.replace("3.0","bad"),row+"bad line"}){
            boolean refusedInventory=false;try{DebianAptPolicy.inventory(invalidInventory);}catch(java.io.IOException e){refusedInventory=true;}
            check(refusedInventory,"inventory_fail_closed_"+n);
        }
        System.out.println("ELITE_APT_POLICY_OK "+n);
    }
}
