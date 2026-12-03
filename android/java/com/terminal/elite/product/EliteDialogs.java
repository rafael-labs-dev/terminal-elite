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
        return new AlertDialog.Builder(context,theme);
    }
}
