package com.terminal.elite.debian.test;

import android.app.Activity;
import android.app.Instrumentation;
import android.content.Intent;
import android.os.Bundle;
import android.os.SystemClock;
import android.view.View;
import android.view.ViewGroup;
import android.widget.*;
import com.terminal.elite.debian.DebianAccount;
import com.terminal.elite.engine.SessionRegistry;
import com.terminal.elite.product.EliteAccountPanel;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.*;
import java.util.UUID;

public final class DebianAccountInstrumentation extends Instrumentation {
    private boolean reopen,withRemote;
    @Override public void onCreate(Bundle b){super.onCreate(b);reopen="true".equals(b.getString("reopen"));withRemote="true".equals(b.getString("withRemote"));start();}
    private static void check(boolean b,String s)throws IOException{if(!b)throw new IOException(s);}
    private static Object field(Object o,String name){
        try{java.lang.reflect.Field f=o.getClass().getDeclaredField(name);f.setAccessible(true);return f.get(o);}
        catch(ReflectiveOperationException e){throw new AssertionError(e);}
    }
    private static View find(View v,String text){
        if(v instanceof TextView&&text.contentEquals(((TextView)v).getText()))return v;
        if(v instanceof ViewGroup){ViewGroup g=(ViewGroup)v;for(int i=0;i<g.getChildCount();i++){View child=find(g.getChildAt(i),text);if(child!=null)return child;}}
        return null;
    }
    private static void click(View root,String name){View v=find(root,name);if(v==null||!v.performClick())throw new AssertionError("Control unavailable: "+name);}
    private interface Condition{boolean ready();}
    private void await(Condition c,long timeout,String msg)throws Exception{
        long end=SystemClock.elapsedRealtime()+timeout;
        java.util.concurrent.atomic.AtomicBoolean ready=new java.util.concurrent.atomic.AtomicBoolean();
        while(SystemClock.elapsedRealtime()<end){runOnMainSync(()->ready.set(c.ready()));if(ready.get())return;Thread.sleep(100);}
        throw new IOException(msg);
    }
    private static void command(DebianTestApplication owner,SessionRegistry.Entry entry,String name,String script)throws Exception{
        Path output=owner.prepare().root().toPath().resolve("home/elitefixture/"+name);
        check(!Files.exists(output),"Stale fixture");
        String path="/home/elitefixture/"+name;
        check(entry.controller().send(("{ id; pwd; printf 'HOME=%s\\n' \"$HOME\"; { "+script+"; }; rc=$?; printf 'RESULT=%s\\n' \"$rc\"; } > "+path+".tmp 2>&1; mv "+path+".tmp "+path+"\n").getBytes(StandardCharsets.UTF_8)),"Input rejected");
        long end=SystemClock.elapsedRealtime()+15000;
        while(SystemClock.elapsedRealtime()<end){
            if(Files.isRegularFile(output)){
                String data=new String(Files.readAllBytes(output),StandardCharsets.UTF_8);
                check(data.endsWith("RESULT=0\n"),"Guest proof failed: "+data);
                return;
            }
            if(entry.controller().state()==com.terminal.elite.engine.SessionController.State.FAILED)throw new IOException("Session failure: "+entry.controller().failure());
            Thread.sleep(50);
        }
        throw new IOException("Guest proof timed out: "+name+" state="+entry.controller().state()+" error="+entry.controller().failure());
    }
    private static void openSettings(DebianTestActivity activity){
        try{
            java.lang.reflect.Method m=activity.getClass().getDeclaredMethod("route",com.terminal.elite.product.BlackNeonScreen.Action.class);
            m.setAccessible(true);m.invoke(activity,com.terminal.elite.product.BlackNeonScreen.Action.SETTINGS);
        }catch(ReflectiveOperationException e){throw new AssertionError(e);}
    }
    private static android.app.AlertDialog dialog(DebianTestActivity a){return (android.app.AlertDialog)field(a,"dialog");}
    private static void item(android.app.AlertDialog d,String label){
        ListView list=d.getListView();
        for(int i=0;i<list.getCount();i++)if(label.contentEquals(String.valueOf(list.getAdapter().getItem(i)))){
            if(!list.performItemClick(list.getAdapter().getView(i,null,list),i,list.getAdapter().getItemId(i)))throw new AssertionError("Item unavailable");
            return;
        }
        throw new AssertionError("Item missing: "+label);
    }
    private boolean verifyRemoteSettings(DebianTestActivity a,DebianTestApplication owner)throws Exception{
        java.util.concurrent.atomic.AtomicBoolean copied=new java.util.concurrent.atomic.AtomicBoolean();
        runOnMainSync(()->{openSettings(a);item(dialog(a),"Serviços SSH/SFTP");item(dialog(a),"Informações de conexão");});
        await(()->dialog(a)!=null&&dialog(a).isShowing()&&dialog(a).getButton(android.app.AlertDialog.BUTTON_NEUTRAL)!=null,10000,"Copy IP control unavailable");
        android.app.AlertDialog information=dialog(a);
        runOnMainSync(()->{
            android.widget.Button copy=information.getButton(android.app.AlertDialog.BUTTON_NEUTRAL);
            if(!"Copiar IP".contentEquals(copy.getText()))throw new AssertionError("Incorrect copy IP label");
            android.content.ClipboardManager clipboard=a.getSystemService(android.content.ClipboardManager.class);
            if(clipboard!=null&&!clipboard.hasPrimaryClip()){
                copy.performClick();
                android.content.ClipData c=clipboard.getPrimaryClip();
                String endpoint;
                try{endpoint=owner.remote().endpoint();}catch(IOException e){throw new AssertionError(e);}
                String expected=endpoint.substring(0,endpoint.lastIndexOf(':'));
                if(c==null||c.getItemCount()!=1||!expected.contentEquals(c.getItemAt(0).getText())||!"IP copiado".contentEquals(copy.getText()))throw new AssertionError("IP copy mismatch");
                clipboard.clearPrimaryClip();copied.set(true);
            }
        });
        waitForIdleSync();Thread.sleep(750);
        android.graphics.Bitmap shot=getUiAutomation().takeScreenshot();
        if(shot!=null){
            try{
                java.io.File dir=a.getExternalFilesDir("ux-evidence");if(dir==null||(!dir.isDirectory()&&!dir.mkdirs()))throw new IOException("Evidence directory missing");
                try(java.io.OutputStream file=new java.io.FileOutputStream(new java.io.File(dir,"connection-info.png"))){shot.compress(android.graphics.Bitmap.CompressFormat.PNG,100,file);}
            }finally{shot.recycle();}
        }
        runOnMainSync(()->{information.dismiss();openSettings(a);item(dialog(a),"Serviços SSH/SFTP");item(dialog(a),"Configurar acesso remoto");});
        android.app.AlertDialog editor=dialog(a);
        check(editor!=null&&editor.isShowing(),"SSH settings missing");
        runOnMainSync(()->{
            View v=find(editor.getWindow().getDecorView(),"Habilitar OpenSSH");
            if(!(v instanceof CheckBox)||!((CheckBox)v).isChecked())throw new AssertionError("SSH state missing");
            ((CheckBox)v).setChecked(false);
            editor.getButton(android.app.AlertDialog.BUTTON_POSITIVE).performClick();
        });
        long deadline=SystemClock.elapsedRealtime()+20000;
        while(SystemClock.elapsedRealtime()<deadline&&(owner.remote().options().enabled||owner.remote().running()))Thread.sleep(100);
        check(!owner.remote().options().enabled&&!owner.remote().running()&&!owner.remote().options().autostart,"Settings did not disable SSH");
        await(()->dialog(a)!=editor&&dialog(a).isShowing(),10000,"Configuration result missing");
        runOnMainSync(()->{dialog(a).dismiss();openSettings(a);item(dialog(a),"Preferências de inicialização");});
        android.app.AlertDialog startup=dialog(a);
        await(()->startup.getListView().getChildCount()>=2,3000,"Startup choices not laid out");
        for(int index=0;index<2;index++){
            final int row=index;
            int[] xy=new int[2];
            runOnMainSync(()->{
                ListView list=startup.getListView();
                if(!list.isItemChecked(row))throw new AssertionError("Unexpected initial choice");
                View view=list.getChildAt(row-list.getFirstVisiblePosition());
                if(view==null)throw new AssertionError("Startup row missing");
                view.getLocationOnScreen(xy);xy[0]+=view.getWidth()/2;xy[1]+=view.getHeight()/2;
            });
            long down=SystemClock.uptimeMillis();
            android.view.MotionEvent press=android.view.MotionEvent.obtain(down,down,android.view.MotionEvent.ACTION_DOWN,xy[0],xy[1],0);
            android.view.MotionEvent release=android.view.MotionEvent.obtain(down,down+30,android.view.MotionEvent.ACTION_UP,xy[0],xy[1],0);
            try{sendPointerSync(press);sendPointerSync(release);}finally{press.recycle();release.recycle();}
            await(()->!startup.getListView().isItemChecked(row),3000,"Startup choice did not change after touch");
        }
        runOnMainSync(()->startup.getButton(android.app.AlertDialog.BUTTON_POSITIVE).performClick());
        await(()->dialog(a)!=startup&&dialog(a).isShowing(),5000,"Startup preferences confirmation missing");
        DebianAccount.Profile p=owner.account().current();check(!p.defaultUser&&!p.home,"Settings did not persist startup changes");
        owner.account().preferences(true,true);
        runOnMainSync(()->{if(dialog(a)!=null)dialog(a).dismiss();});
        return copied.get();
    }
    @Override public void onStart(){
        Bundle result=new Bundle();int code=Activity.RESULT_CANCELED;String phase="launch";
        DebianTestApplication owner=(DebianTestApplication)getTargetContext().getApplicationContext();
        DebianTestActivity activity=null;
        try{
            owner.setInstrumentationMode();owner.exerciseWizard();
            activity=(DebianTestActivity)startActivitySync(new Intent(owner,DebianTestActivity.class).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
            DebianTestActivity shown=activity;
            if(!reopen){
                await(()->field(shown,"accountPanel")!=null,40000,"Wizard missing");
                EliteAccountPanel panel=(EliteAccountPanel)field(shown,"accountPanel");
                check(owner.sessions().entries().isEmpty(),"Shell opened before confirmation");
                phase="form";
                String fixture=UUID.randomUUID().toString()+"!Aa9";
                int port;try(java.net.ServerSocket socket=new java.net.ServerSocket(0)){port=socket.getLocalPort();}
                runOnMainSync(()->{
                    ((EditText)field(panel,"username")).setText("root");
                    ((EditText)field(panel,"password")).setText(fixture);
                    ((EditText)field(panel,"repeated")).setText(fixture);
                    click(panel,"Próximo");
                    if(find(panel,"Criação do usuário")==null)throw new AssertionError("Invalid username accepted");
                    ((EditText)field(panel,"username")).setText("elitefixture");
                    ((EditText)field(panel,"repeated")).setText("mismatch");
                    click(panel,"Próximo");
                    if(find(panel,"Criação do usuário")==null)throw new AssertionError("Mismatch accepted");
                    ((EditText)field(panel,"repeated")).setText(fixture);
                    click(panel,"Próximo");
                    if(find(panel,"Privilégios e inicialização")==null)throw new AssertionError("Privileges page missing");
                    click(panel,"Voltar");click(panel,"Próximo");
                    ((CheckBox)field(panel,"adminCheck")).setChecked(true);
                    ((CheckBox)field(panel,"withoutCheck")).setChecked(true);
                    click(panel,"Próximo");
                    if(((CheckBox)field(panel,"remoteCheck")).isChecked())throw new AssertionError("SSH enabled by default");
                    if(withRemote){
                        ((CheckBox)field(panel,"remoteCheck")).setChecked(true);
                        ((CheckBox)field(panel,"keyCheck")).setChecked(false);
                        ((CheckBox)field(panel,"autoCheck")).setChecked(true);
                        ((EditText)field(panel,"portField")).setText(Integer.toString(port));
                    }
                    click(panel,"Próximo");
                    if(find(panel,"Revisão das configurações")==null)throw new AssertionError("Review missing");
                });
                check(owner.account().current()==null,"Account created before review");
                phase="apply";
                runOnMainSync(()->click(panel,"Confirmar configuração"));
                await(()->find(panel,"Configuração concluída!")!=null||find(panel,"Revisar e tentar novamente")!=null,240000,"Account apply timeout");
                if(find(panel,"Configuração concluída!")==null)throw new IOException("Account apply failed: "+((TextView)field(panel,"work")).getText());
                runOnMainSync(()->click(panel,"Concluir"));
            }
            phase="session";
            await(()->shown.screen()!=null&&owner.sessions().selected()!=null,30000,"Shell missing");
            DebianAccount.Profile p=owner.account().current();
            check(p!=null&&p.name.equals("elitefixture")&&p.defaultUser&&p.home&&p.admin&&p.passwordless,"Profile mismatch");
            if(withRemote){
                check(owner.remote().options().enabled&&owner.remote().options().autostart&&!owner.remote().options().keyOnly,"SSH profile mismatch");
                long end=SystemClock.elapsedRealtime()+20000;
                while(!owner.remote().running()&&SystemClock.elapsedRealtime()<end)Thread.sleep(100);
                String endpoint=owner.remote().endpoint();
                check(owner.remote().running()&&!endpoint.isEmpty(),"SSH autostart did not run");
                String ip=endpoint.substring(0,endpoint.lastIndexOf(':'));
                try(java.net.Socket socket=new java.net.Socket()){
                    socket.connect(new java.net.InetSocketAddress(ip,owner.remote().options().port),1000);
                    socket.setSoTimeout(2000);
                    byte[] banner=new byte[4];new java.io.DataInputStream(socket.getInputStream()).readFully(banner);
                    check("SSH-".equals(new String(banner,StandardCharsets.US_ASCII)),"SSH banner unavailable");
                }
                result.putString("remote_start",reopen?"ELITE_ACCOUNT_SSH_REOPEN_OK":"ELITE_ACCOUNT_SSH_AUTOSTART_OK");
            }else check(!owner.remote().options().enabled&&!owner.remote().running(),"Unexpected SSH listener");
            if(reopen)check(field(shown,"accountPanel")==null&&!shown.preparationShown(),"Setup repeated");
            String suffix=reopen?"reopened":"first";
            SessionRegistry.Entry initial=owner.sessions().selected();
            check(owner.path(initial).equals("/home/elitefixture"),"Initial directory mismatch");
            command(owner,initial,suffix,"test \"$(id -un)\" = elitefixture && test \"$HOME\" = /home/elitefixture && test \"$(pwd)\" = /home/elitefixture && test \"$(sudo -n /usr/bin/id -u)\" = 0");
            if(reopen)check(Files.isRegularFile(owner.sessionHome().toPath().resolve("first")),"Home fixture not preserved");
            phase="preferences";
            owner.account().preferences(false,false);
            runOnMainSync(()->{try{owner.create(null,null);}catch(IOException e){throw new AssertionError(e);}});
            SessionRegistry.Entry root=owner.sessions().selected();
            check(owner.path(root).equals("/"),"Root fallback path");
            command(owner,root,suffix+"root","test \"$(id -u)\" = 0 && test \"$(pwd)\" = /");
            owner.account().preferences(true,true);
            runOnMainSync(()->{try{owner.create(null,null);}catch(IOException e){throw new AssertionError(e);}});
            SessionRegistry.Entry second=owner.sessions().selected();
            command(owner,second,suffix+"second","test \"$(id -un)\" = elitefixture && test \"$(pwd)\" = /home/elitefixture && test -f /home/elitefixture/"+suffix);
            if(withRemote&&reopen){
                phase="settings";result.putString("copy_ip",verifyRemoteSettings(shown,owner)?"ELITE_COPY_IP_CLIPBOARD_OK":"PERSONAL_CLIPBOARD_PRESERVED");result.putString("settings","ELITE_ACCOUNT_SETTINGS_UI_OK");
                phase="privilege revocation";
                char[] secret=(UUID.randomUUID()+"!Aa9").toCharArray();
                try{
                    DebianAccount.Profile revoked=owner.account().apply("elitefixture",secret,false,false,true,true,(n,t)->{});
                    check(!revoked.admin&&!revoked.passwordless&&revoked.uid==p.uid,"Privilege preference mismatch");
                    runOnMainSync(()->{try{owner.create(null,null);}catch(IOException ex){throw new AssertionError(ex);}});
                    SessionRegistry.Entry ordinary=owner.sessions().selected();
                    command(owner,ordinary,"revoked","test \"$(id -un)\" = elitefixture && ! sudo -n -k /usr/bin/id -u && test -f /home/elitefixture/first");
                    DebianAccount.Profile restored=owner.account().apply("elitefixture",secret,true,false,true,true,(n,t)->{});
                    check(restored.admin&&!restored.passwordless&&restored.uid==p.uid,"Password-required privilege mismatch");
                    runOnMainSync(()->{try{owner.create(null,null);}catch(IOException ex){throw new AssertionError(ex);}});
                    command(owner,owner.sessions().selected(),"passwordrequired","test \"$(id -un)\" = elitefixture && ! sudo -n -k /usr/bin/id -u");
                    result.putString("privileges","ELITE_SUDO_REVOKE_PASSWORD_POLICY_OK");
                }finally{java.util.Arrays.fill(secret,'\0');}
            }
            result.putString("stream",reopen?"ELITE_ACCOUNT_REOPEN_OK\n":"ELITE_ACCOUNT_WIZARD_OK\n");
            result.putString("preferences","ELITE_ACCOUNT_ROOT_HOME_PREFERENCES_OK");
            code=Activity.RESULT_OK;
        }catch(Exception|AssertionError e){result.putString("stream","ELITE_ACCOUNT_FAILED "+phase+" "+e.getMessage()+"\n");}
        finally{
            if(withRemote)try{owner.remote().stop();}catch(IOException|RuntimeException e){result.putString("cleanup","SSH stop not confirmed");code=Activity.RESULT_CANCELED;}
            if(activity!=null){DebianTestActivity closing=activity;runOnMainSync(closing::finish);}owner.sessions().close();
        }
        finish(code,result);
    }
}
