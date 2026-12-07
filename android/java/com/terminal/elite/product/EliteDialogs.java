package com.terminal.elite.product;

import android.app.AlertDialog;
import android.content.Context;
import android.content.res.ColorStateList;
import android.graphics.drawable.GradientDrawable;
import android.graphics.drawable.RippleDrawable;
import android.widget.EditText;
import android.widget.Button;
import android.view.View;

/** Common Terminal Elite dialog theme. Native Android permission screens
 * are system-owned and are intentionally not restyled. */
public final class EliteDialogs {
    private EliteDialogs(){}
    public static final int GRAPHITE=0xff111820, SURFACE=0xff151d28, DEEP=0xff09131d,
        TEXT=0xfff2f6fa, SECONDARY=0xffc0cfde, ACCENT=0xff58b8ff, BORDER=0xff3a4c5d,
        PRESSED=0xff26567d, WARNING=0xffffc46b;
    public static int dp(Context c,int n){return Math.round(n*c.getResources().getDisplayMetrics().density);}
    public static GradientDrawable surface(Context c,int fill,int edge,int radius){
        GradientDrawable d=new GradientDrawable();d.setColor(fill);d.setStroke(Math.max(1,dp(c,1)),edge);d.setCornerRadius(dp(c,radius));return d;
    }
    public static RippleDrawable actionSurface(Context c,int fill,int edge,int radius){
        return new RippleDrawable(ColorStateList.valueOf(PRESSED),surface(c,fill,edge,radius),null);
    }
    /** Preserve native input, IME, password and accessibility semantics. */
    public static void field(EditText e){
        Context c=e.getContext();e.setTextColor(TEXT);e.setHintTextColor(SECONDARY);
        e.setPadding(dp(c,12),dp(c,9),dp(c,12),dp(c,9));e.setMinHeight(dp(c,48));
        e.setBackground(surface(c,DEEP,e.hasFocus()?ACCENT:BORDER,8));
        e.setOnFocusChangeListener((v,on)->e.setBackground(surface(c,DEEP,on?ACCENT:BORDER,8)));
    }
    public static void action(Button b){
        Context c=b.getContext();b.setAllCaps(false);b.setMinHeight(dp(c,48));b.setMinimumHeight(dp(c,48));
        b.setTextColor(new ColorStateList(new int[][]{new int[]{-android.R.attr.state_enabled},new int[]{}},new int[]{0xff8296a8,ACCENT}));
        b.setBackground(actionSurface(c,SURFACE,BORDER,8));
    }
    public static AlertDialog.Builder builder(Context context){
        int theme=context.getResources().getIdentifier("EliteDialogTheme","style",context.getPackageName());
        if(theme==0)throw new IllegalStateException("Missing Terminal Elite dialog theme");
        return new IconBuilder(context,theme);
    }

