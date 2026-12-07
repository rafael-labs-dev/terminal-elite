package com.terminal.elite.debian.test;
import android.app.*;
import android.content.*;
import android.os.Bundle;
import android.view.*;
import android.widget.*;
import com.terminal.elite.product.BlackNeonScreen;
import com.terminal.elite.engine.*;
import com.terminal.elite.debian.DebianAccount;
import java.io.IOException;
import java.util.concurrent.TimeUnit;

public final class DebianSettingsInstrumentation extends Instrumentation {
    @Override public void onCreate(Bundle b){super.onCreate(b);start();}
    private static void check(boolean ok,String m)throws IOException{if(!ok)throw new IOException(m);}
    private static View find(View v,String text,boolean description){
        if(description?text.contentEquals(v.getContentDescription()==null?"":v.getContentDescription()):v instanceof TextView&&text.contentEquals(((TextView)v).getText()))return v;
        if(v instanceof ViewGroup){ViewGroup g=(ViewGroup)v;for(int i=0;i<g.getChildCount();i++){View hit=find(g.getChildAt(i),text,description);if(hit!=null)return hit;}}
        return null;
    }
    private static Object field(Object x,String name){
        try{java.lang.reflect.Field f=x.getClass().getDeclaredField(name);f.setAccessible(true);return f.get(x);}
        catch(ReflectiveOperationException e){throw new AssertionError(e);}
    }
    private static AlertDialog dialog(DebianTestActivity a){return (AlertDialog)field(a,"dialog");}
    private void open(DebianTestActivity a,String name){
        runOnMainSync(()->{a.screen().openDrawer();View v=find(a.screen(),name,false);
            if(v==null)throw new AssertionError("Drawer action absent "+name);
            while(!v.isClickable()&&v.getParent() instanceof View)v=(View)v.getParent();
            if(!v.performClick())throw new AssertionError("Drawer click refused");});
        waitForIdleSync();
    }
    private void item(DebianTestActivity a,String label){
        runOnMainSync(()->{
            ListView list=dialog(a).getListView();
            if(list==null)throw new AssertionError("Missing category list");
            for(int i=0;i<list.getCount();i++)if(label.equals(String.valueOf(list.getItemAtPosition(i)))){
                list.performItemClick(list.getAdapter().getView(i,null,list),i,list.getAdapter().getItemId(i));return;}
            throw new AssertionError("Missing category "+label);});
        waitForIdleSync();
    }
    private void settings(DebianTestActivity a){open(a,"Configurações");item(a,"Configurações do terminal");}
    private void button(DebianTestActivity a,int which){runOnMainSync(()->{if(!dialog(a).getButton(which).performClick())throw new AssertionError("Button refused");});waitForIdleSync();}
    private void set(DebianTestActivity a,String label,boolean value){View v=find(dialog(a).getWindow().getDecorView(),label,false);if(!(v instanceof CompoundButton))throw new AssertionError("Missing switch "+label);((CompoundButton)v).setChecked(value);}
    private void tune(DebianTestActivity a){
        runOnMainSync(()->{
            View root=dialog(a).getWindow().getDecorView();
            SeekBar font=(SeekBar)find(root,"Tamanho da fonte",true);
            if(font==null||font.getMax()!=12)throw new AssertionError("Font slider maximum");font.setProgress(font.getMax());
            ((SeekBar)find(root,"Margem horizontal",true)).setProgress(9);
            ((SeekBar)find(root,"Tamanho das alças de seleção",true)).setProgress(32-TerminalView.HANDLE_MIN_DP);
            set(a,"Fonte monoespaçada do Android",true);set(a,"Cursor em bloco (desligado: contorno)",false);
            set(a,"Fundo original Black Neon",false);set(a,"Exibir teclas auxiliares",false);set(a,"Exibir painel do ambiente",false);set(a,"Reduzir animações do menu",true);
            View r=find(root,"Abrir somente pelo botão Teclado",false);if(!(r instanceof RadioButton))throw new AssertionError("Radio missing");r.performClick();if(!((RadioButton)r).isChecked())throw new AssertionError("Radio selection failed");
        });
    }
    private DebianTestActivity start(DebianTestApplication app)throws Exception{
        DebianTestActivity a=(DebianTestActivity)startActivitySync(new Intent(app,DebianTestActivity.class).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
        long until=System.nanoTime()+TimeUnit.SECONDS.toNanos(45);
        while(a.screen()==null&&System.nanoTime()<until)Thread.sleep(100);
        check(a.screen()!=null,"Terminal screen not ready");waitForIdleSync();return a;
    }
    private void verify(DebianTestActivity a)throws Exception{
        runOnMainSync(()->{
            BlackNeonScreen s=a.screen();TerminalView v=s.terminal();
            int px=Math.round(9*a.getResources().getDisplayMetrics().density);
            if(v.selectionHandleSizeDp()!=32||v.textSizeSp()!=20||v.getPaddingLeft()!=px||v.blockCursor()||v.keyboardMode()!=2||v.touchRequestsKeyboard())throw new AssertionError("Terminal settings not applied");
            if(((View)field(s,"extraTop")).getVisibility()!=View.GONE||((View)field(s,"extraBottom")).getVisibility()!=View.GONE||((View)field(s,"welcome")).getVisibility()!=View.GONE)throw new AssertionError("Visibility preferences not applied");
            if(!(v.getBackground() instanceof android.graphics.drawable.ColorDrawable))throw new AssertionError("Plain background not applied");
        });
    }
    @Override public void onStart(){
        Bundle out=new Bundle();int code=Activity.RESULT_CANCELED;String phase="prepare";
        DebianTestApplication app=(DebianTestApplication)getTargetContext().getApplicationContext();
        DebianTestActivity a=null;BlackNeonScreen.Appearance prior=null;
        try{
            check("com.terminal.elite.debian.audit".equals(app.getPackageName()),"Audit only");
            app.prepare();DebianAccount.Profile profile=app.account().current();
            check(profile!=null&&"aptfixture".equals(profile.name),"Audit profile required");
            prior=BlackNeonScreen.Appearance.read(app);app.setInstrumentationMode();
            a=start(app);SessionRegistry.Entry entry=app.sessions().selected();check(entry!=null,"Session unavailable");
            phase="cancel";settings(a);tune(a);button(a,AlertDialog.BUTTON_NEGATIVE);
            check(BlackNeonScreen.Appearance.read(app).font==prior.font&&BlackNeonScreen.Appearance.read(app).handleSize==prior.handleSize,"Cancel changed saved size");
            phase="save";settings(a);tune(a);button(a,AlertDialog.BUTTON_POSITIVE);verify(a);
            BlackNeonScreen.Appearance saved=BlackNeonScreen.Appearance.read(app);
            check(saved.handleSize==32&&saved.font==20&&saved.margin==9&&saved.keyboard==2&&!saved.block&&!saved.keys&&!saved.panel&&!saved.wallpaper&&saved.systemFont&&saved.reducedMotion,"Saved preferences mismatch");
            check(app.sessions().get(entry.id())!=null&&!entry.controller().isTerminated(),"Appearance killed session");
            out.putString("save","ELITE_SETTINGS_SAVE_CANCEL_LIVE_SESSION_OK");
            phase="reopen";
            DebianTestActivity old=a;runOnMainSync(old::finish);waitForIdleSync();a=start(app);verify(a);
            check(app.sessions().get(entry.id())!=null,"Session lost after reopening");
            out.putString("reopen","ELITE_SETTINGS_REOPEN_PERSISTENCE_OK");
            phase="restore";
            settings(a);button(a,AlertDialog.BUTTON_NEUTRAL);button(a,AlertDialog.BUTTON_NEGATIVE);
            check(BlackNeonScreen.Appearance.read(app).font==20,"Canceled restoration changed state");
            settings(a);button(a,AlertDialog.BUTTON_NEUTRAL);button(a,AlertDialog.BUTTON_POSITIVE);
            BlackNeonScreen.Appearance def=BlackNeonScreen.Appearance.read(app);
            check(def.handleSize==TerminalView.HANDLE_DEFAULT_DP&&def.font==14&&def.margin==3&&def.keyboard==0&&def.block&&def.keys&&def.panel&&def.wallpaper&&!def.systemFont&&!def.reducedMotion,"Defaults not restored");
            out.putString("reset","ELITE_SETTINGS_RESTORE_DEFAULTS_OK");
            phase="expandable keys";
            final DebianTestActivity keyActivity=a;
            runOnMainSync(()->{
                BlackNeonScreen screen=keyActivity.screen();
                screen.applyAppearance(new BlackNeonScreen.Appearance(14,3,0,true,true,true,true,false,true));
                View toggle=find(screen,"Expandir teclas auxiliares",true);
                View panel=(View)field(screen,"extraPanel");
                LinearLayout dock=(LinearLayout)field(screen,"keysDock");
                LinearLayout top=(LinearLayout)field(screen,"extraTop"),bottom=(LinearLayout)field(screen,"extraBottom");
                if(top.getChildCount()!=7||bottom.getChildCount()!=7||toggle.getParent()==top||
                    top.getParent()!=dock||bottom.getParent()!=dock||panel.getParent()!=dock)
                    throw new AssertionError("Reference dock structure");
                if(toggle==null||panel.getVisibility()!=View.GONE||toggle.isSelected())
                    throw new AssertionError("Expandable keys initial state");
                if(!toggle.performClick()||panel.getVisibility()!=View.VISIBLE||!toggle.isSelected())
                    throw new AssertionError("Expandable keys open");
                if(find(panel,"F1",false)==null||find(panel,"F12",false)==null||find(panel,"|",false)==null)
                    throw new AssertionError("Advanced key catalog");
                if(!toggle.performClick()||panel.getVisibility()!=View.GONE||toggle.isSelected())
                    throw new AssertionError("Expandable keys close");
                screen.applyAppearance(new BlackNeonScreen.Appearance(14,3,0,true,false,true,true,false,true));
                if(panel.getVisibility()!=View.GONE||((View)field(screen,"extraTop")).getVisibility()!=View.GONE)
                    throw new AssertionError("Hide all keys");
                screen.applyAppearance(def);
            });
            check(app.sessions().get(entry.id())!=null&&!entry.controller().isTerminated(),"Expansion killed session");
            out.putString("expandable_keys","ELITE_AUX_PANEL_OPEN_CLOSE_HIDE_OK");
            phase="catalog";
            final DebianTestActivity catalog=a;
            runOnMainSync(()->{
                catalog.screen().openDrawer();
                for(String name:new String[]{"Acesso ao armazenamento","Ajuda e documentação","Sobre o Terminal Elite"})
                    if(find(catalog.screen(),name,false)!=null)throw new AssertionError("Duplicate drawer entry "+name);
                for(String name:new String[]{"Arquivos (armazenamento)","Gerenciador de pacotes","Conexões SSH/SFTP","Configurações"})
                    if(find(catalog.screen(),name,false)==null)throw new AssertionError("Missing operational entry "+name);
                if(find(catalog.screen(),"Central de comandos",false)!=null)
                    throw new AssertionError("Removed command center in drawer");
                catalog.screen().closeDrawer();
            });
            open(a,"Configurações");item(a,"Conta e inicialização");button(a,AlertDialog.BUTTON_NEGATIVE);
            item(a,"Rede e serviços");button(a,AlertDialog.BUTTON_NEGATIVE);
            item(a,"Ajuda e informações");item(a,"Sobre o Terminal Elite");button(a,AlertDialog.BUTTON_POSITIVE);
            out.putString("catalog","ELITE_SETTINGS_CATEGORIZED_DRAWER_OK");
            phase="updates";open(a,"Atualizações e novidades");
            long until=System.nanoTime()+TimeUnit.SECONDS.toNanos(8);
            while(System.nanoTime()<until){
                AlertDialog current=dialog(a);
                if(current!=null&&current.isShowing()&&"Verificar agora".contentEquals(current.getButton(AlertDialog.BUTTON_POSITIVE).getText()))break;
                Thread.sleep(100);
            }
            check(dialog(a)!=null&&dialog(a).isShowing(),"Update center unavailable");
            DebianTestActivity updateActivity=a;
            runOnMainSync(()->{
                View root=dialog(updateActivity).getWindow().getDecorView();
                if(find(root,"Verificar automaticamente",false)==null||find(root,"Notificar novas versões",false)==null||find(root,"Salvar preferências",false)==null)
                    throw new AssertionError("Update preferences unavailable");
            });
            button(a,AlertDialog.BUTTON_NEGATIVE);
            out.putString("updates","ELITE_UPDATE_CENTER_AND_PREFERENCES_UI_OK");
            phase="help";open(a,"Configurações");item(a,"Ajuda e informações");item(a,"Ajuda e documentação");
            final DebianTestActivity target=a;
            runOnMainSync(()->{
                View root=dialog(target).getWindow().getDecorView();
                for(String section:new String[]{"Primeiros passos","Pacotes Debian","SSH/SFTP","Atualizações e dados"})
                    if(find(root,section,false)==null)throw new AssertionError("Missing help section "+section);
                if(find(root,"No menu Atualizações e novidades, consulte a versão instalada, o histórico e use Verificar agora. As opções Verificar automaticamente e Notificar novas versões controlam as consultas e avisos; dependem da rede, das permissões e das condições do Android. A atualização do APK exige verificação de integridade, assinatura e confirmação do instalador Android. Encerre seus trabalhos antes de instalar. Preserve o ambiente Debian e os arquivos; não desinstale para resolver problemas. A homologação completa ainda está em andamento.",false)==null)throw new AssertionError("Current updater help missing");
                if(find(root,"Central de comandos",false)!=null)
                    throw new AssertionError("Removed command center in help");
            });
            button(a,AlertDialog.BUTTON_POSITIVE);
            phase="storage";open(a,"Configurações");item(a,"Armazenamento e permissões");check(dialog(a).isShowing(),"Storage dialog unavailable");button(a,AlertDialog.BUTTON_NEGATIVE);
            out.putString("help","ELITE_HELP_AND_STORAGE_NAVIGATION_OK");
            code=Activity.RESULT_OK;
        }catch(Exception|AssertionError e){out.putString("failure",phase+": "+e);}
        finally{
            try{if(prior!=null)prior.save(app);}catch(IOException e){out.putString("cleanup","Appearance restore failed");code=Activity.RESULT_CANCELED;}
            if(a!=null){DebianTestActivity finalA=a;runOnMainSync(finalA::finish);}
            for(SessionRegistry.Entry e:app.sessions().entries())app.sessions().remove(e.id());
        }
        finish(code,out);
    }
}
