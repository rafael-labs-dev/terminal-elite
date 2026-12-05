package com.terminal.elite.debian.test;

import android.app.Activity;
import android.app.AlertDialog;
import android.app.Instrumentation;
import android.content.Intent;
import android.content.pm.ActivityInfo;
import android.content.res.Configuration;
import android.os.Bundle;
import android.os.SystemClock;
import android.view.View;
import com.terminal.elite.product.BlackNeonScreen;
import com.terminal.elite.engine.SessionRegistry;
import java.io.*;
import java.util.concurrent.atomic.AtomicReference;

/** Review app-owned dialogs in the isolated audit package. */
public final class DebianDialogInstrumentation extends Instrumentation {
    private boolean landscape,renameOnly;
    @Override public void onCreate(Bundle b){super.onCreate(b);landscape="true".equals(b.getString("landscape"));renameOnly="true".equals(b.getString("renameOnly"));start();}
    private static void check(boolean ok,String m)throws IOException{if(!ok)throw new IOException(m);}
    private static Object field(Object o,String name){
        try{java.lang.reflect.Field f=o.getClass().getDeclaredField(name);f.setAccessible(true);return f.get(o);}
        catch(ReflectiveOperationException e){throw new AssertionError(e);}
    }
    private static void call(Object o,String name,Class<?> type,Object arg){
        try{java.lang.reflect.Method m=o.getClass().getDeclaredMethod(name,type);m.setAccessible(true);m.invoke(o,arg);}
        catch(ReflectiveOperationException e){throw new AssertionError(e);}
    }
    private void verify(DebianTestActivity a,AlertDialog d,String name)throws Exception{
        waitForIdleSync();Thread.sleep(450);
        runOnMainSync(()->{
            if(d==null||!d.isShowing())throw new AssertionError(name+" missing");
            View decor=d.getWindow().getDecorView();
            android.graphics.Rect bounds=new android.graphics.Rect();
            if(!decor.getGlobalVisibleRect(bounds)||bounds.width()<100||bounds.height()<80)throw new AssertionError(name+" invalid bounds");
            android.util.TypedValue color=new android.util.TypedValue();
            if(!d.getContext().getTheme().resolveAttribute(android.R.attr.colorAccent,color,true)||color.data!=0xff58b8ff)
                throw new AssertionError(name+" theme mismatch");
            if("settings".equals(name)){
                android.widget.ListView list=d.getListView();
                if(list==null||list.getAdapter().getCount()!=5)throw new AssertionError("Settings navigation count");
                for(int i=0;i<5;i++){
                    View row=list.getAdapter().getView(i,null,list);
                    if(!(row instanceof android.widget.TextView))throw new AssertionError("Settings row type");
                    android.widget.TextView label=(android.widget.TextView)row;
                    android.graphics.drawable.Drawable[] icons=label.getCompoundDrawablesRelative();
                    if(label.getText().length()==0||icons[0]==null||icons[2]==null)
                        throw new AssertionError("Settings label/icon missing");
                }
                android.widget.Button close=d.getButton(AlertDialog.BUTTON_NEGATIVE);
                if(close==null||close.getCompoundDrawablesRelative()[0]==null)throw new AssertionError("Settings close icon");
            }
            for(int button:new int[]{AlertDialog.BUTTON_POSITIVE,AlertDialog.BUTTON_NEGATIVE,AlertDialog.BUTTON_NEUTRAL}){
                android.widget.Button b=d.getButton(button);
                if(b!=null&&b.getVisibility()==View.VISIBLE&&(!b.getGlobalVisibleRect(new android.graphics.Rect())||b.getHeight()<=0))
                    throw new AssertionError(name+" hidden action");
            }
        });
        android.graphics.Bitmap bitmap=getUiAutomation().takeScreenshot();
        if(bitmap==null)throw new IOException("Screenshot unavailable");
        try{
            File dir=a.getExternalFilesDir("ux-evidence");if(dir==null||(!dir.isDirectory()&&!dir.mkdirs()))throw new IOException("Evidence directory unavailable");
            try(OutputStream output=new FileOutputStream(new File(dir,(landscape?"land-":"port-")+name+".png"))){
                if(!bitmap.compress(android.graphics.Bitmap.CompressFormat.PNG,100,output))throw new IOException("Screenshot failed");
            }
        }finally{bitmap.recycle();}
        runOnMainSync(d::dismiss);
    }
    private static android.widget.EditText input(View root){
        if(root instanceof android.widget.EditText)return (android.widget.EditText)root;
        if(root instanceof android.view.ViewGroup){
            android.view.ViewGroup group=(android.view.ViewGroup)root;
            for(int i=0;i<group.getChildCount();i++){
                android.widget.EditText found=input(group.getChildAt(i));if(found!=null)return found;
            }
        }
        return null;
    }
    private void verifyRename(DebianTestActivity a,DebianTestApplication owner)throws Exception{
        BlackNeonScreen screen=a.screen();SessionRegistry registry=owner.sessions();
        SessionRegistry.Entry entry=registry.selected();check(entry!=null,"Missing fixture session");
        int count=registry.entries().size();String original=entry.name();
        runOnMainSync(()->{
            call(screen,"nameDialog",SessionRegistry.Entry.class,entry);
            AlertDialog dialog=(AlertDialog)field(screen,"sessionDialog");
            android.widget.EditText edit=input(dialog.getWindow().getDecorView());
            if(edit==null)throw new AssertionError("Missing name input");
            for(String bad:new String[]{"","   ",new String(new char[81]).replace('\u0000','x')}){
                edit.setText(bad);dialog.getButton(AlertDialog.BUTTON_POSITIVE).performClick();
                if(!dialog.isShowing()||edit.getError()==null||!original.equals(registry.get(entry.id()).name()))
                    throw new AssertionError("Invalid name changed session or dismissed dialog");
            }
            edit.setText("E175_RENAME_OK");dialog.getButton(AlertDialog.BUTTON_POSITIVE).performClick();
            if(dialog.isShowing()||!"E175_RENAME_OK".equals(registry.get(entry.id()).name()))
                throw new AssertionError("Valid name not applied");
            if(registry.selectedId()!=entry.id()||registry.entries().size()!=count||registry.get(entry.id()).controller()!=entry.controller())
                throw new AssertionError("Session identity changed");
            call(screen,"nameDialog",SessionRegistry.Entry.class,registry.get(entry.id()));
            AlertDialog cancel=(AlertDialog)field(screen,"sessionDialog");
            input(cancel.getWindow().getDecorView()).setText("E175_CANCEL");
            cancel.getButton(AlertDialog.BUTTON_NEGATIVE).performClick();
        });
        waitForIdleSync();
        check("E175_RENAME_OK".equals(registry.get(entry.id()).name()),"Cancel changed name");
    }
    @Override public void onStart(){
        Bundle out=new Bundle();int code=Activity.RESULT_CANCELED;
        DebianTestApplication owner=(DebianTestApplication)getTargetContext().getApplicationContext();
        AtomicReference<DebianTestActivity> active=new AtomicReference<>();
        android.app.Application.ActivityLifecycleCallbacks observer=new android.app.Application.ActivityLifecycleCallbacks(){
            public void onActivityCreated(Activity a,Bundle b){}
            public void onActivityStarted(Activity a){}
            public void onActivityResumed(Activity a){if(a instanceof DebianTestActivity)active.set((DebianTestActivity)a);}
            public void onActivityPaused(Activity a){}
            public void onActivityStopped(Activity a){}
            public void onActivitySaveInstanceState(Activity a,Bundle b){}
            public void onActivityDestroyed(Activity a){}
        };
        try{
            check("com.terminal.elite.debian.audit".equals(owner.getPackageName()),"Isolated package required");
            owner.setInstrumentationMode();owner.registerActivityLifecycleCallbacks(observer);
            DebianTestActivity first=(DebianTestActivity)startActivitySync(new Intent(owner,DebianTestActivity.class).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
            runOnMainSync(()->first.setRequestedOrientation(landscape?ActivityInfo.SCREEN_ORIENTATION_LANDSCAPE:ActivityInfo.SCREEN_ORIENTATION_PORTRAIT));
            long deadline=SystemClock.elapsedRealtime()+45000;DebianTestActivity selected=null;
            while(SystemClock.elapsedRealtime()<deadline){
                DebianTestActivity candidate=active.get();
                if(candidate!=null&&!candidate.isDestroyed()&&candidate.screen()!=null&&candidate.getResources().getConfiguration().orientation==(landscape?Configuration.ORIENTATION_LANDSCAPE:Configuration.ORIENTATION_PORTRAIT)){selected=candidate;break;}
                Thread.sleep(100);
            }
            check(selected!=null,"Requested orientation unavailable");
            final DebianTestActivity a=selected;
            if(renameOnly){
                verifyRename(a,owner);out.putString("stream","ELITE_E175_RENAME_VALIDATION_OK\n");code=Activity.RESULT_OK;
            }else{
            for(BlackNeonScreen.Action action:new BlackNeonScreen.Action[]{BlackNeonScreen.Action.PACKAGES,BlackNeonScreen.Action.SETTINGS,BlackNeonScreen.Action.STORAGE,BlackNeonScreen.Action.HELP,BlackNeonScreen.Action.ABOUT}){
                runOnMainSync(()->call(a,"route",BlackNeonScreen.Action.class,action));
                verify(a,(AlertDialog)field(a,"dialog"),action.name().toLowerCase(java.util.Locale.ROOT));
            }
            runOnMainSync(()->call(a,"route",BlackNeonScreen.Action.class,BlackNeonScreen.Action.FILES));
            Object picker=field(a,"picker");check(picker!=null,"Picker missing");
            verify(a,(AlertDialog)field(picker,"dialog"),"files");
            BlackNeonScreen screen=a.screen();SessionRegistry.Entry entry=owner.sessions().selected();
            runOnMainSync(()->call(screen,"nameDialog",SessionRegistry.Entry.class,null));
            verify(a,(AlertDialog)field(screen,"sessionDialog"),"create");
            runOnMainSync(()->call(screen,"nameDialog",SessionRegistry.Entry.class,entry));
            verify(a,(AlertDialog)field(screen,"sessionDialog"),"rename");
            runOnMainSync(()->call(screen,"confirmClose",SessionRegistry.Entry.class,entry));
            verify(a,(AlertDialog)field(screen,"sessionDialog"),"close");
            out.putString("stream",landscape?"ELITE_DIALOG_LANDSCAPE_OK\n":"ELITE_DIALOG_PORTRAIT_OK\n");code=Activity.RESULT_OK;
            }
        }catch(Exception|AssertionError e){out.putString("stream","ELITE_DIALOG_FAILED "+e.getMessage()+"\n");}
        finally{owner.unregisterActivityLifecycleCallbacks(observer);DebianTestActivity a=active.get();if(a!=null)runOnMainSync(a::finish);owner.sessions().close();}
        finish(code,out);
    }
}
