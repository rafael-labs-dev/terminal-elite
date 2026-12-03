package com.terminal.elite.debian.update;

import android.app.Activity;
import android.app.Instrumentation;
import android.content.Context;
import android.content.ContextWrapper;
import android.os.Bundle;
import java.io.*;
import java.net.*;
import java.nio.charset.StandardCharsets;
import java.nio.file.*;
import java.util.*;
import java.time.*;
import java.time.format.DateTimeFormatter;
import org.json.*;

/** Deterministic HTTP response fixtures; no network, no installation and no
 * changes to the application's official HTTPS endpoint or verification gate. */
public final class ReleaseProtocolInstrumentation extends Instrumentation {
    @Override public void onCreate(Bundle b){super.onCreate(b);start();}
    private static void check(boolean ok,String message)throws IOException{if(!ok)throw new IOException(message);}
    private static final class Response extends HttpURLConnection {
        private final int code;private final String body;private final Map<String,String> headers;
        final String expectedEtag;boolean closed;
        Response(URL u,int code,String body,String etag,Map<String,String> headers){
            super(u);this.code=code;this.body=body;expectedEtag=etag;this.headers=headers;
        }
        @Override public int getResponseCode()throws IOException{
            check(!getInstanceFollowRedirects(),"Automatic redirect enabled");
            check(Objects.equals(expectedEtag,getRequestProperty("If-None-Match")),"ETag mismatch");
            check(getConnectTimeout()==12000&&getReadTimeout()==15000,"Timeout mismatch");
            return code;
        }
        @Override public String getHeaderField(String key){return headers.get(key);}
        @Override public InputStream getInputStream(){return new ByteArrayInputStream(body.getBytes(StandardCharsets.UTF_8));}
        @Override public void connect(){}
        @Override public void disconnect(){closed=true;}
        @Override public boolean usingProxy(){return false;}
    }
    private static JSONArray releases(int first,int count)throws JSONException{
        JSONArray page=new JSONArray();
        for(int i=first;i<first+count;i++)page.put(new JSONObject().put("id",i).put("tag_name","v"+i)
            .put("draft",false).put("prerelease",false).put("name","Versão "+i)
            .put("published_at","2026-12-01T12:00:00Z").put("body","## Segurança\nCorreção real de teste").put("assets",new JSONArray()));
        return page;
    }
    @Override public void onStart(){
        Bundle out=new Bundle();int status=Activity.RESULT_CANCELED;Path fixture=null;
        try{
            Context real=getTargetContext();
            check(real.getPackageName().equals("com.terminal.elite.debian.audit"),"Audit only");
            fixture=Files.createTempDirectory(real.getCacheDir().toPath(),"release-protocol-fixture-");
            final File dir=fixture.toFile();
            Context c=new ContextWrapper(real){@Override public File getFilesDir(){return dir;}};
            final long[] now={1796256000000L};final int[] phase={0},calls={0};
            List<Response> seen=new ArrayList<>();
            ReleaseRepository.Transport transport=url->{
                check(url.toString().startsWith(ReleaseRepository.API+"?per_page=20&page="),"Unexpected endpoint");
                int page=Integer.parseInt(url.toString().substring(url.toString().lastIndexOf('=')+1));
                calls[0]++;
                if(phase[0]==2)throw new IOException("Offline fixture");
                Response response;
                if(phase[0]==0)response=new Response(url,200,(page==1?toJson(1,20):toJson(21,2)),null,Collections.singletonMap("ETag","\"p"+page+"\""));
                else if(phase[0]==1)response=new Response(url,304,"","\"p"+page+"\"",Collections.emptyMap());
                else if(phase[0]==3)response=new Response(url,429,"","\"p"+page+"\"",Collections.singletonMap("Retry-After","120"));
                else if(phase[0]==4)response=new Response(url,403,"","\"p"+page+"\"",Collections.singletonMap("Retry-After",DateTimeFormatter.RFC_1123_DATE_TIME.format(Instant.ofEpochMilli(now[0]+180000).atZone(ZoneOffset.UTC))));
                else response=new Response(url,302,"","\"p"+page+"\"",Collections.emptyMap());
                seen.add(response);return response;
            };
            ReleaseRepository r=new ReleaseRepository(c,transport,()->now[0]);
            ReleaseRepository.Snapshot first=r.check(true);
            check(first.releases.size()==22&&calls[0]==2&&!first.truncated,"Pagination failed");
            check(first.releases.get(0).id==22,"Ordering failed");
            phase[0]=1;now[0]+=31000;
            ReleaseRepository.Snapshot cached=r.check(true);
            check(cached.releases.size()==22&&calls[0]==4&&cached.synced==now[0],"304 cache failed");
            out.putString("pagination","ELITE_HTTP_FIXTURE_PAGINATION_ETAG_304_OK");
            phase[0]=2;now[0]+=31000;
            ReleaseRepository.Snapshot offline=r.check(true);
            check(offline.releases.size()==22&&offline.synced==cached.synced&&offline.status.startsWith("Não foi possível"),"Offline cache lost");
            phase[0]=3;ReleaseRepository.Snapshot limited=r.check(true);
            check(limited.retryAfter==now[0]+120000&&limited.releases.size()==22,"429 backoff failed");
            int before=calls[0];
            ReleaseRepository reopened=new ReleaseRepository(c,transport,()->now[0]);
            check(reopened.check(true).retryAfter==limited.retryAfter&&calls[0]==before,"Backoff not durable");
            now[0]+=121000;phase[0]=4;
            ReleaseRepository.Snapshot date=reopened.check(true);
            check(date.retryAfter==now[0]+180000&&date.releases.size()==22,"403 HTTP-date failed");
            now[0]+=181000;phase[0]=5;
            check(reopened.check(true).synced==cached.synced,"Redirect changed cache");
            check(seen.stream().allMatch(x->x.closed),"Connection leaked");
            check(ReleaseRepository.retryDelay(now[0],"invalid",null)==60000,"Invalid header");
            check(ReleaseRepository.retryDelay(now[0],"999999999999999999999",null)==60000,"Overflow header");
            out.putString("backoff","ELITE_HTTP_FIXTURE_OFFLINE_429_403_DATE_REDIRECT_OK");
            String notes=ReleaseRepository.formattedNotes("## Novidades\n- A\n## Melhorias\n- B\n## Correções\n- C\n## Segurança\n- D\n## Evolução do motor\n- E");
            for(String name:new String[]{"Novidades","Melhorias","Correções","Segurança","Evolução do motor"})check(notes.contains(name+":"),"Category missing");
            check(notes.contains("- A")&&notes.contains("- E"),"Notes lost");
            out.putString("notes","ELITE_RELEASE_EXPLICIT_CATEGORIES_OK");
            status=Activity.RESULT_OK;
        }catch(Exception|AssertionError e){out.putString("failure",e.toString());}
        finally{if(fixture!=null)try{
            try(DirectoryStream<Path> entries=Files.newDirectoryStream(fixture)){for(Path file:entries)Files.delete(file);}
            Files.delete(fixture);
        }catch(IOException e){status=Activity.RESULT_CANCELED;}}
        finish(status,out);
    }
    private static String toJson(int first,int count)throws IOException{
        try{return releases(first,count).toString();}catch(JSONException e){throw new IOException(e);}
    }
}
