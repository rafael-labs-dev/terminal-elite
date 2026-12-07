package com.terminal.elite.debian.test;
import android.app.Activity;
import android.app.AlertDialog;
import android.graphics.Color;
import android.os.Build;
import android.os.Bundle;
import android.view.WindowInsets;
import android.widget.TextView;
import com.terminal.elite.engine.SessionRegistry;
import com.terminal.elite.product.BlackNeonScreen;
import com.terminal.elite.product.DirectoryPicker;
import com.terminal.elite.product.EliteDialogs;
import com.terminal.elite.product.EliteSetupPanel;
import com.terminal.elite.product.EliteAccountPanel;
import com.terminal.elite.debian.DebianAccount;
import com.terminal.elite.debian.DebianRemote;
import com.terminal.elite.debian.DebianConnections;
import com.terminal.elite.debian.DebianEnvironment;
import com.terminal.elite.debian.DebianPackages;
import com.terminal.elite.product.PackageCatalogDialog;
import com.terminal.elite.product.SecondaryScreens;
import com.terminal.elite.product.StorageLocations;
import com.terminal.elite.debian.update.UpdateCoordinator;
import com.terminal.elite.debian.update.UpdateNotifier;
import com.terminal.elite.debian.update.UpdateFlowPolicy;
import com.terminal.elite.debian.update.UpdateInstaller;
import com.terminal.elite.debian.update.ReleaseRepository;
import java.io.IOException;

