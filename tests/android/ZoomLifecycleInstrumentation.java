package com.terminal.elite.zoomtest;

import android.app.Activity;
import android.app.AlertDialog;
import android.app.Instrumentation;
import android.content.Intent;
import android.graphics.Insets;
import android.os.Bundle;
import android.os.SystemClock;
import android.view.InputDevice;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewGroup;
import android.view.WindowInsets;
import com.terminal.elite.engine.SessionController;
import com.terminal.elite.engine.SessionRegistry;
import com.terminal.elite.engine.TerminalView;
import com.terminal.elite.product.BlackNeonScreen;
import java.util.concurrent.atomic.AtomicReference;

/** Remote emulator regression. All terminal UI, controller and JNI code
 * comes directly from the production source tree. This test uses synthetic
 * PTY output and never accesses user data or the production signing key. */
public final class ZoomLifecycleInstrumentation extends Instrumentation {
    public static final class HostActivity extends Activity {
        final SessionRegistry registry = new SessionRegistry();
        BlackNeonScreen screen;
        int number;
        void create(String name) {
            int id=++number;
            String script="stty -echo; printf '%s\\n' '"+marker(id)+"'; "
                +"printf '%s\\n' '"+unicode(id)+"'; "
                +"printf '\\033[?2004l\\342\\240\\213\\033[1G\\033[0K\\342\\240\\231\\033[1G\\033[0Kdone\\n'; "
                +"printf '\\033[?2004h%s\\n%s' '╭─ Terminal Elite ◆ /home/fixture' '╰─ ⟫ '; "
                +"while IFS= read -r value; do printf '%s\\n' \"$value\"; done";
            String[] env={"PATH=/system/bin","HOME="+getFilesDir(),"TERM=xterm-256color","LANG=C.UTF-8"};
            registry.create(name==null?"Sessão "+id:name,"/system/bin/sh",
                new String[]{"sh","-c",script},env,getFilesDir().getPath(),24,80);
        }
        @Override public void onCreate(Bundle saved) {
            super.onCreate(saved);
            create(null);
            screen=new BlackNeonScreen(this,new BlackNeonScreen.Host(){
                public SessionRegistry sessions(){return registry;}
                public void create(String name){HostActivity.this.create(name);}
                public void action(BlackNeonScreen.Action action){if(action==BlackNeonScreen.Action.EXIT)finish();}
                public String initialDirectory(SessionRegistry.Entry e){return "/home/fixture";}
                public String shell(SessionRegistry.Entry e){return "bash";}
                public String environment(){return "Debian (fixture)";}
            });
            setContentView(screen);
            getWindow().setDecorFitsSystemWindows(false);
            screen.setOnApplyWindowInsetsListener((v,insets)->{
                Insets safe=insets.getInsets(WindowInsets.Type.systemBars()|WindowInsets.Type.displayCutout()|WindowInsets.Type.ime());
                v.setPadding(safe.left,safe.top,safe.right,safe.bottom);return insets;
            });
        }
        @Override protected void onStart(){super.onStart();screen.start();}
        @Override protected void onStop(){screen.stop();super.onStop();}
        @Override protected void onDestroy(){registry.close();super.onDestroy();}
    }
    static String marker(int id){return "SESSION_"+id+"_0123456789_ABCDEFGHIJKLMNOPQRSTUVWXYZ_abcdefghijklmnopqrstuvwxyz_FIM";}
    static String unicode(int id){return "UNICODE_"+id+"_e\u0301界👩‍💻🇧🇷_FIM";}
    private static void check(boolean ok,String message){if(!ok)throw new AssertionError(message);}
    interface Condition{boolean ready();}
    private static void await(Condition c,String label)throws InterruptedException{
        long end=SystemClock.elapsedRealtime()+10000;
        while(!c.ready()&&SystemClock.elapsedRealtime()<end)Thread.sleep(25);
        check(c.ready(),label);
    }
    private void ui(Runnable task){
        AtomicReference<Throwable> error=new AtomicReference<>();
        runOnMainSync(()->{try{task.run();}catch(Throwable t){error.set(t);}});
        if(error.get()!=null)throw new AssertionError("UI: "+error.get(),error.get());
    }
    private boolean uiReady(Condition condition){
        AtomicReference<Boolean> value=new AtomicReference<>(false);
        ui(()->value.set(condition.ready()));return value.get();
    }
    private static View find(View v,String desc){
        if(v.getVisibility()!=View.VISIBLE)return null;
        if(desc.contentEquals(v.getContentDescription()==null?"":v.getContentDescription()))return v;
        if(v instanceof ViewGroup){ViewGroup g=(ViewGroup)v;for(int i=0;i<g.getChildCount();i++){
            View n=find(g.getChildAt(i),desc);if(n!=null)return n;
        }}
        return null;
    }
    private static void click(View root,String desc){
        View v=find(root,desc);check(v!=null&&v.performClick(),"click "+desc);
    }
    private static Object field(Object object,String name){
        try{java.lang.reflect.Field f=object.getClass().getDeclaredField(name);f.setAccessible(true);return f.get(object);}
        catch(ReflectiveOperationException e){throw new AssertionError(e);}
    }
    private static void event(View root,long down,long time,int action,float x,float y,float spread,int count){
        MotionEvent.PointerProperties[] p=new MotionEvent.PointerProperties[count];
        MotionEvent.PointerCoords[] c=new MotionEvent.PointerCoords[count];
        for(int i=0;i<count;i++){
            p[i]=new MotionEvent.PointerProperties();p[i].id=i;p[i].toolType=MotionEvent.TOOL_TYPE_FINGER;
            c[i]=new MotionEvent.PointerCoords();c[i].x=x+(i==0?-spread:spread);c[i].y=y;c[i].pressure=1;c[i].size=1;
        }
        MotionEvent e=MotionEvent.obtain(down,time,action,count,p,c,0,0,1,1,0,0,InputDevice.SOURCE_TOUCHSCREEN,0);
        try{root.dispatchTouchEvent(e);}finally{e.recycle();}
    }
    private void pinch(BlackNeonScreen screen,boolean enlarge){
        ui(()->{
            TerminalView terminal=screen.terminal();
            int[] a=new int[2],b=new int[2];terminal.getLocationOnScreen(a);screen.getLocationOnScreen(b);
            float x=a[0]-b[0]+terminal.getWidth()/2f,y=a[1]-b[1]+terminal.getHeight()/2f;
            float lo=terminal.getWidth()*.065f,hi=terminal.getWidth()*.42f;
            float start=enlarge?lo:hi,end=enlarge?hi:lo;
            long down=SystemClock.uptimeMillis(),t=down;
            event(screen,down,t,MotionEvent.ACTION_DOWN,x,y,start,1);
            event(screen,down,t+=16,MotionEvent.ACTION_POINTER_DOWN|(1<<MotionEvent.ACTION_POINTER_INDEX_SHIFT),x,y,start,2);
            for(int i=1;i<=24;i++)
                event(screen,down,t+=16,MotionEvent.ACTION_MOVE,x,y,start+(end-start)*i/24f,2);
            event(screen,down,t+=16,MotionEvent.ACTION_POINTER_UP|(1<<MotionEvent.ACTION_POINTER_INDEX_SHIFT),x,y,end,2);
            event(screen,down,t+=16,MotionEvent.ACTION_UP,x,y,end,1);
        });
    }
    private void zoom(BlackNeonScreen screen,boolean enlarge)throws Exception{
        for(int i=0;i<4;i++){pinch(screen,enlarge);Thread.sleep(80);}
        await(()->uiReady(()->enlarge?screen.terminal().textSizeSp()>=47.5f:screen.terminal().textSizeSp()<=8.2f),
            "pinch reached "+(enlarge?"maximum":"minimum"));
    }
    private void settled(BlackNeonScreen screen,SessionController c)throws Exception{
        await(()->uiReady(()->{
            TerminalView v=screen.terminal();SessionController.Frame f=c.frame();
            return field(v,"session")==c&&f!=null&&f==field(v,"displayed")
                &&f.rows()==(Integer)field(v,"requestedRows")&&f.columns()==(Integer)field(v,"requestedColumns");
        }),"selected controller/frame/geometry converge");
        Thread.sleep(120);
    }
    private static String logicalTranscript(SessionController.HistoryFrame f){
        StringBuilder out=new StringBuilder();
        for(int i=0;i<f.historyRows()+f.rows();i++){
            int back=i<f.historyRows()?f.historyRows()-i:0,row=i<f.historyRows()?0:i-f.historyRows();
            int info=f.rowInfo(back,row),used=info&1023;
            check(used<=f.columns(),"row width");
            for(int col=0;col<used;){
                int w=f.width(back,row,col);
                check(w>=1&&w<=2&&col+w<=f.columns(),"complete cell");
                if(w==2)check(col+1<used&&f.width(back,row,col+1)==0,"wide continuation");
                int cp=f.codepoint(back,row,col);if(cp!=0)out.appendCodePoint(cp);
                for(int k=0;k<9;k++){int m=f.mark(back,row,col,k);if(m==0)break;out.appendCodePoint(m);}
                col+=w;
            }
            if((info&1024)==0)out.append('\n');
        }
        return out.toString();
    }
    private void verify(SessionController c,int id,String step)throws Exception{
        long ticket=c.requestHistory();check(ticket>0,"history request");
        await(()->c.historyFrame()!=null&&c.historyFrame().request()>=ticket&&c.historyFrame().compatible(c.frame()),"coherent history");
        SessionController.HistoryFrame h=c.historyFrame();
        String transcript=logicalTranscript(h);
        System.out.println("ZOOM_EVIDENCE "+step+" session="+id+" rows="+h.rows()+" cols="+h.columns()+" history="+h.historyRows());
        if(!transcript.contains(marker(id))||!transcript.contains(unicode(id))||!transcript.contains("╭─ Terminal Elite ◆ /home/fixture")){
            System.out.println("ZOOM_LOSS "+step+" session="+id+" transcript="+transcript.replace("\n","|"));
            throw new AssertionError("content lost: "+step+" session="+id);
        }
        for(int other=1;other<=4;other++)if(other!=id)check(!transcript.contains(marker(other)),"mixed content");
    }
    private void exercise(HostActivity a,int id,SessionController c,String step)throws Exception{
        settled(a.screen,c);verify(c,id,step+" before");
        zoom(a.screen,true);settled(a.screen,c);verify(c,id,step+" max");
        zoom(a.screen,false);settled(a.screen,c);verify(c,id,step+" min");
    }
    private void select(HostActivity a,int id){
        ui(()->{a.screen.openDrawer();click(a.screen,"Sessão "+id);});
    }
    private void close(HostActivity a,int id){
        ui(()->{
            a.screen.openDrawer();click(a.screen,"Fechar Sessão "+id);
            AlertDialog d=(AlertDialog)field(a.screen,"sessionDialog");
            check(d!=null&&d.isShowing(),"close confirmation");
            d.getButton(AlertDialog.BUTTON_POSITIVE).performClick();a.screen.closeDrawer();
        });
    }
    @Override public void onCreate(Bundle args){super.onCreate(args);start();}
    @Override public void onStart(){
        Bundle result=new Bundle();HostActivity a=null;int code=Activity.RESULT_CANCELED;
        try{
            a=(HostActivity)startActivitySync(new Intent(getTargetContext(),HostActivity.class).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
            final HostActivity activity=a;
            SessionController[] c=new SessionController[4];
            for(int id=1;id<=4;id++){
                if(id>1)ui(()->click(activity.screen,"Nova sessão"));
                c[id-1]=activity.registry.selected().controller();
                final SessionController current=c[id-1];
                await(()->current.state()==SessionController.State.RUNNING&&current.frame()!=null,"running session");
                // Running means the native PTY is open, not that its entire
                // startup output has reached an immutable frame. Wait for the
                // final prompt tail before testing preservation, but fail if
                // it never arrives; do not clear or redraw the transcript.
                await(()->{
                    SessionController.Frame f=current.frame();
                    if(f==null)return false;
                    for(int row=0;row<f.rows();row++)
                        for(int col=0;col<f.columns();col++)
                            if(f.codepoint(row,col)==0x27eb)return true;
                    return false;
                },"startup prompt tail received session "+id);
                exercise(activity,id,current,"created");
                // New session while the current font and keyboard state remain active.
                ui(()->activity.screen.terminal().performClick());
                Thread.sleep(300);
            }
            for(int id=4;id>=3;id--){close(activity,id);check(c[id-1].awaitTermination(5000),"closed worker");}
            for(int id=2;id>=1;id--){select(activity,id);exercise(activity,id,c[id-1],"after-close");}
            result.putString("proof","FOUR_SESSION_LIFECYCLE_ZOOM_OK");code=Activity.RESULT_OK;
        }catch(Throwable error){error.printStackTrace();result.putString("failure",error.toString());}
        finally{
            if(a!=null){HostActivity activity=a;ui(()->activity.finish());}
            finish(code,result);
        }
    }
}
