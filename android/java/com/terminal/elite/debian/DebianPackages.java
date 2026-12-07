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
    public interface RefreshHistory {long lastValidatedRefresh()throws IOException;}
    private final RefreshHistory refreshHistory;
    public DebianPackages(Context context,DebianEnvironment environment,DebianAccount account){
        this(context,environment,account,()->0L);
    }
    public DebianPackages(Context context,DebianEnvironment environment,DebianAccount account,RefreshHistory refreshHistory){
        this.context=context.getApplicationContext();this.environment=environment;this.account=account;
        this.refreshHistory=Objects.requireNonNull(refreshHistory);
    }
    @Override public String indexStatus()throws IOException{
        int[] counts=DebianAptPolicy.indexCounts(nativeQuery(DebianAptPolicy.indexInventory()));
        long last=0;
        try{last=refreshHistory.lastValidatedRefresh();}catch(IOException|RuntimeException ignored){}
        return DebianAptPolicy.indexDescription(counts[0],counts[1],last,System.currentTimeMillis());
    }
    private static void require(boolean yes,String message)throws IOException{if(!yes)throw new IOException(message);}
    public static boolean validPackage(String value){
        return value!=null&&value.matches("[a-z0-9][a-z0-9+.-]{1,127}(:[a-z0-9][a-z0-9-]{0,31})?");
    }
    private String nativeQuery(String... args)throws IOException{
        return account.packageQuery(30,DebianAptPolicy.nativeQuery(args));
    }
    private Map<String,PackageCatalogDialog.Item> installed()throws IOException{
        String data=nativeQuery("/usr/bin/dpkg-query","-W",DebianAptPolicy.INVENTORY_FORMAT);
        Map<String,PackageCatalogDialog.Item> entries=new TreeMap<>();
        for(DebianAptPolicy.InventoryItem item:DebianAptPolicy.inventory(data).values())
            entries.put(item.name,new PackageCatalogDialog.Item(item.name,item.version,item.description,item.protectedPackage));
        return entries;
    }
    private String nativeArchitecture()throws IOException{
        String arch=nativeQuery("/usr/bin/dpkg","--print-architecture").trim();
        require(arch.matches("[a-z0-9][a-z0-9-]{0,31}"),"Arquitetura DPKG inválida");return arch;
    }
    private String canonicalSelector(String name)throws IOException{
        String canonical=DebianAptPolicy.installedIdentity(name,installed().keySet(),nativeArchitecture());
        return canonical==null?name:canonical;
    }
    @Override public List<PackageCatalogDialog.Item> query(String term,boolean updates)throws IOException{
        require(term!=null&&(term.isEmpty()||term.matches("[a-z0-9][a-z0-9+.-]{1,79}")),"Use pelo menos dois caracteres do nome do pacote");
        Map<String,PackageCatalogDialog.Item> installed=installed();
        if(updates){
            List<PackageCatalogDialog.Item> found=new ArrayList<>();
            String nativeArch=nativeArchitecture();
            List<String> names=new ArrayList<>(installed.keySet());
            for(int offset=0;offset<names.size();offset+=32){
                Map<String,String> expected=new LinkedHashMap<>();
                List<String> args=new ArrayList<>(Arrays.asList("/usr/bin/apt-cache","policy"));
                for(String name:names.subList(offset,Math.min(offset+32,names.size()))){
                    expected.put(name,installed.get(name).installed);args.add(name);
                }
                String data=nativeQuery(args.toArray(new String[0]));
                Map<String,DebianAptPolicy.PolicyVersion> policies=DebianAptPolicy.policies(data,expected,nativeArch);
                String result=nativeQuery(DebianAptPolicy.compareCandidates(policies));
                Set<String> seen=new HashSet<>();
                for(String line:result.split("\\n")){
                    if(line.isEmpty())continue;
                    require(expected.containsKey(line)&&seen.add(line),"Comparação APT inválida");
                    PackageCatalogDialog.Item item=installed.get(line);
                    if(term.isEmpty()||item.name.contains(term))found.add(item);
                }
            }
            // Refuse a stale view if the package inventory changed mid-query.
            Map<String,PackageCatalogDialog.Item> after=installed();
            require(after.keySet().equals(installed.keySet()),"Inventário alterado durante a consulta; tente novamente");
            for(String name:installed.keySet()){
                PackageCatalogDialog.Item before=installed.get(name),now=after.get(name);
                require(Objects.equals(before.installed,now.installed)&&before.protectedPackage==now.protectedPackage,
                    "Inventário alterado durante a consulta; tente novamente");
            }
            return found;
        }
        if(term.isEmpty())return new ArrayList<>(installed.values());
        String regex=term.replace(".","[.]").replace("+","[+]");
        String data=nativeQuery("/usr/bin/apt-cache","search","--names-only",regex);
        Map<String,PackageCatalogDialog.Item> found=new TreeMap<>();
        String nativeArch=nativeArchitecture();
        for(String line:data.split("\n")){
            int separator=line.indexOf(" - ");
            if(separator<1)continue;
            String name=line.substring(0,separator);
            if(!validPackage(name)||!name.contains(term))continue;
            String canonical=DebianAptPolicy.installedIdentity(name,installed.keySet(),nativeArch);
            PackageCatalogDialog.Item present=canonical==null?null:installed.get(canonical);
            found.put(present==null?name:present.name,present!=null?present:new PackageCatalogDialog.Item(name,null,line.substring(separator+3),false));
        }
        for(PackageCatalogDialog.Item item:installed.values())if(item.name.contains(term))found.put(item.name,item);
        List<PackageCatalogDialog.Item> ranked=new ArrayList<>(found.values());
        ranked.sort(Comparator.<PackageCatalogDialog.Item>comparingInt(item->item.name.equals(term)?0:item.name.startsWith(term)?1:2).thenComparing(item->item.name));
        return ranked;
    }
    @Override public PackageCatalogDialog.Detail detail(String name)throws IOException{
        require(validPackage(name),"Nome de pacote inválido");
        Map<String,PackageCatalogDialog.Item> inventory=installed();
        String nativeArch=nativeArchitecture();
        String canonical=DebianAptPolicy.installedIdentity(name,inventory.keySet(),nativeArch);
        PackageCatalogDialog.Item present=canonical==null?null:inventory.get(canonical);
        String selector=canonical==null?name:canonical;
        String policy=nativeQuery("/usr/bin/apt-cache","policy",selector);
        String current=present==null?null:present.installed;
        String candidate=DebianAptPolicy.detailPolicy(policy,selector,current,nativeArch).candidate;
        boolean upgradable=false;
        if(current!=null&&candidate!=null&&!current.equals(candidate)){
            String answer=nativeQuery("/bin/sh","-c",
                "/usr/bin/dpkg --compare-versions \"$1\" lt \"$2\"; rc=$?; case $rc in 0) echo yes;; 1) echo no;; *) exit \"$rc\";; esac",
                "elite-version",current,candidate);
            upgradable="yes".equals(answer.trim());
        }
        return new PackageCatalogDialog.Detail(current,candidate,policy,present!=null&&present.protectedPackage,upgradable);
    }

    /** One fixed plan is shared by the command and journal; never reconstruct a
     * candidate version from a later catalog refresh. */
    public static final class OperationPlan {
        public final DebianPackageJournal.Action action;
        public final String name,previous,candidate;
        public final String[] argv;
        private final PackageCatalogDialog.Detail snapshot;
        private final DebianAccount.Profile profile;
        private OperationPlan(DebianPackageJournal.Action action,String name,String previous,String candidate,String[] argv,
                PackageCatalogDialog.Detail snapshot,DebianAccount.Profile profile){
            this.action=action;this.name=name;this.previous=previous;this.candidate=candidate;this.argv=argv.clone();
            this.snapshot=snapshot;this.profile=profile;
        }
    }
    private static String value(String value){return value==null?"":value;}
    private void revalidateProfile(DebianAccount.Profile expected)throws IOException{
        DebianAccount.Profile actual=account.current();
        boolean same=expected==null?actual==null:actual!=null&&expected.name.equals(actual.name)&&
            expected.uid==actual.uid&&expected.gid==actual.gid&&expected.admin==actual.admin&&
            expected.passwordless==actual.passwordless&&expected.defaultUser==actual.defaultUser&&expected.home==actual.home;
        require(same,"Perfil administrativo alterado; confirme novamente.");
        require(actual==null||!actual.defaultUser||actual.admin,"A conta atual não possui privilégios administrativos");
    }
    private void requireNotHeld(String name)throws IOException{
        String status=nativeQuery("/usr/bin/dpkg-query","-W","-f=${db:Status-Want} ${db:Status-Status}",name).trim();
        require(status.equals("install installed")||status.equals("hold installed"),"Estado DPKG não confirmado para atualização");
        require(!status.equals("hold installed"),"Pacote retido pelo usuário; remova o hold explicitamente antes de atualizar");
    }
    private void compareApproved(PackageCatalogDialog.Detail expected,PackageCatalogDialog.Detail actual)throws IOException{
        if(expected==null)return;
        DebianAptPolicy.requireUnchanged(expected.installed,expected.candidate,expected.protectedPackage,
            actual.installed,actual.candidate,actual.protectedPackage);
        require(expected.upgradable==actual.upgradable,"Atualização disponível alterada; confirme novamente.");
    }
    private void revalidateDetail(String name,PackageCatalogDialog.Detail expected)throws IOException{
        require(name.equals(canonicalSelector(name)),"Identidade do pacote alterada; revise o plano");
        compareApproved(expected,detail(name));
    }
    public void revalidateOperation(OperationPlan plan)throws IOException{
        revalidateProfile(plan.profile);
        if(plan.snapshot!=null){
            account.packageQuery(30,DebianAptPolicy.check().toArray(new String[0]));
            revalidateDetail(plan.name,plan.snapshot);
            if(plan.action==DebianPackageJournal.Action.UPGRADE)requireNotHeld(plan.name);
        }
    }
    public DebianPackageJournal.Observation observe(DebianPackageJournal.Entry entry)throws IOException{
        if(entry.action==DebianPackageJournal.Action.LEGACY)return DebianPackageJournal.Observation.UNKNOWN;
        if(entry.name.isEmpty())return DebianPackageJournal.Observation.NOT_APPLICABLE;
        String data=account.root(30,"/usr/bin/env","LC_ALL=C","/usr/bin/dpkg-query","-W",
            "-f=${db:Status-Status}\\t${binary:Package}\\t${Architecture}\\t${Version}\\n");
        return DebianPackageJournal.observe(entry,data);
    }
    public void validateJournal(DebianPackageJournal journal,DebianPackageJournal.Entry entry,boolean recovery)throws IOException{
        // Native APT check owns its own locks. A later observation does not claim
        // atomic isolation against an independent shell command.
        account.packageQuery(30,DebianAptPolicy.check().toArray(new String[0]));
        DebianPackageJournal.Observation observed=observe(entry);
        account.packageQuery(30,DebianAptPolicy.check().toArray(new String[0]));
        require(observed==observe(entry),"Estado do pacote alterado durante a pós-verificação");
        if(recovery)journal.reconciled(entry.id,true,true,observed);
        else journal.validated(entry.id,true,true,observed);
    }
    private Map<String,String> checkedRemoval(String output,String name,String arch,
            Map<String,PackageCatalogDialog.Item> inventory,DebianAccount.Profile profile)throws IOException{
        Set<String> targets=DebianAptPolicy.removalTargets(output,arch,inventory.keySet());
        require(targets.contains(name),"O plano não inclui o pacote solicitado");
        Map<String,String> plan=new TreeMap<>();
        for(String target:targets){
            PackageCatalogDialog.Item item=inventory.get(target);
            require(item!=null&&item.installed!=null&&!item.protectedPackage,"Plano inclui pacote protegido: "+target);
            require(!(target.split(":",2)[0].equals("sudo")&&profile!=null&&profile.admin),"O sudo é necessário para a conta administrativa");
            plan.put(target,item.installed);
        }
        return plan;
    }
    @Override public PackageCatalogDialog.Detail removalPlan(String name,PackageCatalogDialog.Detail approved)throws IOException{
        require(approved!=null&&validPackage(name),"Selecione o pacote antes de remover");
        name=canonicalSelector(name);
        DebianAccount.Profile profile=account.current();revalidateProfile(profile);
        PackageCatalogDialog.Detail actual=detail(name);compareApproved(approved,actual);
        require(actual.installed!=null&&!actual.protectedPackage,"Pacote não instalado ou protegido");
        account.packageQuery(30,DebianAptPolicy.check().toArray(new String[0]));
        Map<String,PackageCatalogDialog.Item> inventory=installed();
        String arch=nativeArchitecture();
        String output=account.packageQuery(30,DebianAptPolicy.simulateRemoval(name).toArray(new String[0]));
        Map<String,String> plan=checkedRemoval(output,name,arch,inventory,profile);
        Map<String,PackageCatalogDialog.Item> after=installed();
        for(Map.Entry<String,String> item:plan.entrySet()){
            PackageCatalogDialog.Item now=after.get(item.getKey());
            require(now!=null&&!now.protectedPackage&&item.getValue().equals(now.installed),"Inventário alterado; revise o plano");
        }
        return new PackageCatalogDialog.Detail(actual.installed,actual.candidate,actual.policy,actual.protectedPackage,actual.upgradable,plan);
    }
    /** Output and stage from the actual background APT process. */
    public interface OperationLog {void update(String stage,String output);}
    static boolean singleRemoval(String output,String name){
        return DebianAptPolicy.singleRemoval(output,name);
    }
    public void changeInBackground(PackageCatalogDialog.Change change,String name,char[] secret,OperationLog log)throws IOException{
        if(!"com.terminal.elite.debian.audit".equals(context.getPackageName())){
            Arrays.fill(secret,'\0');throw new IOException("A operação exige o proprietário do journal APT");
        }
        changeInBackground(change,name,secret,log,null);
    }
    public void changeInBackground(PackageCatalogDialog.Change change,String name,char[] secret,OperationLog log,DebianPackageJournal journal)throws IOException{
        changeInBackground(change,name,secret,log,journal,null);
    }
    public void changeInBackground(PackageCatalogDialog.Change change,String name,char[] secret,OperationLog log,DebianPackageJournal journal,PackageCatalogDialog.Detail approvedDetail)throws IOException{
        if(journal==null&&!"com.terminal.elite.debian.audit".equals(context.getPackageName())){
            Arrays.fill(secret,'\0');throw new IOException("Journal APT obrigatório");
        }
        DebianPackageJournal.Entry entry=null;
        boolean completed=false;
        boolean installing=change==PackageCatalogDialog.Change.INSTALL;
        boolean upgrading=change==PackageCatalogDialog.Change.UPGRADE;
        boolean refreshing=change==PackageCatalogDialog.Change.REFRESH;
        boolean removing=change==PackageCatalogDialog.Change.REMOVE;
        boolean recovering=change==PackageCatalogDialog.Change.RECOVER;boolean checking=change==PackageCatalogDialog.Change.CHECK;boolean linkedRecovery=false;
        Map<String,String> removalApproval=Collections.emptyMap();
        Map<String,PackageCatalogDialog.Item> removalInventory=Collections.emptyMap();
        String action=installing?"instalação":upgrading?"atualização":refreshing?"sincronização dos índices":recovering?"recuperação":checking?"verificação":"remoção";
        Process process=null;byte[] password=null;java.io.Reader output=null;
        java.util.concurrent.ScheduledExecutorService deadline=java.util.concurrent.Executors.newSingleThreadScheduledExecutor();
        java.util.concurrent.atomic.AtomicBoolean decision=new java.util.concurrent.atomic.AtomicBoolean(false);
        java.util.concurrent.atomic.AtomicBoolean expired=new java.util.concurrent.atomic.AtomicBoolean(false);
        try{
            require(change!=null,"Operação APT inválida");
            DebianAccount.Profile profile=account.current();
            require(profile==null||!profile.defaultUser||profile.admin,"A conta atual não possui privilégios administrativos");
            PackageCatalogDialog.Detail d=null;
            if(refreshing||recovering||checking){
                require("".equals(name)&&approvedDetail==null,"Plano APT inválido");
                if(refreshing)account.network();
            }else{
                require(validPackage(name),"Nome de pacote inválido");
                name=canonicalSelector(name);
                d=detail(name);
                compareApproved(approvedDetail,d);
                if(installing||upgrading){
                    require(d.candidate!=null,"Nenhuma versão candidata disponível; atualize os índices");
                    if(upgrading){
                        require(approvedDetail!=null,"Confirme a versão candidata antes de atualizar");
                        require(d.installed!=null&&d.upgradable,"Nenhuma atualização individual disponível");
                        requireNotHeld(name);
                    }else require(d.installed==null,"Pacote já instalado");
                    account.network();
                }else{
                    require(d.installed!=null&&!d.protectedPackage,"Pacote não instalado ou protegido");
                    require(!("sudo".equals(name)&&profile!=null&&profile.admin),"O sudo é necessário para a conta administrativa");
                }
            }
            if(!recovering&&!checking){
                require(nativeQuery("/usr/bin/dpkg","--audit").trim().isEmpty(),"DPKG requer recuperação antes da "+action);
                account.packageQuery(30,DebianAptPolicy.check().toArray(new String[0]));
            }else if(recovering){
                try(DebianEnvironment.PackageUpdateGuard guard=environment.guardPackageTransactions()){guard.requireHeld();}
            }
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
            command.addAll(checking?DebianAptPolicy.check(true):recovering?DebianAptPolicy.recover(true):refreshing?DebianAptPolicy.refresh(true):removing?DebianAptPolicy.remove(name,true):
                DebianAptPolicy.install(name,d.candidate,upgrading,true));
            log.update(password!=null?"Autenticando conta administrativa":removing?"Aguardando plano real do APT":
                refreshing?"Sincronizando índices APT":recovering?"Recuperando DPKG e dependências":checking?"Verificando DPKG e dependências":upgrading?"Atualizando pacote":"Instalando pacote","");
            ProcessBuilder launch=account.command(personal?profile.uid+":"+profile.gid:"0:0",personal?profile.guestHome():"/root",
                command.toArray(new String[0]));
            revalidateProfile(profile);
            if(!refreshing&&!recovering&&!checking){
                revalidateDetail(name,d);
                if(upgrading)requireNotHeld(name);
            }
            String nativeArch=removing?nativeArchitecture():null;
            if(removing){
                removalInventory=installed();
                if(approvedDetail!=null&&!approvedDetail.removalPlan.isEmpty()){
                    PackageCatalogDialog.Detail fresh=removalPlan(name,approvedDetail);
                    require(fresh.removalPlan.equals(approvedDetail.removalPlan),"Plano de remoção alterado; confirme novamente");
                    removalApproval=fresh.removalPlan;
                    removalInventory=installed();
                    for(Map.Entry<String,String> item:removalApproval.entrySet()){
                        PackageCatalogDialog.Item current=removalInventory.get(item.getKey());
                        require(current!=null&&!current.protectedPackage&&item.getValue().equals(current.installed),"Plano alterado; confirme novamente");
                    }
                }else{
                    require("com.terminal.elite.debian.audit".equals(context.getPackageName()),"Confirme o plano de remoção antes de executar");
                    removalApproval=Collections.singletonMap(name,d.installed);
                }
            }
            if(journal!=null&&!checking){
                DebianPackageJournal.Entry pendingEntry=recovering?journal.current():null;
                if(pendingEntry!=null&&pendingEntry.unresolved()){
                    entry=pendingEntry;linkedRecovery=true;
                    journal.pending(entry.id);journal.recovering(entry.id);
                }else{
                    entry=removing?journal.beginRemoval(name,value(d.installed),removalApproval):
                        journal.begin(DebianPackageJournal.Action.valueOf(change.name()),
                            name,d==null?"":value(d.installed),d==null?"":value(d.candidate));
                    journal.authorize(entry.id);journal.running(entry.id);
                }
            }
            process=launch.start();
            output=new java.io.InputStreamReader(process.getInputStream(),java.nio.charset.StandardCharsets.UTF_8);
            final Process pending=process;
            // Only expire the pre-confirmation phase; never kill a running DPKG transaction on a timer.
            if(removing)deadline.schedule(()->{if(decision.compareAndSet(false,true)){
                expired.set(true);
                // Refuse by closing input; never signal a package process.
                try{pending.getOutputStream().close();}catch(IOException ignored){}
            }},60,java.util.concurrent.TimeUnit.SECONDS);
            boolean approved=false,answered=false;
            int authPrompts=0;
            StringBuilder prefix=new StringBuilder(),chunk=new StringBuilder(),diagnostic=new StringBuilder();
            try(java.io.OutputStream input=process.getOutputStream()){
                if(password!=null){input.write(password);input.flush();Arrays.fill(password,(byte)0);}
                if(!removing)closeAptInput(input);
                for(int ch;(ch=output.read())!=-1;){
                    char c=(char)ch;if(c=='\r')c='\n';
                    if(c!='\n'&&c!='\t'&&Character.isISOControl(c))continue;
                    chunk.append(c);diagnostic.append(c);
                    if(diagnostic.length()>65536)diagnostic.delete(0,4096);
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
                        if(removing&&(prefix.length()>=65536||(prefix.length()>=5&&prefix.substring(prefix.length()-5).equals("[Y/n]")))){
                            boolean matches=false;
                            if(prefix.length()<65536){
                                try{matches=checkedRemoval(prefix.toString(),name,nativeArch,removalInventory,profile).equals(removalApproval);}
                                catch(IOException|RuntimeException invalid){log.update(null,"Plano real recusado: "+invalid.getMessage()+"\n");}
                            }
                            approved=decision.compareAndSet(false,true)&&matches;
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
            if(entry!=null){if(linkedRecovery)journal.recoveryExited(entry.id,code);else journal.exited(entry.id,code);}
            if(removing&&answered&&!approved)throw new IOException("Plano real diferente do aprovado. Remoção recusada; verifique o estado e recupere se houver pendência.");
            require(!expired.get(),"Tempo limite antes da confirmação do APT. Nenhuma remoção foi autorizada.");
            require(code==0,DebianAptPolicy.failureMessage(code,diagnostic.toString()));
            if(checking){log.update("Verificação concluída","\nDPKG e dependências verificados (código 0). Nenhuma recuperação executada.\n");completed=true;return;}
            if(removing)require(approved,"Plano de remoção não confirmado. Verifique o inventário DPKG.");
            log.update("Validando DPKG e dependências","");
            require(nativeQuery("/usr/bin/dpkg","--audit").trim().isEmpty(),"DPKG requer recuperação após a "+action);
            log.update(null,account.packageQuery(30,DebianAptPolicy.check().toArray(new String[0]))+"\n");
            if(installing||upgrading){
                String status=nativeQuery("/usr/bin/dpkg-query","-W","-f=${db:Status-Status} ${Version}","--",name);
                require(status.trim().equals("installed "+d.candidate),"O DPKG não confirmou a versão instalada");
            }else if(removing){
                Map<String,PackageCatalogDialog.Item> after=installed();
                for(String target:removalApproval.keySet())require(!after.containsKey(target),"Pacote ainda instalado: "+target);
                for(Map.Entry<String,PackageCatalogDialog.Item> item:removalInventory.entrySet()){
                    if(removalApproval.containsKey(item.getKey()))continue;
                    PackageCatalogDialog.Item current=after.get(item.getKey());
                    require(current!=null&&Objects.equals(current.installed,item.getValue().installed),"Inventário fora do plano alterado: "+item.getKey());
                }
                require(after.size()==removalInventory.size()-removalApproval.size(),"Inventário fora do plano alterado");
            }
            else if(refreshing){
                int[] counts=DebianAptPolicy.indexCounts(nativeQuery(DebianAptPolicy.indexInventory()));
                require(counts[0]>0,"Nenhum índice de pacotes localizado após a sincronização");
            }
            if(entry!=null)validateJournal(journal,entry,linkedRecovery);
            completed=true;
        }catch(InterruptedException e){Thread.currentThread().interrupt();throw new IOException("Operação interrompida; verifique o DPKG",e);}
        catch(IOException e){if(expired.get())throw new IOException("Tempo limite antes da confirmação do APT. Nenhuma remoção foi autorizada.",e);throw e;}
        finally{deadline.shutdownNow();Arrays.fill(secret,'\0');if(password!=null)Arrays.fill(password,(byte)0);
            // Keep stdout open until drain/exit even after a logging or input
            // error. Closing it early could deliver SIGPIPE to the child.
            boolean interrupted=Thread.interrupted();
            try{
                if(process!=null){
                    try{DebianAptPolicy.awaitOwnedProcess(process,output);}
                    catch(IOException ignored){/* process exit still observed below */}
                }
                if(entry!=null&&!completed){
                    DebianPackageJournal.Entry state=journal.current();
                    if(state!=null&&state.id.equals(entry.id)&&state.unresolved()){
                        if(process!=null&&!process.isAlive()){
                            if(state.phase==DebianPackageJournal.Phase.RUNNING)journal.exited(entry.id,process.exitValue());
                            else if(state.phase==DebianPackageJournal.Phase.RECOVERING)journal.recoveryExited(entry.id,process.exitValue());
                        }
                        journal.pending(entry.id);
                    }
                }
            }finally{
                if(output!=null)try{output.close();}catch(IOException ignored){}
                if(interrupted)Thread.currentThread().interrupt();
            }
        }
    }

    private static void closeAptInput(java.io.OutputStream input)throws IOException{input.close();}
    public boolean canManage()throws IOException{
        DebianAccount.Profile p=account.current();return p==null||!p.defaultUser||p.admin;
    }
    public String[] operation(String action,String name,DebianAccount.Profile profile)throws IOException{
        return prepareOperation(action,name,profile).argv;
    }
    public OperationPlan prepareOperation(String action,String name,DebianAccount.Profile profile)throws IOException{
        return prepareOperation(action,name,profile,null);
    }
    public OperationPlan prepareOperation(String action,String name,DebianAccount.Profile profile,PackageCatalogDialog.Detail approved)throws IOException{
        String previous="",candidate="";
        PackageCatalogDialog.Detail snapshot=null;
        require(profile==null||!profile.defaultUser||profile.admin,"A conta atual não possui privilégios administrativos");
        List<String> command=new ArrayList<>();
        switch(action){
            case "refresh":account.network();command.addAll(DebianAptPolicy.refresh());break;
            case "check":command.addAll(DebianAptPolicy.check());break;
            case "recover":command.addAll(DebianAptPolicy.recover());break;
            case "install":case "upgrade":case "remove":
                require(validPackage(name),"Nome de pacote inválido");
                name=canonicalSelector(name);
                PackageCatalogDialog.Detail d=detail(name);
                compareApproved(approved,d);
                snapshot=d;
                previous=value(d.installed);candidate="remove".equals(action)?"":value(d.candidate);
                if("remove".equals(action)){
                    require(d.installed!=null&&!d.protectedPackage,"Pacote não instalado ou protegido");
                    command.addAll(DebianAptPolicy.remove(name,false));
                }else{
                    require(d.candidate!=null,"Nenhuma versão candidata disponível; atualize os índices");
                    if("upgrade".equals(action)){
                        require(d.upgradable,"Nenhuma atualização individual disponível");
                        requireNotHeld(name);
                    }
                    if("install".equals(action))require(d.installed==null,"Pacote já instalado");
                    account.network();
                    command.addAll(DebianAptPolicy.install(name,d.candidate,"upgrade".equals(action),false));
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
        DebianPackageJournal.Action kind="check".equals(action)?null:
            DebianPackageJournal.Action.valueOf(action.toUpperCase(Locale.ROOT));
        return new OperationPlan(kind,name,previous,candidate,argv.toArray(new String[0]),snapshot,profile);
    }
}
