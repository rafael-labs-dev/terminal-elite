package com.terminal.elite.testapp;

import android.app.Activity;
import android.app.ActivityManager;
import android.app.Application;
import android.app.Instrumentation;
import android.content.Intent;
import android.os.Bundle;
import android.os.SystemClock;
import android.view.View;
import android.view.ViewGroup;
import android.view.inputmethod.EditorInfo;
import android.view.inputmethod.InputConnection;
import android.widget.Button;
import com.terminal.elite.engine.SessionController;
import com.terminal.elite.engine.SessionRegistry;
import com.terminal.elite.engine.TerminalView;
import java.nio.charset.StandardCharsets;
import java.util.concurrent.atomic.AtomicReference;
import java.util.concurrent.atomic.AtomicInteger;

/** Instrumentation only; no production UI or user files. */
public final class EliteSessionInstrumentation extends Instrumentation {
    private static void check(boolean ok,String label) {if(!ok) throw new AssertionError(label);}
    private interface Condition {boolean ready();}
    private static void await(Condition c,String label) throws InterruptedException {
        long end=SystemClock.elapsedRealtime()+12000;
        while(!c.ready() && SystemClock.elapsedRealtime()<end) Thread.sleep(50);
        check(c.ready(),label);
    }
    private void ui(Runnable r) {
        AtomicReference<Throwable> error=new AtomicReference<>();
        runOnMainSync(()->{try{r.run();}catch(Throwable t){error.set(t);}});
        if(error.get()!=null) throw new AssertionError("UI assertion",error.get());
    }
    private static TerminalView terminal(View v) {
        if(v instanceof TerminalView) return (TerminalView)v;
        if(v instanceof ViewGroup) {
            ViewGroup g=(ViewGroup)v;
            for(int i=0;i<g.getChildCount();i++) {TerminalView t=terminal(g.getChildAt(i));if(t!=null)return t;}
        }
        return null;
    }
    private static Button button(View v,String label) {
        if(v instanceof Button && label.contentEquals(((Button)v).getText())) return (Button)v;
        if(v instanceof ViewGroup) {
            ViewGroup g=(ViewGroup)v;
            for(int i=0;i<g.getChildCount();i++) {Button b=button(g.getChildAt(i),label);if(b!=null)return b;}
        }
        return null;
    }
    private static void click(Activity a,String label) {
        Button b=button(a.getWindow().getDecorView(),label);
        check(b!=null && b.performClick(),"button "+label);
    }
    private static boolean line(SessionController c,String text) {
        SessionController.Frame f=c.frame();
        if(f==null || f.columns()<text.length()) return false;
        for(int r=0;r<f.rows();r++) {
            int n=0;
            while(n<text.length() && f.codepoint(r,n)==text.charAt(n)) n++;
            if(n==text.length() && (n==f.columns() || f.codepoint(r,n)==' ')) return true;
        }
        return false;
    }
    private static void command(SessionController c,String value) {
        check(c.send((value+"\n").getBytes(StandardCharsets.UTF_8)),"command queued");
    }
    @SuppressWarnings("deprecation")
    private boolean foregroundReportedByAndroid() {
        ActivityManager manager=getTargetContext().getSystemService(ActivityManager.class);
        for(ActivityManager.RunningServiceInfo info:manager.getRunningServices(64))
            if(info.service.getClassName().equals(EliteTestSessionService.class.getName()) && info.foreground) return true;
        return false;
    }
    private Intent launch() {
        return new Intent(getTargetContext(),EliteTestActivity.class).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK|Intent.FLAG_ACTIVITY_REORDER_TO_FRONT);
    }
    @Override public void onCreate(Bundle args) {super.onCreate(args);start();}
    @Override public void onStart() {
        Bundle result=new Bundle();
        AtomicReference<Activity> current=new AtomicReference<>();
        AtomicInteger resumed=new AtomicInteger(),stopped=new AtomicInteger(),destroyed=new AtomicInteger();
        EliteTestApplication app=(EliteTestApplication)getTargetContext().getApplicationContext();
        SessionRegistry registry=app.sessions();
        Application.ActivityLifecycleCallbacks listener=new Application.ActivityLifecycleCallbacks() {
            public void onActivityCreated(Activity a,Bundle b) {}
            public void onActivityStarted(Activity a) {}
            public void onActivityResumed(Activity a) {current.set(a);resumed.incrementAndGet();}
            public void onActivityPaused(Activity a) {}
            public void onActivityStopped(Activity a) {stopped.incrementAndGet();}
            public void onActivitySaveInstanceState(Activity a,Bundle b) {}
            public void onActivityDestroyed(Activity a) {destroyed.incrementAndGet();}
        };
        int code=Activity.RESULT_CANCELED;
        try {
            ui(()->app.registerActivityLifecycleCallbacks(listener));
            Activity first=startActivitySync(launch());
            await(()->current.get()==first && registry.selected()!=null,"initial Activity");
            SessionRegistry.Entry a=registry.selected();
            SessionController one=a.controller();
            await(()->one.state()==SessionController.State.RUNNING && one.frame()!=null,"first session live");
            await(()->app.foregroundRunning() && foregroundReportedByAndroid(),"Android foreground service");
            result.putString("foreground_service","PASS");
            AtomicReference<InputConnection> stale=new AtomicReference<>();
            ui(()->{
                TerminalView view=terminal(first.getWindow().getDecorView());
                check(view!=null,"first view");
                stale.set(view.onCreateInputConnection(new EditorInfo()));
                check(stale.get()!=null,"first IME");
            });
            // Command delayed until after the Activity leaves the screen.
            command(one,"sleep 3; printf '\\033[H\\033[2JELITE_%s\\n' BACKGROUND");
            ui(()->check(first.moveTaskToBack(true),"move task back"));
            await(()->stopped.get()>0,"Activity stopped");
            check(!line(one,"ELITE_BACKGROUND"),"background output not yet produced at onStop");
            ui(()->check(!stale.get().commitText("stale",1),"stale connection after stop"));
            await(()->line(one,"ELITE_BACKGROUND"),"real PTY output in background");
            check(app.foregroundRunning() && foregroundReportedByAndroid(),"service remains foreground");
            result.putString("background_pty","PASS");
            int oldResume=resumed.get();
            getTargetContext().startActivity(launch());
            await(()->resumed.get()>oldResume && current.get()!=null,"resume task");
            check(registry.get(a.id()).controller()==one,"same controller on return");
            Activity before=current.get();
            int oldDestroy=destroyed.get();
            ui(before::recreate);
            await(()->destroyed.get()>oldDestroy && current.get()!=before && current.get()!=null,"Activity recreation");
            check(registry.selected().id()==a.id() && registry.selected().controller()==one,"recreated Activity retains owner");
            command(one,"printf '\\033[H\\033[2JELITE_%s\\n' RECREATED");
            await(()->line(one,"ELITE_RECREATED"),"shell still responsive");
            result.putString("activity_recreate","PASS");
            Activity recreated=current.get();
            AtomicReference<InputConnection> oldConnection=new AtomicReference<>();
            ui(()->{
                TerminalView v=terminal(recreated.getWindow().getDecorView());
                check(v!=null,"recreated view");
                oldConnection.set(v.onCreateInputConnection(new EditorInfo()));
                click(recreated,"+");
                check(registry.selected().id()!=a.id(),"new tab selected");
                check(!oldConnection.get().commitText("stale-switch",1),"old tab connection invalidated");
            });
            SessionRegistry.Entry b=registry.selected();
            SessionController two=b.controller();
            await(()->two.state()==SessionController.State.RUNNING && two.frame()!=null,"second session live");
            command(one,"printf '\\033[H\\033[2JELITE_%s\\n' FIRST");
            command(two,"printf '\\033[H\\033[2JELITE_%s\\n' SECOND");
            await(()->line(one,"ELITE_FIRST") && line(two,"ELITE_SECOND"),"two independent screens");
            check(!line(one,"ELITE_SECOND") && !line(two,"ELITE_FIRST"),"isolation");
            ui(()->{
                click(recreated,a.name());
                check(registry.selected().id()==a.id(),"first tab selected by UI");
                click(recreated,b.name());
                check(registry.selected().id()==b.id(),"second tab selected by UI");
                check(registry.rename(b.id(),"Sessão renomeada"),"rename");
                // Re-render by selecting the first tab, then select the renamed tab.
                click(recreated,a.name());
                click(recreated,"Sessão renomeada");
                check(registry.selected().name().equals("Sessão renomeada"),"renamed tab selected");
            });
            AtomicReference<InputConnection> selectedConnection=new AtomicReference<>();
            ui(()->{
                TerminalView v=terminal(recreated.getWindow().getDecorView());
                selectedConnection.set(v.onCreateInputConnection(new EditorInfo()));
                check(selectedConnection.get()!=null &&
                    selectedConnection.get().commitText("printf 'ELITE_%s\\n' SELECTED",1),"input on selected tab");
                check(selectedConnection.get().performEditorAction(EditorInfo.IME_ACTION_NONE),"selected tab enter");
            });
            await(()->line(two,"ELITE_SELECTED"),"selected tab gets actual IME input");
            check(!line(one,"ELITE_SELECTED"),"selected input did not reach first session");
            result.putString("switch_rename_isolate","PASS");
            result.putString("selected_tab_ime","PASS");
            command(two,"exit 7");
            check(two.awaitTermination(5000) && two.state()==SessionController.State.EXITED && Integer.valueOf(7).equals(two.exitCode()),"natural exit retained");
            check(two.frame()!=null,"final frame readable");
            ui(()->check(registry.remove(b.id()),"remove exited"));
            check(two.state()==SessionController.State.CLOSED && two.frame()==null && two.historyFrame()==null,"discard exited frame");
            check(registry.selected().id()==a.id(),"selection returns first");
            result.putString("natural_exit_cleanup","PASS");
            command(one,"exit 0");
            check(one.awaitTermination(5000) && one.state()==SessionController.State.EXITED,"last worker naturally exited");
            await(()->registry.activeWorkers()==0 && !app.foregroundRunning() && !foregroundReportedByAndroid(),"idle service stops");
            check(registry.occupiedSlots()==1 && one.frame()!=null,"exited tab does not keep foreground service");
            ui(()->check(registry.remove(a.id()),"remove last"));
            check(one.state()==SessionController.State.CLOSED && one.frame()==null,"last retained frame released");
            result.putString("service_auto_stop","PASS");
            // Reopen from visible Activity, not a sticky restart.
            AtomicReference<SessionRegistry.Entry> third=new AtomicReference<>();
            ui(()->{third.set(app.newSession());app.ensureForegroundFromActivity();});
            await(()->third.get().controller().state()==SessionController.State.RUNNING &&
                app.foregroundRunning() && foregroundReportedByAndroid(),"service restarts on user-visible create");
            ui(()->check(registry.remove(third.get().id()),"remove replacement"));
            check(third.get().controller().awaitTermination(5000),"replacement worker terminated");
            await(()->registry.activeWorkers()==0 && !app.foregroundRunning(),"replacement service stopped");
            result.putString("service_restart","PASS");
            result.putString("stream","ELITE_SESSION_INSTRUMENTATION_OK\n");
            code=Activity.RESULT_OK;
        } catch(Throwable failure) {
            result.putString("stream","ELITE_SESSION_INSTRUMENTATION_FAILED: "+failure+"\n");
        } finally {
            registry.close();
            Activity last=current.get();
            try {ui(()->{app.unregisterActivityLifecycleCallbacks(listener);if(last!=null)last.finish();});}
            catch(Throwable ignored) {}
        }
        finish(code,result);
    }
}
