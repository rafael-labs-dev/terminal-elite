package com.terminal.elite.debian;

import android.app.*;
import android.os.*;
import android.content.pm.PackageManager;
import java.io.*;
import java.nio.file.*;
import java.nio.charset.StandardCharsets;
import java.util.*;
import org.json.JSONObject;

/** Disposable no-INTERNET package only. Crash proof uses a real process kill
 * during extraction. No production fault-injection flag or network setting. */
public final class DebianProvisionClosureInstrumentation extends Instrumentation {
    private String mode;
    @Override public void onCreate(Bundle b){super.onCreate(b);mode=b.getString("mode","recover");start();}
    private static void check(boolean ok,String msg)throws IOException{if(!ok)throw new IOException(msg);}
    private interface Operation{void run()throws IOException;}
    private static void reject(Operation op,String expected)throws IOException{
        try{op.run();}catch(IOException e){check(e.getMessage().contains(expected),"Unexpected failure");return;}
        throw new IOException("Invalid input accepted");
    }
    private static android.widget.TextView findText(android.view.View v,String expected){
        if(v instanceof android.widget.TextView&&expected.contentEquals(((android.widget.TextView)v).getText()))
            return (android.widget.TextView)v;
        if(v instanceof android.view.ViewGroup){
            android.view.ViewGroup group=(android.view.ViewGroup)v;
            for(int i=0;i<group.getChildCount();i++){
                android.widget.TextView found=findText(group.getChildAt(i),expected);
                if(found!=null)return found;
            }
        }
        return null;
    }
    private void panel(android.content.Context context,Bundle out)throws Exception{
        java.util.concurrent.atomic.AtomicReference<Throwable> error=new java.util.concurrent.atomic.AtomicReference<>();
        runOnMainSync(()->{
            try{
                for(int width:new int[]{320,640}){
                    android.content.res.Configuration cfg=new android.content.res.Configuration(context.getResources().getConfiguration());
                    cfg.fontScale=1.5f;
                    cfg.orientation=width==320?android.content.res.Configuration.ORIENTATION_PORTRAIT:android.content.res.Configuration.ORIENTATION_LANDSCAPE;
                    android.content.Context scaled=context.createConfigurationContext(cfg);
                    java.util.concurrent.atomic.AtomicInteger retries=new java.util.concurrent.atomic.AtomicInteger();
                    com.terminal.elite.product.EliteSetupPanel panel=new com.terminal.elite.product.EliteSetupPanel(scaled,retries::incrementAndGet);
                    check(findText(panel,"Em andamento")!=null,"Initial active phase missing");
                    panel.update(2,"Extraindo os pacotes essenciais do Debian");
                    android.widget.TextView progress=findText(panel,"40%");
                    check(progress!=null&&"2 de 5 etapas concluídas".contentEquals(progress.getContentDescription()),"Progress accessibility missing");
                    panel.failure("Teste de recuperação");
                    android.widget.TextView retry=findText(panel,"Tentar novamente");
                    check(retry!=null&&retry.getVisibility()==android.view.View.VISIBLE&&retry.performClick()&&retries.get()==1,"Retry unavailable");
                    panel.update(0,"Verificando espaço e infraestrutura Android");
                    check(retry.getVisibility()==android.view.View.GONE,"Retry not reset");
                    panel.update(5,"Ambiente Debian pronto para uso");
                    check(findText(panel,"100%")!=null&&findText(panel,"Em andamento")==null,"Completion not rendered");
                    float density=scaled.getResources().getDisplayMetrics().density;
                    int w=Math.round(width*density),h=Math.round(320*density);
                    panel.measure(android.view.View.MeasureSpec.makeMeasureSpec(w,android.view.View.MeasureSpec.EXACTLY),android.view.View.MeasureSpec.makeMeasureSpec(h,android.view.View.MeasureSpec.EXACTLY));
                    panel.layout(0,0,w,h);
                    android.widget.TextView title=findText(panel,"Configuração inicial do ambiente");
                    check(title!=null&&title.getWidth()>0&&title.getLayout()!=null,"Title not rendered");
                    check(panel.getChildAt(0).getHeight()>0&&panel.getChildAt(0).getWidth()<=w,"Invalid panel geometry");
                }
            }catch(Exception|AssertionError e){error.set(e);}
        });
        check(error.get()==null,"Panel check failed: "+error.get());
        out.putString("panel","ELITE_SETUP_PANEL_STATES_SCALE_AND_RETRY_OK");
    }
    @Override public void onStart(){
        Bundle out=new Bundle();int result=Activity.RESULT_CANCELED;
        try{
            android.content.Context c=getTargetContext();
            if("panel".equals(mode)){
                check(c.getPackageName().equals("com.terminal.elite.debian.audit"),"Audit only");
                panel(c,out);result=Activity.RESULT_OK;finish(result,out);return;
            }
            check(c.getPackageName().equals("com.terminal.elite.debian.test"),"Disposable package only");
            check(c.checkSelfPermission(android.Manifest.permission.INTERNET)==PackageManager.PERMISSION_DENIED,"Offline permission required");
            try(java.net.Socket socket=new java.net.Socket()){
                boolean denied=false;
                try{socket.bind(new java.net.InetSocketAddress("127.0.0.1",0));}
                catch(IOException|SecurityException expected){denied=true;}
                check(denied,"Network socket unexpectedly available");
            }
            Path base=c.getFilesDir().toPath().resolve("elite-debian-v1");
            Path journal=base.resolve("provision-state.json");
            if("interrupt".equals(mode)){
                check(!Files.exists(base),"Expected fresh install");
                Thread observer=new Thread(()->{
                    long deadline=SystemClock.elapsedRealtime()+20000;
                    while(SystemClock.elapsedRealtime()<deadline){
                        try{
                            if(Files.isRegularFile(journal)){
                                JSONObject j=new JSONObject(new String(Files.readAllBytes(journal),StandardCharsets.UTF_8));
                                if(j.getInt("completed")==2&&j.getString("state").equals("running")){
                                    try(java.util.stream.Stream<Path> dirs=Files.list(base)){
                                        Iterator<Path> it=dirs.iterator();
                                        while(it.hasNext()){
                                            Path stage=it.next();
                                            if(!stage.getFileName().toString().startsWith("staging-"))continue;
                                            Path root=stage.resolve("rootfs");
                                            if(!Files.isRegularFile(stage.resolve("extract.log")))continue;
                                            try(java.util.stream.Stream<Path> entries=Files.list(root)){
                                                if(entries.findAny().isPresent()){
                                                    // Record observation before killing our disposable process.
                                                    Files.write(base.resolve("audit-extraction-observed"),stage.getFileName().toString().getBytes(StandardCharsets.US_ASCII),StandardOpenOption.CREATE_NEW);
                                                    android.os.Process.killProcess(android.os.Process.myPid());
                                                    return;
                                                }
                                            }
                                        }
                                    }
                                }
                            }
                            Thread.sleep(5);
                        }catch(Exception ignored){}
                    }
                },"audit-extraction-observer");
                observer.start();
                DebianEnvironment.prepare(c);
                throw new IOException("Extraction completed before interruption");
            }
            check(Files.isRegularFile(base.resolve("audit-extraction-observed")),"Missing real interruption evidence");
            check(!Files.exists(base.resolve("active"),LinkOption.NOFOLLOW_LINKS),"Interrupted generation activated");
            String oldStage=new String(Files.readAllBytes(base.resolve("audit-extraction-observed")),StandardCharsets.US_ASCII);
            check(oldStage.matches("staging-[0-9]+")&&Files.isDirectory(base.resolve(oldStage)),"Interrupted staging missing");
            JSONObject old=new JSONObject(new String(Files.readAllBytes(journal),StandardCharsets.UTF_8));
            check(old.getInt("completed")==2&&old.getString("state").equals("running"),"Unexpected interrupted journal");
            check(DebianEnvironment.interruptedPreparation(c),"Interruption not recognized");
            reject(()->DebianEnvironment.requireSpace(0),"Espaço privado insuficiente");
            reject(()->DebianEnvironment.requireSpace(256L*1024*1024),"Espaço privado insuficiente");
            DebianEnvironment.requireSpace(256L*1024*1024+1);
            reject(()->DebianEnvironment.requireArchiveHash("bad"),"integridade");
            DebianEnvironment.requireArchiveHash(DebianEnvironment.ROOTFS_SHA);
            reject(()->DebianSecurityBootstrap.requirePackageIntegrity(2,3,"a","a"),"Integridade");
            reject(()->DebianSecurityBootstrap.requirePackageIntegrity(3,3,"b","a"),"Integridade");
            out.putString("guards","ELITE_STORAGE_THRESHOLD_AND_INTEGRITY_NEGATIVE_OK");
            List<Integer> steps=new ArrayList<>();
            DebianEnvironment e=DebianEnvironment.prepare(c,(done,detail)->{if(steps.isEmpty()||steps.get(steps.size()-1)!=done)steps.add(done);});
            check(steps.equals(Arrays.asList(0,1,2,3,4,5)),"Unexpected steps");
            check(Files.isDirectory(base.resolve(oldStage))&&Files.isRegularFile(base.resolve("active/ready")),"Staging not preserved");
            DebianAccount a=new DebianAccount(c,e);
            DebianSecurityBootstrap.verify(a);
            check(a.root(20,"/usr/bin/dpkg","--print-architecture").trim().equals("arm64"),"Architecture");
            check(a.root(20,"/bin/bash","--noprofile","--norc","-c","printf ELITE_OFFLINE_SHELL").trim().equals("ELITE_OFFLINE_SHELL"),"Shell failed");
            for(String n:new String[]{"node","npm","git","python3","gcc","tree"})check(!Files.exists(e.root().toPath().resolve("usr/bin/"+n)),"Optional tool installed");
            out.putString("offline","ELITE_REAL_OFFLINE_INSTALL_78_PACKAGES_OK");
            out.putString("crash","ELITE_REAL_EXTRACTION_PROCESS_DEATH_RETRY_OK");
            result=Activity.RESULT_OK;
        }catch(Exception|AssertionError e){out.putString("failure",e.toString());}
        finish(result,out);
    }
}
