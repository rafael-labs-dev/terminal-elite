package com.terminal.elite.product;

import android.content.Context;
import android.content.res.ColorStateList;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.text.InputType;
import android.text.TextWatcher;
import android.text.Editable;
import android.text.method.PasswordTransformationMethod;
import android.view.Gravity;
import android.view.View;
import android.widget.*;
import com.terminal.elite.debian.DebianAccount;
import com.terminal.elite.debian.DebianRemote;
import java.util.Arrays;

/** Black Neon guided setup; no persisted form credentials. */
public final class EliteAccountPanel extends ScrollView {
    public interface Host {
        void confirm(String username,char[] secret,boolean admin,boolean passwordless,boolean defaultUser,boolean home,DebianRemote.Options options);
        void cancel();
        void conclude();
    }
    private static final int FG=0xfff2f6fa, ACCENT=0xff32d3ff, MUTED=0xffc0cfde;
    private final Host host;
    private final LinearLayout body;
    private final String fixedName;
    private String name, key="";
    private char[] secret=new char[0];
    private boolean admin=true,withoutPassword=false,defaultUser=true,home=true,remote=false,keyOnly=true,auto=false,local=true;
    private int port=8022,step;
    private TextView error,work;
    private ProgressBar progress;
    private TextView[] states;
    private EditText username,password,repeated,portField,publicKey;
    private CheckBox adminCheck,withoutCheck,defaultCheck,homeCheck,remoteCheck,keyCheck,autoCheck,localCheck;
    private boolean working;
    public EliteAccountPanel(Context c,Host h,DebianAccount.Profile p,String pending,DebianRemote.Options o){
        super(c);host=h;fixedName=p!=null?p.name:pending;name=fixedName;
        if(p!=null){admin=p.admin;withoutPassword=p.passwordless;defaultUser=p.defaultUser;home=p.home;}
        if(o!=null){remote=o.enabled;keyOnly=o.keyOnly;auto=o.autostart;local=o.local;port=o.port;key=o.publicKey;}
        setSaveEnabled(false);setFillViewport(true);
        int wallpaper=getResources().getIdentifier("elite_terminal_wallpaper","drawable",c.getPackageName());
        if(wallpaper!=0)setBackgroundResource(wallpaper);
        body=new LinearLayout(c);body.setOrientation(LinearLayout.VERTICAL);body.setPadding(dp(16),dp(16),dp(16),dp(20));addView(body,new ScrollView.LayoutParams(-1,-2));
        render();
    }
    private int dp(int n){return Math.round(n*getResources().getDisplayMetrics().density);}
    private GradientDrawable outline(boolean active){
        GradientDrawable d=new GradientDrawable(GradientDrawable.Orientation.TOP_BOTTOM,new int[]{active?0xff16475d:0xff0b1d28,0xff060e16});d.setCornerRadius(dp(8));d.setStroke(dp(1),active?ACCENT:0xff287994);return d;
    }
    private TextView label(String s,int size,int color){TextView t=new TextView(getContext());t.setText(s);t.setTextSize(size);t.setTextColor(color);return t;}
    private void gap(int n){View v=new View(getContext());body.addView(v,new LinearLayout.LayoutParams(1,dp(n)));}
    private void heading(String title,String subtitle){
        TextView h=label(title,23,FG);h.setTypeface(null,Typeface.BOLD);body.addView(h);body.addView(label(subtitle,14,MUTED));gap(14);
    }
    private void note(String s){TextView v=label(s,13,MUTED);v.setPadding(dp(12),dp(10),dp(12),dp(10));v.setBackground(outline(false));body.addView(v);gap(10);}
    private void navigation(){
        LinearLayout row=new LinearLayout(getContext());row.setGravity(Gravity.CENTER);
        String[] names={"Usuário","Privilégios","SSH/SFTP","Revisão"};
        for(int i=0;i<4;i++){
            LinearLayout col=new LinearLayout(getContext());col.setOrientation(LinearLayout.VERTICAL);col.setGravity(Gravity.CENTER);
            TextView n=label(i<step?"✓":Integer.toString(i+1),16,i==step?0xff07121c:ACCENT);n.setGravity(Gravity.CENTER);GradientDrawable circle=new GradientDrawable();circle.setShape(GradientDrawable.OVAL);circle.setColor(i==step?ACCENT:0xff07121c);circle.setStroke(dp(1),ACCENT);n.setBackground(circle);
            col.addView(n,new LinearLayout.LayoutParams(dp(30),dp(30)));TextView title=label(names[i],11,FG);title.setGravity(Gravity.CENTER);col.addView(title);row.addView(col,new LinearLayout.LayoutParams(0,-2,1));
        }
        body.addView(row);gap(20);
    }
    private EditText field(String title,String value,int type){
        TextView caption=label(title,13,MUTED);body.addView(caption);gap(5);EditText e=new EditText(getContext());e.setInputType(type);e.setSingleLine(true);e.setTextColor(FG);e.setSaveEnabled(false);e.setImeOptions(android.view.inputmethod.EditorInfo.IME_FLAG_NO_PERSONALIZED_LEARNING|android.view.inputmethod.EditorInfo.IME_FLAG_NO_EXTRACT_UI);e.setBackground(outline(false));e.setPadding(dp(10),dp(8),dp(10),dp(8));e.setText(value);e.setMinHeight(dp(48));e.setId(View.generateViewId());caption.setLabelFor(e.getId());e.setOnFocusChangeListener((v,on)->e.setBackground(outline(on)));body.addView(e,new LinearLayout.LayoutParams(-1,-2));gap(12);return e;
    }
    private CheckBox check(String title,boolean value){
        CheckBox c=new CheckBox(getContext());c.setSaveEnabled(false);c.setTextColor(FG);c.setTextSize(14);c.setPadding(dp(6),dp(4),dp(6),dp(4));c.setButtonTintList(new ColorStateList(new int[][]{new int[]{-android.R.attr.state_enabled},new int[]{}},new int[]{0xff8296a8,ACCENT}));c.setChecked(value);c.setMinHeight(dp(48));c.setText(title);body.addView(c);return c;
    }
    private Button button(String text,boolean primary,Runnable action){
        Button b=new Button(getContext());b.setText(text);b.setAllCaps(false);b.setTextColor(FG);b.setBackground(new android.graphics.drawable.RippleDrawable(ColorStateList.valueOf(0xff26567d),outline(primary),null));b.setMinHeight(dp(48));b.setOnClickListener(v->action.run());return b;
    }
    private void actions(String previous,Runnable back,String next,Runnable forward){
        gap(12);LinearLayout row=new LinearLayout(getContext());LinearLayout.LayoutParams a=new LinearLayout.LayoutParams(0,dp(50),1);a.rightMargin=dp(10);row.addView(button(previous,false,back),a);row.addView(button(next,true,forward),new LinearLayout.LayoutParams(0,dp(50),1));body.addView(row);
    }
    private void errors(){error=label("",13,0xffffc46b);error.setAccessibilityLiveRegion(View.ACCESSIBILITY_LIVE_REGION_POLITE);error.setVisibility(GONE);body.addView(error);}
    private void fail(String reason){error.setText(reason);error.setVisibility(VISIBLE);}
    private static char[] chars(EditText e){Editable v=e.getText();char[] a=new char[v.length()];v.getChars(0,v.length(),a,0);return a;}
    public void clearSecrets(){Arrays.fill(secret,'\0');secret=new char[0];if(password!=null)password.setText("");if(repeated!=null)repeated.setText("");}
    private void nextAccount(){
        name=username.getText().toString().trim();char[] a=chars(password),b=chars(repeated);
        try{
            if(!DebianAccount.validName(name)){fail("Nome inválido. Use letras minúsculas, números, hífen ou sublinhado.");return;}
            if(a.length<8||a.length>128||!Arrays.equals(a,b)){fail("Senha e confirmação devem coincidir, com 8 a 128 caracteres.");return;}
            for(char c:a)if(Character.isISOControl(c)||c==':'){fail("Senha contém caractere inválido.");return;}
            Arrays.fill(secret,'\0');secret=a.clone();password.setText("");repeated.setText("");step=1;render();
        }finally{Arrays.fill(a,'\0');Arrays.fill(b,'\0');}
    }
    private void capturePrivileges(){admin=adminCheck.isChecked();withoutPassword=admin&&withoutCheck.isChecked();defaultUser=defaultCheck.isChecked();home=homeCheck.isChecked();}
    private boolean captureRemote(){
        remote=remoteCheck.isChecked();keyOnly=keyCheck.isChecked();auto=remote&&autoCheck.isChecked();local=localCheck.isChecked();key=publicKey.getText().toString().trim();
        if(remote)try{port=Integer.parseInt(portField.getText().toString());}catch(NumberFormatException e){fail("Informe uma porta válida.");return false;}
        try{DebianRemote.validate(options());}catch(java.io.IOException e){fail(e.getMessage());return false;}return true;
    }
    private DebianRemote.Options options(){return new DebianRemote.Options(remote,port,keyOnly,auto,local,key);}
    private void render(){
        body.removeAllViews();scrollTo(0,0);navigation();
        switch(step){
            case 0:
                heading("Criação do usuário","Defina sua conta e senha dentro do ambiente Debian.");
                username=field("Nome de usuário",name,InputType.TYPE_CLASS_TEXT|InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS);username.setEnabled(fixedName.isEmpty());
                password=field("Senha","",InputType.TYPE_CLASS_TEXT|InputType.TYPE_TEXT_VARIATION_PASSWORD);password.setImportantForAutofill(View.IMPORTANT_FOR_AUTOFILL_NO);
                repeated=field("Confirmar senha","",InputType.TYPE_CLASS_TEXT|InputType.TYPE_TEXT_VARIATION_PASSWORD);repeated.setImportantForAutofill(View.IMPORTANT_FOR_AUTOFILL_NO);
                TextView strength=label("Força da senha: —",13,MUTED);ProgressBar meter=new ProgressBar(getContext(),null,android.R.attr.progressBarStyleHorizontal);meter.setMax(5);meter.setProgressTintList(ColorStateList.valueOf(ACCENT));body.addView(strength);body.addView(meter);
                password.addTextChangedListener(new TextWatcher(){public void beforeTextChanged(CharSequence s,int start,int count,int after){}public void onTextChanged(CharSequence s,int start,int before,int count){int n=DebianAccount.strength(s);strength.setText("Força da senha: "+(s.length()==0?"—":n>=4?"Forte":n>=2?"Moderada":"Fraca"));meter.setProgress(n);}public void afterTextChanged(Editable e){}});
                if(secret.length>0){password.setText(secret,0,secret.length);repeated.setText(secret,0,secret.length);}
                CheckBox show=check("Exibir senhas",false);show.setOnCheckedChangeListener((v,on)->{password.setTransformationMethod(on?null:PasswordTransformationMethod.getInstance());repeated.setTransformationMethod(on?null:PasswordTransformationMethod.getInstance());});
                errors();actions("Cancelar",()->{clearSecrets();host.cancel();},"Próximo",this::nextAccount);break;
            case 1:
                heading("Privilégios e inicialização","Escolha como o terminal deverá iniciar.");
                adminCheck=check("Conceder privilégios administrativos (sudo)",admin);
                withoutCheck=check("Permitir sudo sem solicitar senha",withoutPassword);withoutCheck.setEnabled(admin);
                adminCheck.setOnCheckedChangeListener((v,on)->{withoutCheck.setEnabled(on);if(!on)withoutCheck.setChecked(false);});
                defaultCheck=check("Iniciar sempre com meu usuário",defaultUser);
                homeCheck=check("Iniciar no diretório pessoal (Home)",home);
                note("Sudo sem senha reduz a proteção contra comandos acidentais. O root emulado do Debian não é root do Android e não oferece isolamento entre usuários.");
                actions("Voltar",()->{capturePrivileges();step=0;render();},"Próximo",()->{capturePrivileges();step=2;render();});break;
            case 2:
                heading("Acesso remoto (SSH/SFTP)","O servidor fica desativado até você habilitá-lo.");
                remoteCheck=check("Habilitar servidor OpenSSH",remote);
                portField=field("Porta (1024–65535)",Integer.toString(port),InputType.TYPE_CLASS_NUMBER);
                keyCheck=check("Autenticação por chave pública (desmarque para senha)",keyOnly);
                publicKey=field("Chaves públicas dos clientes (uma por linha)",key,InputType.TYPE_CLASS_TEXT|InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS|InputType.TYPE_TEXT_FLAG_MULTI_LINE);
                publicKey.setSingleLine(false);publicKey.setMinLines(2);publicKey.setMaxLines(6);publicKey.setLayoutParams(new LinearLayout.LayoutParams(-1,dp(88)));
                autoCheck=check("Iniciar o servidor automaticamente",auto);
                localCheck=check("Restringir acesso à rede local",local);
                Runnable refresh=()->{boolean on=remoteCheck.isChecked();portField.setEnabled(on);keyCheck.setEnabled(on);publicKey.setEnabled(on&&keyCheck.isChecked());autoCheck.setEnabled(on);localCheck.setEnabled(on);};
                remoteCheck.setOnCheckedChangeListener((v,on)->refresh.run());keyCheck.setOnCheckedChangeListener((v,on)->refresh.run());refresh.run();
                note("O login remoto como root permanece bloqueado. As chaves do servidor são criadas pelo OpenSSH. Conceda acesso apenas a dispositivos confiáveis.");
                errors();actions("Voltar",()->{if(captureRemote()){step=1;render();}},"Próximo",()->{if(captureRemote()){step=3;render();}});break;
            case 3:
                heading("Revisão das configurações","Confira as opções selecionadas.");
                note("Usuário: "+name+"\nPrivilégios sudo: "+(admin?"Sim":"Não")+"\nSudo sem senha: "+(withoutPassword?"Sim":"Não")+"\nUsuário padrão: "+(defaultUser?name:"root")+"\nDiretório inicial: "+(home?(defaultUser?"/home/"+name:"/root"):"/")+"\nSSH/SFTP: "+(remote?"Ativado":"Desativado")+(remote?"\nPorta: "+port+"\nAutenticação: "+(keyOnly?"Chave pública":"Senha")+"\nInício automático: "+(auto?"Sim":"Não")+"\nRede local: "+(local?"Sim":"Não")+"\nLogin root: Bloqueado":""));
                note("A senha não aparece na revisão. Os pacotes opcionais serão instalados sob demanda.");
                actions("Voltar",()->{step=2;render();},"Confirmar configuração",()->{char[] a=secret.clone();clearSecrets();showWorking();host.confirm(name,a,admin,withoutPassword,defaultUser,home,options());});break;
            default:throw new IllegalStateException();
        }
    }
    public void showWorking(){
        working=true;body.removeAllViews();heading("Aplicando configurações","Executando as operações reais do Debian.");
        work=label("Preparando…",15,FG);body.addView(work);
        progress=new ProgressBar(getContext(),null,android.R.attr.progressBarStyleHorizontal);progress.setMax(7);progress.setProgressTintList(ColorStateList.valueOf(ACCENT));body.addView(progress);
        states=new TextView[7];String[] names={"Criando usuário e Home","Configurando senha","Configurando privilégios","Validando identidade","Salvando preferências","Configurando acesso remoto","Finalizando configuração"};
        for(int i=0;i<7;i++){states[i]=label(names[i]+" — Pendente",13,MUTED);states[i].setPadding(0,dp(8),0,dp(8));body.addView(states[i]);}
    }
    public boolean working(){return working;}
    public void update(int n,String detail){
        if(!working)return;work.setText(Math.round(n*100f/7)+"% das etapas — "+detail);progress.setProgress(n);
        for(int i=0;i<7;i++){String label=states[i].getText().toString().split(" — ",2)[0];states[i].setText(label+" — "+(i<n?"Concluído":i==n?"Em andamento":"Pendente"));states[i].setTextColor(i<n?0xff39e268:i==n?ACCENT:MUTED);}
    }
    public void failure(String reason){working=false;work.setText("Falha: "+reason);work.setTextColor(0xffffc46b);gap(12);body.addView(button("Revisar e tentar novamente",true,()->{step=0;render();}));}
    public void success(String summary){working=false;body.removeAllViews();TextView mark=label("✓",60,ACCENT);mark.setGravity(Gravity.CENTER);body.addView(mark);heading("Configuração concluída!","Seu ambiente Debian está pronto.");note(summary);body.addView(button("Concluir",true,host::conclude),new LinearLayout.LayoutParams(-1,dp(50)));}
}
