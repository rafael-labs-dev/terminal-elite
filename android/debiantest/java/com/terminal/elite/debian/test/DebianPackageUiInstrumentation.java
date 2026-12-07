package com.terminal.elite.debian.test;

import android.app.Activity;
import android.app.AlertDialog;
import android.app.Instrumentation;
import android.content.Intent;
import android.os.Bundle;
import android.view.View;
import android.view.ViewGroup;
import android.view.accessibility.AccessibilityNodeInfo;
import android.widget.Button;
import android.widget.EditText;
import android.widget.ListView;
import android.widget.TextView;
import com.terminal.elite.engine.SessionController;
import com.terminal.elite.engine.SessionRegistry;
import com.terminal.elite.product.PackageCatalogDialog;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicReference;

/** Exercise existing controls, not a replacement package UI. */
public final class DebianPackageUiInstrumentation extends Instrumentation {
    @Override public void onCreate(Bundle args){super.onCreate(args);start();}
    private static void check(boolean b,String message)throws IOException{if(!b)throw new IOException(message);}
    private interface Condition{boolean ok();}
    private static void until(Condition c,int seconds,String failure)throws Exception{
        long end=System.nanoTime()+TimeUnit.SECONDS.toNanos(seconds);
        while(System.nanoTime()<end){if(c.ok())return;Thread.sleep(100);}
        throw new IOException(failure);
    }
    private static Object field(Object object,String name){
        try{java.lang.reflect.Field f=object.getClass().getDeclaredField(name);f.setAccessible(true);return f.get(object);}
        catch(ReflectiveOperationException e){throw new AssertionError(e);}
    }
    private static View find(View v,Class<?> kind,String label){
        if(kind.isInstance(v)&&(label==null||(v instanceof TextView&&label.contentEquals(((TextView)v).getText()))))return v;
        if(v instanceof ViewGroup){ViewGroup g=(ViewGroup)v;for(int i=0;i<g.getChildCount();i++){View hit=find(g.getChildAt(i),kind,label);if(hit!=null)return hit;}}
        return null;
    }
    private void open(DebianTestActivity a)throws Exception{
        runOnMainSync(()->{
            a.screen().openDrawer();
            View item=find(a.screen(),Button.class,"Gerenciador de pacotes");
            if(item==null)item=find(a.screen(),TextView.class,"Gerenciador de pacotes");
            if(item==null)throw new AssertionError("Drawer package action missing");
            while(!item.isClickable()&&item.getParent() instanceof View)item=(View)item.getParent();
            if(!item.performClick())throw new AssertionError("Drawer click refused");
        });
        until(()->{AlertDialog d=(AlertDialog)field(a,"dialog");return d!=null&&d.isShowing();},10,"Package dialog missing");
    }
    private View control(DebianTestActivity a,Class<?> type,String label){
        return find(((AlertDialog)field(a,"dialog")).getWindow().getDecorView(),type,label);
    }
    private void press(DebianTestActivity a,String text)throws Exception{
        AtomicReference<Boolean> ready=new AtomicReference<>(false);
        until(()->{runOnMainSync(()->{View v=control(a,Button.class,text);ready.set(v!=null&&v.isEnabled());});return ready.get();},30,"Button unavailable: "+text);
        runOnMainSync(()->{if(!control(a,Button.class,text).performClick())throw new AssertionError("Button click refused: "+text);});
    }
    private boolean clickWindow(String text){
        AccessibilityNodeInfo root=getUiAutomation().getRootInActiveWindow();
        if(root==null||!"com.terminal.elite.debian.audit".contentEquals(root.getPackageName()))return false;
        for(AccessibilityNodeInfo item:root.findAccessibilityNodeInfosByText(text)){
            if(item.getText()==null||!text.contentEquals(item.getText())||!item.isEnabled())continue;
            if(item.performAction(AccessibilityNodeInfo.ACTION_CLICK))return true;
        }
        return false;
    }
    private void window(String text)throws Exception{until(()->clickWindow(text),15,"Confirmation control missing: "+text);}
    private void observeResult(String text)throws Exception{
        until(()->{
            AccessibilityNodeInfo root=getUiAutomation().getRootInActiveWindow();
            return root!=null&&!root.findAccessibilityNodeInfosByText(text).isEmpty();
        },15,"Result text not displayed: "+text);
    }
    private boolean hasText(View view,String value){
        if(view instanceof TextView&&((TextView)view).getText().toString().contains(value))return true;
        if(view instanceof ViewGroup){ViewGroup group=(ViewGroup)view;for(int i=0;i<group.getChildCount();i++)if(hasText(group.getChildAt(i),value))return true;}
        return false;
    }
    private void queryRecovery(DebianTestActivity a)throws Exception{
        runOnMainSync(()->((EditText)control(a,EditText.class,null)).setText("a"));
        press(a,"Pesquisar");
        java.util.concurrent.atomic.AtomicBoolean observed=new java.util.concurrent.atomic.AtomicBoolean();
        until(()->{runOnMainSync(()->{
            View root=((AlertDialog)field(a,"dialog")).getWindow().getDecorView();
            observed.set(hasText(root,"Consulta indisponível")&&hasText(root,"Use pelo menos dois caracteres"));
        });return observed.get();},30,"Invalid query did not report error");
        runOnMainSync(()->((EditText)control(a,EditText.class,null)).setText("apt"));
        press(a,"Pesquisar");
        until(()->{runOnMainSync(()->{
            View root=((AlertDialog)field(a,"dialog")).getWindow().getDecorView();
            observed.set(hasText(root,"Resultados:")&&!hasText(root,"Use pelo menos dois caracteres")&&!hasText(root,"Consulta indisponível")&&hasText(root,"As alterações usam o APT real."));
        });return observed.get();},30,"Stale query error or missing administrative context");
    }
    private void queryTree(DebianTestActivity a)throws Exception{
        runOnMainSync(()->((EditText)control(a,EditText.class,null)).setText("tree"));
        press(a,"Pesquisar");
        AtomicReference<Integer> index=new AtomicReference<>(-1);
        until(()->{
            runOnMainSync(()->{
                ListView list=(ListView)control(a,ListView.class,null);
                if(list==null||!list.isEnabled())return;
                for(int n=0;n<list.getAdapter().getCount();n++){
                    Object item=list.getAdapter().getItem(n);
                    if(item instanceof PackageCatalogDialog.Item&&"tree".equals(((PackageCatalogDialog.Item)item).name)){index.set(n);break;}
                }
            });return index.get()>=0;
        },30,"Tree missing from search");
        runOnMainSync(()->{ListView list=(ListView)control(a,ListView.class,null);int n=index.get();View row=list.getAdapter().getView(n,null,list);if(!list.performItemClick(row,n,list.getAdapter().getItemId(n)))throw new AssertionError("Package row click refused");});
    }
    private static boolean contains(SessionController.Frame f,String text){
        if(f==null)return false;StringBuilder s=new StringBuilder();
        for(int r=0;r<f.rows();r++){for(int c=0;c<f.columns();c++)if(f.width(r,c)!=0)s.appendCodePoint(f.codepoint(r,c));s.append('\n');}
        return s.toString().contains(text);
    }
    private void complete(DebianTestApplication app,long previous)throws Exception{
        until(()->{SessionRegistry.Entry e=app.sessions().selected();return e!=null&&e.id()!=previous&&e.name().startsWith("APT");},30,"New operation session missing");
        SessionRegistry.Entry e=app.sessions().selected();SessionController c=e.controller();
        long end=System.nanoTime()+TimeUnit.SECONDS.toNanos(180);boolean confirmed=false;
        while(!c.isTerminated()&&System.nanoTime()<end){
            if(!confirmed&&contains(c.frame(),"[Y/n]")){check(c.send("y\n".getBytes(StandardCharsets.US_ASCII)),"APT confirmation rejected");confirmed=true;}
            Thread.sleep(80);
        }
        check(c.isTerminated()&&Integer.valueOf(0).equals(c.exitCode()),"APT UI operation failed: "+c.exitCode());
        until(()->!app.packageOperationActive(),60,"Journal owner did not finish validation");
        check(app.packageStatus().contains("código 0"),"Operation status not published");
        app.sessions().remove(e.id());
    }
    @Override public void onStart(){
        Bundle out=new Bundle();int code=Activity.RESULT_CANCELED;
        DebianTestApplication owner=(DebianTestApplication)getTargetContext().getApplicationContext();
        DebianTestActivity a=null;String phase="prepare";
        try{
            check("com.terminal.elite.debian.audit".equals(owner.getPackageName()),"Audit package required");
            owner.setInstrumentationMode();
            a=(DebianTestActivity)startActivitySync(new Intent(owner,DebianTestActivity.class).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
            final DebianTestActivity screen=a;
            until(()->screen.screen()!=null&&owner.sessions().selected()!=null,45,"Terminal unavailable");
            phase="query recovery";open(a);queryRecovery(a);window("Fechar");
            phase="refresh";open(a);long previous=owner.sessions().selectedId();press(a,"Atualizar lista");window("Abrir no terminal");complete(owner,previous);
            phase="cancel";open(a);queryTree(a);observeResult("Candidato:");window("Fechar");
            check(owner.packages().detail("tree").installed==null,"Cancellation changed package state");
            phase="install";queryTree(a);previous=owner.sessions().selectedId();
            int installCount=owner.sessions().entries().size();
            window("Instalar");
            until(()->{
                AccessibilityNodeInfo root=getUiAutomation().getRootInActiveWindow();
                if(root==null)return false;
                return root.findAccessibilityNodeInfosByText("Fechar").stream().anyMatch(n->
                    n.getText()!=null&&"Fechar".contentEquals(n.getText())&&!n.isEnabled());
            },15,"Install progress dialog did not block closing while active");
            until(()->owner.changeState()!=null&&!owner.changeState().running,180,"Background install did not finish");
            check(owner.changeState().success,"Background install failed: "+owner.changeState().stage+" "+owner.changeState().logs);
            check(!owner.changeState().logs.isEmpty(),"APT output missing");
            check(owner.sessions().selectedId()==previous&&owner.sessions().entries().size()==installCount,"Install created or selected a terminal session");
            check(owner.packages().detail("tree").installed!=null,"Install not reflected");
            observeResult("Instalação validada");window("Fechar");
            phase="remove";queryTree(a);window("Remover");window("Cancelar");
            check(owner.packages().detail("tree").installed!=null,"Removal cancellation altered package");
            queryTree(a);window("Remover");previous=owner.sessions().selectedId();int count=owner.sessions().entries().size();window("Confirmar remoção");
            until(()->owner.changeState()!=null&&!owner.changeState().running,180,"Background removal did not finish");
            check(owner.changeState().success,"Background removal failed: "+owner.changeState().stage+" "+owner.changeState().logs);
            check(owner.sessions().selectedId()==previous&&owner.sessions().entries().size()==count,"Removal created or selected a terminal session");
            check(owner.packages().detail("tree").installed==null,"Removal not reflected");
            observeResult("Remoção validada");window("Fechar");
            phase="install error";queryTree(a);observeResult("Candidato:");
            // APT state can change after the dialog opens. Simulate a successful
            // concurrent installation in this isolated Debian before confirming.
            owner.packages().changeInBackground(PackageCatalogDialog.Change.INSTALL,"tree",new char[0],(stage,log)->{});
            PackageCatalogDialog.ChangeState prior=owner.changeState();
            window("Instalar");
            until(()->{
                PackageCatalogDialog.ChangeState state=owner.changeState();
                return state!=null&&state!=prior&&!state.running;
            },30,"Background install error did not finish");
            check(!owner.changeState().success&&owner.changeState().stage.contains("Pacote já instalado"),
                "APT precondition error missing: "+owner.changeState().stage);
            observeResult("Falha: Pacote já instalado");
            check(owner.sessions().selectedId()==previous&&owner.sessions().entries().size()==count,"Install error changed terminal sessions");
            window("Fechar");
            owner.packages().changeInBackground(PackageCatalogDialog.Change.REMOVE,"tree",new char[0],(stage,log)->{});
            phase="check";previous=owner.sessions().selectedId();
            final long beforeCheck=previous;
            final int beforeCount=owner.sessions().entries().size();
            press(a,"Verificar");
            until(()->owner.packageStatus().contains("concluída (código 0)")
                &&owner.sessions().selectedId()==beforeCheck
                &&owner.sessions().entries().size()==beforeCount
                &&owner.sessions().entries().stream().noneMatch(e->"APT — check".equals(e.name())),30,"Check did not close and restore the previous session");
            out.putString("check_completion","ELITE_APT_CHECK_AUTO_CLOSE_OK");
            out.putString("ui","ELITE_APT_DRAWER_SINGLE_TAP_INSTALL_REMOVE_CHECK_OK");
            code=Activity.RESULT_OK;
        }catch(Exception|AssertionError e){out.putString("failure",phase+": "+e);}
        finally{if(a!=null){DebianTestActivity closing=a;runOnMainSync(closing::finish);}owner.sessions().close();}
        finish(code,out);
    }
}
