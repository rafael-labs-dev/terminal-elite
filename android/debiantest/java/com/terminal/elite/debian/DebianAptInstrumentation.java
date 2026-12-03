package com.terminal.elite.debian;

import android.app.Activity;
import android.app.Instrumentation;
import android.os.Bundle;
import java.io.IOException;

/** Isolated real APT/DPKG network and transaction smoke test, not a product entry point. */
public final class DebianAptInstrumentation extends Instrumentation {
    @Override public void onCreate(Bundle args){super.onCreate(args);start();}
    private static void check(boolean condition,String message)throws IOException{
        if(!condition)throw new IOException(message);
    }
    @Override public void onStart(){
        Bundle result=new Bundle();
        try{
            check("com.terminal.elite.debian.audit".equals(getTargetContext().getPackageName()),"Audit package required");
            DebianEnvironment env=DebianEnvironment.prepare(getTargetContext());
            DebianAccount account=new DebianAccount(getTargetContext(),env);
            account.network();
            check(!account.root(30,"/usr/bin/getent","ahostsv4","deb.debian.org").trim().isEmpty(),"DNS failed");
            android.util.Log.i("EliteApt","ELITE_APT_DNS_OK");
            account.root(180,"/usr/bin/apt-get","-o","APT::Update::Error-Mode=any","-o","Acquire::AllowInsecureRepositories=false","-o","Acquire::AllowDowngradeToInsecureRepositories=false","-o","Acquire::Retries=1","-o","Acquire::http::Timeout=20","update");
            String policy=account.root(30,"/usr/bin/apt-cache","policy","tree");
            check(policy.contains("deb.debian.org")&&policy.contains("trixie")&&!policy.contains("Candidate: (none)"),"Official candidate unavailable");
            check(account.root(30,"/usr/bin/apt-cache","search","^tree$").startsWith("tree -"),"Search failed");
            android.util.Log.i("EliteApt","ELITE_APT_OFFICIAL_INDEX_OK");
            check(!new java.io.File(env.root(),"usr/bin/tree").exists(),"Tree already present");
            account.installPackage("tree","usr/bin/tree");
            String version=account.root(30,"/usr/bin/tree","--version");
            check(version.contains("tree v"),"Execution failed");
            check("install ok installed".equals(account.root(30,"/usr/bin/dpkg-query","-W","-f=${Status}","tree").trim()),"DPKG state mismatch");
            account.root(90,"/usr/bin/apt-get","-o","Dpkg::Use-Pty=0","remove","-y","tree");
            check(!new java.io.File(env.root(),"usr/bin/tree").exists(),"Removal failed");
            check(account.root(30,"/usr/bin/dpkg","--audit").trim().isEmpty(),"DPKG audit failed");
            account.root(30,"/usr/bin/apt-get","check");
            result.putString("result","ELITE_APT_OFFICIAL_TREE_CYCLE_OK "+version.trim());
            finish(Activity.RESULT_OK,result);
        }catch(Exception e){
            result.putString("failure",e.toString());finish(Activity.RESULT_CANCELED,result);
        }
    }
}
