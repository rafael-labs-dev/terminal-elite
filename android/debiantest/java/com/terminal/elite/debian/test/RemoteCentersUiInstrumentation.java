package com.terminal.elite.debian.test;
import android.app.*;
import android.content.Intent;
import android.os.Bundle;
import android.view.*;
import android.widget.*;
import com.terminal.elite.debian.*;
import com.terminal.elite.engine.SessionRegistry;
import java.io.IOException;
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
    @Override public void onStart(){
        Bundle out=new Bundle();int result=Activity.RESULT_CANCELED;String phase="prepare";
        DebianTestApplication app=(DebianTestApplication)getTargetContext().getApplicationContext();
        DebianTestActivity a=null;String suffix=UUID.randomUUID().toString().substring(0,8),label="Audit "+suffix;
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
            result=Activity.RESULT_OK;
        }catch(Exception|AssertionError e){out.putString("failure",phase+": "+e);}
        finally{
            if(a!=null){DebianTestActivity finalA=a;runOnMainSync(finalA::finish);}
            for(SessionRegistry.Entry e:app.sessions().entries())app.sessions().remove(e.id());
        }
        finish(result,out);
    }
}
