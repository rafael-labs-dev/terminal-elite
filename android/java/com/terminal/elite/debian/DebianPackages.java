package com.terminal.elite.debian;

import android.content.Context;
import com.terminal.elite.product.PackageCatalogDialog;
import java.io.IOException;
import java.util.*;

/** Read-only projections of APT/DPKG and fixed native operation arguments.
 * No independent database, resolver, package cache or privileged Android service. */
public final class DebianPackages implements PackageCatalogDialog.Source {
    private final Context context;
    private final DebianEnvironment environment;
    private final DebianAccount account;
    public DebianPackages(Context context,DebianEnvironment environment,DebianAccount account){
        this.context=context.getApplicationContext();this.environment=environment;this.account=account;
    }
    private static void require(boolean yes,String message)throws IOException{if(!yes)throw new IOException(message);}
    public static boolean validPackage(String value){
        return value!=null&&value.matches("[a-z0-9][a-z0-9+.-]{1,127}(:[a-z0-9][a-z0-9-]{0,31})?");
    }
    private Map<String,PackageCatalogDialog.Item> installed()throws IOException{
        String data=account.root(30,"/usr/bin/dpkg-query","-W","-f=${db:Status-Abbrev}\t${binary:Package}\t${Version}\t${Essential}\t${Protected}\t${Priority}\t${binary:Summary}\n");
        Map<String,PackageCatalogDialog.Item> entries=new TreeMap<>();
        for(String line:data.split("\n")){
            String[] f=line.split("\t",7);
            if(f.length!=7||!validPackage(f[1])||f[0].length()<2||f[0].charAt(1)!='i')continue;
            boolean essential="yes".equals(f[3])||"yes".equals(f[4])||"required".equals(f[5])||"important".equals(f[5])||f[0].charAt(0)=='h';
            entries.put(f[1],new PackageCatalogDialog.Item(f[1],f[2],f[6],essential));
        }
        return entries;
    }
    @Override public List<PackageCatalogDialog.Item> query(String term,boolean updates)throws IOException{
        require(term!=null&&(term.isEmpty()||term.matches("[a-z0-9][a-z0-9+.-]{1,79}")),"Use pelo menos dois caracteres do nome do pacote");
        Map<String,PackageCatalogDialog.Item> installed=installed();
        if(updates){
            String data=account.root(30,"/usr/bin/apt","list","--upgradable");
            List<PackageCatalogDialog.Item> found=new ArrayList<>();
            for(String line:data.split("\n")){
                int slash=line.indexOf('/');
                if(slash<1)continue;
                PackageCatalogDialog.Item item=installed.get(line.substring(0,slash));
                if(item!=null&&(term.isEmpty()||item.name.contains(term)))found.add(item);
            }
            return found;
        }
        if(term.isEmpty())return new ArrayList<>(installed.values());
        String regex=term.replace(".","[.]").replace("+","[+]");
        String data=account.root(30,"/usr/bin/apt-cache","search","--names-only",regex);
        Map<String,PackageCatalogDialog.Item> found=new TreeMap<>();
        for(String line:data.split("\n")){
            int separator=line.indexOf(" - ");
            if(separator<1)continue;
            String name=line.substring(0,separator);
            if(!validPackage(name)||!name.contains(term))continue;
            PackageCatalogDialog.Item present=installed.get(name);
            found.put(name,present!=null?present:new PackageCatalogDialog.Item(name,null,line.substring(separator+3),false));
        }
        for(PackageCatalogDialog.Item item:installed.values())if(item.name.contains(term))found.put(item.name,item);
        List<PackageCatalogDialog.Item> ranked=new ArrayList<>(found.values());
        ranked.sort(Comparator.<PackageCatalogDialog.Item>comparingInt(item->item.name.equals(term)?0:item.name.startsWith(term)?1:2).thenComparing(item->item.name));
        return ranked;
    }
    @Override public PackageCatalogDialog.Detail detail(String name)throws IOException{
        require(validPackage(name),"Nome de pacote inválido");
        PackageCatalogDialog.Item present=installed().get(name);
        String policy=account.root(30,"/usr/bin/apt-cache","policy",name);
        String candidate=null;
        for(String line:policy.split("\n")){
            String s=line.trim();
            if(s.startsWith("Candidate: ")){
                String value=s.substring(11).trim();if(!"(none)".equals(value)&&!value.isEmpty())candidate=value;
            }
        }
        String current=present==null?null:present.installed;
        boolean upgradable=false;
        if(current!=null&&candidate!=null&&!current.equals(candidate)){
            String answer=account.root(30,"/bin/sh","-c",
                "/usr/bin/dpkg --compare-versions \"$1\" lt \"$2\"; rc=$?; case $rc in 0) echo yes;; 1) echo no;; *) exit \"$rc\";; esac",
                "elite-version",current,candidate);
            upgradable="yes".equals(answer.trim());
        }
        return new PackageCatalogDialog.Detail(current,candidate,policy,present!=null&&present.protectedPackage,upgradable);
    }
    public boolean canManage()throws IOException{
        DebianAccount.Profile p=account.current();return p==null||!p.defaultUser||p.admin;
    }
    public String[] operation(String action,String name,DebianAccount.Profile profile)throws IOException{
        require(profile==null||!profile.defaultUser||profile.admin,"A conta atual não possui privilégios administrativos");
        List<String> command=new ArrayList<>();
        switch(action){
            case "refresh":account.network();Collections.addAll(command,"/usr/bin/apt-get","-o","Acquire::Retries=1","-o","Acquire::http::Timeout=20","-o","APT::Update::Error-Mode=any","-o","Acquire::AllowInsecureRepositories=false","-o","Acquire::AllowDowngradeToInsecureRepositories=false","update");break;
            case "check":Collections.addAll(command,"/bin/sh","-c","audit=$(/usr/bin/dpkg --audit) || exit $?; if [ -n \"$audit\" ]; then printf \"%s\\n\" \"$audit\"; exit 1; fi; exec /usr/bin/apt-get check");break;
            case "recover":Collections.addAll(command,"/bin/sh","-c","/usr/bin/dpkg --configure -a && exec /usr/bin/apt-get --no-remove --fix-broken install");break;
            case "install":case "upgrade":case "remove":
                require(validPackage(name),"Nome de pacote inválido");
                PackageCatalogDialog.Detail d=detail(name);
                if("remove".equals(action)){
                    require(d.installed!=null&&!d.protectedPackage,"Pacote não instalado ou protegido");
                    Collections.addAll(command,"/usr/bin/apt-get","remove","--",name+"-");
                }else{
                    require(d.candidate!=null,"Nenhuma versão candidata disponível; atualize os índices");
                    if("upgrade".equals(action))require(d.upgradable,"Nenhuma atualização individual disponível");
                    if("install".equals(action))require(d.installed==null,"Pacote já instalado");
                    account.network();
                    Collections.addAll(command,"/usr/bin/apt-get","--no-remove","-o","Acquire::Retries=1","-o","Acquire::http::Timeout=20","-o","APT::Get::AllowUnauthenticated=false");
                    if("upgrade".equals(action))command.add("--only-upgrade");
                    Collections.addAll(command,"install","--",name+"="+d.candidate);
                }
                break;
            default:throw new IOException("Operação APT inválida");
        }
        DebianEnvironment.Launch base=environment.interactive(context,null,profile);
        ArrayList<String> argv=new ArrayList<>(Arrays.asList(base.argv));
        argv.subList(argv.size()-4,argv.size()).clear();
        // Always authenticate through the real guest sudo for ordinary users.
        if(profile!=null&&profile.defaultUser)Collections.addAll(argv,"/usr/bin/sudo","--");
        argv.addAll(command);
        return argv.toArray(new String[0]);
    }
}
