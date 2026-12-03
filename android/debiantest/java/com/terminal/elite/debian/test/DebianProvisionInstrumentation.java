package com.terminal.elite.debian.test;

import android.app.Activity;
import android.app.AlertDialog;
import android.widget.ListView;
import android.widget.Spinner;
import android.widget.TextView;
import com.terminal.elite.product.DirectoryPicker;
import com.terminal.elite.product.StorageLocations;
import android.app.Instrumentation;
import android.content.Intent;
import android.os.Bundle;
import android.os.SystemClock;
import android.view.View;
import android.view.ViewGroup;
import com.terminal.elite.debian.DebianEnvironment;
import com.terminal.elite.engine.SessionController;
import com.terminal.elite.engine.SessionRegistry;
import java.io.*;
import java.nio.charset.StandardCharsets;
import java.nio.file.*;
import java.util.concurrent.atomic.AtomicReference;

public final class DebianProvisionInstrumentation extends Instrumentation {
    private boolean reopen;
    private final java.util.List<android.app.Activity> trackedActivities=new java.util.ArrayList<>();
    @Override public void callActivityOnCreate(Activity a,Bundle state){super.callActivityOnCreate(a,state);trackedActivities.add(a);}
    @Override public void callActivityOnDestroy(Activity a){trackedActivities.remove(a);super.callActivityOnDestroy(a);}

