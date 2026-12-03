package com.terminal.elite.testapp;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.res.ColorStateList;
import android.graphics.Color;
import android.graphics.Insets;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.graphics.drawable.RippleDrawable;
import android.os.Build;
import android.os.Bundle;
import android.view.Gravity;
import android.view.View;
import android.view.WindowInsets;
import android.widget.Button;
import android.widget.EditText;
import android.widget.HorizontalScrollView;
import android.widget.LinearLayout;
import android.widget.TextView;
import android.widget.Toast;
import com.terminal.elite.engine.SessionController;
import com.terminal.elite.engine.SessionRegistry;
import com.terminal.elite.engine.TerminalInput;
import com.terminal.elite.engine.TerminalPalette;
import com.terminal.elite.engine.TerminalView;

/** Black Neon test harness, deliberately not the production application. */
public final class EliteTestActivity extends Activity {
    private static final int BG=TerminalPalette.DEFAULT_BACKGROUND;
    private static final int FG=TerminalPalette.DEFAULT_FOREGROUND;
    private static final int ACCENT=0xff50cddc;
    private static final int PANEL=0xff111b24;
    private static final int MUTED=0xff9aaebf;
    private EliteTestApplication owner;
    private SessionRegistry sessions;
    private TerminalView terminal;
    private LinearLayout tabs;
    private TextView status;
    private boolean started;
    private final Runnable refresh = new Runnable() {
        @Override public void run() {
            if(!started) return;
            updateStatus();
            status.postDelayed(this,250);
        }
    };

    private int dp(float value) {
        return Math.round(value*getResources().getDisplayMetrics().density);
    }

    private GradientDrawable background(int fill,int stroke) {
        GradientDrawable drawable=new GradientDrawable();
        drawable.setColor(fill);
        drawable.setCornerRadius(dp(6));
        drawable.setStroke(dp(1),stroke);
        return drawable;
    }

    private Button button(String label,boolean selected,Runnable action) {
        Button b=new Button(this);
        b.setText(label);
        b.setAllCaps(false);
        b.setTextSize(12);
        b.setTextColor(selected?ACCENT:FG);
        b.setMinWidth(0); b.setMinimumWidth(dp(44));
        b.setMinHeight(0); b.setMinimumHeight(dp(44));
        b.setPadding(dp(10),dp(4),dp(10),dp(4));
        b.setBackground(new RippleDrawable(ColorStateList.valueOf(0x4050cddc),
            background(PANEL,selected?ACCENT:0xff293b49),null));
        b.setFocusable(false);
        b.setOnClickListener(v -> action.run());
        return b;
    }

    private TextView label(String text,int color,float size) {
        TextView view=new TextView(this);
        view.setText(text);
        view.setTextColor(color);
        view.setTextSize(size);
        return view;
    }

    private LinearLayout horizontal() {
        LinearLayout row=new LinearLayout(this);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setGravity(Gravity.CENTER_VERTICAL);
        return row;
    }

    private void addButton(LinearLayout row,Button b) {
        LinearLayout.LayoutParams p=new LinearLayout.LayoutParams(-2,dp(48));
        p.setMargins(dp(2),dp(2),dp(2),dp(2));
        row.addView(b,p);
    }

    private HorizontalScrollView scroller(LinearLayout row) {
        HorizontalScrollView view=new HorizontalScrollView(this);
        view.setFillViewport(false);
        view.setHorizontalScrollBarEnabled(false);
        view.addView(row,new HorizontalScrollView.LayoutParams(-2,-2));
        return view;
    }

    @Override protected void onCreate(Bundle state) {
        super.onCreate(state);
        owner=(EliteTestApplication)getApplication();
        sessions=owner.sessions();
        owner.initializeFromActivity();
        LinearLayout root=new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setBackgroundColor(BG);
        root.setPadding(dp(6),dp(6),dp(6),dp(6));
        if(Build.VERSION.SDK_INT>=30) applyModernInsets(root);

        LinearLayout header=horizontal();
        TextView title=label("TERMINAL ELITE",ACCENT,17);
        title.setTypeface(Typeface.MONOSPACE,Typeface.BOLD);
        title.setPadding(dp(4),0,dp(12),0);
        header.addView(title,new LinearLayout.LayoutParams(-2,-2));
        addButton(header,button("+",false,this::newSession));
        addButton(header,button("Renomear",false,this::renameSession));
        addButton(header,button("Fechar",false,this::closeSession));
        root.addView(scroller(header),new LinearLayout.LayoutParams(-1,-2));
        root.addView(label("BLACK NEON  ·  MOTOR INDEPENDENTE  ·  TESTE",MUTED,10));
        if (EliteToolTestActivity.available(this)) {
            root.addView(button("Abrir gerenciador de teste", false, () ->
                startActivity(new android.content.Intent(this, EliteToolTestActivity.class))));
            root.addView(button("Abrir sessão do motor independente", false, () -> {
                owner.newProductSession("Sessão de teste");
                startActivity(new android.content.Intent(this, EliteBlackNeonActivity.class));
            }));
        }
        tabs=horizontal();
        root.addView(scroller(tabs),new LinearLayout.LayoutParams(-1,-2));
        status=label("",MUTED,11);
        status.setPadding(dp(5),dp(3),dp(5),dp(3));
        root.addView(status,new LinearLayout.LayoutParams(-1,-2));

        terminal=new TerminalView(this);
        terminal.setPadding(dp(5),dp(5),dp(5),dp(5));
        terminal.setInputRejectedListener(() -> notice("Entrada não aceita: sessão indisponível ou fila cheia."));
        root.addView(terminal,new LinearLayout.LayoutParams(-1,0,1));
        LinearLayout keys=horizontal();
        addButton(keys,button("IME",false,() -> terminal.performClick()));
        addKey(keys,"ESC",TerminalInput.Key.ESCAPE);
        addKey(keys,"TAB",TerminalInput.Key.TAB);
        addButton(keys,button("CTRL+C",false,() -> terminal.sendControl('c')));
        addButton(keys,button("CTRL+D",false,() -> terminal.sendControl('d')));
        addKey(keys,"←",TerminalInput.Key.LEFT);
        addKey(keys,"↑",TerminalInput.Key.UP);
        addKey(keys,"↓",TerminalInput.Key.DOWN);
        addKey(keys,"→",TerminalInput.Key.RIGHT);
        addKey(keys,"HOME",TerminalInput.Key.HOME);
        addKey(keys,"END",TerminalInput.Key.END);
        addKey(keys,"ENTER",TerminalInput.Key.ENTER);
        root.addView(scroller(keys),new LinearLayout.LayoutParams(-1,-2));
        setContentView(root);
        renderSessions();
    }