public final class DebianTestActivity extends Activity {
    private DebianTestApplication owner;
    private BlackNeonScreen screen;
    private DirectoryPicker picker;
    private AlertDialog dialog;
    private boolean visible;
    private EliteSetupPanel preparation;
    private boolean loading;
    private boolean preparationShown;
    private EliteAccountPanel accountPanel;
    private static final int INSTALL_ORIGIN_REQUEST=903;
    private boolean updateCenterOpen,waitingForInstallOrigin;
    private AlertDialog updateDialog;
    private UpdateCoordinator.State lastUpdateState;
    private final Runnable observeUpdates=new Runnable(){
        @Override public void run(){
            if(!visible||isDestroyed()||isFinishing()||screen==null)return;
            UpdateCoordinator manager=owner.updates();
            manager.observeInstall(owner);
            UpdateCoordinator.State state=manager.state();
            if(state.phase==UpdateCoordinator.Phase.INSTALLING){
                android.content.Intent nativeUi= null;
                if(manager.readyForConfirmation()&&updateUiHasFocus())nativeUi=com.terminal.elite.debian.update.UpdateInstaller.takeConfirmation();
                if(nativeUi!=null)try{startActivity(nativeUi);}catch(android.content.ActivityNotFoundException|SecurityException e){
                    boolean cancelled=manager.cancelInstall();
                    message("Atualização",cancelled?"Não foi possível abrir a confirmação do Android. Instalação cancelada; tente novamente."
                        :"Não foi possível abrir a confirmação do Android. Cancele a instalação na central antes de tentar novamente.");
                }
            }else if(!owner.updateFrozen()&&screen!=null&&owner.sessions().entries().isEmpty()&&lastUpdateState!=null
                &&lastUpdateState.phase==UpdateCoordinator.Phase.INSTALLING){
                try{owner.initialize();owner.foreground();}catch(IOException e){message("Recuperação",e.getMessage());}
            }
            boolean offer=(state.phase==UpdateCoordinator.Phase.AVAILABLE||state.phase==UpdateCoordinator.Phase.VERIFIED)&&state.manifest!=null&&!manager.installRequested();
            if(state!=lastUpdateState){
                UpdateCoordinator.Phase previous=lastUpdateState==null?null:lastUpdateState.phase;
                lastUpdateState=state;
                screen.updateAvailable(offer&&!manager.postponed(state.manifest.versionCode)?state.manifest.versionName:null);
                if(offer)UpdateNotifier.post(DebianTestActivity.this,DebianTestActivity.class,state);
                if(updateCenterOpen&&dialog==updateDialog&&dialog!=null&&dialog.isShowing()&&state.phase!=previous)updatesCenter();
            }
            if(offer&&!updateCenterOpen&&(dialog==null||!dialog.isShowing())&&manager.offerOnOpen(state)&&manager.offered(state.manifest.versionCode)){
                screen.updateAvailable(state.manifest.versionName);
                UpdateNotifier.post(DebianTestActivity.this,DebianTestActivity.class,state);
                updatesCenter();
            }
            if(updateCenterOpen&&dialog==updateDialog&&dialog!=null&&dialog.isShowing()&&state.phase==UpdateCoordinator.Phase.DOWNLOADING&&downloadProgress!=null){
                downloadProgress.setProgress((int)(100L*state.received/Math.max(1,state.total)));
                downloadText.setText("Recebidos "+state.received+" de "+state.total+" bytes");
            }
            if(manager.readyToAdvance()&&updateUiHasFocus())advanceInstall(manager);
            if(updateCenterOpen||com.terminal.elite.debian.update.ReleaseManifest.PACKAGE.equals(getPackageName()))setupHandler.postDelayed(this,1000);
        }
    };
    private android.widget.ProgressBar downloadProgress;
    private TextView downloadText;
    private void startUpdateObservation(){
        if(owner.instrumentationMode())return;
        setupHandler.removeCallbacks(observeUpdates);
        owner.updates().checkOnOpen();
        setupHandler.post(observeUpdates);
    }
    private final Runnable observeAccount=new Runnable(){
        @Override public void run(){
            if(isDestroyed()||accountPanel==null)return;
            DebianTestApplication.AccountWork work=owner.accountWork();
            if(work==null)return;
            if(work.failed){accountPanel.failure(work.text);owner.clearAccountWork();return;}
            if(work.success){accountPanel.success(work.text);return;}
            if(!accountPanel.working())accountPanel.showWorking();
            accountPanel.update(work.done,work.text);
            setupHandler.postDelayed(this,150);
        }
    };
    private final android.os.Handler setupHandler=new android.os.Handler(android.os.Looper.getMainLooper());
    private final Runnable observePreparation=new Runnable(){
        @Override public void run(){
            if(!loading||isDestroyed()||isFinishing())return;
            DebianTestApplication.SetupState state=owner.setupState();
            if(state!=null){
                if(preparation!=null)preparation.update(state.done,state.detail);
                if(state.failed){
                    loading=false;
                    if(preparation!=null)preparation.failure(state.detail);
                    else show(EliteDialogs.builder(DebianTestActivity.this).setTitle("Ambiente indisponível")
                        .setMessage("Dados existentes preservados. "+state.detail)
                        .setPositiveButton("Tentar novamente",(d,w)->beginPreparation()).setNegativeButton("Fechar",(d,w)->finish()).create());
                    return;
                }
                if(state.success){loading=false;attach();return;}
            }
            setupHandler.postDelayed(this,150);
        }
    };
    @Override protected void onCreate(Bundle state){
        super.onCreate(state);owner=(DebianTestApplication)getApplication();
        waitingForInstallOrigin=state!=null&&state.getBoolean("waiting-install-origin");
        beginPreparation(false,false);
    }
    private void beginPreparation(){beginPreparation(false,true);}
    private void beginPreparation(boolean migrationConsent,boolean retry){
        if(loading)return;loading=true;
        DebianTestApplication.SetupState previous=owner.setupState();
        boolean running=previous!=null&&previous.running();
        if(DebianEnvironment.needsPreparation(this)){
            preparationShown=true;
            BlackNeonScreen frame=buildScreen();
            preparation=new EliteSetupPanel(this,this::beginPreparation);
            frame.showPreparation(preparation);setContentView(frame);
            if(Build.VERSION.SDK_INT>=30)modernInsets(frame);
        }else{
            preparation=null;
            TextView blank=new TextView(this);blank.setBackgroundColor(Color.BLACK);setContentView(blank);
        }
        if(!running&&DebianEnvironment.needsLegacyConsent(this)&&!migrationConsent&&(previous==null||retry)){
            loading=false;
            if(preparation!=null)preparation.failure("A preparação requer sua autorização para preservar o ambiente anterior.");
            show(EliteDialogs.builder(this).setTitle("Preservar ambiente anterior")
                .setMessage("Foram encontrados arquivos da instalação anterior. Encerre as sessões e operações antigas antes de continuar. Será criado e verificado um backup privado. Os arquivos originais, chaves e configurações serão mantidos, sem executar scripts ou importar pacotes antigos. A restauração e migração de projetos serão tratadas separadamente.")
                .setNegativeButton("Fechar",(d,w)->finish())
                .setPositiveButton("Autorizar backup",(d,w)->beginPreparation(true,true)).create());
            return;
        }
        owner.startPreparation(migrationConsent,retry);
        setupHandler.removeCallbacks(observePreparation);setupHandler.post(observePreparation);
    }
    public boolean preparationShown(){return preparationShown;}
    private void attach(){
        boolean resumeUpdates;
        try{
            if(owner.accountWork()!=null||owner.needsAccountWizard()){showAccountWizard();return;}
            resumeUpdates=owner.sessions().entries().isEmpty()&&
                ((getIntent()!=null&&UpdateNotifier.OPEN.equals(getIntent().getAction()))||
                    owner.updates().state().phase==UpdateCoordinator.Phase.VERIFIED);
            if(!resumeUpdates)owner.initialize();
        }
        catch(IOException|RuntimeException e){
            AlertDialog.Builder error=EliteDialogs.builder(this).setTitle("Não foi possível iniciar")
                .setMessage("O ambiente foi preservado. "+e.getMessage())
                .setPositiveButton("Tentar novamente",(d,w)->beginPreparation()).setNegativeButton("Fechar",(d,w)->finish());
            try{if(owner.account().canRepairHome())error.setNeutralButton("Recriar Home",(d,w)->show(EliteDialogs.builder(this).setTitle("Recriar diretório pessoal?")
                .setMessage("O Home atual não existe. Será criado um diretório vazio para a mesma conta. Esta ação não restaura arquivos removidos.")
                .setNegativeButton("Cancelar",null).setPositiveButton("Recriar",(dd,ww)->new Thread(()->{
                    try{owner.account().repairMissingHome();runOnUiThread(()->{if(!isDestroyed())beginPreparation();});}
                    catch(IOException|RuntimeException ex){runOnUiThread(()->{if(!isDestroyed())message("Recuperação",ex.getMessage());});}
                },"elite-home-repair").start()).create()));}catch(IOException|RuntimeException ignored){/* Refuse repair of ambiguous account metadata. */}
            show(error.create());return;
        }
        preparation=null;accountPanel=null;screen=buildScreen();
        getWindow().clearFlags(android.view.WindowManager.LayoutParams.FLAG_SECURE);
        setContentView(screen);
        if(Build.VERSION.SDK_INT>=30)modernInsets(screen);
        if(visible){screen.start();owner.foreground();}
        if(!owner.instrumentationMode())requestNotificationPermission();
        handleNotificationIntent(getIntent());
        if(resumeUpdates&&!updateCenterOpen)updatesCenter();
        if(!resumeUpdates)owner.startRemoteIfSelected();
        if(visible)startUpdateObservation();
        if(!owner.instrumentationMode())try{
            String news=com.terminal.elite.debian.update.UpdateInstaller.whatsNew(this);
            if(news!=null)message("O que há de novo",news);
        }catch(IOException ignored){}
    }
    private void showAccountWizard()throws IOException{
        if(screen!=null)screen.stop();screen=null;preparation=null;
        getWindow().addFlags(android.view.WindowManager.LayoutParams.FLAG_SECURE);
        BlackNeonScreen frame=buildScreen();
        accountPanel=new EliteAccountPanel(this,new EliteAccountPanel.Host(){
            public void confirm(String name,char[] secret,boolean admin,boolean passwordless,boolean standard,boolean home,DebianRemote.Options options){
                owner.applyAccount(name,secret,admin,passwordless,standard,home,options);
                setupHandler.removeCallbacks(observeAccount);setupHandler.post(observeAccount);
            }
            public void cancel(){owner.clearAccountWork();if(owner.sessions().entries().isEmpty())finish();else attach();}
            public void conclude(){owner.clearAccountWork();attach();}
        },owner.account().current(),owner.account().pendingName(),owner.remote().options());
        frame.showSetup(accountPanel,"Configuração inicial");setContentView(frame);
        if(Build.VERSION.SDK_INT>=30)modernInsets(frame);
        if(owner.accountWork()!=null){accountPanel.showWorking();setupHandler.removeCallbacks(observeAccount);setupHandler.post(observeAccount);}
    }
    private void accountSettings(){
        show(EliteDialogs.builder(this).setTitle("Configurações")
            .setAdapter(EliteDialogs.navigationRows(this,new String[]{"Configurações do terminal","Conta e inicialização","Rede e serviços","Armazenamento e permissões","Ajuda e informações","Preferências de atualização"},"ic_elite_terminal","ic_elite_account","ic_elite_network","ic_elite_storage","ic_elite_info","ic_elite_update"),(d,i)->{
                if(i==0)show(SecondaryScreens.settings(this,screen));
                else if(i==1)identitySettings();
                else if(i==2)networkSettings();
                else if(i==3)storageAccess();
                else if(i==4)supportSettings();
                else updatePreferences();
            }).setNegativeButton("Fechar",null).create());
    }
    private void identitySettings(){
        show(EliteDialogs.builder(this).setTitle("Conta e inicialização")
            .setAdapter(EliteDialogs.navigationRows(this,new String[]{"Usuário, senha e privilégios","Preferências de inicialização"},"ic_elite_account","ic_settings"),(d,i)->{
                try{if(i==0)showAccountWizard();else startupSettings();}
                catch(IOException|RuntimeException e){message("Conta e inicialização",e.getMessage());}
            }).setNegativeButton("Voltar",(d,w)->accountSettings()).create());
    }
    private void networkSettings(){
        show(EliteDialogs.builder(this).setTitle("Rede e serviços")
            .setAdapter(EliteDialogs.navigationRows(this,new String[]{"Serviços SSH/SFTP","Notificações e energia"},"ic_elite_network","ic_elite_notification"),(d,i)->{
                if(i==1){notificationSettings();return;}
                try{remoteSettings();}catch(IOException|RuntimeException e){message("Rede e serviços",e.getMessage());}
            }).setNegativeButton("Voltar",(d,w)->accountSettings()).create());
    }
    private void notificationSettings(){
        android.app.NotificationManager manager=getSystemService(android.app.NotificationManager.class);
        android.app.NotificationChannel channel=manager.getNotificationChannel("elite_sessions");
        boolean allowed=manager.areNotificationsEnabled()&&(channel==null||channel.getImportance()!=android.app.NotificationManager.IMPORTANCE_NONE);
        show(EliteDialogs.builder(this).setTitle("Notificações e energia")
            .setMessage((allowed?"Notificação de sessões permitida.":"Notificação de sessões bloqueada pelo Android. O terminal continua utilizável, mas as ações da notificação podem não aparecer.")
                +"\n\nManter dispositivo ativo impede a suspensão da CPU por até 30 minutos por acionamento. Não mantém a tela ligada, não desativa Doze e pode aumentar o consumo de bateria. Libere a CPU pela notificação quando não precisar.")
            .setNegativeButton("Voltar",(d,w)->networkSettings())
            .setPositiveButton("Configurações do Android",(d,w)->{
                try{startActivity(new android.content.Intent(android.provider.Settings.ACTION_APP_NOTIFICATION_SETTINGS)
                    .putExtra(android.provider.Settings.EXTRA_APP_PACKAGE,getPackageName()));}
                catch(android.content.ActivityNotFoundException e){message("Notificações","Abra as configurações de aplicativos do Android.");}
            }).create());
    }
    private void supportSettings(){
        show(EliteDialogs.builder(this).setTitle("Ajuda e informações")
            .setAdapter(EliteDialogs.navigationRows(this,new String[]{"Ajuda e documentação","Sobre o Terminal Elite"},"ic_elite_help","ic_elite_info"),(d,i)->route(i==0?BlackNeonScreen.Action.HELP:BlackNeonScreen.Action.ABOUT))
            .setNegativeButton("Voltar",(d,w)->accountSettings()).create());
    }
    private void startupSettings()throws IOException{
        DebianAccount.Profile p=owner.account().current();if(p==null)throw new IOException("Conta ainda não configurada");
        boolean[] choices={p.defaultUser,p.home};
        show(EliteDialogs.builder(this).setTitle("Inicialização")
            .setMultiChoiceItems(new String[]{"Iniciar sempre com meu usuário","Iniciar no diretório pessoal"},choices,(d,i,v)->choices[i]=v)
            .setNegativeButton("Cancelar",null).setPositiveButton("Salvar",(d,w)->{
                try{owner.account().preferences(choices[0],choices[1]);message("Inicialização","Preferências salvas para as próximas sessões. Sessões atuais preservadas.");}
                catch(IOException e){message("Inicialização",e.getMessage());}
            }).create());
    }
    private void connectionCenter(){
        show(EliteDialogs.builder(this).setTitle("Conexões SSH/SFTP")
            .setAdapter(EliteDialogs.navigationRows(this,new String[]{"Nova conexão SSH/SFTP","Conexões favoritas"},"ic_elite_add","ic_elite_shield"),(d,i)->{
                if(i==0)connectionEditor(null);else connectionFavorites();
            }).setNegativeButton("Fechar",null).create());
    }
    private void connectionFavorites(){
        try{
            java.util.List<DebianConnections.Favorite> items=owner.connections().list();
            if(items.isEmpty()){message("Conexões favoritas","Nenhuma conexão salva. Use Nova conexão SSH/SFTP.");return;}
            String[] names=new String[items.size()];
            for(int i=0;i<names.length;i++){DebianConnections.Favorite f=items.get(i);names[i]=f.label+"\n"+f.protocol()+" • "+f.endpoint();}
            show(EliteDialogs.builder(this).setTitle("Conexões favoritas").setAdapter(EliteDialogs.navigationRows(this,names,"ic_elite_shield"),(d,i)->favoriteActions(items.get(i)))
                .setNegativeButton("Voltar",(d,w)->connectionCenter()).create());
        }catch(IOException e){message("Conexões favoritas",e.getMessage());}
    }
    private void favoriteActions(DebianConnections.Favorite f){
        show(EliteDialogs.builder(this).setTitle(f.label).setAdapter(EliteDialogs.navigationRows(this,new String[]{"Conectar","Editar","Remover favorito"},"ic_elite_network","ic_elite_rename","ic_elite_warning"),(d,i)->{
            if(i==0)confirmConnection(f);else if(i==1)connectionEditor(f);else
                show(EliteDialogs.builder(this).setTitle("Remover favorito?").setMessage("Remover somente "+f.label+"? As chaves e a confiança SSH do Debian serão preservadas.")
                    .setNegativeButton("Cancelar",null).setPositiveButton("Remover",(x,w)->{
                        try{owner.connections().remove(f.id);connectionFavorites();}catch(IOException e){message("Conexões",e.getMessage());}
                    }).create());
        }).setNegativeButton("Voltar",(d,w)->connectionFavorites()).create());
    }
    private android.widget.EditText connectionField(android.widget.LinearLayout content,String label,String value,int type){
        android.widget.TextView caption=new android.widget.TextView(this);caption.setText(label);caption.setTextColor(EliteDialogs.SECONDARY);
        caption.setPadding(0,EliteDialogs.dp(this,8),0,EliteDialogs.dp(this,4));content.addView(caption);
        android.widget.EditText field=new android.widget.EditText(this);field.setSingleLine(true);field.setInputType(type);EliteDialogs.field(field);
        field.setId(android.view.View.generateViewId());caption.setLabelFor(field.getId());field.setText(value);content.addView(field);return field;
    }
    @SuppressWarnings("deprecation") // Floating native dialog compatibility, including API 29.
    private void connectionEditor(DebianConnections.Favorite previous){
        android.widget.LinearLayout content=new android.widget.LinearLayout(this);content.setOrientation(android.widget.LinearLayout.VERTICAL);
        int inset=EliteDialogs.dp(this,16);content.setPadding(inset,0,inset,inset);
        int text=android.text.InputType.TYPE_CLASS_TEXT|android.text.InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS;
        android.widget.EditText label=connectionField(content,"Nome",previous==null?"":previous.label,text);
        android.widget.EditText host=connectionField(content,"Servidor (DNS ou IPv4)",previous==null?"":previous.host,text);
        android.widget.EditText port=connectionField(content,"Porta",previous==null?"22":Integer.toString(previous.port),android.text.InputType.TYPE_CLASS_NUMBER);
        android.widget.EditText user=connectionField(content,"Usuário remoto",previous==null?"":previous.user,text);
        android.widget.CheckBox sftp=remoteCheck(content,"Usar SFTP (desmarque para SSH)",previous!=null&&previous.sftp);
        android.widget.EditText key=connectionField(content,"Nome da chave em ~/.ssh (opcional)",previous==null?"":previous.key,text);
        android.widget.CheckBox save=remoteCheck(content,"Salvar como favorito",previous!=null);
        android.widget.TextView note=new android.widget.TextView(this);note.setTextColor(EliteDialogs.SECONDARY);
        note.setText("Senhas e passphrases são digitadas somente na sessão OpenSSH. Nenhuma senha é salva. Chaves privadas permanecem no Debian. Proteja-as com uma passphrase e permissões 600.");
        note.setAccessibilityLiveRegion(android.view.View.ACCESSIBILITY_LIVE_REGION_POLITE);content.addView(note);
        android.widget.ScrollView scroll=new android.widget.ScrollView(this);scroll.addView(content);
        AlertDialog editor=EliteDialogs.builder(this).setTitle(previous==null?"Nova conexão":"Editar conexão")
            .setView(scroll).setNegativeButton("Cancelar",null).setPositiveButton("Continuar",null).create();
        // Keep the native button bar outside the scrollable form and resize
        // the floating editor when the IME occupies the lower screen.
        editor.getWindow().setSoftInputMode(android.view.WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE
            |android.view.WindowManager.LayoutParams.SOFT_INPUT_STATE_ALWAYS_HIDDEN);
        show(editor);
        editor.getWindow().clearFlags(android.view.WindowManager.LayoutParams.FLAG_ALT_FOCUSABLE_IM);
        editor.getWindow().setSoftInputMode(android.view.WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE
            |android.view.WindowManager.LayoutParams.SOFT_INPUT_STATE_ALWAYS_HIDDEN);
        editor.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener(v->{
            try{
                DebianConnections.Favorite f=new DebianConnections.Favorite(previous==null?null:previous.id,label.getText().toString(),host.getText().toString(),Integer.parseInt(port.getText().toString()),user.getText().toString(),sftp.isChecked(),key.getText().toString());
                if(save.isChecked())owner.connections().save(f);
                editor.dismiss();confirmConnection(f);
            }catch(IOException|IllegalArgumentException e){note.setText("Dados inválidos: "+e.getMessage());}
        });
    }
    private void confirmConnection(DebianConnections.Favorite f){
        show(EliteDialogs.builder(this).setTitle("Conectar por "+f.protocol()+"?")
            .setMessage(f.endpoint()+"\n\nSerá aberta uma sessão independente. Confira a impressão digital da chave do servidor por um canal confiável antes de aceitar uma chave nova. Uma chave alterada será recusada. Não digite credenciais se a identidade não for confirmada.")
            .setNegativeButton("Cancelar",null).setPositiveButton("Abrir no terminal",(d,w)->owner.remoteOperation(()->{
                try{owner.connect(f);runOnUiThread(()->{if(!isDestroyed()){screen.closeDrawer();owner.foreground();}});}
                catch(IOException|RuntimeException e){runOnUiThread(()->{if(!isDestroyed())message("Conexão "+f.protocol(),e.getMessage());});}
            })).create());
    }
    private void remoteSettings()throws IOException{
        DebianRemote r=owner.remote();DebianAccount.Profile p=owner.account().current();
        if(p==null)throw new IOException("Conta ainda não configurada");
        String status=r.options().enabled?(r.running()?"Servidor em execução":"Servidor parado"):"Servidor desativado";
        show(EliteDialogs.builder(this).setTitle("SSH/SFTP — "+status)
            .setAdapter(EliteDialogs.navigationRows(this,new String[]{"Configurar acesso remoto","Informações de conexão","Iniciar servidor","Interromper servidor","Reiniciar servidor"},"ic_settings","ic_elite_info","ic_elite_network","ic_elite_close","ic_elite_update"),(d,i)->{
                if(i==0){remoteOptions(p,r);return;}
                owner.remoteOperation(()->{
                    try{
                        if(i==2)r.start(p);else if(i==3)r.stop();else if(i==4){r.stop();r.start(p);}
                        String detail=r.info(p);runOnUiThread(()->{if(!isDestroyed())connectionInfo(detail);});
                    }catch(IOException|RuntimeException e){runOnUiThread(()->{if(!isDestroyed())message("SSH/SFTP",e.getMessage());});}
                });
            }).setNegativeButton("Fechar",null).create());
    }
    private void connectionInfo(String detail){
        String ip="";
        for(String line:detail.split("\\n"))if(line.startsWith("IP: "))ip=line.substring(4).trim();
        final String address=ip;
        AlertDialog.Builder builder=EliteDialogs.builder(this).setTitle("SSH/SFTP").setMessage(detail).setPositiveButton("Fechar",null);
        if(address.matches("[0-9]{1,3}(\\.[0-9]{1,3}){3}"))builder.setNeutralButton("Copiar IP",null);
        AlertDialog d=builder.create();show(d);
        if(d.getButton(AlertDialog.BUTTON_NEUTRAL)!=null)d.getButton(AlertDialog.BUTTON_NEUTRAL).setOnClickListener(v->{
            android.content.ClipboardManager clipboard=getSystemService(android.content.ClipboardManager.class);
            try{
                if(clipboard==null)throw new IllegalStateException("Área de transferência indisponível");
                clipboard.setPrimaryClip(android.content.ClipData.newPlainText("IP Terminal Elite",address));
                if(Build.VERSION.SDK_INT<33)android.widget.Toast.makeText(this,"IP copiado",android.widget.Toast.LENGTH_SHORT).show();
                d.getButton(AlertDialog.BUTTON_NEUTRAL).setText("IP copiado");
            }catch(SecurityException|IllegalStateException ex){android.widget.Toast.makeText(this,"Não foi possível copiar o IP",android.widget.Toast.LENGTH_SHORT).show();}
        });
    }
    private void remoteOptions(DebianAccount.Profile p,DebianRemote r){
        DebianRemote.Options old=r.options();
        android.widget.LinearLayout content=new android.widget.LinearLayout(this);content.setOrientation(android.widget.LinearLayout.VERTICAL);
        int inset=Math.round(16*getResources().getDisplayMetrics().density);content.setPadding(inset,0,inset,0);
        android.widget.CheckBox enabled=remoteCheck(content,"Habilitar OpenSSH",old.enabled);
        android.widget.EditText port=new android.widget.EditText(this);port.setInputType(android.text.InputType.TYPE_CLASS_NUMBER);port.setHint("Porta");EliteDialogs.field(port);port.setText(Integer.toString(old.port));content.addView(port);
        android.widget.CheckBox keyOnly=remoteCheck(content,"Autenticação por chave pública (desmarque para senha)",old.keyOnly);
        android.widget.EditText keys=new android.widget.EditText(this);keys.setHint("Chaves públicas autorizadas (uma por linha)");keys.setInputType(android.text.InputType.TYPE_CLASS_TEXT|android.text.InputType.TYPE_TEXT_FLAG_MULTI_LINE|android.text.InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS);keys.setMinLines(2);keys.setMaxLines(5);EliteDialogs.field(keys);keys.setText(old.publicKey);content.addView(keys);
        android.widget.CheckBox auto=remoteCheck(content,"Iniciar automaticamente",old.autostart);
        android.widget.CheckBox local=remoteCheck(content,"Restringir à rede local",old.local);
        android.widget.TextView note=new android.widget.TextView(this);note.setTextColor(EliteDialogs.SECONDARY);note.setTextSize(13);note.setPadding(0,inset/2,0,inset/2);note.setAccessibilityLiveRegion(android.view.View.ACCESSIBILITY_LIVE_REGION_POLITE);note.setText("Importe somente chaves públicas. Para revogar uma conexão, remova a chave da lista e salve. O login root permanece bloqueado.");content.addView(note);
        android.widget.ScrollView scroller=new android.widget.ScrollView(this);scroller.addView(content);
        AlertDialog editor=EliteDialogs.builder(this).setTitle("Configuração SSH/SFTP").setView(scroller).setNegativeButton("Cancelar",null).setPositiveButton("Salvar",null).create();
        show(editor);
        editor.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener(v->{
            final DebianRemote.Options next;
            try{next=new DebianRemote.Options(enabled.isChecked(),Integer.parseInt(port.getText().toString()),keyOnly.isChecked(),enabled.isChecked()&&auto.isChecked(),local.isChecked(),keys.getText().toString());DebianRemote.validate(next);}
            catch(IOException|IllegalArgumentException e){note.setText("Configuração inválida: "+e.getMessage());return;}
            editor.getButton(AlertDialog.BUTTON_POSITIVE).setEnabled(false);
            owner.remoteOperation(()->{
                try{r.configure(p,next);if(next.enabled&&next.autostart)r.start(p);
                    runOnUiThread(()->{if(!isDestroyed()){editor.dismiss();message("SSH/SFTP","Configuração salva. "+(next.enabled?"Servidor "+(r.running()?"em execução":"parado"):"Acesso desativado"));}});
                }catch(IOException|RuntimeException e){runOnUiThread(()->{if(!isDestroyed()){editor.getButton(AlertDialog.BUTTON_POSITIVE).setEnabled(true);note.setText("Falha: "+e.getMessage());}});}
            });
        });
    }
    private android.widget.CheckBox remoteCheck(android.widget.LinearLayout parent,String text,boolean checked){
        android.widget.CheckBox box=new android.widget.CheckBox(this);box.setText(text);box.setMinHeight(EliteDialogs.dp(this,48));box.setTextColor(EliteDialogs.TEXT);box.setButtonTintList(android.content.res.ColorStateList.valueOf(EliteDialogs.ACCENT));box.setChecked(checked);parent.addView(box);return box;
    }
    private BlackNeonScreen buildScreen(){
        return new BlackNeonScreen(this,new BlackNeonScreen.Host(){
            public SessionRegistry sessions(){return owner.sessions();}
            public void create(String name){try{owner.create(name,null);owner.foreground();}catch(IOException|RuntimeException e){message("Falha na sessão",e.getMessage());}}
            public String initialDirectory(SessionRegistry.Entry e){return owner.path(e);}
            public String shell(SessionRegistry.Entry e){return owner.sessionKind(e);}
            public String environment(){return "Debian";}
            public boolean connectionCenters(){return true;}
            public boolean updatesCenter(){return true;}
            public boolean closesExitedShell(SessionRegistry.Entry entry){return owner.closesExitedShell(entry);}
            public boolean mayCloseSession(SessionRegistry.Entry entry){return owner.mayCloseSession(entry);}
            public boolean keepOpenAfterLastSession(){
                UpdateCoordinator.Phase phase=owner.updates().state().phase;
                return UpdateFlowPolicy.keepOpen(phase==UpdateCoordinator.Phase.DOWNLOADING,
                    phase==UpdateCoordinator.Phase.VERIFIED,phase==UpdateCoordinator.Phase.INSTALLING);
            }
            public String finishSuccessfulChecks(){return owner.finishSuccessfulChecks();}
            public void action(BlackNeonScreen.Action a){route(a);}
        });
    }
    @SuppressWarnings("deprecation")
    private void modernInsets(android.view.View target){
        getWindow().setDecorFitsSystemWindows(false);
        getWindow().setStatusBarColor(Color.BLACK);getWindow().setNavigationBarColor(Color.BLACK);
        target.setOnApplyWindowInsetsListener((view,insets)->{
            android.graphics.Insets safe=insets.getInsets(WindowInsets.Type.systemBars()|WindowInsets.Type.displayCutout()|WindowInsets.Type.ime());
            view.setPadding(safe.left,safe.top,safe.right,safe.bottom);return insets;
        });
    }
    @Override protected void onNewIntent(android.content.Intent intent){
        super.onNewIntent(intent);setIntent(intent);
        if(screen!=null)handleNotificationIntent(intent);
    }
    private void handleNotificationIntent(android.content.Intent intent){
        if(intent!=null&&UpdateNotifier.OPEN.equals(intent.getAction())){
            intent.setAction(android.content.Intent.ACTION_MAIN);updatesCenter();return;
        }
        if(!DebianTestService.authenticEnd(intent))return;
        intent.setAction(android.content.Intent.ACTION_MAIN);intent.removeExtra("elite_notification_token");
        if(owner.sessions().activeWorkers()==0)return;
        show(EliteDialogs.builder(this).setTitle("Encerrar Terminal Elite?")
            .setMessage("Todas as sessões serão encerradas e os comandos em execução serão interrompidos. Seus arquivos serão preservados.")
            .setNegativeButton("Cancelar",null).setPositiveButton("Encerrar",(d,w)->endFromNotification()).create());
    }
    private void endFromNotification(){
        try{owner.endSessionsFromNotification();}
        catch(IOException|RuntimeException e){message("Encerrar Terminal Elite",e.getMessage()==null?"Não foi possível encerrar as sessões.":e.getMessage());return;}
        setupHandler.removeCallbacks(observeUpdates);
        // Finish the application task rather than only its current Activity.
        // Leave the Android process lifecycle to the system.
        if(isTaskRoot())finishAndRemoveTask();else finishAffinity();
    }
    private void requestNotificationPermission(){
        if(Build.VERSION.SDK_INT>=33&&checkSelfPermission(android.Manifest.permission.POST_NOTIFICATIONS)!=android.content.pm.PackageManager.PERMISSION_GRANTED
            &&!getPreferences(MODE_PRIVATE).getBoolean("notification-requested",false)){
            getPreferences(MODE_PRIVATE).edit().putBoolean("notification-requested",true).apply();
            requestPermissions(new String[]{android.Manifest.permission.POST_NOTIFICATIONS},902);
        }
    }
    public BlackNeonScreen screen(){return screen;}
    private void show(AlertDialog d){if(d!=updateDialog){updateCenterOpen=false;updateDialog=null;}if(dialog!=null)dialog.dismiss();dialog=d;d.show();EliteDialogs.decorateNavigation(d);}
    private void message(String title,String body){show(EliteDialogs.builder(this).setTitle(title).setMessage(body).setPositiveButton("OK",null).create());}
    private void route(BlackNeonScreen.Action a){
        if(owner.updateFrozen()&&a!=BlackNeonScreen.Action.UPDATES&&a!=BlackNeonScreen.Action.EXIT){
            message("Atualização","Aguarde a instalação ou cancele no Android.");return;
        }
        switch(a){
            case EXIT:finish();break;
            case FILES:
                if(picker!=null&&picker.isShowing())return;
                try{
                    java.io.File home=owner.sessionHome();
                    java.util.List<StorageLocations.Location> roots=StorageLocations.available(this,home);
                    picker=new DirectoryPicker(this,roots,path->{
                        owner.create(null,path);owner.foreground();return true;
                    });picker.show();
                }catch(IOException|RuntimeException e){message("Arquivos",e.getMessage());}break;
            case CONNECTIONS:connectionCenter();break;
            case SETTINGS:accountSettings();break;
            case UPDATES:updatesCenter();break;
            case NEWS:showNews();break;
            case PACKAGES:
                try{
                    DebianPackages packages=owner.packages();
                    show(PackageCatalogDialog.connected(this,packages,new PackageCatalogDialog.Operation(){
                        public void run(String action,String name)throws IOException{run(action,name,null);}
                        public void run(String action,String name,PackageCatalogDialog.Detail approved)throws IOException{
                            owner.startPackageOperation(action,name,approved);
                            runOnUiThread(()->{if(!isDestroyed()){screen.closeDrawer();owner.foreground();}});
                        }
                    },packages.canManage(),owner.packageStatus(),new PackageCatalogDialog.BackgroundChange(){
                        public void start(PackageCatalogDialog.Change change,String name,char[] password)throws IOException{owner.startBackgroundChange(change,name,password);}
                        public void start(PackageCatalogDialog.Change change,String name,char[] password,PackageCatalogDialog.Detail approved)throws IOException{
                            owner.startBackgroundChange(change,name,password,approved);
                        }
                        public PackageCatalogDialog.ChangeState state(){return owner.changeState();}
                    },owner.packagePasswordRequired()));
                }catch(IOException|RuntimeException e){message("Gerenciador de pacotes",e.getMessage());}break;
            case STORAGE:storageAccess();break;
            case HELP:show(SecondaryScreens.debianHelp(this));break;
            case ABOUT:message("Sobre o Terminal Elite","Debian 13.8 ARM64\nAmbiente Linux no Android • Black Neon\n\nVersão de avaliação técnica. APT/DPKG e conexões SSH/SFTP disponíveis; homologação definitiva pendente.");break;
            default:throw new IllegalArgumentException();
        }
    }
    private void showNews(){
        android.widget.LinearLayout content=new android.widget.LinearLayout(this);
        content.setOrientation(android.widget.LinearLayout.VERTICAL);
        int pad=EliteDialogs.dp(this,18);content.setPadding(pad,pad,pad,pad);
        TextView summary=new TextView(this);summary.setTextColor(EliteDialogs.TEXT);summary.setTextSize(14);
        summary.setText("Carregando histórico de versões…");content.addView(summary);
        android.widget.ScrollView scroll=new android.widget.ScrollView(this);scroll.addView(content);
        AlertDialog news=EliteDialogs.builder(this).setTitle("Novidades").setView(scroll)
            .setNegativeButton("Fechar",null).create();
        show(news);
        new Thread(()->{
            ReleaseRepository.Snapshot snapshot=owner.releases().history();
            String installed="";
            try{installed=getPackageManager().getPackageInfo(getPackageName(),0).versionName;}
            catch(android.content.pm.PackageManager.NameNotFoundException ignored){}
            StringBuilder text=new StringBuilder("Histórico de versões conhecidas e melhorias");
            if(snapshot.synced>0)text.append("\nÚltima sincronização: ").append(java.text.DateFormat.getDateTimeInstance().format(new java.util.Date(snapshot.synced)));
            if(snapshot.releases.isEmpty())text.append("\n\nNenhuma novidade sincronizada.");
            for(ReleaseRepository.Release release:snapshot.releases){
                text.append("\n\n").append(release.tag);
                if(release.tag.equals("v"+installed))text.append(" • Versão instalada");
                if(!release.date.isEmpty())text.append("\n").append(release.date.substring(0,10));
                if(!release.notes.isEmpty())text.append("\n\n").append(ReleaseRepository.formattedNotes(release.notes));
            }
            if(snapshot.truncated)text.append("\n\nHistórico limitado às versões disponíveis.");
            runOnUiThread(()->{if(visible&&!isDestroyed()&&!isFinishing()&&dialog==news&&news.isShowing())summary.setText(text);});
        },"elite-release-history").start();
    }
    private void updatePreferences(){
        UpdateCoordinator manager=owner.updates();
        android.widget.LinearLayout content=new android.widget.LinearLayout(this);
        content.setOrientation(android.widget.LinearLayout.VERTICAL);
        int pad=EliteDialogs.dp(this,18);content.setPadding(pad,pad,pad,pad);
        android.widget.CheckBox automatic=remoteCheck(content,"Verificar automaticamente",manager.automatic());
        android.widget.CheckBox notifications=remoteCheck(content,"Notificar novas versões",manager.notifications());
        show(EliteDialogs.builder(this).setTitle("Preferências de atualização").setView(content)
            .setNegativeButton("Cancelar",null).setPositiveButton("Salvar",(d,w)->{
                if(manager.preferences(automatic.isChecked(),notifications.isChecked())){
                    if(!notifications.isChecked())UpdateNotifier.clear(this);
                    com.terminal.elite.debian.update.UpdateScheduler.sync(this,automatic.isChecked());
                    if(automatic.isChecked())manager.checkOnOpen();
                    android.widget.Toast.makeText(this,"Preferências salvas",android.widget.Toast.LENGTH_SHORT).show();
                }else message("Atualização","Não foi possível salvar as preferências.");
            }).create());
    }
    private void updatesCenter(){
        if(!visible||isDestroyed()||isFinishing())return;
        updateCenterOpen=true;
        UpdateCoordinator manager=owner.updates();
        UpdateCoordinator.State state=manager.state();
        android.widget.LinearLayout content=new android.widget.LinearLayout(this);
        content.setOrientation(android.widget.LinearLayout.VERTICAL);
        int pad=EliteDialogs.dp(this,18);content.setPadding(pad,pad,pad,pad);
        TextView summary=new TextView(this);summary.setTextColor(EliteDialogs.TEXT);summary.setTextSize(14);
        StringBuilder text=new StringBuilder();
        if(state.manifest!=null){
            text.append("Terminal Elite • Versão ").append(state.manifest.versionName)
                .append("\nTamanho: ").append(String.format(java.util.Locale.getDefault(),"%.1f MB",state.manifest.size/1000000.0));
        }
        if(state.phase==UpdateCoordinator.Phase.AVAILABLE){
            if(!"Nova versão compatível".equals(state.message))text.append("\n\n").append(state.message);
            if(state.release!=null)text.append("\n\n").append(ReleaseRepository.formattedNotes(state.release.notes));
            text.append("\n\nAo atualizar, as sessões serão encerradas. Salve seus trabalhos antes de continuar.");
        }else text.append("\n\n").append(state.message);
        if(state.phase==UpdateCoordinator.Phase.VERIFIED&&!manager.installRequested())
            text.append("\nToque em Atualizar agora para tentar novamente. As sessões serão encerradas.");
        summary.setText(text);content.addView(summary);
        downloadProgress=null;downloadText=null;
        if(state.phase==UpdateCoordinator.Phase.DOWNLOADING){
            downloadProgress=new android.widget.ProgressBar(this,null,android.R.attr.progressBarStyleHorizontal);
            downloadProgress.setMax(100);downloadProgress.setProgress((int)(100L*state.received/Math.max(1,state.total)));content.addView(downloadProgress);
            downloadText=new TextView(this);downloadText.setTextColor(EliteDialogs.TEXT);
            downloadText.setText("Recebidos "+state.received+" de "+state.total+" bytes");content.addView(downloadText);
        }
        android.widget.ScrollView scroll=new android.widget.ScrollView(this);scroll.addView(content);
        AlertDialog.Builder builder=EliteDialogs.builder(this).setTitle(
            state.phase==UpdateCoordinator.Phase.AVAILABLE?"Atualização disponível":"Atualização").setView(scroll);
        if(state.phase==UpdateCoordinator.Phase.AVAILABLE||state.phase==UpdateCoordinator.Phase.VERIFIED){
            builder.setNegativeButton("Lembrar mais tarde",(dialog,w)->{
                updateCenterOpen=false;manager.cancelInstallRequest();
                if(state.manifest!=null)postponeUpdate(manager,state.manifest.versionCode);
            });
            if(!manager.installRequested())builder.setPositiveButton("Atualizar agora",(dialog,w)->beginUpdate(manager));
        }else if(state.phase==UpdateCoordinator.Phase.DOWNLOADING){
            builder.setNegativeButton("Cancelar download",(dialog,w)->{manager.cancelDownload();updateCenterOpen=false;});
        }else if(state.phase==UpdateCoordinator.Phase.INSTALLING){
            builder.setNegativeButton("Cancelar instalação",(dialog,w)->{
                if(!manager.cancelInstall())updatesCenter();
            });
        }else{
            builder.setNegativeButton("Fechar",(dialog,w)->updateCenterOpen=false);
            builder.setPositiveButton("Verificar agora",(dialog,w)->{manager.check(true);updatesCenter();});
        }
        AlertDialog next=builder.create();
        next.setOnCancelListener(dialog->{
            updateCenterOpen=false;
            if(state.phase==UpdateCoordinator.Phase.AVAILABLE||state.phase==UpdateCoordinator.Phase.VERIFIED){
                manager.cancelInstallRequest();
                if(state.manifest!=null)postponeUpdate(manager,state.manifest.versionCode);
            }else if(state.phase==UpdateCoordinator.Phase.DOWNLOADING)manager.cancelDownload();
        });
        if(state.phase==UpdateCoordinator.Phase.DOWNLOADING||state.phase==UpdateCoordinator.Phase.INSTALLING||manager.installRequested())
            next.setCanceledOnTouchOutside(false);
        if(state.phase==UpdateCoordinator.Phase.INSTALLING)next.setCancelable(false);
        updateDialog=next;show(next);
    }
    private void postponeUpdate(UpdateCoordinator manager,long version){
        if(manager.postpone(version)){
            UpdateNotifier.clear(this);
            if(screen!=null)screen.updateAvailable(null);
            android.widget.Toast.makeText(this,"Aviso adiado por 24 horas.",android.widget.Toast.LENGTH_SHORT).show();
        }else message("Atualização","Não foi possível adiar o aviso.");
    }
    private boolean updateUiHasFocus(){
        if(dialog==null||!dialog.isShowing())return hasWindowFocus();
        android.view.Window window=dialog==updateDialog?dialog.getWindow():null;
        return window!=null&&window.getDecorView().hasWindowFocus();
    }
    private void beginUpdate(UpdateCoordinator manager){
        if(!manager.requestInstall()){updatesCenter();return;}
        advanceInstall(manager);
    }
    @SuppressWarnings("deprecation")
    private void advanceInstall(UpdateCoordinator manager){
        if(waitingForInstallOrigin||!manager.readyToAdvance())return;
        UpdateCoordinator.Phase phase=manager.state().phase;
        UpdateFlowPolicy.Step step=UpdateFlowPolicy.next(phase==UpdateCoordinator.Phase.AVAILABLE,
            phase==UpdateCoordinator.Phase.VERIFIED,UpdateInstaller.available(this),UpdateInstaller.allowed(this));
        if(step==UpdateFlowPolicy.Step.UNAVAILABLE){
            manager.cancelInstallRequest("Instalação indisponível. Verifique a identidade e a versão.");updatesCenter();return;
        }
        if(step==UpdateFlowPolicy.Step.REQUEST_PERMISSION){
            waitingForInstallOrigin=true;
            try{startActivityForResult(UpdateInstaller.permissionIntent(this),INSTALL_ORIGIN_REQUEST);}
            catch(android.content.ActivityNotFoundException|SecurityException e){
                waitingForInstallOrigin=false;
                manager.cancelInstallRequest("Configuração de instalação indisponível. Tente novamente.");
                message("Atualização","Configuração de instalação indisponível.");
            }
            return;
        }
        if(step==UpdateFlowPolicy.Step.DOWNLOAD){
            if(!manager.downloadForInstall())manager.cancelInstallRequest("Não foi possível iniciar o download. Tente novamente.");
            updatesCenter();return;
        }
        if(step==UpdateFlowPolicy.Step.SUBMIT){
            if(!manager.install(owner))manager.cancelInstallRequest("Não foi possível iniciar a instalação. Tente novamente.");
            updatesCenter();
        }
    }
    @Override protected void onSaveInstanceState(Bundle outState){
        outState.putBoolean("waiting-install-origin",waitingForInstallOrigin);
        super.onSaveInstanceState(outState);
    }
    @Override @SuppressWarnings("deprecation")
    protected void onActivityResult(int requestCode,int resultCode,android.content.Intent data){
        super.onActivityResult(requestCode,resultCode,data);
        if(requestCode!=INSTALL_ORIGIN_REQUEST)return;
        waitingForInstallOrigin=false;
        if(!UpdateInstaller.allowed(this)){
            owner.updates().cancelInstallRequest("Permissão não concedida. Atualização não iniciada.");
            if(screen!=null)message("Atualização","Permissão não concedida. Toque no aviso de atualização para tentar novamente.");
        }else if(screen!=null){
            updatesCenter();
            setupHandler.removeCallbacks(observeUpdates);setupHandler.post(observeUpdates);
        }
    }
    private void storageAccess(){
        boolean granted=StorageLocations.sharedGranted(this);
        AlertDialog.Builder builder=EliteDialogs.builder(this).setTitle("Acesso ao armazenamento")
            .setMessage(granted
                ? "Acesso autorizado. Abra Arquivos (armazenamento), escolha uma pasta e pressione Abrir no terminal. Os comandos trabalham diretamente nos arquivos dessa pasta."
                : "Autorize o armazenamento compartilhado no Android para escolher uma pasta em Arquivos e abrir diretamente no terminal. Sem autorização, as pastas privadas do Terminal Elite continuam disponíveis.")
            .setNegativeButton("Fechar",null);
        if(granted&&Build.VERSION.SDK_INT>=30){
            builder.setPositiveButton("Gerenciar permissão",(d,w)->{
                try{startActivity(new android.content.Intent(android.provider.Settings.ACTION_MANAGE_APP_ALL_FILES_ACCESS_PERMISSION,
                    android.net.Uri.fromParts("package",getPackageName(),null)));}
                catch(android.content.ActivityNotFoundException|SecurityException e){message("Permissão","Configuração indisponível.");}
            });
        }else if(StorageLocations.canRequestShared(this)){
            builder.setPositiveButton("Autorizar no Android",(d,w)->{
                if(!StorageLocations.requestShared(this))message("Permissão","Não foi possível abrir as configurações.");
            });
        }
        show(builder.create());
    }
    @Override protected void onDestroy(){setupHandler.removeCallbacks(observePreparation);setupHandler.removeCallbacks(observeAccount);setupHandler.removeCallbacks(observeUpdates);if(accountPanel!=null)accountPanel.clearSecrets();super.onDestroy();}
    @Override protected void onStart(){super.onStart();visible=true;if(screen!=null){screen.start();startUpdateObservation();
        UpdateCoordinator manager=owner.updates();UpdateCoordinator.Phase phase=manager.state().phase;
        if(manager.installRequested()||phase==UpdateCoordinator.Phase.DOWNLOADING||phase==UpdateCoordinator.Phase.INSTALLING)updatesCenter();
    }}
    @Override protected void onResume(){super.onResume();if(!isFinishing()&&screen!=null){
        owner.recheckSharedAccess();owner.foreground();
        if(waitingForInstallOrigin&&UpdateInstaller.allowed(this))waitingForInstallOrigin=false;
    }}
    @Override protected void onStop(){visible=false;updateCenterOpen=false;setupHandler.removeCallbacks(observeUpdates);if(picker!=null){picker.close();picker=null;}if(dialog!=null)dialog.dismiss();if(screen!=null)screen.stop();super.onStop();}
    @SuppressWarnings("deprecation")
    @Override public void onBackPressed(){if(accountPanel!=null&&accountPanel.working())return;if(screen!=null&&screen.drawerOpen())screen.closeDrawer();else super.onBackPressed();}
}
