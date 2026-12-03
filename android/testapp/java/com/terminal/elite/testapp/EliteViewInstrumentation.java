package com.terminal.elite.testapp;

import android.app.Activity;
import android.app.Instrumentation;
import android.content.Intent;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.os.Build;
import android.os.Bundle;
import android.view.View;
import android.view.ViewGroup;
import android.view.WindowInsets;
import android.view.inputmethod.EditorInfo;
import android.view.inputmethod.InputConnection;
import android.view.inputmethod.InputMethodManager;
import com.terminal.elite.engine.SessionController;
import com.terminal.elite.engine.TerminalView;
import java.util.concurrent.atomic.AtomicBoolean;

/** Test-only instrumentation. Never packaged in the production application. */
public final class EliteViewInstrumentation extends Instrumentation {
    private static void check(boolean ok,String label) {
        if(!ok) throw new AssertionError(label);
    }
    private static TerminalView find(View v) {
        if(v instanceof TerminalView) return (TerminalView)v;
        if(v instanceof ViewGroup) {
            ViewGroup g=(ViewGroup)v;
            for(int i=0;i<g.getChildCount();i++) {
                TerminalView found=find(g.getChildAt(i));
                if(found!=null) return found;
            }
        }
        return null;
    }
    private interface Condition { boolean getAsBoolean(); }
    private static void await(Condition condition,String label) throws InterruptedException {
        long limit=android.os.SystemClock.elapsedRealtime()+10000;
        while(!condition.getAsBoolean() && android.os.SystemClock.elapsedRealtime()<limit)
            Thread.sleep(50);
        check(condition.getAsBoolean(),label);
    }
    private static boolean hasLine(SessionController.Frame f,String expected) {
        if(f==null || f.columns()<expected.length()) return false;
        for(int r=0;r<f.rows();r++) {
            int c=0;
            while(c<expected.length() && f.codepoint(r,c)==expected.charAt(c)) c++;
            if(c!=expected.length()) continue;
            while(c<f.columns() && f.codepoint(r,c)==' ') c++;
            if(c==f.columns()) return true;
        }
        return false;
    }
    private static boolean prefixAt(SessionController.Frame f,int row,String expected) {
        if(f==null || row<0 || row>=f.rows() || f.columns()<expected.length()) return false;
        for(int i=0;i<expected.length();i++) if(f.codepoint(row,i)!=expected.charAt(i)) return false;
        return true;
    }
    private static boolean unicodeRow(SessionController.Frame f) {
        return prefixAt(f,0,"a\u00e7\u00e3o e") &&
            f.mark(0,5,0)==0x301 && f.codepoint(0,6)==' ' &&
            f.codepoint(0,7)==0x4e2d && f.width(0,7)==2 && f.width(0,8)==0 &&
            f.codepoint(0,9)==' ' && f.codepoint(0,10)==0x1f1e7 &&
            f.mark(0,10,0)==0x1f1f7 && f.width(0,10)==2 && f.width(0,11)==0;
    }
    private boolean imeVisible(TerminalView view) {
        AtomicBoolean visible=new AtomicBoolean();
        ui(()->{
            WindowInsets insets=view.getRootWindowInsets();
            visible.set(insets!=null && insets.isVisible(WindowInsets.Type.ime()));
        });
        return visible.get();
    }
    private static boolean renderedColor(TerminalView view,int color) {
        int w=view.getWidth(),h=view.getHeight();
        if(w<=0 || h<=0) return false;
        Bitmap bitmap=Bitmap.createBitmap(w,h,Bitmap.Config.ARGB_8888);
        try {
            view.draw(new Canvas(bitmap));
            int matches=0;
            for(int y=0;y<h;y+=2)
                for(int x=0;x<w;x+=2)
                    if(bitmap.getPixel(x,y)==color && ++matches>=8) return true;
            return false;
        } finally { bitmap.recycle(); }
    }
    private void ui(Runnable work) {
        final Throwable[] error={null};
        runOnMainSync(()->{try {work.run();}catch(Throwable t){error[0]=t;}});
        if(error[0]!=null) throw new AssertionError("UI assertion",error[0]);
    }
    @Override public void onCreate(Bundle args) { super.onCreate(args); start(); }
    @Override public void onStart() {
        Bundle result=new Bundle();
        Activity activity=null;
        EliteTestApplication owner=null;
        int code=Activity.RESULT_CANCELED;
        try {
            Intent intent=new Intent(getTargetContext(),EliteTestActivity.class);
            intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
            activity=startActivitySync(intent);
            final Activity a=activity;
            owner=(EliteTestApplication)a.getApplication();
            final SessionController session=owner.sessions().selected().controller();
            final TerminalView[] view={null};
            final InputConnection[] conn={null};
            await(()->session.state()==SessionController.State.RUNNING,"app UID PTY running");
            ui(()->{
                view[0]=find(a.getWindow().getDecorView());
                check(view[0]!=null && view[0].isAttachedToWindow(),"attached view");
                check(view[0].onCheckIsTextEditor(),"Android text editor");
                view[0].performClick();
            });
            AtomicBoolean shown=new AtomicBoolean();
            if(Build.VERSION.SDK_INT>=30) {
                await(()->{
                    ui(()->{
                        WindowInsets insets=view[0].getRootWindowInsets();
                        shown.set(insets!=null && insets.isVisible(WindowInsets.Type.ime()));
                    });
                    return shown.get();
                },"system IME visible");
            }
            result.putString("system_ime",shown.get()?"visible":"not verified");
            await(()->session.frame()!=null && session.frame().columns()>=16 &&
                session.frame().rows()>=3,"screen dimensions");
            ui(()->{
                EditorInfo info=new EditorInfo();
                conn[0]=view[0].onCreateInputConnection(info);
                check(conn[0]!=null && info.inputType!=0,"InputConnection");
                check(conn[0].setComposingText("discarded",1),"compose");
                check(conn[0].commitText("printf 'ELITE_%s_%s\\n' IME PASS",1),"commit");
                check(conn[0].performEditorAction(EditorInfo.IME_ACTION_NONE),"enter");
            });
            await(()->hasLine(session.frame(),"ELITE_IME_PASS"),"command output through InputConnection");
            ui(()->{
                check(conn[0].setComposingText("printf 'ELITE_%s\\n' DELETEZ",1),"compose delete");
                check(conn[0].deleteSurroundingTextInCodePoints(1,0),"delete composition");
                check(conn[0].finishComposingText(),"finish composition");
                check(conn[0].performEditorAction(EditorInfo.IME_ACTION_NONE),"enter after composition");
            });
            await(()->hasLine(session.frame(),"ELITE_DELETE"),"composition deletion output");
            ui(()->{
                check(conn[0].commitText("printf '\\033[H\\033[2J\\033[48;2;19;117;203mR\\033[0m\\n'",1),"RGB output command");
                check(conn[0].performEditorAction(EditorInfo.IME_ACTION_NONE),"RGB enter");
            });
            await(()->{
                SessionController.Frame f=session.frame();
                return f!=null && f.codepoint(0,0)=='R' && f.background(0,0)==0x11375cb;
            },"RGB cell");
            AtomicBoolean painted=new AtomicBoolean();
            await(()->{
                ui(()->painted.set(renderedColor(view[0],0xff1375cb)));
                return painted.get();
            },"canvas rendered RGB background");

            ui(()->{
                // Android mksh's interactive editor drops supplementary input.
                // Exercise literal BMP input and emit regional indicators through printf.
                check(conn[0].commitText("PS1=''; printf '\\033[H\\033[2J%s\\360\\237\\207\\247\\360\\237\\207\\267\\n' 'a\u00e7\u00e3o e\u0301 \u4e2d '",1),"Unicode input/output");
                check(conn[0].performEditorAction(EditorInfo.IME_ACTION_NONE),"Unicode enter");
            });
            try {
                await(()->unicodeRow(session.frame()),"Portuguese, combining, CJK and flag cell data");
            } catch(AssertionError failure) {
                SessionController.Frame f=session.frame();
                StringBuilder diagnostic=new StringBuilder();
                for(int r=0;r<Math.min(4,f.rows());r++) {
                    diagnostic.append("row ").append(r).append(':');
                    for(int c=0;c<Math.min(20,f.columns());c++)
                        diagnostic.append(' ').append(Integer.toHexString(f.codepoint(r,c)))
                            .append('/').append(f.width(r,c)).append('/').append(Integer.toHexString(f.mark(r,c,0)));
                    diagnostic.append(';');
                }
                throw new AssertionError(failure.getMessage()+": "+diagnostic);
            }
            result.putString("unicode_cells","PASS");
            // Exercise all nine trailing scalar slots through the actual View,
            // using shell escapes because the Android mksh editor is limited.
            ui(()->{
                check(conn[0].commitText("printf '\\033[H\\033[2J\\033[48;2;19;117;203m\\360\\237\\221\\250\\360\\237\\217\\273\\342\\200\\215\\342\\235\\244\\357\\270\\217\\342\\200\\215\\360\\237\\222\\213\\342\\200\\215\\360\\237\\221\\250\\360\\237\\217\\273\\033[0mX\\n'",1),"long RGI output");
                check(conn[0].performEditorAction(EditorInfo.IME_ACTION_NONE),"long RGI enter");
            });
            await(()->{
                SessionController.Frame f=session.frame();
                if(f==null || f.columns()<3 || f.codepoint(0,0)!=0x1f468 ||
                   f.width(0,0)!=2 || f.width(0,1)!=0 || f.codepoint(0,2)!='X' ||
                   f.background(0,0)!=0x11375cb) return false;
                int[] expected={0x1f3fb,0x200d,0x2764,0xfe0f,0x200d,0x1f48b,0x200d,0x1f468,0x1f3fb};
                for(int k=0;k<expected.length;k++) if(f.mark(0,0,k)!=expected[k]) return false;
                return true;
            },"ten-scalar RGI cell");
            AtomicBoolean longPainted=new AtomicBoolean();
            await(()->{
                ui(()->longPainted.set(renderedColor(view[0],0xff1375cb)));
                return longPainted.get();
            },"long cluster canvas draw");
            result.putString("long_cluster_canvas","PASS");

            if(Build.VERSION.SDK_INT>=30) {
                int small=session.frame().rows();
                ui(()->{
                    InputMethodManager m=(InputMethodManager)a.getSystemService(Activity.INPUT_METHOD_SERVICE);
                    check(m!=null,"IME manager");
                    m.hideSoftInputFromWindow(view[0].getWindowToken(),0);
                });
                await(()->!imeVisible(view[0]) && session.frame().rows()>small,"keyboard hide and grid growth");
                int large=session.frame().rows(),cols=session.frame().columns();
                ui(()->{
                    check(conn[0].commitText("printf '\\033[H\\033[2J\\033["+large+";1HKEEP_%s' LINE",1),"addressed prompt");
                    check(conn[0].performEditorAction(EditorInfo.IME_ACTION_NONE),"addressed prompt enter");
                });
                await(()->prefixAt(session.frame(),large-1,"KEEP_LINE"),"active bottom line");
                ui(()->view[0].performClick());
                await(()->imeVisible(view[0]) && session.frame().rows()<large &&
                    session.frame().columns()==cols,"keyboard show and grid shrink");
                await(()->prefixAt(session.frame(),session.frame().rows()-1,"KEEP_LINE"),"active line preserved across IME resize");
                result.putString("ime_resize_active_line","PASS");
            }
            ui(()->{
                InputMethodManager m=(InputMethodManager)a.getSystemService(Activity.INPUT_METHOD_SERVICE);
                if(m!=null) m.hideSoftInputFromWindow(view[0].getWindowToken(),0);
                view[0].setSession(null);
                check(!conn[0].commitText("stale",1),"stale connection rejected");
            });
            result.putString("app_uid_pty","PASS");
            result.putString("ime_connection","PASS");
            result.putString("composition_delete","PASS");
            result.putString("stale_connection","PASS");
            result.putString("canvas_rgb","PASS");
            result.putString("stream","ELITE_VIEW_INSTRUMENTATION_OK\n");
            code=Activity.RESULT_OK;
        } catch(Throwable failure) {
            result.putString("stream","ELITE_VIEW_INSTRUMENTATION_FAILED: "+failure+"\n");
        } finally {
            if(owner!=null) owner.sessions().close();
            if(activity!=null) {
                final Activity a=activity;
                try {ui(a::finish);} catch(Throwable ignored) {}
            }
        }
        finish(code,result);
    }
}
