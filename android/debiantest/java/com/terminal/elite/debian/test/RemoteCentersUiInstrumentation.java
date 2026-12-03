package com.terminal.elite.debian.test;
import android.app.*;
import android.content.Intent;
import android.os.Bundle;
import android.view.*;
import android.widget.*;
import com.terminal.elite.debian.*;
import com.terminal.elite.engine.*;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.*;
import java.util.concurrent.TimeUnit;

public final class RemoteCentersUiInstrumentation extends Instrumentation {
    @Override public void onCreate(Bundle b){super.onCreate(b);start();}
    private static void check(boolean b,String m)throws IOException{if(!b)throw new IOException(m);}
    private static View find(View v,String text){
        if(v instanceof TextView&&text.contentEquals(((TextView)v).getText()))return v;
        if(v instanceof ViewGroup){ViewGroup g=(ViewGroup)v;for(int i=0;i<g.getChildCount();i++){View f=find(g.getChildAt(i),text);if(f!=null)return f;}}
        return null;
    }
    private static void fields(View v,List<EditText> out){
        if(v instanceof EditText)out.add((EditText)v);
        if(v instanceof ViewGroup){ViewGroup g=(ViewGroup)v;for(int i=0;i<g.getChildCount();i++)fields(g.getChildAt(i),out);}
    }
    private static AlertDialog dialog(DebianTestActivity a){
        try{java.lang.reflect.Field f=DebianTestActivity.class.getDeclaredField("dialog");f.setAccessible(true);return (AlertDialog)f.get(a);}
        catch(ReflectiveOperationException e){throw new AssertionError(e);}
    }
    private void open(DebianTestActivity a,String name){
        runOnMainSync(()->{a.screen().openDrawer();View v=find(a.screen(),name);if(v==null)throw new AssertionError("Drawer missing: "+name);
            while(!v.isClickable()&&v.getParent() instanceof View)v=(View)v.getParent();
            if(!v.performClick())throw new AssertionError("Click refused");});waitForIdleSync();
    }
    private void item(DebianTestActivity a,String name){
        runOnMainSync(()->{ListView list=dialog(a).getListView();if(list==null)throw new AssertionError("List missing");
            for(int i=0;i<list.getCount();i++)if(name.equals(String.valueOf(list.getItemAtPosition(i)))){
                list.performItemClick(list.getAdapter().getView(i,null,list),i,list.getAdapter().getItemId(i));return;}
            throw new AssertionError("List item missing: "+name);});waitForIdleSync();
    }
    private void button(DebianTestActivity a,int which){runOnMainSync(()->{Button b=dialog(a).getButton(which);if(b==null||!b.performClick())throw new AssertionError("Dialog button refused");});waitForIdleSync();}
    private void set(DebianTestActivity a,String... values){
        runOnMainSync(()->{List<EditText> inputs=new ArrayList<>();fields(dialog(a).getWindow().getDecorView(),inputs);
            if(inputs.size()!=values.length)throw new AssertionError("Unexpected field count "+inputs.size());
            for(int i=0;i<values.length;i++)inputs.get(i).setText(values[i]);});
    }
    private static String screen(SessionController c){
        SessionController.Frame f=c.frame();if(f==null)return "";StringBuilder s=new StringBuilder();
        for(int r=0;r<f.rows();r++){for(int j=0;j<f.columns();j++)if(f.width(r,j)!=0)s.appendCodePoint(f.codepoint(r,j));s.append('\n');}return s.toString();
    }
    private static void waitText(SessionController c,String t)throws Exception{
        long end=System.nanoTime()+TimeUnit.SECONDS.toNanos(20);
        while(System.nanoTime()<end){if(screen(c).contains(t))return;if(c.isTerminated())break;Thread.sleep(70);}
        throw new IOException("Missing output "+t+" / "+c.exitCode());
    }
    private static void send(SessionController c,String t)throws IOException{check(c.send(t.getBytes(StandardCharsets.UTF_8)),"PTY refused input");}
    private static void finishSession(SessionRegistry.Entry e,DebianTestApplication a)throws Exception{
        check(e.controller().awaitTermination(20000)&&Integer.valueOf(0).equals(e.controller().exitCode()),"Session exit invalid");
        a.sessions().remove(e.id());
    }
    @Override public void onStart(){
        Bundle out=new Bundle();int result=Activity.RESULT_CANCELED;String phase="prepare";
        DebianTestApplication app=(DebianTestApplication)getTargetContext().getApplicationContext();
        DebianTestActivity a=null;String suffix=UUID.randomUUID().toString().substring(0,8),label="Audit "+suffix,cat="Audit",marker="elite-command-"+suffix;
        try{
            check("com.terminal.elite.debian.audit".equals(app.getPackageName()),"Audit only");
            app.prepare();DebianAccount.Profile p=app.account().current();
            check(p!=null&&"aptfixture".equals(p.name)&&p.defaultUser&&!p.admin,"Fixture profile required");
            app.setInstrumentationMode();
            a=(DebianTestActivity)startActivitySync(new Intent(app,DebianTestActivity.class).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
            long end=System.nanoTime()+TimeUnit.SECONDS.toNanos(45);
            while((a.screen()==null||app.sessions().selected()==null)&&System.nanoTime()<end)Thread.sleep(100);
            check(a.screen()!=null&&app.sessions().selected()!=null,"Terminal not ready");
            phase="connection dialog";
            open(a,"Conexões SSH/SFTP");item(a,"Nova conexão SSH/SFTP");
            set(a,label,"127.0.0.1","22","aptfixture","");
            button(a,AlertDialog.BUTTON_POSITIVE);
            check(dialog(a).isShowing(),"Confirmation not shown");
            button(a,AlertDialog.BUTTON_NEGATIVE);
            check(app.connections().list().stream().noneMatch(x->x.label.equals(label)),"Canceled connection saved unexpectedly");
            out.putString("connection_ui","ELITE_CONNECTION_EDITOR_CONFIRM_CANCEL_OK");
            phase="commands UI";
            open(a,"Central de comandos");item(a,"Novo comando favorito");
            String cmd="printf '%s' "+marker+" > "+marker+".txt";
            set(a,label,cat,cmd);button(a,AlertDialog.BUTTON_POSITIVE);
            check(new DebianCommands(app).list().stream().anyMatch(x->x.label.equals(label)&&x.command.equals(cmd)),"Favorite not persisted");
            item(a,cat+" • "+label);item(a,"Duplicar");
            set(a,label+" copy",cat,cmd);button(a,AlertDialog.BUTTON_POSITIVE);
            item(a,cat+" • "+label+" copy");item(a,"Editar");set(a,label+" changed",cat,cmd);button(a,AlertDialog.BUTTON_POSITIVE);
            item(a,cat+" • "+label+" changed");item(a,"Excluir");button(a,AlertDialog.BUTTON_POSITIVE);
            check(app.commands().list().stream().noneMatch(x->x.label.equals(label+" changed")),"Delete failed");
            item(a,cat+" • "+label);item(a,"Preparar sem executar");
            button(a,AlertDialog.BUTTON_POSITIVE);
            long wait=System.nanoTime()+TimeUnit.SECONDS.toNanos(20);
            while(!app.sessions().selected().name().equals("Comando preparado")&&System.nanoTime()<wait)Thread.sleep(80);
            SessionRegistry.Entry pending=app.sessions().selected();check(pending.name().equals("Comando preparado"),"Prepared session absent");
            waitText(pending.controller(),"Comando preparado");
            java.io.File file=new java.io.File(app.prepare().root(),p.guestHome().substring(1)+"/"+marker+".txt");
            check(!file.exists(),"Prepared command ran without consent");
            send(pending.controller(),"\n");waitText(pending.controller(),"Executar?");
            send(pending.controller(),"n\n");finishSession(pending,app);check(!file.exists(),"Canceled command ran");
            phase="prepared execution";
            SessionRegistry.Entry yes=app.prepareLocal(cmd,p);waitText(yes.controller(),"Comando preparado");
            send(yes.controller(),"\n");waitText(yes.controller(),"Executar?");send(yes.controller(),"s\n");finishSession(yes,app);
            check(file.isFile()&&new String(java.nio.file.Files.readAllBytes(file.toPath()),StandardCharsets.UTF_8).equals(marker),"Confirmed prepared command failed");
            check(file.delete(),"Fixture removal failed");
            out.putString("command_ui","ELITE_COMMAND_FAVORITES_EDIT_DUPLICATE_DELETE_PREPARE_OK");
            result=Activity.RESULT_OK;
        }catch(Exception|AssertionError e){out.putString("failure",phase+": "+e);}
        finally{
            try{for(DebianCommands.Favorite f:app.commands().list())if(f.label.equals(label)||f.label.equals(label+" copy")||f.label.equals(label+" changed"))app.commands().remove(f.id);}
            catch(Exception e){out.putString("cleanup","Fixture cleanup failed: "+e.getMessage());result=Activity.RESULT_CANCELED;}
            if(a!=null){DebianTestActivity finalA=a;runOnMainSync(finalA::finish);}
            for(SessionRegistry.Entry e:app.sessions().entries())app.sessions().remove(e.id());
        }
        finish(result,out);
    }
}
