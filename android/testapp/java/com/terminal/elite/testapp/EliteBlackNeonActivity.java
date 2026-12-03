package com.terminal.elite.testapp;

import android.app.Activity;
import android.app.AlertDialog;
import android.graphics.Color;
import android.graphics.Insets;
import android.os.Build;
import android.os.Bundle;
import android.view.WindowInsets;
import com.terminal.elite.engine.SessionRegistry;
import com.terminal.elite.product.BlackNeonScreen;
import com.terminal.elite.product.DirectoryPicker;
import com.terminal.elite.product.PackageCatalogDialog;
import com.terminal.elite.product.SecondaryScreens;
import com.terminal.elite.product.StorageLocations;
import java.io.IOException;

/** Isolated host of the independent product screen. */
public final class EliteBlackNeonActivity extends Activity {
    private BlackNeonScreen screen;
    private EliteTestApplication owner;
    private DirectoryPicker picker;
    private AlertDialog routeDialog;
    @Override protected void onCreate(Bundle saved) {
        super.onCreate(saved);
        owner=(EliteTestApplication)getApplication();
        try{owner.initializeProductFromActivity();}
        catch(IllegalStateException failure){
            android.widget.TextView unavailable=new android.widget.TextView(this);
            unavailable.setText("Ambiente independente indisponível. Nenhum arquivo existente será substituído.");
            setContentView(unavailable);
            return;
        }
        screen=new BlackNeonScreen(this,new BlackNeonScreen.Host() {
            public SessionRegistry sessions(){return owner.sessions();}
            public void create(String name){owner.newProductSession(name);owner.ensureForegroundFromActivity();}
            public String initialDirectory(SessionRegistry.Entry entry){return owner.initialDirectory(entry);}
            public String shell(SessionRegistry.Entry entry){return "dash";}
            public void action(BlackNeonScreen.Action action){route(action);}
        });
        setContentView(screen);
        if(Build.VERSION.SDK_INT>=30) modernInsets();
    }
    @SuppressWarnings("deprecation")
    private void modernInsets() {
        getWindow().setDecorFitsSystemWindows(false);
        getWindow().setStatusBarColor(Color.BLACK);getWindow().setNavigationBarColor(Color.BLACK);
        screen.setOnApplyWindowInsetsListener((view,insets)->{
            Insets safe=insets.getInsets(WindowInsets.Type.systemBars()|
                WindowInsets.Type.displayCutout()|WindowInsets.Type.ime());
            view.setPadding(safe.left,safe.top,safe.right,safe.bottom);return insets;
        });
    }
    private void route(BlackNeonScreen.Action action) {
        if(action==BlackNeonScreen.Action.EXIT){finish();return;}
        if(action==BlackNeonScreen.Action.FILES){
            if(picker!=null&&picker.isShowing())return;
            try{
                picker=new DirectoryPicker(this,StorageLocations.available(this,owner.productHome()),path->{
                    owner.newProductSessionInDirectory(path);
                    owner.ensureForegroundFromActivity();
                    return true;
                });
                picker.show();
                return;
            }catch(IOException|IllegalStateException failure){
                showRoute("Arquivos (armazenamento)","Pasta privada indisponível.");
                return;
            }
        }
        if(action==BlackNeonScreen.Action.PACKAGES){
            if (EliteToolTestActivity.available(this)) {
                startActivity(new android.content.Intent(this, EliteToolTestActivity.class));
            } else {
                showRouteDialog(PackageCatalogDialog.unavailable(this));
            }
            return;
        }
        switch(action){
            case STORAGE: showRouteDialog(SecondaryScreens.storage(this));break;
            case SETTINGS: showRouteDialog(SecondaryScreens.settings(this));break;
            case HELP: showRouteDialog(SecondaryScreens.help(this));break;
            case ABOUT: showRoute("Sobre o Terminal Elite","Terminal Elite — motor independente. Integração privada em teste; não é uma atualização da versão instalada.");break;
            default: throw new IllegalArgumentException("Unknown action");
        }
    }
    private void showRoute(String title,String message){
        AlertDialog d=new AlertDialog.Builder(this).setTitle(title).setMessage(message)
            .setIcon(getResources().getIdentifier("ic_launcher","mipmap",getPackageName()))
            .setPositiveButton("OK",null).create();
        showRouteDialog(d);
    }
    private void showRouteDialog(AlertDialog d){
        if(routeDialog!=null)routeDialog.dismiss();
        routeDialog=d;d.setOnDismissListener(ignored->{if(routeDialog==d)routeDialog=null;});d.show();
    }
    public BlackNeonScreen screen(){return screen;}
    @Override protected void onStart(){super.onStart();if(screen!=null)screen.start();}
    @Override protected void onResume(){super.onResume();if(screen!=null)owner.ensureForegroundFromActivity();}
    @Override protected void onStop(){
        if(picker!=null){picker.close();picker=null;}
        if(routeDialog!=null)routeDialog.dismiss();
        if(screen!=null)screen.stop();super.onStop();
    }
    @SuppressWarnings("deprecation")
    @Override public void onBackPressed(){if(screen!=null&&screen.drawerOpen())screen.closeDrawer();else super.onBackPressed();}
}
