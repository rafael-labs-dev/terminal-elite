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
        default String indexStatus()throws IOException{return null;}
        default Detail removalPlan(String name,Detail approved)throws IOException{throw new IOException("Plano de remoção indisponível");}
    }
    public interface Operation {
        void run(String action,String name)throws IOException;
        default void run(String action,String name,Detail approved)throws IOException{run(action,name);}
    }

    public static final class ChangeState {
        public final boolean running,success;public final String stage,logs;
        public ChangeState(boolean running,boolean success,String stage,String logs){
            this.running=running;this.success=success;this.stage=stage;this.logs=logs;
        }
    }
    public enum Change { INSTALL, REMOVE, UPGRADE, REFRESH, RECOVER, CHECK }
    public interface BackgroundChange {
        void start(Change change,String name,char[] password)throws IOException;
        default void start(Change change,String name,char[] password,Detail approved)throws IOException{start(change,name,password);}
        ChangeState state();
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
        public final java.util.Map<String,String> removalPlan;
        public Detail(String installed,String candidate,String policy,boolean protectedPackage,boolean upgradable){
            this(installed,candidate,policy,protectedPackage,upgradable,Collections.emptyMap());
        }
        public Detail(String installed,String candidate,String policy,boolean protectedPackage,boolean upgradable,java.util.Map<String,String> removalPlan){
            this.installed=installed;this.candidate=candidate;this.policy=policy;this.protectedPackage=protectedPackage;this.upgradable=upgradable;
            this.removalPlan=Collections.unmodifiableMap(new java.util.TreeMap<>(removalPlan));
        }
    }
    private static Button actionButton(Activity a,String title){
        Button b=unavailableButton(a,title);b.setEnabled(true);EliteDialogs.action(b);return b;
    }
    public static AlertDialog connected(Activity a,Source source,Operation operation,boolean admin,String operationStatus){
        return connected(a,source,operation,admin,operationStatus,null,false);
    }
    public static AlertDialog connected(Activity a,Source source,Operation operation,boolean admin,String operationStatus,BackgroundChange backgroundChange,boolean passwordRequired){
        return new Connected(a,source,operation,admin,operationStatus,backgroundChange,passwordRequired).dialog;
    }
    private static final class Connected {
        final Activity activity;final Source source;final boolean admin,passwordRequired;
        final BackgroundChange backgroundChange;final String initialStatus;
        final android.os.Handler changeHandler=new android.os.Handler(android.os.Looper.getMainLooper());
        final ExecutorService worker=Executors.newSingleThreadExecutor(r->{Thread t=new Thread(r,"elite-package-query");t.setDaemon(true);return t;});
        final AlertDialog dialog;final EditText search;final TextView summary,status;
        final Button updates,refresh,verify,recover;final ListView list;
        AlertDialog child;List<Item> rows=Collections.emptyList();boolean busy,closed,updatesView,querying,searchPending,debounceReady,suppressSearch;
        long queryGeneration;
        final Runnable autoSearch=()->{debounceReady=true;drainSearch();};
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
        Connected(Activity a,Source src,Operation op,boolean allowed,String operationStatus,BackgroundChange background,boolean needsPassword){
            activity=a;source=src;admin=allowed;backgroundChange=background;passwordRequired=needsPassword;
            initialStatus=(operationStatus==null?"":operationStatus+"\n")+(admin?"As alterações usam o APT real.":"Conta sem privilégios administrativos: somente consulta.");
            LinearLayout content=new LinearLayout(a);content.setOrientation(LinearLayout.VERTICAL);content.setPadding(dp(a,16),dp(a,4),dp(a,16),dp(a,6));
            content.addView(label(a,"APT e DPKG do ambiente Debian. Atualizar lista sincroniza os índices; Atualizações mostra novas versões dos pacotes instalados. Instalação, atualização e remoção nesta central.",13,0xffc0cfde));
            search=new EditText(a);search.setSingleLine(true);search.setHint("Pesquisar pacotes automaticamente");search.setImeOptions(EditorInfo.IME_ACTION_SEARCH);EliteDialogs.field(search);
            content.addView(search,new LinearLayout.LayoutParams(-1,-2));
            updates=actionButton(a,"Atualizações");
            content.addView(updates,new LinearLayout.LayoutParams(-1,-2));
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
            dialog.setOnShowListener(d->{dialog.getWindow().setSoftInputMode(android.view.WindowManager.LayoutParams.SOFT_INPUT_STATE_ALWAYS_HIDDEN);content.requestFocus();
                if(backgroundChange!=null&&backgroundChange.state()!=null&&backgroundChange.state().running){busy=true;enabled();showProgress();}else load("",false);});
            dialog.setOnDismissListener(d->{closed=true;changeHandler.removeCallbacksAndMessages(null);if(child!=null)child.dismiss();worker.shutdownNow();});
            search.addTextChangedListener(new android.text.TextWatcher(){
                public void beforeTextChanged(CharSequence s,int start,int count,int after){}
                public void onTextChanged(CharSequence s,int start,int before,int count){if(!suppressSearch)scheduleSearch(350);}
                public void afterTextChanged(android.text.Editable s){}
            });
            updates.setOnClickListener(v->{
                if(closed||busy||searchPending)return;
                suppressSearch=true;
                try{search.setText("");}finally{suppressSearch=false;}
                load("",true);
            });
            search.setOnEditorActionListener((v,action,event)->{
                if(action==EditorInfo.IME_ACTION_SEARCH){scheduleSearch(0);return true;}
                return false;
            });
            refresh.setOnClickListener(v->{if(backgroundChange!=null)confirmRefresh();});
            verify.setOnClickListener(v->confirmIntegrated(Change.CHECK,"",null,"Verificar integridade?","O DPKG verificará configurações pendentes e o APT verificará dependências. Nenhum pacote será instalado, removido ou reparado. Uma pendência existente será mantida até recuperação validada.","Verificar"));
            recover.setOnClickListener(v->confirmIntegrated(Change.RECOVER,"",null,"Recuperar operação?","O DPKG tentará concluir configurações pendentes. O APT poderá instalar dependências necessárias, sem remoções automáticas. A operação será verificada antes de liberar novas alterações.","Recuperar"));
            list.setOnItemClickListener((parent,view,position,id)->details(rows.get(position)));
            enabled();
        }
        void pair(LinearLayout row,Button left,Button right){
            row.addView(left,new LinearLayout.LayoutParams(0,-2,1));LinearLayout.LayoutParams p=new LinearLayout.LayoutParams(0,-2,1);p.leftMargin=dp(activity,8);row.addView(right,p);
        }
        void enabled(){
            boolean idle=!busy&&!searchPending;
            updates.setEnabled(idle);search.setEnabled(!busy||querying);list.setEnabled(idle);
            refresh.setEnabled(idle&&admin&&backgroundChange!=null);verify.setEnabled(idle&&admin&&backgroundChange!=null);
            recover.setEnabled(idle&&admin&&backgroundChange!=null);
        }
        void scheduleSearch(long delay){
            if(closed||(busy&&!querying))return;
            queryGeneration++;updatesView=false;searchPending=true;debounceReady=false;
            changeHandler.removeCallbacks(autoSearch);
            rows=Collections.emptyList();adapter.notifyDataSetChanged();
            summary.setText("Preparando pesquisa…");enabled();
            changeHandler.postDelayed(autoSearch,delay);
        }
        void drainSearch(){
            if(closed||busy||!searchPending||!debounceReady)return;
            searchPending=false;
            String term=search.getText().toString().trim().toLowerCase(java.util.Locale.ROOT);
            if(!term.isEmpty()&&!term.matches("[a-z0-9][a-z0-9+.-]{1,79}")){
                summary.setText(term.length()==1?"Digite pelo menos dois caracteres.":"Use um nome de pacote válido (até 80 caracteres).");
                status.setText(operationContext());enabled();return;
            }
            load(term,false);
        }
        String operationContext(){
            ChangeState latest=backgroundChange==null?null:backgroundChange.state();
            if(latest==null)return initialStatus;
            return "Última operação: "+latest.stage+"\n"+(admin?"As alterações usam o APT real.":"Conta sem privilégios administrativos: somente consulta.");
        }
        void load(String term,boolean onlyUpdates){
            if(closed||busy)return;
            busy=true;querying=true;updatesView=onlyUpdates;final long generation=++queryGeneration;
            enabled();status.setText(operationContext());
            summary.setText(onlyUpdates?"Verificando atualizações dos pacotes…":"Consultando APT e DPKG…");
            worker.execute(()->{try{
                List<Item> result=source.query(term,onlyUpdates);
                String observation=null;
                if(onlyUpdates||!term.isEmpty()){
                    try{observation=source.indexStatus();}
                    catch(IOException|RuntimeException e){observation="Estado dos índices não verificado. A consulta pode estar desatualizada.";}
                }
                final String indexNote=observation;
                activity.runOnUiThread(()->{
                    if(closed)return;busy=false;querying=false;
                    if(generation!=queryGeneration){enabled();drainSearch();return;}
                    rows=result.size()>200?result.subList(0,200):result;adapter.notifyDataSetChanged();
                    status.setText(operationContext()+(indexNote==null?"":"\n"+indexNote));
                    summary.setText((onlyUpdates?"Atualizações nos índices locais: ":term.isEmpty()?"Pacotes instalados: ":"Resultados: ")+result.size()+(result.size()>200?" (refine a busca; exibindo 200)":""));
                    enabled();
                });
            }catch(IOException|RuntimeException e){activity.runOnUiThread(()->{
                if(closed)return;busy=false;querying=false;
                if(generation!=queryGeneration){enabled();drainSearch();return;}
                failed(e);
            });}});
        }
        void failed(Exception e){activity.runOnUiThread(()->{if(closed)return;busy=false;rows=Collections.emptyList();adapter.notifyDataSetChanged();summary.setText("Consulta indisponível");status.setText("Falha: "+(e.getMessage()==null?e.getClass().getSimpleName():e.getMessage())+"\n"+operationContext());enabled();});}
        void details(Item item){
            if(closed||busy)return;busy=true;enabled();
            worker.execute(()->{try{
                Detail d=source.detail(item.name);activity.runOnUiThread(()->{
                    if(closed)return;busy=false;enabled();
                    String msg=item.description+"\n\nInstalado: "+(d.installed==null?"Não":d.installed)+"\nCandidato: "+(d.candidate==null?"Indisponível":d.candidate)+(d.protectedPackage?"\nPacote protegido pelo gerenciador.":"")+"\n\n"+d.policy;
                    AlertDialog.Builder builder=EliteDialogs.builder(activity).setTitle(item.name).setMessage(msg).setNegativeButton("Fechar",null);
                    boolean installable=admin&&backgroundChange!=null&&d.installed==null&&d.candidate!=null;
                    if(installable&&passwordRequired){
                        showInstallWithPassword(builder,item.name,d);
                        return;
                    }
                    if(installable)builder.setPositiveButton("Instalar",(x,w)->startBackgroundChange(Change.INSTALL,item.name,new char[0],d));
                    if(admin&&backgroundChange!=null&&d.upgradable)builder.setPositiveButton("Atualizar",(x,w)->confirmUpgrade(item.name,d));
                    if(admin&&backgroundChange!=null&&d.installed!=null&&!d.protectedPackage){
                        builder.setNeutralButton("Remover",(x,w)->confirmRemoval(item.name,d));
                    }
                    child=builder.create();child.show();
                });
            }catch(IOException|RuntimeException e){failed(e);}});
        }

        private EditText administrativePassword(){
            EditText password=new EditText(activity);
            password.setSingleLine(true);
            password.setInputType(android.text.InputType.TYPE_CLASS_TEXT|android.text.InputType.TYPE_TEXT_VARIATION_PASSWORD);
            password.setHint("Senha administrativa");password.setSaveEnabled(false);
            password.setImportantForAutofill(View.IMPORTANT_FOR_AUTOFILL_NO);EliteDialogs.field(password);
            return password;
        }
        private void showInstallWithPassword(AlertDialog.Builder builder,String name,Detail approved){
            LinearLayout body=new LinearLayout(activity);
            body.setPadding(dp(activity,16),dp(activity,4),dp(activity,16),dp(activity,8));
            EditText password=administrativePassword();
            body.addView(password,new LinearLayout.LayoutParams(-1,-2));
            AlertDialog details=builder.setView(body).setPositiveButton("Instalar",null).create();
            showPasswordAction(details,password,Change.INSTALL,name,approved);
        }
        private void confirmUpgrade(String name,Detail approved){
            confirmIntegrated(Change.UPGRADE,name,approved,"Atualizar "+name+"?",
                "Versão instalada: "+approved.installed+"\nNova versão: "+approved.candidate+
                "\n\nO APT resolverá as dependências necessárias, sem remoções automáticas, downgrade ou alterações de pacotes retidos.","Confirmar atualização");
        }
        private void confirmRefresh(){
            confirmIntegrated(Change.REFRESH,"",null,"Atualizar os índices APT?",
                "Sincronizar os índices dos repositórios configurados. Nenhum pacote instalado será atualizado.","Atualizar lista");
        }
        private void confirmIntegrated(Change change,String name,Detail approved,String title,String message,String button){
            if(closed||busy||!admin||backgroundChange==null)return;
            LinearLayout body=new LinearLayout(activity);body.setOrientation(LinearLayout.VERTICAL);
            body.setPadding(dp(activity,16),dp(activity,4),dp(activity,16),dp(activity,8));
            android.widget.ScrollView messageScroll=new android.widget.ScrollView(activity);
            messageScroll.addView(label(activity,message,14,EliteDialogs.TEXT));
            body.addView(messageScroll,new LinearLayout.LayoutParams(-1,Math.min(dp(activity,200),activity.getResources().getDisplayMetrics().heightPixels/3)));
            EditText password=administrativePassword();
            if(passwordRequired)body.addView(password);
            AlertDialog confirmation=EliteDialogs.builder(activity).setTitle(title).setView(body)
                .setNegativeButton("Cancelar",null).setPositiveButton(button,null).create();
            showPasswordAction(confirmation,password,change,name,approved);
        }
        private void confirmRemoval(String name,Detail approved){
            if(closed||busy||!admin)return;
            final String previousSummary=summary.getText().toString();
            busy=true;enabled();summary.setText("Calculando plano de remoção no APT…");
            worker.execute(()->{try{
                Detail plan=source.removalPlan(name,approved);
                activity.runOnUiThread(()->{
                    if(closed)return;
                    busy=false;summary.setText(previousSummary);enabled();
                    StringBuilder msg=new StringBuilder("O APT precisa remover os seguintes pacotes:\n\n");
                    for(java.util.Map.Entry<String,String> item:plan.removalPlan.entrySet())
                        msg.append(item.getKey()).append(" — ").append(item.getValue()).append("\n");
                    msg.append("\nConfirme somente se concordar com TODOS os pacotes acima. Nenhuma limpeza automática será executada.");
                    confirmIntegrated(Change.REMOVE,name,plan,"Remover "+name+"?",msg.toString(),"Confirmar remoção");
                });
            }catch(IOException|RuntimeException e){failed(e);}});
        }
        private void showPasswordAction(AlertDialog dialog,EditText password,Change change,String name,Detail approved){
            child=dialog;
            dialog.setOnDismissListener(d->password.setText(""));
            dialog.setOnShowListener(d->{
                dialog.getWindow().setSoftInputMode(android.view.WindowManager.LayoutParams.SOFT_INPUT_STATE_ALWAYS_HIDDEN);
                dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener(v->{
                    if(passwordRequired&&password.length()==0){password.setError("Informe a senha");return;}
                    char[] secret=new char[password.length()];password.getText().getChars(0,secret.length,secret,0);
                    dialog.dismiss();
                    startBackgroundChange(change,name,secret,approved);
                });
            });dialog.show();
        }
        void startBackgroundChange(Change change,String name,char[] secret,Detail approved){
            try{
                backgroundChange.start(change,name,secret,approved);
                busy=true;enabled();showProgress();
            }catch(IOException|RuntimeException e){
                java.util.Arrays.fill(secret,'\0');busy=false;enabled();
                String reason=e.getMessage()==null?e.getClass().getSimpleName():e.getMessage();
                status.setText("Falha: "+reason+"\n"+operationContext());
                child=EliteDialogs.builder(activity).setTitle("Falha na operação APT").setMessage(reason).setPositiveButton("Fechar",null).create();child.show();
            }
        }
        void showProgress(){
            if(closed)return;
            LinearLayout body=new LinearLayout(activity);body.setOrientation(LinearLayout.VERTICAL);
            body.setPadding(dp(activity,16),dp(activity,8),dp(activity,16),dp(activity,8));
            TextView stage=label(activity,"Preparando operação APT",15,EliteDialogs.ACCENT);
            EliteDialogs.headingIcon(stage,"ic_elite_packages");stage.setAccessibilityLiveRegion(View.ACCESSIBILITY_LIVE_REGION_POLITE);body.addView(stage);
            android.widget.ProgressBar progress=new android.widget.ProgressBar(activity,null,android.R.attr.progressBarStyleHorizontal);
            progress.setIndeterminate(true);progress.setIndeterminateTintList(android.content.res.ColorStateList.valueOf(EliteDialogs.ACCENT));body.addView(progress);
            TextView logs=label(activity,"",12,EliteDialogs.SECONDARY);logs.setTypeface(android.graphics.Typeface.MONOSPACE);
            logs.setTextIsSelectable(true);logs.setPadding(dp(activity,10),dp(activity,10),dp(activity,10),dp(activity,10));
            android.widget.ScrollView scroll=new android.widget.ScrollView(activity);
            scroll.setBackground(EliteDialogs.surface(activity,EliteDialogs.DEEP,EliteDialogs.BORDER,8));scroll.addView(logs);
            body.addView(scroll,new LinearLayout.LayoutParams(-1,Math.min(dp(activity,240),activity.getResources().getDisplayMetrics().heightPixels/3)));
            AlertDialog progressDialog=EliteDialogs.builder(activity).setTitle("Gerenciador de pacotes").setView(body).setPositiveButton("Fechar",null).create();
            child=progressDialog;progressDialog.setCancelable(false);progressDialog.setCanceledOnTouchOutside(false);
            progressDialog.setOnDismissListener(d->{changeHandler.removeCallbacksAndMessages(null);if(!closed){busy=false;enabled();if(updatesView)load("",true);else scheduleSearch(0);}});
            progressDialog.show();
            Runnable observe=new Runnable(){public void run(){
                if(closed||!progressDialog.isShowing())return;
                ChangeState state=backgroundChange.state();if(state==null)return;
                stage.setText(state.stage);stage.setTextColor(state.running?EliteDialogs.ACCENT:state.success?0xff63dcb1:EliteDialogs.WARNING);
                if(!logs.getText().toString().equals(state.logs)){logs.setText(state.logs);scroll.post(()->scroll.fullScroll(View.FOCUS_DOWN));}
                progress.setVisibility(state.running?View.VISIBLE:View.GONE);
                progressDialog.getButton(AlertDialog.BUTTON_POSITIVE).setEnabled(!state.running);
                if(state.running)changeHandler.postDelayed(this,250);
                else status.setText(state.stage);
            }};observe.run();
        }

    }
    public static AlertDialog unavailable(Activity a){
        LinearLayout content=new LinearLayout(a);content.setOrientation(LinearLayout.VERTICAL);
        content.setPadding(dp(a,16),dp(a,4),dp(a,16),dp(a,6));
        content.addView(label(a,"Pacotes instalados e catálogo independente verificado. As operações serão realizadas nesta central quando estiver disponível.",13,0xffc0cfde));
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
