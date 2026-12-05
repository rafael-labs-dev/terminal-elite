package com.terminal.elite.debian.test;

import android.app.Activity;
import android.app.AlertDialog;
import android.app.Instrumentation;
import android.app.Notification;
import android.app.NotificationManager;
import android.content.Intent;
import android.os.Bundle;
import android.os.SystemClock;
import android.service.notification.StatusBarNotification;
import com.terminal.elite.engine.SessionRegistry;
import java.io.IOException;
import java.util.concurrent.atomic.AtomicReference;

/** Real posted notification and its immutable PendingIntents, with consent
 * already granted by the device owner. No permission changes by the test. */
@SuppressWarnings("deprecation")
public final class DebianNotificationInstrumentation extends Instrumentation {
    @Override public void onCreate(Bundle args){super.onCreate(args);start();}
    private static void check(boolean ok,String reason)throws IOException{if(!ok)throw new IOException(reason);}
    private static Notification await(NotificationManager manager,String count,String action)throws Exception{
        String last="no notification";
        long end=SystemClock.elapsedRealtime()+12000;
        while(SystemClock.elapsedRealtime()<end){
            for(StatusBarNotification sb:manager.getActiveNotifications()){
                if(sb.getId()!=501)continue;
                Notification n=sb.getNotification();
                CharSequence content=n.extras.getCharSequence(Notification.EXTRA_TEXT);
                last=String.valueOf(content)+" / "+(n.actions==null?"no actions":java.util.Arrays.toString(java.util.Arrays.stream(n.actions).map(a->a.title).toArray()));
                if(content==null||!content.toString().startsWith(count+" ·"))continue;
                if(n.actions==null||n.actions.length!=3||!action.contentEquals(n.actions[1].title))continue;
                return n;
            }
            Thread.sleep(100);
        }
        throw new IOException("Notification state unavailable: "+count+" / "+action+"; observed: "+last);
    }
    private static Object field(Object obj,String name){
        try{java.lang.reflect.Field f=obj.getClass().getDeclaredField(name);f.setAccessible(true);return f.get(obj);}
        catch(ReflectiveOperationException e){throw new AssertionError(e);}
    }
    private boolean foreground(DebianTestApplication owner){
        android.app.ActivityManager am=owner.getSystemService(android.app.ActivityManager.class);
        for(android.app.ActivityManager.RunningServiceInfo s:am.getRunningServices(20))
            if(s.service.getClassName().equals(DebianTestService.class.getName())&&s.foreground)return true;
        return false;
    }
    private void awaitForeground(DebianTestApplication owner,boolean expected)throws Exception{
        long end=SystemClock.elapsedRealtime()+12000;
        while(SystemClock.elapsedRealtime()<end){if(foreground(owner)==expected)return;Thread.sleep(100);}
        throw new IOException("Foreground state mismatch");
    }
    private boolean wakeHeld()throws IOException{
        try(android.os.ParcelFileDescriptor fd=getUiAutomation().executeShellCommand("dumpsys power");
            java.io.BufferedReader reader=new java.io.BufferedReader(new java.io.InputStreamReader(
                new java.io.FileInputStream(fd.getFileDescriptor()),java.nio.charset.StandardCharsets.UTF_8))){
            boolean section=false,found=false,complete=false;String line;
            while((line=reader.readLine())!=null){
                if(line.startsWith("Wake Locks: size="))section=true;
                else if(section&&line.startsWith("Suspend Blockers:")){complete=true;break;}
                else if(section&&line.contains("TerminalElite:sessions"))found=true;
            }
            check(complete,"Active wake lock section unavailable");
            return found;
        }
    }
    private void awaitWake(boolean expected)throws Exception{
        long end=SystemClock.elapsedRealtime()+8000;
        while(SystemClock.elapsedRealtime()<end){if(wakeHeld()==expected)return;Thread.sleep(150);}
        throw new IOException("Wake lock state mismatch: expected "+expected);
    }
    private static String constant(String name)throws Exception{
        java.lang.reflect.Field f=DebianTestService.class.getDeclaredField(name);
        f.setAccessible(true);return (String)f.get(null);
    }
    private void serviceAction(DebianTestApplication owner,String action,String token){
        runOnMainSync(()->owner.startService(new Intent(owner,DebianTestService.class)
            .setAction(action).putExtra("elite_notification_token",token)));
    }
    private void denied(DebianTestApplication owner,DebianTestActivity shown,NotificationManager manager,Bundle result)throws Exception{
        check(!manager.areNotificationsEnabled(),"Expected denied notifications");
        awaitForeground(owner,true);awaitWake(false);
        SessionRegistry.Entry first=owner.sessions().selected();
        check(first!=null,"No selected session");
        AtomicReference<Throwable> failure=new AtomicReference<>();
        runOnMainSync(()->{try{owner.create(null,null);owner.foreground();}catch(Exception e){failure.set(e);}});
        check(failure.get()==null,"Second session failed: "+failure.get());
        long end=SystemClock.elapsedRealtime()+12000;
        while(SystemClock.elapsedRealtime()<end){
            if(owner.sessions().entries().stream().allMatch(e->e.controller().state()==com.terminal.elite.engine.SessionController.State.RUNNING))break;
            Thread.sleep(100);
        }
        check(owner.sessions().entries().size()==2&&owner.sessions().entries().stream().allMatch(e->e.controller().state()==com.terminal.elite.engine.SessionController.State.RUNNING),"Sessions not running");
        result.putString("denied","ELITE_NOTIFICATION_DENIED_FOREGROUND_SESSIONS_OK");
        verifyLifecycle(owner,shown,result);
        String acquire=constant("ACTION_WAKE"),token=constant("TOKEN");
        serviceAction(owner,acquire,token);awaitWake(true);
        runOnMainSync(owner::endSessions);awaitForeground(owner,false);awaitWake(false);
        check(owner.sessions().activeWorkers()==0&&!manager.areNotificationsEnabled(),"Cleanup or permission state mismatch");
        result.putString("cleanup","ELITE_NOTIFICATION_ZERO_WORKERS_WAKE_RELEASE_OK");
    }
    // Use an already-running disposable shell as a stand-in for the APT controller.
    // No package transaction or live production session is interrupted by this test.
    private void verifyAptEndGuard(DebianTestApplication owner,Bundle result)throws Exception{
        check(!"com.terminal.elite".equals(owner.getPackageName()),"Disposable audit package required");
        SessionRegistry.Entry active=owner.sessions().selected();
        check(active!=null&&!active.controller().isTerminated(),"Live fixture required");
        int count=owner.sessions().entries().size();
        java.lang.reflect.Field preparing=DebianTestApplication.class.getDeclaredField("packagePreparing");
        java.lang.reflect.Field operation=DebianTestApplication.class.getDeclaredField("packageOperation");
        preparing.setAccessible(true);operation.setAccessible(true);
        synchronized(owner){
            check(!preparing.getBoolean(owner)&&operation.get(owner)==null,"Clean APT fixture required");
            try{
                for(boolean background:new boolean[]{true,false}){
                    preparing.setBoolean(owner,background);
                    operation.set(owner,background?null:active);
                    boolean rejected=false;
                    try{owner.endSessionsFromNotification();}
                    catch(IOException expected){rejected=expected.getMessage().contains("operação APT");}
                    check(rejected,"Global end accepted an active APT operation");
                    check(owner.sessions().entries().size()==count&&!active.controller().isTerminated(),"APT guard changed sessions");
                }
            }finally{preparing.setBoolean(owner,false);operation.set(owner,null);}
        }
        result.putString("apt_end_guard","ELITE_APT_ACTIVE_END_GUARD_OK");
    }
    private void verifyLifecycle(DebianTestApplication owner,DebianTestActivity shown,Bundle result)throws Exception{
        verifyAptEndGuard(owner,result);
        awaitForeground(owner,true);awaitWake(false);
        // External-style launcher action without the private process token must not open confirmation.
        runOnMainSync(()->shown.startActivity(new Intent(owner,DebianTestActivity.class)
            .setAction(DebianTestService.ACTION_CONFIRM_END).addFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP|Intent.FLAG_ACTIVITY_SINGLE_TOP)));
        waitForIdleSync();
        runOnMainSync(()->{AlertDialog d=(AlertDialog)field(shown,"dialog");if(d!=null&&d.isShowing())throw new AssertionError("Forged confirmation shown");});
        String acquire=constant("ACTION_WAKE"),release=constant("ACTION_RELEASE"),token=constant("TOKEN");
        serviceAction(owner,acquire,"invalid");Thread.sleep(300);awaitWake(false);
        serviceAction(owner,acquire,token);awaitWake(true);
        // A repeated acquire must not invert or release the state.
        serviceAction(owner,acquire,token);Thread.sleep(300);awaitWake(true);
        serviceAction(owner,release,token);awaitWake(false);
        serviceAction(owner,release,token);awaitWake(false);
        result.putString("actions","ELITE_NOTIFICATION_TOKEN_AND_EXPLICIT_WAKE_OK");
        serviceAction(owner,acquire,token);awaitWake(true);
        runOnMainSync(()->owner.stopService(new Intent(owner,DebianTestService.class)));
        awaitForeground(owner,false);awaitWake(false);
        check(owner.sessions().entries().size()==2&&owner.sessions().activeWorkers()==2,"Service stop killed sessions");
        runOnMainSync(owner::foreground);awaitForeground(owner,true);awaitWake(false);
        check(owner.sessions().entries().size()==2,"Restart changed sessions");
        result.putString("restart","ELITE_NOTIFICATION_SERVICE_RECREATION_OK");
    }
    private void verifyViews(DebianTestActivity shown,Notification n,String count,Bundle result)throws Exception{
        AtomicReference<Throwable> error=new AtomicReference<>();
        runOnMainSync(()->{
            try{
                int title=shown.getResources().getIdentifier("elite_notification_title","id",shown.getPackageName());
                int status=shown.getResources().getIdentifier("elite_notification_status","id",shown.getPackageName());
                int env=shown.getResources().getIdentifier("elite_notification_environment","id",shown.getPackageName());
                float density=shown.getResources().getDisplayMetrics().density;
                int width=Math.min(Math.round(320*density),shown.getResources().getDisplayMetrics().widthPixels);
                for(boolean expanded:new boolean[]{false,true}){
                    android.widget.FrameLayout parent=new android.widget.FrameLayout(shown);
                    android.view.View view=(expanded?n.bigContentView:n.contentView).apply(shown,parent);
                    view.measure(android.view.View.MeasureSpec.makeMeasureSpec(width,android.view.View.MeasureSpec.EXACTLY),
                        android.view.View.MeasureSpec.makeMeasureSpec(0,android.view.View.MeasureSpec.UNSPECIFIED));
                    view.layout(0,0,view.getMeasuredWidth(),view.getMeasuredHeight());
                    android.widget.TextView t=view.findViewById(title),c=view.findViewById(status);
                    check(t!=null&&c!=null&&"Terminal Elite em execução".contentEquals(t.getText())
                        &&c.getText().toString().startsWith(count),"RemoteViews text mismatch");
                    check(view.getMeasuredHeight()>0&&t.getWidth()>0&&c.getWidth()>0,"RemoteViews empty geometry");
                    if(expanded){
                        android.widget.TextView state=view.findViewById(env);
                        check(state!=null&&state.getText().toString().contains("Ambiente Debian pronto"),"Expanded state missing");
                    }
                    result.putString(expanded?"expanded_height_dp":"compact_height_dp",Integer.toString(Math.round(view.getMeasuredHeight()/density)));
                }
            }catch(Exception|AssertionError e){error.set(e);}
        });
        check(error.get()==null,"RemoteViews rendering: "+error.get());
        result.putString("views","ELITE_NOTIFICATION_COMPACT_EXPANDED_REMOTE_VIEWS_OK");
    }
    private void verifyBackground(DebianTestApplication owner,DebianTestActivity shown,Notification n,
                                  SessionRegistry.Entry selected,Bundle result)throws Exception{
        AtomicReference<Boolean> moved=new AtomicReference<>(false);
        runOnMainSync(()->moved.set(shown.moveTaskToBack(true)));
        check(moved.get(),"Unable to background audit task");
        long end=SystemClock.elapsedRealtime()+8000;
        while(SystemClock.elapsedRealtime()<end&&Boolean.TRUE.equals(field(shown,"visible")))Thread.sleep(100);
        check(Boolean.FALSE.equals(field(shown,"visible")),"Audit activity not stopped");
        awaitForeground(owner,true);
        long cpu=android.os.Process.getElapsedCpuTime(),wall=SystemClock.elapsedRealtime();
        Thread.sleep(5000);
        result.putString("idle_process_cpu_ms",Long.toString(android.os.Process.getElapsedCpuTime()-cpu));
        result.putString("idle_sample_wall_ms",Long.toString(SystemClock.elapsedRealtime()-wall));
        check(owner.sessions().activeWorkers()==2,"Background session count changed");
        String marker="ELITE_BACKGROUND_" + Long.toHexString(SystemClock.elapsedRealtime());
        String command="echo "+marker.substring(0,16)+"'" +marker.substring(16)+"'\n";
        check(selected.controller().send(command.getBytes(java.nio.charset.StandardCharsets.UTF_8)),"Background input rejected");
        end=SystemClock.elapsedRealtime()+10000;boolean found=false;
        while(SystemClock.elapsedRealtime()<end){
            com.terminal.elite.engine.SessionController.Frame f=selected.controller().frame();
            if(f!=null)for(int r=0;r<f.rows();r++){
                StringBuilder line=new StringBuilder();
                for(int c=0;c<f.columns();c++)if(f.width(r,c)!=0)line.appendCodePoint(f.codepoint(r,c));
                if(line.toString().trim().equals(marker)){found=true;break;}
            }
            if(found)break;Thread.sleep(100);
        }
        check(found,"Real background shell output not observed");
        check(Boolean.FALSE.equals(field(shown,"visible")),"Activity unexpectedly visible");
        // Deliver the actual notification PendingIntent. On Android 14+ the
        // instrumentation sender must explicitly opt in to background activity launch.
        android.app.ActivityOptions options=android.app.ActivityOptions.makeBasic();
        if(android.os.Build.VERSION.SDK_INT>=34)
            options.setPendingIntentBackgroundActivityStartMode(android.app.ActivityOptions.MODE_BACKGROUND_ACTIVITY_START_ALLOWED);
        n.actions[0].actionIntent.send(owner,0,null,null,null,null,options.toBundle());
        end=SystemClock.elapsedRealtime()+10000;
        while(SystemClock.elapsedRealtime()<end&&!Boolean.TRUE.equals(field(shown,"visible")))Thread.sleep(100);
        check(Boolean.TRUE.equals(field(shown,"visible")),"Open did not restore background activity");
        check(owner.sessions().selectedId()==selected.id()&&owner.sessions().activeWorkers()==2,"Open changed sessions");
        result.putString("background","ELITE_NOTIFICATION_BACKGROUND_PTY_AND_REOPEN_OK");
    }
    private void verifyTimeout(DebianTestApplication owner,Bundle result)throws Exception{
        android.os.PowerManager pm=owner.getSystemService(android.os.PowerManager.class);
        java.lang.reflect.Field field=DebianTestService.class.getDeclaredField("WAKE_LIMIT_MS");
        field.setAccessible(true);
        check(field.getLong(null)==1800000L,"Production duration changed");
        android.os.PowerManager.WakeLock lock=DebianTestService.acquireTimedWake(pm,"TerminalElite:audit-timeout",1200);
        try{
            check(lock.isHeld(),"Timed wake not acquired");
            long start=SystemClock.elapsedRealtime(),end=start+8000;
            while(lock.isHeld()&&SystemClock.elapsedRealtime()<end)Thread.sleep(100);
            check(!lock.isHeld(),"Timed wake did not expire");
            result.putString("timeout_ms",Long.toString(SystemClock.elapsedRealtime()-start));
            result.putString("timeout","ELITE_REAL_TIMED_WAKE_EXPIRY_OK");
        }finally{if(lock.isHeld())lock.release();}
    }
    private boolean containsOwnText(android.view.accessibility.AccessibilityNodeInfo node,String expected){
        if(node==null)return false;
        try{
            CharSequence t=node.getText();
            if(t!=null&&t.toString().contains(expected))return true;
            for(int i=0;i<node.getChildCount();i++)if(containsOwnText(node.getChild(i),expected))return true;
            return false;
        }finally{node.recycle();}
    }
    private void shellCommand(String cmd)throws IOException{
        try(android.os.ParcelFileDescriptor fd=getUiAutomation().executeShellCommand(cmd);
            java.io.InputStream in=new java.io.FileInputStream(fd.getFileDescriptor())){
            byte[] bytes=new byte[512];while(in.read(bytes)!=-1){}
        }
    }
    private void verifySystemUi(Bundle result)throws Exception{
        // Inspect only the app's exact labels, never persist the notification tree.
        try{
            shellCommand("cmd statusbar expand-notifications");
            long end=SystemClock.elapsedRealtime()+8000;
            boolean title=false,count=false;
            while(SystemClock.elapsedRealtime()<end){
                title=containsOwnText(getUiAutomation().getRootInActiveWindow(),"Terminal Elite em execução");
                count=containsOwnText(getUiAutomation().getRootInActiveWindow(),"2 sessões ativas");
                if(title&&count)break;Thread.sleep(200);
            }
            check(title&&count,"Own notification labels unavailable in SystemUI");
            result.putString("systemui","ELITE_REAL_SYSTEMUI_NOTIFICATION_LABELS_OK");
        }finally{shellCommand("cmd statusbar collapse");Thread.sleep(300);}
    }
    @Override public void onStart(){
        Bundle result=new Bundle();int code=Activity.RESULT_CANCELED;
        DebianTestApplication owner=(DebianTestApplication)getTargetContext().getApplicationContext();
        DebianTestActivity activity=null;
        try{
            owner.setInstrumentationMode();
            NotificationManager manager=owner.getSystemService(NotificationManager.class);
            boolean granted=manager.areNotificationsEnabled();
            if("com.terminal.elite.debian.test".equals(owner.getPackageName())){
                check(!granted,"Fresh denied fixture expected");
                // Avoid prompting in this disposable package; never change system permission.
                owner.getSharedPreferences("DebianTestActivity",0).edit().putBoolean("notification-requested",true).commit();
                owner.prepare();
            }
            verifyTimeout(owner,result);
            activity=(DebianTestActivity)startActivitySync(new Intent(owner,DebianTestActivity.class).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
            DebianTestActivity shown=activity;
            long end=SystemClock.elapsedRealtime()+20000;
            while(shown.screen()==null&&SystemClock.elapsedRealtime()<end)Thread.sleep(50);
            check(shown.screen()!=null,"Terminal did not start");
            if(!granted){
                denied(owner,shown,manager,result);code=Activity.RESULT_OK;return;
            }
            Notification one=await(manager,"1 sessão ativa","Manter dispositivo ativo");
            check((one.flags&Notification.FLAG_ONGOING_EVENT)!=0&&one.contentView!=null&&one.bigContentView!=null,"Custom ongoing notification absent");
            check("Terminal Elite em execução".contentEquals(one.extras.getCharSequence(Notification.EXTRA_TITLE)),"Incorrect notification title");
            check("Abrir".contentEquals(one.actions[0].title)&&"Encerrar".contentEquals(one.actions[2].title),"Incorrect notification actions");
            AtomicReference<Throwable> failure=new AtomicReference<>();
            runOnMainSync(()->{try{owner.create(null,null);owner.foreground();}catch(Exception e){failure.set(e);}});
            check(failure.get()==null,"Second session failed: "+failure.get());
            Notification two;
            try{two=await(manager,"2 sessões ativas","Manter dispositivo ativo");}
            catch(IOException problem){
                StringBuilder state=new StringBuilder();
                for(SessionRegistry.Entry e:owner.sessions().entries())state.append(e.id()).append(":").append(e.controller().state()).append(" ").append(e.controller().failure()).append("; ");
                throw new IOException(problem.getMessage()+"; sessions="+state,problem);
            }
            verifyLifecycle(owner,shown,result);
            two=await(manager,"2 sessões ativas","Manter dispositivo ativo");
            SessionRegistry.Entry selected=owner.sessions().selected();
            check(selected!=null,"No selected session");
            verifyViews(shown,two,"2 sessões ativas",result);
            check(two.visibility==Notification.VISIBILITY_PRIVATE,"Notification privacy changed");
            verifySystemUi(result);
            verifyBackground(owner,shown,two,selected,result);
            check(owner.sessions().selectedId()==selected.id(),"Open changed selected session");
            two.actions[1].actionIntent.send();
            Notification held=await(manager,"2 sessões ativas","Liberar dispositivo");
            awaitWake(true);
            result.putString("wake_acquired","ELITE_WAKE_ACQUIRED");
            held.actions[1].actionIntent.send();
            Notification released=await(manager,"2 sessões ativas","Manter dispositivo ativo");
            awaitWake(false);
            result.putString("wake_released","ELITE_WAKE_RELEASED");
            released.actions[1].actionIntent.send();
            held=await(manager,"2 sessões ativas","Liberar dispositivo");
            held.actions[2].actionIntent.send();
            AtomicReference<AlertDialog> confirm=new AtomicReference<>();
            end=SystemClock.elapsedRealtime()+8000;
            while(SystemClock.elapsedRealtime()<end){
                runOnMainSync(()->{AlertDialog d=(AlertDialog)field(shown,"dialog");if(d!=null&&d.isShowing())confirm.set(d);});
                if(confirm.get()!=null)break;Thread.sleep(100);
            }
            check(confirm.get()!=null,"End confirmation missing");
            runOnMainSync(()->confirm.get().getButton(AlertDialog.BUTTON_NEGATIVE).performClick());
            check(owner.sessions().entries().size()==2,"Cancel ended sessions");
            held.actions[2].actionIntent.send();
            confirm.set(null);end=SystemClock.elapsedRealtime()+8000;
            while(SystemClock.elapsedRealtime()<end){
                runOnMainSync(()->{AlertDialog d=(AlertDialog)field(shown,"dialog");if(d!=null&&d.isShowing())confirm.set(d);});
                if(confirm.get()!=null)break;Thread.sleep(100);
            }
            check(confirm.get()!=null,"Second confirmation missing");
            int endingTask=shown.getTaskId();
            runOnMainSync(()->confirm.get().getButton(AlertDialog.BUTTON_POSITIVE).performClick());
            end=SystemClock.elapsedRealtime()+12000;
            boolean removed=false;
            while(SystemClock.elapsedRealtime()<end){
                removed=true;for(StatusBarNotification sb:manager.getActiveNotifications())if(sb.getId()==501)removed=false;
                if(removed&&owner.sessions().activeWorkers()==0)break;
                Thread.sleep(100);
            }
            check(removed&&owner.sessions().activeWorkers()==0,"Sessions or notification remained");
            end=SystemClock.elapsedRealtime()+10000;
            while(!shown.isDestroyed()&&SystemClock.elapsedRealtime()<end)Thread.sleep(100);
            check(shown.isDestroyed(),"Activity survived global end");
            android.app.ActivityManager tasks=owner.getSystemService(android.app.ActivityManager.class);
            for(android.app.ActivityManager.AppTask task:tasks.getAppTasks())
                check(task.getTaskInfo().taskId!=endingTask,"Application task survived global end");
            result.putString("task","ELITE_NOTIFICATION_TASK_REMOVED_OK");
            awaitForeground(owner,false);awaitWake(false);
            result.putString("cleanup","ELITE_NOTIFICATION_ZERO_WORKERS_WAKE_RELEASE_OK");
            result.putString("stream","ELITE_NOTIFICATION_ACTIONS_OK\n");
            code=Activity.RESULT_OK;
        }catch(Exception|AssertionError e){result.putString("stream","ELITE_NOTIFICATION_FAILED "+e+"\n");}
        finally{if(activity!=null){DebianTestActivity closing=activity;runOnMainSync(closing::finish);}owner.sessions().close();finish(code,result);}
    }
}
