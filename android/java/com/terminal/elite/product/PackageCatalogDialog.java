package com.terminal.elite.product;

import android.app.Activity;
import android.app.AlertDialog;
import android.graphics.drawable.GradientDrawable;
import android.view.Gravity;
import android.widget.Button;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.TextView;
import android.widget.ListView;
import android.widget.BaseAdapter;
import android.view.View;
import android.view.ViewGroup;
import android.view.inputmethod.EditorInfo;
import java.io.IOException;
import java.util.Collections;
import java.util.List;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/** Visual shell for the catalog before an independent source has been approved.
 * There are deliberately no synthetic package records or executable operations.
 * Stage 8 connects the verified catalog to this surface. */
public final class PackageCatalogDialog {
    private PackageCatalogDialog(){}
    private static int dp(Activity a,int n){return Math.round(n*a.getResources().getDisplayMetrics().density);}
    private static TextView label(Activity a,String text,int size,int color){
        TextView v=new TextView(a);v.setText(text);v.setTextSize(size);v.setTextColor(color);return v;
    }
    private static Button unavailableButton(Activity a,String title){
        Button b=new Button(a);b.setText(title);b.setAllCaps(false);
        GradientDrawable border=new GradientDrawable();border.setColor(0xff151d28);
        border.setCornerRadius(dp(a,6));border.setStroke(Math.max(1,dp(a,1)),0xff3a4c5d);
        b.setBackground(border);b.setTextColor(0xff8696a6);b.setEnabled(false);return b;
    }
    public interface Source {
        List<Item> query(String term,boolean updates)throws IOException;
        Detail detail(String name)throws IOException;
    }
    public interface Operation {
        void run(String action,String name)throws IOException;
    }
    public static final class Item {
        public final String name,installed,description;
        public final boolean protectedPackage;
        public Item(String name,String installed,String description,boolean protectedPackage){
            this.name=name;this.installed=installed;this.description=description;this.protectedPackage=protectedPackage;
        }
    }
    public static final class Detail {
        public final String installed,candidate,policy;
        public final boolean protectedPackage,upgradable;
        public Detail(String installed,String candidate,String policy,boolean protectedPackage,boolean upgradable){
            this.installed=installed;this.candidate=candidate;this.policy=policy;
            this.protectedPackage=protectedPackage;this.upgradable=upgradable;
        }
    }
    private static Button actionButton(Activity a,String title){
        Button b=unavailableButton(a,title);b.setEnabled(true);EliteDialogs.action(b);return b;
    }
    public static AlertDialog connected(Activity a,Source source,Operation operation,boolean admin,String operationStatus){
        return new Connected(a,source,operation,admin,operationStatus).dialog;
    }
    private static final class Connected {
        final Activity activity;final Source source;final Operation operation;final boolean admin;
        final ExecutorService worker=Executors.newSingleThreadExecutor(r->{Thread t=new Thread(r,"elite-package-query");t.setDaemon(true);return t;});
        final AlertDialog dialog;final EditText search;final TextView summary,status;
        final Button find,updates,refresh,verify,recover;final ListView list;
        AlertDialog child;List<Item> rows=Collections.emptyList();boolean busy,closed;
        final BaseAdapter adapter=new BaseAdapter(){
            public int getCount(){return rows.size();}
            public Item getItem(int n){return rows.get(n);}
            public long getItemId(int n){return n;}
            public View getView(int position,View recycled,ViewGroup parent){
                Item item=getItem(position);LinearLayout row=new LinearLayout(activity);row.setOrientation(LinearLayout.VERTICAL);
                row.setPadding(dp(activity,10),dp(activity,8),dp(activity,10),dp(activity,8));
                GradientDrawable edge=new GradientDrawable();edge.setColor(0xff101923);edge.setCornerRadius(dp(activity,6));edge.setStroke(1,0xff253d50);row.setBackground(edge);
                TextView name=label(activity,item.name,15,0xff58b8ff);name.setTypeface(null,android.graphics.Typeface.BOLD);row.addView(name);
                row.addView(label(activity,item.installed==null?"Disponível no índice APT":"Instalado: "+item.installed,12,item.installed==null?0xffc0cfde:0xff63dcb1));
                TextView description=label(activity,item.description,12,0xffaebdcb);description.setMaxLines(2);row.addView(description);
                return row;
            }
        };
        Connected(Activity a,Source src,Operation op,boolean allowed,String operationStatus){
            activity=a;source=src;operation=op;admin=allowed;
            LinearLayout content=new LinearLayout(a);content.setOrientation(LinearLayout.VERTICAL);content.setPadding(dp(a,16),dp(a,4),dp(a,16),dp(a,6));
            content.addView(label(a,"APT e DPKG do ambiente Debian. Operações administrativas abrem uma sessão de terminal.",13,0xffc0cfde));
            search=new EditText(a);search.setSingleLine(true);search.setHint("Pesquisar pacotes");search.setImeOptions(EditorInfo.IME_ACTION_SEARCH);EliteDialogs.field(search);
            content.addView(search,new LinearLayout.LayoutParams(-1,-2));
            LinearLayout queryBar=new LinearLayout(a);find=actionButton(a,"Pesquisar");updates=actionButton(a,"Atualizações");
            pair(queryBar,find,updates);content.addView(queryBar);
            summary=label(a,"Consultando pacotes instalados…",13,0xff58b8ff);summary.setPadding(0,dp(a,6),0,dp(a,4));summary.setAccessibilityLiveRegion(View.ACCESSIBILITY_LIVE_REGION_POLITE);content.addView(summary);
            status=label(a,(operationStatus==null?"":operationStatus+"\n")+(admin?"As alterações usam o APT real.":"Conta sem privilégios administrativos: somente consulta."),12,0xfff2c778);
            status.setAccessibilityLiveRegion(View.ACCESSIBILITY_LIVE_REGION_POLITE);content.addView(status);
            LinearLayout controls=new LinearLayout(a);refresh=actionButton(a,"Atualizar lista");verify=actionButton(a,"Verificar");pair(controls,refresh,verify);content.addView(controls);
            recover=actionButton(a,"Recuperar operação");content.addView(recover,new LinearLayout.LayoutParams(-1,-2));
            list=new ListView(a);list.setAdapter(adapter);list.setDividerHeight(dp(a,5));
            list.setDivider(new android.graphics.drawable.ColorDrawable(android.graphics.Color.TRANSPARENT));
            boolean landscape=a.getResources().getConfiguration().orientation==android.content.res.Configuration.ORIENTATION_LANDSCAPE;
            android.widget.ScrollView viewport=new android.widget.ScrollView(a);viewport.setFillViewport(false);viewport.addView(content);
            View body;
            if(landscape){
                LinearLayout columns=new LinearLayout(a);columns.setOrientation(LinearLayout.HORIZONTAL);
                columns.setPadding(0,0,dp(a,16),0);
                int height=Math.max(dp(a,160),a.getResources().getDisplayMetrics().heightPixels*55/100);
                columns.addView(viewport,new LinearLayout.LayoutParams(0,height,1));
                columns.addView(list,new LinearLayout.LayoutParams(0,height,1));
                body=columns;
            }else{
                content.addView(list,new LinearLayout.LayoutParams(-1,Math.min(dp(a,300),Math.max(dp(a,96),a.getResources().getDisplayMetrics().heightPixels/4))));
                body=viewport;
            }
            content.setFocusableInTouchMode(true);
            dialog=EliteDialogs.builder(a).setTitle("Gerenciador de pacotes").setView(body).setNegativeButton("Fechar",null).create();
            dialog.setOnShowListener(d->{dialog.getWindow().setSoftInputMode(android.view.WindowManager.LayoutParams.SOFT_INPUT_STATE_ALWAYS_HIDDEN);content.requestFocus();load("",false);});
            dialog.setOnDismissListener(d->{closed=true;if(child!=null)child.dismiss();worker.shutdownNow();});
            find.setOnClickListener(v->load(search.getText().toString().trim(),false));
            updates.setOnClickListener(v->load("",true));
            search.setOnEditorActionListener((v,action,event)->{if(action==EditorInfo.IME_ACTION_SEARCH){load(search.getText().toString().trim(),false);return true;}return false;});
            refresh.setOnClickListener(v->confirm("refresh","","Atualizar os índices APT?","Os índices serão obtidos dos repositórios configurados. Nenhum pacote será atualizado automaticamente."));
            verify.setOnClickListener(v->launch("check",""));
            recover.setOnClickListener(v->confirm("recover","","Recuperar transação?","O DPKG tentará concluir configurações pendentes e o APT verificará dependências. Leia as mensagens e confirme somente se concordar."));
            list.setOnItemClickListener((parent,view,position,id)->details(rows.get(position)));
            enabled();
        }
        void pair(LinearLayout row,Button left,Button right){
            row.addView(left,new LinearLayout.LayoutParams(0,-2,1));LinearLayout.LayoutParams p=new LinearLayout.LayoutParams(0,-2,1);p.leftMargin=dp(activity,8);row.addView(right,p);
        }
        void enabled(){find.setEnabled(!busy);updates.setEnabled(!busy);search.setEnabled(!busy);list.setEnabled(!busy);refresh.setEnabled(!busy&&admin);verify.setEnabled(!busy&&admin);recover.setEnabled(!busy&&admin);}
        void load(String term,boolean onlyUpdates){
            if(closed||busy)return;busy=true;enabled();summary.setText("Consultando APT e DPKG…");
            worker.execute(()->{try{
                List<Item> result=source.query(term,onlyUpdates);activity.runOnUiThread(()->{
                    if(closed)return;rows=result.size()>200?result.subList(0,200):result;adapter.notifyDataSetChanged();
                    summary.setText((onlyUpdates?"Atualizações disponíveis: ":term.isEmpty()?"Pacotes instalados: ":"Resultados: ")+result.size()+(result.size()>200?" (refine a busca; exibindo 200)":""));busy=false;enabled();
                });
            }catch(IOException|RuntimeException e){failed(e);}});
        }
        void failed(Exception e){activity.runOnUiThread(()->{if(closed)return;busy=false;rows=Collections.emptyList();adapter.notifyDataSetChanged();summary.setText("Consulta indisponível");status.setText("Falha: "+(e.getMessage()==null?e.getClass().getSimpleName():e.getMessage()));enabled();});}
        void details(Item item){
            if(closed||busy)return;busy=true;enabled();
            worker.execute(()->{try{
                Detail d=source.detail(item.name);activity.runOnUiThread(()->{
                    if(closed)return;busy=false;enabled();
                    String msg=item.description+"\n\nInstalado: "+(d.installed==null?"Não":d.installed)+"\nCandidato: "+(d.candidate==null?"Indisponível":d.candidate)+(d.protectedPackage?"\nPacote protegido pelo gerenciador.":"")+"\n\n"+d.policy;
                    AlertDialog.Builder builder=EliteDialogs.builder(activity).setTitle(item.name).setMessage(msg).setNegativeButton("Fechar",null);
                    if(admin&&d.installed==null&&d.candidate!=null)builder.setPositiveButton("Instalar",(x,w)->confirm("install",item.name,"Instalar "+item.name+"?","O APT resolverá as dependências e exibirá a transação no terminal."));
                    if(admin&&d.upgradable)builder.setPositiveButton("Atualizar",(x,w)->confirm("upgrade",item.name,"Atualizar "+item.name+"?","A versão candidata será aplicada pelo APT sem remoções automáticas."));
                    if(admin&&d.installed!=null&&!d.protectedPackage){
                        builder.setNeutralButton("Remover",(x,w)->confirm("remove",item.name,"Remover "+item.name+"?","Revise os pacotes afetados no terminal. O APT solicitará confirmação; nenhuma limpeza automática será executada."));
                    }
                    child=builder.create();child.show();
                });
            }catch(IOException|RuntimeException e){failed(e);}});
        }
        void confirm(String action,String name,String title,String message){
            if(closed||busy||!admin)return;
            child=EliteDialogs.builder(activity).setTitle(title).setMessage(message).setNegativeButton("Cancelar",null).setPositiveButton("Abrir no terminal",(d,w)->launch(action,name)).create();child.show();
        }
        void launch(String action,String name){
            if(closed||busy||!admin)return;
            busy=true;enabled();
            // Revalidation may query APT, so never perform it on the UI thread.
            worker.execute(()->{try{operation.run(action,name);activity.runOnUiThread(()->{if(!closed)dialog.dismiss();});}catch(IOException|RuntimeException e){failed(e);}});
        }
    }
    public static AlertDialog unavailable(Activity a){
        LinearLayout content=new LinearLayout(a);content.setOrientation(LinearLayout.VERTICAL);
        content.setPadding(dp(a,16),dp(a,4),dp(a,16),dp(a,6));
        content.addView(label(a,"Pacotes instalados e catálogo independente verificado. As operações serão executadas em uma sessão separada.",13,0xffc0cfde));
        EditText search=new EditText(a);search.setSingleLine(true);search.setHint("Pesquisar pacotes");search.setEnabled(false);
        content.addView(search,new LinearLayout.LayoutParams(-1,-2));
        TextView summary=label(a,"Catálogo ainda indisponível",13,0xff58b8ff);
        summary.setPadding(0,dp(a,8),0,dp(a,4));content.addView(summary);
        TextView status=label(a,"A fonte independente e o banco de pacotes serão integrados na etapa 8. Nenhuma operação será executada antes da validação.",13,0xfff2c778);
        status.setPadding(0,dp(a,4),0,dp(a,8));content.addView(status);
        LinearLayout controls=new LinearLayout(a);controls.setOrientation(LinearLayout.HORIZONTAL);
        controls.addView(unavailableButton(a,"Atualizar lista"),new LinearLayout.LayoutParams(0,dp(a,48),1));
        LinearLayout.LayoutParams right=new LinearLayout.LayoutParams(0,dp(a,48),1);right.leftMargin=dp(a,8);
        controls.addView(unavailableButton(a,"Verificar fonte"),right);content.addView(controls);
        LinearLayout.LayoutParams full=new LinearLayout.LayoutParams(-1,dp(a,48));full.topMargin=dp(a,6);
        content.addView(unavailableButton(a,"Configurar fonte local"),full);
        TextView empty=label(a,"Nenhum catálogo verificado para exibir.",13,0xffc0cfde);
        empty.setGravity(Gravity.CENTER);empty.setPadding(dp(a,8),dp(a,8),dp(a,8),dp(a,8));
        content.addView(empty,new LinearLayout.LayoutParams(-1,Math.min(dp(a,180),Math.max(dp(a,96),a.getResources().getDisplayMetrics().heightPixels/5))));
        content.setFocusableInTouchMode(true);
        AlertDialog dialog=EliteDialogs.builder(a).setTitle("Gerenciador de pacotes")
            .setView(content).setNegativeButton("Fechar",null).create();
        dialog.setOnShowListener(d->{dialog.getWindow().setSoftInputMode(android.view.WindowManager.LayoutParams.SOFT_INPUT_STATE_ALWAYS_HIDDEN);content.requestFocus();});
        return dialog;
    }
}
