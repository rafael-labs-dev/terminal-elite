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
    private boolean reopen,gboard,zoomOnly;
    @Override public void onCreate(Bundle b){super.onCreate(b);reopen="true".equals(b.getString("reopen"));gboard="true".equals(b.getString("gboard"));zoomOnly="true".equals(b.getString("zoomOnly"));start();}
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
    private static float handleGeometry(TerminalView v,String method,Class<?>[] types,Object... args){
        try{
            java.lang.reflect.Method m=TerminalView.class.getDeclaredMethod(method,types);
            m.setAccessible(true);return (Float)m.invoke(v,args);
        }catch(ReflectiveOperationException e){throw new AssertionError(e);}
    }
    private static float handleX(TerminalView v,int cell,boolean end,SessionController.Frame f){
        return handleGeometry(v,"handleX",new Class<?>[]{int.class,boolean.class,SessionController.Frame.class},cell,end,f);
    }
    private static float handleY(TerminalView v,int cell,SessionController.Frame f){
        return handleGeometry(v,"handleY",new Class<?>[]{int.class,SessionController.Frame.class},cell,f);
    }
    private static void checkHandleBounds(TerminalView v,SessionController.Frame f){
        float w=(Float)field(v,"cellWidth"),h=(Float)field(v,"cellHeight");
        float right=Math.min(f.columns(),(int)((v.getWidth()-v.getPaddingLeft()-v.getPaddingRight())/w))*w;
        float bottom=Math.min(f.rows(),(int)((v.getHeight()-v.getPaddingTop()-v.getPaddingBottom())/h))*h;
        int prior=v.selectionHandleSizeDp();
        try{
            for(int dp:new int[]{TerminalView.HANDLE_MIN_DP,TerminalView.HANDLE_DEFAULT_DP,TerminalView.HANDLE_MAX_DP}){
                v.setSelectionHandleSizeDp(dp);
                float radius=handleGeometry(v,"handleRadius",new Class<?>[]{SessionController.Frame.class},f);
                if(!(radius>0))throw new AssertionError("Handle radius");
                int last=f.rows()*f.columns()-1;
                for(int cell:new int[]{0,f.columns()-1,last-f.columns()+1,last}){
                    for(boolean end:new boolean[]{false,true}){
                        float x=handleX(v,cell,end,f),y=handleY(v,cell,f);
                        if(x-1.15f*radius<-.01f||x+1.15f*radius>right+.01f||
                            y-1.38f*radius<-.01f||y+1.15f*radius>bottom+.01f)
                            throw new AssertionError("Neon handle clipped at "+dp+" dp");
                    }
                }
            }
        }finally{v.setSelectionHandleSizeDp(prior);}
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
            final String marker="E183_ZOOM_0123456789_ABCDEFGHIJKLMNOPQRSTUVWXYZ_abcdefghijklmnopqrstuvwxyz_9876543210_FIM";
            final String command="echo "+marker;
            send(s,command+"\r");
            await(()->s.frame()!=null&&s.frame().cursorRow()>1&&s.frame().cursorColumn()==5&&
                logicalContains(s.frame(),command)&&logicalContains(s.frame(),marker),10000,
                "Wrapped Bash command or output missing before zoom");
            final int promptRow=s.frame().cursorRow();
            for(int cycle=0;cycle<3;cycle++){
                for(int i=0;i<3;i++){
                    runOnMainSync(()->zoomGesture(v,true));
                    await(()->matchesGeometry(v,s.frame()),10000,"Enlarged zoom geometry mismatch");
                    Thread.sleep(250);
                    check(logicalContains(s.frame(),prompt),"Prompt lost during pinch enlargement");
                }
                check(v.textSizeSp()==TerminalView.MAX_FONT_SP&&s.frame().columns()<normal,"Extreme pinch enlargement not reached");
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
                check(contains(s.frame(),prompt)&&s.frame().cursorRow()==promptRow,"Original prompt/cursor not restored");
                check(logicalContains(s.frame(),command)&&logicalContains(s.frame(),marker),
                      "Wrapped Bash command or output lost after zoom");
            }
        }finally{runOnMainSync(()->v.setTextSizeSp(original));}
    }
    private static boolean unicodeOutput(SessionController.HistoryFrame history,String expected){
        StringBuilder line=new StringBuilder();
        boolean widths=true;
        for(int index=0;index<history.historyRows()+history.rows();index++){
            int back=Math.max(0,history.historyRows()-index),row=Math.max(0,index-history.historyRows());
            int info=history.rowInfo(back,row);
            for(int col=0;col<Math.min(history.columns(),info&1023);col++){
                int width=history.width(back,row,col);
                if(width==0)continue;
                int cp=history.codepoint(back,row,col);
                if(cp==0x754c||cp==0x1f469||cp==0x1f1e7)
                    widths&=width==2&&col+1<history.columns()&&history.width(back,row,col+1)==0;
                if(cp=='e'&&history.mark(back,row,col,0)==0x301)widths&=width==1;
                line.appendCodePoint(cp);
                for(int k=0;k<NativeSession.MARK_LIMIT;k++){
                    int mark=history.mark(back,row,col,k);
                    if(mark==0)break;
                    line.appendCodePoint(mark);
                }
            }
            if((info&1024)==0){
                if(line.toString().equals(expected))return widths;
                line.setLength(0);widths=true;
            }
        }
        return false;
    }
    private void checkUnicodeHistory(SessionController s,String expected)throws Exception{
        long request=s.requestHistory();
        await(()->s.historyFrame()!=null&&s.historyFrame().request()>=request&&
            s.historyFrame().compatible(s.frame()),10000,"Unicode history snapshot missing");
        check(unicodeOutput(s.historyFrame(),expected),"Unicode output or cell widths changed across zoom");
    }
    private void verifyUnicodeZoom(TerminalView v,SessionController s)throws Exception{
        float original=v.textSizeSp();
        try{
            runOnMainSync(()->v.setTextSizeSp(14f));
            await(()->matchesGeometry(v,s.frame()),10000,"Initial Unicode zoom geometry mismatch");
            int normal=s.frame().columns();
            String prompt="Terminal Elite ◆ /root";
            String prefix="E183_UNICODE_0123456789_ABCDEFGHIJKLMNOPQRSTUVWXYZ_";
            String expected=prefix+"e\u0301界👩‍💻🇧🇷_FIM";
            send(s,"printf '"+prefix+"e\\u0301\\u754c\\U0001F469\\u200d\\U0001F4BB\\U0001F1E7\\U0001F1F7_FIM\\n'\r");
            await(()->s.frame()!=null&&s.frame().bracketedPaste()&&contains(s.frame(),"_FIM"),10000,
                "Unicode command did not complete");
            checkUnicodeHistory(s,expected);
            for(int cycle=0;cycle<3;cycle++){
                for(int i=0;i<3;i++){
                    runOnMainSync(()->zoomGesture(v,true));
                    await(()->matchesGeometry(v,s.frame()),10000,"Enlarged Unicode zoom geometry mismatch");
                }
                check(v.textSizeSp()==TerminalView.MAX_FONT_SP&&s.frame().columns()<normal,"Unicode stress zoom did not reach capped geometry");
                checkUnicodeHistory(s,expected);
                for(int i=0;i<3;i++){
                    runOnMainSync(()->zoomGesture(v,false));
                    await(()->matchesGeometry(v,s.frame()),10000,"Reduced Unicode zoom geometry mismatch");
                }
                runOnMainSync(()->v.setTextSizeSp(14f));
                await(()->matchesGeometry(v,s.frame())&&s.frame().columns()==normal,10000,
                    "Restored Unicode zoom geometry mismatch");
                checkUnicodeHistory(s,expected);
                check(contains(s.frame(),prompt),"Prompt not restored after Unicode zoom");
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
            if(zoomOnly){
                phase="zoom-only";
                verifyZoom(v,s);
                verifyUnicodeZoom(v,s);
                out.putString("stream","ELITE_PINCH_CONTENT_GEOMETRY_OK\nELITE_PINCH_UNICODE_HISTORY_OK\n");code=Activity.RESULT_OK;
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
                EditorInfo normalInfo=new EditorInfo();
                InputConnection ic=v.onCreateInputConnection(normalInfo);
                if((normalInfo.inputType & android.text.InputType.TYPE_MASK_CLASS)!=android.text.InputType.TYPE_CLASS_TEXT ||
                    (normalInfo.inputType & android.text.InputType.TYPE_MASK_VARIATION)!=android.text.InputType.TYPE_TEXT_VARIATION_NORMAL ||
                    (normalInfo.inputType & android.text.InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS)==0 ||
                    (normalInfo.imeOptions & EditorInfo.IME_FLAG_NO_PERSONALIZED_LEARNING)!=0)
                    throw new AssertionError("Terminal IME must use normal text without forced private mode");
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
                SessionController.Frame f=(SessionController.Frame)field(v,"selectedFrame");
                checkHandleBounds(v,f);
                float hx=v.getPaddingLeft()+handleX(v,0,false,f),hy=v.getPaddingTop()+handleY(v,0,f);
                motion(v,now,now,MotionEvent.ACTION_DOWN,hx,hy);
                motion(v,now,now+150,MotionEvent.ACTION_MOVE,hx+w*2f,hy);
                motion(v,now,now+170,MotionEvent.ACTION_UP,hx+w*4f,hy);
                Object selection=field(v,"selection");
                try{
                    java.lang.reflect.Method first=selection.getClass().getDeclaredMethod("first");first.setAccessible(true);
                    if(((Integer)first.invoke(selection))!=4)throw new AssertionError("Final release coordinate not applied");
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
            await(()->v.textSizeSp()<enlarged&&v.textSizeSp()>=TerminalView.MIN_FONT_SP&&s.frame()!=null&&s.frame().columns()>enlargedColumns,10000,"Pinch reduction failed");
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
