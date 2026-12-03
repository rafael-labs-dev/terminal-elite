package com.terminal.elite.debian.test;

import android.app.Activity;
import android.app.Instrumentation;
import android.content.Context;
import android.os.Bundle;
import com.terminal.elite.debian.DebianEnvironment;
import com.terminal.elite.debian.DebianAccount;
import java.io.IOException;
import java.nio.file.*;
import java.nio.charset.StandardCharsets;
import java.util.Arrays;
import java.util.UUID;

public final class DebianAccountRecoveryInstrumentation extends Instrumentation {
    private String mode;
    @Override public void onCreate(Bundle b){super.onCreate(b);mode=b.getString("mode","ordinary");start();}
    private void interruptedFixture(Context c,DebianEnvironment env,DebianAccount a,char[] password)throws Exception{
        String name="eliterecovery";
        Path home=env.root().toPath().resolve("home/"+name);
        Path backup=env.root().toPath().resolve("home/.elite-recovery-fixture");
        Path passwd=env.root().toPath().resolve("etc/passwd");
        if("interrupt".equals(mode)){
            check(a.current()==null&&a.pendingName().isEmpty()&&!Files.exists(backup),"Fixture not clean");
            a.apply(name,password,false,false,true,true,(n,t)->{
                if(n!=1)return;
                try{
                    Files.write(home.resolve("preserve.txt"),"RECOVERY_DATA".getBytes(StandardCharsets.US_ASCII));
                    Files.move(home,backup,StandardCopyOption.ATOMIC_MOVE);
                    Bundle state=new Bundle();state.putString("stream","ELITE_ACCOUNT_INTERRUPTION_READY pid="+android.os.Process.myPid()+"\n");
                    sendStatus(1,state);
                    // Wait for the external test runner to terminate this process.
                    Thread.sleep(60000);
                    throw new IllegalStateException("Expected external process interruption");
                }catch(IOException e){throw new IllegalStateException(e);}
                catch(InterruptedException e){Thread.currentThread().interrupt();throw new IllegalStateException(e);}
            });
            throw new IOException("Unexpected completion");
        }
        check("resume".equals(mode)&&a.current()==null&&a.pendingName().equals(name)&&records(passwd,name)==1&&!Files.exists(home),"Partial state unavailable");
        check("RECOVERY_DATA".equals(new String(Files.readAllBytes(backup.resolve("preserve.txt")),StandardCharsets.US_ASCII)),"Preserved fixture missing");
        DebianAccount.Profile p=a.apply(name,password,false,false,true,true,(n,t)->{});
        check(p!=null&&p.name.equals(name)&&records(passwd,name)==1&&Files.isDirectory(home)&&a.pendingName().isEmpty(),"Account recovery failed");
        check("RECOVERY_DATA".equals(new String(Files.readAllBytes(backup.resolve("preserve.txt")),StandardCharsets.US_ASCII)),"Prior fixture changed");
    }
    private void policyFixture(DebianEnvironment env,DebianAccount a,char[] password)throws Exception{
        String name="elitepolicy";
        Path home=env.root().toPath().resolve("home/"+name);
        Path rule=env.root().toPath().resolve("etc/sudoers.d/90-terminal-elite");
        Path data=home.resolve("policy-data.txt");
        if("policy-interrupt".equals(mode)){
            check(a.current()==null,"Fixture not clean");
            DebianAccount.Profile p=a.apply(name,password,true,true,true,true,(n,t)->{});
            check(p.admin&&p.passwordless,"Initial policy mismatch");
            Files.write(data,"POLICY_DATA".getBytes(StandardCharsets.US_ASCII));
            byte[] previous=Files.readAllBytes(rule);
            boolean failed=false;
            try{a.apply(name,password,false,false,true,true,(n,t)->{if(n==3)throw new IllegalStateException("TEST_FAILURE");});}
            catch(IOException e){failed=true;}
            check(failed&&a.current().admin&&a.current().passwordless&&Arrays.equals(previous,Files.readAllBytes(rule)),"Synchronous policy rollback failed");
            Bundle ok=new Bundle();ok.putString("stream","ELITE_POLICY_SYNCHRONOUS_ROLLBACK_OK\n");sendStatus(1,ok);
            a.apply(name,password,false,false,true,true,(n,t)->{
                if(n!=3)return;
                try{
                    check(!Files.exists(rule),"Revocation not applied");
                    Bundle state=new Bundle();state.putString("stream","ELITE_POLICY_INTERRUPTION_READY pid="+android.os.Process.myPid()+"\n");sendStatus(1,state);
                    Thread.sleep(60000);throw new IllegalStateException("Expected process interruption");
                }catch(IOException e){throw new IllegalStateException(e);}
                catch(InterruptedException e){Thread.currentThread().interrupt();throw new IllegalStateException(e);}
            });
            throw new IOException("Unexpected completion");
        }
        check("policy-resume".equals(mode),"Unexpected mode");
        boolean pending=false;try{a.current();}catch(IOException e){pending=true;}
        check(pending&&!Files.exists(rule),"Interrupted policy not detected");
        a.recoverAdministrativePolicy();
        DebianAccount.Profile recovered=a.current();
        check(recovered!=null&&recovered.name.equals(name)&&recovered.admin&&recovered.passwordless,"Previous policy not recovered");
        check(new String(Files.readAllBytes(rule),StandardCharsets.US_ASCII).contains("NOPASSWD: ALL"),"Rule not restored");
        check("POLICY_DATA".equals(new String(Files.readAllBytes(data),StandardCharsets.US_ASCII)),"Home data lost");
        a.recoverAdministrativePolicy(); // Idempotence.
    }
    private static void check(boolean ok,String message)throws IOException{if(!ok)throw new IOException(message);}
    private static long records(Path passwd,String user)throws IOException{
        try(java.util.stream.Stream<String> lines=Files.lines(passwd)){return lines.filter(line->line.startsWith(user+":")).count();}
    }
    private static String shadowRecord(Path shadow,String user)throws IOException{
        try(java.util.stream.Stream<String> lines=Files.lines(shadow)){return lines.filter(line->line.startsWith(user+":")).findFirst().orElseThrow(()->new IOException("Account record missing"));}
    }
    @Override public void onStart(){
        Bundle out=new Bundle();int code=Activity.RESULT_CANCELED;String phase="prepare";
        char[] first=(UUID.randomUUID()+"!Aa9").toCharArray(),second=(UUID.randomUUID()+"!Bb8").toCharArray();
        try{
            Context c=getTargetContext();DebianEnvironment env=DebianEnvironment.prepare(c);
            DebianAccount a=new DebianAccount(c,env);
            Path passwd=env.root().toPath().resolve("etc/passwd"),shadow=env.root().toPath().resolve("etc/shadow");
            if(mode.startsWith("policy-")){
                phase=mode;policyFixture(env,a,first);
                out.putString("stream","ELITE_POLICY_PROCESS_RECOVERY_OK\n");code=Activity.RESULT_OK;finish(code,out);return;
            }
            if(!"ordinary".equals(mode)){
                phase=mode;
                interruptedFixture(c,env,a,first);
                out.putString("stream","ELITE_ACCOUNT_PROCESS_RESTART_HOME_RECOVERY_OK pid="+android.os.Process.myPid()+"\n");
                code=Activity.RESULT_OK;finish(code,out);return;
            }
            String name="eliterecovery";
            check(a.current()==null&&a.pendingName().isEmpty(),"Fixture not clean");
            phase="interrupt after creation";
            boolean stopped=false;
            try{a.apply(name,first,false,false,true,true,(n,t)->{if(n==1)throw new IllegalStateException("TEST_INTERRUPTION");});}
            catch(IllegalStateException e){stopped="TEST_INTERRUPTION".equals(e.getMessage());}
            check(stopped&&a.current()==null&&name.equals(a.pendingName())&&records(passwd,name)==1,"Recovery journal missing");
            Path personal=env.root().toPath().resolve("home/"+name),data=personal.resolve("preserve.txt");
            Files.write(data,"RECOVERY_DATA".getBytes(StandardCharsets.US_ASCII));
            phase="resume";
            a=new DebianAccount(c,env);
            DebianAccount.Profile p=a.apply(name,first,false,false,true,true,(n,t)->{});
            check(a.pendingName().isEmpty()&&p.name.equals(name)&&records(passwd,name)==1,"Resume duplicated identity");
            check("RECOVERY_DATA".equals(new String(Files.readAllBytes(data),StandardCharsets.US_ASCII)),"Home data lost");
            String before=shadowRecord(shadow,name);
            phase="change password and startup preferences";
            DebianAccount.Profile updated=a.apply(name,second,false,false,false,false,(n,t)->{});
            check(updated.uid==p.uid&&updated.gid==p.gid&&!updated.defaultUser&&!updated.home&&!updated.admin,"Updated profile mismatch");
            check(!before.equals(shadowRecord(shadow,name)),"Password record did not change");
            check(records(passwd,name)==1&&Files.isRegularFile(data),"Account change damaged data");
            DebianAccount fresh=new DebianAccount(c,env);check(!fresh.current().defaultUser&&!fresh.current().home,"Preferences not persisted");
            check("RECOVERY_DATA".equals(new String(Files.readAllBytes(data),StandardCharsets.US_ASCII)),"Account update lost data");
            phase="identity guards";
            byte[] original=Files.readAllBytes(passwd);
            String record=Arrays.stream(new String(original,StandardCharsets.UTF_8).split("\\r?\\n")).filter(line->line.startsWith(name+":")).findFirst().orElseThrow(()->new IOException("Fixture missing"));
            try{
                Files.write(passwd,(new String(original,StandardCharsets.UTF_8)+record+"\n").getBytes(StandardCharsets.UTF_8));
                boolean rejected=false;try{fresh.current();}catch(IOException e){rejected=true;}
                check(rejected,"Duplicate username accepted");
                String alias="elitealias"+record.substring(record.indexOf(':'));
                Files.write(passwd,(new String(original,StandardCharsets.UTF_8)+alias+"\n").getBytes(StandardCharsets.UTF_8));
                rejected=false;try{fresh.current();}catch(IOException e){rejected=true;}
                check(rejected,"Duplicate UID accepted");
            }finally{Files.write(passwd,original);}
            check(fresh.current()!=null,"Restored account invalid");
            phase="missing home repair";
            Path preserved=personal.resolveSibling(".elite-repair-original");
            Files.move(personal,preserved,StandardCopyOption.ATOMIC_MOVE);
            try{
                check(fresh.canRepairHome(),"Missing Home was not recognized");
                fresh.repairMissingHome();
                check(fresh.current()!=null&&Files.isDirectory(personal)&&Files.isRegularFile(preserved.resolve("preserve.txt")),"Repair lost identity or archived data");
                Files.delete(personal);
                Files.createSymbolicLink(personal,preserved.getFileName());
                boolean rejected=false;try{fresh.current();}catch(IOException e){rejected=true;}
                check(rejected&&!fresh.canRepairHome(),"Symlink Home accepted");
            }finally{
                if(Files.exists(personal,LinkOption.NOFOLLOW_LINKS))Files.delete(personal);
                Files.move(preserved,personal,StandardCopyOption.ATOMIC_MOVE);
            }
            check(fresh.current()!=null&&"RECOVERY_DATA".equals(new String(Files.readAllBytes(data),StandardCharsets.US_ASCII)),"Existing Home lost");
            out.putString("guards","ELITE_ACCOUNT_DUPLICATE_AND_HOME_GUARDS_OK");
            out.putString("stream","ELITE_ACCOUNT_RECOVERY_AND_UPDATE_OK\n");code=Activity.RESULT_OK;
        }catch(Exception e){out.putString("stream","ELITE_ACCOUNT_RECOVERY_FAILED "+phase+" "+e.getClass().getSimpleName()+"\n");}
        finally{Arrays.fill(first,'\0');Arrays.fill(second,'\0');}
        finish(code,out);
    }
}
