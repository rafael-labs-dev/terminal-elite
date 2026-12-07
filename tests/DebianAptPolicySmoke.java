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
            case "remove":return DebianAptPolicy.remove("elite-fixture",true);
            case "refresh":return DebianAptPolicy.refresh();
            case "check":return DebianAptPolicy.check();
            case "recover":return DebianAptPolicy.recover();
            default:throw new AssertionError(mode);
        }
    }
    public static void main(String[] args){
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
        for(String mode:new String[]{"install","interactive","upgrade","remove","refresh","check","recover"}){
            List<String> a=get(mode);
            check(a.contains("/usr/bin/apt-get")&&a.contains("Debug::NoLocking=false")&&
                a.contains("DPkg::Lock::Timeout=0")&&a.contains("APT::Get::AutomaticRemove=false")&&
                a.contains("APT::Get::Allow-Change-Held-Packages=false")&&a.contains("APT::Get::Allow-Downgrades=false")&&
                a.contains("APT::Get::AllowUnauthenticated=false")&&a.contains("Acquire::AllowInsecureRepositories=false")&&
                a.contains("Acquire::AllowDowngradeToInsecureRepositories=false")&&a.contains("APT::Get::Assume-Yes=false"),mode+"_guards");
            check(a.contains("--assume-yes")==mode.equals("install"),mode+"_confirmation");
        }
        check(get("install").contains("--no-remove")&&get("interactive").contains("--no-remove")&&get("upgrade").contains("--no-remove"),"no_remove");
        check(get("upgrade").contains("--only-upgrade")&&get("upgrade").contains("elite-fixture=1:2.0~rc1-1"),"upgrade_pin");
        check(get("remove").contains("elite-fixture-")&&!get("remove").contains("--no-remove"),"explicit_remove");
        check(get("refresh").contains("APT::Update::Error-Mode=any"),"refresh_fail_closed");
        check(get("check").get(2).contains("dpkg --audit"),"audit_gate");
        check(get("recover").get(2).contains("--no-remove --fix-broken install || exit $?")&&
            get("recover").get(2).contains("dpkg --audit")&&get("recover").get(2).endsWith("check"),"recover_postcondition");
        for(String bad:new String[]{"--help","x;id","foo=1","foo bar"}){
            boolean rejected=false;try{DebianAptPolicy.remove(bad,true);}catch(IllegalArgumentException e){rejected=true;}
            check(rejected,"invalid_package_"+n);
        }
        boolean bad=false;try{DebianAptPolicy.install("elite-fixture","1;id",false,true);}catch(IllegalArgumentException e){bad=true;}
        check(bad,"invalid_version");
        System.out.println("ELITE_APT_POLICY_OK "+n);
    }
}