    // The branch is guarded at the call site; old Android uses its default decor fitting.
    @SuppressWarnings("deprecation")
    private void applyModernInsets(LinearLayout root) {
        getWindow().setDecorFitsSystemWindows(false);
        getWindow().setStatusBarColor(Color.TRANSPARENT);
        getWindow().setNavigationBarColor(Color.TRANSPARENT);
        root.setOnApplyWindowInsetsListener((view,insets) -> {
            Insets safe=insets.getInsets(WindowInsets.Type.systemBars() |
                WindowInsets.Type.displayCutout() | WindowInsets.Type.ime());
            view.setPadding(dp(6)+safe.left,dp(6)+safe.top,dp(6)+safe.right,dp(6)+safe.bottom);
            return insets;
        });
    }

    private void addKey(LinearLayout row,String label,TerminalInput.Key key) {
        addButton(row,button(label,false,() -> terminal.sendKey(key)));
    }

    private void notice(String message) {
        Toast.makeText(this,message,Toast.LENGTH_SHORT).show();
    }

    private void renderSessions() {
        tabs.removeAllViews();
        long selected=sessions.selectedId();
        for(SessionRegistry.Entry entry:sessions.entries()) {
            long id=entry.id();
            Button tab=button(entry.name(),id==selected,() -> {
                if(sessions.select(id)) renderSessions();
            });
            tab.setContentDescription(entry.name()+(id==selected?", selecionada":""));
            addButton(tabs,tab);
        }
        SessionRegistry.Entry entry=sessions.selected();
        terminal.setSession(entry==null?null:entry.controller());
        updateStatus();
    }

    private void updateStatus() {
        SessionRegistry.Entry entry=sessions.selected();
        String summary=sessions.occupiedSlots()+"/"+SessionRegistry.MAX_SESSIONS+" vagas";
        if(entry==null) summary+=" · Sem sessão";
        else {
            SessionController c=entry.controller();
            summary+=" · "+c.state();
            if(c.exitCode()!=null) summary+=" · saída "+c.exitCode();
            if(c.failure()!=null) summary+=" · "+c.failure();
        }
        if(owner.serviceFailure()!=null) summary+=" · "+owner.serviceFailure();
        if(!summary.contentEquals(status.getText())) status.setText(summary);
    }

    private void newSession() {
        try { owner.newSession(); owner.ensureForegroundFromActivity(); renderSessions(); }
        catch(IllegalStateException error) { notice("Limite de sessões atingido; aguarde o encerramento."); }
    }

    private void renameSession() {
        SessionRegistry.Entry entry=sessions.selected();
        if(entry==null) { notice("Nenhuma sessão selecionada."); return; }
        EditText text=new EditText(this);
        text.setSingleLine(true);
        text.setText(entry.name());
        text.selectAll();
        new AlertDialog.Builder(this).setTitle("Renomear sessão").setView(text)
            .setNegativeButton("Cancelar",null).setPositiveButton("Salvar",(d,w) -> {
                try { if(sessions.rename(entry.id(),text.getText().toString())) renderSessions(); }
                catch(IllegalArgumentException error) { notice("Nome inválido (1–80 caracteres)."); }
            }).show();
    }

    private void closeSession() {
        SessionRegistry.Entry entry=sessions.selected();
        if(entry==null) { notice("Nenhuma sessão selecionada."); return; }
        new AlertDialog.Builder(this).setTitle("Encerrar "+entry.name()+"?")
            .setMessage("O processo da sessão será encerrado.")
            .setNegativeButton("Cancelar",null).setPositiveButton("Encerrar",(d,w) -> {
                if(sessions.remove(entry.id())) renderSessions();
            }).show();
    }

    @Override protected void onStart() {
        super.onStart();
        started=true;
        renderSessions();
        refresh.run();
    }

    @Override protected void onResume() {
        super.onResume();
        owner.ensureForegroundFromActivity();
    }

    @Override protected void onStop() {
        started=false;
        status.removeCallbacks(refresh);
        terminal.setSession(null);
        super.onStop();
    }

    @Override protected void onDestroy() {
        // Detach only. Explicit session removal is independent of Activity recreation.
        if(terminal!=null) {
            terminal.setSession(null);
            terminal.setInputRejectedListener(null);
        }
        super.onDestroy();
    }
}
