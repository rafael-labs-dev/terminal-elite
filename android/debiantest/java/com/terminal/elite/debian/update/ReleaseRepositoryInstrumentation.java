package com.terminal.elite.debian.update;
import android.app.*;
import android.content.*;
import android.os.Bundle;
import java.io.*;
import java.nio.file.*;
import java.nio.charset.StandardCharsets;
import org.json.*;
import java.util.*;

public final class ReleaseRepositoryInstrumentation extends Instrumentation {
    @Override public void onCreate(Bundle b){super.onCreate(b);start();}
    private static void check(boolean ok,String m)throws IOException{if(!ok)throw new IOException(m);}
    private static JSONObject release(long id,String tag,boolean draft,boolean pre)throws JSONException{
        JSONArray assets=new JSONArray();
        for(String n:new String[]{"terminal-elite-release.json","Terminal-Elite.apk"})
            assets.put(new JSONObject().put("name",n).put("size",1024).put("state","uploaded").put("browser_download_url",ReleaseRepository.assetUrl(tag,n)));
        return new JSONObject().put("id",id).put("draft",draft).put("prerelease",pre)
            .put("tag_name",tag).put("name","Versão "+tag).put("published_at","2026-12-01T12:00:00Z").put("body","Correções\nTeste\u202e\u0001").put("assets",assets);
    }
    private static void invalid(JSONObject j,String field,Object value)throws Exception{
        JSONObject copy=new JSONObject(j.toString());copy.put(field,value);
        boolean denied=false;try{ReleaseManifest.parse(copy.toString(),1034,34,1);}catch(IOException expected){denied=true;}
        check(denied,"Accepted "+field);
    }
    @Override public void onStart(){
        Bundle out=new Bundle();int code=Activity.RESULT_CANCELED;Path fixture=null;
        try{
            Context c=getTargetContext();check("com.terminal.elite.debian.audit".equals(c.getPackageName()),"Audit only");
            JSONObject j=new JSONObject().put("schema",1).put("packageName",ReleaseManifest.PACKAGE).put("sharedUserId",ReleaseManifest.PACKAGE)
                .put("certificateSha256",ReleaseManifest.CERTIFICATE).put("abi","arm64-v8a").put("versionCode",1035).put("versionName","1.0.1")
                .put("minSdk",29).put("environmentSchema",1).put("minSourceVersionCode",1033).put("size",1024).put("sha256",String.join("",Collections.nCopies(64,"a")));
            check(ReleaseManifest.parse(j.toString(),1034,34,1).versionCode==1035,"Valid manifest refused");
            invalid(j,"packageName","com.terminal.elite.debian.audit");invalid(j,"sharedUserId","wrong");invalid(j,"certificateSha256","wrong");
            invalid(j,"abi","x86_64");invalid(j,"versionCode",1034);invalid(j,"versionCode",1035.1);invalid(j,"minSdk",35);invalid(j,"minSourceVersionCode",1035);
            invalid(j,"environmentSchema",2);invalid(j,"size",0);invalid(j,"sha256","wrong");
            out.putString("manifest","ELITE_RELEASE_MANIFEST_11_NEGATIVE_OK");
            JSONObject stable=release(1,"v1",false,false),draft=release(2,"v2",true,false),pre=release(3,"v3",false,true),bad=release(4,"v4",false,false);
            bad.getJSONArray("assets").getJSONObject(0).put("browser_download_url","https://example.org/manifest");
            JSONArray pages=new JSONArray().put(new JSONObject().put("body",new JSONArray().put(stable).put(draft).put(pre)))
                .put(new JSONObject().put("body",new JSONArray().put(stable).put(bad)));
            List<ReleaseRepository.Release> r=ReleaseRepository.parse(pages);
            check(r.size()==2&&r.get(0).id==4&&r.get(0).manifestUrl==null&&r.get(1).id==1&&r.get(1).manifestUrl!=null,"Stable filtering/dedup/URL check");
            check(!r.get(1).notes.contains("\u202e")&&!r.get(1).notes.contains("\u0001"),"Unsafe notes");
            out.putString("parse","ELITE_STABLE_RELEASE_HISTORY_FILTER_AND_ORIGIN_OK");
            fixture=Files.createTempDirectory(c.getCacheDir().toPath(),"release-fixture-");
            final File dir=fixture.toFile();
            Context isolated=new ContextWrapper(c){@Override public File getFilesDir(){return dir;}};
            ReleaseRepository repository=new ReleaseRepository(isolated);
            check(repository.cached().synced==0,"Cache unexpectedly exists");
            ReleaseRepository.Snapshot fetched=repository.check(true);
            ReleaseRepository.Snapshot cache=new ReleaseRepository(isolated).cached();
            if(fetched.synced>0&&fetched.status.equals("Consulta oficial concluída")){
                check(cache.synced==fetched.synced&&cache.releases.size()==fetched.releases.size(),"Cache restart mismatch");
                check(repository.check(false).status.equals("Consulta recente"),"Freshness throttle failed");
                out.putString("network","ELITE_OFFICIAL_GITHUB_HTTPS_OK");
            }else if(fetched.retryAfter>System.currentTimeMillis()){
                check(cache.retryAfter==fetched.retryAfter,"Rate limit not persisted");
                check(repository.check(true).retryAfter==fetched.retryAfter,"Retry limit bypassed");
                out.putString("network","ELITE_REAL_GITHUB_RATE_LIMIT_PERSISTED_OK");
            }else throw new IOException("Official query failed without backoff: "+fetched.status);
            out.putString("releases",Integer.toString(fetched.releases.size()));
            Path cachePath=fixture.resolve("elite-release-cache-v1.json");
            long now=System.currentTimeMillis();
            JSONObject seeded=new JSONObject().put("schema",1).put("pages",pages).put("synced",now).put("retryAfter",now+60000).put("truncated",false);
            Files.write(cachePath,seeded.toString().getBytes(StandardCharsets.UTF_8));
            ReleaseRepository.Snapshot saved=new ReleaseRepository(isolated).cached();
            check(saved.releases.size()==2&&saved.synced==now,"History cache missing");
            ReleaseRepository.Snapshot blocked=new ReleaseRepository(isolated).check(true);
            check(blocked.releases.size()==2&&blocked.retryAfter==now+60000,"Rate limit destroyed cache");
            out.putString("history","ELITE_PERSISTENT_HISTORY_AND_BACKOFF_OK");
            Files.write(cachePath,"broken".getBytes(StandardCharsets.UTF_8));
            check(new ReleaseRepository(isolated).cached().synced==0,"Corrupt cache trusted");
            out.putString("cache","ELITE_CORRUPT_CACHE_REJECTED_OK");
            code=Activity.RESULT_OK;
        }catch(Exception|AssertionError e){out.putString("failure",e.toString());}
        finally{if(fixture!=null)try{
            try(java.util.stream.Stream<Path> files=Files.list(fixture)){for(Iterator<Path> it=files.iterator();it.hasNext();)Files.delete(it.next());}
            Files.delete(fixture);
        }catch(IOException e){code=Activity.RESULT_CANCELED;}}
        finish(code,out);
    }
}
