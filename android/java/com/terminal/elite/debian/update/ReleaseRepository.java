package com.terminal.elite.debian.update;

import android.content.Context;
import android.util.AtomicFile;
import java.io.*;
import java.net.*;
import java.nio.charset.StandardCharsets;
import java.util.*;
import javax.net.ssl.HttpsURLConnection;
import org.json.*;

/** Read-only stable channel. No credentials, no execution of remote text,
 * no redirect to arbitrary servers, no interpretation of tags as versionCode. */
public final class ReleaseRepository {
    public static final String REPOSITORY="rafael-labs-dev/terminal-elite";
    static final String API="https://api.github.com/repos/"+REPOSITORY+"/releases";
    static final int PAGE_SIZE=20, MAX_PAGES=5, MAX_BYTES=2*1024*1024;
    private static final long DAY=86400000L;
    private final AtomicFile cache;
    interface Transport { HttpURLConnection open(URL url)throws IOException; }
    private final Transport transport;
    private final java.util.function.LongSupplier clock;
    public ReleaseRepository(Context c){this(c,url->(HttpsURLConnection)url.openConnection(),System::currentTimeMillis);}
    // Deterministic protocol tests inject responses without modifying the
    // official endpoint, trust policy or production transport.
    ReleaseRepository(Context c,Transport transport,java.util.function.LongSupplier clock){
        cache=new AtomicFile(new File(c.getFilesDir(),"elite-release-cache-v1.json"));
        this.transport=transport;this.clock=clock;
    }
    public static final class Release {
        public final long id;
        public final String tag,title,date,notes,manifestUrl,apkUrl;
        Release(long id,String tag,String title,String date,String notes,String manifestUrl,String apkUrl){
            this.id=id;this.tag=tag;this.title=title;this.date=date;this.notes=notes;this.manifestUrl=manifestUrl;this.apkUrl=apkUrl;
        }
    }
    public static final class Snapshot {
        public final List<Release> releases;
        public final long synced,retryAfter;
        public final String status;
        public final boolean truncated;
        Snapshot(List<Release> releases,long synced,long retryAfter,String status,boolean truncated){
            this.releases=Collections.unmodifiableList(new ArrayList<>(releases));this.synced=synced;this.retryAfter=retryAfter;this.status=status;this.truncated=truncated;
        }
    }
    static String clean(String text,int max){
        StringBuilder b=new StringBuilder();
        for(int i=0;i<text.length()&&b.length()<max;){
            int cp=text.codePointAt(i);i+=Character.charCount(cp);
            int type=Character.getType(cp);
            if(cp=='\n'||(!Character.isISOControl(cp)&&type!=Character.FORMAT&&type!=Character.SURROGATE&&type!=Character.PRIVATE_USE))b.appendCodePoint(cp);
        }
        return b.toString().trim();
    }
    public static String formattedNotes(String notes){
        StringBuilder out=new StringBuilder();
        for(String line:clean(notes,4000).split("\n",-1)){
            String heading=line.trim().replaceFirst("^#{1,6}\\s+","").replaceFirst(":$","");
            if(Arrays.asList("Novidades","Melhorias","Correções","Segurança","Evolução do motor").contains(heading)){
                if(out.length()>0)out.append('\n');
                out.append(heading).append(':').append('\n');
            }else out.append(line).append('\n');
        }
        return out.toString().trim();
    }
    static String assetUrl(String tag,String name){
        if(!tag.matches("[A-Za-z0-9][A-Za-z0-9._-]{0,79}")||tag.equals(".")||tag.equals(".."))throw new IllegalArgumentException("Tag inválida");
        return "https://github.com/"+REPOSITORY+"/releases/download/"+tag+"/"+name;
    }
    static List<Release> parse(JSONArray pages)throws JSONException{
        List<Release> list=new ArrayList<>();Set<Long> ids=new HashSet<>();
        if(pages.length()>MAX_PAGES)throw new JSONException("Histórico excede limite");
        for(int p=0;p<pages.length();p++){
            JSONArray data=pages.getJSONObject(p).getJSONArray("body");
            if(data.length()>PAGE_SIZE)throw new JSONException("Página excede limite");
            for(int i=0;i<data.length();i++){
                JSONObject r=data.getJSONObject(i);
                if(r.getBoolean("draft")||r.getBoolean("prerelease"))continue;
                long id=r.getLong("id");if(id<=0||!ids.add(id))continue;
                String tag=r.getString("tag_name");
                if(!tag.matches("[A-Za-z0-9][A-Za-z0-9._-]{0,79}"))continue;
                String manifest=null,apk=null;
                Set<String> names=new HashSet<>();boolean ambiguous=false;
                JSONArray assets=r.getJSONArray("assets");
                if(assets.length()>100)throw new JSONException("Ativos excedem limite");
                for(int j=0;j<assets.length();j++){
                    JSONObject a=assets.getJSONObject(j);String n=a.getString("name");
                    if(!n.equals("terminal-elite-release.json")&&!n.equals("Terminal-Elite.apk"))continue;
                    if(!names.add(n)){ambiguous=true;continue;}
                    String expected=assetUrl(tag,n);
                    long size=a.getLong("size");
                    if(!"uploaded".equals(a.getString("state"))||!expected.equals(a.getString("browser_download_url"))||size<=0)continue;
                    if(n.endsWith(".json")&&size<=16384)manifest=expected;
                    if(n.endsWith(".apk")&&size<=ReleaseManifest.MAX_APK_BYTES)apk=expected;
                }
                if(ambiguous||manifest==null||apk==null){manifest=null;apk=null;}
                String title=clean(r.optString("name",tag),120);if(title.isEmpty()||"null".equals(title))title=tag;
                String date=r.optString("published_at","");
                if(!date.matches("[0-9]{4}-[0-9]{2}-[0-9]{2}T[0-9]{2}:[0-9]{2}:[0-9]{2}Z"))date="";
                list.add(new Release(id,tag,title,date,clean(r.optString("body",""),4000),manifest,apk));
            }
        }
        list.sort((a,b)->{int cmp=b.date.compareTo(a.date);return cmp==0?Long.compare(b.id,a.id):cmp;});
        return list;
    }
    private static byte[] bounded(InputStream in,int max)throws IOException{
        ByteArrayOutputStream out=new ByteArrayOutputStream();byte[] buf=new byte[8192];int n;
        while((n=in.read(buf))!=-1){if(out.size()+n>max)throw new IOException("Resposta excede limite");out.write(buf,0,n);}
        return out.toByteArray();
    }
    private JSONObject read(){
        try(FileInputStream in=cache.openRead()){
            JSONObject j=new JSONObject(new String(bounded(in,MAX_BYTES*(MAX_PAGES+1)+65536),StandardCharsets.UTF_8));
            if(j.getInt("schema")!=1)return empty();
            parse(j.getJSONArray("pages"));return j;
        }catch(IOException|JSONException|RuntimeException e){return empty();}
    }
    private static JSONObject empty(){
        try{return new JSONObject().put("schema",1).put("pages",new JSONArray()).put("synced",0).put("retryAfter",0).put("truncated",false);}
        catch(JSONException e){throw new IllegalStateException(e);}
    }
    private void save(JSONObject value)throws IOException{
        FileOutputStream out=cache.startWrite();
        try{out.write(value.toString().getBytes(StandardCharsets.UTF_8));cache.finishWrite(out);}
        catch(IOException|RuntimeException e){cache.failWrite(out);throw e;}
    }
    private Snapshot snapshot(JSONObject j,String status){
        try{return new Snapshot(parse(j.getJSONArray("pages")),j.optLong("synced",0),j.optLong("retryAfter",0),status,j.optBoolean("truncated",false));}
        catch(JSONException e){return new Snapshot(Collections.emptyList(),0,0,"Cache indisponível",false);}
    }
    public synchronized Snapshot cached(){return snapshot(read(),"Histórico local; verifique para atualizar");}
    /** Archived notes are presentation-only. The update resolver never reads this field. */
    public synchronized Snapshot history(){
        JSONObject j=read();
        try{
            JSONArray history=j.optJSONArray("history");
            if(history!=null)return new Snapshot(parse(history),j.optLong("synced",0),0,
                "Histórico local de versões conhecidas",j.optBoolean("historyTruncated",false));
        }catch(JSONException ignored){}
        return snapshot(j,"Histórico local de versões conhecidas");
    }
    private static void archiveHistory(JSONObject previous,JSONObject next)throws JSONException{
        Map<Long,Release> unique=new HashMap<>();
        JSONArray historical=previous.optJSONArray("history");
        if(historical!=null)try{for(Release r:parse(historical))unique.put(r.id,r);}catch(JSONException ignored){}
        for(Release r:parse(previous.getJSONArray("pages")))unique.put(r.id,r);
        for(Release r:parse(next.getJSONArray("pages")))unique.put(r.id,r);
        List<Release> ordered=new ArrayList<>(unique.values());
        ordered.sort((a,b)->{int cmp=b.date.compareTo(a.date);return cmp==0?Long.compare(b.id,a.id):cmp;});
        JSONArray pages=new JSONArray(),page=null;
        for(int i=0;i<Math.min(ordered.size(),PAGE_SIZE*MAX_PAGES);i++){
            if(i%PAGE_SIZE==0){page=new JSONArray();pages.put(new JSONObject().put("body",page));}
            Release r=ordered.get(i);
            page.put(new JSONObject().put("id",r.id).put("tag_name",r.tag).put("name",r.title)
                .put("published_at",r.date).put("body",r.notes).put("draft",false).put("prerelease",false)
                .put("assets",new JSONArray()));
        }
        next.put("history",pages).put("historyTruncated",ordered.size()>PAGE_SIZE*MAX_PAGES
            ||previous.optBoolean("historyTruncated",false)||previous.optBoolean("truncated",false)||next.optBoolean("truncated",false));
    }
    static long retryDelay(long now,String retry,String reset){
        long delay=60000L;
        if(retry!=null){
            try{delay=Math.max(delay,Math.min(DAY,Math.multiplyExact(Long.parseLong(retry.trim()),1000L)));}
            catch(ArithmeticException|NumberFormatException ignored){
                try{long until=java.time.ZonedDateTime.parse(retry.trim(),java.time.format.DateTimeFormatter.RFC_1123_DATE_TIME).toInstant().toEpochMilli();
                    delay=Math.max(delay,Math.min(DAY,Math.subtractExact(until,now)));
                }catch(java.time.DateTimeException|ArithmeticException invalid){}
            }
        }
        try{if(reset!=null)delay=Math.max(delay,Math.min(DAY,Math.subtractExact(Math.multiplyExact(Long.parseLong(reset.trim()),1000L),now)));}
        catch(ArithmeticException|NumberFormatException ignored){}
        return delay;
    }
    public synchronized Snapshot check(boolean manual){
        JSONObject previous=read();long now=clock.getAsLong();
        if(previous.optLong("retryAfter",0)>now)return snapshot(previous,"Limite de consultas; tente novamente mais tarde");
        if(previous.optLong("synced",0)>0&&previous.optLong("synced",0)<=now&&previous.optLong("synced",0)>now-(manual?30000L:DAY))return snapshot(previous,"Consulta recente");
        try{
            JSONArray old=previous.getJSONArray("pages"),pages=new JSONArray();boolean truncated=false;
            for(int p=0;p<MAX_PAGES;p++){
                URL url=new URL(API+"?per_page="+PAGE_SIZE+"&page="+(p+1));
                HttpURLConnection connection=transport.open(url);
                try{
                    connection.setInstanceFollowRedirects(false);connection.setConnectTimeout(12000);connection.setReadTimeout(15000);
                    connection.setRequestProperty("Accept","application/vnd.github+json");
                    connection.setRequestProperty("User-Agent","Terminal-Elite");
                    connection.setRequestProperty("X-GitHub-Api-Version","2022-11-28");
                    JSONObject prior=p<old.length()?old.getJSONObject(p):null;
                    if(prior!=null&&!prior.optString("etag").isEmpty())connection.setRequestProperty("If-None-Match",prior.getString("etag"));
                    int code=connection.getResponseCode();
                    if(code==403||code==429){
                        long delay=retryDelay(now,connection.getHeaderField("Retry-After"),connection.getHeaderField("X-RateLimit-Reset"));
                        previous.put("retryAfter",now+delay);save(previous);return snapshot(previous,"Limite de consultas do GitHub");
                    }
                    JSONObject page;
                    if(code==304&&prior!=null)page=prior;
                    else{
                        if(code!=200)throw new IOException("GitHub HTTP "+code);
                        JSONArray data;
                        try(InputStream in=connection.getInputStream()){data=new JSONArray(new String(bounded(in,MAX_BYTES),StandardCharsets.UTF_8));}
                        String etag=connection.getHeaderField("ETag");
                        if(etag==null||etag.length()>512||etag.contains("\n")||etag.contains("\r"))etag="";
                        page=new JSONObject().put("body",data).put("etag",etag);
                    }
                    pages.put(page);
                    if(page.getJSONArray("body").length()<PAGE_SIZE)break;
                    if(p==MAX_PAGES-1)truncated=true;
                }finally{connection.disconnect();}
            }
            parse(pages);
            JSONObject next=new JSONObject().put("schema",1).put("pages",pages).put("synced",clock.getAsLong()).put("retryAfter",0).put("truncated",truncated);
            archiveHistory(previous,next);
            save(next);return snapshot(next,"Consulta oficial concluída");
        }catch(IOException|JSONException|RuntimeException e){return snapshot(previous,"Não foi possível consultar o GitHub; histórico local preservado");}
    }
}
