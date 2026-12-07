package com.terminal.elite.debian.test;
import android.app.Application;
import android.content.Intent;
import android.os.Build;
import com.terminal.elite.debian.DebianEnvironment;
import com.terminal.elite.debian.DebianAccount;
import com.terminal.elite.debian.DebianRemote;
import com.terminal.elite.debian.DebianPackages;
import com.terminal.elite.debian.DebianPackageJournal;
import com.terminal.elite.debian.DebianConnections;
import com.terminal.elite.engine.SessionRegistry;
import java.io.*;
import java.util.HashMap;
import java.util.Map;

public final class DebianTestApplication extends Application implements androidx.work.Configuration.Provider {
    @Override public androidx.work.Configuration getWorkManagerConfiguration(){
        return new androidx.work.Configuration.Builder().setMinimumLoggingLevel(android.util.Log.WARN).build();
    }
    @Override public void onCreate(){
        super.onCreate();
        if(com.terminal.elite.debian.update.ReleaseManifest.PACKAGE.equals(getPackageName()))
            com.terminal.elite.debian.update.UpdateScheduler.sync(this,updates().automatic());
    }
    private final SessionRegistry registry=new SessionRegistry();
    private com.terminal.elite.debian.update.ReleaseRepository releaseRepository;
    private com.terminal.elite.debian.update.UpdateCoordinator updateCoordinator;
    public synchronized com.terminal.elite.debian.update.UpdateCoordinator updates(){
        if(updateCoordinator==null)updateCoordinator=new com.terminal.elite.debian.update.UpdateCoordinator(this,releases());
        return updateCoordinator;
    }
    public synchronized com.terminal.elite.debian.update.ReleaseRepository releases(){
        if(releaseRepository==null)releaseRepository=new com.terminal.elite.debian.update.ReleaseRepository(this);
        return releaseRepository;
    }

