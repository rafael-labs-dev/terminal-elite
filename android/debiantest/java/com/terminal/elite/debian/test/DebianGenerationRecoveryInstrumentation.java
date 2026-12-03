package com.terminal.elite.debian.test;
import android.app.*;
import android.content.*;
import android.os.Bundle;
import com.terminal.elite.debian.*;
import java.io.*;
import java.nio.charset.StandardCharsets;
import java.nio.file.*;
import java.nio.file.attribute.BasicFileAttributes;
import java.util.Arrays;

/** Fresh generation in a private fixture, never the active environment. */
public final class DebianGenerationRecoveryInstrumentation extends Instrumentation {
    @Override public void onCreate(Bundle b){super.onCreate(b);start();}
    private static void check(boolean b,String msg)throws IOException{if(!b)throw new IOException(msg);}
    private static void reject(Context c)throws Exception{
        try{DebianEnvironment.prepare(c);}catch(IOException expected){return;}
        throw new IOException("Invalid generation accepted");
    }
    @Override public void onStart(){
        Bundle out=new Bundle();int result=Activity.RESULT_CANCELED;Path fixture=null;String phase="prepare";
        try{
            Context real=getTargetContext();
            check("com.terminal.elite.debian.audit".equals(real.getPackageName()),"Audit only");
            fixture=Files.createTempDirectory(real.getCacheDir().getCanonicalFile().toPath(),"elite-generation-proof-");
            final File files=Files.createDirectory(fixture.resolve("files")).toFile(),cache=Files.createDirectory(fixture.resolve("cache")).toFile();
            Context isolated=new ContextWrapper(real){
                @Override public File getFilesDir(){return files;}
                @Override public File getCacheDir(){return cache;}
            };
            Path oldHome=Files.createDirectory(files.toPath().resolve("home"));
            Path oldUsr=Files.createDirectory(files.toPath().resolve("usr"));
            Path secret=oldHome.resolve(".fixture-key"),legacy=oldUsr.resolve("fixture-binary"),profile=oldHome.resolve(".bashrc");
            byte[] old="DISPOSABLE_LEGACY_DATA".getBytes(StandardCharsets.US_ASCII);
            Files.write(secret,old);Files.write(legacy,old);Files.write(profile,"exit 77\n".getBytes(StandardCharsets.US_ASCII));
            Path base=Files.createDirectory(files.toPath().resolve("elite-debian-v1"));
            Path staging=Files.createDirectory(base.resolve("staging-interrupted-fixture"));
            Path partial=staging.resolve("partial");Files.write(partial,old);
            phase="legacy backup";
            Path project=Files.createDirectory(oldHome.resolve("Projeto com espaços e ç"));
            Path large=project.resolve("payload.bin");
            byte[] chunk=new byte[65536];new java.util.Random(2026).nextBytes(chunk);
            try(OutputStream os=Files.newOutputStream(large)){for(int i=0;i<128;i++)os.write(chunk);}
            android.system.Os.chmod(secret.toString(),0600);
            android.system.Os.chmod(legacy.toString(),0700);
            Path link=oldHome.resolve("fixture-link");
            Files.createSymbolicLink(link,Paths.get("../usr/fixture-binary"));
            check(DebianEnvironment.needsLegacyConsent(isolated),"Missing legacy consent gate");
            reject(isolated);check(!Files.exists(base.resolve("active")),"Activated without backup");
            Path backup=DebianEnvironment.backupLegacy(isolated).toPath();
            check(backup.equals(DebianEnvironment.backupLegacy(isolated).toPath()),"Backup not idempotent");
            check(Arrays.equals(old,Files.readAllBytes(backup.resolve("data/home/.fixture-key"))),"Hidden file lost");
            check(Arrays.equals(Files.readAllBytes(large),Files.readAllBytes(backup.resolve("data/home/Projeto com espaços e ç/payload.bin"))),"Large file changed");
            check(!Files.exists(backup.resolve("data/home/fixture-link"),LinkOption.NOFOLLOW_LINKS),"Link materialized");
            String manifest=new String(Files.readAllBytes(backup.resolve("manifest.json")),StandardCharsets.UTF_8);
            org.json.JSONArray entries=new org.json.JSONObject(manifest).getJSONArray("entries");
            boolean recordedLink=false;
            for(int i=0;i<entries.length();i++){
                org.json.JSONObject e=entries.getJSONObject(i);
                if(e.getString("path").equals("home/fixture-link"))
                    recordedLink=e.getString("kind").equals("link")
                        &&e.getString("target").equals("../usr/fixture-binary");
            }
            check(recordedLink,"Link metadata missing");
            check((android.system.Os.stat(backup.resolve("data/usr/fixture-binary").toString()).st_mode&0777)==0600,"Backup executable");
            Path backupFile=backup.resolve("data/home/.fixture-key");
            Files.write(backupFile,new byte[]{1});reject(isolated);
            check(!Files.exists(base.resolve("active"))&&Arrays.equals(old,Files.readAllBytes(secret)),"Corrupt backup changed origin");
            Path damaged=base.resolve("fixture-damaged-backup");Files.move(backup,damaged);
            backup=DebianEnvironment.backupLegacy(isolated).toPath();
            check(Files.exists(damaged.resolve("manifest.json")),"Old backup overwritten");
            out.putString("backup","ELITE_LEGACY_BACKUP_VERIFIED_INERT_FAIL_CLOSED_OK");
            phase="interrupted provision";
            boolean interrupted=false;
            try{DebianEnvironment.prepare(isolated,(done,detail)->{
                if(done==2)throw new IllegalStateException("Controlled audit interruption before extraction");
            });}catch(IllegalStateException expected){interrupted=true;}
            check(interrupted&&!Files.exists(base.resolve("active"))&&DebianEnvironment.interruptedPreparation(isolated),"Interrupted preparation became active");
            Path journal=base.resolve("provision-state.json");
            org.json.JSONObject failed=new org.json.JSONObject(new String(Files.readAllBytes(journal),StandardCharsets.UTF_8));
            check(failed.getInt("completed")==2&&failed.getString("state").equals("failed"),"Failure milestone not persisted");
            check((android.system.Os.stat(journal.toString()).st_mode&0777)==0600,"Journal not private");
            check(Arrays.equals(old,Files.readAllBytes(secret))&&Arrays.equals(old,Files.readAllBytes(partial)),"Interruption damaged origin");
            out.putString("interruption","ELITE_PROVISION_INTERRUPTION_JOURNAL_OK");
            phase="fresh";
            java.util.List<Integer> steps=new java.util.ArrayList<>();
            DebianEnvironment env=DebianEnvironment.prepare(isolated,(done,detail)->{
                if(steps.isEmpty()||steps.get(steps.size()-1)!=done)steps.add(done);
            });
            check(steps.equals(Arrays.asList(0,1,2,3,4,5)),"Progress not derived from real milestones");
            org.json.JSONObject finished=new org.json.JSONObject(new String(Files.readAllBytes(journal),StandardCharsets.UTF_8));
            check(finished.getInt("completed")==5&&finished.getString("state").equals("ready"),"Completion not persisted");
            check(!DebianEnvironment.interruptedPreparation(isolated),"Ready generation considered interrupted");
            out.putString("journal","ELITE_PROVISION_REAL_MILESTONES_AND_RETRY_OK");
            check(Arrays.equals(old,Files.readAllBytes(secret))&&Arrays.equals(old,Files.readAllBytes(legacy))&&Arrays.equals(old,Files.readAllBytes(partial)),"Legacy or staging changed");
            check(!Files.exists(env.home().toPath().resolve(".fixture-key")),"Unexpected legacy import");
            Path personal=env.home().toPath().resolve("fixture-project.txt");Files.write(personal,old);
            Path ready=base.resolve("active/ready");byte[] marker=Files.readAllBytes(ready);
            check(!DebianEnvironment.needsLegacyConsent(isolated),"Consent repeated after activation");
            check(new String(marker,StandardCharsets.US_ASCII).endsWith("security-20261202\n"),"Missing security generation marker");
            check(!Files.exists(env.root().toPath().resolve("usr/bin/newuidmap"))&&!Files.exists(env.root().toPath().resolve("usr/bin/newgidmap")),"Unexpected user namespace helpers");
            out.putString("security","ELITE_OFFLINE_SECURITY_GENERATION_AND_CONSENT_GATE_OK");
            out.putString("fresh","ELITE_GENERATION_LEGACY_AND_STAGING_PRESERVED_OK");
            phase="corruption";
            Files.write(ready,new byte[]{0});
            reject(isolated);
            check(Arrays.equals(old,Files.readAllBytes(personal))&&Arrays.equals(old,Files.readAllBytes(secret)),"Corruption handling lost data");
            Files.write(ready,marker);
            phase="symbolic marker";
            Path saved=ready.resolveSibling("fixture-ready-original");Files.move(ready,saved);
            Files.createSymbolicLink(ready,saved.getFileName());reject(isolated);
            check(Files.isSymbolicLink(ready)&&Arrays.equals(marker,Files.readAllBytes(saved)),"Symbolic marker altered");
            Files.delete(ready);Files.move(saved,ready);
            phase="repeat";
            DebianEnvironment a=DebianEnvironment.prepare(isolated),b=DebianEnvironment.prepare(isolated);
            check(a.root().equals(b.root())&&Arrays.equals(old,Files.readAllBytes(personal))&&Arrays.equals(old,Files.readAllBytes(secret))&&Arrays.equals(old,Files.readAllBytes(partial)),"Repeated preparation changed data");
            check(Arrays.equals("exit 77\n".getBytes(StandardCharsets.US_ASCII),Files.readAllBytes(profile)),"Legacy profile changed");
            out.putString("recovery","ELITE_GENERATION_FAIL_CLOSED_IDEMPOTENT_OK");
            result=Activity.RESULT_OK;
        }catch(Exception|AssertionError e){out.putString("failure",phase+": "+e);}
        finally{
            if(fixture!=null)try{
                // No FOLLOW_LINKS: delete exclusively this newly created fixture.
                Files.walkFileTree(fixture,new SimpleFileVisitor<Path>(){
                    @Override public FileVisitResult visitFile(Path p,BasicFileAttributes a)throws IOException{Files.delete(p);return FileVisitResult.CONTINUE;}
                    @Override public FileVisitResult postVisitDirectory(Path p,IOException e)throws IOException{if(e!=null)throw e;Files.delete(p);return FileVisitResult.CONTINUE;}
                });
            }catch(IOException e){out.putString("cleanup","Fixture cleanup failed");result=Activity.RESULT_CANCELED;}
        }
        finish(result,out);
    }
}
