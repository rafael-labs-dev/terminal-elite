package com.terminal.elite.testapp;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.DialogInterface;
import android.os.Build;
import android.view.WindowInsets;
import android.widget.EditText;
import android.widget.ListView;
import com.terminal.elite.product.DirectoryPicker;
import com.terminal.elite.product.RuntimeEnvironment;
import com.terminal.elite.product.StorageLocations;
import android.widget.Spinner;
import android.app.Instrumentation;
import android.content.Intent;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.os.Bundle;
import android.os.SystemClock;
import android.view.View;
import android.view.MotionEvent;
import android.view.ViewConfiguration;
import android.view.ViewGroup;
import android.view.inputmethod.EditorInfo;
import android.view.inputmethod.InputConnection;
import android.widget.TextView;
import com.terminal.elite.engine.SessionController;
import com.terminal.elite.engine.SessionRegistry;
import com.terminal.elite.product.BlackNeonScreen;
import java.io.File;
import java.io.FileOutputStream;
import java.nio.charset.StandardCharsets;
import java.util.concurrent.atomic.AtomicReference;

/** Verifies the production-shaped screen in an isolated UID. */
public final class EliteBlackNeonInstrumentation extends Instrumentation {
    private static void check(boolean ok,String message){if(!ok)throw new AssertionError(message);}
    private interface Condition{boolean ready();}
    private static void await(Condition c,String message)throws InterruptedException{
        long end=SystemClock.elapsedRealtime()+10000;
        while(!c.ready()&&SystemClock.elapsedRealtime()<end)Thread.sleep(50);
        check(c.ready(),message);
    }
    private void ui(Runnable task){
        AtomicReference<Throwable> error=new AtomicReference<>();
        runOnMainSync(()->{try{task.run();}catch(Throwable t){error.set(t);}});
        if(error.get()!=null)throw new AssertionError("UI: "+error.get(),error.get());
    }
    private static View find(View v,String text,boolean description){
        if(v.getVisibility()!=View.VISIBLE)return null;
        if(description?text.contentEquals(v.getContentDescription()==null?"":v.getContentDescription()):
            v instanceof TextView && text.contentEquals(((TextView)v).getText()))return v;
        if(v instanceof ViewGroup){
            ViewGroup g=(ViewGroup)v;
            for(int i=0;i<g.getChildCount();i++){View n=find(g.getChildAt(i),text,description);if(n!=null)return n;}
        }
        return null;
    }
    private static void click(View root,String text,boolean description){
        View v=find(root,text,description);check(v!=null&&v.performClick(),"click "+text);
    }
    private static AlertDialog sessionDialog(BlackNeonScreen screen) {
        try {
            java.lang.reflect.Field field=BlackNeonScreen.class.getDeclaredField("sessionDialog");
            field.setAccessible(true);
            AlertDialog dialog=(AlertDialog)field.get(screen);
            check(dialog!=null && dialog.isShowing(),"session dialog showing");
            return dialog;
        } catch(ReflectiveOperationException e) {throw new AssertionError(e);}
    }
    private static EditText editor(View v) {
        if(v instanceof EditText)return (EditText)v;
        if(v instanceof ViewGroup){
            ViewGroup g=(ViewGroup)v;
            for(int i=0;i<g.getChildCount();i++){EditText e=editor(g.getChildAt(i));if(e!=null)return e;}
        }
        return null;
    }
    private boolean imeVisible(BlackNeonScreen screen) {
        AtomicReference<Boolean> result=new AtomicReference<>(false);
        ui(()->{
            WindowInsets i=screen.getRootWindowInsets();
            result.set(i!=null && i.isVisible(WindowInsets.Type.ime()));
        });
        return result.get();
    }
    private static void touch(View view,long down,int action,float x,float y){
        MotionEvent event=MotionEvent.obtain(down,SystemClock.uptimeMillis(),action,x,y,0);
        try{view.dispatchTouchEvent(event);}finally{event.recycle();}
    }
    private static void swipe(View view,float x,float y,float endX,float endY){
        long down=SystemClock.uptimeMillis();
        touch(view,down,MotionEvent.ACTION_DOWN,x,y);
        touch(view,down,MotionEvent.ACTION_MOVE,endX,endY);
        touch(view,down,MotionEvent.ACTION_UP,endX,endY);
    }
    private static boolean contains(SessionController c,String text){
        SessionController.Frame f=c.frame();
        if(f==null||f.columns()<text.length())return false;
        for(int r=0;r<f.rows();r++){
            int n=0;while(n<text.length()&&f.codepoint(r,n)==text.charAt(n))n++;
            if(n==text.length())return true;
        }
        return false;
    }
    private static Object field(Object object,String name){
        try{
            java.lang.reflect.Field f=object.getClass().getDeclaredField(name);
            f.setAccessible(true);return f.get(object);
        }catch(ReflectiveOperationException e){throw new AssertionError(e);}
    }
    private boolean uiReady(Condition condition){
        AtomicReference<Boolean> value=new AtomicReference<>(false);
        ui(()->value.set(condition.ready()));
        return value.get();
    }
    private static String frameText(SessionController c){
        SessionController.Frame f=c.frame();
        if(f==null)return "";
        StringBuilder out=new StringBuilder();
        for(int r=0;r<f.rows();r++){
            for(int col=0;col<f.columns();col++){
                int cp=f.codepoint(r,col);
                if(Character.isValidCodePoint(cp)&&cp!=0)out.appendCodePoint(cp);
            }
            out.append('\n');
        }
        return out.toString();
    }
    private static boolean exactRow(SessionController c,String text){
        for(String row:frameText(c).split("\\n"))if(row.trim().equalsIgnoreCase(text))return true;
        return false;
    }
    private static byte[] readBytes(File file)throws java.io.IOException{
        try(java.io.FileInputStream in=new java.io.FileInputStream(file)){
            java.io.ByteArrayOutputStream out=new java.io.ByteArrayOutputStream();
            byte[] buffer=new byte[4096];int n;
            while((n=in.read(buffer))!=-1)out.write(buffer,0,n);
            return out.toByteArray();
        }
    }
    private static void command(SessionController c,String cmd){check(c.send((cmd+"\n").getBytes(StandardCharsets.UTF_8)),"command queued");}
    private static void capture(BlackNeonScreen screen,File file){
        Bitmap b=Bitmap.createBitmap(screen.getWidth(),screen.getHeight(),Bitmap.Config.ARGB_8888);
        try(FileOutputStream out=new FileOutputStream(file)){
            screen.draw(new Canvas(b));
            check(b.compress(Bitmap.CompressFormat.PNG,100,out),"capture");
        }catch(java.io.IOException e){throw new AssertionError(e);}
        finally{b.recycle();}
    }
    @Override public void onCreate(Bundle b){super.onCreate(b);start();}
    @Override public void onStart(){
        Bundle result=new Bundle();EliteBlackNeonActivity activity=null;
        EliteTestApplication app=(EliteTestApplication)getTargetContext().getApplicationContext();
        int code=Activity.RESULT_CANCELED;
        try{
            activity=(EliteBlackNeonActivity)startActivitySync(new Intent(getTargetContext(),EliteBlackNeonActivity.class).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
            BlackNeonScreen screen=activity.screen();
            SessionRegistry registry=app.sessions();
            SessionRegistry.Entry a=registry.selected();
            SessionController one=a.controller();
            await(()->one.state()==SessionController.State.RUNNING&&one.frame()!=null,"session live");
            await(()->contains(one,"╭─ Terminal Elite ◆ home/") && contains(one,"╰─ ⟫"),"two-line prompt");
            RuntimeEnvironment runtime=app.productRuntime();
            check(runtime.root().getName().equals("elite-runtime-v1")&&runtime.home().getParentFile().equals(runtime.root()),"own runtime root");
            check(runtime.shell().getName().equals("libelite_dash.so"),"packaged shell");
            File tree = new File(app.getApplicationInfo().nativeLibraryDir, "libelite_tree.so");
            if (tree.exists()) {
                check(tree.canExecute(), "packaged tree executable");
                command(one, "(set -e; mkdir -p \"$HOME/.tree-probe/sub\"; " +
                    "touch \"$HOME/.tree-probe/sub/arquivo.txt\"; \"" + tree.getPath() +
                    "\" --version | grep -Fq v2.3.2; \"" + tree.getPath() +
                    "\" -J \"$HOME/.tree-probe\" | grep -Fq arquivo.txt; " +
                    "rm \"$HOME/.tree-probe/sub/arquivo.txt\"; rmdir \"$HOME/.tree-probe/sub\" \"$HOME/.tree-probe\"; " +
                    "printf '\\nELITE_%s\\n' TREE_OK)");
                await(() -> exactRow(one, "ELITE_TREE_OK"), "tree in private terminal session");
                result.putString("tree", "ELITE_TREE_PRIVATE_PTY_OK");
            }
            File profile=new File(runtime.home(),".elite-shellrc");
            byte[] original=readBytes(profile);
            try(FileOutputStream out=new FileOutputStream(profile,true)){
                out.write("# isolated persistence probe\n".getBytes(StandardCharsets.UTF_8));out.getFD().sync();
            }
            byte[] changed=readBytes(profile);
            RuntimeEnvironment reopened=RuntimeEnvironment.prepare(app);
            check(reopened.root().equals(runtime.root())&&java.util.Arrays.equals(changed,readBytes(profile)),
                "idempotent prepare preserves user profile");
            check(changed.length>original.length,"fixture edit");
            byte[] partialProfile=java.util.Arrays.copyOf(original,original.length-7);
            try(FileOutputStream out=new FileOutputStream(profile)){out.write(partialProfile);}
            RuntimeEnvironment recoveredProfile=RuntimeEnvironment.prepare(app);
            String profilePath=null;
            for(String entry:recoveredProfile.environment(runtime.home()))
                if(entry.startsWith("ENV="))profilePath=entry.substring(4);
            check(profilePath!=null&&!profilePath.equals(profile.getPath())&&
                java.util.Arrays.equals(original,readBytes(new File(profilePath))),"interrupted profile uses verified default");
            check(java.util.Arrays.equals(partialProfile,readBytes(profile)),"interrupted editable bytes preserved");
            try(FileOutputStream out=new FileOutputStream(profile)){out.write(changed);}
            check(java.util.Arrays.asList(RuntimeEnvironment.prepare(app).environment(runtime.home())).contains("ENV="+profile.getPath()),
                "edited profile restored as active");
            File existing=new File(runtime.home(),"preservar.txt");
            try(FileOutputStream out=new FileOutputStream(existing)){out.write("dados de teste".getBytes(StandardCharsets.UTF_8));}
            RuntimeEnvironment.prepare(app);
            check(new String(readBytes(existing),StandardCharsets.UTF_8).equals("dados de teste"),"existing data unchanged");
            // Distinguish actual executable path, environment and data file checks.
            command(one,"printf '\\nELITE_SHELL=%s\\n' \"$SHELL\"; printf 'ELITE_EXE=%s\\n' \"$(readlink /proc/$$/exe)\"; printf 'ELITE_TERM=%s\\n' \"$TERM\"; printf 'ELITE_HOME=%s\\nELITE_PWD=%s\\n' \"$HOME\" \"$PWD\"; if [ -r \"$TERMINFO/t/terminal-elite\" ]; then printf 'ELITE_TI=yes\\n'; fi; printf 'ELITE_%s\\n' PROBE_END");
            try{await(()->exactRow(one,"ELITE_PROBE_END"),"runtime probe completed");}
            catch(AssertionError error){throw new AssertionError("Runtime probe output: "+frameText(one),error);}
            String probe=frameText(one).replace("\n","");
            check(probe.contains("ELITE_SHELL="+runtime.shell().getPath())&&probe.contains("ELITE_EXE="+runtime.shell().getPath()),
                "runtime executable probe: "+frameText(one));
            check(exactRow(one,"ELITE_TERM=terminal-elite")&&exactRow(one,"ELITE_TI=yes")&&
                probe.contains("ELITE_HOME="+runtime.home().getPath())&&probe.contains("ELITE_PWD="+runtime.home().getPath()),
                "runtime environment probe: "+frameText(one));
            command(one,"(set -e; mkdir -p \"$TMPDIR/fixture\"; printf '%s\\n' elite > \"$TMPDIR/fixture/a\"; cp \"$TMPDIR/fixture/a\" \"$TMPDIR/fixture/b\"; mv \"$TMPDIR/fixture/b\" \"$TMPDIR/fixture/c\"; grep -q '^elite$' \"$TMPDIR/fixture/c\"; test \"$(cat \"$TMPDIR/fixture/c\")\" = elite; rm \"$TMPDIR/fixture/a\" \"$TMPDIR/fixture/c\"; rmdir \"$TMPDIR/fixture\"; printf '\\nELITE_%s\\n' BASIC)");
            await(()->exactRow(one,"ELITE_BASIC"),"basic Android tools in real shell");
            command(one,"if [ \"$(dash -c 'printf %s dash')\" = dash ] && [ \"$(sh -c 'printf %s sh')\" = sh ]; then printf '\\nELITE_%s\\n' ALIASES; fi");
            await(()->exactRow(one,"ELITE_ALIASES"),"packaged Dash command aliases");
            // Simulate an interrupted managed-asset installation without touching HOME.
            String oldTerminfo=null;
            for(String variable:runtime.environment(runtime.home()))
                if(variable.startsWith("TERMINFO="))oldTerminfo=variable.substring(9);
            check(oldTerminfo!=null,"managed terminfo path");
            File damaged=new File(oldTerminfo,"t/terminal-elite");
            byte[] complete=readBytes(damaged);
            check(complete.length>8,"valid terminfo fixture");
            byte[] partial=java.util.Arrays.copyOf(complete,8);
            try(FileOutputStream out=new FileOutputStream(damaged)){out.write(partial);out.getFD().sync();}
            RuntimeEnvironment recovered=RuntimeEnvironment.prepare(app);
            String nextTerminfo=null;
            for(String variable:recovered.environment(recovered.home()))
                if(variable.startsWith("TERMINFO="))nextTerminfo=variable.substring(9);
            check(nextTerminfo!=null&&!nextTerminfo.equals(oldTerminfo),"new managed generation");
            check(java.util.Arrays.equals(partial,readBytes(damaged)),"partial original preserved");
            check(java.util.Arrays.equals(complete,readBytes(new File(nextTerminfo,"t/terminal-elite"))),"recovered asset verified");
            check(java.util.Arrays.equals(changed,readBytes(profile)),"profile untouched in recovery");
            try(FileOutputStream out=new FileOutputStream(damaged)){out.write(complete);out.getFD().sync();}
            result.putString("managed_asset_recovery","PASS");
            result.putString("runtime_shell_and_persistence","PASS");
            result.putString("basic_tools","PASS");
            if(runtime.lineEditing()){
                command(one,"HISTSIZE=100; n=0");
                check(one.send("printf 'EDIT_%s\\n' AXC\u0002\u007fB\n".getBytes(StandardCharsets.UTF_8)),"edit bytes");
                await(()->exactRow(one,"EDIT_ABC"),"line editing");
                command(one,"n=$((n+1)); printf 'RECALL_%s\\n' \"$n\"");
                await(()->exactRow(one,"RECALL_1"),"first history command");
                check(one.send(new byte[]{27,91,65,10}),"history recall bytes");
                await(()->exactRow(one,"RECALL_2"),"history recall executes again");
                command(one,"printf 'UTF8_%s\\n' ação");
                await(()->exactRow(one,"UTF8_ação"),"native Unicode line edit");
                check(one.send("printf 'NAV_%s\\n' AB\u0001\u0005C\n".getBytes(StandardCharsets.UTF_8)),"navigation bytes");
                await(()->exactRow(one,"NAV_ABC"),"home/end editing");
                command(one,"n=$((n+1)); printf 'FC_%s\\n' \"$n\"");
                await(()->exactRow(one,"FC_3"),"history editor fixture");
                command(one,"fc -e : -1");
                await(()->exactRow(one,"FC_4"),"fc temporary file in private runtime");
                result.putString("line_edit_history_unicode","PASS");
            }

            waitForIdleSync();
            File folder=app.getExternalFilesDir(null);
            check(folder!=null,"isolated screenshot directory");
            await(()->{
                AtomicReference<Boolean> ready=new AtomicReference<>(false);
                ui(()->ready.set(find(screen,"Status: Pronto para uso",false)!=null));
                return ready.get();
            },"ready panel");
            ui(()->{
                check(find(screen,"Terminal Elite",false)!=null,"wordmark");
                check(find(screen,"Ambiente: Android",false)!=null,"welcome");
                check(find(screen,"Status: Pronto para uso",false)!=null,"live status");
                String[] keys={"ESC","/","↕","HOME","↑","END","PGUP","TAB","CTRL","ALT","←","↓","→","PGDN"};
                for(String k:keys)check(find(screen,k,false)!=null,"auxiliary key "+k);
                capture(screen,new File(folder,"elite-main.png"));
                click(screen,"Abrir menu de navegação",true);
                String[] actions={"Nova sessão","Arquivos (armazenamento)","Gerenciador de pacotes","Configurações","Acesso ao armazenamento","Ajuda e documentação","Sobre o Terminal Elite","Fechar janela do terminal"};
                for(String label:actions)check(find(screen,label,false)!=null,"drawer "+label);
                check(find(screen,a.name()+" (ativa)",false)!=null,"selected active row");
                check(find(screen,"Renomear "+a.name(),true)!=null,"rename icon");
                check(find(screen,"Fechar "+a.name(),true)!=null,"close icon");
            });
            waitForIdleSync();
            ui(()->{capture(screen,new File(folder,"elite-drawer.png"));screen.closeDrawer();});
            result.putString("visual_contract","PASS");
            ui(()->click(screen,"Nova sessão",true));
            SessionRegistry.Entry b=registry.selected();SessionController two=b.controller();
            check(a.id()!=b.id(),"second session created");
            await(()->two.state()==SessionController.State.RUNNING&&two.frame()!=null,"second session running");
            ui(()->{click(screen,"Abrir menu de navegação",true);click(screen,a.name(),false);});
            check(registry.selected().id()==a.id(),"drawer selected first");
            command(one,"printf '\\033[H\\033[2JELITE_%s\\n' FIRST");
            await(()->contains(one,"ELITE_FIRST"),"first PTY");
            ui(()->{click(screen,"Abrir menu de navegação",true);click(screen,b.name(),false);});
            check(registry.selected().id()==b.id(),"drawer selected second");
            AtomicReference<InputConnection> connection=new AtomicReference<>();
            ui(()->{
                connection.set(screen.terminal().onCreateInputConnection(new EditorInfo()));
                check(connection.get()!=null&&connection.get().commitText("printf 'ELITE_%s\\n' SECOND",1),"selected input");
                check(connection.get().performEditorAction(EditorInfo.IME_ACTION_NONE),"selected enter");
            });
            await(()->contains(two,"ELITE_SECOND"),"selected PTY");
            check(!contains(one,"ELITE_SECOND"),"isolated output");
            ui(()->{
                click(screen,"CTRL",false);check(screen.terminal().auxiliaryCtrl(),"ctrl toggled");
                check(connection.get().commitText("c",1),"CTRL+C sent");
                check(!screen.terminal().auxiliaryCtrl(),"one-shot cleared");
                click(screen,"ALT",false);check(screen.terminal().auxiliaryAlt(),"alt toggled");
                click(screen,"Abrir menu de navegação",true);click(screen,a.name(),false);
                check(!screen.terminal().auxiliaryAlt(),"modifier cleared on session switch");
                check(!connection.get().commitText("stale",1),"old session connection rejected");
                click(screen,"Ocultar painel do ambiente",true);
                check(find(screen,"Ambiente: Android",false)==null,"panel dismissed");
            });
            ui(()->{
                click(screen,"Abrir menu de navegação",true);
                click(screen,"Renomear "+b.name(),true);
                AlertDialog dialog=sessionDialog(screen);
                EditText text=editor(dialog.getWindow().getDecorView());
                check(text!=null,"rename editor");
                text.setText("Sessão personalizada");
                check(dialog.getButton(DialogInterface.BUTTON_POSITIVE).performClick(),"rename confirm");
            });
            await(()->registry.get(b.id()).name().equals("Sessão personalizada"),"actual rename");
            waitForIdleSync();
            ui(()->{
                click(screen,"Fechar Sessão personalizada",true);
                check(sessionDialog(screen).getButton(DialogInterface.BUTTON_NEGATIVE).performClick(),"close cancel");
            });
            waitForIdleSync();
            check(registry.get(b.id())!=null,"cancel preserved session");
            ui(()->{
                click(screen,"Fechar Sessão personalizada",true);
                check(sessionDialog(screen).getButton(DialogInterface.BUTTON_POSITIVE).performClick(),"close confirm");
            });
            await(()->registry.get(b.id())==null && registry.selectedId()==a.id(),"actual close; first still selected");
            ui(screen::closeDrawer);
            check(two.awaitTermination(5000) && two.state()==SessionController.State.CLOSED,"second session terminated");
            check(one.state()==SessionController.State.RUNNING,"first unaffected");
            result.putString("rename_close_dialogs","PASS");
            if(Build.VERSION.SDK_INT>=30) {
                // Rename dialog may have briefly opened the IME; normalize visibility.
                if(imeVisible(screen)){
                    ui(()->click(screen,"Teclado",true));
                    await(()->!imeVisible(screen),"initial IME hidden");
                }
                ui(()->click(screen,"Teclado",true));
                await(()->imeVisible(screen),"product header shows system IME");
                ui(()->click(screen,"Teclado",true));
                await(()->!imeVisible(screen),"product header hides system IME");
                result.putString("header_keyboard_toggle","PASS");
            }
            ui(()->{
                float d=screen.getResources().getDisplayMetrics().density;
                float y=screen.getHeight()/2f;
                swipe(screen,10*d,y,95*d,y+2*d);
                check(screen.drawerOpen(),"edge open");
                swipe(screen,150*d,y,60*d,y+2*d);
                check(!screen.drawerOpen(),"edge close");
                swipe(screen,10*d,y,12*d,y-95*d);
                check(!screen.drawerOpen(),"vertical gesture not intercepted");
                View slash=find(screen,"/",false);
                check(slash!=null,"slash key");
                long down=SystemClock.uptimeMillis();
                touch(slash,down,MotionEvent.ACTION_DOWN,slash.getWidth()/2f,slash.getHeight()/2f);
                touch(slash,down,MotionEvent.ACTION_MOVE,slash.getWidth()/2f,-30*d);
                touch(slash,down,MotionEvent.ACTION_CANCEL,slash.getWidth()/2f,-30*d);
                // Do not read or replace the user's clipboard during this test.
            });
            result.putString("edge_and_popup_cancel","PASS");
            // Read known bytes in the real PTY: ALT+a and ALT+b with the lock held.
            command(one,"stty -echo -icanon min 1 time 0; printf '\\nELITE_%s\\n' RAW; dd bs=1 count=4 2>/dev/null | od -An -tx1; stty sane");
            await(()->contains(one,"ELITE_RAW"),"raw reader ready");
            ui(()->{
                View alt=find(screen,"ALT",false);
                check(alt!=null&&alt.performLongClick(),"ALT lock");
                check(screen.terminal().auxiliaryLocked(false),"locked");
                check(screen.terminal().sendText("a")&&screen.terminal().sendText("b"),"locked sends");
                check(screen.terminal().auxiliaryLocked(false),"lock persists");
                click(screen,"ALT",false);
                check(!screen.terminal().auxiliaryAlt()&&!screen.terminal().auxiliaryLocked(false),"unlock");
            });
            await(()->exactRow(one,"1b 61 1b 62"),"exact locked ALT bytes");
            result.putString("locked_modifier_bytes","PASS");
            command(one,"stty -echo -icanon min 1 time 0; printf '\\nELITE_%s\\n' REPEAT; dd bs=1 count=9 2>/dev/null | od -An -tx1; stty sane");
            await(()->contains(one,"ELITE_REPEAT"),"repeat reader ready");
            AtomicReference<View> arrow=new AtomicReference<>();
            long hold=SystemClock.uptimeMillis();
            ui(()->{
                View v=find(screen,"↑",false);check(v!=null,"repeat key");arrow.set(v);
                touch(v,hold,MotionEvent.ACTION_DOWN,v.getWidth()/2f,v.getHeight()/2f);
            });
            try{await(()->exactRow(one,"1b 5b 41 1b 5b 41 1b 5b 41"),"three actual arrow sequences");}
            finally{ui(()->{View v=arrow.get();touch(v,hold,MotionEvent.ACTION_CANCEL,v.getWidth()/2f,v.getHeight()/2f);});}
            Thread.sleep(200);
            check(one.state()==SessionController.State.RUNNING,"repeat canceled, session remains live");
            result.putString("repeat_pty_bytes","PASS");
            EliteBlackNeonActivity hostActivity=activity;
            File privateRoot=app.productHome();
            File chosen=new File(privateRoot,"Projetos ' teste");
            check(chosen.mkdir(),"create isolated fixture");
            File nested=new File(chosen,"subpasta");
            check(nested.mkdir(),"nested fixture");
            boolean outsideDenied=false;
            try{DirectoryPicker.requireDirectory(privateRoot,privateRoot.getParentFile());}
            catch(java.io.IOException expected){outsideDenied=true;}
            check(outsideDenied,"reject outside root");
            ui(()->{
                click(screen,"Abrir menu de navegação",true);
                click(screen,"Arquivos (armazenamento)",false);
            });
            DirectoryPicker picker=(DirectoryPicker)field(hostActivity,"picker");
            AlertDialog folderDialog=(AlertDialog)field(picker,"dialog");
            ListView list=(ListView)field(picker,"list");
            await(()->uiReady(()->list.isEnabled()&&list.getAdapter().getCount()==1),"folder list loaded");
            ui(()->check(list.performItemClick(list.getChildAt(0),0,list.getAdapter().getItemId(0)),"choose directory"));
            await(()->uiReady(()->list.isEnabled()&&"subpasta".equals(list.getAdapter().getItem(0))),"nested directory listed");
            ui(()->check(((View)field(picker,"up")).performClick(),"navigate up"));
            await(()->uiReady(()->list.isEnabled()&&chosen.getName().equals(list.getAdapter().getItem(0))),"root restored");
            ui(()->check(list.performItemClick(list.getChildAt(0),0,list.getAdapter().getItemId(0)),"reselect directory"));
            await(()->uiReady(()->list.isEnabled()&&"subpasta".equals(list.getAdapter().getItem(0))),"directory ready");
            ui(()->check(folderDialog.getButton(DialogInterface.BUTTON_POSITIVE).performClick(),"open in terminal"));
            await(()->registry.selectedId()!=a.id(),"directory session selected");
            SessionRegistry.Entry folderEntry=registry.selected();
            SessionController folderSession=folderEntry.controller();
            await(()->folderSession.state()==SessionController.State.RUNNING,"directory session running");
            command(folderSession,"printf '\\n%s\\n' \"${PWD##*/}\"");
            await(()->exactRow(folderSession,chosen.getName()),"actual cwd with spaces and quote");
            check(app.initialDirectory(folderEntry).equals("~/"+chosen.getName()),"initial directory metadata");
            check(one.state()==SessionController.State.RUNNING,"previous session preserved");
            result.putString("private_directory_session","PASS");
            File external=StorageLocations.appExternal(app);
            check(external!=null&&!StorageLocations.sharedGranted(app),"isolated external workspace; no broad grant");
            File extFolder=new File(external,"elite-external-fixture");
            check(extFolder.mkdir(),"external test folder");
            ui(()->{
                click(screen,"Abrir menu de navegação",true);
                click(screen,"Arquivos (armazenamento)",false);
            });
            DirectoryPicker extPicker=(DirectoryPicker)field(hostActivity,"picker");
            AlertDialog extDialog=(AlertDialog)field(extPicker,"dialog");
            ListView extList=(ListView)field(extPicker,"list");
            ui(()->{
                View chooser=find(extDialog.getWindow().getDecorView(),"Locais de armazenamento",true);
                check(chooser instanceof Spinner,"storage root selector");
                ((Spinner)chooser).setSelection(1);
            });
            await(()->uiReady(()->extList.isEnabled()&&extList.getAdapter().getCount()==1&&
                "elite-external-fixture".equals(extList.getAdapter().getItem(0))),"external listing");
            ui(()->check(extList.performItemClick(extList.getChildAt(0),0,extList.getAdapter().getItemId(0)),"select external folder"));
            await(()->uiReady(()->extList.isEnabled()&&extList.getAdapter().getCount()==0),"external folder selected");
            ui(()->check(extDialog.getButton(DialogInterface.BUTTON_POSITIVE).performClick(),"open external folder"));
            await(()->registry.selectedId()!=folderEntry.id(),"external session selected");
            SessionRegistry.Entry externalEntry=registry.selected();
            SessionController extSession=externalEntry.controller();
            await(()->extSession.state()==SessionController.State.RUNNING,"external session running");
            command(extSession,"printf '%s' 'arquivo de teste' > prova.txt; printf '\\nELITE_%s\\n' EXTERNAL");
            await(()->exactRow(extSession,"ELITE_EXTERNAL"),"external file command");
            check(new String(readBytes(new File(extFolder,"prova.txt")),StandardCharsets.UTF_8).equals("arquivo de teste"),"real external file written");
            check(app.initialDirectory(externalEntry).equals(extFolder.getCanonicalPath()),"external cwd metadata");
            ui(()->check(registry.remove(externalEntry.id())&&registry.select(folderEntry.id()),"return to private session"));
            check(extSession.awaitTermination(5000)&&folderSession.state()==SessionController.State.RUNNING,"external closes independently");
            result.putString("app_external_directory","PASS");
            String[] routes={"Gerenciador de pacotes","Configurações","Acesso ao armazenamento","Ajuda e documentação","Sobre o Terminal Elite"};
            for(String route:routes){
                ui(()->{
                    click(screen,"Abrir menu de navegação",true);
                    click(screen,route,false);
                    AlertDialog d=(AlertDialog)field(hostActivity,"routeDialog");
                    check(d!=null&&d.isShowing()&&!screen.drawerOpen(),"route displayed "+route);
                    check(find(d.getWindow().getDecorView(),route,false)!=null,"route title "+route);
                    if(route.equals("Gerenciador de pacotes")){
                        View root=d.getWindow().getDecorView();
                        for(String label:new String[]{"Atualizar lista","Verificar fonte","Configurar fonte local"}){
                            View control=find(root,label,false);
                            check(control!=null&&!control.isEnabled(),"unavailable catalog control "+label);
                        }
                        check(find(root,"Catálogo ainda indisponível",false)!=null,"catalog status");
                        EditText search=editor(root);
                        check(search!=null&&!search.isEnabled(),"search disabled without verified catalog");
                        check(d.getButton(DialogInterface.BUTTON_NEGATIVE).performClick(),"dismiss catalog");
                    }else {
                        View root=d.getWindow().getDecorView();
                        if(route.equals("Configurações")){
                            for(String heading:new String[]{"Depuração","Entrada do terminal","Visualização do terminal"})
                                check(find(root,heading,false)!=null,"settings group "+heading);
                            for(String name:new String[]{"Notificações de falhas","Teclado virtual do Android","Teclado virtual somente sem teclado físico","Ajuste das margens"}){
                                View control=find(root,name,false);
                                check(control!=null&&!control.isEnabled(),"pending preference "+name);
                            }
                        }else if(route.equals("Ajuda e documentação")){
                            for(String heading:new String[]{"Primeiros passos","Teclado e comandos","Arquivos e diretórios","Pacotes e configurações","Segurança dos dados"})
                                check(find(root,heading,false)!=null,"local help "+heading);
                        }else if(route.equals("Acesso ao armazenamento")){
                            View grant=find(root,"Conceder acesso",false);
                            check(grant!=null&&!grant.isEnabled(),"external permission disabled");
                        }
                        check(d.getButton(DialogInterface.BUTTON_POSITIVE).performClick(),"dismiss route");
                    }
                });
                waitForIdleSync();
            }
            check(registry.selectedId()==folderEntry.id(),"routes did not replace session");
            result.putString("secondary_routes","PASS");
            ui(()->{
                click(screen,"Abrir menu de navegação",true);
                click(screen,"Fechar janela do terminal",false);
            });
            await(hostActivity::isFinishing,"exit closes window");
            check(folderSession.state()==SessionController.State.RUNNING&&one.state()==SessionController.State.RUNNING,"exit retains sessions");
            result.putString("exit_retains_sessions","PASS");
            result.putString("session_actions","PASS");
            result.putString("auxiliary_and_ime","PASS");
            result.putString("stream","ELITE_BLACK_NEON_OK\n");code=Activity.RESULT_OK;
        }catch(Throwable t){result.putString("stream","ELITE_BLACK_NEON_FAILED: "+t+"\n");}
        finally{
            app.sessions().close();
            if(activity!=null){EliteBlackNeonActivity a=activity;try{ui(a::finish);}catch(Throwable ignored){}}
        }
        finish(code,result);
    }
}