    private final Map<Long,String> paths=new HashMap<>();
    private SessionRegistry.Entry packageOperation;
    private DebianPackageJournal packageJournal;
    private String terminalPackageStatus;
    private synchronized DebianPackageJournal journal()throws IOException{
        if(packageJournal==null)packageJournal=new DebianPackageJournal(getFilesDir().getCanonicalFile(),dir->{
            java.io.FileDescriptor fd=null;
            try{
                fd=android.system.Os.open(dir.toString(),android.system.OsConstants.O_RDONLY|
                    android.system.OsConstants.O_NOFOLLOW|android.system.OsConstants.O_CLOEXEC,0);
                if(!android.system.OsConstants.S_ISDIR(android.system.Os.fstat(fd).st_mode))
                    throw new IOException("Descritor do journal não é um diretório");
                android.system.Os.fsync(fd);
            }catch(android.system.ErrnoException e){throw new IOException("Não foi possível sincronizar o journal APT",e);}
            finally{if(fd!=null)try{android.system.Os.close(fd);}catch(android.system.ErrnoException e){throw new IOException("Não foi possível fechar o journal APT",e);}}
        });
        return packageJournal;
    }
    private boolean legacyPending(){return getSharedPreferences("elite-package-removal",MODE_PRIVATE).getBoolean("pending",false);}
    private DebianPackageJournal.Entry pendingPackage()throws IOException{
        DebianPackageJournal j=journal();
        DebianPackageJournal.Entry entry=j.current();
        if(legacyPending()&&(entry==null||!entry.unresolved()))entry=j.importLegacyPending();
        return entry!=null&&entry.unresolved()?entry:null;
    }
    private void requireNoPendingPackage()throws IOException{
        if(pendingPackage()!=null)throw new IOException("Operação APT pendente. Use Verificar e Recuperar antes de outra alteração.");
    }
    private void clearLegacyAfterRecovery()throws IOException{
        if(legacyPending()&&!getSharedPreferences("elite-package-removal",MODE_PRIVATE).edit().remove("pending").commit())
            throw new IOException("Recuperação registrada, mas marcador antigo não confirmado");
    }
    // Track only checks launched by the central, by immutable session ID.
    private final Map<Long,Long> checkReturns=new HashMap<>();
    public synchronized String finishSuccessfulChecks(){
        boolean completed=false;
        java.util.Iterator<Map.Entry<Long,Long>> it=checkReturns.entrySet().iterator();
        while(it.hasNext()){
            Map.Entry<Long,Long> check=it.next();
            SessionRegistry.Entry entry=registry.get(check.getKey());
            if(entry==null){it.remove();continue;}
            if(!entry.controller().isTerminated())continue;
            it.remove();
            if(!Integer.valueOf(0).equals(entry.controller().exitCode()))continue;
            boolean selected=registry.selectedId()==entry.id();
            if(registry.remove(entry.id())){
                paths.remove(entry.id());
                if(selected&&registry.get(check.getValue())!=null)registry.select(check.getValue());
                completed=true;
            }
        }
        return completed?"Verificação concluída com sucesso.":null;
    }
    public synchronized DebianPackages packages()throws IOException{return new DebianPackages(this,prepare(),account(),()->journal().lastValidatedRefresh());}
    public synchronized String packageStatus(){
        com.terminal.elite.product.PackageCatalogDialog.ChangeState background=changeState;
        if(background!=null){background=changeState();return background==null?null:background.stage;}
        if(terminalPackageStatus!=null)return terminalPackageStatus;
        if(packageOperation==null){background=changeState();return background==null?null:background.stage;}
        com.terminal.elite.engine.SessionController c=packageOperation.controller();
        if(c.isTerminated()){
            com.terminal.elite.product.PackageCatalogDialog.ChangeState pending=changeState();
            String result="Última operação: "+(c.exitCode()==null?"interrompida":c.exitCode()==0?"concluída (código 0)":"falha (código "+c.exitCode()+")");
            return pending==null?result:result+". "+pending.stage;
        }
        return "Operação APT em execução. Consulte a sessão.";
    }
    private volatile boolean updateFrozen;
    public boolean updateFrozen(){return updateFrozen;}
    private void requireUnfrozen()throws IOException{if(updateFrozen)throw new IOException("Atualização em preparação; aguarde ou cancele.");}
    public void quiesceForUpdate()throws IOException{
        synchronized(this){
            requireUnfrozen();
            if(packagePreparing||(packageOperation!=null&&!packageOperation.controller().isTerminated())
                ||(accountWork!=null&&!accountWork.success&&!accountWork.failed)||(setupState!=null&&setupState.running()))
                throw new IOException("Conclua as operações críticas antes de atualizar.");
            requireNoPendingPackage();
            // Explicit update consent permits closing normal sessions. The package
            // transaction guard below refuses closure while APT/DPKG owns a lock.
            updateFrozen=true;
        }
        try{
            DebianEnvironment environment=prepare();
            try(DebianEnvironment.PackageUpdateGuard guard=environment.guardPackageTransactions()){
                guard.requireHeld();
                for(SessionRegistry.Entry entry:registry.entries())registry.remove(entry.id());
                synchronized(this){paths.clear();sessionKinds.clear();shellSessions.clear();initialized=false;}
                long until=android.os.SystemClock.elapsedRealtime()+15000;
                while(registry.activeWorkers()!=0&&android.os.SystemClock.elapsedRealtime()<until)Thread.sleep(100);
                if(registry.activeWorkers()!=0)throw new IOException("Sessões ainda em encerramento");
                remoteWorker.submit(()->{DebianRemote r=remote;if(r!=null)r.stop();}).get(20,java.util.concurrent.TimeUnit.SECONDS);
                DebianRemote r=remote;if(r!=null&&r.running())throw new IOException("Servidor SSH ainda ativo");
            }
            environment.verifyUpdateHealth(this);
        }catch(InterruptedException e){Thread.currentThread().interrupt();updateFrozen=false;throw new IOException("Preparação interrompida",e);}
        catch(java.util.concurrent.ExecutionException|java.util.concurrent.TimeoutException|IOException|RuntimeException e){
            updateFrozen=false;throw new IOException("Não foi possível preparar o ambiente para atualização",e);
        }
    }
    public synchronized void releaseUpdateFreeze(){updateFrozen=false;autoAttempted=false;}

