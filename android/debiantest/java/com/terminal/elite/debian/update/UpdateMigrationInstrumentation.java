package com.terminal.elite.debian.update;

import android.app.Activity;
import android.app.Instrumentation;
import android.content.Context;
import android.content.ContextWrapper;
import android.content.pm.ApplicationInfo;
import android.os.Bundle;
import com.terminal.elite.debian.DebianEnvironment;
import java.io.*;
import java.nio.charset.StandardCharsets;
import java.nio.file.*;
import java.nio.file.attribute.BasicFileAttributes;
import java.util.Arrays;
import org.json.*;

public final class UpdateMigrationInstrumentation extends Instrumentation {
    @Override public void onCreate(Bundle b){super.onCreate(b);start();}
    private static void check(boolean ok,String msg)throws IOException{if(!ok)throw new IOException(msg);}
    private interface Action{void run()throws Exception;}
    private static void reject(Action action)throws Exception{
        try{action.run();}catch(IOException expected){return;}
        throw new IOException("Unsafe operation accepted");
    }
    @Override public void onStart(){
        Bundle out=new Bundle();int result=Activity.RESULT_CANCELED;Path fixture=null;
        try{
            Context real=getTargetContext();
            check("com.terminal.elite.debian.audit".equals(real.getPackageName()),"Audit only");
            fixture=Files.createTempDirectory(real.getCacheDir().getCanonicalFile().toPath(),"update-backup-proof-");
            final Path data=fixture;
            final File files=Files.createDirectory(data.resolve("files")).toFile(),cache=Files.createDirectory(data.resolve("cache")).toFile();
            Context c=new ContextWrapper(real){
                @Override public File getFilesDir(){return files;}
                @Override public File getCacheDir(){return cache;}
                @Override public ApplicationInfo getApplicationInfo(){
                    ApplicationInfo info=new ApplicationInfo(real.getApplicationInfo());
                    info.dataDir=data.toString();return info;
                }
            };
            DebianEnvironment env=DebianEnvironment.prepare(c);
            Path project=env.home().toPath().resolve("fixture-project.txt");
            byte[] content="SYNTHETIC_PROJECT_DATA".getBytes(StandardCharsets.US_ASCII);
            Files.write(project,content,StandardOpenOption.CREATE_NEW);
            Path prefs=Files.createDirectory(data.resolve("shared_prefs")).resolve("elite-terminal-appearance.xml");
            byte[] settings="<map><int name=\"font\" value=\"19\"/></map>".getBytes(StandardCharsets.UTF_8);
            Files.write(prefs,settings,StandardOpenOption.CREATE_NEW);
            JSONObject tx=UpdateMigration.begin(c,1,2,"0.2-fixture","Correções");
            check("prepared".equals(UpdateMigration.read(c).getString("phase")),"Journal not persisted");
            UpdateMigration.verify(c,tx);
            reject(()->UpdateMigration.begin(c,1,3,"0.3-fixture",""));
            out.putString("backup","ELITE_UPDATE_PRIVATE_BACKUP_JOURNAL_AND_DUPLICATE_GUARD_OK");
            Path restored=UpdateMigration.recoverCopies(c,tx);
            JSONArray entries=tx.getJSONArray("entries");
            Path copiedPrefs=null;
            for(int i=0;i<entries.length();i++){
                JSONObject item=entries.getJSONObject(i);
                Path file=restored.resolve(item.getString("file"));
                check((android.system.Os.stat(file.toString()).st_mode&0777)==0600,"Insecure backup permissions");
                if(item.getString("path").equals("shared_prefs/elite-terminal-appearance.xml"))copiedPrefs=file;
            }
            check(copiedPrefs!=null&&Arrays.equals(settings,Files.readAllBytes(copiedPrefs)),"Recovery copy mismatch");
            Files.write(prefs,"changed".getBytes(StandardCharsets.US_ASCII));
            reject(()->UpdateMigration.verify(c,tx));
            UpdateMigration.verifyBackup(c,tx);
            check(Files.readAllBytes(prefs).length==7&&Arrays.equals(content,Files.readAllBytes(project)),"Original data overwritten");
            out.putString("recovery","ELITE_UPDATE_INERT_RECOVERY_AND_DIVERGENCE_GUARD_OK");
            Files.write(prefs,settings);
            Path backup=UpdateMigration.directory(c).resolve(tx.getString("backup"));
            Path metadata=backup.resolve("metadata-0");
            byte[] original=Files.readAllBytes(metadata);Files.write(metadata,new byte[]{0});
            reject(()->UpdateMigration.recoverCopies(c,tx));Files.write(metadata,original);
            JSONObject traversal=new JSONObject(tx.toString()).put("backup","../");
            reject(()->UpdateMigration.verifyBackup(c,traversal));
            UpdateMigration.phase(c,tx,"submitted",-1);
            reject(()->UpdateMigration.installed(c,1));
            check(UpdateMigration.installed(c,2)!=null,"Target rejected");
            UpdateMigration.phase(c,tx,"complete",-1);
            check(UpdateMigration.installed(c,2)==null,"Completed transaction replayed");
            check(!UpdateInstaller.available(real),"Non-production installer eligibility accepted");
            out.putString("negative","ELITE_UPDATE_CORRUPTION_TRAVERSAL_VERSION_REPLAY_AND_GATE_OK");
            result=Activity.RESULT_OK;
        }catch(Exception|AssertionError|LinkageError e){out.putString("failure",e.toString());}
        finally{
            if(fixture!=null)try{
                Files.walkFileTree(fixture,new SimpleFileVisitor<Path>(){
                    @Override public FileVisitResult visitFile(Path p,BasicFileAttributes a)throws IOException{Files.delete(p);return FileVisitResult.CONTINUE;}
                    @Override public FileVisitResult postVisitDirectory(Path p,IOException error)throws IOException{if(error!=null)throw error;Files.delete(p);return FileVisitResult.CONTINUE;}
                });
            }catch(IOException e){result=Activity.RESULT_CANCELED;out.putString("cleanup","Fixture cleanup failed");}
        }
        finish(result,out);
    }
}
