package com.terminal.elite.product;

import android.app.Activity;
import android.app.AlertDialog;
import android.widget.ArrayAdapter;
import android.widget.AdapterView;
import android.widget.Spinner;
import java.util.List;
import android.widget.Button;
import android.widget.LinearLayout;
import android.widget.ListView;
import android.widget.TextView;
import java.io.File;
import java.io.IOException;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/** Directory-only browser of an explicitly supplied, accessible filesystem root.
 * No permission request, shell command construction, or writes to selected files. */
public final class DirectoryPicker implements AutoCloseable {
    public interface Opener { boolean open(File path) throws IOException; }
    private final Activity activity;
    private File root;
    private String rootLabel;
    private List<StorageLocations.Location> locations;
    private final Opener opener;
    private final ExecutorService io=Executors.newSingleThreadExecutor();
    private final ArrayList<File> entries=new ArrayList<>();
    private AlertDialog dialog;
    private TextView path,status;
    private Button up;
    private ListView list;
    private ArrayAdapter<String> rows;
    private File current;
    private long generation;
    private boolean closed,ready;
    public DirectoryPicker(Activity activity,File root,String rootLabel,Opener opener)throws IOException {
        this.activity=activity;
        this.root=root.getCanonicalFile();
        this.rootLabel=rootLabel;
        this.opener=opener;
        requireDirectory(this.root,this.root);
    }
    public DirectoryPicker(Activity activity,List<StorageLocations.Location> locations,Opener opener)throws IOException{
        this(activity,locations.get(0).directory,locations.get(0).label,opener);
        this.locations=new ArrayList<>(locations);
    }
    /** Recheck at the native-session caller as well. Not a sandbox for hostile symlink races. */
    public static File requireDirectory(File root,File candidate)throws IOException {
        File base=root.getCanonicalFile(),chosen=candidate.getCanonicalFile();
        String prefix=base.getPath();
        if(!prefix.endsWith(File.separator))prefix+=File.separator;
        if(!(chosen.equals(base)||chosen.getPath().startsWith(prefix))||
            !chosen.isDirectory()||!chosen.canRead()||!chosen.canExecute())
            throw new IOException("Directory outside accessible root");
        return chosen;
    }
    private static String safeName(String value){
        StringBuilder text=new StringBuilder();
        value.codePoints().forEach(c->text.appendCodePoint(Character.isISOControl(c)||
            Character.getType(c)==Character.FORMAT?0xfffd:c));
        return text.toString();
    }
    private int dp(int n){return Math.round(n*activity.getResources().getDisplayMetrics().density);}
    public void show(){
        if(closed||dialog!=null)throw new IllegalStateException("Picker already used");
        LinearLayout content=new LinearLayout(activity);content.setOrientation(LinearLayout.VERTICAL);
        content.setPadding(dp(20),dp(4),dp(20),dp(6));
        TextView hint=new TextView(activity);hint.setText("Escolha uma pasta para abrir uma nova sessão diretamente nela.");hint.setTextSize(13);hint.setTextColor(0xffc0cfde);hint.setPadding(0,0,0,dp(8));content.addView(hint);
        if(locations!=null&&locations.size()>1){
            Spinner chooser=new Spinner(activity);
            chooser.setContentDescription("Locais de armazenamento");
            ArrayList<String> labels=new ArrayList<>();
            for(StorageLocations.Location location:locations)labels.add(location.label);
            ArrayAdapter<String> adapter=new ArrayAdapter<>(activity,android.R.layout.simple_spinner_item,labels);
            adapter.setDropDownViewResource(android.R.layout.simple_spinner_dropdown_item);
            chooser.setAdapter(adapter);
            chooser.setOnItemSelectedListener(new AdapterView.OnItemSelectedListener(){
                @Override public void onItemSelected(AdapterView<?> parent,android.view.View view,int position,long id){
                    if(closed||dialog==null||position<0||position>=locations.size())return;
                    StorageLocations.Location location=locations.get(position);
                    if(root.equals(location.directory))return;
                    root=location.directory;rootLabel=location.label;current=null;entries.clear();rows.clear();load(root);
                }
                @Override public void onNothingSelected(AdapterView<?> parent){}
            });
            content.addView(chooser);
        }
        path=new TextView(activity);path.setTextSize(13);path.setTextIsSelectable(true);path.setTextColor(0xff58b8ff);path.setPadding(0,dp(12),0,dp(4));content.addView(path);
        up=new Button(activity);up.setText("Subir um nível");up.setAllCaps(false);up.setMinHeight(dp(48));EliteDialogs.action(up);
        up.setOnClickListener(v->{if(ready&&current!=null&&!current.equals(root))load(current.getParentFile());});content.addView(up);
        status=new TextView(activity);status.setTextSize(13);status.setTextColor(0xffc0cfde);status.setAccessibilityLiveRegion(android.view.View.ACCESSIBILITY_LIVE_REGION_POLITE);status.setPadding(0,dp(8),0,dp(8));content.addView(status);
        rows=new ArrayAdapter<String>(activity,android.R.layout.simple_list_item_1,new ArrayList<>()){
            @Override public android.view.View getView(int position,android.view.View recycled,android.view.ViewGroup parent){
                TextView row=(TextView)super.getView(position,recycled,parent);
                row.setTextSize(15);row.setTextColor(0xfff2f6fa);row.setMinHeight(dp(48));
                int icon=activity.getResources().getIdentifier("elite_info_folder","drawable",activity.getPackageName());
                row.setCompoundDrawablesRelativeWithIntrinsicBounds(icon,0,0,0);
                row.setCompoundDrawablePadding(dp(12));row.setPadding(dp(8),dp(4),dp(8),dp(4));return row;
            }
        };
        list=new ListView(activity);list.setDividerHeight(0);list.setAdapter(rows);
        list.setOnItemClickListener((p,v,pos,id)->{if(ready&&pos>=0&&pos<entries.size())load(entries.get(pos));});
        content.addView(list,new LinearLayout.LayoutParams(-1,Math.min(dp(360),Math.max(dp(96),activity.getResources().getDisplayMetrics().heightPixels/3))));
        dialog=EliteDialogs.builder(activity).setTitle("Arquivos (armazenamento)").setView(content)
            .setNegativeButton("Cancelar",null).setPositiveButton("Abrir no terminal",null).create();
        dialog.setOnDismissListener(d->close());dialog.show();
        dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener(v->confirm());
        load(root);
    }
    private void setReady(boolean value){
        ready=value;list.setEnabled(value);up.setEnabled(value&&current!=null&&!current.equals(root));
        dialog.getButton(AlertDialog.BUTTON_POSITIVE).setEnabled(value);
    }
    private void load(File candidate){
        if(closed)return;
        long request=++generation;File base=root;String label=rootLabel;
        setReady(false);status.setText("Carregando pastas…");
        io.execute(()->{
            try{
                File chosen=requireDirectory(base,candidate);
                File[] children=chosen.listFiles();
                if(children==null)throw new IOException("Directory unavailable");
                ArrayList<File> found=new ArrayList<>();
                for(File child:children){
                    if(!child.isDirectory())continue;
                    try{
                        File validated=requireDirectory(base,child);
                        // Exclude links and cycles; show actual direct child only.
                        if(validated.equals(child.getAbsoluteFile()))found.add(validated);
                    }catch(IOException|SecurityException ignored){}
                    if(found.size()>2048)throw new IOException("Directory listing exceeds limit");
                }
                found.sort(Comparator.comparing(File::getName,String.CASE_INSENSITIVE_ORDER).thenComparing(File::getName));
                activity.runOnUiThread(()->{
                    if(closed||request!=generation||activity.isDestroyed()||activity.isFinishing())return;
                    current=chosen;entries.clear();entries.addAll(found);rows.clear();
                    for(File f:found)rows.add(safeName(f.getName()));
                    path.setText(label+safeName(chosen.getPath().substring(base.getPath().length())));
                    status.setText(found.isEmpty()?"Nenhuma subpasta.":"Selecione uma pasta ou abra a pasta atual.");
                    setReady(true);
                });
            }catch(IOException|SecurityException error){
                activity.runOnUiThread(()->{
                    if(closed||request!=generation)return;
                    status.setText("Não foi possível listar esta pasta.");
                    setReady(current!=null);
                });
            }
        });
    }
    private void confirm(){
        if(closed||!ready||current==null)return;
        try{
            if(opener.open(requireDirectory(root,current)))dialog.dismiss();
            else status.setText("Não foi possível iniciar a sessão.");
        }catch(IOException|SecurityException|IllegalStateException error){status.setText("Pasta ou sessão indisponível.");}
    }
    public boolean isShowing(){return dialog!=null&&dialog.isShowing();}
    @Override public void close(){
        if(closed)return;
        closed=true;++generation;ready=false;io.shutdownNow();
        if(dialog!=null&&dialog.isShowing())dialog.dismiss();
    }
}