    // Cyan already used by the environment panel; keep the dialog accent and text palette intact.
    private static final int ICON_CYAN=0xff25c7f5;
    private static android.graphics.drawable.Drawable glyph(Context c,String name,int color,int size){
        int id=c.getResources().getIdentifier(name,"drawable",c.getPackageName());
        if(id==0)return null;
        android.graphics.drawable.Drawable d=c.getDrawable(id).mutate();
        d.setTint(color);
        d.setBounds(0,0,dp(c,size),dp(c,size));
        return d;
    }
    private static String titleGlyph(String title){
        switch(title){
            case "Configurações": return "ic_settings";
            case "Configurações do terminal": case "Criar sessão com nome": return "ic_elite_terminal";
            case "Conta e inicialização": case "Inicialização": return "ic_elite_account";
            case "Rede e serviços": case "Conexões SSH/SFTP": case "SSH/SFTP":
            case "Configuração SSH/SFTP": case "Nova conexão": case "Editar conexão":
            case "Conexões favoritas": return "ic_elite_network";
            case "Armazenamento e permissões": case "Acesso ao armazenamento":
            case "Arquivos (armazenamento)": return "ic_elite_storage";
            case "Ajuda e informações": case "Sobre o Terminal Elite": return "ic_elite_info";
            case "Ajuda e documentação": return "ic_elite_help";
            case "Gerenciador de pacotes": return "ic_elite_packages";
            case "Atualizações e novidades": case "Nova versão disponível": case "Atualização disponível": case "Atualização": case "Preferências de atualização": return "ic_elite_update";
            case "Novidades": return "ic_elite_info";
            case "Notificações e energia": case "Notificações": return "ic_elite_notification";
            case "Renomear sessão": return "ic_elite_rename";
            case "Fechar sessão?": case "Encerrar Terminal Elite?": case "Remover favorito?":
            case "Recriar diretório pessoal?": case "Ambiente indisponível":
            case "Não foi possível iniciar": case "Preservar ambiente anterior": return "ic_elite_warning";
            default: return null;
        }
    }
    private static final class IconBuilder extends AlertDialog.Builder {
        IconBuilder(Context context,int theme){super(context,theme);}
        @Override public AlertDialog.Builder setTitle(CharSequence title){
            super.setTitle(title);
            String icon=title==null?null:titleGlyph(title.toString());
            if(icon!=null)super.setIcon(glyph(getContext(),icon,
                "ic_elite_warning".equals(icon)?WARNING:ICON_CYAN,24));
            return this;
        }
    }
    /** Decorative compound drawables do not replace the readable label. */
    public static void headingIcon(android.widget.TextView v,String icon){
        v.setCompoundDrawablesRelative(glyph(v.getContext(),icon,ICON_CYAN,20),null,null,null);
        v.setCompoundDrawablePadding(dp(v.getContext(),8));
    }
    /** Explicit semantic icons for navigation, preserving native list click and focus behavior. */
    public static android.widget.ListAdapter navigationRows(Context c,String[] labels,String... icons){
        if(icons.length!=1&&icons.length!=labels.length)throw new IllegalArgumentException("Icon count");
        return new NavigationAdapter(c,labels,icons);
    }
    private static final class NavigationAdapter extends android.widget.ArrayAdapter<String>{
        private final String[] icons;
        NavigationAdapter(Context c,String[] labels,String[] icons){
            super(c,android.R.layout.simple_list_item_1,labels);
            this.icons=icons.clone();
        }
        @Override public View getView(int position,View recycled,android.view.ViewGroup parent){
            android.widget.TextView v=(android.widget.TextView)super.getView(position,recycled,parent);
            Context c=getContext();
            v.setTextColor(TEXT);v.setTextSize(16);
            v.setMinHeight(dp(c,56));
            v.setSingleLine(false);v.setEllipsize(null);
            v.setGravity(android.view.Gravity.CENTER_VERTICAL);
            v.setPaddingRelative(dp(c,16),dp(c,10),dp(c,16),dp(c,10));
            String icon=icons[icons.length==1?0:position];
            v.setCompoundDrawablesRelative(glyph(c,icon,
                "ic_elite_warning".equals(icon)?WARNING:ICON_CYAN,24),null,
                glyph(c,"ic_elite_chevron",ICON_CYAN,18),null);
            v.setCompoundDrawablePadding(dp(c,12));
            return v;
        }
    }
    /** Apply only to navigation lists. Multi-choice and form controls stay native. */
    public static void decorateNavigation(AlertDialog dialog){
        android.widget.ListView list=dialog.getListView();
        if(list==null||!(list.getAdapter() instanceof NavigationAdapter))return;
        Context c=dialog.getContext();
        list.setDivider(new android.graphics.drawable.ColorDrawable(BORDER));
        list.setDividerHeight(dp(c,1));
        Button close=dialog.getButton(AlertDialog.BUTTON_NEGATIVE);
        if(close!=null&&close.getVisibility()==View.VISIBLE){
            String label=close.getText().toString();
            if("Fechar".equals(label)||"Voltar".equals(label)){
                action(close);
                close.setCompoundDrawablesRelative(glyph(c,"Fechar".equals(label)?"ic_elite_close":"ic_elite_back",ICON_CYAN,18),null,null,null);
                close.setCompoundDrawablePadding(dp(c,8));
                close.setPaddingRelative(dp(c,12),dp(c,6),dp(c,12),dp(c,6));
            }
        }
    }
}
