package com.terminal.elite.debian;

import android.app.Activity;
import android.app.Instrumentation;
import android.os.Bundle;
import com.terminal.elite.debian.test.DebianTestApplication;
import com.terminal.elite.engine.SessionController;
import com.terminal.elite.product.PackageCatalogDialog;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.concurrent.TimeUnit;

/** Real app package-operation sessions and the same DPKG state as the terminal.
 * Only the isolated audit installation can execute this test. */
public final class DebianPackageIntegrationInstrumentation extends Instrumentation {
    private String phase="central";
    @Override public void onCreate(Bundle args){super.onCreate(args);phase=args.getString("phase","central");start();}
    private static void check(boolean yes,String message)throws IOException{if(!yes)throw new IOException(message);}
    private static boolean contains(SessionController.Frame f,String needle){
        if(f==null)return false;
        StringBuilder b=new StringBuilder();
        for(int r=0;r<f.rows();r++){
            for(int c=0;c<f.columns();c++)if(f.width(r,c)!=0)b.appendCodePoint(f.codepoint(r,c));
            b.append('\n');
        }
        return b.toString().contains(needle);
    }
    private static void done(SessionController c,int seconds,boolean confirm)throws Exception{
        long end=System.nanoTime()+TimeUnit.SECONDS.toNanos(seconds);
        boolean sent=false;
        while(System.nanoTime()<end&&!c.isTerminated()){
            if(confirm&&!sent&&contains(c.frame(),"[Y/n]")){
                check(c.send("y\n".getBytes(StandardCharsets.US_ASCII)),"APT confirmation refused");
                sent=true;
            }
            Thread.sleep(80);
        }
        if(!c.isTerminated()){c.close();throw new IOException("APT session timed out");}
        check(Integer.valueOf(0).equals(c.exitCode()),"APT session failed: "+c.exitCode()+" / "+c.failure());
    }
    private static void awaitOwner(DebianTestApplication app,int seconds)throws Exception{
        long end=System.nanoTime()+TimeUnit.SECONDS.toNanos(seconds);
        while(app.packageOperationActive()&&System.nanoTime()<end)Thread.sleep(80);
        check(!app.packageOperationActive(),"APT journal owner did not finish validation");
    }
    private static void refusePendingMutation(DebianTestApplication app)throws Exception{
        boolean refused=false;
        try{app.startPackageOperation("refresh","");}catch(IOException expected){
            refused=expected.getMessage()!=null&&expected.getMessage().contains("pendente");
        }
        check(refused,"Pending journal did not block mutation");
    }
    private static void operation(DebianTestApplication app,String action,String name,int seconds,boolean confirm)throws Exception{
        if("remove".equals(action)){
            app.startBackgroundChange(PackageCatalogDialog.Change.REMOVE,name,new char[0]);
            awaitOwner(app,seconds);
            check(app.changeState()!=null&&app.changeState().success,"Background removal not validated: "+app.packageStatus());
            return;
        }
        app.startPackageOperation(action,name);
        com.terminal.elite.engine.SessionRegistry.Entry entry=app.sessions().selected();
        check(entry!=null&&entry.name().startsWith("APT"),"Operation session not selected");
        done(entry.controller(),seconds,confirm);
        awaitOwner(app,60);
        check(app.packageStatus().contains("código 0"),"Operation status not synchronized: "+app.packageStatus());
        app.sessions().remove(entry.id());
    }
    private static boolean listed(DebianPackages p,String name,boolean installed)throws IOException{
        for(PackageCatalogDialog.Item item:p.query(name,false))
            if(item.name.equals(name))return (item.installed!=null)==installed;
        return false;
    }
    private static void expectRefusal(DebianPackages p,String action,String name,DebianAccount.Profile profile)throws Exception{
        try{p.operation(action,name,profile);}catch(IOException expected){return;}
        throw new IOException("Unexpected allowed operation: "+action+" "+name);
    }
    private static final String[] TOOLS={"nodejs","npm","git","python3"};
    private static void versions(DebianAccount a,Bundle out)throws IOException{
        String[] paths={"/usr/bin/node","/usr/bin/npm","/usr/bin/git","/usr/bin/python3"};
        for(int i=0;i<TOOLS.length;i++){
            check("install ok installed".equals(a.root(30,"/usr/bin/dpkg-query","-W","-f=${Status}",TOOLS[i]).trim()),"Missing installed "+TOOLS[i]);
            String version=a.root(60,paths[i],"--version").trim();
            check(!version.isEmpty(),"No version "+TOOLS[i]);
            out.putString(TOOLS[i],version);
        }
        check("ELITE_NODE_RUNTIME_OK".equals(a.root(30,"/usr/bin/node","-e","console.log('ELITE_NODE_RUNTIME_OK')").trim()),"Node runtime failed");
        check("ELITE_PYTHON_RUNTIME_OK".equals(a.root(30,"/usr/bin/python3","-c","print('ELITE_PYTHON_RUNTIME_OK')").trim()),"Python runtime failed");
    }
    @Override public void onStart(){
        Bundle out=new Bundle();int code=Activity.RESULT_CANCELED;
        DebianTestApplication app=(DebianTestApplication)getTargetContext().getApplicationContext();
        try{
            check("com.terminal.elite.debian.audit".equals(app.getPackageName()),"Audit package required");
            DebianEnvironment e=app.prepare();DebianAccount a=app.account();DebianPackages p=app.packages();
            if(!phase.equals("auth"))check(a.current()==null,"Fresh root audit required");
            switch(phase){
                case "auth":
                    // Random disposable test account secret; never print it.
                    char[] secret=("Audit-"+java.util.UUID.randomUUID()+"!").toCharArray();
                    try{
                        DebianAccount.Profile admin=a.apply("aptfixture",secret.clone(),true,false,true,true,(n,t)->{});
                        check(admin.admin&&!admin.passwordless&&admin.defaultUser,"Password profile mismatch");
                        app.startPackageOperation("install","tree");
                        com.terminal.elite.engine.SessionRegistry.Entry denied=app.sessions().selected();
                        SessionController dc=denied.controller();
                        long limit=System.nanoTime()+TimeUnit.SECONDS.toNanos(30);
                        while(!contains(dc.frame(),"password for aptfixture")&&!dc.isTerminated()&&System.nanoTime()<limit)Thread.sleep(80);
                        check(contains(dc.frame(),"password for aptfixture"),"Real sudo prompt missing; exit="+dc.exitCode());
                        check(dc.send("incorrect-test-value\n".getBytes(StandardCharsets.US_ASCII)),"Wrong password input refused");
                        limit=System.nanoTime()+TimeUnit.SECONDS.toNanos(20);
                        while(!contains(dc.frame(),"Sorry, try again")&&!dc.isTerminated()&&System.nanoTime()<limit)Thread.sleep(80);
                        check(contains(dc.frame(),"Sorry, try again"),"Wrong password rejection not observed");
                        check(p.detail("tree").installed==null,"Unauthorized installation");
                        byte[] input=new byte[secret.length+1];
                        for(int i=0;i<secret.length;i++)input[i]=(byte)secret[i];
                        input[secret.length]=10;
                        try{check(dc.send(input),"Correct password input refused");}
                        finally{java.util.Arrays.fill(input,(byte)0);}
                        done(dc,180,true);
                        awaitOwner(app,60);
                        check(app.packageStatus().contains("integridade validada"),"Authenticated operation not journal-validated");
                        check(listed(p,"tree",true),"Authenticated install missing");
                        app.sessions().remove(denied.id());
                        a.apply("aptfixture",secret.clone(),true,true,true,true,(n,t)->{});
                        operation(app,"remove","tree",180,true);
                        check(!listed(p,"tree",true),"Passwordless removal failed");
                        a.apply("aptfixture",secret.clone(),false,false,true,true,(n,t)->{});
                        check(!p.canManage(),"Revoked user still administrative");
                        expectRefusal(p,"install","tree",a.current());
                        out.putString("auth","ELITE_APT_REAL_SUDO_PASSWORD_REJECT_ACCEPT_REVOKE_OK");
                    }finally{java.util.Arrays.fill(secret,'\0');}
                    break;
                case "network":
                    // Unreachable proxy restricted to the disposable guest;
                    // do not change Android connectivity or the Ubuntu host.
                    operation(app,"refresh","",180,false);
                    java.io.File proxy=new java.io.File(e.root(),"etc/apt/apt.conf.d/99elite-audit-proxy");
                    check(!proxy.exists(),"Unexpected proxy fixture");
                    try{
                        java.nio.file.Files.write(proxy.toPath(),("Acquire::http::Proxy \"http://127.0.0.1:1/\";\nAcquire::https::Proxy \"http://127.0.0.1:1/\";\n").getBytes(StandardCharsets.US_ASCII));
                        app.startPackageOperation("refresh","");
                        com.terminal.elite.engine.SessionRegistry.Entry failed=app.sessions().selected();
                        check(failed.controller().awaitTermination(90000),"Network failure timeout");
                        check(Integer.valueOf(100).equals(failed.controller().exitCode()),"Failed connection reported success");
                        awaitOwner(app,60);
                        check(app.packageStatus().contains("falha"),"Failure not surfaced");
                        refusePendingMutation(app);
                        app.sessions().remove(failed.id());
                    }finally{java.nio.file.Files.deleteIfExists(proxy.toPath());}
                    operation(app,"recover","",180,true);
                    operation(app,"refresh","",180,false);
                    check(p.detail("tree").candidate!=null,"Index unavailable after recovery");
                    out.putString("network","ELITE_APT_CONNECTION_FAILURE_AND_RETRY_OK");
                    break;
                case "interrupt":
                    // A disposable, local package fixture exercises a genuine
                    // DPKG postinst interruption. Never part of the product.
                    String dir=a.root(20,"/usr/bin/mktemp","-d","/tmp/elite-dpkg-fixture.XXXXXX").trim();
                    check(dir.matches("/tmp/elite-dpkg-fixture\\.[A-Za-z0-9]+"),"Invalid fixture directory");
                    java.io.File base=new java.io.File(e.root(),dir.substring(1));
                    java.io.File meta=new java.io.File(base,"DEBIAN");
                    check(meta.mkdir(),"Fixture metadata directory failed");
                    java.nio.file.Files.write(new java.io.File(meta,"control").toPath(),
                        ("Package: elite-dpkg-audit-fixture\nVersion: 1.0\nArchitecture: all\nMaintainer: Terminal Elite Audit\nDescription: Disposable interruption fixture\n").getBytes(StandardCharsets.UTF_8));
                    java.io.File script=new java.io.File(meta,"postinst");
                    java.nio.file.Files.write(script.toPath(),("#!/bin/sh\nset -eu\nif [ ! -e "+dir+"/entered ]; then\n touch "+dir+"/entered\n sleep 120\nfi\nexit 0\n").getBytes(StandardCharsets.UTF_8));
                    check(script.setExecutable(true,false),"Fixture script not executable");
                    a.root(20,"/usr/bin/chmod","0755",dir+"/DEBIAN",dir+"/DEBIAN/postinst");
                    out.putString("fixture","building");
                    Process fixtureBuild=a.command("0:0","/root","/usr/bin/dpkg-deb","--root-owner-group","--build",dir,dir+".deb").start();
                    fixtureBuild.getOutputStream().close();
                    if(!fixtureBuild.waitFor(30,TimeUnit.SECONDS)){fixtureBuild.destroyForcibly();throw new IOException("Fixture build timeout");}
                    java.io.ByteArrayOutputStream fixtureBytes=new java.io.ByteArrayOutputStream();
                    try(java.io.InputStream in=fixtureBuild.getInputStream()){byte[] buffer=new byte[4096];int n;while((n=in.read(buffer))!=-1){if(fixtureBytes.size()<32768)fixtureBytes.write(buffer,0,n);}}
                    String fixtureLog=fixtureBytes.toString("UTF-8");
                    check(fixtureBuild.exitValue()==0,"Fixture build failed: "+fixtureLog);
                    out.putString("fixture","unpacking");
                    a.root(30,"/usr/bin/dpkg","--unpack",dir+".deb");
                    out.putString("fixture","unpacked");
                    app.startPackageOperation("recover","");
                    com.terminal.elite.engine.SessionRegistry.Entry interrupted=app.sessions().selected();
                    long cutoff=System.nanoTime()+TimeUnit.SECONDS.toNanos(25);
                    java.io.File marker=new java.io.File(base,"entered");
                    while(!marker.isFile()&&!interrupted.controller().isTerminated()&&System.nanoTime()<cutoff)Thread.sleep(80);
                    check(marker.isFile()&&!interrupted.controller().isTerminated(),"Active postinst checkpoint not reached");
                    check(!app.mayCloseSession(interrupted),"Active managed recovery must refuse user closure");
                    // Deliberate interruption is a test-only fault injection in the disposable audit.
                    interrupted.controller().close();
                    check(interrupted.controller().awaitTermination(20000),"Interrupted PTY did not close");
                    awaitOwner(app,60);
                    refusePendingMutation(app);
                    app.sessions().remove(interrupted.id());
                    check(!a.root(30,"/usr/bin/dpkg","--audit").trim().isEmpty(),"Interrupted DPKG state not detected");
                    operation(app,"recover","",180,true);
                    check("install ok installed".equals(a.root(30,"/usr/bin/dpkg-query","-W","-f=${Status}","elite-dpkg-audit-fixture").trim()),"Interrupted package not recovered");
                    operation(app,"remove","elite-dpkg-audit-fixture",90,true);
                    out.putString("interrupt","ELITE_APT_REAL_PTY_INTERRUPTION_RECOVERY_OK");
                    break;
                case "central":
                    check(p.query("",false).size()==78,"Unexpected initial inventory");
                    operation(app,"refresh","",180,false);
                    check(p.detail("tree").candidate!=null&&listed(p,"tree",false),"Search/candidate failed");
                    expectRefusal(p,"remove","apt",null);
                    expectRefusal(p,"install","tree;id",null);
                    expectRefusal(p,"install","tree",new DebianAccount.Profile("audit",1000,1000,false,false,true,true));
                    operation(app,"install","tree",180,true);
                    check(listed(p,"tree",true)&&p.detail("tree").installed!=null,"Central did not refresh installed state");
                    check(a.root(30,"/usr/bin/tree","--version").contains("tree v"),"Tree execution failed");
                    operation(app,"remove","tree",180,true);
                    check(listed(p,"tree",false)&&p.detail("tree").installed==null,"Central did not refresh removal");
                    // A terminal-side operation must be reflected by the central without any private index.
                    a.root(180,"/usr/bin/apt-get","-y","--no-install-recommends","install","tree");
                    check(listed(p,"tree",true),"Terminal install not reflected");
                    a.root(180,"/usr/bin/apt-get","-y","remove","tree");
                    check(listed(p,"tree",false),"Terminal removal not reflected");
                    operation(app,"check","",90,false);
                    out.putString("central","ELITE_APT_CENTRAL_SESSION_AND_DPKG_SYNC_OK");
                    out.putString("guards","ELITE_APT_PACKAGE_AND_ADMIN_GUARDS_OK");
                    out.putString("updates","Native upgrade list count="+p.query("",true).size());
                    break;
                case "tools":
                    a.network();
                    for(String tool:TOOLS)check(p.detail(tool).candidate!=null,"No Debian candidate "+tool);
                    a.root(900,"/usr/bin/apt-get","-o","Acquire::Retries=1","-o","Acquire::http::Timeout=20","--no-install-recommends","-y","install","nodejs","npm","git","python3");
                    versions(a,out);
                    for(String tool:TOOLS)check(listed(p,tool,true),"Central missing "+tool);
                    out.putString("tools","ELITE_APT_OPTIONAL_TOOLS_OK");
                    break;
                case "development":
                    operation(app,"refresh","",180,false);
                    a.root(900,"/usr/bin/apt-get","--no-install-recommends","-y","install","nodejs","npm","git","python3");
                    versions(a,out);
                    String project=a.root(20,"/usr/bin/mktemp","-d","/root/elite-development-fixture.XXXXXX").trim();
                    check(project.matches("/root/elite-development-fixture[.][A-Za-z0-9]+"),"Invalid project directory");
                    java.io.File projectDir=new java.io.File(e.root(),project.substring(1));
                    java.io.File testScript=new java.io.File(projectDir,"smoke.sh");
                    String devScriptContent=String.join("\n",
                        "set -eu",
                        "cd "+project,
                        "mkdir library app",
                        "printf '%s\n' '{\"name\":\"elite-fixture-lib\",\"version\":\"1.0.0\",\"main\":\"index.js\"}' > library/package.json",
                        "printf '%s\n' 'module.exports = 42;' > library/index.js",
                        "cd library",
                        "npm pack --offline --ignore-scripts --quiet",
                        "cd ../app",
                        "printf '%s\n' '{\"name\":\"elite-fixture-app\",\"version\":\"1.0.0\",\"private\":true,\"scripts\":{\"test\":\"node test.js\"}}' > package.json",
                        "printf '%s\n' \"if(require('elite-fixture-lib')!==42) process.exit(1); console.log('ELITE_NPM_PROJECT_OK');\" > test.js",
                        "npm install --offline --ignore-scripts --no-audit --no-fund ../library/elite-fixture-lib-1.0.0.tgz",
                        "test -s package-lock.json",
                        "npm ci --offline --ignore-scripts --no-audit --no-fund",
                        "npm test",
                        "git init -q",
                        "git add package.json package-lock.json test.js",
                        "git -c user.name='Elite Audit' -c user.email='audit@example.invalid' commit -qm fixture",
                        "git clone -q . ../clone",
                        "test -z \"$(git status --porcelain --untracked-files=no)\"",
                        "test \"$(git rev-parse HEAD)\" = \"$(git -C ../clone rev-parse HEAD)\"",
                        "printf '%s\n' 'def value(): return 42' > fixture.py",
                        "python3 -c 'from fixture import value; assert value() == 42; print(\"ELITE_PYTHON_PROJECT_OK\")'",
                        "node -e \"const h=require('http'); const s=h.createServer((q,r)=>r.end('ELITE_HTTP_OK')); s.listen(0,'127.0.0.1',()=>{console.log(s.address().port);});\" > ../port.txt &",
                        "server=$!",
                        "trap 'kill \"$server\" 2>/dev/null || true; wait \"$server\" 2>/dev/null || true' EXIT",
                        "i=0; while [ ! -s ../port.txt ]; do i=$((i+1)); test \"$i\" -lt 100; sleep 0.1; done",
                        "python3 -c 'import urllib.request; p=open(\"../port.txt\").read().strip(); assert urllib.request.urlopen(\"http://127.0.0.1:\"+p,timeout=5).read()==b\"ELITE_HTTP_OK\"'",
                        "echo ELITE_GIT_LOCAL_PROJECT_OK",
                        "echo ELITE_LOCAL_HTTP_NODE_PYTHON_OK",
                        "");
                    java.nio.file.Files.write(testScript.toPath(),devScriptContent.getBytes(StandardCharsets.UTF_8));
                    Process dev=a.command("0:0","/root","/bin/bash",project+"/smoke.sh").start();
                    dev.getOutputStream().close();
                    java.io.ByteArrayOutputStream traceDev=new java.io.ByteArrayOutputStream();
                    Thread captureDev=new Thread(()->{try(java.io.InputStream in=dev.getInputStream()){byte[] buffer=new byte[4096];int n;while((n=in.read(buffer))!=-1){if(traceDev.size()<65536)traceDev.write(buffer,0,n);}}catch(IOException ignored){}},"elite-dev-evidence");
                    captureDev.start();
                    if(!dev.waitFor(180,TimeUnit.SECONDS)){dev.destroyForcibly();throw new IOException("Development fixture timeout");}
                    captureDev.join(3000);
                    String result=traceDev.toString("UTF-8");
                    check(dev.exitValue()==0,"Development fixture failed: "+result);
                    for(String devMarker:new String[]{"ELITE_NPM_PROJECT_OK","ELITE_PYTHON_PROJECT_OK","ELITE_GIT_LOCAL_PROJECT_OK","ELITE_LOCAL_HTTP_NODE_PYTHON_OK"})check(result.contains(devMarker),"Missing "+devMarker);
                    out.putString("development","ELITE_DEBIAN_DEVELOPMENT_PROJECTS_OK");
                    out.putString("project",project);
                    break;
                case "development-pty":
                    // Same persisted project, executed from the interactive Bash PTY.
                    String devProject=a.root(20,"/usr/bin/find","/root","-maxdepth","1","-type","d","-name","elite-development-fixture.*").trim();
                    check(devProject.matches("/root/elite-development-fixture[.][A-Za-z0-9]+"),"Exactly one disposable project required");
                    DebianEnvironment.Launch launch=e.interactive(app,null);
                    try(SessionController shell=new SessionController(e.executable(),launch.argv,e.environment(),e.work().getPath(),30,120)){
                        long promptDeadline=System.nanoTime()+TimeUnit.SECONDS.toNanos(20);
                        while(!contains(shell.frame(),"Terminal Elite")&&!shell.isTerminated()&&System.nanoTime()<promptDeadline)Thread.sleep(80);
                        check(contains(shell.frame(),"Terminal Elite"),"Interactive prompt missing");
                        String cmd="cd "+devProject+"/app && npm test && git status --short && python3 -c 'from fixture import value; assert value()==42' && printf '\\nELITE_DEVELOPMENT_PTY_OK\\n'";
                        check(shell.send((cmd+"\n").getBytes(StandardCharsets.UTF_8)),"PTY input refused");
                        long end=System.nanoTime()+TimeUnit.SECONDS.toNanos(90);
                        boolean found=false;
                        while(System.nanoTime()<end&&!shell.isTerminated()){
                            SessionController.Frame frame=shell.frame();
                            if(frame!=null)for(int r=0;r<frame.rows();r++){
                                StringBuilder row=new StringBuilder();
                                for(int c=0;c<frame.columns();c++)if(frame.width(r,c)!=0)row.appendCodePoint(frame.codepoint(r,c));
                                if(row.toString().trim().equals("ELITE_DEVELOPMENT_PTY_OK"))found=true;
                            }
                            if(found)break;
                            Thread.sleep(100);
                        }
                        check(found,"Interactive project execution not confirmed");
                    }
                    out.putString("pty","ELITE_DEVELOPMENT_PTY_OK");
                    break;
                case "persist":
                    versions(a,out);
                    for(String tool:TOOLS)check(listed(p,tool,true),"Persisted central missing "+tool);
                    out.putString("persist","ELITE_APT_OPTIONAL_TOOLS_PERSIST_OK");
                    break;
                case "resilience":
                    // Native lock held by a separate guest process. No deletion
                    // of lock files or changes to Android network settings.
                    Process lock=a.command("0:0","/root","/usr/bin/python3","-u","-c",
                        "import fcntl,sys; f=open('/var/lib/dpkg/lock-frontend','r+'); fcntl.lockf(f,fcntl.LOCK_EX|fcntl.LOCK_NB); print('LOCK_READY',flush=True); sys.stdin.read(1); f.close()").start();
                    try(java.io.BufferedReader ready=new java.io.BufferedReader(new java.io.InputStreamReader(lock.getInputStream(),StandardCharsets.UTF_8))){
                        long deadline=System.nanoTime()+TimeUnit.SECONDS.toNanos(10);
                        while(!ready.ready()&&lock.isAlive()&&System.nanoTime()<deadline)Thread.sleep(50);
                        check(ready.ready()&&"LOCK_READY".equals(ready.readLine()),"Native lock fixture failed");
                        app.startPackageOperation("install","tree");
                        com.terminal.elite.engine.SessionRegistry.Entry entry=app.sessions().selected();
                        check(entry.controller().awaitTermination(30000),"APT failed to return from held lock");
                        check(Integer.valueOf(100).equals(entry.controller().exitCode()),"APT did not reject held DPKG lock");
                        check(p.detail("tree").installed==null,"Lock did not protect installation");
                        awaitOwner(app,60);
                        check(app.packageStatus().contains("falha"),"Failure not surfaced");
                        refusePendingMutation(app);
                        app.sessions().remove(entry.id());
                    }finally{lock.getOutputStream().close();if(!lock.waitFor(15,TimeUnit.SECONDS)){lock.destroyForcibly();throw new IOException("Lock fixture did not exit cleanly");}}
                    out.putString("lock","ELITE_APT_NATIVE_LOCK_REFUSAL_OK");
                    // Reproduce an interrupted transaction checkpoint by
                    // unpacking a genuine Debian package without configuring it.
                    Process unpack=a.command("0:0","/root","/bin/sh","-c","set -eu; d=$(mktemp -d); cd \"$d\"; apt-get download tree; set -- ./*.deb; test \"$#\" = 1; dpkg --unpack \"$1\"").start();
                    unpack.getOutputStream().close();
                    java.io.ByteArrayOutputStream trace=new java.io.ByteArrayOutputStream();
                    Thread capture=new Thread(()->{try(java.io.InputStream in=unpack.getInputStream()){byte[] buffer=new byte[4096];int n;while((n=in.read(buffer))!=-1){if(trace.size()<32768)trace.write(buffer,0,n);}}catch(IOException ignored){}},"elite-unpack-evidence");
                    capture.start();
                    if(!unpack.waitFor(180,TimeUnit.SECONDS)){unpack.destroyForcibly();throw new IOException("Unpack timeout");}
                    capture.join(3000);
                    check(unpack.exitValue()==0,"Unpack failed: "+trace.toString("UTF-8"));
                    check(!a.root(30,"/usr/bin/dpkg","--audit").trim().isEmpty(),"Expected unpacked package");
                    app.startPackageOperation("check","");
                    com.terminal.elite.engine.SessionRegistry.Entry incomplete=app.sessions().selected();
                    check(incomplete.controller().awaitTermination(30000)&&Integer.valueOf(1).equals(incomplete.controller().exitCode()),"Incomplete state not reported");
                    app.sessions().remove(incomplete.id());
                    operation(app,"recover","",180,true);
                    check(listed(p,"tree",true),"Recovery did not configure package");
                    check("install ok installed".equals(a.root(30,"/usr/bin/dpkg-query","-W","-f=${Status}","tree").trim()),"Package still incomplete");
                    operation(app,"remove","tree",180,true);
                    out.putString("recovery","ELITE_APT_UNPACKED_STATE_RECOVERY_OK");
                    java.util.List<PackageCatalogDialog.Item> candidates=p.query("",true);
                    if(!candidates.isEmpty()){
                        String upgrade=candidates.get(0).name;
                        String expected=p.detail(upgrade).candidate;
                        operation(app,"upgrade",upgrade,300,true);
                        check(expected.equals(p.detail(upgrade).installed),"Upgrade version mismatch");
                        out.putString("upgrade","ELITE_APT_CENTRAL_UPGRADE_OK "+upgrade+" "+expected);
                    }else out.putString("upgrade","No newer candidate after dependency installation; upgrade not exercised");
                    break;
                case "remove":
                    a.root(300,"/usr/bin/apt-get","-y","remove","nodejs","npm","git","python3");
                    for(String tool:TOOLS)check(p.detail(tool).installed==null,"Removal did not update "+tool);
                    out.putString("remove","ELITE_APT_OPTIONAL_TOOLS_REMOVE_OK");
                    break;
                default:throw new IOException("Unknown test phase");
            }
            check(a.root(60,"/usr/bin/dpkg","--audit").trim().isEmpty(),"DPKG audit failed");
            a.root(60,"/usr/bin/apt-get","check");
            out.putString("integrity","ELITE_DPKG_INTEGRITY_OK");code=Activity.RESULT_OK;
        }catch(Exception|AssertionError e){out.putString("failure",phase+": "+e);}
        finally{app.sessions().close();}
        finish(code,out);
    }
}
