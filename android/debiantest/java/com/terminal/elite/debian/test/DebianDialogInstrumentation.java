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
    private boolean landscape,renameOnly,sshImeOnly;
    @Override public void onCreate(Bundle b){super.onCreate(b);landscape="true".equals(b.getString("landscape"));renameOnly="true".equals(b.getString("renameOnly"));sshImeOnly="true".equals(b.getString("sshImeOnly"));start();}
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
    private static void inputs(View root,java.util.List<android.widget.EditText> result){
        if(root instanceof android.widget.EditText)result.add((android.widget.EditText)root);
        if(root instanceof android.view.ViewGroup){
            android.view.ViewGroup g=(android.view.ViewGroup)root;
            for(int i=0;i<g.getChildCount();i++)inputs(g.getChildAt(i),result);
        }
    }
    private static android.graphics.Rect screenBounds(View v){
        int[] pos=new int[2];v.getLocationOnScreen(pos);
        return new android.graphics.Rect(pos[0],pos[1],pos[0]+v.getWidth(),pos[1]+v.getHeight());
    }
    private void verifySshIme(DebianTestActivity a)throws Exception{
        runOnMainSync(()->call(a,"route",BlackNeonScreen.Action.class,BlackNeonScreen.Action.CONNECTIONS));
        waitForIdleSync();
        runOnMainSync(()->{
            AlertDialog center=(AlertDialog)field(a,"dialog");
            android.widget.ListView list=center.getListView();
            if(list==null)throw new AssertionError("Connections list missing");
            boolean clicked=false;
            for(int i=0;i<list.getCount();i++)if("Nova conexão SSH/SFTP".equals(String.valueOf(list.getItemAtPosition(i)))){
                list.performItemClick(list.getAdapter().getView(i,null,list),i,list.getAdapter().getItemId(i));clicked=true;break;
            }
            if(!clicked)throw new AssertionError("New connection missing");
        });
        waitForIdleSync();
        AlertDialog editor=(AlertDialog)field(a,"dialog");
        android.app.UiAutomation automation=getUiAutomation();
        AtomicReference<android.widget.EditText> portField=new AtomicReference<>();
        android.graphics.Rect portBounds=new android.graphics.Rect();
        runOnMainSync(()->{
            java.util.ArrayList<android.widget.EditText> all=new java.util.ArrayList<>();
            inputs(editor.getWindow().getDecorView(),all);
            if(all.size()!=5)throw new AssertionError("Unexpected connection fields: "+all.size());
            android.widget.EditText port=all.get(2);portField.set(port);port.requestFocus();
            portBounds.set(screenBounds(port));
        });
        waitForIdleSync();
        long tap=SystemClock.uptimeMillis();
        android.view.MotionEvent press=android.view.MotionEvent.obtain(tap,tap,android.view.MotionEvent.ACTION_DOWN,portBounds.centerX(),portBounds.centerY(),0);
        android.view.MotionEvent release=android.view.MotionEvent.obtain(tap,tap+40,android.view.MotionEvent.ACTION_UP,portBounds.centerX(),portBounds.centerY(),0);
        try{check(automation.injectInputEvent(press,true)&&automation.injectInputEvent(release,true),"Port touch refused");}
        finally{press.recycle();release.recycle();}
        waitForIdleSync();Thread.sleep(400);
        runOnMainSync(()->{
            android.widget.EditText port=portField.get();port.requestFocus();
            a.getSystemService(android.view.inputmethod.InputMethodManager.class).showSoftInput(port,android.view.inputmethod.InputMethodManager.SHOW_IMPLICIT);
            if(android.os.Build.VERSION.SDK_INT>=30&&port.getWindowInsetsController()!=null)
                port.getWindowInsetsController().show(android.view.WindowInsets.Type.ime());
        });
        android.accessibilityservice.AccessibilityServiceInfo info=automation.getServiceInfo();
        info.flags|=android.accessibilityservice.AccessibilityServiceInfo.FLAG_RETRIEVE_INTERACTIVE_WINDOWS;
        automation.setServiceInfo(info);
        android.graphics.Rect keyboard=null;
        long deadline=SystemClock.elapsedRealtime()+10000;
        while(SystemClock.elapsedRealtime()<deadline){
            for(android.view.accessibility.AccessibilityWindowInfo win:automation.getWindows()){
                if(win.getType()==android.view.accessibility.AccessibilityWindowInfo.TYPE_INPUT_METHOD){
                    android.graphics.Rect rect=new android.graphics.Rect();win.getBoundsInScreen(rect);
                    if(!rect.isEmpty()){keyboard=rect;break;}
                }
            }
            if(keyboard!=null)break;
            Thread.sleep(100);
        }
        if(keyboard==null){
            AtomicReference<android.graphics.Rect> insetBounds=new AtomicReference<>();
            AtomicReference<String> detail=new AtomicReference<>();
            runOnMainSync(()->{
                View decor=editor.getWindow().getDecorView();android.view.WindowInsets insets=decor.getRootWindowInsets();
                boolean visible=android.os.Build.VERSION.SDK_INT>=30&&insets!=null&&insets.isVisible(android.view.WindowInsets.Type.ime());
                detail.set("windowFocus="+decor.hasWindowFocus()+" portFocus="+portField.get().hasFocus()+" imeInsetsVisible="+visible);
                if(visible){
                    int bottom=insets.getInsets(android.view.WindowInsets.Type.ime()).bottom;
                    android.graphics.Rect display=a.getWindowManager().getCurrentWindowMetrics().getBounds();
                    if(bottom>0)insetBounds.set(new android.graphics.Rect(display.left,display.bottom-bottom,display.right,display.bottom));
                }
            });
            keyboard=insetBounds.get();
            check(keyboard!=null,"IME not observed; geometry inconclusive: "+detail.get());
        }
        Thread.sleep(350);
        final android.graphics.Rect ime=keyboard;
        AtomicReference<String> evidence=new AtomicReference<>();
        AtomicReference<String> geometryError=new AtomicReference<>();
        runOnMainSync(()->{
            android.widget.Button cancel=editor.getButton(AlertDialog.BUTTON_NEGATIVE),ok=editor.getButton(AlertDialog.BUTTON_POSITIVE);
            if(cancel==null||ok==null)throw new AssertionError("Dialog actions missing");
            android.graphics.Rect cb=screenBounds(cancel),ob=screenBounds(ok);
            evidence.set("IME="+ime+" CANCEL="+cb+" CONTINUE="+ob);
            if(android.graphics.Rect.intersects(ime,cb)||android.graphics.Rect.intersects(ime,ob))
                geometryError.set("IME overlaps dialog actions: "+evidence.get());
            else if(!cancel.getGlobalVisibleRect(new android.graphics.Rect())||!ok.getGlobalVisibleRect(new android.graphics.Rect()))
                geometryError.set("Dialog actions not visible: "+evidence.get());
        });
        check(geometryError.get()==null,geometryError.get());
        android.graphics.Rect action=new android.graphics.Rect();
        runOnMainSync(()->action.set(screenBounds(editor.getButton(AlertDialog.BUTTON_NEGATIVE))));
        long when=SystemClock.uptimeMillis();
        android.view.MotionEvent down=android.view.MotionEvent.obtain(when,when,android.view.MotionEvent.ACTION_DOWN,action.centerX(),action.centerY(),0);
        android.view.MotionEvent up=android.view.MotionEvent.obtain(when,when+40,android.view.MotionEvent.ACTION_UP,action.centerX(),action.centerY(),0);
        try{check(automation.injectInputEvent(down,true)&&automation.injectInputEvent(up,true),"Cancel touch injection refused");}
        finally{down.recycle();up.recycle();}
        waitForIdleSync();Thread.sleep(300);
        check(!editor.isShowing(),"Cancel touch did not dismiss editor");
        System.out.println("ELITE_E176_SSH_IME_GEOMETRY "+evidence.get());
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
            if(sshImeOnly){
                verifySshIme(a);out.putString("stream","ELITE_E176_SSH_IME_CANCEL_OK\n");code=Activity.RESULT_OK;
            }else if(renameOnly){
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
