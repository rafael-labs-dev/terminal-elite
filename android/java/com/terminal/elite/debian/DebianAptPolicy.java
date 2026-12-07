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
        "export LC_ALL=C; audit=$(/usr/bin/dpkg --audit) || exit $?; "+
        "if [ -n \"$audit\" ]; then printf '%s\\n' \"$audit\"; exit 1; fi; ";
    private static List<String> apt(boolean background){
        List<String> args=new ArrayList<>();
        Collections.addAll(args,"/usr/bin/env","LC_ALL=C");
        if(background)args.add("DEBIAN_FRONTEND=noninteractive");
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
    /** Read the package-index targets reported by APT. Presence alone is not
     * proof of freshness, signature validity or repository reachability. */
    static String[] indexInventory(){
        String script="targets=$(/usr/bin/apt-get indextargets --no-release-info --format '$(FILENAME)' 'Identifier: Packages') || exit $?; "+
            "available=$(/usr/bin/apt-get indextargets --format '$(FILENAME)' 'Identifier: Packages') || exit $?; "+
            "targets=$(printf '%s\\n' \"$targets\" | /usr/bin/sort -u); available=$(printf '%s\\n' \"$available\" | /usr/bin/sort -u); "+
            "total=0; present=0; while IFS= read -r path; do "+
            "[ -n \"$path\" ] || continue; case \"$path\" in /*) ;; *) exit 2;; esac; total=$((total+1)); "+
            "done <<EOF\n$targets\nEOF\nwhile IFS= read -r path; do "+
            "[ -n \"$path\" ] || continue; case \"$path\" in /*) ;; *) exit 2;; esac; "+
            "[ ! -f \"$path\" ] || [ ! -s \"$path\" ] || present=$((present+1)); "+
            "done <<EOF\n$available\nEOF\nprintf '%s %s\\n' \"$present\" \"$total\"";
        return new String[]{"/bin/sh","-c",script,"elite-apt-index"};
    }
    static int[] indexCounts(String value)throws java.io.IOException{
        if(value==null||!value.trim().matches("[0-9]{1,6} [0-9]{1,6}"))
            throw new java.io.IOException("Inventário dos índices APT inválido");
        String[] f=value.trim().split(" ");int present=Integer.parseInt(f[0]),total=Integer.parseInt(f[1]);
        if(present>total)throw new java.io.IOException("Contagem de índices APT inválida");
        return new int[]{present,total};
    }
    static String indexDescription(int present,int total,long refresh,long now){
        String state=present==0?"Nenhum índice de pacotes localizado":present<total?
            "Índices locais encontrados: "+present+"/"+total+" alvos potenciais (alguns podem ser opcionais)":"Índices locais encontrados ("+present+")";
        if(refresh<=0||refresh>now)return state+". Última atualização pela central desconhecida.";
        java.text.DateFormat date=java.text.DateFormat.getDateTimeInstance(java.text.DateFormat.SHORT,java.text.DateFormat.SHORT,new java.util.Locale("pt","BR"));
        String age=now-refresh>=86400000L?" Recomenda-se atualizar (registro com 24 h ou mais).":" Atualidade dos repositórios não verificada.";
        return state+". Última atualização validada pela central: "+date.format(new java.util.Date(refresh))+"."+age;
    }
    enum Failure {
        LOCK("Outra transação APT/DPKG está ativa. Aguarde seu término; não remova arquivos de lock."),
        AUTH("Falha de autenticação ou privilégio administrativo. Confira a conta e a autorização."),
        TRUST("Falha de confiança do repositório. Verifique a origem, a chave e a assinatura; não desative a autenticação."),
        SPACE("Espaço insuficiente. Confira o armazenamento antes de tentar novamente."),
        NETWORK("Falha de aquisição pela rede. Verifique conexão, DNS e disponibilidade do repositório."),
        INTEGRITY("DPKG indica configuração pendente ou inconsistência. Verifique antes de solicitar recuperação."),
        DEPENDENCY("O APT não conseguiu resolver dependências ou conflitos. Revise o plano."),
        CANDIDATE("A versão candidata não está disponível. Confira os índices e o pacote."),
        POLICY("O APT recusou uma alteração protegida. Revise o plano e os pacotes retidos."),
        UNKNOWN("Causa não determinada. Consulte o resultado nativo e execute Verificar.");
        final String guidance;
        Failure(String guidance){this.guidance=guidance;}
    }
    static Failure classifyFailure(String output){
        String text=output==null?"":output.substring(Math.max(0,output.length()-65536)).toLowerCase(java.util.Locale.ROOT);
        if(text.contains("could not get lock")||text.contains("unable to acquire the dpkg frontend lock")||
            text.contains("unable to lock the administration directory")||text.contains("is locked by another process"))return Failure.LOCK;
        if(text.contains("no space left on device")||(text.contains("not enough free space")||text.contains("don't have enough free space"))||text.contains("disk quota exceeded"))return Failure.SPACE;
        if(text.contains("no_pubkey")||text.contains("expkeysig")||text.contains("badsig")||
            text.contains("is not signed")||text.contains("signatures couldn't be verified")||
            text.contains("does not have a release file")||text.contains("certificate verification failed"))return Failure.TRUST;
        if(text.contains("sorry, try again")||text.contains("incorrect password")||text.contains("authentication failure")||
            text.contains("not in the sudoers file")||text.contains("a password is required")||text.contains("permission denied"))return Failure.AUTH;
        if(text.contains("dpkg was interrupted")||text.contains("dpkg --configure -a")||
            text.contains("unpacked but not yet configured")||text.contains("half-configured"))return Failure.INTEGRITY;
        if(text.contains("held packages")||text.contains("held broken packages")||text.contains("packages were downgraded")||
            text.contains("packages need to be removed")||text.contains("essential packages will be removed"))return Failure.POLICY;
        if(text.contains("unmet dependencies")||text.contains("dependency problems")||text.contains("conflicts:")||
            text.contains("unable to correct problems"))return Failure.DEPENDENCY;
        if(text.contains("has no installation candidate")||text.contains("unable to locate package")||
            text.contains("was not found")&&text.contains("version"))return Failure.CANDIDATE;
        if(text.contains("temporary failure resolving")||text.contains("could not resolve")||
            text.contains("connection timed out")||text.contains("connection refused")||
            text.contains("network is unreachable")||text.contains("failed to fetch"))return Failure.NETWORK;
        return Failure.UNKNOWN;
    }
    static String failureMessage(int code,String output){
        return "APT/DPKG (código "+code+"). Indício: "+classifyFailure(output).guidance;
    }
    static int awaitOwnedProcess(Process process,java.io.Reader output)throws java.io.IOException{
        boolean interrupted=Thread.interrupted();
        java.io.IOException failure=null;
        try{
            try{process.getOutputStream().close();}catch(java.io.IOException e){failure=e;}
            if(output!=null){
                try{char[] drain=new char[4096];while(output.read(drain)!=-1){}}
                catch(java.io.IOException e){if(failure==null)failure=e;else failure.addSuppressed(e);}
            }
            int code;
            for(;;)try{code=process.waitFor();break;}catch(InterruptedException e){interrupted=true;}
            if(failure!=null)throw failure;
            return code;
        }finally{if(interrupted)Thread.currentThread().interrupt();}
    }
    static final String INVENTORY_FORMAT="-f=${db:Status-Abbrev}\\t${binary:Package}\\t${Version}\\t${Essential}\\t${Protected}\\t${Priority}\\t${binary:Summary}\\n";
    static final class InventoryItem {
        final String name,version,description;
        final boolean protectedPackage;
        InventoryItem(String name,String version,String description,boolean protectedPackage){
            this.name=name;this.version=version;this.description=description;this.protectedPackage=protectedPackage;
        }
    }
    static java.util.Map<String,InventoryItem> inventory(String data)throws java.io.IOException{
        if(data==null||data.isEmpty()||data.length()>1024*1024)
            throw new java.io.IOException("Inventário DPKG indisponível");
        java.util.Map<String,InventoryItem> entries=new java.util.TreeMap<>();
        java.util.Set<String> seen=new java.util.HashSet<>();
        for(String line:data.split("\n")){
            String[] f=line.split("\t",7);
            if(f.length!=7||!f[0].matches("[uihrp][ncHUFWti][ R]"))
                throw new java.io.IOException("Inventário DPKG inválido");
            try{packageName(f[1]);}catch(IllegalArgumentException e){throw new java.io.IOException("Identidade DPKG inválida",e);}
            if(!seen.add(f[1]))throw new java.io.IOException("Pacote duplicado no inventário DPKG");
            char state=f[0].charAt(1);
            if(f[0].charAt(2)!=' '||state!='i'&&state!='n'&&state!='c')
                throw new java.io.IOException("DPKG contém estado não final. Verifique antes de solicitar recuperação.");
            if(state!='i')continue;
            if(!validVersion(f[2]))throw new java.io.IOException("Versão instalada inválida");
            boolean essential="yes".equals(f[3])||"yes".equals(f[4])||"required".equals(f[5])||"important".equals(f[5])||f[0].charAt(0)=='h';
            entries.put(f[1],new InventoryItem(f[1],f[2],f[6],essential));
        }
        if(entries.isEmpty())throw new java.io.IOException("Nenhum pacote instalado confirmado no inventário");
        return entries;
    }
    static String[] nativeQuery(String... args){
        List<String> command=new ArrayList<>(Arrays.asList("/usr/bin/env","LC_ALL=C"));
        Collections.addAll(command,args);return command.toArray(new String[0]);
    }
    static String candidate(String policy)throws java.io.IOException{
        if(policy==null||policy.length()>1024*1024)throw new java.io.IOException("Política APT inválida");
        String candidate=null;boolean seen=false;
        for(String line:policy.split("\\n")){
            String value=line.trim();
            if(!value.startsWith("Candidate:"))continue;
            if(seen)throw new java.io.IOException("Política APT ambígua");
            seen=true;value=value.substring("Candidate:".length()).trim();
            if("(none)".equals(value))continue;
            if(!validVersion(value))throw new java.io.IOException("Versão candidata APT inválida");
            candidate=value;
        }
        // APT may have no entry at all for an unknown package.
        if(!seen&&!policy.trim().isEmpty())throw new java.io.IOException("Política APT sem candidato verificável");
        return candidate;
    }
    /** Map only equivalent native identities; never match a foreign architecture
     * to an unqualified name, or silently choose between duplicate entries. */
    static String installedIdentity(String name,java.util.Set<String> installed,String nativeArch)throws java.io.IOException{
        packageName(name);
        if(nativeArch==null||!nativeArch.matches("[a-z0-9][a-z0-9-]{0,31}"))throw new java.io.IOException("Arquitetura DPKG inválida");
        String alias=null;
        if(!name.contains(":"))alias=name+":"+nativeArch;
        else if(name.endsWith(":"+nativeArch))alias=name.substring(0,name.lastIndexOf(':'));
        if(installed.contains(name)){
            if(alias!=null&&installed.contains(alias))throw new java.io.IOException("Identidade DPKG ambígua: "+name);
            return name;
        }
        return alias!=null&&installed.contains(alias)?alias:null;
    }
    static final class PolicyVersion {
        final String installed,candidate;
        PolicyVersion(String installed,String candidate){this.installed=installed;this.candidate=candidate;}
    }
    // apt-cache policy groups packages by its own canonical binary name.
    // Never infer an update from a missing or inconsistent policy block.
    static java.util.Map<String,PolicyVersion> policies(String output,java.util.Map<String,String> expected,String nativeArch)throws java.io.IOException{
        if(nativeArch==null||!nativeArch.matches("[a-z0-9][a-z0-9-]{0,31}"))throw new java.io.IOException("Arquitetura DPKG inválida");
        if(output==null||output.length()>1024*1024)throw new java.io.IOException("Política APT indisponível");
        java.util.Map<String,PolicyVersion> result=new java.util.LinkedHashMap<>();
        String name=null,installed=null,candidate=null;
        boolean haveInstalled=false,haveCandidate=false;
        for(String line:(output+"\nEND:").split("\n")){
            if(line.isEmpty())continue;
            if(!Character.isWhitespace(line.charAt(0))){
                if(name!=null){
                    if(!haveInstalled||!haveCandidate||!java.util.Objects.equals(expected.get(name),installed))
                        throw new java.io.IOException("Inventário APT/DPKG divergente: "+name);
                    if(result.put(name,new PolicyVersion(installed,candidate))!=null)
                        throw new java.io.IOException("Política APT duplicada: "+name);
                }
                if(line.equals("END:")){name=null;continue;}
                if(!line.endsWith(":"))throw new java.io.IOException("Cabeçalho APT inválido");
                name=line.substring(0,line.length()-1);
                // APT omits the native architecture in headers, even when
                // dpkg-query returns a qualified Multi-Arch binary name.
                if(!name.contains(":")){
                    String qualified=name+":"+nativeArch;
                    if(expected.containsKey(qualified)){
                        if(expected.containsKey(name))throw new java.io.IOException("Identidade APT ambígua: "+name);
                        name=qualified;
                    }
                }
                if(!expected.containsKey(name))throw new java.io.IOException("Identidade APT inesperada: "+name);
                installed=null;candidate=null;haveInstalled=false;haveCandidate=false;
            }else{
                String field=line.trim();
                if(name==null)throw new java.io.IOException("Política APT sem pacote");
                if(field.startsWith("Installed:")||field.startsWith("Candidate:")){
                    boolean isInstalled=field.startsWith("Installed:");
                    String v=field.substring(field.indexOf(':')+1).trim();
                    if("(none)".equals(v))v=null;
                    else if(!validVersion(v))throw new java.io.IOException("Versão APT inválida");
                    if(isInstalled){
                        if(haveInstalled)throw new java.io.IOException("Versão instalada ambígua");
                        installed=v;haveInstalled=true;
                    }else{
                        if(haveCandidate)throw new java.io.IOException("Candidato ambíguo");
                        candidate=v;haveCandidate=true;
                    }
                }
            }
        }
        if(!result.keySet().equals(expected.keySet()))throw new java.io.IOException("Política APT incompleta");
        return result;
    }
    static PolicyVersion detailPolicy(String output,String name,String installed,String nativeArch)throws java.io.IOException{
        if(output!=null&&output.trim().isEmpty()&&installed==null)return new PolicyVersion(null,null);
        // Uninstalled native :arch queries can also be printed without the
        // qualifier. Use the same strict identity rules as the batch parser.
        java.util.Map<String,String> expected=new java.util.LinkedHashMap<>();
        expected.put(name,installed);
        return policies(output,expected,nativeArch).get(name);
    }
    static String[] compareCandidates(java.util.Map<String,PolicyVersion> versions){
        List<String> args=new ArrayList<>(Arrays.asList("/bin/sh","-c",
            "while [ \"$#\" -ge 3 ]; do /usr/bin/dpkg --compare-versions \"$2\" lt \"$3\"; rc=$?; case $rc in 0) printf '%s\\n' \"$1\";; 1) ;; *) exit \"$rc\";; esac; shift 3; done; test \"$#\" -eq 0",
            "elite-apt-compare"));
        for(java.util.Map.Entry<String,PolicyVersion> e:versions.entrySet()){
            packageName(e.getKey());PolicyVersion v=e.getValue();
            if(v.candidate==null||java.util.Objects.equals(v.installed,v.candidate))continue;
            if(!validVersion(v.installed)||!validVersion(v.candidate))throw new IllegalArgumentException("Invalid Debian version");
            Collections.addAll(args,e.getKey(),v.installed,v.candidate);
        }
        return args.toArray(new String[0]);
    }
    static void requireUnchanged(String previous,String candidate,boolean protectedPackage,
            String actualPrevious,String actualCandidate,boolean actualProtected)throws java.io.IOException{
        if(!java.util.Objects.equals(previous,actualPrevious)||!java.util.Objects.equals(candidate,actualCandidate)||
            protectedPackage!=actualProtected)throw new java.io.IOException("Estado do pacote alterado; revise o plano e confirme novamente.");
    }
    private static boolean validVersion(String value){return value!=null&&value.matches("[0-9][0-9A-Za-z.+:~-]{0,255}");}
    private static void packageName(String name){
        if(name==null||!name.matches("[a-z0-9][a-z0-9+.-]{1,127}(:[a-z0-9][a-z0-9-]{0,31})?"))
            throw new IllegalArgumentException("Invalid Debian package");
    }
    static List<String> install(String name,String candidate,boolean upgrade,boolean background){
        packageName(name);
        if(!validVersion(candidate))
            throw new IllegalArgumentException("Invalid Debian candidate version");
        List<String> a=apt(background);
        if(background)a.add("--assume-yes");
        a.add("--no-remove");
        if(upgrade)a.add("--only-upgrade");
        Collections.addAll(a,"install","--",name+"="+candidate);
        return a;
    }
    static boolean singleRemoval(String output,String name){return singleRemoval(output,name,null);}
    static boolean singleRemoval(String output,String name,String nativeArch){
        java.util.regex.Matcher plan=java.util.regex.Pattern.compile(
            "(?m)^The following packages will be REMOVED:\\s*\\n((?:[ \\t]+[^\\n]+\\n)+)").matcher(output);
        if(!plan.find())return false;
        String target=plan.group(1).trim();
        boolean match=target.equals(name);
        if(!match&&nativeArch!=null&&nativeArch.matches("[a-z0-9][a-z0-9-]{0,31}"))
            match=(!target.contains(":")&&name.equals(target+":"+nativeArch))||
                (!name.contains(":")&&target.equals(name+":"+nativeArch));
        if(!match||plan.find())return false;
        return java.util.regex.Pattern.compile("(?m)^0 upgraded, 0 newly installed, 1 to remove and [0-9]+ not upgraded\\.$").matcher(output).find()
            &&!output.contains("WARNING:")&&!output.contains("essential packages");
    }
    /** Exact set of packages in a native removal-only plan. */
    static java.util.Set<String> removalTargets(String output,String nativeArch,java.util.Set<String> installed)throws java.io.IOException{
        if(output==null||output.length()>65536||output.contains("WARNING:")||output.contains("essential packages"))
            throw new java.io.IOException("Plano APT inseguro ou indisponível");
        java.util.regex.Matcher plan=java.util.regex.Pattern.compile(
            "(?m)^The following packages will be REMOVED:\\s*\\n((?:[ \\t]+[^\\n]+\\n)+)").matcher(output);
        if(!plan.find())throw new java.io.IOException("Plano de remoção ausente");
        String targets=plan.group(1).trim();
        if(plan.find())throw new java.io.IOException("Plano de remoção duplicado");
        java.util.regex.Matcher summary=java.util.regex.Pattern.compile(
            "(?m)^0 upgraded, 0 newly installed, ([0-9]{1,3}) to remove and [0-9]+ not upgraded\\.$").matcher(output);
        if(!summary.find())throw new java.io.IOException("Plano inclui alterações não autorizadas");
        int count=Integer.parseInt(summary.group(1));
        if(summary.find()||count<1||count>100)throw new java.io.IOException("Plano de remoção inválido");
        java.util.Set<String> result=new java.util.TreeSet<>();
        for(String target:targets.split("\\s+")){
            String identity=installedIdentity(target,installed,nativeArch);
            if(identity==null||!result.add(identity))throw new java.io.IOException("Identidade de remoção inválida ou duplicada");
        }
        if(result.size()!=count)throw new java.io.IOException("Contagem do plano APT divergente");
        return result;
    }
    static List<String> simulateRemoval(String name){
        List<String> a=remove(name,true);
        a.add(a.indexOf("remove"),"--simulate");
        return a;
    }
    static List<String> remove(String name,boolean background){
        packageName(name);
        List<String> a=apt(background);
        Collections.addAll(a,"remove","--",name+"-");
        return a;
    }
    static List<String> refresh(){return refresh(false);}
    static List<String> refresh(boolean background){
        List<String> a=apt(background);
        Collections.addAll(a,"-o","APT::Update::Error-Mode=any","update");
        return a;
    }
    static List<String> check(){return check(false);}
    static List<String> check(boolean background){
        List<String> a=new ArrayList<>(Arrays.asList("/bin/sh","-c",AUDIT+"exec \"$@\" check","elite-apt-check"));
        a.addAll(apt(background));
        return a;
    }
    static List<String> recover(){return recover(false);}
    static List<String> recover(boolean background){
        // Explicit user-initiated recovery, never an automatic background repair.
        // Preserve the native failure if configure cannot complete. Only report
        // success after real APT check and a clean DPKG audit.
        String script="export LC_ALL=C; /usr/bin/dpkg --configure -a || exit $?; "+
            "\"$@\" --no-remove --fix-broken install || exit $?; "+AUDIT+"exec \"$@\" check";
        List<String> a=new ArrayList<>(Arrays.asList("/bin/sh","-c",script,"elite-apt-recover"));
        a.addAll(apt(background));
        if(background)a.add("--assume-yes");
        return a;
    }
}
