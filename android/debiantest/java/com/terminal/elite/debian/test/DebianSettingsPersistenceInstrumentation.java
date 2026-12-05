package com.terminal.elite.debian.test;
import android.app.*;
import android.content.*;
import android.os.Bundle;
import android.view.*;
import android.view.inputmethod.*;
import android.view.accessibility.AccessibilityNodeInfo;
import com.terminal.elite.debian.*;
import com.terminal.elite.engine.*;
import com.terminal.elite.product.*;
import java.io.*;
import java.nio.charset.StandardCharsets;
import java.nio.file.*;
import java.util.*;
import java.util.concurrent.TimeUnit;

/** Audit-only, restartable fixture; no broad permission or real credentials. */
public final class DebianSettingsPersistenceInstrumentation extends Instrumentation {
    private String phase;
    @Override public void onCreate(Bundle b){super.onCreate(b);phase=b.getString("phase","verify");start();}
    private static void check(boolean ok,String message)throws IOException{if(!ok)throw new IOException(message);}
    private static final String PREF="elite-stage10-persistence-fixture";
    private static final String FILE="elite-stage10-persistence-fixture.txt";
    private static BlackNeonScreen.Appearance target(){return new BlackNeonScreen.Appearance(22,7,2,false,true,false,false,true,true,32);}
    private static String encode(BlackNeonScreen.Appearance a){return a.font+","+a.margin+","+a.keyboard+","+a.block+","+a.keys+","+a.panel+","+a.wallpaper+","+a.systemFont+","+a.reducedMotion+","+a.handleSize;}
    private static BlackNeonScreen.Appearance decode(String s){String[] v=s.split(",");return new BlackNeonScreen.Appearance(Float.parseFloat(v[0]),Integer.parseInt(v[1]),Integer.parseInt(v[2]),Boolean.parseBoolean(v[3]),Boolean.parseBoolean(v[4]),Boolean.parseBoolean(v[5]),Boolean.parseBoolean(v[6]),Boolean.parseBoolean(v[7]),Boolean.parseBoolean(v[8]),v.length>9?Integer.parseInt(v[9]):TerminalView.HANDLE_DEFAULT_DP);}
    private static boolean exact(SessionController c,String marker){
        SessionController.Frame f=c.frame();if(f==null)return false;
        for(int r=0;r<f.rows();r++){StringBuilder text=new StringBuilder();for(int col=0;col<f.columns();col++)if(f.width(r,col)!=0)text.appendCodePoint(f.codepoint(r,col));if(marker.equals(text.toString().trim()))return true;}return false;
    }
    private static void await(SessionController c,String marker)throws Exception{
        long end=System.nanoTime()+TimeUnit.SECONDS.toNanos(20);
        while(System.nanoTime()<end){if(exact(c,marker))return;if(c.isTerminated())break;Thread.sleep(80);}
        throw new IOException("Missing output "+marker);
    }
    @Override public void onStart(){
        Bundle out=new Bundle();int code=Activity.RESULT_CANCELED;DebianTestActivity activity=null;
        DebianTestApplication app=(DebianTestApplication)getTargetContext().getApplicationContext();
        try{
            check("com.terminal.elite.debian.audit".equals(app.getPackageName()),"Audit only");
            DebianEnvironment env=app.prepare();DebianAccount.Profile profile=app.account().current();
            check(profile!=null&&"aptfixture".equals(profile.name)&&profile.defaultUser,"Audit profile required");
            SharedPreferences state=app.getSharedPreferences(PREF,Context.MODE_PRIVATE);
            Path file=env.sessionHome(profile).toPath().resolve(FILE);
            if("seed".equals(phase)){
                check(!state.contains("prior")&&!Files.exists(file,LinkOption.NOFOLLOW_LINKS),"Fixture already exists");
                check(state.edit().putString("prior",encode(BlackNeonScreen.Appearance.read(app))).commit(),"Snapshot failed");
                Files.write(file,"ELITE_PERSIST_DATA".getBytes(StandardCharsets.US_ASCII),StandardOpenOption.CREATE_NEW);
                target().save(app);out.putString("seed","ELITE_SETTINGS_PERSISTENCE_SEEDED_OK");
            }else if("restore".equals(phase)){
                check(state.contains("prior"),"No fixture snapshot");
                decode(state.getString("prior","")).save(app);
                Files.deleteIfExists(file);check(state.edit().clear().commit(),"Fixture restore failed");
                out.putString("restore","ELITE_SETTINGS_FIXTURE_RESTORED_OK");
            }else{
                check(state.contains("prior"),"Fixture missing");
                check(encode(target()).equals(encode(BlackNeonScreen.Appearance.read(app))),"Persistent appearance mismatch");
                check(Files.isRegularFile(file)&&"ELITE_PERSIST_DATA".equals(new String(Files.readAllBytes(file),StandardCharsets.US_ASCII)),"Persistent guest data mismatch");
                app.setInstrumentationMode();
                activity=(DebianTestActivity)startActivitySync(new Intent(app,DebianTestActivity.class).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
                long deadline=System.nanoTime()+TimeUnit.SECONDS.toNanos(40);
                while((activity.screen()==null||app.sessions().selected()==null)&&System.nanoTime()<deadline)Thread.sleep(80);
                check(activity.screen()!=null&&app.sessions().selected()!=null&&!activity.preparationShown(),"Unexpected fresh provisioning");
                TerminalView v=activity.screen().terminal();SessionController c=app.sessions().selected().controller();
                while(c.state()!=SessionController.State.RUNNING&&System.nanoTime()<deadline)Thread.sleep(80);
                check(c.state()==SessionController.State.RUNNING,"Session not running");
                runOnMainSync(()->{
                    if(v.selectionHandleSizeDp()!=32||v.textSizeSp()!=22||v.keyboardMode()!=2||v.touchRequestsKeyboard()||v.blockCursor())throw new AssertionError("Live preference mismatch");
                    AccessibilityNodeInfo node=v.createAccessibilityNodeInfo();
                    if(!"Terminal".contentEquals(node.getContentDescription())||!v.isImportantForAccessibility())throw new AssertionError("Accessibility node missing");
                    android.content.res.Configuration cfg=new android.content.res.Configuration(app.getResources().getConfiguration());cfg.fontScale=1.5f;
                    Context scaled=app.createConfigurationContext(cfg);TerminalView scaledView=new TerminalView(scaled);
                    if(scaledView.textSizeSp()!=22)throw new AssertionError("Scaled context lost preference");
                    v.requestFocus();InputConnection ic=v.onCreateInputConnection(new EditorInfo());
                    if(!ic.commitText("printf '\\n%s\\n' ELITE_IME_PERSIST_OK",1)||!ic.commitText("\n",1))throw new AssertionError("IME rejected input");
                });
                await(c,"ELITE_IME_PERSIST_OK");
                runOnMainSync(()->{
                    KeyEvent[] events=KeyCharacterMap.load(KeyCharacterMap.VIRTUAL_KEYBOARD).getEvents("echo ELITE_KEY_EVENTS_OK".toCharArray());
                    if(events==null)throw new AssertionError("Key map unavailable");
                    for(KeyEvent e:events){if(e.getAction()==KeyEvent.ACTION_DOWN)v.onKeyDown(e.getKeyCode(),e);else v.onKeyUp(e.getKeyCode(),e);}
                    v.onKeyDown(KeyEvent.KEYCODE_ENTER,new KeyEvent(KeyEvent.ACTION_DOWN,KeyEvent.KEYCODE_ENTER));
                    v.onKeyUp(KeyEvent.KEYCODE_ENTER,new KeyEvent(KeyEvent.ACTION_UP,KeyEvent.KEYCODE_ENTER));
                });
                await(c,"ELITE_KEY_EVENTS_OK");
                check(app.account().current().uid==profile.uid,"Profile changed");
                out.putString("verify","ELITE_SETTINGS_RESTART_UPDATE_DATA_OK");
                out.putString("input","ELITE_IME_AND_KEY_EVENTS_OK");
                out.putString("accessibility","ELITE_ACCESSIBILITY_NODE_SCALE_CONTEXT_OK");
            }
            code=Activity.RESULT_OK;
        }catch(Exception|AssertionError e){out.putString("failure",phase+": "+e);}
        finally{if(activity!=null){DebianTestActivity a=activity;runOnMainSync(a::finish);}for(SessionRegistry.Entry e:app.sessions().entries())app.sessions().remove(e.id());}
        finish(code,out);
    }
}
