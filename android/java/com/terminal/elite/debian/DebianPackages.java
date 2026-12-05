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

    /** Output and stage from the actual background APT process. */
    public interface OperationLog {void update(String stage,String output);}
    static boolean singleRemoval(String output,String name){
        java.util.regex.Matcher plan=java.util.regex.Pattern.compile(
            "(?m)^The following packages will be REMOVED:\\s*\\n((?:[ \\t]+[^\\n]+\\n)+)").matcher(output);
        if(!plan.find()||!plan.group(1).trim().equals(name)||plan.find())return false;
        return java.util.regex.Pattern.compile("(?m)^0 upgraded, 0 newly installed, 1 to remove and [0-9]+ not upgraded\\.$").matcher(output).find()
            &&!output.contains("WARNING:")&&!output.contains("essential packages");
    }
    public void changeInBackground(PackageCatalogDialog.Change change,String name,char[] secret,OperationLog log)throws IOException{
        boolean installing=change==PackageCatalogDialog.Change.INSTALL;
        String action=installing?"instalação":"remoção";
        Process process=null;byte[] password=null;
        java.util.concurrent.ScheduledExecutorService deadline=java.util.concurrent.Executors.newSingleThreadScheduledExecutor();
        java.util.concurrent.atomic.AtomicBoolean decision=new java.util.concurrent.atomic.AtomicBoolean(false);
        java.util.concurrent.atomic.AtomicBoolean expired=new java.util.concurrent.atomic.AtomicBoolean(false);
        try{
            require(validPackage(name),"Nome de pacote inválido");
            DebianAccount.Profile profile=account.current();
            require(profile==null||!profile.defaultUser||profile.admin,"A conta atual não possui privilégios administrativos");
            PackageCatalogDialog.Detail d=detail(name);
            if(installing){
                require(d.installed==null,"Pacote já instalado");
                require(d.candidate!=null,"Nenhuma versão candidata disponível; atualize os índices");
                account.network();
            }else{
                require(d.installed!=null&&!d.protectedPackage,"Pacote não instalado ou protegido");
                require(!("sudo".equals(name)&&profile!=null&&profile.admin),"O sudo é necessário para a conta administrativa");
            }
            require(account.root(30,"/usr/bin/dpkg","--audit").trim().isEmpty(),"DPKG requer recuperação antes da "+action);
            account.root(30,"/usr/bin/apt-get","check");
            List<String> command=new ArrayList<>();
            boolean personal=profile!=null&&profile.defaultUser;
            final String authPrompt="ELITE_SUDO_AUTH:";
            if(personal){
                Collections.addAll(command,"/usr/bin/env","LC_ALL=C","/usr/bin/sudo",profile.passwordless?"-n":"-S","-k","-p",authPrompt,"--");
                if(!profile.passwordless){
                    require(secret.length>0&&secret.length<=1024,"Informe a senha administrativa");
                    for(char c:secret)require(c!='\n'&&c!='\r'&&c!='\0',"Senha administrativa inválida");
                    java.nio.CharBuffer chars=java.nio.CharBuffer.allocate(secret.length+1);
                    chars.put(secret).put('\n').flip();
                    java.nio.ByteBuffer bytes=java.nio.charset.StandardCharsets.UTF_8.encode(chars);
                    password=new byte[bytes.remaining()];bytes.get(password);
                    Arrays.fill(chars.array(),'\0');if(bytes.hasArray())Arrays.fill(bytes.array(),(byte)0);
                }
            }
            Collections.addAll(command,"/usr/bin/env","LC_ALL=C","DEBIAN_FRONTEND=noninteractive","/usr/bin/apt-get",
                "-o","Dpkg::Use-Pty=0","-o","APT::Color=0","-o","APT::Get::Assume-Yes=false",
                "-o","APT::Get::Assume-No=false","-o","APT::Get::AutomaticRemove=false",
                "-o","APT::Get::Allow-Remove-Essential=false","-o","APT::Get::Allow-Change-Held-Packages=false");
            if(installing){
                Collections.addAll(command,"--assume-yes","--no-remove","-o","Acquire::Retries=1",
                    "-o","Acquire::http::Timeout=20","-o","Acquire::https::Timeout=20",
                    "-o","APT::Get::AllowUnauthenticated=false","-o","Acquire::AllowInsecureRepositories=false",
                    "-o","APT::Get::Allow-Downgrades=false","install","--",name+"="+d.candidate);
            }else{
                Collections.addAll(command,"remove","--",name+"-");
            }
            log.update(installing?"Instalando pacote":password!=null?"Autenticando conta administrativa":"Aguardando plano real do APT","");
            process=account.command(personal?profile.uid+":"+profile.gid:"0:0",personal?profile.guestHome():"/root",
                command.toArray(new String[0])).start();
            final Process pending=process;
            // Only expire the pre-confirmation phase; never kill a running DPKG transaction on a timer.
            if(!installing)deadline.schedule(()->{if(decision.compareAndSet(false,true)){expired.set(true);pending.destroy();}},60,java.util.concurrent.TimeUnit.SECONDS);
            boolean approved=false,answered=false;
            int authPrompts=0;
            StringBuilder prefix=new StringBuilder(),chunk=new StringBuilder();
            try(java.io.OutputStream input=process.getOutputStream();
                java.io.Reader output=new java.io.InputStreamReader(process.getInputStream(),java.nio.charset.StandardCharsets.UTF_8)){
                if(password!=null){input.write(password);input.flush();Arrays.fill(password,(byte)0);}
                if(installing)closeAptInput(input);
                for(int ch;(ch=output.read())!=-1;){
                    char c=(char)ch;if(c=='\r')c='\n';
                    if(c!='\n'&&c!='\t'&&Character.isISOControl(c))continue;
                    chunk.append(c);
                    if(!answered){
                        if(prefix.length()<65536)prefix.append(c);
                        if(password!=null&&!expired.get()){
                            int n=prefix.length();
                            if(c==':'&&n>=authPrompt.length()&&prefix.substring(n-authPrompt.length()).equals(authPrompt)){
                                if(++authPrompts>1){
                                    decision.set(true);deadline.shutdownNow();
                                    log.update(null,"Senha recusada pelo sudo.\n");
                                    throw new IOException("Senha administrativa incorreta. Tente novamente.");
                                }
                                chunk.setLength(0);
                            }
                            if(c=='\n'&&n>=18&&prefix.substring(Math.max(0,n-32)).contains("Sorry, try again.")){
                                decision.set(true);deadline.shutdownNow();
                                log.update(null,"Senha recusada pelo sudo.\n");
                                throw new IOException("Senha administrativa incorreta. Tente novamente.");
                            }
                        }
                        if(!installing&&(prefix.length()>=65536||(prefix.length()>=5&&prefix.substring(prefix.length()-5).equals("[Y/n]")))){
                            approved=decision.compareAndSet(false,true)&&prefix.length()<65536&&singleRemoval(prefix.toString(),name);
                            deadline.shutdownNow();
                            answered=true;
                            input.write((approved?"y\n":"n\n").getBytes(java.nio.charset.StandardCharsets.US_ASCII));input.flush();closeAptInput(input);
                            log.update(approved?"Removendo pacote":"Plano não autorizado; operação recusada","");
                        }
                    }
                    if(c=='\n'||chunk.length()>=256||answered&&chunk.toString().endsWith("[Y/n]")){
                        log.update(null,chunk.toString());chunk.setLength(0);
                    }
                }
                if(chunk.length()>0)log.update(null,chunk.toString());
            }
            int code=process.waitFor();
            require(!expired.get(),"Tempo limite antes da confirmação do APT. Nenhuma remoção foi autorizada.");
            if(installing)require(code==0,"Instalação não concluída pelo APT (código "+code+"). Consulte o log.");
            else require(approved&&code==0,"Remoção não confirmada pelo APT (código "+code+"). Nenhuma remoção em cascata é autorizada.");
            log.update("Validando DPKG e dependências","");
            require(account.root(30,"/usr/bin/dpkg","--audit").trim().isEmpty(),"DPKG requer recuperação após a "+action);
            log.update(null,account.root(30,"/usr/bin/apt-get","check")+"\n");
            if(installing){
                String status=account.root(30,"/usr/bin/dpkg-query","-W","-f=${db:Status-Status} ${Version}","--",name);
                require(status.trim().equals("installed "+d.candidate),"O DPKG não confirmou a versão instalada");
            }else require(!installed().containsKey(name),"O pacote ainda consta como instalado");
        }catch(InterruptedException e){Thread.currentThread().interrupt();throw new IOException("Operação interrompida; verifique o DPKG",e);}
        catch(IOException e){if(expired.get())throw new IOException("Tempo limite antes da confirmação do APT. Nenhuma remoção foi autorizada.",e);throw e;}
        finally{deadline.shutdownNow();Arrays.fill(secret,'\0');if(password!=null)Arrays.fill(password,(byte)0);
            if(process!=null&&process.isAlive())process.destroy();
        }
    }

    private static void closeAptInput(java.io.OutputStream input)throws IOException{input.close();}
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
