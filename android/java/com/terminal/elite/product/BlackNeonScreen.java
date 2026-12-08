package com.terminal.elite.product;

import android.app.AlertDialog;
import android.content.Context;
import android.content.res.ColorStateList;
import android.graphics.Color;
import android.graphics.Typeface;
import android.graphics.drawable.ColorDrawable;
import android.graphics.drawable.GradientDrawable;
import android.graphics.drawable.Drawable;
import android.graphics.drawable.RippleDrawable;
import android.os.Build;
import android.text.SpannableString;
import android.text.Spanned;
import android.text.TextUtils;
import android.text.style.ForegroundColorSpan;
import android.view.Gravity;
import android.view.MotionEvent;
import android.view.ViewConfiguration;
import android.widget.PopupWindow;
import android.view.View;
import android.view.WindowInsets;
import android.view.inputmethod.InputMethodManager;
import android.widget.Button;
import android.widget.EditText;
import android.widget.FrameLayout;
import android.widget.ImageButton;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;
import com.terminal.elite.engine.SessionRegistry;
import com.terminal.elite.engine.SessionController;
import com.terminal.elite.engine.TerminalView;
import com.terminal.elite.engine.TerminalInput;
import com.terminal.elite.engine.NativeSession;

/**
 * Independent framework-widget implementation of the 1033 visual contract.
 * The Activity borrows process-local sessions. Environment/package/settings
 * actions are supplied by the owning product, never by legacy shell scripts.
 */
