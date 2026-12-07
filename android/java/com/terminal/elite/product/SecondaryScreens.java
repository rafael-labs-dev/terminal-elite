package com.terminal.elite.product;

import android.app.Activity;
import android.app.AlertDialog;
import android.graphics.Typeface;
import android.widget.Button;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.Switch;
import android.widget.TextView;
import com.terminal.elite.engine.TerminalView;
import com.terminal.elite.engine.NativeSession;

/** Local, independent UI contracts. Persistent preferences are stage 10.
 * No legacy links, key logging, permission escalation or synthetic settings. */
public final class SecondaryScreens {
    private SecondaryScreens(){}
    private static int dp(Activity a,int n){return Math.round(n*a.getResources().getDisplayMetrics().density);}
    private static TextView text(Activity a,String value,int size,int color){
        TextView v=new TextView(a);v.setText(value);v.setTextSize(size);v.setTextColor(color);return v;
    }
    private static LinearLayout column(Activity a){
        LinearLayout v=new LinearLayout(a);v.setOrientation(LinearLayout.VERTICAL);
        v.setPadding(dp(a,16),dp(a,8),dp(a,16),dp(a,12));return v;
    }
    private static void heading(Activity a,LinearLayout root,String value){
        TextView v=text(a,value,16,0xff58b8ff);v.setTypeface(null,Typeface.BOLD);
        String icon=null;
        switch(value){
            case "Aparência Black Neon": icon="ic_settings";break;
            case "Teclado e interação": case "Teclado, seleção e acessibilidade": icon="ic_elite_keyboard";break;
            case "Primeiros passos": case "Comandos básicos": icon="ic_elite_terminal";break;
            case "Pacotes Debian": icon="ic_elite_packages";break;
            case "Armazenamento": case "Ambiente privado": case "Armazenamento do dispositivo": icon="ic_elite_storage";break;
            case "Usuário e privilégios": icon="ic_elite_account";break;
            case "SSH/SFTP": icon="ic_elite_network";break;
            case "Dúvidas e solução de problemas": icon="ic_elite_help";break;
            case "Atualizações e dados": icon="ic_elite_update";break;
        }
        if(icon!=null)EliteDialogs.headingIcon(v,icon);
        v.setPadding(0,dp(a,12),0,dp(a,6));root.addView(v);
    }
    private static void paragraph(Activity a,LinearLayout root,String value){
        TextView v=text(a,value,14,0xffc0cfde);
        v.setPadding(0,0,0,dp(a,12));root.addView(v);
    }
    private static void pending(Activity a,LinearLayout root,String name,String description){
        Switch v=new Switch(a);v.setText(name);v.setTextColor(0xffc0cfde);
        v.setEnabled(false);v.setMinHeight(dp(a,48));
        root.addView(v);paragraph(a,root,description);
    }
    private static AlertDialog dialog(Activity a,String title,LinearLayout content){
        ScrollView scroll=new ScrollView(a);scroll.addView(content);
        return EliteDialogs.builder(a).setTitle(title).setView(scroll)
            .setPositiveButton("OK",null).create();
    }
    public static AlertDialog settings(Activity a){
        LinearLayout root=column(a);
        heading(a,root,"Terminal Elite");
        paragraph(a,root,"Preferências do terminal. A persistência e a migração das configurações serão integradas na etapa 10.");
        heading(a,root,"Depuração");
        paragraph(a,root,"Nível de registro e diagnósticos: integração pendente. Não registramos teclas, comandos ou credenciais.");
        pending(a,root,"Notificações de falhas","Diagnósticos e notificações ainda não configuráveis nesta versão de teste.");
        heading(a,root,"Entrada do terminal");
        pending(a,root,"Teclado virtual do Android","O teclado padrão do sistema está disponível no cabeçalho. A preferência persistente ainda não está integrada.");
        pending(a,root,"Teclado virtual somente sem teclado físico","Preferência pendente; nenhum teclado personalizado será instalado.");
        heading(a,root,"Visualização do terminal");
        paragraph(a,root,"Use dois dedos para ampliar ou reduzir a fonte. O tamanho escolhido é salvo automaticamente.");
        pending(a,root,"Ajuste das margens","A interface utiliza as margens Black Neon. O ajuste persistente será integrado posteriormente.");
        return dialog(a,"Configurações",root);
    }
    public static AlertDialog settings(Activity a,BlackNeonScreen screen){
        BlackNeonScreen.Appearance before=BlackNeonScreen.Appearance.read(a);
        LinearLayout root=column(a);
        heading(a,root,"Aparência Black Neon");
        paragraph(a,root,"Personalize a área do terminal sem modificar a identidade visual do aplicativo.");
        android.widget.SeekBar size=new android.widget.SeekBar(a);size.setMax(TerminalView.MAX_FONT_SP-TerminalView.MIN_FONT_SP);size.setProgress(Math.round(before.font)-TerminalView.MIN_FONT_SP);
        TextView sizeText=text(a,"Tamanho da fonte: "+before.font+" sp",14,EliteDialogs.TEXT);root.addView(sizeText);
        final float[] selectedSize={before.font};
        size.setContentDescription("Tamanho da fonte");
        size.setOnSeekBarChangeListener(new android.widget.SeekBar.OnSeekBarChangeListener(){
            public void onProgressChanged(android.widget.SeekBar bar,int value,boolean user){selectedSize[0]=TerminalView.MIN_FONT_SP+value;sizeText.setText("Tamanho da fonte: "+selectedSize[0]+" sp");}
            public void onStartTrackingTouch(android.widget.SeekBar bar){}
            public void onStopTrackingTouch(android.widget.SeekBar bar){}
        });root.addView(size);
        Switch systemFont=toggle(a,root,"Fonte monoespaçada do Android",before.systemFont);
        Switch block=toggle(a,root,"Cursor em bloco (desligado: contorno)",before.block);
        Switch wallpaper=toggle(a,root,"Fundo original Black Neon",before.wallpaper);
        android.widget.SeekBar margin=new android.widget.SeekBar(a);margin.setMax(16);margin.setProgress(before.margin);margin.setContentDescription("Margem horizontal");
        TextView marginText=text(a,"Margem horizontal: "+before.margin+" dp",14,EliteDialogs.TEXT);root.addView(marginText);
        margin.setOnSeekBarChangeListener(new android.widget.SeekBar.OnSeekBarChangeListener(){
            public void onProgressChanged(android.widget.SeekBar b,int n,boolean user){marginText.setText("Margem horizontal: "+n+" dp");}
            public void onStartTrackingTouch(android.widget.SeekBar b){}
            public void onStopTrackingTouch(android.widget.SeekBar b){}
        });root.addView(margin);
        android.widget.SeekBar handles=new android.widget.SeekBar(a);
        handles.setMax(TerminalView.HANDLE_MAX_DP-TerminalView.HANDLE_MIN_DP);
        handles.setProgress(before.handleSize-TerminalView.HANDLE_MIN_DP);
        handles.setContentDescription("Tamanho das alças de seleção");
        TextView handlesText=text(a,"Tamanho das alças de seleção: "+before.handleSize+" dp",14,EliteDialogs.TEXT);root.addView(handlesText);
        handles.setOnSeekBarChangeListener(new android.widget.SeekBar.OnSeekBarChangeListener(){
            public void onProgressChanged(android.widget.SeekBar b,int n,boolean user){handlesText.setText("Tamanho das alças de seleção: "+(TerminalView.HANDLE_MIN_DP+n)+" dp");}
            public void onStartTrackingTouch(android.widget.SeekBar b){}
            public void onStopTrackingTouch(android.widget.SeekBar b){}
        });root.addView(handles);
        heading(a,root,"Histórico do terminal");
        paragraph(a,root,"Scrollback Buffer: quantidade máxima de linhas por sessão. Limite de 8 MiB de células; a retenção real depende da largura. Reduzir o limite descarta as linhas mais antigas.");
        android.widget.EditText history=new android.widget.EditText(a);
        history.setSingleLine(true);history.setInputType(android.text.InputType.TYPE_CLASS_NUMBER);
        history.setTextColor(EliteDialogs.TEXT);history.setText(String.valueOf(before.scrollbackLines));
        history.setContentDescription("Linhas do histórico");
        root.addView(text(a,"Linhas do histórico (100 a 8000; padrão 4000)",14,EliteDialogs.TEXT));
        root.addView(history);
        heading(a,root,"Teclado e interação");
        paragraph(a,root,"O botão Teclado no cabeçalho permanece disponível em todos os modos.");
        android.widget.RadioGroup keyboard=new android.widget.RadioGroup(a);
        String[] labels={"Abrir teclado ao tocar no terminal","Abrir somente sem teclado físico","Abrir somente pelo botão Teclado"};
        int[] ids=new int[labels.length];
        for(int i=0;i<labels.length;i++){
            android.widget.RadioButton r=new android.widget.RadioButton(a);ids[i]=android.view.View.generateViewId();r.setId(ids[i]);r.setText(labels[i]);r.setTextColor(EliteDialogs.TEXT);r.setMinHeight(dp(a,48));keyboard.addView(r);
        }
        keyboard.check(ids[before.keyboard]);root.addView(keyboard);
        Switch keys=toggle(a,root,"Exibir teclas auxiliares",before.keys);
        Switch panel=toggle(a,root,"Exibir painel do ambiente",before.panel);
        Switch motion=toggle(a,root,"Reduzir animações do menu",before.reducedMotion);
        paragraph(a,root,"A fonte usa a escala de texto do Android. O tamanho também pode ser ajustado com dois dedos. As preferências são aplicadas sem encerrar sessões.");
        ScrollView scroll=new ScrollView(a);scroll.addView(root);
        AlertDialog d=EliteDialogs.builder(a).setTitle("Configurações do terminal").setView(scroll)
            .setNegativeButton("Cancelar",null).setNeutralButton("Restaurar padrões",null).setPositiveButton("Salvar",null).create();
        d.setOnShowListener(v->{
            d.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener(b->{
                try{
                    int mode=0;for(int i=0;i<ids.length;i++)if(keyboard.getCheckedRadioButtonId()==ids[i])mode=i;
                    BlackNeonScreen.Appearance next=new BlackNeonScreen.Appearance(selectedSize[0],margin.getProgress(),mode,block.isChecked(),keys.isChecked(),panel.isChecked(),wallpaper.isChecked(),systemFont.isChecked(),motion.isChecked(),TerminalView.HANDLE_MIN_DP+handles.getProgress(),Integer.parseInt(history.getText().toString().trim()));
                    next.save(a);screen.applyAppearance(next);d.dismiss();
                }catch(java.io.IOException|IllegalArgumentException e){android.widget.Toast.makeText(a,e.getMessage(),android.widget.Toast.LENGTH_LONG).show();}
            });
            d.getButton(AlertDialog.BUTTON_NEUTRAL).setOnClickListener(b->{
                BlackNeonScreen.Appearance def=BlackNeonScreen.Appearance.defaults();
                history.setText(String.valueOf(def.scrollbackLines));selectedSize[0]=def.font;size.setProgress((int)def.font-TerminalView.MIN_FONT_SP);sizeText.setText("Tamanho da fonte: "+def.font+" sp");
                margin.setProgress(def.margin);handles.setProgress(def.handleSize-TerminalView.HANDLE_MIN_DP);keyboard.check(ids[def.keyboard]);
                block.setChecked(def.block);keys.setChecked(def.keys);panel.setChecked(def.panel);wallpaper.setChecked(def.wallpaper);systemFont.setChecked(def.systemFont);motion.setChecked(def.reducedMotion);
            });
        });return d;
    }
    private static Switch toggle(Activity a,LinearLayout root,String label,boolean checked){
        Switch value=new Switch(a);value.setText(label);value.setTextColor(EliteDialogs.TEXT);value.setMinHeight(dp(a,48));value.setChecked(checked);root.addView(value);return value;
    }
    public static AlertDialog debianHelp(Activity a){
        LinearLayout root=column(a);
        heading(a,root,"Primeiros passos");
        paragraph(a,root,"O Terminal Elite executa Debian ARM64 no Android sem root real. Use + para abrir uma sessão Bash. No menu lateral, selecione, renomeie ou encerre sessões. Fechar a janela não encerra necessariamente os processos; o Android pode interrompê-los.");
        heading(a,root,"Comandos básicos");
        paragraph(a,root,"pwd: diretório atual\nls -la: listar arquivos\ncd PASTA: mudar de diretório\nmkdir NOME: criar pasta\nman COMANDO: manual, quando instalado\nexit: encerrar o shell");
        heading(a,root,"Pacotes Debian");
        paragraph(a,root,"APT e DPKG são o gerenciador e a base de dados reais. Atualize a lista com apt update; instale com apt install NOME. Na conta administrativa, use sudo quando necessário. Também é possível pesquisar e instalar na central de pacotes. Ferramentas opcionais, incluindo OpenSSH, são instaladas sob demanda.");
        heading(a,root,"Teclado, seleção e acessibilidade");
        paragraph(a,root,"Toque no teclado do cabeçalho para abrir o teclado Android. CTRL/ALT podem modificar a próxima tecla ou permanecer bloqueados com toque prolongado. Amplie a fonte com dois dedos ou nas configurações. Selecione texto por toque prolongado. Revise colagens multilinha antes de confirmar. A rolagem e a cópia dispõem de ações de acessibilidade; a leitura integral do conteúdo do terminal por leitor de tela ainda não é homologada.");
        heading(a,root,"Armazenamento");
        paragraph(a,root,"Arquivos abre uma nova sessão na pasta escolhida. O HOME privado e a pasta externa do aplicativo não exigem acesso amplo. O armazenamento compartilhado depende da autorização Android em Configurações > Armazenamento e permissões. Revogar a autorização pode encerrar sessões que utilizam esse acesso. A seleção não copia nem importa arquivos.");
        heading(a,root,"Usuário e privilégios");
        paragraph(a,root,"Em Configurações, altere as preferências de inicialização e os privilégios da conta Debian. Root no Debian é emulado pelo PRoot, não root Android; o PRoot não é uma barreira de isolamento forte entre usuários. Proteja suas credenciais.");
        heading(a,root,"SSH/SFTP");
        paragraph(a,root,"Em Conexões SSH/SFTP, informe servidor DNS/IPv4, porta, usuário e, se necessário, nome da chave privada em ~/.ssh. Confira a impressão digital do host por um canal confiável. Não aceite chaves divergentes. Senhas não são salvas nos favoritos. No SFTP, use ls, put, get e bye. O servidor SSH do próprio aparelho fica em Configurações > Rede e serviços > Serviços SSH/SFTP; ative apenas quando necessário, preferencialmente em rede confiável.");
        heading(a,root,"Dúvidas e solução de problemas");
        paragraph(a,root,"Sem internet? Confira a rede Android e repita a consulta APT. Sem permissão? Verifique a conta Debian ou a autorização de armazenamento correspondente. Conexão SSH recusada? Confira porta, rede, serviço e identidade do servidor. Em caso de falha, preserve os projetos e não apague os dados do aplicativo para tentar reparar.");
        heading(a,root,"Atualizações e dados");
        paragraph(a,root,"No menu Atualizações e novidades, consulte a versão instalada, o histórico e use Verificar agora. As opções Verificar automaticamente e Notificar novas versões controlam as consultas e avisos; dependem da rede, das permissões e das condições do Android. A atualização do APK exige verificação de integridade, assinatura e confirmação do instalador Android. Encerre seus trabalhos antes de instalar. Preserve o ambiente Debian e os arquivos; não desinstale para resolver problemas. A homologação completa ainda está em andamento.");
        return dialog(a,"Ajuda e documentação",root);
    }
    public static AlertDialog help(Activity a){
        LinearLayout root=column(a);
        heading(a,root,"Primeiros passos");
        paragraph(a,root,"Use + para criar uma sessão. Abra o menu lateral para selecionar, renomear ou fechar uma sessão. Fechar a janela não encerra automaticamente os processos.");
        heading(a,root,"Teclado e comandos");
        paragraph(a,root,"O botão de teclado abre ou fecha o teclado padrão do Android. As duas fileiras auxiliares enviam teclas ao terminal. Toque em CTRL ou ALT para modificar a próxima tecla; mantenha pressionado para alternar o bloqueio.");
        heading(a,root,"Seleção e colagem");
        paragraph(a,root,"Mantenha o toque sobre o texto e ajuste as alças azuis. O menu permite copiar, colar ou selecionar todo o conteúdo visível. Toque fora para dispensá-lo. Colagens com quebras de linha exigem modo protegido e confirmação.");
        heading(a,root,"Arquivos e diretórios");
        paragraph(a,root,"Arquivos permite abrir sessões na pasta privada e na pasta externa do Terminal Elite. O armazenamento compartilhado exige acesso direto concedido pelo Android. Pastas de provedores de documentos não são caminhos POSIX.");
        heading(a,root,"Pacotes e configurações");
        paragraph(a,root,"O catálogo independente ainda não está disponível. Não execute instruções de instalação da versão antiga neste ambiente. As preferências persistentes serão integradas na etapa 10.");
        heading(a,root,"Segurança dos dados");
        paragraph(a,root,"Este protótipo não substitui a instalação original. Não desinstale o aplicativo original para testar o motor independente.");
        return dialog(a,"Ajuda e documentação",root);
    }
    public static AlertDialog storage(Activity a){
        LinearLayout root=column(a);
        heading(a,root,"Ambiente privado");
        paragraph(a,root,"Disponível para o seletor de diretórios e as sessões de teste.");
        heading(a,root,"Armazenamento do dispositivo");
        paragraph(a,root,"A pasta externa exclusiva do Terminal Elite não exige permissão ampla e pode ser escolhida em Arquivos.");
        paragraph(a,root,StorageLocations.sharedGranted(a)?"Acesso direto compartilhado concedido pelo Android.":
            "Acesso compartilhado não concedido. A versão de teste não solicita permissões amplas.");
        Button request=new Button(a);request.setText("Conceder acesso");request.setAllCaps(false);
        request.setEnabled(StorageLocations.canRequestShared(a));
        request.setOnClickListener(v->{if(!StorageLocations.requestShared(a))
            android.widget.Toast.makeText(a,"Acesso indisponível nesta versão.",android.widget.Toast.LENGTH_SHORT).show();});
        root.addView(request);
        return dialog(a,"Acesso ao armazenamento",root);
    }
}