    @Override public void onCreate(Bundle b){super.onCreate(b);reopen="true".equals(b.getString("reopen"));start();}
    private static void check(boolean ok,String msg)throws IOException{if(!ok)throw new IOException(msg);}
    private static View find(View v,String label){
        if(label.contentEquals(v.getContentDescription()==null?"":v.getContentDescription()))return v;
        if(v instanceof ViewGroup){
            ViewGroup group=(ViewGroup)v;
            for(int i=0;i<group.getChildCount();i++){View item=find(group.getChildAt(i),label);if(item!=null)return item;}
        }
        return null;
    }
    private static String command(DebianEnvironment r,SessionController c,String name,String script)throws Exception{
        Path marker=r.home().toPath().resolve(name+".done");
        check(!Files.exists(marker,LinkOption.NOFOLLOW_LINKS),"Unexpected stale marker "+name);
        check(c.send(("{ "+script+"; } > /root/"+name+".tmp 2>&1; rc=$?; printf '%s\\n' \"$rc\" >> /root/"+name+".tmp; mv /root/"+name+".tmp /root/"+name+".done\n").getBytes(StandardCharsets.UTF_8)),"input queue refused");
        long deadline=SystemClock.elapsedRealtime()+20000;
        while(SystemClock.elapsedRealtime()<deadline){
            if(Files.isRegularFile(marker,LinkOption.NOFOLLOW_LINKS)){
                String data=new String(Files.readAllBytes(marker),StandardCharsets.UTF_8);
                check(data.endsWith("\n0\n")||data.equals("0\n"),"Command failure: "+data);
                return data;
            }
            check(c.state()!=SessionController.State.FAILED&&c.state()!=SessionController.State.EXITED,"PTY failed "+c.failure());
            Thread.sleep(50);
        }
        throw new IOException("Command timeout "+name);
    }
    private static Object field(Object object,String name){
        try{
            java.lang.reflect.Field f=object.getClass().getDeclaredField(name);
            f.setAccessible(true);return f.get(object);
        }catch(ReflectiveOperationException e){throw new AssertionError(e);}
    }
    private static View text(View view,String name){
        if(view instanceof TextView&&name.contentEquals(((TextView)view).getText()))return view;
        if(view instanceof ViewGroup){
            ViewGroup g=(ViewGroup)view;
            for(int i=0;i<g.getChildCount();i++){View v=text(g.getChildAt(i),name);if(v!=null)return v;}
        }
        return null;
    }
    private interface Condition{boolean ready();}
    private void awaitUI(Condition condition,String message)throws Exception {
        AtomicReference<Boolean> ready=new AtomicReference<>(false);
        long end=SystemClock.elapsedRealtime()+12000;
        while(SystemClock.elapsedRealtime()<end){
            runOnMainSync(()->ready.set(condition.ready()));
            if(ready.get())return;Thread.sleep(50);
        }
        throw new IOException(message);
    }
    private void selectFolder(DebianTestActivity activity,int location,File root,File dir)throws Exception{
        runOnMainSync(()->{
            activity.screen().openDrawer();
            View action=text(activity.screen(),"Arquivos (armazenamento)");
            if(action==null||!action.performClick())throw new AssertionError("Files menu unavailable");
        });
        DirectoryPicker picker=(DirectoryPicker)field(activity,"picker");
        check(picker!=null,"Picker not created");
        awaitUI(()->picker.isShowing()&&Boolean.TRUE.equals(field(picker,"ready")),"Picker unavailable");
        runOnMainSync(()->{
            AlertDialog d=(AlertDialog)field(picker,"dialog");
            View v=find(d.getWindow().getDecorView(),"Locais de armazenamento");
            if(!(v instanceof Spinner))throw new AssertionError("Storage selector unavailable");
            ((Spinner)v).setSelection(location);
        });
        awaitUI(()->root.equals(field(picker,"current"))&&Boolean.TRUE.equals(field(picker,"ready")),"Storage root unavailable");
        runOnMainSync(()->{
            ListView list=(ListView)field(picker,"list");
            for(int i=0;i<list.getCount();i++){
                if(dir.getName().equals(list.getItemAtPosition(i))){
                    list.performItemClick(null,i,list.getItemIdAtPosition(i));return;
                }
            }
            throw new AssertionError("Fixture folder not listed");
        });
        awaitUI(()->dir.equals(field(picker,"current"))&&Boolean.TRUE.equals(field(picker,"ready")),"Folder unavailable");
        runOnMainSync(()->((AlertDialog)field(picker,"dialog")).getButton(AlertDialog.BUTTON_POSITIVE).performClick());
        awaitUI(()->!picker.isShowing(),"Picker did not close after opening");
    }
    private static void rejected(DebianEnvironment r,DebianTestApplication owner,File file)throws Exception{
        boolean rejected=false;
        try{r.interactive(owner,file);}catch(IOException expected){rejected=true;}
        check(rejected,"Disallowed selection accepted: "+file);
    }
    private void storage(DebianTestActivity activity,DebianTestApplication owner,DebianEnvironment r,String prefix,Bundle result)throws Exception{
        check(!StorageLocations.sharedGranted(owner),"Unexpected broad access");
        File home=r.home().getCanonicalFile(),external=StorageLocations.appExternal(owner);
        check(external!=null,"App external unavailable");
        java.util.List<StorageLocations.Location> roots=StorageLocations.available(owner,home);
        check(roots.size()==2&&roots.get(1).directory.equals(external),"Unexpected accessible roots");
        File privateDir=new File(home,"Projeto privado");
        File externalDir=new File(external,"Projeto externo");
        check((privateDir.isDirectory()||privateDir.mkdir())&&(externalDir.isDirectory()||externalDir.mkdir()),"Fixture mkdir");
        Path nativeFile=externalDir.toPath().resolve("android.txt");
        if(!reopen)Files.write(nativeFile,"ANDROID_ORIGIN".getBytes(StandardCharsets.US_ASCII));
        check("ANDROID_ORIGIN".equals(new String(Files.readAllBytes(nativeFile),StandardCharsets.US_ASCII)),"Android fixture lost");
        rejected(r,owner,r.root());
        rejected(r,owner,android.os.Environment.getExternalStorageDirectory());
        rejected(r,owner,external.getParentFile());
        Path link=home.toPath().resolve("escape-link");
        if(!Files.exists(link,LinkOption.NOFOLLOW_LINKS))Files.createSymbolicLink(link,r.root().toPath());
        rejected(r,owner,link.toFile());
        check(Files.isSymbolicLink(link),"Guard modified existing link");
        int initial=owner.sessions().entries().size();
        selectFolder(activity,0,home,privateDir);
        SessionRegistry.Entry priv=owner.sessions().selected();
        check(owner.sessions().entries().size()==initial+1&&owner.path(priv).equals("/root/Projeto privado"),"Wrong private selection");
        String inside=command(r,priv.controller(),prefix+"private","pwd && test -t 0 && printf 'PRIVATE_GUEST' > selected.txt");
        check(inside.contains("/root/Projeto privado"),"Wrong guest cwd");
        check("PRIVATE_GUEST".equals(new String(Files.readAllBytes(privateDir.toPath().resolve("selected.txt")),StandardCharsets.US_ASCII)),"Private write missing");
        runOnMainSync(()->owner.sessions().remove(priv.id()));
        check(priv.controller().awaitTermination(10000),"Private session worker not terminated");
        selectFolder(activity,1,external,externalDir);
        SessionRegistry.Entry ext=owner.sessions().selected();
        check(owner.sessions().entries().size()==initial+1&&owner.path(ext).equals("/mnt/elite-external/Projeto externo"),"Wrong external selection");
        if(reopen)check("DEBIAN_ORIGIN".equals(new String(Files.readAllBytes(externalDir.toPath().resolve("debian.txt")),StandardCharsets.US_ASCII)),"External file lost on restart");
        String outside=command(r,ext.controller(),prefix+"external","pwd && test -t 0 && test \"$(cat android.txt)\" = ANDROID_ORIGIN && printf 'DEBIAN_ORIGIN' > debian.txt && printf 'EXTERNAL_RW_OK\\n'");
        check(outside.contains("/mnt/elite-external/Projeto externo")&&outside.contains("EXTERNAL_RW_OK"),"External guest read/write failed");
        check("DEBIAN_ORIGIN".equals(new String(Files.readAllBytes(externalDir.toPath().resolve("debian.txt")),StandardCharsets.US_ASCII)),"Host cannot read guest file");
        runOnMainSync(()->owner.sessions().remove(ext.id()));
        check(ext.controller().awaitTermination(10000),"External worker not terminated");
        check(owner.sessions().entries().size()==initial,"Session cleanup failed");
        SessionController normal=owner.sessions().selected().controller();
        check(command(r,normal,prefix+"no_bind","test ! -e '/mnt/elite-external/Projeto externo/android.txt' && printf 'NO_AUTO_BIND\\n'").contains("NO_AUTO_BIND"),"Unexpected automatic external bind");
        result.putString("storage","ELITE_DEBIAN_STORAGE_PICKER_RW_OK");
        result.putString("storage_guards","ELITE_STORAGE_SELECTION_REJECTS_OK");
        result.putString("external",outside);
    }
    @Override public void onStart(){
        Bundle result=new Bundle();int code=Activity.RESULT_CANCELED;String phase="init";
        DebianTestActivity activity=null;
        DebianTestApplication owner=(DebianTestApplication)getTargetContext().getApplicationContext();
        try{
            owner.setInstrumentationMode();
            File base=new File(owner.getFilesDir(),"elite-debian-v1");
            if(!reopen){
                check(!base.exists(),"Initial install is not clean");
                check(base.mkdir(),"Base mkdir");
                Path interrupted=Files.createDirectory(base.toPath().resolve("staging-interrupted-fixture"));
                Files.write(interrupted.resolve("preserve"),"incomplete".getBytes(StandardCharsets.US_ASCII));
            }else check(new File(base,"active/ready").isFile(),"Missing existing generation");
            phase="ui";
            Path saved=null,markerBefore=base.toPath().resolve("active/ready");
            if(reopen){
                saved=markerBefore.resolveSibling("ready-test-startup-hidden");
                Files.move(markerBefore,saved,StandardCopyOption.ATOMIC_MOVE);
            }
            try{
                activity=(DebianTestActivity)startActivitySync(new Intent(owner,DebianTestActivity.class).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
                if(reopen){
                    DebianTestActivity failing=activity;
                    awaitUI(()->{AlertDialog d=(AlertDialog)field(failing,"dialog");return d!=null&&d.isShowing();},"Invalid existing environment did not show error");
                    check(!failing.preparationShown()&&owner.milestones().isEmpty(),"Invalid existing generation triggered reinstall");
                    Path existing=base.toPath().resolve("active/rootfs/root/persist.txt");
                    check("ELITE_USER_DATA_V1".equals(new String(Files.readAllBytes(existing),StandardCharsets.US_ASCII)),"Failure UI lost user data");
                }
            }finally{
                if(saved!=null)Files.move(saved,markerBefore,StandardCopyOption.ATOMIC_MOVE);
            }
            if(!reopen){
                DebianTestActivity original=activity;
                check(owner.setupState()!=null&&original.preparationShown(),"Missing application-owned preparation panel");
                runOnMainSync(original::recreate);
                long rotationEnd=SystemClock.elapsedRealtime()+15000;
                DebianTestActivity replacement=null;
                while(SystemClock.elapsedRealtime()<rotationEnd){
                    java.util.concurrent.atomic.AtomicReference<DebianTestActivity> current=new java.util.concurrent.atomic.AtomicReference<>();
                    runOnMainSync(()->{
                        for(android.app.Activity a:trackedActivities)
                            if(a instanceof DebianTestActivity&&a!=original&&!a.isDestroyed()&&!a.isFinishing())current.set((DebianTestActivity)a);
                    });
                    if(current.get()!=null){replacement=current.get();break;}
                    Thread.sleep(100);
                }
                check(replacement!=null,"Activity not recreated");
                activity=replacement;
                result.putString("recreation","ELITE_PROVISION_ACTIVITY_RECREATION_OK");
            }
            DebianTestActivity shown=activity;
            if(reopen){
                runOnMainSync(()->((AlertDialog)field(shown,"dialog")).getButton(AlertDialog.BUTTON_POSITIVE).performClick());
                result.putString("recovery_ui","ELITE_EXISTING_GENERATION_RETRY_OK");
            }
            AtomicReference<Boolean> ready=new AtomicReference<>(false);
            long deadline=SystemClock.elapsedRealtime()+30000;
            while(SystemClock.elapsedRealtime()<deadline){
                runOnMainSync(()->ready.set(shown.screen()!=null&&owner.sessions().selected()!=null));
                if(ready.get())break;Thread.sleep(100);
            }
            check(ready.get(),"Black Neon startup timeout");
            if(reopen)check(!shown.preparationShown(),"Unexpected preparation presentation");
            check(owner.milestones().equals(reopen?java.util.Collections.emptyList():java.util.Arrays.asList(0,1,2,3,4,5)),"Unexpected actual milestone sequence "+owner.milestones());
            result.putString("provision_milestones",owner.milestones().toString());
            check(Files.isRegularFile(base.toPath().resolve("active/ready"),LinkOption.NOFOLLOW_LINKS),"Ready marker absent");
            Path journal=base.toPath().resolve("provision-state.json");
            org.json.JSONObject savedState=new org.json.JSONObject(new String(Files.readAllBytes(journal),StandardCharsets.UTF_8));
            check(savedState.getString("state").equals("ready")&&savedState.getInt("completed")==5,"Persisted completion missing");
            try(java.util.stream.Stream<Path> children=Files.list(base.toPath())){
                check(children.filter(x->x.getFileName().toString().startsWith("staging-")).count()==1,"Unexpected duplicate preparation");
            }
            result.putString("persisted_progress","ELITE_PROVISION_SINGLE_GENERATION_JOURNAL_OK");
            result.putString("preparation_screen",shown.preparationShown()?"shown":"not shown");
            DebianEnvironment r=owner.prepare();
            check(owner.sessions().entries().size()==1,"Unexpected startup sessions");
            SessionController a=owner.sessions().selected().controller();
            phase="shell";
            String prefix=reopen?"reopen":"fresh";
            String output=command(r,a,prefix,"cat /etc/debian_version && dpkg --print-architecture && apt --version && pwd && test -t 0 && for p in node nodejs npm git python python3 gcc tree; do if command -v \"$p\" >/dev/null 2>&1; then exit 17; fi; done && dpkg --audit && apt-get check && printf 'MINIMAL_OK\\n'");
            check(output.contains("13.8")&&output.contains("arm64")&&output.contains("apt 3.0.4")&&output.contains("/root")&&output.contains("MINIMAL_OK"),"Unexpected Debian output "+output);
            result.putString("shell",output);
            Path proof=r.home().toPath().resolve("persist.txt");
            if(!reopen){
                command(r,a,"write","printf 'ELITE_USER_DATA_V1' > /root/persist.txt");
            }
            check(new String(Files.readAllBytes(proof),StandardCharsets.US_ASCII).equals("ELITE_USER_DATA_V1"),"Persistent data mismatch");
            phase="session_button";
            runOnMainSync(()->{
                View plus=find(shown.screen(),"Nova sessão");
                if(plus==null||!plus.performClick())throw new AssertionError("Missing create button");
            });
            check(owner.sessions().entries().size()==2,"New session was not created");
            SessionRegistry.Entry second=owner.sessions().selected();
            check(second.controller()!=a,"Selection not changed");
            check(command(r,second.controller(),prefix+"second","cat /root/persist.txt && printf '\\n'").contains("ELITE_USER_DATA_V1"),"Shared data unavailable");
            runOnMainSync(()->shown.screen().openDrawer());
            AtomicReference<Boolean> drawer=new AtomicReference<>(false);
            runOnMainSync(()->drawer.set(shown.screen().drawerOpen()));
            check(drawer.get(),"Drawer unavailable");
            runOnMainSync(()->{shown.screen().closeDrawer();owner.sessions().remove(second.id());});
            check(owner.sessions().entries().size()==1,"Session removal failed");
            check(second.controller().awaitTermination(10000),"Session worker not terminated");
            phase="storage";
            storage(shown,owner,r,prefix,result);
            phase="recovery_guard";
            check(Files.isRegularFile(base.toPath().resolve("staging-interrupted-fixture/preserve")),"Interrupted staging fixture lost");
            Path marker=base.toPath().resolve("active/ready");
            byte[] original=Files.readAllBytes(marker);
            Path hidden=marker.resolveSibling("ready-test-hidden");
            Files.move(marker,hidden,StandardCopyOption.ATOMIC_MOVE);
            try{
                boolean rejected=false;
                try{DebianEnvironment.prepare(owner);}catch(IOException expected){rejected=true;}
                check(rejected,"Invalid active generation accepted");
                check(Files.isRegularFile(proof),"Existing data lost during rejection");
            }finally{Files.move(hidden,marker,StandardCopyOption.ATOMIC_MOVE);}
            check(java.util.Arrays.equals(original,Files.readAllBytes(marker)),"Ready marker changed");
            result.putString("stream",reopen?"ELITE_DEBIAN_RESTART_PRESERVED\n":"ELITE_DEBIAN_PROVISION_UI_OK\n");
            code=Activity.RESULT_OK;
        }catch(Exception|AssertionError e){result.putString("stream","DEBIAN_PROVISION_FAILED phase="+phase+" "+e+"\n");}
        finally{
            if(activity!=null){DebianTestActivity closing=activity;runOnMainSync(closing::finish);}
            owner.sessions().close();
        }
        finish(code,result);
    }
}