    private volatile com.terminal.elite.product.PackageCatalogDialog.ChangeState changeState;
    public com.terminal.elite.product.PackageCatalogDialog.ChangeState changeState(){
        com.terminal.elite.product.PackageCatalogDialog.ChangeState current=changeState;
        if(current!=null&&current.running)return current;
        // A live owner is not an interrupted transaction. Keep the PTY
        // status in packageStatus rather than opening a background modal.
        if(packageOperationActive())return current;
        {
            try{
                DebianPackageJournal.Entry entry=journal().current();
                if(legacyPending()||(entry!=null&&entry.unresolved()))
                    return new com.terminal.elite.product.PackageCatalogDialog.ChangeState(false,false,
                        (current==null?"":current.stage+"\n")+"Operação APT pendente. Verifique o DPKG e use Recuperar.",current==null?"":current.logs);
            }catch(IOException|RuntimeException e){
                return new com.terminal.elite.product.PackageCatalogDialog.ChangeState(false,false,
                    "Registro APT indisponível. Alterações bloqueadas até diagnóstico.","");
            }
        }
        return current;
    }
    public boolean packagePasswordRequired()throws IOException{
        DebianAccount.Profile p=account().current();return p!=null&&p.defaultUser&&!p.passwordless;
    }
    public synchronized void startBackgroundChange(com.terminal.elite.product.PackageCatalogDialog.Change change,String name,char[] secret)throws IOException{
        startBackgroundChange(change,name,secret,null);
    }
    public synchronized void startBackgroundChange(com.terminal.elite.product.PackageCatalogDialog.Change change,String name,char[] secret,
            com.terminal.elite.product.PackageCatalogDialog.Detail approved)throws IOException{
        try{
            if(change==null)throw new IOException("Operação APT inválida");
            final String preparing,success;
            switch(change){
                case INSTALL:preparing="Preparando instalação de "+name;success="Instalação validada";break;
                case REMOVE:preparing="Preparando remoção de "+name;success="Remoção validada";break;
                case UPGRADE:preparing="Preparando atualização de "+name;success="Atualização validada";break;
                case REFRESH:preparing="Preparando sincronização dos índices APT";success="Índices APT atualizados e validados";break;
                case RECOVER:preparing="Preparando recuperação APT/DPKG";success="Recuperação validada; consulte o estado dos pacotes";break;
                case CHECK:preparing="Preparando verificação APT/DPKG";success="Verificação concluída: DPKG e dependências íntegros (código 0)";break;
                default:throw new IOException("Operação APT inválida");
            }
            requireUnfrozen();
            requireAccountStable();
            if(packageOperationActive())
                throw new IOException("Já existe uma operação APT nesta central");
            if(change==com.terminal.elite.product.PackageCatalogDialog.Change.RECOVER)pendingPackage();
            else if(change!=com.terminal.elite.product.PackageCatalogDialog.Change.CHECK)requireNoPendingPackage();
            terminalPackageStatus=null;
            packagePreparing=true;
            changeState=new com.terminal.elite.product.PackageCatalogDialog.ChangeState(true,false,preparing,"");
            Thread worker=new Thread(()->{
                try{
                    packages().changeInBackground(change,name,secret,(stage,output)->{
                        com.terminal.elite.product.PackageCatalogDialog.ChangeState previous=changeState;
                        String logs=previous.logs+output;
                        if(logs.length()>32768)logs=logs.substring(logs.length()-32768);
                        changeState=new com.terminal.elite.product.PackageCatalogDialog.ChangeState(true,false,stage==null?previous.stage:stage,logs);
                    },journal(),approved);
                    if(change==com.terminal.elite.product.PackageCatalogDialog.Change.RECOVER)clearLegacyAfterRecovery();
                    synchronized(this){packagePreparing=false;changeState=new com.terminal.elite.product.PackageCatalogDialog.ChangeState(false,true,success,changeState.logs);}
                }catch(IOException|RuntimeException e){
                    synchronized(this){packagePreparing=false;changeState=new com.terminal.elite.product.PackageCatalogDialog.ChangeState(false,false,
                        "Falha: "+(e.getMessage()==null?e.getClass().getSimpleName():e.getMessage()),changeState.logs);}
                }finally{java.util.Arrays.fill(secret,'\0');}
            },"elite-apt-background");
            try{worker.start();}catch(RuntimeException e){
                packagePreparing=false;
                changeState=new com.terminal.elite.product.PackageCatalogDialog.ChangeState(false,false,"Falha ao iniciar operação APT","");
                throw e;
            }
        }catch(IOException|RuntimeException e){java.util.Arrays.fill(secret,'\0');throw e;}
    }

