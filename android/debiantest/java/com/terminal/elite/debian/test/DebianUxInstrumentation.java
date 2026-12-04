package com.terminal.elite.debian.test;

import android.app.Activity;
import android.app.Instrumentation;
import android.content.Intent;
import android.os.Bundle;
import android.os.SystemClock;
import android.view.MotionEvent;
import android.view.inputmethod.EditorInfo;
import android.view.inputmethod.InputConnection;
import com.terminal.elite.engine.*;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.*;
import java.util.concurrent.atomic.AtomicBoolean;

public final class DebianUxInstrumentation extends Instrumentation {
    private boolean reopen,gboard,zoomOnly,clipboardOnly;
    @Override public void onCreate(Bundle b){super.onCreate(b);reopen="true".equals(b.getString("reopen"));gboard="true".equals(b.getString("gboard"));zoomOnly="true".equals(b.getString("zoomOnly"));clipboardOnly="true".equals(b.getString("clipboardOnly"));start();}
    private void capture(DebianTestActivity activity,String filename)throws IOException,InterruptedException{
        waitForIdleSync();Thread.sleep(750);
        android.graphics.Bitmap bitmap=getUiAutomation().takeScreenshot();
        if(bitmap==null)throw new IOException("Screenshot unavailable");
        try{
            java.io.File dir=activity.getExternalFilesDir("ux-evidence");
            if(dir==null||(!dir.isDirectory()&&!dir.mkdirs()))throw new IOException("Evidence directory unavailable");
            try(java.io.OutputStream stream=new java.io.FileOutputStream(new java.io.File(dir,filename))){if(!bitmap.compress(android.graphics.Bitmap.CompressFormat.PNG,100,stream))throw new IOException("Screenshot failed");}
        }finally{bitmap.recycle();}
    }
    private static void check(boolean ok,String reason)throws IOException{if(!ok)throw new IOException(reason);}
    private static Object field(Object obj,String name){
        try{java.lang.reflect.Field f=obj.getClass().getDeclaredField(name);f.setAccessible(true);return f.get(obj);}
        catch(ReflectiveOperationException e){throw new AssertionError(e);}
    }
    private interface Condition{boolean ready();}
    private void await(Condition c,long timeout,String message)throws Exception{
        long end=SystemClock.elapsedRealtime()+timeout;
        AtomicBoolean ready=new AtomicBoolean();
        while(SystemClock.elapsedRealtime()<end){runOnMainSync(()->ready.set(c.ready()));if(ready.get())return;Thread.sleep(50);}
        throw new IOException(message);
    }
    private static void send(SessionController s,String text)throws IOException{check(s.send(text.getBytes(StandardCharsets.UTF_8)),"Terminal queue rejected");}
    private static boolean contains(SessionController.Frame frame,String text){
        if(frame==null)return false;
        for(int row=0;row<frame.rows();row++){
            StringBuilder line=new StringBuilder();
            for(int col=0;col<frame.columns();col++)if(frame.width(row,col)!=0)line.appendCodePoint(frame.codepoint(row,col));
            if(line.toString().contains(text))return true;
        }
        return false;
    }
    private static void motion(TerminalView v,long down,long time,int action,float x,float y){
        MotionEvent e=MotionEvent.obtain(down,time,action,x,y,0);
        try{v.onTouchEvent(e);}finally{e.recycle();}
    }
    private static void pinch(TerminalView v,long down,long time,int action,int count,float span){
        MotionEvent.PointerProperties[] pp=new MotionEvent.PointerProperties[count];
        MotionEvent.PointerCoords[] pc=new MotionEvent.PointerCoords[count];
        for(int i=0;i<count;i++){
            pp[i]=new MotionEvent.PointerProperties();pp[i].id=i;pp[i].toolType=MotionEvent.TOOL_TYPE_FINGER;
            pc[i]=new MotionEvent.PointerCoords();pc[i].x=v.getWidth()/2f+(i==0?-1:1)*span/2;pc[i].y=v.getHeight()/2f;pc[i].pressure=1;pc[i].size=.1f;
        }
        MotionEvent e=MotionEvent.obtain(down,time,action,count,pp,pc,0,0,1,1,0,0,android.view.InputDevice.SOURCE_TOUCHSCREEN,0);
        try{v.onTouchEvent(e);}finally{e.recycle();}
    }
    /** Isolated audit variant only. Assert the logical text, not merely
     * a smaller/larger number of columns. Never inspect personal sessions. */
    private static boolean logicalContains(SessionController.Frame frame,String text){
        if(frame==null)return false;
        StringBuilder line=new StringBuilder();
        for(int row=0;row<frame.rows();row++){
            int info=frame.rowInfo(row);
            int used=Math.min(frame.columns(),info&1023);
            for(int col=0;col<used;col++)if(frame.width(row,col)!=0)
                line.appendCodePoint(frame.codepoint(row,col));
            if((info&1024)==0){
                if(line.toString().contains(text))return true;
                line.setLength(0);
            }
        }
        return line.toString().contains(text);
    }
    private static void zoomGesture(TerminalView v,boolean enlarge){
        long t=SystemClock.uptimeMillis();
        float from=v.getWidth()*(enlarge?.16f:.88f);
        float to=v.getWidth()*(enlarge?.88f:.16f);
        pinch(v,t,t,MotionEvent.ACTION_DOWN,1,from);
        pinch(v,t,t+10,MotionEvent.ACTION_POINTER_DOWN|(1<<MotionEvent.ACTION_POINTER_INDEX_SHIFT),2,from);
        for(int i=1;i<=16;i++)
            pinch(v,t,t+10+i*20,MotionEvent.ACTION_MOVE,2,from+(to-from)*i/16);
        pinch(v,t,t+350,MotionEvent.ACTION_POINTER_UP|(1<<MotionEvent.ACTION_POINTER_INDEX_SHIFT),2,to);
        pinch(v,t,t+370,MotionEvent.ACTION_UP,1,to);
    }
    private static boolean matchesGeometry(TerminalView v,SessionController.Frame f){
        if(f==null)return false;
        float w=(Float)field(v,"cellWidth"),h=(Float)field(v,"cellHeight");
        int cols=Math.max(1,Math.min(512,(int)((v.getWidth()-v.getPaddingLeft()-v.getPaddingRight())/w)));
        int rows=Math.max(1,Math.min(512,(int)((v.getHeight()-v.getPaddingTop()-v.getPaddingBottom())/h)));
        return f.columns()==cols&&f.rows()==rows;
    }
    private void verifyZoom(TerminalView v,SessionController s)throws Exception{
        final float original=v.textSizeSp();
        final String prompt="Terminal Elite ◆ /root";
        try{
            runOnMainSync(()->v.setTextSizeSp(14f));
            await(()->matchesGeometry(v,s.frame()),10000,"Initial zoom geometry mismatch");
            long revision=s.frame().revision();
            send(s,"clear\r");
            await(()->s.frame()!=null&&s.frame().revision()>revision&&
                s.frame().cursorRow()==1&&contains(s.frame(),prompt),10000,"Fresh prompt not complete");
            final int normal=s.frame().columns();
            for(int cycle=0;cycle<3;cycle++){
                for(int i=0;i<3;i++){
                    runOnMainSync(()->zoomGesture(v,true));
                    await(()->matchesGeometry(v,s.frame()),10000,"Enlarged zoom geometry mismatch");
                    Thread.sleep(250);
                    check(logicalContains(s.frame(),prompt),"Prompt lost during pinch enlargement");
                }
                check(v.textSizeSp()>=40f&&s.frame().columns()<normal,"Extreme pinch enlargement not reached");
                for(int i=0;i<3;i++){
                    runOnMainSync(()->zoomGesture(v,false));
                    await(()->matchesGeometry(v,s.frame()),10000,"Reduced zoom geometry mismatch");
                    Thread.sleep(250);
                    check(logicalContains(s.frame(),prompt),"Prompt lost during pinch reduction");
                }
                check(v.textSizeSp()<=14f&&s.frame().columns()>=normal,"Pinch reduction not reached");
                check(contains(s.frame(),prompt),"Prompt remained split after pinch");
                runOnMainSync(()->v.setTextSizeSp(14f));
                await(()->matchesGeometry(v,s.frame())&&s.frame().columns()==normal,10000,"Restored zoom geometry mismatch");
                check(contains(s.frame(),prompt)&&s.frame().cursorRow()==1,"Original prompt/cursor not restored");
            }
        }finally{runOnMainSync(()->v.setTextSizeSp(original));}
    }
    // Inspect only exact known fixture/toolbar labels in the IME window.
    // Never dump, copy or log any other keyboard history.
    private boolean clickKeyboardLabel(String label)throws InterruptedException{
        android.app.UiAutomation automation=getUiAutomation();
        android.accessibilityservice.AccessibilityServiceInfo info=automation.getServiceInfo();
        info.flags|=android.accessibilityservice.AccessibilityServiceInfo.FLAG_RETRIEVE_INTERACTIVE_WINDOWS;
        automation.setServiceInfo(info);
        long deadline=SystemClock.elapsedRealtime()+5000;
        while(SystemClock.elapsedRealtime()<deadline){
            for(android.view.accessibility.AccessibilityWindowInfo w:automation.getWindows()){
                if(w.getType()!=android.view.accessibility.AccessibilityWindowInfo.TYPE_INPUT_METHOD)continue;
                android.view.accessibility.AccessibilityNodeInfo root=w.getRoot();
                if(root==null)continue;
                android.view.accessibility.AccessibilityNodeInfo match=findExact(root,label);
                if(match!=null&&match.isVisibleToUser()){
                    if(match.performAction(android.view.accessibility.AccessibilityNodeInfo.ACTION_CLICK))return true;
                    android.graphics.Rect r=new android.graphics.Rect();match.getBoundsInScreen(r);
                    if(r.width()>0&&r.height()>0){
                        long t=SystemClock.uptimeMillis();
                        MotionEvent down=MotionEvent.obtain(t,t,MotionEvent.ACTION_DOWN,r.centerX(),r.centerY(),0);
                        MotionEvent up=MotionEvent.obtain(t,t+40,MotionEvent.ACTION_UP,r.centerX(),r.centerY(),0);
                        try{return automation.injectInputEvent(down,true)&&automation.injectInputEvent(up,true);}
                        finally{down.recycle();up.recycle();}
                    }
                }
            }
            Thread.sleep(200);
        }
        return false;
    }
    private static android.view.accessibility.AccessibilityNodeInfo findExact(android.view.accessibility.AccessibilityNodeInfo node,String label){
        if(node==null)return null;
        if("com.google.android.inputmethod.latin".contentEquals(node.getPackageName()==null?"":node.getPackageName())
            &&(label.contentEquals(node.getText()==null?"":node.getText())||label.contentEquals(node.getContentDescription()==null?"":node.getContentDescription())))return node;
        for(int i=0;i<node.getChildCount();i++){
            android.view.accessibility.AccessibilityNodeInfo child=findExact(node.getChild(i),label);
            if(child!=null)return child;
        }
        return null;
    }
    private String verifyGboard(DebianTestActivity a,DebianTestApplication owner,TerminalView v,SessionController s)throws Exception{
        String method=android.provider.Settings.Secure.getString(a.getContentResolver(),android.provider.Settings.Secure.DEFAULT_INPUT_METHOD);
        if(method==null||!method.startsWith("com.google.android.inputmethod.latin/"))return "GBOARD_NOT_ACTIVE";
        String fixture="ELITE_GBOARD_TEST_7462",label="Terminal Elite disposable Gboard test";
        android.content.ClipboardManager cb=a.getSystemService(android.content.ClipboardManager.class);
        AtomicBoolean prepared=new AtomicBoolean();
        runOnMainSync(()->{
            v.requestFocus();
            if(cb!=null&&!cb.hasPrimaryClip()){
                cb.setPrimaryClip(android.content.ClipData.newPlainText(label,fixture));
                prepared.set(true);v.performClick();
            }
        });
        if(!prepared.get())return "PERSONAL_CLIPBOARD_PRESERVED";
        try{
            Path proof=owner.prepare().root().toPath().resolve("root/gboard-proof.txt");
            send(s,"IFS= read -r line; printf '%s' \"$line\" > /root/gboard-proof.txt\r");
            Thread.sleep(900);
            boolean opened=clickKeyboardLabel("Área de transferência")||clickKeyboardLabel("Clipboard");
            if(!opened)return "GBOARD_PANEL_NOT_ACCESSIBLE";
            if(!clickKeyboardLabel(fixture))return "GBOARD_FIXTURE_NOT_ACCESSIBLE";
            // Only accept the known fixture from the actual IME, without
            // injecting it via InputConnection ourselves.
            await(()->contains(s.frame(),fixture),8000,"Gboard did not insert test text");
            runOnMainSync(()->{if(!v.sendKey(TerminalInput.Key.ENTER))throw new AssertionError("Enter rejected");});
            long end=SystemClock.elapsedRealtime()+10000;
            while(!Files.exists(proof)&&SystemClock.elapsedRealtime()<end)Thread.sleep(50);
            check(Files.exists(proof)&&fixture.equals(new String(Files.readAllBytes(proof),StandardCharsets.US_ASCII)),"Gboard PTY data mismatch");
            return "ELITE_GBOARD_CLIPBOARD_UI_OK";
        }finally{
            runOnMainSync(()->{
                android.content.ClipDescription desc=cb.getPrimaryClipDescription();
                if(desc!=null&&label.contentEquals(desc.getLabel()))cb.clearPrimaryClip();
            });
        }
    }
    // Propagate assertion failures to the instrumentation thread, not the Activity.
    private void clipboardMain(Runnable task){
        java.util.concurrent.atomic.AtomicReference<Throwable> failure=new java.util.concurrent.atomic.AtomicReference<>();
        runOnMainSync(()->{try{task.run();}catch(AssertionError|RuntimeException e){failure.set(e);}});
        if(failure.get()!=null)throw new AssertionError(failure.get().getMessage(),failure.get());
    }
    private static String selectedText(TerminalView v){
        Object selection=field(v,"selection");
        if(selection==null)throw new AssertionError("Selection missing");
        try{
            java.lang.reflect.Method text=selection.getClass().getDeclaredMethod("text");
            text.setAccessible(true);return (String)text.invoke(selection);
        }catch(ReflectiveOperationException e){throw new AssertionError(e);}
    }
    private static void selectionAction(TerminalView v,int index){
        android.widget.PopupWindow p=(android.widget.PopupWindow)field(v,"selectionMenu");
        if(p==null||!p.isShowing())throw new AssertionError("Selection popup missing");
        android.widget.Button button=(android.widget.Button)((android.widget.LinearLayout)p.getContentView()).getChildAt(index);
        if(!button.performClick())throw new AssertionError("Selection action rejected");
    }
    private void selectFixture(TerminalView v,boolean multi)throws Exception{
        final long down=SystemClock.uptimeMillis();
        clipboardMain(()->{
            float w=(Float)field(v,"cellWidth"),h=(Float)field(v,"cellHeight");
            motion(v,down,down,MotionEvent.ACTION_DOWN,v.getPaddingLeft()+w*3.5f,v.getPaddingTop()+h*.5f);
        });
        Thread.sleep(android.view.ViewConfiguration.getLongPressTimeout()+200L);
        clipboardMain(()->{
            float w=(Float)field(v,"cellWidth"),h=(Float)field(v,"cellHeight");
            float x=v.getPaddingLeft()+w*(multi?9.5f:3.5f),y=v.getPaddingTop()+h*(multi?1.5f:.5f);
            if(multi)motion(v,down,SystemClock.uptimeMillis(),MotionEvent.ACTION_MOVE,x,y);
            motion(v,down,SystemClock.uptimeMillis(),MotionEvent.ACTION_UP,x,y);
        });
    }
    private void selectionFixture(TerminalView v,SessionController s)throws Exception{
        send(s,"printf '\\033[H\\033[2J\\033[3J%s\\n%s\\n' SELECT_ONE SELECT_TWO\r");
        await(()->contains(s.frame(),"SELECT_ONE")&&contains(s.frame(),"SELECT_TWO")&&s.frame().cursorRow()>=3,10000,"Fixture unavailable");
        Thread.sleep(300);
    }
    private String verifyClipboard(DebianTestActivity a,DebianTestApplication owner,TerminalView v,SessionController s,Bundle out)throws Exception{
        final android.content.ClipboardManager cb=a.getSystemService(android.content.ClipboardManager.class);
        final AtomicBoolean empty=new AtomicBoolean();
        clipboardMain(()->{
            v.requestFocus();
            // Clean only the exact fixture left by the prior crashed audit,
            // with the original timestamp window; never clear unrelated clips.
            if(cb!=null&&cb.hasPrimaryClip()){
                android.content.ClipDescription d=cb.getPrimaryClipDescription();
                if(d!=null&&"Terminal Elite".contentEquals(d.getLabel())&&Math.abs(d.getTimestamp()-1796416153000L)<10000L){
                    android.content.ClipData previous=cb.getPrimaryClip();
                    if(previous!=null&&previous.getItemCount()==1&&"SELECT_ONE".contentEquals(previous.getItemAt(0).getText()))cb.clearPrimaryClip();
                }
            }
            empty.set(cb!=null&&!cb.hasPrimaryClip());
        });
        selectionFixture(v,s);
        selectFixture(v,true);
        clipboardMain(()->{
            String got=selectedText(v);
            if(!got.contains("SELECT_ONE")||!got.contains("SELECT_TWO"))throw new AssertionError("Multiline selection incomplete");
            selectionAction(v,2);
            if(!selectedText(v).contains("SELECT_ONE")||!selectedText(v).contains("SELECT_TWO"))throw new AssertionError("Select all incomplete");
            if(!v.onKeyDown(android.view.KeyEvent.KEYCODE_ESCAPE,new android.view.KeyEvent(android.view.KeyEvent.ACTION_DOWN,android.view.KeyEvent.KEYCODE_ESCAPE)))throw new AssertionError("Selection cancel rejected");
        });
        out.putString("selection","ELITE_MULTILINE_SELECTION_AND_ALL_OK");
        if(!empty.get())return "PERSONAL_CLIPBOARD_PRESERVED; COPY_PASTE_NOT_TESTED";
        final String one="SELECT_ONE",multi="SELECT_ONE\nSELECT_TWO";
        final String label="Elite E14 clipboard fixture";
        final String simple="printf SINGLE >> /root/e14-clipboard-single";
        final String cancel="printf BAD >> /root/e14-clipboard-cancel\n# cancel";
        final String confirmed="printf MULTI >> /root/e14-clipboard-multi\n# confirm";
        final Path root=owner.prepare().root().toPath().resolve("root");
        final Path single=root.resolve("e14-clipboard-single"),bad=root.resolve("e14-clipboard-cancel"),good=root.resolve("e14-clipboard-multi");
        try{
            selectFixture(v,false);
            clipboardMain(()->{
                if(cb.hasPrimaryClip())throw new AssertionError("Clipboard changed before copy; preserved");
                if(!one.equals(selectedText(v)))throw new AssertionError("Single selection differs");
                selectionAction(v,0);
                if(!one.equals(cb.getPrimaryClip().getItemAt(0).getText().toString()))throw new AssertionError("Single clipboard mismatch");
            });
            out.putString("copySingle","ELITE_COPY_SINGLE_EXACT_OK");
            selectFixture(v,true);
            clipboardMain(()->{
                if(!one.equals(cb.getPrimaryClip().getItemAt(0).getText().toString()))throw new AssertionError("Clipboard changed before second copy");
                String actual=selectedText(v);
                if(!multi.equals(actual))throw new AssertionError("Synthetic multiline mismatch length="+actual.length()+" row0info="+s.frame().rowInfo(0)+" row1info="+s.frame().rowInfo(1)+" text="+actual.replace(" ",".").replace("\n","|"));
                selectionAction(v,0);
                if(!multi.equals(cb.getPrimaryClip().getItemAt(0).getText().toString()))throw new AssertionError("Multiline clipboard mismatch");
                cb.setPrimaryClip(android.content.ClipData.newPlainText(label,simple));
            });
            out.putString("copyMulti","ELITE_COPY_MULTILINE_EXACT_OK");
            selectFixture(v,false);
            clipboardMain(()->{selectionAction(v,1);if(!v.sendKey(TerminalInput.Key.ENTER))throw new AssertionError("Enter rejected");});
            await(()->Files.exists(single),8000,"Single clipboard command missing");
            check("SINGLE".equals(new String(Files.readAllBytes(single),StandardCharsets.UTF_8)),"Single clipboard duplication or loss");
            out.putString("pasteSingle","ELITE_CONTEXT_PASTE_SINGLE_EXACT_OK");
            selectionFixture(v,s);
            selectFixture(v,false);
            clipboardMain(()->{
                if(!simple.contentEquals(cb.getPrimaryClip().getItemAt(0).getText()))throw new AssertionError("Clipboard changed before cancel test");
                cb.setPrimaryClip(android.content.ClipData.newPlainText(label,cancel));
                selectionAction(v,1);
                android.app.AlertDialog d=(android.app.AlertDialog)field(v,"pendingPaste");
                if(d==null||!d.isShowing())throw new AssertionError("Clipboard multiline guard missing");
                d.getButton(android.app.AlertDialog.BUTTON_NEGATIVE).performClick();
            });
            Thread.sleep(400);
            check(!Files.exists(bad),"Canceled clipboard executed");
            selectFixture(v,false);
            clipboardMain(()->{
                if(!cancel.contentEquals(cb.getPrimaryClip().getItemAt(0).getText()))throw new AssertionError("Clipboard changed before confirm test");
                cb.setPrimaryClip(android.content.ClipData.newPlainText(label,confirmed));
                selectionAction(v,1);
                android.app.AlertDialog d=(android.app.AlertDialog)field(v,"pendingPaste");
                if(d==null||!d.isShowing())throw new AssertionError("Confirmed clipboard guard missing");
                d.getButton(android.app.AlertDialog.BUTTON_POSITIVE).performClick();
            });
            Thread.sleep(400);check(!Files.exists(good),"Clipboard executed without Enter");
            clipboardMain(()->{if(!v.sendKey(TerminalInput.Key.ENTER))throw new AssertionError("Multiline Enter rejected");});
            await(()->Files.exists(good),8000,"Confirmed clipboard did not reach shell");
            check("MULTI".equals(new String(Files.readAllBytes(good),StandardCharsets.UTF_8))&&!Files.exists(bad),"Multiline clipboard duplicate/loss or canceled execution");
            return "ELITE_CLIPBOARD_SINGLE_MULTI_CANCEL_CONFIRM_OK";
        }finally{
            clipboardMain(()->{
                if(cb.hasPrimaryClip()){
                    android.content.ClipDescription d=cb.getPrimaryClipDescription();
                    if(d!=null&&(label.contentEquals(d.getLabel())||"Terminal Elite".contentEquals(d.getLabel()))){
                        android.content.ClipData clip=cb.getPrimaryClip();
                        if(clip!=null&&clip.getItemCount()==1){
                            CharSequence t=clip.getItemAt(0).getText();
                            if(t!=null&&(one.contentEquals(t)||multi.contentEquals(t)||simple.contentEquals(t)||cancel.contentEquals(t)||confirmed.contentEquals(t)))cb.clearPrimaryClip();
                        }
                    }
                }
            });
            Files.deleteIfExists(single);Files.deleteIfExists(bad);Files.deleteIfExists(good);
        }
    }
    @Override public void onStart(){
        Bundle out=new Bundle();int code=Activity.RESULT_CANCELED;String phase="launch";
        DebianTestApplication owner=(DebianTestApplication)getTargetContext().getApplicationContext();
        DebianTestActivity activity=null;
        try{
            check("com.terminal.elite.debian.audit".equals(owner.getPackageName()),"Isolated package required");
            owner.setInstrumentationMode();
            activity=(DebianTestActivity)startActivitySync(new Intent(owner,DebianTestActivity.class).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
            DebianTestActivity a=activity;
            await(()->a.screen()!=null&&owner.sessions().selected()!=null,45000,"Terminal not attached");
            TerminalView v=a.screen().terminal();
            SessionController s=owner.sessions().selected().controller();
            await(()->v.getWidth()>0&&v.getHeight()>0&&s.state()==SessionController.State.RUNNING&&s.frame()!=null,10000,"Session not running");
            if(clipboardOnly){
                phase="clipboard-only";
                out.putString("stream",verifyClipboard(a,owner,v,s,out)+"\n");code=Activity.RESULT_OK;
            }else if(zoomOnly){
                phase="zoom-only";
                verifyZoom(v,s);
                out.putString("stream","ELITE_PINCH_CONTENT_GEOMETRY_OK\n");code=Activity.RESULT_OK;
            }else if(gboard){
                String status=verifyGboard(a,owner,v,s);
                out.putString("stream",status+"\n");code=Activity.RESULT_OK;
            }else if(reopen){
                check(v.textSizeSp()>14f,"Font did not survive process restart");
                check(!a.preparationShown(),"Provision repeated");
                out.putString("stream","ELITE_FONT_PROCESS_RESTART_OK\n");code=Activity.RESULT_OK;
            }else{
            phase="IME commit";
            String value="ação  e\u0301 中";
            Path proof=owner.prepare().root().toPath().resolve("root/ime-fixture.txt");
            runOnMainSync(()->{
                v.requestFocus();
                InputConnection ic=v.onCreateInputConnection(new EditorInfo());
                if(!ic.commitText("printf '%s' '"+value+"' > /root/ime-fixture.txt",1))throw new AssertionError("IME text rejected");
                if(!ic.commitText("\n",1))throw new AssertionError("IME Enter rejected");
            });
            long end=SystemClock.elapsedRealtime()+10000;
            while(!Files.exists(proof)&&SystemClock.elapsedRealtime()<end)Thread.sleep(50);
            check(Files.exists(proof)&&value.equals(new String(Files.readAllBytes(proof),StandardCharsets.UTF_8)),"IME UTF-8 mismatch");
            phase="composed Enter and Ctrl+D";
            Path root=owner.prepare().root().toPath().resolve("root");
            for(int route=0;route<3;route++){
                final int action=route;
                String file="ime-enter-"+route+".txt";
                Path entered=root.resolve(file);
                Files.deleteIfExists(entered);
                runOnMainSync(()->{
                    v.requestFocus();
                    InputConnection ic=v.onCreateInputConnection(new EditorInfo());
                    if(!ic.setComposingText("printf OK > /root/"+file,1))throw new AssertionError("Composition rejected");
                    boolean accepted;
                    if(action==0)accepted=ic.commitText("\n",1);
                    else if(action==1)accepted=ic.performEditorAction(EditorInfo.IME_ACTION_DONE);
                    else{
                        int enter=android.view.KeyEvent.KEYCODE_ENTER;
                        accepted=ic.sendKeyEvent(new android.view.KeyEvent(android.view.KeyEvent.ACTION_DOWN,enter));
                        ic.sendKeyEvent(new android.view.KeyEvent(android.view.KeyEvent.ACTION_UP,enter));
                    }
                    if(!accepted)throw new AssertionError("Composed Enter rejected");
                });
                await(()->Files.exists(entered),8000,"Composed command was not executed");
                check("OK".equals(new String(Files.readAllBytes(entered),StandardCharsets.UTF_8)),"Composed command output mismatch");
            }
            Path eof=root.resolve("ime-ctrl-d.txt");
            Files.deleteIfExists(eof);
            send(s,"printf 'IME_EOF_READY\\n'; if ! IFS= read -r fixture; then printf EOF > /root/ime-ctrl-d.txt; fi\r");
            await(()->s.frame()!=null&&!s.frame().bracketedPaste(),8000,"Shell read not ready for Ctrl+D");
            runOnMainSync(()->{
                v.requestFocus();
                v.setAuxiliaryModifiers(true,false);
                v.lockAuxiliary(true);
                if(!v.auxiliaryLocked(true))throw new AssertionError("CTRL hold did not lock after a tap");
                v.lockAuxiliary(true);
                v.setAuxiliaryModifiers(true,false);
                InputConnection ic=v.onCreateInputConnection(new EditorInfo());
                if(!ic.commitText("d",1)||v.auxiliaryCtrl())throw new AssertionError("Ctrl+D rejected or latch remained");
            });
            await(()->Files.exists(eof),8000,"Bash did not receive EOF");
            check("EOF".equals(new String(Files.readAllBytes(eof),StandardCharsets.UTF_8)),"Ctrl+D result mismatch");
            out.putString("enter","ELITE_COMPOSED_ENTER_AND_CTRL_D_OK");
            phase="guard";
            // Explicitly wait for Bash readline bracketed mode.
            await(()->s.frame()!=null&&s.frame().bracketedPaste(),8000,"Readline paste mode absent");
            runOnMainSync(()->{
                InputConnection ic=v.onCreateInputConnection(new EditorInfo());
                if(!ic.commitText("printf BAD > /root/forbidden-fixture\nprintf BAD2 > /root/forbidden-fixture2",1))
                    throw new AssertionError("Expected a confirmation");
                android.app.AlertDialog d=(android.app.AlertDialog)field(v,"pendingPaste");
                if(d==null||!d.isShowing())throw new AssertionError("Multiline IME guard absent");
            });
            capture(a,"paste-confirmation.png");
            runOnMainSync(()->((android.app.AlertDialog)field(v,"pendingPaste")).getButton(android.app.AlertDialog.BUTTON_NEGATIVE).performClick());
            await(()->field(v,"pendingPaste")==null,5000,"Paste confirmation did not close");
            check(!Files.exists(owner.prepare().root().toPath().resolve("root/forbidden-fixture")),"Unconfirmed multiline command executed");
            phase="confirmed multiline";
            runOnMainSync(()->{
                v.requestFocus();
                InputConnection ic=v.onCreateInputConnection(new EditorInfo());
                if(!ic.setComposingText("printf OK > /root/confirmed-fixture.txt\n# segunda linha",1)||!ic.finishComposingText())throw new AssertionError("Composing paste rejected");
                android.app.AlertDialog d=(android.app.AlertDialog)field(v,"pendingPaste");
                if(d==null||!d.isShowing())throw new AssertionError("Composing guard absent");
                d.getButton(android.app.AlertDialog.BUTTON_POSITIVE).performClick();
            });
            await(()->field(v,"pendingPaste")==null,5000,"Confirmed paste did not close");
            Thread.sleep(350);
            Path confirmed=owner.prepare().root().toPath().resolve("root/confirmed-fixture.txt");
            check(!Files.exists(confirmed),"Paste executed without Enter");
            runOnMainSync(()->{v.requestFocus();if(!v.sendKey(TerminalInput.Key.ENTER))throw new AssertionError("Enter rejected");});
            end=SystemClock.elapsedRealtime()+10000;
            while(!Files.exists(confirmed)&&SystemClock.elapsedRealtime()<end)Thread.sleep(50);
            check(Files.exists(confirmed),"Confirmed content did not reach shell");
            out.putString("ime","ELITE_IME_UTF8_AND_MULTILINE_GUARD_OK");
            phase="selection";
            send(s,"printf '\\033[2J\\033[H%s\\n%s\\n' 'SELECT_ONE' 'SELECT_TWO'\r");
            await(()->contains(s.frame(),"SELECT_ONE")&&contains(s.frame(),"SELECT_TWO"),10000,"Selection fixture not visible");
            Thread.sleep(250);
            runOnMainSync(()->{
                float w=(Float)field(v,"cellWidth"),h=(Float)field(v,"cellHeight");
                long now=SystemClock.uptimeMillis();motion(v,now,now,MotionEvent.ACTION_DOWN,w*.5f,h*.5f);
            });
            Thread.sleep(android.view.ViewConfiguration.getLongPressTimeout()+200L);
            runOnMainSync(()->{
                float w=(Float)field(v,"cellWidth"),h=(Float)field(v,"cellHeight");
                long now=SystemClock.uptimeMillis();motion(v,now-600,now,MotionEvent.ACTION_MOVE,w*8.5f,h*1.5f);
                motion(v,now-600,now+10,MotionEvent.ACTION_UP,w*8.5f,h*1.5f);
                android.widget.PopupWindow popup=(android.widget.PopupWindow)field(v,"selectionMenu");
                if(popup==null||!popup.isShowing())throw new AssertionError("Selection menu missing");
                android.widget.LinearLayout bar=(android.widget.LinearLayout)popup.getContentView();
                String[] labels={"Copiar","Colar","Selecionar tudo"};
                for(int i=0;i<3;i++)if(!labels[i].contentEquals(((android.widget.Button)bar.getChildAt(i)).getText()))throw new AssertionError("Unexpected contextual action");
                Object selection=field(v,"selection");
                try{
                    java.lang.reflect.Method text=selection.getClass().getDeclaredMethod("text");text.setAccessible(true);
                    String selected=(String)text.invoke(selection);
                    if(!selected.contains("SELECT_ONE")||!selected.contains("SELECT_TW"))throw new AssertionError("Multiline selection mismatch");
                }catch(ReflectiveOperationException ex){throw new AssertionError(ex);}
            });
            capture(a,"selection-menu.png");
            phase="selection handles";
            runOnMainSync(()->{
                float w=(Float)field(v,"cellWidth"),h=(Float)field(v,"cellHeight");
                long now=SystemClock.uptimeMillis();
                motion(v,now,now,MotionEvent.ACTION_DOWN,0,h);
                motion(v,now,now+150,MotionEvent.ACTION_MOVE,w*3.5f,h);
                motion(v,now,now+170,MotionEvent.ACTION_UP,w*3.5f,h);
                Object selection=field(v,"selection");
                try{
                    java.lang.reflect.Method first=selection.getClass().getDeclaredMethod("first");first.setAccessible(true);
                    if(((Integer)first.invoke(selection))<2)throw new AssertionError("Start handle did not move");
                }catch(ReflectiveOperationException ex){throw new AssertionError(ex);}
                android.widget.PopupWindow popup=(android.widget.PopupWindow)field(v,"selectionMenu");
                ((android.widget.Button)((android.widget.LinearLayout)popup.getContentView()).getChildAt(2)).performClick();
                selection=field(v,"selection");
                try{
                    java.lang.reflect.Method first=selection.getClass().getDeclaredMethod("first");first.setAccessible(true);
                    java.lang.reflect.Method last=selection.getClass().getDeclaredMethod("last");last.setAccessible(true);
                    if(((Integer)first.invoke(selection))!=0||((Integer)last.invoke(selection))!=s.frame().rows()*s.frame().columns()-1)throw new AssertionError("Select all mismatch");
                }catch(ReflectiveOperationException ex){throw new AssertionError(ex);}
            });
            out.putString("selection","ELITE_SELECTION_CONTEXT_MULTILINE_OK");
            out.putString("handles","ELITE_SELECTION_HANDLE_ALL_OK");
            phase="clipboard";
            AtomicBoolean clipboardTest=new AtomicBoolean();
            runOnMainSync(()->{
                android.content.ClipboardManager cb=a.getSystemService(android.content.ClipboardManager.class);
                v.requestFocus();
                if(cb!=null&&!cb.hasPrimaryClip()){
                    if(!v.copySelection())throw new AssertionError("Copy selection failed");
                    android.content.ClipData clip=cb.getPrimaryClip();
                    if(clip==null||clip.getItemCount()!=1||!clip.getItemAt(0).getText().toString().contains("SELECT_ONE"))throw new AssertionError("Copied text mismatch");
                    cb.setPrimaryClip(android.content.ClipData.newPlainText("Elite test fixture","printf CLIP_OK > /root/clipboard-proof.txt"));
                    InputConnection ic=v.onCreateInputConnection(new EditorInfo());
                    if(!ic.performContextMenuAction(android.R.id.paste))throw new AssertionError("IME paste action failed");
                    if(!v.sendKey(TerminalInput.Key.ENTER))throw new AssertionError("Clipboard Enter failed");
                    android.content.ClipData current=cb.getPrimaryClip();
                    if(current!=null&&"Elite test fixture".contentEquals(current.getDescription().getLabel()))cb.clearPrimaryClip();
                    clipboardTest.set(true);
                }
            });
            if(clipboardTest.get()){
                Path clipProof=owner.prepare().root().toPath().resolve("root/clipboard-proof.txt");
                long clipEnd=SystemClock.elapsedRealtime()+10000;
                while(!Files.exists(clipProof)&&SystemClock.elapsedRealtime()<clipEnd)Thread.sleep(50);
                check(Files.exists(clipProof)&&"CLIP_OK".equals(new String(Files.readAllBytes(clipProof),StandardCharsets.US_ASCII)),"Clipboard data did not reach PTY");
                out.putString("clipboard","ELITE_SYSTEM_CLIPBOARD_COPY_PASTE_OK");
            }else out.putString("clipboard","PERSONAL_CLIPBOARD_PRESERVED");
            phase="pinch";
            final float before=v.textSizeSp();final int columns=s.frame().columns();
            runOnMainSync(()->{
                long t=SystemClock.uptimeMillis();float start=v.getWidth()*.25f;
                pinch(v,t,t,MotionEvent.ACTION_DOWN,1,start);
                pinch(v,t,t+10,MotionEvent.ACTION_POINTER_DOWN|(1<<MotionEvent.ACTION_POINTER_INDEX_SHIFT),2,start);
                for(int i=1;i<=8;i++)pinch(v,t,t+10+i*25,MotionEvent.ACTION_MOVE,2,start*(1+i*.16f));
                pinch(v,t,t+250,MotionEvent.ACTION_POINTER_UP|(1<<MotionEvent.ACTION_POINTER_INDEX_SHIFT),2,start*2.28f);
                pinch(v,t,t+275,MotionEvent.ACTION_UP,1,start*2.28f);
            });
            await(()->v.textSizeSp()>before&&s.frame()!=null&&s.frame().columns()<columns,10000,"Pinch resize did not reach PTY");
            final float enlarged=v.textSizeSp();
            runOnMainSync(()->{
                TerminalView fresh=new TerminalView(a);
                if(Math.abs(fresh.textSizeSp()-enlarged)>.01f)throw new AssertionError("Font not persisted");
            });
            final int enlargedColumns=s.frame().columns();
            runOnMainSync(()->{
                long t=SystemClock.uptimeMillis();float start=v.getWidth()*.55f;
                pinch(v,t,t,MotionEvent.ACTION_DOWN,1,start);
                pinch(v,t,t+10,MotionEvent.ACTION_POINTER_DOWN|(1<<MotionEvent.ACTION_POINTER_INDEX_SHIFT),2,start);
                for(int i=1;i<=7;i++)pinch(v,t,t+10+i*25,MotionEvent.ACTION_MOVE,2,start*(1-i*.055f));
                pinch(v,t,t+220,MotionEvent.ACTION_POINTER_UP|(1<<MotionEvent.ACTION_POINTER_INDEX_SHIFT),2,start*.615f);
                pinch(v,t,t+240,MotionEvent.ACTION_UP,1,start*.615f);
            });
            await(()->v.textSizeSp()<enlarged&&v.textSizeSp()>14f&&s.frame()!=null&&s.frame().columns()>enlargedColumns,10000,"Pinch reduction failed");
            out.putString("zoom","ELITE_PINCH_RESIZE_FONT_PERSIST_OK");
            phase="after resize";
            send(s,"printf OK > /root/zoom-proof.txt\r");
            Path resized=owner.prepare().root().toPath().resolve("root/zoom-proof.txt");
            end=SystemClock.elapsedRealtime()+10000;
            while(!Files.exists(resized)&&SystemClock.elapsedRealtime()<end)Thread.sleep(50);
            check(Files.exists(resized),"Terminal stopped accepting input after resize");
            phase="shell exit switches session";
            for(boolean ctrlD:new boolean[]{false,true}){
                SessionRegistry.Entry original=owner.sessions().selected();
                SessionRegistry.Entry temporary=owner.create("Sessão temporária",null);
                SessionController target=temporary.controller();
                await(()->target.state()==SessionController.State.RUNNING&&target.frame()!=null&&target.frame().bracketedPaste(),10000,"Temporary shell not ready");
                await(()->(Long)field(a.screen(),"bound")==temporary.id(),5000,"Temporary session not selected");
                if(ctrlD)runOnMainSync(()->{
                    v.requestFocus();
                    v.setAuxiliaryModifiers(true,false);
                    InputConnection input=v.onCreateInputConnection(new EditorInfo());
                    if(!input.commitText("d",1))throw new AssertionError("Ctrl+D rejected");
                });
                else send(target,"exit\r");
                await(()->owner.sessions().get(temporary.id())==null,8000,"Exited interactive session retained");
                check(!a.isFinishing()&&owner.sessions().selectedId()==original.id(),"Exit did not switch to remaining session");
            }
            out.putString("shellExit","ELITE_EXIT_AND_CTRL_D_SWITCH_SESSION_OK");
            phase="close last session";
            runOnMainSync(()->{
                try{owner.create("Sessão extra de teste",null);}
                catch(IOException e){throw new AssertionError(e);}
                a.screen().openDrawer();
                android.widget.LinearLayout rows=(android.widget.LinearLayout)field(a.screen(),"sessionRows");
                if(rows.getChildCount()!=2)throw new AssertionError("Expected two session rows");
                android.widget.LinearLayout row=(android.widget.LinearLayout)rows.getChildAt(1);
                row.getChildAt(row.getChildCount()-1).performClick();
                android.app.AlertDialog confirm=(android.app.AlertDialog)field(a.screen(),"sessionDialog");
                confirm.getButton(android.app.AlertDialog.BUTTON_POSITIVE).performClick();
                if(a.isFinishing()||owner.sessions().entries().size()!=1)throw new AssertionError("Closing a non-final session closed the Activity");
                row=(android.widget.LinearLayout)rows.getChildAt(0);
                row.getChildAt(row.getChildCount()-1).performClick();
                confirm=(android.app.AlertDialog)field(a.screen(),"sessionDialog");
                confirm.getButton(android.app.AlertDialog.BUTTON_POSITIVE).performClick();
                if(!a.isFinishing()||!owner.sessions().entries().isEmpty())throw new AssertionError("Final session did not close the Activity");
            });
            out.putString("sessionClose","ELITE_DRAWER_LAST_SESSION_CLOSE_OK");
            out.putString("stream","ELITE_UX_ANDROID_OK\n");code=Activity.RESULT_OK;
            }
        }catch(Exception|AssertionError e){out.putString("stream","ELITE_UX_FAILED "+phase+": "+e.getMessage()+"\n");}
        finally{if(activity!=null){DebianTestActivity closing=activity;runOnMainSync(closing::finish);}owner.sessions().close();}
        finish(code,out);
    }
}
