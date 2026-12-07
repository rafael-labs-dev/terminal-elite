package com.terminal.elite.debian;

import java.io.IOException;
import java.nio.file.*;
import java.nio.file.attribute.PosixFilePermissions;
import java.util.Comparator;
import java.util.stream.Stream;

public final class DebianPackageJournalSmoke {
    private static int count;
    private static void check(boolean yes,String label){
        if(!yes)throw new AssertionError(label);
        count++;System.out.println("ELITE_APT_JOURNAL_CASE_OK "+label);
    }
    private interface Attempt{void run()throws IOException;}
    private static void refuse(Attempt attempt,String label)throws IOException{
        boolean refused=false;
        try{attempt.run();}catch(IOException expected){refused=true;}
        check(refused,label);
    }
    public static void main(String[] args)throws Exception{
        if(args.length==4&&args[0].equals("observe")){
            java.io.ByteArrayOutputStream bytes=new java.io.ByteArrayOutputStream();
            byte[] buffer=new byte[4096];int n;
            while((n=System.in.read(buffer))!=-1)bytes.write(buffer,0,n);
            System.out.print(DebianPackageJournal.observeInventory(DebianPackageJournal.Action.valueOf(args[1]),
                args[2],args[3],bytes.toString("UTF-8")));
            return;
        }
        if(args.length==2&&args[0].equals("crash")){
            DebianPackageJournal child=new DebianPackageJournal(new java.io.File(args[1]));
            DebianPackageJournal.Entry e=child.begin(DebianPackageJournal.Action.REFRESH,"","","");
            child.authorize(e.id);child.running(e.id);
            Runtime.getRuntime().halt(23);
        }
        if(args.length==2&&args[0].equals("lock")){
            Path lock=Paths.get(args[1]);
            try(java.nio.channels.FileChannel channel=java.nio.channels.FileChannel.open(lock,StandardOpenOption.WRITE);
                    java.nio.channels.FileLock held=channel.lock()){
                if(!held.isValid())throw new IOException("lock fixture");
                System.out.println("LOCK_READY");System.out.flush();
                System.in.read();
            }
            return;
        }
        Path root=Files.createTempDirectory("elite-apt-journal").toRealPath();
        try{
            DebianPackageJournal j=new DebianPackageJournal(root.toFile());
            check(j.current()==null,"empty_journal");
            String nativeRow="installed\telite-fixture:arm64\tarm64\t1:2.0~rc1-1\n";
            check(DebianPackageJournal.observeInventory(DebianPackageJournal.Action.INSTALL,"elite-fixture","1:2.0~rc1-1",nativeRow)==DebianPackageJournal.Observation.MATCHED,"unqualified_native_identity");
            check(DebianPackageJournal.observeInventory(DebianPackageJournal.Action.UPGRADE,"elite-fixture:arm64","2.0",nativeRow)==DebianPackageJournal.Observation.NOT_MATCHED,"wrong_version");
            check(DebianPackageJournal.observeInventory(DebianPackageJournal.Action.REMOVE,"elite-fixture:arm64","",nativeRow)==DebianPackageJournal.Observation.NOT_MATCHED,"remove_present");
            check(DebianPackageJournal.observeInventory(DebianPackageJournal.Action.REMOVE,"elite-fixture","",nativeRow.replace("installed","config-files"))==DebianPackageJournal.Observation.MATCHED,"removed_config_preserved");
            refuse(()->DebianPackageJournal.observeInventory(DebianPackageJournal.Action.REMOVE,"elite-fixture","",nativeRow+"installed\telite-fixture:armhf\tarmhf\t2.0\n"),"ambiguous_multiarch_refused");
            refuse(()->DebianPackageJournal.observeInventory(DebianPackageJournal.Action.REMOVE,"elite-fixture","",nativeRow.replace("arm64\t1:","armhf\t1:")),"architecture_mismatch_refused");
            refuse(()->DebianPackageJournal.observeInventory(DebianPackageJournal.Action.REMOVE,"elite-fixture","", "corrupt inventory"),"malformed_inventory_refused");
            for(String incomplete:new String[]{"half-installed","unpacked","half-configured","triggers-awaited","triggers-pending","invalid"}){
                refuse(()->DebianPackageJournal.observeInventory(DebianPackageJournal.Action.REMOVE,"elite-fixture","",nativeRow.replace("installed",incomplete)),"nonfinal_inventory_"+incomplete);
            }
            refuse(()->DebianPackageJournal.observeInventory(DebianPackageJournal.Action.REMOVE,"elite-fixture","", ""),"empty_inventory_refused");
            refuse(()->new DebianPackageJournal(root.toFile(),dir->{throw new IOException("fixture fsync failure");}),"directory_sync_failure_blocks");

            refuse(()->j.begin(DebianPackageJournal.Action.INSTALL,"--help","","1.0"),"invalid_package");
            refuse(()->j.begin(DebianPackageJournal.Action.INSTALL,"elite-fixture","",""),"missing_candidate");
            DebianPackageJournal.Entry a=j.begin(DebianPackageJournal.Action.INSTALL,"elite-fixture","","1:2.0~rc1-1");
            check(a.unresolved()&&a.phase==DebianPackageJournal.Phase.PLANNED,"planned_durable");
            Path directory=root.resolve("elite-apt-journal-v1"),current=directory.resolve("current");
            check(Files.getPosixFilePermissions(current).equals(PosixFilePermissions.fromString("rw-------")),"private_mode");
            DebianPackageJournal restarted=new DebianPackageJournal(root.toFile());
            check(restarted.current().id.equals(a.id)&&restarted.current().candidate.equals("1:2.0~rc1-1"),"restart_reads_plan");
            refuse(()->restarted.begin(DebianPackageJournal.Action.REFRESH,"","",""),"pending_blocks_new_mutation");
            refuse(()->j.running(a.id),"cannot_skip_authorization");
            refuse(()->j.authorize("different-id"),"wrong_operation_id");
            j.authorize(a.id);j.running(a.id);
            check(restarted.current().phase==DebianPackageJournal.Phase.RUNNING,"running_survives_restart");
            refuse(()->j.validated(a.id,true,true,DebianPackageJournal.Observation.MATCHED),"no_exit_no_success");
            refuse(()->j.reconciled(a.id,true,true,DebianPackageJournal.Observation.MATCHED),"must_mark_pending_after_process_end");
            j.exited(a.id,0);
            check(restarted.current().phase==DebianPackageJournal.Phase.VERIFYING,"zero_exit_not_final");
            refuse(()->j.validated(a.id,false,true,DebianPackageJournal.Observation.MATCHED),"dirty_audit_refused");
            refuse(()->j.validated(a.id,true,false,DebianPackageJournal.Observation.MATCHED),"failed_check_refused");
            refuse(()->j.validated(a.id,true,true,DebianPackageJournal.Observation.NOT_MATCHED),"wrong_postcondition_refused");
            j.validated(a.id,true,true,DebianPackageJournal.Observation.MATCHED);
            check(!restarted.current().unresolved(),"validated_after_three_proofs");
            refuse(()->j.pending(a.id),"terminal_record_cannot_change");
            DebianPackageJournal.Entry b=j.begin(DebianPackageJournal.Action.UPGRADE,"elite-fixture","1.0","2.0");
            check(Files.isRegularFile(directory.resolve(a.id+".record")),"prior_result_archived");
            j.authorize(b.id);j.running(b.id);j.exited(b.id,100);
            check(restarted.current().unresolved()&&restarted.current().exitCode==100,"nonzero_exit_pending");
            refuse(()->j.reconciled(b.id,true,true,DebianPackageJournal.Observation.NOT_MATCHED),"cannot_reconcile_without_recovery_exit");
            j.recovering(b.id);
            check(restarted.current().phase==DebianPackageJournal.Phase.RECOVERING,"recovery_attempt_durable");
            refuse(()->j.reconciled(b.id,true,true,DebianPackageJournal.Observation.NOT_MATCHED),"recovery_running_cannot_clear");
            j.recoveryExited(b.id,100);
            check(restarted.current().phase==DebianPackageJournal.Phase.PENDING&&restarted.current().recoveryExitCode==100,"failed_recovery_stays_pending");
            j.recovering(b.id);j.recoveryExited(b.id,0);
            check(restarted.current().phase==DebianPackageJournal.Phase.RECOVERY_VERIFYING&&restarted.current().recoveryAttempts==2,"retry_explicit_zero_exit_not_final");
            refuse(()->j.reconciled(b.id,true,false,DebianPackageJournal.Observation.NOT_MATCHED),"recovery_requires_check");
            refuse(()->j.reconciled(b.id,true,true,DebianPackageJournal.Observation.UNKNOWN),"known_package_requires_observation");
            j.reconciled(b.id,true,true,DebianPackageJournal.Observation.NOT_MATCHED);
            check(restarted.current().phase==DebianPackageJournal.Phase.RECONCILED&&
                restarted.current().exitCode==100&&restarted.current().observation==DebianPackageJournal.Observation.NOT_MATCHED,
                "recovery_does_not_claim_original_success");
            DebianPackageJournal.Entry legacy=j.importLegacyPending();
            check(legacy.action==DebianPackageJournal.Action.LEGACY&&legacy.unresolved(),"legacy_marker_imported");
            check(j.importLegacyPending().id.equals(legacy.id),"legacy_import_idempotent_while_pending");
            j.recovering(legacy.id);j.recoveryExited(legacy.id,0);
            j.reconciled(legacy.id,true,true,DebianPackageJournal.Observation.UNKNOWN);
            check(restarted.current().phase==DebianPackageJournal.Phase.RECONCILED,"legacy_recovery_without_inventing_package");
            DebianPackageJournal.Entry c=j.begin(DebianPackageJournal.Action.REMOVE,"elite-fixture","2.0","");
            j.authorize(c.id);j.running(c.id);j.pending(c.id);
            check(restarted.current().unresolved()&&restarted.current().exitCode==null,"interruption_no_invented_exit");
            byte[] saved=Files.readAllBytes(current),bad=saved.clone();
            bad[10]^=1;Files.write(current,bad);
            refuse(j::current,"corrupt_record_refused");
            refuse(()->j.begin(DebianPackageJournal.Action.REFRESH,"","",""),"corruption_blocks_mutation");
            check(java.util.Arrays.equals(Files.readAllBytes(current),bad),"corrupt_evidence_preserved");
            Files.write(current,saved);
            Path other=directory.resolve("unrelated");Files.write(other,new byte[]{1});
            Files.delete(current);Files.createSymbolicLink(current,other);
            refuse(j::current,"symlink_refused");
            check(Files.readAllBytes(other)[0]==1,"symlink_target_untouched");
            Files.delete(current);Files.write(current,saved,StandardOpenOption.CREATE_NEW);
            Files.setPosixFilePermissions(current,PosixFilePermissions.fromString("rw-------"));
            String javaBin=new java.io.File(System.getProperty("java.home"),"bin/java").getPath();
            String cp=System.getProperty("java.class.path");
            Process locker=new ProcessBuilder(javaBin,"-cp",cp,DebianPackageJournalSmoke.class.getName(),"lock",directory.resolve("lock").toString()).redirectErrorStream(true).start();
            try(java.io.BufferedReader output=new java.io.BufferedReader(new java.io.InputStreamReader(locker.getInputStream(),java.nio.charset.StandardCharsets.UTF_8))){
                check("LOCK_READY".equals(output.readLine()),"separate_process_lock_fixture");
                refuse(restarted::current,"external_journal_lock_refused");
                refuse(j::current,"external_lock_still_held_after_refusal");
            }finally{
                locker.getOutputStream().close();
                if(!locker.waitFor(10,java.util.concurrent.TimeUnit.SECONDS)){locker.destroyForcibly();throw new IOException("lock fixture timeout");}
            }
            check(restarted.current().id.equals(c.id),"lock_release_retains_state");
            j.recovering(c.id);j.recoveryExited(c.id,0);
            j.reconciled(c.id,true,true,DebianPackageJournal.Observation.NOT_MATCHED);
            Process crash=new ProcessBuilder(javaBin,"-cp",cp,DebianPackageJournalSmoke.class.getName(),"crash",root.toString()).redirectErrorStream(true).start();
            check(crash.waitFor(10,java.util.concurrent.TimeUnit.SECONDS)&&crash.exitValue()==23,"real_process_abrupt_halt");
            DebianPackageJournal.Entry interrupted=restarted.current();
            check(interrupted.action==DebianPackageJournal.Action.REFRESH&&interrupted.phase==DebianPackageJournal.Phase.RUNNING&&interrupted.exitCode==null,"crash_retains_running_state");
            refuse(()->j.begin(DebianPackageJournal.Action.REFRESH,"","",""),"crash_blocks_new_transaction");
            j.pending(interrupted.id);j.recovering(interrupted.id);j.recoveryExited(interrupted.id,0);
            j.reconciled(interrupted.id,true,true,DebianPackageJournal.Observation.NOT_APPLICABLE);
            check(!restarted.current().unresolved(),"crash_reconciled_only_after_explicit_recovery");
            check(j.lastValidatedRefresh()==0,"recovery_not_refresh_success");
            DebianPackageJournal.Entry refresh=j.begin(DebianPackageJournal.Action.REFRESH,"","","");
            j.authorize(refresh.id);j.running(refresh.id);j.exited(refresh.id,0);
            check(j.lastValidatedRefresh()==0,"refresh_unverified_exit_not_timestamp");
            DebianPackageJournal.Entry verified=j.validated(refresh.id,true,true,DebianPackageJournal.Observation.NOT_APPLICABLE);
            check(restarted.lastValidatedRefresh()==verified.updated,"refresh_verified_timestamp");
            DebianPackageJournal.Entry next=j.begin(DebianPackageJournal.Action.REFRESH,"","","");
            j.authorize(next.id);j.running(next.id);j.exited(next.id,100);
            check(restarted.lastValidatedRefresh()==verified.updated,"failed_refresh_preserves_last_success");
            j.recovering(next.id);j.recoveryExited(next.id,0);j.reconciled(next.id,true,true,DebianPackageJournal.Observation.NOT_APPLICABLE);
            check(restarted.lastValidatedRefresh()==verified.updated,"repair_not_new_refresh_timestamp");

            // Full removal plan is durable before launch, immutable, bounded and checked after recovery.
            java.util.Map<String,String> targets=new java.util.TreeMap<>();
            targets.put("elite-fixture:arm64","2.0");
            targets.put("elite-dependent","1.0");
            refuse(()->j.beginRemoval("elite-fixture:arm64","3.0",targets),"removal_primary_version_mismatch");
            refuse(()->j.beginRemoval("elite-missing","2.0",targets),"removal_primary_missing");
            java.util.Map<String,String> excessive=new java.util.TreeMap<>(targets);
            for(int i=0;i<100;i++)excessive.put("elite-extra-"+i,"1.0");
            refuse(()->j.beginRemoval("elite-fixture:arm64","2.0",excessive),"removal_plan_bound");
            DebianPackageJournal.Entry multi=j.beginRemoval("elite-fixture:arm64","2.0",targets);
            targets.clear();
            check(restarted.current().removalPlan.size()==2&&multi.removalPlan.size()==2,"complete_removal_plan_durable");
            boolean immutable=false;
            try{multi.removalPlan.clear();}catch(UnsupportedOperationException expected){immutable=true;}
            check(immutable,"removal_plan_immutable");
            j.authorize(multi.id);j.running(multi.id);
            DebianPackageJournal.Entry retained=restarted.current();
            check(retained.removalPlan.equals(multi.removalPlan),"running_retains_removal_plan");
            String primaryAbsent="config-files\telite-fixture:arm64\tarm64\t2.0\n";
            String dependentPresent="installed\telite-dependent\tall\t1.0\n";
            String unrelated="installed\telite-other\tarm64\t1.0\n";
            check(DebianPackageJournal.observe(retained,primaryAbsent+dependentPresent+unrelated)==DebianPackageJournal.Observation.NOT_MATCHED,"partial_removal_never_matches_plan");
            check(DebianPackageJournal.observe(retained,primaryAbsent+unrelated)==DebianPackageJournal.Observation.MATCHED,"all_planned_targets_absent");
            j.pending(multi.id);j.recovering(multi.id);j.recoveryExited(multi.id,0);
            j.reconciled(multi.id,true,true,DebianPackageJournal.observe(retained,primaryAbsent+dependentPresent+unrelated));
            check(restarted.current().observation==DebianPackageJournal.Observation.NOT_MATCHED&&
                restarted.current().removalPlan.equals(multi.removalPlan),"recovery_records_partial_plan_not_success");

            // Real schema-2 byte layout, generated from a known pending record.
            // The digest and permissions are preserved; no dependent plan is invented.
            DebianPackageJournal.Entry old=j.begin(DebianPackageJournal.Action.REMOVE,"elite-fixture","2.0","");
            j.authorize(old.id);j.running(old.id);j.pending(old.id);
            DebianPackageJournal.Entry oldPending=j.current();
            java.io.ByteArrayOutputStream payload=new java.io.ByteArrayOutputStream();
            try(java.io.DataOutputStream out=new java.io.DataOutputStream(payload)){
                out.writeInt(0x45415054);out.writeInt(2);out.writeUTF(oldPending.id);out.writeUTF(oldPending.action.name());
                out.writeUTF(oldPending.name);out.writeUTF(oldPending.previous);out.writeUTF(oldPending.candidate);out.writeUTF(oldPending.phase.name());
                out.writeLong(oldPending.started);out.writeLong(oldPending.updated);out.writeInt(-1);
                out.writeBoolean(false);out.writeBoolean(false);out.writeUTF("UNKNOWN");out.writeInt(0);out.writeInt(-1);
            }
            byte[] legacyBytes=payload.toByteArray();
            payload.write(java.security.MessageDigest.getInstance("SHA-256").digest(legacyBytes));
            Files.write(current,payload.toByteArray());
            DebianPackageJournal.Entry migrated=restarted.current();
            check(migrated.id.equals(old.id)&&migrated.removalPlan.isEmpty()&&migrated.unresolved(),"schema2_pending_removal_read");
            check(DebianPackageJournal.observe(migrated,primaryAbsent+unrelated)==DebianPackageJournal.Observation.UNKNOWN,"schema2_unknown_plan_not_invented");
            j.recovering(migrated.id);j.recoveryExited(migrated.id,0);
            j.reconciled(migrated.id,true,true,DebianPackageJournal.Observation.UNKNOWN);
            check(restarted.current().observation==DebianPackageJournal.Observation.UNKNOWN&&
                restarted.current().removalPlan.isEmpty(),"schema2_recovery_keeps_unknown_plan");
            check(restarted.lastValidatedRefresh()==verified.updated,"migration_preserves_refresh");
            // Simulate a schema 2 completed refresh already archived before a crash.
            DebianPackageJournal.Entry historic=j.begin(DebianPackageJournal.Action.REFRESH,"","","");
            j.authorize(historic.id);j.running(historic.id);j.exited(historic.id,0);
            DebianPackageJournal.Entry historicDone=j.validated(historic.id,true,true,DebianPackageJournal.Observation.NOT_APPLICABLE);
            java.io.ByteArrayOutputStream oldRefresh=new java.io.ByteArrayOutputStream();
            try(java.io.DataOutputStream out=new java.io.DataOutputStream(oldRefresh)){
                out.writeInt(0x45415054);out.writeInt(2);out.writeUTF(historicDone.id);out.writeUTF("REFRESH");
                out.writeUTF("");out.writeUTF("");out.writeUTF("");out.writeUTF("VALIDATED");
                out.writeLong(historicDone.started);out.writeLong(historicDone.updated);out.writeInt(0);
                out.writeBoolean(true);out.writeBoolean(true);out.writeUTF("NOT_APPLICABLE");out.writeInt(0);out.writeInt(-1);
            }
            oldRefresh.write(java.security.MessageDigest.getInstance("SHA-256").digest(oldRefresh.toByteArray()));
            byte[] archivedOld=oldRefresh.toByteArray();
            Files.write(current,archivedOld);
            Path archive=directory.resolve(historicDone.id+".record");
            Files.write(archive,archivedOld,StandardOpenOption.CREATE_NEW);
            Files.setPosixFilePermissions(archive,PosixFilePermissions.fromString("rw-------"));
            check(restarted.lastValidatedRefresh()==historicDone.updated,"schema2_archive_refresh_read");
            j.begin(DebianPackageJournal.Action.REFRESH,"","","");
            check(java.util.Arrays.equals(Files.readAllBytes(archive),archivedOld),"schema2_archive_retry_preserves_original_bytes");
            check(restarted.lastValidatedRefresh()==historicDone.updated,"mixed_schema_history_preserves_refresh");



        }finally{
            try(Stream<Path> walk=Files.walk(root)){
                for(Path p:(Iterable<Path>)walk.sorted(Comparator.reverseOrder())::iterator)Files.deleteIfExists(p);
            }
        }
        System.out.println("ELITE_APT_JOURNAL_OK "+count);
    }
}
