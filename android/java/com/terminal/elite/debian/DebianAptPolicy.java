package com.terminal.elite.debian;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;

/** Fixed argument policy for the existing graphical package manager.
 * Native APT resolves dependencies and owns locks; ordinary shell commands
 * are not intercepted. These options are not a sandbox for arbitrary APT config.
 */
final class DebianAptPolicy {
    private DebianAptPolicy(){}
    private static final String AUDIT=
        "audit=$(/usr/bin/dpkg --audit) || exit $?; "+
        "if [ -n \"$audit\" ]; then printf '%s\\n' \"$audit\"; exit 1; fi; ";
    private static List<String> apt(boolean background){
        List<String> args=new ArrayList<>();
        if(background)Collections.addAll(args,"/usr/bin/env","LC_ALL=C","DEBIAN_FRONTEND=noninteractive");
        Collections.addAll(args,"/usr/bin/apt-get",
            "-o","APT::Get::Assume-Yes=false",
            "-o","APT::Get::Assume-No=false",
            "-o","APT::Get::AutomaticRemove=false",
            "-o","APT::Get::Allow-Remove-Essential=false",
            "-o","APT::Get::Allow-Change-Held-Packages=false",
            "-o","APT::Get::Allow-Downgrades=false",
            "-o","APT::Get::AllowUnauthenticated=false",
            "-o","APT::Get::force-yes=false",
            "-o","APT::Ignore-Hold=false",
            "-o","Acquire::AllowInsecureRepositories=false",
            "-o","Acquire::AllowDowngradeToInsecureRepositories=false",
            "-o","Acquire::AllowWeakRepositories=false",
            "-o","Debug::NoLocking=false",
            "-o","DPkg::Lock::Timeout=0",
            "-o","APT::Get::Simulate=false",
            "-o","APT::Get::Download-Only=false",
            "-o","Acquire::Retries=1",
            "-o","Acquire::http::Timeout=20",
            "-o","Acquire::https::Timeout=20");
        if(background)Collections.addAll(args,"-o","Dpkg::Use-Pty=0","-o","APT::Color=0");
        return args;
    }
    private static void packageName(String name){
        if(name==null||!name.matches("[a-z0-9][a-z0-9+.-]{1,127}(:[a-z0-9][a-z0-9-]{0,31})?"))
            throw new IllegalArgumentException("Invalid Debian package");
    }
    static List<String> install(String name,String candidate,boolean upgrade,boolean background){
        packageName(name);
        if(candidate==null||!candidate.matches("[0-9][0-9A-Za-z.+:~\\-]{0,255}"))
            throw new IllegalArgumentException("Invalid Debian candidate version");
        List<String> a=apt(background);
        if(background)a.add("--assume-yes");
        a.add("--no-remove");
        if(upgrade)a.add("--only-upgrade");
        Collections.addAll(a,"install","--",name+"="+candidate);
        return a;
    }
    static boolean singleRemoval(String output,String name){
        java.util.regex.Matcher plan=java.util.regex.Pattern.compile(
            "(?m)^The following packages will be REMOVED:\\s*\\n((?:[ \\t]+[^\\n]+\\n)+)").matcher(output);
        if(!plan.find()||!plan.group(1).trim().equals(name)||plan.find())return false;
        return java.util.regex.Pattern.compile("(?m)^0 upgraded, 0 newly installed, 1 to remove and [0-9]+ not upgraded\\.$").matcher(output).find()
            &&!output.contains("WARNING:")&&!output.contains("essential packages");
    }
    static List<String> remove(String name,boolean background){
        packageName(name);
        List<String> a=apt(background);
        Collections.addAll(a,"remove","--",name+"-");
        return a;
    }
    static List<String> refresh(){
        List<String> a=apt(false);
        Collections.addAll(a,"-o","APT::Update::Error-Mode=any","update");
        return a;
    }
    static List<String> check(){
        List<String> a=new ArrayList<>(Arrays.asList("/bin/sh","-c",AUDIT+"exec \"$@\" check","elite-apt-check"));
        a.addAll(apt(false));
        return a;
    }
    static List<String> recover(){
        // Explicit user-initiated recovery, never an automatic background repair.
        // Preserve the native failure if configure cannot complete. Only report
        // success after real APT check and a clean DPKG audit.
        String script="/usr/bin/dpkg --configure -a || exit $?; "+
            "\"$@\" --no-remove --fix-broken install || exit $?; "+AUDIT+"exec \"$@\" check";
        List<String> a=new ArrayList<>(Arrays.asList("/bin/sh","-c",script,"elite-apt-recover"));
        a.addAll(apt(false));
        return a;
    }
}