    private boolean packagePreparing;
    private boolean accountOperationActive(){return accountWork!=null&&!accountWork.success&&!accountWork.failed;}
    private void requireAccountStable()throws IOException{
        if(accountOperationActive())throw new IOException("Conclua a configuração da conta antes de operar o APT.");
    }
    public synchronized boolean packageOperationActive(){
        return packagePreparing||(packageOperation!=null&&!packageOperation.controller().isTerminated());
    }
    public void startPackageOperation(String action,String name)throws IOException{
        startPackageOperation(action,name,null);
    }
    public void startPackageOperation(String action,String name,com.terminal.elite.product.PackageCatalogDialog.Detail approved)throws IOException{
        if("remove".equals(action))throw new IOException("Use a remoção em segundo plano da central");
        synchronized(this){
            requireUnfrozen();
            requireAccountStable();
            if(packageOperationActive())throw new IOException("Já existe uma operação APT nesta central");
            packagePreparing=true;
            changeState=null;terminalPackageStatus=null;
        }
        DebianPackageJournal.Entry record=null;
        boolean recovering=false,watching=false;
        try{
            DebianPackageJournal.Entry pending=null;
            boolean check="check".equals(action);
            if(!check){
                pending=pendingPackage();
                if(pending!=null&&!"recover".equals(action))throw new IOException("Operação APT pendente. Verifique e recupere antes de continuar.");
            }
            DebianEnvironment r=prepare();DebianAccount.Profile profile=account().current();
            DebianPackages service=packages();
            DebianPackages.OperationPlan plan=service.prepareOperation(action,name,profile,approved);
            String[] args=plan.argv;
            String cwd=r.interactive(this,null,profile).cwd;
            service.revalidateOperation(plan);
            if(!check){
                if("recover".equals(action)){
                    try(DebianEnvironment.PackageUpdateGuard guard=r.guardPackageTransactions()){guard.requireHeld();}
                }
                if(pending!=null){
                    record=pending;recovering=true;
                    journal().pending(record.id);journal().recovering(record.id);
                }else{
                    record=journal().begin(plan.action,plan.name,plan.previous,plan.candidate);
                    journal().authorize(record.id);journal().running(record.id);
                }
            }
            synchronized(this){
                if(Thread.currentThread().isInterrupted())throw new IOException("Preparação interrompida");
                long previous=registry.selectedId();
                final java.util.concurrent.CountDownLatch launched=new java.util.concurrent.CountDownLatch(1);
                final SessionRegistry.Entry[] owned={null};
                if(record!=null){
                    final DebianPackageJournal.Entry registered=record;
                    final boolean recovery=recovering;
                    // Start the owner before any native launch. A failed Thread.start()
                    // must never leave a running transaction without a watcher.
                    new Thread(()->{
                        boolean interrupted=false;
                        for(;;)try{launched.await();break;}catch(InterruptedException e){interrupted=true;}
                        try{
                            if(owned[0]!=null)finishPackageOperation(owned[0],registered,recovery,service);
                        }finally{if(interrupted)Thread.currentThread().interrupt();}
                    },"elite-apt-journal-owner").start();
                }
                try{
                    packageOperation=registry.create("APT — "+(name.isEmpty()?action:name),r.executable(),args,r.environment(),r.work().getPath(),24,80);
                    if(record!=null){
                        owned[0]=packageOperation;watching=true;
                        terminalPackageStatus="Operação APT em execução. Consulte a sessão.";
                    }
                    paths.put(packageOperation.id(),cwd);
                    checkReturns.keySet().removeIf(id->registry.get(id)==null);
                    if("check".equals(action))checkReturns.put(packageOperation.id(),previous);
                }finally{launched.countDown();}
            }
        }finally{
            if(!watching){
                try{if(record!=null)journal().pending(record.id);}
                finally{synchronized(this){packagePreparing=false;}}
            }
        }
    }
    private void finishPackageOperation(SessionRegistry.Entry operation,DebianPackageJournal.Entry record,
            boolean recovery,DebianPackages service){
        boolean interrupted=false;
        String status="Última operação: falha ou interrupção APT. Verifique e recupere.";
        try{
            while(!operation.controller().isTerminated()){
                try{operation.controller().awaitTermination(1000);}
                catch(InterruptedException e){interrupted=true;}
            }
            Integer code=operation.controller().exitCode();
            if(code==null){journal().pending(record.id);return;}
            if(recovery)journal().recoveryExited(record.id,code);else journal().exited(record.id,code);
            if(code!=0){status="Última operação: falha APT (código "+code+"). Consulte a saída da sessão, verifique e recupere.";return;}
            service.validateJournal(journal(),record,recovery);
            if(recovery)clearLegacyAfterRecovery();
            status=recovery?"Recuperação validada (código 0); consulte o estado atual do pacote.":"Última operação concluída (código 0), integridade validada.";
        }catch(IOException|RuntimeException e){
            status="Última operação: falha na validação APT: "+(e.getMessage()==null?"registro pendente":e.getMessage());
            try{
                DebianPackageJournal.Entry current=journal().current();
                if(current!=null&&current.id.equals(record.id)&&current.unresolved())journal().pending(record.id);
            }catch(IOException|RuntimeException ignored){}
        }finally{
            synchronized(this){terminalPackageStatus=status;packagePreparing=false;}
            if(interrupted)Thread.currentThread().interrupt();
        }
    }
    private DebianConnections connections;
    private final Map<Long,String> sessionKinds=new HashMap<>();
    private final java.util.Set<Long> shellSessions=new java.util.HashSet<>();
    public synchronized DebianConnections connections()throws IOException{
        if(connections==null)connections=new DebianConnections(this,prepare(),account());return connections;
    }
    public SessionRegistry.Entry connect(DebianConnections.Favorite favorite)throws IOException{
        DebianEnvironment r=prepare();DebianConnections.ClientLaunch launch=connections().launch(favorite);
        synchronized(this){
            requireUnfrozen();
            SessionRegistry.Entry e=registry.create(launch.protocol+" — "+favorite.label,r.executable(),launch.argv,r.environment(),r.work().getPath(),24,80);
            paths.put(e.id(),launch.cwd);sessionKinds.put(e.id(),launch.protocol+" • "+launch.endpoint);
            trackShell(e);
            sessionKinds.keySet().removeIf(id->registry.get(id)==null);
            return e;
        }
    }
    public synchronized String sessionKind(SessionRegistry.Entry e){return sessionKinds.getOrDefault(e.id(),"bash");}
    private DebianEnvironment runtime;
    private DebianAccount account;
    private DebianRemote remote;
    private boolean exerciseWizard;
    private boolean autoAttempted;
    private final java.util.concurrent.ExecutorService remoteWorker=java.util.concurrent.Executors.newSingleThreadExecutor(r->{Thread t=new Thread(r,"elite-ssh-operations");t.setDaemon(true);return t;});
    synchronized void remoteOperation(Runnable task){if(!updateFrozen)remoteWorker.execute(task);}
    private volatile AccountWork accountWork;
    public static final class AccountWork {
        public final int done;public final String text;public final boolean success,failed;
        AccountWork(int n,String t,boolean ok,boolean err){done=n;text=t;success=ok;failed=err;}
    }
    AccountWork accountWork(){return accountWork;}
    void exerciseWizard(){exerciseWizard=true;}
    boolean needsAccountWizard()throws IOException{
        return (!instrumentationMode||exerciseWizard)&&
            (account().current()==null||!getSharedPreferences("elite-wizard",MODE_PRIVATE).getBoolean("complete",false));
    }
    public synchronized DebianAccount account()throws IOException{
        if(account==null)account=new DebianAccount(this,prepare());return account;
    }
    public synchronized DebianRemote remote()throws IOException{
        if(remote==null)remote=new DebianRemote(this,prepare(),account());return remote;
    }
    public synchronized void clearAccountWork(){if(accountWork!=null&&(accountWork.success||accountWork.failed))accountWork=null;}
    public synchronized void applyAccount(String name,char[] secret,boolean admin,boolean passwordless,boolean standard,boolean home,DebianRemote.Options options){
        if(updateFrozen||accountOperationActive()||packageOperationActive()){
            java.util.Arrays.fill(secret,'\0');
            if(!accountOperationActive())accountWork=new AccountWork(0,"Conclua a atualização ou operação APT antes de alterar a conta.",false,true);
            return;
        }
        accountWork=new AccountWork(0,"Preparando configuração",false,false);
        new Thread(()->{
            try{
                // Editing a completed profile must not invalidate its startup
                // marker if an optional remote configuration later fails.
                boolean completed=getSharedPreferences("elite-wizard",MODE_PRIVATE).getBoolean("complete",false)&&account().current()!=null;
                if(!completed&&!getSharedPreferences("elite-wizard",MODE_PRIVATE).edit().putBoolean("complete",false).commit())throw new IOException("Não foi possível registrar a configuração");
                DebianAccount.Profile profile=account().apply(name,secret,admin,passwordless,standard,home,(n,t)->accountWork=new AccountWork(n,t,false,false));
                accountWork=new AccountWork(5,"Configurando acesso remoto",false,false);
                remote().configure(profile,options);
                accountWork=new AccountWork(6,"Validando preferências",false,false);
                if(account().current()==null)throw new IOException("Conta não validada");
                if(!getSharedPreferences("elite-wizard",MODE_PRIVATE).edit().putBoolean("complete",true).commit())throw new IOException("Não foi possível concluir configuração");
                accountWork=new AccountWork(7,"Usuário: "+profile.name+"\nUsuário padrão: "+(profile.defaultUser?profile.name:"root")+"\nDiretório inicial: "+(profile.home?(profile.defaultUser?profile.guestHome():"/root"):"/")+"\nSSH/SFTP: "+(options.enabled?"Configurado":"Desativado"),true,false);
            }catch(IOException|RuntimeException e){accountWork=new AccountWork(0,e.getMessage()==null?"Falha na configuração":e.getMessage(),false,true);}
            finally{java.util.Arrays.fill(secret,'\0');}
        },"elite-account-setup").start();
    }
    public File sessionHome()throws IOException{return prepare().sessionHome(account().current());}
    public void startRemoteIfSelected(){
        if(autoAttempted||(instrumentationMode&&!exerciseWizard))return;autoAttempted=true;
        remoteOperation(()->{try{DebianAccount.Profile p=account().current();DebianRemote.Options o=remote().options();if(p!=null&&o.enabled&&o.autostart)remote().start(p);}
        catch(IOException|RuntimeException e){android.util.Log.w("EliteDebian","SSH não iniciou");}});
    }
    public void stopRemote(){
        autoAttempted=false;DebianRemote r=remote;if(r!=null)remoteOperation(()->{try{r.stop();}catch(IllegalStateException e){android.util.Log.w("EliteDebian","Encerramento SSH não confirmado");}});
    }
    private boolean initialized;
    private boolean instrumentationMode;
    void setInstrumentationMode(){instrumentationMode=true;}
    boolean instrumentationMode(){return instrumentationMode;}
    public DebianEnvironment prepare()throws IOException{return prepare((done,detail)->{});}
    public static final class SetupState {
        final int done;final String detail;final boolean success,failed;
        SetupState(int done,String detail,boolean success,boolean failed){
            this.done=done;this.detail=detail;this.success=success;this.failed=failed;
        }
        boolean running(){return !success&&!failed;}
    }
    private final Object setupLock=new Object();
    private volatile SetupState setupState;
    SetupState setupState(){return setupState;}
    void startPreparation(boolean consent,boolean retry){
        synchronized(setupLock){
            SetupState previous=setupState;
            if(previous!=null&&(previous.running()||!retry))return;
            boolean interrupted=DebianEnvironment.interruptedPreparation(this);
            setupState=new SetupState(0,interrupted?"Preparação anterior interrompida; verificando uma nova tentativa":
                "Verificando espaço e infraestrutura Android",false,false);
            new Thread(()->{
                try{
                    if(consent&&DebianEnvironment.needsLegacyConsent(this)){
                        setupState=new SetupState(0,"Verificando backup privado do ambiente anterior",false,false);
                        DebianEnvironment.backupLegacy(this);
                    }
                    org.json.JSONObject updated=com.terminal.elite.debian.update.UpdateInstaller.recover(this);
                    prepare((done,detail)->setupState=new SetupState(done,detail,false,false));
                    account().recoverAdministrativePolicy();
                    if(updated!=null){
                        prepare().verifyUpdateHealth(this);
                        com.terminal.elite.debian.update.UpdateInstaller.complete(this,updated);
                    }
                    setupState=new SetupState(5,"Ambiente Debian pronto para uso",true,false);
                }catch(IOException|RuntimeException failure){
                    String detail=failure.getMessage();
                    setupState=new SetupState(setupState.done,detail==null?"Falha na preparação do ambiente":detail,false,true);
                }
            },"elite-debian-provision").start();
        }
    }
    private final java.util.List<Integer> milestones=new java.util.ArrayList<>();
    public synchronized DebianEnvironment prepare(DebianEnvironment.Progress progress)throws IOException {
        if(runtime==null)runtime=DebianEnvironment.prepare(this,(done,detail)->{
            if(milestones.isEmpty()||milestones.get(milestones.size()-1)!=done)milestones.add(done);
            progress.update(done,detail);
        });
        return runtime;
    }
    public synchronized java.util.List<Integer> milestones(){return new java.util.ArrayList<>(milestones);}
    public SessionRegistry sessions(){return registry;}
    public void initialize()throws IOException {
        if(updateFrozen)return;
        if(!initialized||registry.entries().isEmpty()){create(null,null);initialized=true;}
    }
    public synchronized SessionRegistry.Entry create(String name,File directory)throws IOException {
        requireUnfrozen();
        DebianEnvironment r=prepare();
        DebianEnvironment.Launch launch=r.interactive(this,directory,account().current());
        SessionRegistry.Entry e=name==null
            ?registry.createNumbered(r.executable(),launch.argv,r.environment(),r.work().getPath(),24,80)
            :registry.create(name,r.executable(),launch.argv,r.environment(),r.work().getPath(),24,80);
        paths.keySet().removeIf(id->registry.get(id)==null);
        paths.put(e.id(),launch.cwd);
        trackShell(e);
        return e;
    }
    private void trackShell(SessionRegistry.Entry entry){
        shellSessions.removeIf(id->registry.get(id)==null);
        shellSessions.add(entry.id());
    }
    public synchronized boolean closesExitedShell(SessionRegistry.Entry entry){
        if(!shellSessions.contains(entry.id()))return false;
        // A failed SSH/SFTP client must retain its terminal output for diagnosis.
        // Normal local shells and successful remote exits keep the existing policy.
        return !sessionKinds.containsKey(entry.id())||Integer.valueOf(0).equals(entry.controller().exitCode());
    }
    public synchronized String path(SessionRegistry.Entry e){return paths.getOrDefault(e.id(),"/root");}
    public void recheckSharedAccess(){
        if(com.terminal.elite.product.StorageLocations.sharedGranted(this))return;
        for(SessionRegistry.Entry entry:registry.entries()){
            if("/mnt/elite-shared".equals(path(entry))&&mayCloseSession(entry))registry.remove(entry.id());
        }
    }
    public synchronized boolean mayCloseSession(SessionRegistry.Entry entry){
        return packageOperation==null||packageOperation.id()!=entry.id()||(!packagePreparing&&entry.controller().isTerminated());
    }
    synchronized void endSessionsFromNotification()throws IOException{
        // Protect both background transactions and the live PTY of a central APT operation.
        if(packagePreparing||(packageOperation!=null&&!packageOperation.controller().isTerminated()))
            throw new IOException("Aguarde a conclusão da operação APT antes de encerrar.");
        endSessions();
    }
    public synchronized void endSessions(){
        if(packagePreparing||(packageOperation!=null&&!packageOperation.controller().isTerminated()))return;
        for(SessionRegistry.Entry entry:registry.entries())registry.remove(entry.id());
        paths.clear();sessionKinds.clear();shellSessions.clear();initialized=false;stopRemote();
    }
    public void foreground(){
        if(registry.activeWorkers()==0)return;
        try{
            Intent i=new Intent(this,DebianTestService.class);
            if(Build.VERSION.SDK_INT>=26)startForegroundService(i);else startService(i);
        }catch(IllegalStateException|SecurityException e){android.util.Log.w("EliteDebian","Foreground unavailable",e);}
    }
}
