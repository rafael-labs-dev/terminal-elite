package com.terminal.elite.product;

import android.content.Context;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.graphics.drawable.ClipDrawable;
import android.graphics.drawable.LayerDrawable;
import android.graphics.drawable.Drawable;
import android.text.SpannableString;
import android.text.Spanned;
import android.text.style.ForegroundColorSpan;
import android.view.Gravity;
import android.widget.*;

/** First-launch presentation of the real Debian provisioner's five milestones. */
public final class EliteSetupPanel extends ScrollView {
    private static final int TEXT=0xfff2f6fa,BLUE=0xff32d3ff,GREEN=0xff39e268,MUTED=0xff8296a8;
    private final TextView detail,percent;
    private final TextView[] marks=new TextView[5],states=new TextView[5];
    private final ProgressBar progress;
    private final Button retry;
    private int completed=-1;
    private final String[] phases={"Verificando espaço e infraestrutura","Verificando integridade","Instalando pacotes básicos","Configurando ambiente","Finalizando preparação"};
    public EliteSetupPanel(Context c,Runnable retryAction){
        super(c);setFillViewport(false);setBackgroundResource(res("drawable","elite_terminal_wallpaper"));
        LinearLayout outer=column();outer.setPadding(dp(10),dp(16),dp(10),dp(16));addView(outer,new ScrollView.LayoutParams(-1,-2));
        FrameLayout frame=new FrameLayout(c);outer.addView(frame,new LinearLayout.LayoutParams(-1,-2));
        LinearLayout card=column();card.setGravity(Gravity.CENTER_HORIZONTAL);card.setPadding(dp(18),dp(43),dp(18),dp(16));
        card.setBackgroundResource(res("drawable","elite_setup_frame"));
        FrameLayout.LayoutParams cardParams=new FrameLayout.LayoutParams(-1,-2);cardParams.topMargin=dp(39);frame.addView(card,cardParams);
        ImageView logo=new ImageView(c);logo.setImageResource(res("mipmap","ic_launcher"));logo.setContentDescription("Terminal Elite");
        FrameLayout.LayoutParams logoParams=new FrameLayout.LayoutParams(dp(76),dp(76),Gravity.TOP|Gravity.CENTER_HORIZONTAL);frame.addView(logo,logoParams);
        TextView brand=text("Terminal Elite",23,TEXT);brand.setTypeface(null,Typeface.BOLD_ITALIC);brand.setGravity(Gravity.CENTER);
        SpannableString word=new SpannableString("Terminal Elite");word.setSpan(new ForegroundColorSpan(BLUE),9,14,Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);brand.setText(word);
        card.addView(brand);
        TextView subtitle=text("Configuração inicial do ambiente",14,TEXT);subtitle.setGravity(Gravity.CENTER);card.addView(subtitle);
        line(card);
        LinearLayout status=row();ImageView icon=new ImageView(c);icon.setImageResource(res("drawable","ic_elite_packages"));
        icon.setColorFilter(BLUE);status.addView(icon,new LinearLayout.LayoutParams(dp(34),dp(34)));
        LinearLayout desc=column();LinearLayout.LayoutParams d=new LinearLayout.LayoutParams(0,-2,1);d.leftMargin=dp(10);status.addView(desc,d);
        detail=text("Verificando espaço e infraestrutura Android",15,TEXT);detail.setTypeface(null,Typeface.BOLD);detail.setAccessibilityLiveRegion(android.view.View.ACCESSIBILITY_LIVE_REGION_POLITE);desc.addView(detail);
        desc.addView(text("Preparando os componentes essenciais do Debian incorporados ao aplicativo. Não é necessário baixar pacotes nesta fase.",12,0xffc0cfde));
        card.addView(status,new LinearLayout.LayoutParams(-1,-2));
        LinearLayout meter=row();meter.setPadding(0,dp(12),0,dp(12));
        progress=new ProgressBar(c,null,android.R.attr.progressBarStyleHorizontal);progress.setMax(5);progress.setProgressDrawable(meterDrawable());meter.addView(progress,new LinearLayout.LayoutParams(0,dp(14),1));
        LinearLayout value=column();value.setGravity(Gravity.CENTER);value.setPadding(dp(8),0,0,0);
        percent=text("0%",16,TEXT);percent.setTypeface(null,Typeface.BOLD);value.addView(percent);
        value.addView(text("das etapas",9,MUTED));meter.addView(value);card.addView(meter);
        LinearLayout tasks=column();tasks.setPadding(dp(8),dp(4),dp(8),dp(4));tasks.setBackground(outline());card.addView(tasks,new LinearLayout.LayoutParams(-1,-2));
        for(int i=0;i<phases.length;i++){
            LinearLayout r=row();r.setMinimumHeight(dp(42));marks[i]=text("○",18,MUTED);marks[i].setGravity(Gravity.CENTER);r.addView(marks[i],new LinearLayout.LayoutParams(dp(24),-2));
            TextView label=text(phases[i],13,TEXT);label.setPadding(dp(5),0,dp(5),0);r.addView(label,new LinearLayout.LayoutParams(0,-2,1));
            states[i]=text("Pendente",12,MUTED);r.addView(states[i]);tasks.addView(r,new LinearLayout.LayoutParams(-1,-2));
            if(i<phases.length-1){ViewLine divider=new ViewLine(c);tasks.addView(divider,new LinearLayout.LayoutParams(-1,dp(1)));}
        }
        TextView note=text("ℹ  Esta configuração é realizada apenas na primeira inicialização. As ferramentas opcionais ficam disponíveis para instalação sob demanda.",12,0xffc0cfde);note.setPadding(dp(10),dp(8),dp(10),dp(8));note.setBackground(outline());LinearLayout.LayoutParams np=new LinearLayout.LayoutParams(-1,-2);np.topMargin=dp(12);card.addView(note,np);
        retry=new Button(c);retry.setAllCaps(false);retry.setText("Tentar novamente");retry.setVisibility(GONE);retry.setOnClickListener(v->retryAction.run());card.addView(retry);
        update(0,"Verificando espaço e infraestrutura Android");
    }
    private final class ViewLine extends android.view.View{ViewLine(Context c){super(c);setBackgroundColor(0xff1c3e50);}}
    private int dp(int n){return Math.round(n*getResources().getDisplayMetrics().density);}
    private int res(String type,String name){int id=getResources().getIdentifier(name,type,getContext().getPackageName());if(id==0)throw new IllegalStateException(name);return id;}
    private LinearLayout column(){LinearLayout v=new LinearLayout(getContext());v.setOrientation(LinearLayout.VERTICAL);return v;}
    private LinearLayout row(){LinearLayout v=new LinearLayout(getContext());v.setOrientation(LinearLayout.HORIZONTAL);v.setGravity(Gravity.CENTER_VERTICAL);return v;}
    private TextView text(String value,int size,int color){TextView t=new TextView(getContext());t.setText(value);t.setTextSize(size);t.setTextColor(color);return t;}
    private Drawable meterDrawable(){
        GradientDrawable track=new GradientDrawable();track.setColor(0xff0b2433);track.setStroke(dp(1),0xff258faf);track.setCornerRadius(dp(9));track.setSize(1,dp(14));
        GradientDrawable fill=new GradientDrawable(GradientDrawable.Orientation.TOP_BOTTOM,new int[]{0xff60e9ff,0xff08b6d8});fill.setCornerRadius(dp(9));fill.setSize(1,dp(14));
        LayerDrawable drawable=new LayerDrawable(new Drawable[]{track,new ClipDrawable(fill,Gravity.LEFT,ClipDrawable.HORIZONTAL)});
        drawable.setId(0,android.R.id.background);drawable.setId(1,android.R.id.progress);return drawable;
    }
    private GradientDrawable outline(){GradientDrawable d=new GradientDrawable();d.setColor(0xff06141e);d.setCornerRadius(dp(8));d.setStroke(dp(1),0xff258faf);return d;}
    private void line(LinearLayout v){android.view.View l=new android.view.View(getContext());l.setBackgroundResource(res("drawable","elite_accent_line"));LinearLayout.LayoutParams p=new LinearLayout.LayoutParams(-1,dp(2));p.topMargin=dp(10);p.bottomMargin=dp(12);v.addView(l,p);}
    public void update(int done,String message){
        if(done<0||done>5)throw new IllegalArgumentException("Invalid milestone");
        if(completed==done&&message.contentEquals(detail.getText())&&retry.getVisibility()!=VISIBLE)return;
        completed=done;detail.setText(message);detail.setTextColor(TEXT);progress.setProgress(done);percent.setText((done*20)+"%");percent.setContentDescription(done+" de 5 etapas concluídas");
        retry.setVisibility(GONE);
        for(int i=0;i<5;i++){
            int color=i<done?GREEN:i==done?BLUE:MUTED;
            marks[i].setText(i<done?"✓":i==done?"◉":"○");marks[i].setTextColor(color);
            states[i].setText(i<done?"Concluído":i==done?"Em andamento":"Pendente");states[i].setTextColor(color);
        }
    }
    public void failure(String reason){if(completed<5){marks[completed].setText("×");marks[completed].setTextColor(0xffffc46b);states[completed].setText("Falha");states[completed].setTextColor(0xffffc46b);}detail.setText("Falha na preparação. Dados existentes preservados. "+reason);detail.setTextColor(0xffffc46b);retry.setVisibility(VISIBLE);}
}