public final class BlackNeonScreen extends LinearLayout {
    public enum Action { FILES, PACKAGES, SETTINGS, STORAGE, HELP, ABOUT, EXIT, CONNECTIONS, UPDATES, NEWS }
    public interface Host {
        SessionRegistry sessions();
        void create(String name);
        void action(Action action);
        String initialDirectory(SessionRegistry.Entry entry);
        String shell(SessionRegistry.Entry entry);
        default String environment(){return "Android";}
        default boolean connectionCenters(){return false;}
        default boolean updatesCenter(){return false;}
        default boolean closesExitedShell(SessionRegistry.Entry entry){return false;}
        default boolean mayCloseSession(SessionRegistry.Entry entry){return true;}
        default boolean keepOpenAfterLastSession(){return false;}
        default String finishSuccessfulChecks(){return null;}
    }
    private static final int GRAPHITE=EliteDialogs.GRAPHITE, TEXT=EliteDialogs.TEXT, ACCENT=EliteDialogs.ACCENT,
        SURFACE=EliteDialogs.SURFACE, PRESSED=EliteDialogs.PRESSED, DIVIDER=EliteDialogs.BORDER;
    private final Host host;
    private final TerminalView terminal;
    private final FrameLayout area,overlay;
    private final LinearLayout main;
    private boolean preparing;
    private final LinearLayout drawer,sessionRows,welcome;
    private final TextView active,directory,shell,status,updateBanner;
    private final Button ctrl,alt,scroll;
    private final LinearLayout extraTop,extraBottom,keysDock;
    private final ScrollView extraPanel;
    private final Button expandKeys;
    private boolean keysExpanded;
    private int panelHeight;
    private static final int KEY_PANEL_ACCENT=0xff25c7f5;
    private boolean showEnvironment=true,reduceMotion=false;
    private long bound, dismissed;
    private boolean started;
    private AlertDialog sessionDialog;
    private float gestureX,gestureY;
    private boolean edgeCandidate,edgeClaimed,edgeOpening;
    private int edgePointer=-1;
    private Button heldKey;
    private Runnable heldRepeat;
    private PopupWindow keyPopup;
    private final Runnable ticker=new Runnable() {
        @Override public void run() {
            if(!started) return;
            String completion=host.finishSuccessfulChecks();
            if(completion!=null){
                notice(completion);
                if(afterCloseSession())return;
            }
            if(closeExitedShells())return;
            refresh();
            postDelayed(this,250);
        }
    };
    public BlackNeonScreen(Context context,Host host) {
        super(context);
        this.host=host;
        setOrientation(VERTICAL);setBackgroundColor(Color.BLACK);
        area=new FrameLayout(context);
        addView(area,new LayoutParams(-1,0,1));
        main=column();main.setBackgroundColor(Color.BLACK);
        area.addView(main,new FrameLayout.LayoutParams(-1,-1));
        LinearLayout header=column();header.setBackgroundColor(GRAPHITE);
        LinearLayout titleRow=row();titleRow.setPadding(dp(6),0,dp(6),0);
        header.addView(titleRow,new LayoutParams(-1,dp(60)));
        titleRow.addView(headerIcon("ic_elite_menu","Abrir menu de navegação",this::toggleDrawer),headerActionParams());
        LinearLayout words=column();words.setGravity(Gravity.CENTER_VERTICAL);
        LayoutParams wordParams=new LayoutParams(0,-2,1);wordParams.setMargins(dp(5),0,dp(5),0);titleRow.addView(words,wordParams);
        words.addView(wordmark(17),new LayoutParams(-1,-2));
        active=label("Sem sessão ativa",12,0xffc0cfde);active.setSingleLine(true);
        active.setEllipsize(TextUtils.TruncateAt.END);active.setCompoundDrawablePadding(dp(5));
        words.addView(active,new LayoutParams(-1,-2));
        ImageButton create=headerIcon("ic_elite_add","Nova sessão",()->create(null));
        create.setOnLongClickListener(v->{nameDialog(null);return true;});
        titleRow.addView(create,headerActionParams());
        titleRow.addView(headerIcon("ic_elite_github","Abrir repositório oficial no GitHub",this::openOfficialRepository),headerActionParams());
        titleRow.addView(headerIcon("ic_elite_keyboard","Teclado",this::toggleKeyboard),headerActionParams());
        header.addView(accentLine(),new LayoutParams(-1,dp(3)));
        main.addView(header,new LayoutParams(-1,-2));
        updateBanner=label("",13,ACCENT);
        updateBanner.setPadding(dp(14),dp(8),dp(14),dp(8));
        updateBanner.setBackgroundColor(SURFACE);
        updateBanner.setVisibility(GONE);
        updateBanner.setOnClickListener(v->host.action(Action.UPDATES));
        main.addView(updateBanner,new LayoutParams(-1,-2));
        welcome=row();welcome.setMinimumHeight(dp(92));
        welcome.setPadding(dp(14),dp(12),dp(12),dp(12));
        welcome.setBackgroundResource(res("drawable","elite_welcome_frame"));
        LayoutParams wp=new LayoutParams(-1,-2);wp.setMargins(dp(10),dp(9),dp(10),dp(7));main.addView(welcome,wp);
        welcome.addView(logo(),new LayoutParams(dp(57),dp(57)));
        View separator=new View(context);separator.setBackgroundColor(0xff258faf);
        LayoutParams sp=new LayoutParams(dp(1),dp(56));sp.setMargins(dp(10),0,dp(10),0);welcome.addView(separator,sp);
        LinearLayout info=column();welcome.addView(info,new LayoutParams(0,-2,1));
        info.addView(info("Ambiente: "+host.environment(),"elite_info_android"));
        directory=info("Diretório inicial: —","elite_info_folder");info.addView(directory);
        shell=info("Shell: —","elite_info_shell");info.addView(shell);
        status=info("Status: Iniciando…","elite_info_status");info.addView(status);
        LayoutParams hide=new LayoutParams(dp(36),dp(48));hide.gravity=Gravity.TOP;
        welcome.addView(icon("ic_elite_close","Ocultar painel do ambiente",()->{dismissed=bound;refresh();}),hide);
        active.setOnLongClickListener(v->{dismissed=0;refresh();return true;});
        terminal=new TerminalView(context);
        terminal.setPadding(dp(3),0,dp(3),0);
        terminal.setBackgroundResource(res("drawable","elite_terminal_wallpaper"));
        terminal.setTerminalTypeface(Typeface.createFromAsset(context.getAssets(),"fonts/DejaVuSansMono.ttf"),terminal.textSizeSp());
        terminal.setBlockCursor(true);
        terminal.setInputRejectedListener(()->notice("Entrada não aceita: sessão indisponível ou fila cheia."));
        main.addView(terminal,new LayoutParams(-1,0,1));
        overlay=new FrameLayout(context);
        overlay.setBackgroundColor(0x99000000);overlay.setOnClickListener(v->closeDrawer());
        overlay.setVisibility(GONE);area.addView(overlay,new FrameLayout.LayoutParams(-1,-1));
        ScrollView scroller=new ScrollView(context);scroller.setFillViewport(false);
        scroller.setBackgroundColor(GRAPHITE);scroller.setClickable(true);
        FrameLayout.LayoutParams dw=new FrameLayout.LayoutParams(Math.min(dp(300),getResources().getDisplayMetrics().widthPixels-dp(32)),-1,Gravity.START);
        overlay.addView(scroller,dw);
        drawer=column();drawer.setBackgroundColor(GRAPHITE);scroller.addView(drawer,new ScrollView.LayoutParams(-1,-2));
        LinearLayout heading=row();heading.setPadding(dp(16),0,dp(16),0);heading.setMinimumHeight(dp(72));
        heading.addView(logo(),new LayoutParams(dp(44),dp(44)));
        LinearLayout headingText=column();LayoutParams ht=new LayoutParams(0,-2,1);ht.leftMargin=dp(12);
        heading.addView(headingText,ht);headingText.addView(wordmark(19));headingText.addView(label("Ambiente Linux no Android",12,TEXT));
        heading.setBackground(outlined(SURFACE,DIVIDER,8));LayoutParams headingParams=new LayoutParams(-1,-2);headingParams.setMargins(dp(8),dp(8),dp(8),dp(8));drawer.addView(heading,headingParams);drawer.addView(accentLine(),new LayoutParams(-1,dp(3)));
        TextView sessions=label("Sessões",14,ACCENT);sessions.setTypeface(null,Typeface.BOLD);
        sessions.setPadding(dp(16),dp(12),dp(16),dp(4));drawer.addView(sessions);
        TextView hint=label("Toque na sessão para acessar. Use o lápis para renomear e o X para fechar.",12,TEXT);
        hint.setTextColor(0xffc0cfde);hint.setPadding(dp(16),0,dp(16),dp(10));drawer.addView(hint);
        sessionRows=column();drawer.addView(sessionRows);
        LinearLayout actions=column();actions.setPadding(dp(12),0,dp(12),dp(12));drawer.addView(actions);
        action(actions,"Nova sessão","ic_elite_add",()->{closeDrawer();create(null);});
        divider(actions);
        menu(actions,"Arquivos (armazenamento)","ic_elite_folder",Action.FILES);
        menu(actions,"Gerenciador de pacotes","ic_elite_packages",Action.PACKAGES);
        if(host.connectionCenters())menu(actions,"Conexões SSH/SFTP","ic_elite_shield",Action.CONNECTIONS);
        menu(actions,"Configurações","ic_settings",Action.SETTINGS);
        if(host.updatesCenter())menu(actions,"Novidades","ic_elite_info",Action.NEWS);
        if(!host.connectionCenters()){
            menu(actions,"Acesso ao armazenamento","ic_elite_shield",Action.STORAGE);
            menu(actions,"Ajuda e documentação","ic_elite_help",Action.HELP);
            menu(actions,"Sobre o Terminal Elite","ic_elite_info",Action.ABOUT);
        }
        divider(actions);
        menu(actions,"Fechar janela do terminal","ic_elite_exit",Action.EXIT);
        keysDock=column();
        keysDock.setPadding(dp(4),0,dp(4),dp(4));
        keysDock.setBackground(new AuxiliaryDockFrame(getResources().getDisplayMetrics().density));
        LayoutParams dockParams=new LayoutParams(-1,-2);
        dockParams.setMargins(dp(3),0,dp(3),dp(3));addView(keysDock,dockParams);
        LinearLayout handleRow=row();
        keysDock.addView(handleRow,new LayoutParams(-1,dp(30)));
        View beforeHandle=new View(context);handleRow.addView(beforeHandle,new LayoutParams(0,-1,64));
        expandKeys=new Button(context);
        expandKeys.setAllCaps(false);expandKeys.setTextSize(20);expandKeys.setTypeface(null,Typeface.BOLD);
        expandKeys.setMinWidth(0);expandKeys.setMinimumWidth(0);expandKeys.setMinHeight(0);expandKeys.setMinimumHeight(0);
        expandKeys.setPadding(0,0,0,0);expandKeys.setGravity(Gravity.CENTER);expandKeys.setSingleLine(true);
        expandKeys.setOnClickListener(v->toggleExtraPanel());
        LayoutParams handleParams=new LayoutParams(0,dp(26),20);
        handleRow.addView(expandKeys,handleParams);
        View afterHandle=new View(context);handleRow.addView(afterHandle,new LayoutParams(0,-1,16));
        updateExpandButton();
        LinearLayout top=row(),bottom=row();extraTop=top;extraBottom=bottom;
        keysDock.addView(top,new LayoutParams(-1,dp(38)));keysDock.addView(bottom,new LayoutParams(-1,dp(38)));
        key(top,"ESC",TerminalInput.Key.ESCAPE);
        Button slash=keyButton(top,"/",()->terminal.sendText("/"));
        bindPasteGesture(slash);
        scroll=keyButton(top,"↕",()->{terminal.setScrollLocked(!terminal.scrollLocked());refreshModifiers();});
        scroll.setContentDescription("Bloquear rolagem automática");
        key(top,"HOME",TerminalInput.Key.HOME);key(top,"↑",TerminalInput.Key.UP);
        key(top,"END",TerminalInput.Key.END);key(top,"PGUP",TerminalInput.Key.PAGE_UP);
        key(bottom,"TAB",TerminalInput.Key.TAB);
        ctrl=keyButton(bottom,"CTRL",()->{terminal.requestFocus();terminal.setAuxiliaryModifiers(!terminal.auxiliaryCtrl(),terminal.auxiliaryAlt());refreshModifiers();});
        alt=keyButton(bottom,"ALT",()->{terminal.requestFocus();terminal.setAuxiliaryModifiers(terminal.auxiliaryCtrl(),!terminal.auxiliaryAlt());refreshModifiers();});
        ctrl.setOnLongClickListener(v->{terminal.requestFocus();terminal.lockAuxiliary(true);refreshModifiers();return true;});
        alt.setOnLongClickListener(v->{terminal.requestFocus();terminal.lockAuxiliary(false);refreshModifiers();return true;});
        key(bottom,"←",TerminalInput.Key.LEFT);key(bottom,"↓",TerminalInput.Key.DOWN);
        key(bottom,"→",TerminalInput.Key.RIGHT);key(bottom,"PGDN",TerminalInput.Key.PAGE_DOWN);
        extraPanel=new ScrollView(context);
        extraPanel.setFillViewport(false);
        extraPanel.setVerticalScrollBarEnabled(true);
        extraPanel.setContentDescription("Painel de teclas avançadas");
        extraPanel.setVisibility(GONE);
        extraPanel.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO_HIDE_DESCENDANTS);
        keysDock.addView(extraPanel,new LayoutParams(-1,dp(114)));
        LinearLayout advanced=column();
        extraPanel.addView(advanced,new ScrollView.LayoutParams(-1,-2));
        symbolRow(advanced,"~","-","|","\\","_","$","+");
        symbolRow(advanced,"*","&",">","<",";","=","!");
        symbolRow(advanced,"(",")","[","]","{","}",":");
        symbolRow(advanced,"#","'","\"","`","?","@","%");
        advancedKeyRow(advanced,TerminalInput.Key.F1,TerminalInput.Key.F2,TerminalInput.Key.F3,TerminalInput.Key.F4,TerminalInput.Key.F5,TerminalInput.Key.F6);
        advancedKeyRow(advanced,TerminalInput.Key.F7,TerminalInput.Key.F8,TerminalInput.Key.F9,TerminalInput.Key.F10,TerminalInput.Key.F11,TerminalInput.Key.F12);
        LinearLayout edit=advancedRow(advanced);
        keyButton(edit,"DEL",()->{if(keysExpanded)terminal.sendKey(TerminalInput.Key.DELETE);});
        keyButton(edit,"INS",()->{if(keysExpanded)terminal.sendKey(TerminalInput.Key.INSERT);});
        for(String letters:new String[]{"CAL","DRZ","E"}) {
            LinearLayout controls=advancedRow(advanced);
            for(char letter:letters.toCharArray()){
                final int code=letter;
                keyButton(controls,"CTRL+"+letter,()->{if(keysExpanded)terminal.sendControl(code);});
            }
        }
        if(host.connectionCenters())applyAppearance(Appearance.read(context));
        refresh();
    }
    /** Keep the original header, wallpaper and keys; no shell controls during setup. */
    public void showPreparation(View panel){showSetup(panel,"Preparando o ambiente…");}
    public void showSetup(View panel,String title){
        preparing=true;stop();
        active.setText(title);
        active.setCompoundDrawablesRelativeWithIntrinsicBounds(0,0,0,0);
        welcome.setVisibility(GONE);terminal.setVisibility(GONE);
        disableControls(this);
        if(!"Preparando o ambiente…".equals(title)){for(int i=1;i<getChildCount();i++)getChildAt(i).setVisibility(GONE);}
        main.addView(panel,new LayoutParams(-1,0,1));
    }
    private static void disableControls(View v){
        if(v instanceof Button||v instanceof ImageButton){v.setEnabled(false);v.setClickable(false);v.setLongClickable(false);}
        if(v instanceof android.view.ViewGroup){
            android.view.ViewGroup g=(android.view.ViewGroup)v;
            for(int i=0;i<g.getChildCount();i++)disableControls(g.getChildAt(i));
        }
    }
    private int dp(float n){return Math.round(n*getResources().getDisplayMetrics().density);}
    private int res(String type,String name){
        int id=getResources().getIdentifier(name,type,getContext().getPackageName());
        if(id==0) throw new IllegalStateException("Missing visual resource: "+type+"/"+name);
        return id;
    }
    private LinearLayout column(){LinearLayout v=new LinearLayout(getContext());v.setOrientation(VERTICAL);return v;}
    private LinearLayout row(){LinearLayout v=new LinearLayout(getContext());v.setOrientation(HORIZONTAL);v.setGravity(Gravity.CENTER_VERTICAL);return v;}
    private TextView label(String text,float size,int color){
        TextView v=new TextView(getContext());v.setText(text);v.setTextSize(size);v.setTextColor(color);return v;
    }
    private TextView wordmark(float size){
        TextView v=label("",size,TEXT);SpannableString s=new SpannableString("Terminal Elite");
        s.setSpan(new ForegroundColorSpan(0xff39a9ff),9,s.length(),Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
        v.setTypeface(null,Typeface.BOLD_ITALIC);v.setText(s);v.setSingleLine(true);return v;
    }
    private ImageView logo(){ImageView v=new ImageView(getContext());v.setImageResource(res("mipmap","ic_launcher"));v.setScaleType(ImageView.ScaleType.FIT_CENTER);v.setContentDescription("Terminal Elite");return v;}
    private View accentLine(){View v=new View(getContext());v.setBackgroundResource(res("drawable","elite_accent_line"));return v;}
    private TextView info(String text,String drawable){
        TextView v=label(text,12,0xfff1f5fa);v.setSingleLine(true);v.setEllipsize(TextUtils.TruncateAt.END);
        v.setGravity(Gravity.CENTER_VERTICAL);v.setCompoundDrawablePadding(dp(8));
        v.setCompoundDrawablesRelativeWithIntrinsicBounds(res("drawable",drawable),0,0,0);return v;
    }
    private RippleDrawable ripple(int color){return new RippleDrawable(ColorStateList.valueOf(PRESSED),new ColorDrawable(color),null);}
    private RippleDrawable outlined(int fill,int border,int radius) {
        return EliteDialogs.actionSurface(getContext(),fill,border,radius);
    }
    private ImageButton icon(String image,String name,Runnable run){
        ImageButton b=new ImageButton(getContext());b.setImageResource(res("drawable",image));b.setScaleType(ImageView.ScaleType.CENTER);
        b.setBackground(ripple(Color.TRANSPARENT));b.setContentDescription(name);b.setOnClickListener(v->run.run());b.setFocusable(false);return b;
    }
    private LayoutParams headerActionParams(){
        LayoutParams p=new LayoutParams(dp(48),dp(48));p.setMargins(dp(2),0,dp(2),0);return p;
    }
    private ImageButton headerIcon(String image,String name,Runnable run){
        ImageButton b=icon(image,name,run);b.setBackground(outlined(SURFACE,DIVIDER,8));b.setFocusable(true);return b;
    }
    private void openOfficialRepository(){
        android.content.Intent intent=new android.content.Intent(android.content.Intent.ACTION_VIEW,
            android.net.Uri.parse("https://github.com/rafael-labs-dev/terminal-elite"));
        intent.addCategory(android.content.Intent.CATEGORY_BROWSABLE);
        if(!(getContext() instanceof android.app.Activity))
            intent.addFlags(android.content.Intent.FLAG_ACTIVITY_NEW_TASK);
        try{getContext().startActivity(intent);}
        catch(android.content.ActivityNotFoundException|SecurityException e){
            EliteDialogs.builder(getContext()).setTitle("Repositório oficial")
                .setMessage("Não foi possível abrir o GitHub. Acesse https://github.com/rafael-labs-dev/terminal-elite no navegador.")
                .setPositiveButton("OK",null).show();
        }
    }
    private void divider(LinearLayout parent){
        View v=new View(getContext());v.setBackgroundColor(DIVIDER);LayoutParams p=new LayoutParams(-1,dp(1));p.setMargins(0,dp(8),0,dp(8));parent.addView(v,p);
    }
    private void menu(LinearLayout parent,String name,String icon,Action value){action(parent,name,icon,()->{closeDrawer();host.action(value);});}
    private void action(LinearLayout parent,String name,String icon,Runnable run){
        Button b=new Button(getContext());b.setAllCaps(false);b.setText(name);b.setTextColor(TEXT);b.setTextSize(14);
        b.setLetterSpacing(0.03f);b.setGravity(Gravity.START|Gravity.CENTER_VERTICAL);b.setPadding(dp(12),0,dp(12),0);
        b.setBackground(outlined(SURFACE,DIVIDER,8));b.setMinHeight(dp(48));
        Drawable drawable=getContext().getDrawable(res("drawable",icon)).mutate();
        drawable.setTint(TEXT);
        b.setCompoundDrawablesRelativeWithIntrinsicBounds(drawable,null,null,null);b.setCompoundDrawablePadding(dp(12));
        b.setOnClickListener(v->run.run());LayoutParams p=new LayoutParams(-1,-2);p.topMargin=dp(5);parent.addView(b,p);
    }
    private Button keyButton(LinearLayout parent,String name,Runnable action){
        Button b=new Button(getContext());b.setAllCaps(false);b.setText(name);b.setTextSize(12);
        b.setTextColor(TEXT);b.setMinWidth(0);b.setMinimumWidth(0);b.setMinHeight(0);b.setMinimumHeight(0);
        b.setPadding(0,0,0,0);b.setGravity(Gravity.CENTER);b.setFocusable(false);
        b.setBackground(outlined(0xff111b25,0xff319ab9,7));
        b.setOnClickListener(v->{action.run();refreshModifiers();});
        LayoutParams p=new LayoutParams(0,-1,1);p.setMargins(dp(2),dp(2),dp(2),dp(2));
        parent.addView(b,p);return b;
    }
    private void key(LinearLayout parent,String label,TerminalInput.Key key){
        Button b=keyButton(parent,label,()->terminal.sendKey(key));
        switch(key){
            case UP:case DOWN:case LEFT:case RIGHT:case PAGE_UP:case PAGE_DOWN:
                bindRepeat(b,key);break;
            default:break;
        }
    }
    /** Responsive native outline; no bitmap, no layout or paint allocation per frame. */
    private static final class AuxiliaryDockFrame extends Drawable {
        private final float density;
        private final android.graphics.Paint paint=new android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG);
        private final android.graphics.Path path=new android.graphics.Path();
        private android.graphics.Shader fill;
        AuxiliaryDockFrame(float density){this.density=density;}
        @Override protected void onBoundsChange(android.graphics.Rect bounds){
            super.onBoundsChange(bounds);
            float d=density,l=bounds.left+1.5f*d,r=bounds.right-1.5f*d,t=bounds.top+2*d,
                y=bounds.top+30*d,b=bounds.bottom-1.5f*d,corner=11*d;
            float contentLeft=bounds.left+4*d,contentWidth=bounds.width()-8*d;
            float a=contentLeft+contentWidth*.64f,z=contentLeft+contentWidth*.84f;
            float shoulder=Math.min(8*d,Math.max(0,(r-z-corner)/2));
            path.reset();
            if(b<=y+corner||z<=a)return;
            path.moveTo(l+corner,y);path.lineTo(a-shoulder,y);
            path.cubicTo(a,y,a,y-5*d,a,y-12*d);
            path.quadTo(a,t,a+12*d,t);path.lineTo(z-12*d,t);
            path.quadTo(z,t,z,y-12*d);path.cubicTo(z,y-5*d,z,y,z+shoulder,y);
            path.lineTo(r-corner,y);path.quadTo(r,y,r,y+corner);
            path.lineTo(r,b-corner);path.quadTo(r,b,r-corner,b);
            path.lineTo(l+corner,b);path.quadTo(l,b,l,b-corner);
            path.lineTo(l,y+corner);path.quadTo(l,y,l+corner,y);path.close();
            fill=new android.graphics.LinearGradient(0,t,0,b,0xff112634,0xff07131f,android.graphics.Shader.TileMode.CLAMP);
        }
        @Override public void draw(android.graphics.Canvas canvas){
            if(fill==null||path.isEmpty())return;
            paint.setShader(fill);paint.setStyle(android.graphics.Paint.Style.FILL);canvas.drawPath(path,paint);
            paint.setShader(null);paint.setStyle(android.graphics.Paint.Style.STROKE);
            paint.setStrokeWidth(4*density);paint.setColor(0x2825c7f5);canvas.drawPath(path,paint);
            paint.setStrokeWidth(2.4f*density);paint.setColor(0x5534bfe6);canvas.drawPath(path,paint);
            paint.setStrokeWidth(1.2f*density);paint.setColor(0xff25c7f5);canvas.drawPath(path,paint);
        }
        @Override public void setAlpha(int alpha){paint.setAlpha(alpha);invalidateSelf();}
        @Override public void setColorFilter(android.graphics.ColorFilter filter){paint.setColorFilter(filter);invalidateSelf();}
        @SuppressWarnings("deprecation")
        @Override public int getOpacity(){return android.graphics.PixelFormat.TRANSLUCENT;}
    }
    private LinearLayout advancedRow(LinearLayout parent){
        LinearLayout r=row();parent.addView(r,new LayoutParams(-1,dp(38)));return r;
    }
    private void symbolRow(LinearLayout parent,String... symbols){
        LinearLayout r=advancedRow(parent);
        for(String symbol:symbols)keyButton(r,symbol,()->{if(keysExpanded)terminal.sendText(symbol);});
    }
    private void advancedKeyRow(LinearLayout parent,TerminalInput.Key... keys){
        LinearLayout r=advancedRow(parent);
        for(TerminalInput.Key k:keys)keyButton(r,k.name(),()->{if(keysExpanded)terminal.sendKey(k);});
    }
    private void updateExpandButton(){
        expandKeys.setText(keysExpanded?"−":"+");
        expandKeys.setContentDescription(keysExpanded?"Recolher teclas auxiliares":"Expandir teclas auxiliares");
        expandKeys.setSelected(keysExpanded);
        expandKeys.setTextColor(keysExpanded?0xfff2f6fa:KEY_PANEL_ACCENT);
        expandKeys.setBackground(outlined(keysExpanded?0xff165269:0xff0b2332,0xff319ab9,12));
        Drawable left=getContext().getDrawable(res("drawable","ic_elite_key_grip")).mutate();
        Drawable right=getContext().getDrawable(res("drawable","ic_elite_key_grip")).mutate();
        int tint=keysExpanded?0xffb7efff:KEY_PANEL_ACCENT;
        left.setTint(tint);right.setTint(tint);
        left.setBounds(0,0,dp(14),dp(12));right.setBounds(0,0,dp(14),dp(12));
        expandKeys.setPaddingRelative(dp(7),0,dp(7),0);
        expandKeys.setCompoundDrawablePadding(dp(1));
        expandKeys.setCompoundDrawablesRelative(left,null,right,null);
    }
    private void toggleExtraPanel(){
        if(preparing||!started||drawerOpen())return;
        if(!keysExpanded&&panelHeight<dp(38)){
            notice("Espaço insuficiente. Oculte o teclado ou o painel do ambiente.");return;
        }
        setKeysExpanded(!keysExpanded,true);
    }
    private void setKeysExpanded(boolean expanded,boolean animate){
        cancelHeldKey();extraPanel.animate().cancel();
        keysExpanded=expanded;updateExpandButton();
        boolean motion=animate&&!reduceMotion&&android.animation.ValueAnimator.areAnimatorsEnabled();
        extraPanel.setImportantForAccessibility(expanded?View.IMPORTANT_FOR_ACCESSIBILITY_AUTO:View.IMPORTANT_FOR_ACCESSIBILITY_NO_HIDE_DESCENDANTS);
        if(expanded){
            extraPanel.scrollTo(0,0);extraPanel.setAlpha(motion?0.25f:1f);extraPanel.setVisibility(VISIBLE);
            if(motion)extraPanel.animate().alpha(1f).setDuration(140).start();
        }else if(motion&&extraPanel.getVisibility()==VISIBLE){
            // Hidden actions are gated by keysExpanded, including during the closing fade.
            extraPanel.animate().alpha(0f).setDuration(140).withEndAction(()->{
                if(!keysExpanded){extraPanel.setVisibility(GONE);extraPanel.setAlpha(1f);}
            }).start();
        }else{extraPanel.setVisibility(GONE);extraPanel.setAlpha(1f);}
    }
    @Override protected void onMeasure(int widthSpec,int heightSpec){
        super.onMeasure(widthSpec,heightSpec);
        if(extraPanel==null||terminal.getVisibility()==GONE)return;
        // Derive the collapsed terminal budget from measured children, including
        // banner/welcome margins, font scaling, IME and current window insets.
        int available=main.getMeasuredHeight()-main.getPaddingTop()-main.getPaddingBottom();
        for(int i=0;i<main.getChildCount();i++){
            View child=main.getChildAt(i);
            if(child==terminal||child.getVisibility()==GONE)continue;
            available-=child.getMeasuredHeight();
            android.view.ViewGroup.LayoutParams lp=child.getLayoutParams();
            if(lp instanceof android.view.ViewGroup.MarginLayoutParams){
                android.view.ViewGroup.MarginLayoutParams m=(android.view.ViewGroup.MarginLayoutParams)lp;
                available-=m.topMargin+m.bottomMargin;
            }
        }
        if(extraPanel.getVisibility()!=GONE)available+=extraPanel.getMeasuredHeight();
        int minimum=Math.max(dp(80),terminal.minimumViewportHeight(4));
        panelHeight=Math.min(dp(114),Math.max(0,available-minimum));
        int desired=Math.max(dp(38),panelHeight);
        boolean visible=extraPanel.getVisibility()!=GONE;
        boolean remeasure=false;
        if(visible&&panelHeight<dp(38)){
            setKeysExpanded(false,false);remeasure=true;
        }
        if(extraPanel.getLayoutParams().height!=desired){
            extraPanel.getLayoutParams().height=desired;
            if(visible){extraPanel.forceLayout();keysDock.forceLayout();remeasure=true;}
        }
        // Only remeasure if the visible panel size/state changed. The terminal
        // receives final bounds once at layout, not on every animation frame.
        if(remeasure)super.onMeasure(widthSpec,heightSpec);
    }
    private void cancelHeldKey(){
        if(heldRepeat!=null)removeCallbacks(heldRepeat);
        if(heldKey!=null)heldKey.setPressed(false);
        heldRepeat=null;heldKey=null;
        if(keyPopup!=null){keyPopup.dismiss();keyPopup=null;}
    }
    @android.annotation.SuppressLint("ClickableViewAccessibility")
    private void bindRepeat(Button b,TerminalInput.Key key){
        b.setOnTouchListener(new OnTouchListener(){
            private int pointer=-1;
            private boolean repeated;
            @Override public boolean onTouch(View v,MotionEvent e){
                switch(e.getActionMasked()){
                    case MotionEvent.ACTION_DOWN:
                        cancelHeldKey();heldKey=b;pointer=e.getPointerId(0);repeated=false;b.setPressed(true);
                        heldRepeat=new Runnable(){
                            @Override public void run(){
                                if(heldKey!=b)return;
                                if(!started||!b.isShown()||drawerOpen()||bound!=host.sessions().selectedId()){
                                    cancelHeldKey();return;
                                }
                                repeated=true;
                                if(terminal.sendKey(key)){refreshModifiers();postDelayed(this,80);}
                                else cancelHeldKey();
                            }
                        };
                        postDelayed(heldRepeat,ViewConfiguration.getLongPressTimeout());return true;
                    case MotionEvent.ACTION_MOVE:
                        if(heldKey==b&&(e.findPointerIndex(pointer)<0||e.getX()<0||e.getY()<0||
                            e.getX()>b.getWidth()||e.getY()>b.getHeight()))cancelHeldKey();
                        return true;
                    case MotionEvent.ACTION_UP:
                        boolean click=heldKey==b&&!repeated&&e.getPointerId(0)==pointer&&bound==host.sessions().selectedId();
                        cancelHeldKey();pointer=-1;
                        if(click)b.performClick();return true;
                    case MotionEvent.ACTION_POINTER_DOWN:case MotionEvent.ACTION_CANCEL:
                        cancelHeldKey();pointer=-1;return true;
                    default:return true;
                }
            }
        });
    }
    @android.annotation.SuppressLint("ClickableViewAccessibility")
    private void bindPasteGesture(Button b){
        b.setOnLongClickListener(v->{terminal.requestFocus();terminal.pasteClipboard();return true;});
        b.setOnTouchListener(new OnTouchListener(){
            private boolean armed;
            private int pointer=-1;
            @Override public boolean onTouch(View v,MotionEvent e){
                switch(e.getActionMasked()){
                    case MotionEvent.ACTION_DOWN:
                        cancelHeldKey();heldKey=b;pointer=e.getPointerId(0);armed=false;b.setPressed(true);return true;
                    case MotionEvent.ACTION_MOVE:
                        if(heldKey!=b)return true;
                        if(e.findPointerIndex(pointer)<0){cancelHeldKey();return true;}
                        if(e.getY()<-dp(8)&&!armed){
                            armed=true;
                            TextView preview=label("PASTE",12,TEXT);preview.setGravity(Gravity.CENTER);
                            preview.setBackground(outlined(PRESSED,ACCENT,6));
                            keyPopup=new PopupWindow(preview,b.getWidth(),b.getHeight(),false);
                            keyPopup.setTouchable(false);keyPopup.showAsDropDown(b,0,-2*b.getHeight());
                        }else if(e.getY()>0&&armed){
                            armed=false;if(keyPopup!=null){keyPopup.dismiss();keyPopup=null;}
                        }
                        return true;
                    case MotionEvent.ACTION_UP:
                        boolean valid=heldKey==b&&e.getPointerId(0)==pointer&&bound==host.sessions().selectedId();
                        boolean paste=valid&&armed;cancelHeldKey();pointer=-1;armed=false;
                        if(paste){terminal.requestFocus();terminal.pasteClipboard();}
                        else if(valid&&e.getX()>=0&&e.getX()<=b.getWidth()&&e.getY()>=0&&e.getY()<=b.getHeight())b.performClick();
                        return true;
                    case MotionEvent.ACTION_CANCEL:case MotionEvent.ACTION_POINTER_DOWN:
                        cancelHeldKey();pointer=-1;armed=false;return true;
                    default:return true;
                }
            }
        });
    }
    /** Horizontal edge gesture only; vertical terminal scrolling is not intercepted. */
    @Override public boolean dispatchTouchEvent(MotionEvent event){
        int action=event.getActionMasked();
        if(action==MotionEvent.ACTION_DOWN){
            edgePointer=event.getPointerId(0);gestureX=event.getX();gestureY=event.getY();
            edgeOpening=!drawerOpen();edgeClaimed=false;
            edgeCandidate=started&&!terminal.selectingText()&&gestureY>=area.getTop()&&gestureY<area.getBottom()&&
                (edgeOpening?gestureX<=area.getLeft()+dp(24):gestureX<=area.getLeft()+dp(300));
        }else if(action==MotionEvent.ACTION_POINTER_DOWN){
            edgeCandidate=false;
        }else if(action==MotionEvent.ACTION_MOVE&&edgeCandidate&&!edgeClaimed){
            int index=event.findPointerIndex(edgePointer);
            if(index<0)edgeCandidate=false;
            else{
                float dx=event.getX(index)-gestureX,dy=event.getY(index)-gestureY;
                if(Math.abs(dy)>dp(18)&&Math.abs(dy)>Math.abs(dx))edgeCandidate=false;
                else if(Math.abs(dx)>dp(32)&&Math.abs(dx)>2*Math.abs(dy)){
                    if(edgeOpening?dx>0:dx<0){
                        MotionEvent cancel=MotionEvent.obtain(event);cancel.setAction(MotionEvent.ACTION_CANCEL);
                        super.dispatchTouchEvent(cancel);cancel.recycle();
                        edgeClaimed=true;cancelHeldKey();
                        if(edgeOpening)openDrawer();else closeDrawer();
                    }else edgeCandidate=false;
                }
            }
        }
        if(edgeClaimed){
            if(action==MotionEvent.ACTION_UP||action==MotionEvent.ACTION_CANCEL){edgeClaimed=false;edgeCandidate=false;}
            return true;
        }
        if(action==MotionEvent.ACTION_UP||action==MotionEvent.ACTION_CANCEL)edgeCandidate=false;
        return super.dispatchTouchEvent(event);
    }
    private void refreshModifiers(){
        ctrl.setTextColor(terminal.auxiliaryCtrl()?ACCENT:TEXT);
        ctrl.setSelected(terminal.auxiliaryLocked(true));
        alt.setTextColor(terminal.auxiliaryAlt()?ACCENT:TEXT);
        alt.setSelected(terminal.auxiliaryLocked(false));
        scroll.setTextColor(terminal.scrollLocked()?ACCENT:TEXT);
    }
    private void notice(String message){Toast.makeText(getContext(),message,Toast.LENGTH_SHORT).show();}
    private boolean sessionsAtCapacity(){
        return host.sessions().occupiedSlots()>=SessionRegistry.MAX_SESSIONS;
    }
    private void showSessionCapacity(){
        SessionRegistry sessions=host.sessions();
        java.util.List<SessionRegistry.Entry> entries=sessions.entries();
        int completed=0;
        for(SessionRegistry.Entry entry:entries)if(entry.controller().isTerminated())completed++;
        int retiring=Math.max(0,sessions.occupiedSlots()-entries.size());
        String message="O limite é de "+SessionRegistry.MAX_SESSIONS+" sessões. "
            +"Sessões concluídas mantidas para leitura: "+completed+". "
            +"Vagas em encerramento: "+retiring+".\n\n"
            +"Feche explicitamente uma sessão que não precisa mais usar ou aguarde a liberação das vagas em encerramento. "
            +"Nenhuma sessão será fechada automaticamente para abrir outra.";
        showSessionDialog(EliteDialogs.builder(getContext()).setTitle("Limite de sessões atingido")
            .setMessage(message).setNegativeButton("Cancelar",null)
            .setPositiveButton("Gerenciar sessões",(d,w)->openDrawer()));
    }
    private void create(String name){
        if(sessionsAtCapacity()){showSessionCapacity();return;}
        try{host.create(name);refresh();renderRows();}
        catch(IllegalStateException error){
            if(sessionsAtCapacity())showSessionCapacity();
            else notice("Não foi possível criar a sessão.");
        }catch(IllegalArgumentException error){notice("Nome inválido.");}
    }
    private void showSessionDialog(AlertDialog.Builder builder) {
        if(sessionDialog!=null) sessionDialog.dismiss();
        AlertDialog dialog=builder.create();
        sessionDialog=dialog;
        dialog.setOnDismissListener(d->{if(sessionDialog==dialog)sessionDialog=null;});
        dialog.show();
    }
    private void nameDialog(SessionRegistry.Entry entry){
        EditText edit=new EditText(getContext());edit.setSingleLine(true);edit.setHint("Nome da sessão");EliteDialogs.field(edit);
        if(entry!=null){edit.setText(entry.name());edit.selectAll();}
        LinearLayout input=column();input.setPadding(dp(16),dp(8),dp(16),dp(8));input.addView(edit,new LayoutParams(-1,-2));
        if(entry==null){
            showSessionDialog(EliteDialogs.builder(getContext()).setTitle("Criar sessão com nome").setView(input)
                .setNegativeButton("Cancelar",null).setPositiveButton("Criar sessão",(d,w)->create(edit.getText().toString())));
            return;
        }
        showSessionDialog(EliteDialogs.builder(getContext()).setTitle("Renomear sessão").setView(input)
            .setNegativeButton("Cancelar",null).setPositiveButton("Salvar",null));
        AlertDialog dialog=sessionDialog;
        dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener(v->{
            try{
                if(!host.sessions().rename(entry.id(),edit.getText().toString())){
                    edit.setError("Sessão indisponível.");return;
                }
            }catch(IllegalArgumentException error){
                edit.setError("Nome inválido (1–80 caracteres, sem caracteres de controle).");
                edit.requestFocus();return;
            }
            dialog.dismiss();refresh();renderRows();
        });
    }
    private void confirmClose(SessionRegistry.Entry e){
        if(!host.mayCloseSession(e)){
            showSessionDialog(EliteDialogs.builder(getContext()).setTitle("Operação APT ativa")
                .setMessage("Aguarde a conclusão e a verificação da operação antes de fechar esta sessão.")
                .setPositiveButton("OK",null));return;
        }
        SessionRegistry sessions=host.sessions();
        boolean last=sessions.entries().size()==1;
        String message="Fechar "+e.name()+"? Os comandos em execução nesta sessão serão interrompidos. "
            +(last?(host.keepOpenAfterLastSession()?"O aplicativo permanecerá aberto para continuar a atualização.":"Ao fechar a última sessão, o aplicativo será encerrado."):"As outras sessões permanecerão abertas.");
        showSessionDialog(EliteDialogs.builder(getContext()).setTitle("Fechar sessão?").setMessage(message)
            .setNegativeButton("Cancelar",null).setPositiveButton("Fechar sessão",(d,w)->{
                if(host.mayCloseSession(e)&&sessions.remove(e.id()))afterCloseSession();
            }));
    }
    private boolean closeExitedShells(){
        SessionRegistry sessions=host.sessions();
        boolean removed=false;
        for(SessionRegistry.Entry entry:sessions.entries()){
            if(entry.controller().state()==SessionController.State.EXITED&&host.closesExitedShell(entry)&&host.mayCloseSession(entry))
                removed|=sessions.remove(entry.id());
        }
        return removed&&afterCloseSession();
    }
    private boolean afterCloseSession(){
        if(host.sessions().entries().isEmpty()){
            closeDrawer();
            if(host.keepOpenAfterLastSession()){
                refresh();host.action(Action.UPDATES);return false;
            }
            host.action(Action.EXIT);
            return true;
        }
        refresh();
        if(drawerOpen())renderRows();
        return false;
    }
    private void renderRows(){
        sessionRows.removeAllViews();
        for(SessionRegistry.Entry e:host.sessions().entries()){
            LinearLayout r=row();r.setMinimumHeight(dp(60));r.setPadding(dp(12),0,dp(4),0);
            boolean selected=e.id()==host.sessions().selectedId();
            boolean running=!e.controller().isTerminated();
            r.setBackground(selected?outlined(0xff112b40,ACCENT,10):outlined(SURFACE,DIVIDER,8));
            TextView name=label(e.name()+(selected&&running?" (ativa)":""),14,TEXT);
            name.setContentDescription(e.name());
            name.setTypeface(null,Typeface.BOLD);
            if(!running)name.setPaintFlags(name.getPaintFlags()|android.graphics.Paint.STRIKE_THRU_TEXT_FLAG);
            if(selected&&running){name.setCompoundDrawablesRelativeWithIntrinsicBounds(res("drawable","elite_session_dot"),0,0,0);name.setCompoundDrawablePadding(dp(8));}
            name.setMaxLines(3);name.setEllipsize(TextUtils.TruncateAt.END);
            name.setGravity(Gravity.CENTER_VERTICAL);name.setMinimumHeight(dp(60));name.setOnClickListener(v->{host.sessions().select(e.id());closeDrawer();refresh();});
            name.setOnLongClickListener(v->{nameDialog(e);return true;});
            r.addView(name,new LayoutParams(0,-2,1));
            r.addView(icon("ic_elite_rename","Renomear "+e.name(),()->nameDialog(e)),new LayoutParams(dp(48),dp(48)));
            r.addView(icon("ic_elite_close","Fechar "+e.name(),()->confirmClose(e)),new LayoutParams(dp(48),dp(48)));
            LayoutParams p=new LayoutParams(-1,-2);p.setMargins(dp(12),dp(3),dp(12),dp(3));sessionRows.addView(r,p);
        }
    }
    @SuppressWarnings("deprecation")
    private void toggleKeyboard(){
        InputMethodManager m=(InputMethodManager)getContext().getSystemService(Context.INPUT_METHOD_SERVICE);
        if(m==null)return;
        if(Build.VERSION.SDK_INT>=30){
            WindowInsets insets=terminal.getRootWindowInsets();
            if(insets!=null && insets.isVisible(WindowInsets.Type.ime())){m.hideSoftInputFromWindow(terminal.getWindowToken(),0);return;}
        } else {
            terminal.requestFocus();
            m.toggleSoftInputFromWindow(terminal.getWindowToken(),0,0);
            return;
        }
        terminal.openKeyboard();
    }
    public void updateAvailable(String version){
        if(version==null){updateBanner.setVisibility(GONE);return;}
        updateBanner.setText("Atualização disponível: "+version+" • Toque para atualizar");
        updateBanner.setContentDescription("Atualização disponível "+version+". Abrir atualização.");
        updateBanner.setVisibility(VISIBLE);
    }
    private void toggleDrawer(){if(drawerOpen())closeDrawer();else openDrawer();}
    public void openDrawer(){
        if(preparing)return;cancelHeldKey();renderRows();overlay.animate().cancel();
        overlay.setVisibility(VISIBLE);overlay.bringToFront();
        // Respect the system's reduced-motion setting; no animation loop.
        if(!reduceMotion&&android.animation.ValueAnimator.areAnimatorsEnabled()){
            overlay.setAlpha(0.72f);overlay.animate().alpha(1f).setDuration(140).start();
        }else overlay.setAlpha(1f);
    }
    public void closeDrawer(){overlay.animate().cancel();overlay.setAlpha(1f);overlay.setVisibility(GONE);}
    public boolean drawerOpen(){return overlay.getVisibility()==VISIBLE;}
    /** Single preference record; existing font_sp remains compatible with pinch zoom. */
    private int historyLines=NativeSession.HISTORY_DEFAULT_LINES;
    public static final class Appearance {
        public final float font;
        public final int margin,keyboard,handleSize,scrollbackLines;
        public final boolean block,keys,panel,wallpaper,systemFont,reducedMotion;
        public Appearance(float font,int margin,int keyboard,boolean block,boolean keys,boolean panel,boolean wallpaper,boolean systemFont,boolean reducedMotion){
            this(font,margin,keyboard,block,keys,panel,wallpaper,systemFont,reducedMotion,TerminalView.HANDLE_DEFAULT_DP);
        }
        public Appearance(float font,int margin,int keyboard,boolean block,boolean keys,boolean panel,boolean wallpaper,boolean systemFont,boolean reducedMotion,int handleSize){
            this(font,margin,keyboard,block,keys,panel,wallpaper,systemFont,reducedMotion,handleSize,NativeSession.HISTORY_DEFAULT_LINES);
        }
        public Appearance(float font,int margin,int keyboard,boolean block,boolean keys,boolean panel,boolean wallpaper,boolean systemFont,boolean reducedMotion,int handleSize,int scrollbackLines){
            if(!Float.isFinite(font)||font<TerminalView.MIN_FONT_SP||font>TerminalView.MAX_FONT_SP||margin<0||margin>16||keyboard<0||keyboard>2||
                handleSize<TerminalView.HANDLE_MIN_DP||handleSize>TerminalView.HANDLE_MAX_DP||scrollbackLines<NativeSession.HISTORY_MIN_LINES||scrollbackLines>NativeSession.HISTORY_LINE_LIMIT)throw new IllegalArgumentException("Preferências inválidas");
            this.scrollbackLines=scrollbackLines;this.font=font;this.margin=margin;this.keyboard=keyboard;this.handleSize=handleSize;this.block=block;this.keys=keys;this.panel=panel;
            this.wallpaper=wallpaper;this.systemFont=systemFont;this.reducedMotion=reducedMotion;
        }
        public static Appearance defaults(){return new Appearance(14,3,0,true,true,true,true,false,false);}
        private static int number(java.util.Map<String,?> m,String k,int fallback,int min,int max){
            Object n=m.get(k);int v=n instanceof Number?((Number)n).intValue():fallback;return v<min||v>max?fallback:v;
        }
        private static boolean flag(java.util.Map<String,?> m,String k,boolean fallback){Object v=m.get(k);return v instanceof Boolean?(Boolean)v:fallback;}
        public static Appearance read(Context c){
            java.util.Map<String,?> m=c.getSharedPreferences("elite-terminal-appearance",Context.MODE_PRIVATE).getAll();
            Object f=m.get("font_sp");float font=f instanceof Number?((Number)f).floatValue():14;
            font=TerminalView.normalizeStoredFontSp(font);
            return new Appearance(font,number(m,"margin_dp",3,0,16),number(m,"keyboard_mode",0,0,2),
                flag(m,"block_cursor",true),flag(m,"extra_keys",true),flag(m,"environment_panel",true),flag(m,"wallpaper",true),flag(m,"system_font",false),flag(m,"reduced_motion",false),number(m,TerminalView.HANDLE_SIZE_PREF,TerminalView.HANDLE_DEFAULT_DP,TerminalView.HANDLE_MIN_DP,TerminalView.HANDLE_MAX_DP),number(m,"scrollback_lines",NativeSession.HISTORY_DEFAULT_LINES,NativeSession.HISTORY_MIN_LINES,NativeSession.HISTORY_LINE_LIMIT));
        }
        public void save(Context c)throws java.io.IOException{
            if(!c.getSharedPreferences("elite-terminal-appearance",Context.MODE_PRIVATE).edit()
                .putInt("scrollback_lines",scrollbackLines).putFloat("font_sp",font).putInt("margin_dp",margin).putInt("keyboard_mode",keyboard).putInt(TerminalView.HANDLE_SIZE_PREF,handleSize)
                .putBoolean("block_cursor",block).putBoolean("extra_keys",keys).putBoolean("environment_panel",panel)
                .putBoolean("wallpaper",wallpaper).putBoolean("system_font",systemFont).putBoolean("reduced_motion",reducedMotion).commit())
                throw new java.io.IOException("Não foi possível salvar as preferências");
        }
    }
    public void applyAppearance(Appearance p){
        historyLines=p.scrollbackLines;
        for(SessionRegistry.Entry entry:host.sessions().entries())entry.controller().setHistoryLines(historyLines);
        terminal.setTerminalTypeface(p.systemFont?Typeface.MONOSPACE:Typeface.createFromAsset(getContext().getAssets(),"fonts/DejaVuSansMono.ttf"),p.font);
        if(p.wallpaper)terminal.setBackgroundResource(res("drawable","elite_terminal_wallpaper"));else terminal.setBackgroundColor(Color.BLACK);
        terminal.setTerminalMargin(p.margin);terminal.setBlockCursor(p.block);terminal.setKeyboardMode(p.keyboard);
        terminal.setSelectionHandleSizeDp(p.handleSize);
        keysDock.setVisibility(p.keys?VISIBLE:GONE);
        extraTop.setVisibility(p.keys?VISIBLE:GONE);extraBottom.setVisibility(p.keys?VISIBLE:GONE);
        if(!p.keys){setKeysExpanded(false,false);terminal.setAuxiliaryModifiers(false,false);}
        showEnvironment=p.panel;reduceMotion=p.reducedMotion;dismissed=0;
        if(!preparing)refresh();
    }
    public TerminalView terminal(){return terminal;}
    public void start(){if(started||preparing)return;started=true;bound=0;refresh();ticker.run();}
    public void stop(){
        started=false;removeCallbacks(ticker);setKeysExpanded(false,false);edgeCandidate=edgeClaimed=false;
        if(sessionDialog!=null)sessionDialog.dismiss();
        terminal.setSession(null);bound=0;closeDrawer();
    }
    private void refresh(){
        for(SessionRegistry.Entry entry:host.sessions().entries())entry.controller().setHistoryLines(historyLines);
        SessionRegistry.Entry e=host.sessions().selected();
        long id=e==null?0:e.id();
        if(bound!=id){cancelHeldKey();bound=id;dismissed=0;terminal.setSession(e==null?null:e.controller());}
        boolean live=e!=null && e.controller().state()==SessionController.State.RUNNING;
        active.setText(e==null?"Sem sessão ativa":e.name()+(live?" (ativa)":" ("+(e.controller().isTerminated()?"encerrada":"iniciando")+")"));
        active.setCompoundDrawablesRelativeWithIntrinsicBounds(live?res("drawable","elite_session_dot"):0,0,0,0);
        welcome.setVisibility(showEnvironment&&e!=null && dismissed!=id?VISIBLE:GONE);
        if(e!=null){
            directory.setText("Diretório inicial: "+host.initialDirectory(e));shell.setText("Shell: "+host.shell(e));
            Integer exit=e.controller().exitCode();
            String value=live?"Pronto para uso":e.controller().isTerminated()?(exit!=null&&exit!=0?"Sessão encerrada (código "+exit+")":"Sessão encerrada"):"Iniciando…";
            SpannableString text=new SpannableString("Status: "+value);
            text.setSpan(new ForegroundColorSpan(live?0xff39e268:0xffffc46b),8,text.length(),Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);status.setText(text);
        }
        refreshModifiers();
    }
}
