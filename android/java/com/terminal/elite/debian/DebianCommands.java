package com.terminal.elite.debian;
import android.content.Context;
import android.content.SharedPreferences;
import org.json.*;
import java.io.IOException;
import java.util.*;

public final class DebianCommands {
    public static final class Favorite {
        public final String id,label,category,command;
        public Favorite(String id,String label,String category,String command)throws IOException{
            this.id=id==null?UUID.randomUUID().toString():id;
            this.label=label==null?"":label.trim();
            this.category=category==null||category.trim().isEmpty()?"Geral":category.trim();
            this.command=command==null?"":command;
            require(this.id.matches("[a-f0-9-]{36}"),"Identificador inválido");
            require(validLabel(this.label)&&validLabel(this.category),"Nome ou categoria inválido");
            validateCommand(this.command);
        }
        private JSONObject json()throws JSONException{return new JSONObject().put("id",id).put("label",label).put("category",category).put("command",command);}
        private static Favorite read(JSONObject o)throws JSONException,IOException{return new Favorite(o.getString("id"),o.getString("label"),o.getString("category"),o.getString("command"));}
    }
    private static boolean validLabel(String s){return !s.isEmpty()&&s.length()<=48&&!s.codePoints().anyMatch(Character::isISOControl);}
    private static void require(boolean yes,String message)throws IOException{if(!yes)throw new IOException(message);}
    public static void validateCommand(String s)throws IOException{
        require(s!=null&&!s.trim().isEmpty()&&s.length()<=4096&&!s.codePoints().anyMatch(c->Character.isISOControl(c)&&c!='\n'&&c!='\t'),"Comando inválido ou muito longo");
    }
    private final SharedPreferences prefs;
    public DebianCommands(Context context){prefs=context.getApplicationContext().getSharedPreferences("elite-command-favorites-v1",Context.MODE_PRIVATE);}
    public synchronized List<Favorite> list()throws IOException{
        try{
            JSONArray a=new JSONArray(prefs.getString("favorites","[]"));require(a.length()<=80,"Limite de comandos excedido");
            ArrayList<Favorite> rows=new ArrayList<>();Set<String> ids=new HashSet<>();
            for(int i=0;i<a.length();i++){Favorite f=Favorite.read(a.getJSONObject(i));require(ids.add(f.id),"Identificador duplicado");rows.add(f);}
            rows.sort(Comparator.<Favorite,String>comparing(f->f.category,String.CASE_INSENSITIVE_ORDER).thenComparing(f->f.label,String.CASE_INSENSITIVE_ORDER));return rows;
        }catch(JSONException e){throw new IOException("Comandos salvos inválidos",e);}
    }
    private void store(List<Favorite> rows)throws IOException{
        try{JSONArray a=new JSONArray();for(Favorite f:rows)a.put(f.json());require(prefs.edit().putString("favorites",a.toString()).commit(),"Não foi possível salvar comandos");}
        catch(JSONException e){throw new IOException("Não foi possível registrar comando",e);}
    }
    public synchronized void save(Favorite f)throws IOException{
        List<Favorite> rows=list();int match=-1;
        for(int i=0;i<rows.size();i++){Favorite x=rows.get(i);if(x.id.equals(f.id))match=i;else require(!x.label.equalsIgnoreCase(f.label)||!x.category.equalsIgnoreCase(f.category),"Já existe comando com esse nome na categoria");}
        if(match>=0)rows.set(match,f);else{require(rows.size()<80,"Limite de comandos atingido");rows.add(f);}store(rows);
    }
    public synchronized void remove(String id)throws IOException{List<Favorite> rows=list();require(rows.removeIf(f->f.id.equals(id)),"Comando não encontrado");store(rows);}
}
