#!/usr/bin/env python3
"""Run the exact policy arguments against disposable Debian, not Android/PRoot."""
import fcntl
import hashlib
import email.utils
import os
import pathlib
import subprocess
import sys
import tempfile

# Static routing regression: the graphical catalog must never dispatch a terminal session.
source_root=pathlib.Path(__file__).resolve().parents[1]
catalog=(source_root/"android/java/com/terminal/elite/product/PackageCatalogDialog.java").read_text()
activity=(source_root/"android/debiantest/java/com/terminal/elite/debian/test/DebianTestActivity.java").read_text()
assert "operation.run(" not in catalog and "Abrir no terminal" not in catalog
assert "startPackageOperation(" not in activity[activity.index("case PACKAGES:"):activity.index("case STORAGE:",activity.index("case PACKAGES:"))]
for route in ("search.addTextChangedListener(", "scheduleSearch(350)", 'load("",true);',
              "confirmRefresh()", "confirmIntegrated(Change.CHECK", "confirmIntegrated(Change.RECOVER",
              "Change.INSTALL", "Change.UPGRADE", "Change.REMOVE"):
    assert route in catalog, route
assert 'actionButton(a,"Pesquisar")' not in catalog
assert "search.setEnabled(!busy||querying)" in catalog
assert "changeHandler.removeCallbacks(autoSearch)" in catalog
assert catalog.count("generation!=queryGeneration") == 2
assert "if(closed||busy||!searchPending||!debounceReady)return;" in catalog
print("ELITE_APT_UI_ROUTING_OK",flush=True)
print("ELITE_APT_LIVE_SEARCH_ROUTING_OK",flush=True)
# The computed plan belongs to the confirmation dialog, not the list summary.
removal=catalog[catalog.index("private void confirmRemoval("):catalog.index("private void showPasswordAction(")]
assert removal.index("final String previousSummary=summary.getText().toString();") < removal.index("worker.execute(")
assert removal.index("summary.setText(previousSummary)") < removal.index("confirmIntegrated(Change.REMOVE")
assert 'summary.setText("Plano de remoção:' not in removal
print("ELITE_APT_REMOVAL_SUMMARY_ROUTING_OK",flush=True)
# Static regression of the Android owner contract; not runtime Android proof.
owner=(source_root/"android/debiantest/java/com/terminal/elite/debian/test/DebianTestApplication.java").read_text()
screen=(source_root/"android/java/com/terminal/elite/product/BlackNeonScreen.java").read_text()
def section(source,start,end):
    a=source.index(start)
    return source[a:source.index(end,a+len(start))]
active="packagePreparing||(packageOperation!=null&&!packageOperation.controller().isTerminated())"
assert active in section(owner,"public synchronized boolean packageOperationActive()","public void startPackageOperation(")
background=section(owner,"public synchronized void startBackgroundChange(com.terminal.elite.product.PackageCatalogDialog.Change change,String name,char[] secret,","private boolean packagePreparing;")
assert background.index("if(packageOperationActive())") < background.index("packagePreparing=true;") < background.index("worker.start()")
assert background.index("},journal(),approved);") < background.index("packagePreparing=false;")
assert "finally{java.util.Arrays.fill(secret,'\\0');}" in background
pty=section(owner,"public void startPackageOperation(String action,String name,","private void finishPackageOperation(")
assert pty.index("if(packageOperationActive())") < pty.index("packagePreparing=true;")
assert pty.index('},"elite-apt-journal-owner").start();') < pty.index("packageOperation=registry.create(")
assert pty.index("owned[0]=packageOperation;watching=true;") < pty.index("launched.countDown()")
finish=section(owner,"private void finishPackageOperation(","private DebianConnections connections;")
assert finish.index("service.validateJournal(") < finish.index("packagePreparing=false;")
quiesce=section(owner,"public void quiesceForUpdate()","public synchronized void releaseUpdateFreeze()")
assert quiesce.index(active) < quiesce.index("updateFrozen=true;")
assert quiesce.index("requireNoPendingPackage();") < quiesce.index("updateFrozen=true;")
assert quiesce.index("guard.requireHeld();") < quiesce.index("registry.remove(entry.id())")
account_apply=section(owner,"public synchronized void applyAccount(","accountWork=new AccountWork(0,\"Preparando configuração\"")
assert "packageOperationActive()" in account_apply
end_notify=section(owner,"synchronized void endSessionsFromNotification()","public synchronized void endSessions()")
assert end_notify.index(active) < end_notify.index("endSessions();")
end_all=section(owner,"public synchronized void endSessions()","public void foreground()")
assert end_all.index(active) < end_all.index("registry.remove(entry.id())")
revoke=section(owner,"public void recheckSharedAccess()","public synchronized boolean mayCloseSession(")
assert "&&mayCloseSession(entry))registry.remove(entry.id())" in revoke
close=section(owner,"public synchronized boolean mayCloseSession(","synchronized void endSessionsFromNotification()")
assert "!packagePreparing&&entry.controller().isTerminated()" in close
assert "return owner.mayCloseSession(entry);" in activity
assert "if(host.mayCloseSession(e)&&sessions.remove(e.id()))" in screen
notification=section(activity,"private void endFromNotification()","private void requestNotificationPermission()")
assert notification.index("owner.endSessionsFromNotification();") < notification.index("finishAndRemoveTask()")
assert "catch(IOException|RuntimeException e)" in notification and "return;}" in notification
assert "host.closesExitedShell(entry)&&host.mayCloseSession(entry)" in screen
capacity=section(screen,"private boolean sessionsAtCapacity()","private void nameDialog(")
assert "occupiedSlots()>=SessionRegistry.MAX_SESSIONS" in capacity
assert "entry.controller().isTerminated()" in capacity
assert "sessions.occupiedSlots()-entries.size()" in capacity
assert 'setPositiveButton("Gerenciar sessões",(d,w)->openDrawer())' in capacity
assert "registry.remove(" not in capacity and "sessions.remove(" not in capacity
assert capacity.index("if(sessionsAtCapacity())") < capacity.index("host.create(name)")
assert "if(owner.sessions().occupiedSlots()>=SessionRegistry.MAX_SESSIONS)throw e;" in activity
print("ELITE_SESSION_CAPACITY_AND_AUTO_CLOSE_ROUTING_OK",flush=True)
print("ELITE_APT_ANDROID_OWNER_GUARDS_ROUTING_OK",flush=True)
image, java = sys.argv[1:]
def policy(mode):
    return subprocess.check_output(["java","-cp",java,"com.terminal.elite.debian.DebianAptPolicySmoke",mode]).decode().rstrip("\0").split("\0")
def docker(*args, ok=True):
    p=subprocess.run(["docker",*args],stdout=subprocess.PIPE,stderr=subprocess.STDOUT,text=True,timeout=60)
    print(p.stdout,flush=True)
    if ok:
        assert p.returncode==0, (args,p.returncode)
    return p
def run(cid,*args,ok=True):
    return docker("exec",cid,*args,ok=ok)
def diagnostic(output,category):
    result=subprocess.check_output(["java","-cp",java,"com.terminal.elite.debian.DebianAptPolicySmoke","diagnostic"],input=output,text=True).strip()
    assert result==category,(result,category)
passed_cases=set()
def marker(label):
    assert label not in passed_cases, ("duplicate case",label)
    passed_cases.add(label)
    print("ELITE_APT_NATIVE_CASE_OK",label,flush=True)
with tempfile.TemporaryDirectory() as temp:
    lock=pathlib.Path(temp)/"lock-frontend"
    lock.touch()
    lists_lock=pathlib.Path(temp)/"lock-lists"
    lists_lock.touch()
    cid=subprocess.check_output(["docker","run","-d","--rm","--network","none",
        "--cap-drop","ALL","--cap-add","CHOWN","--cap-add","DAC_OVERRIDE","--cap-add","FOWNER",
        "--cap-add","SETUID","--cap-add","SETGID","--cap-add","SYS_CHROOT",
        "--security-opt","no-new-privileges","--mount",f"type=bind,src={lock},dst=/var/lib/dpkg/lock-frontend",
        "--mount",f"type=bind,src={lists_lock},dst=/var/lib/apt/lists/lock",
        image,"/bin/sleep","300"],text=True).strip()
    try:
        run(cid,"/bin/sh","-c","test \"$(dpkg --print-architecture)\" = arm64 && test \"$(cat /etc/debian_version)\" = 13.8")
        run(cid,*policy("check-background"));marker("clean_check")
        run(cid,"/bin/sh","-ec",'''mkdir -p /tmp/fixture/DEBIAN /tmp/fixture/usr/share/elite-fixture
printf 'Package: elite-fixture\\nVersion: 1.0\\nArchitecture: all\\nMaintainer: Elite Test <test@example.invalid>\\nDescription: Disposable test\\n' > /tmp/fixture/DEBIAN/control
printf 'preserve\\n' > /tmp/fixture/usr/share/elite-fixture/data
dpkg-deb --root-owner-group --build /tmp/fixture /tmp/elite-fixture.deb
dpkg --unpack /tmp/elite-fixture.deb''')
        before=run(cid,"dpkg-query","-W","-f=${db:Status-Status} ${Version}","elite-fixture").stdout
        p=run(cid,*policy("check-background"),ok=False)
        assert p.returncode!=0 and "elite-fixture" in p.stdout;marker("audit_detects_unconfigured")
        assert run(cid,"dpkg-query","-W","-f=${db:Status-Status} ${Version}","elite-fixture").stdout==before;marker("background_check_does_not_repair")
        # Recovery must refuse a live external frontend lock without
        # deleting the lock or configuring the pending package.
        status_hash=run(cid,"sha256sum","/var/lib/dpkg/status").stdout
        inode=lock.stat().st_ino
        with lock.open("r+") as handle:
            fcntl.lockf(handle,fcntl.LOCK_EX|fcntl.LOCK_NB)
            refused=run(cid,*policy("recover-background"),ok=False)
            assert refused.returncode!=0 and "lock" in refused.stdout.lower()
            assert lock.exists() and lock.stat().st_ino==inode
            assert run(cid,"sha256sum","/var/lib/dpkg/status").stdout==status_hash
            assert run(cid,"dpkg-query","-W","-f=${db:Status-Status} ${Version}","elite-fixture").stdout==before
            marker("background_recovery_refuses_external_lock")
            marker("blocked_recovery_preserves_pending_database")
        run(cid,*policy("recover-background"));marker("explicit_recovery")
        run(cid,"/bin/sh","-ec","test \"$(dpkg-query -W -f=\${db:Status-Status} elite-fixture)\" = installed && test \"$(cat /usr/share/elite-fixture/data)\" = preserve")
        before=run(cid,"dpkg-query","-W","-f=${binary:Package} ${Version} ${db:Status-Status}\\n").stdout
        run(cid,*policy("check-background"));marker("recovery_postcondition")
        assert run(cid,"dpkg-query","-W","-f=${binary:Package} ${Version} ${db:Status-Status}\\n").stdout==before;marker("background_check_preserves_inventory")
        run(cid,"/bin/sh","-ec",'''sed -i 's/elite-fixture/elite-conflict/g' /tmp/fixture/DEBIAN/control
printf 'Conflicts: elite-fixture\\n' >> /tmp/fixture/DEBIAN/control
mv /tmp/fixture/usr/share/elite-fixture /tmp/fixture/usr/share/elite-conflict
dpkg-deb --root-owner-group --build /tmp/fixture /tmp/elite-conflict.deb''')
        # Test the generated install flags, replacing only the final selector
        # with a local disposable .deb (no repository/network dependency).
        p=run(cid,*policy("install")[:-1],"/tmp/elite-conflict.deb",ok=False)
        assert p.returncode==100 and ("remov" in p.stdout.lower());diagnostic(p.stdout,"POLICY");marker("no_cascade_remove")
        run(cid,"/bin/sh","-ec","test \"$(dpkg-query -W -f=\${db:Status-Status} elite-fixture)\" = installed && test \"$(cat /usr/share/elite-fixture/data)\" = preserve")
        with lock.open("r+") as handle:
            fcntl.lockf(handle,fcntl.LOCK_EX|fcntl.LOCK_NB)
            p=run(cid,*policy("install")[:-1],"/tmp/elite-fixture.deb",ok=False)
            assert p.returncode==100 and "lock" in p.stdout.lower();diagnostic(p.stdout,"LOCK");marker("native_frontend_lock")
            inventory_hash=run(cid,"sha256sum","/var/lib/dpkg/status").stdout
            refused=run(cid,*policy("remove"),ok=False)
            assert refused.returncode==100 and "lock" in refused.stdout.lower()
            diagnostic(refused.stdout,"LOCK");marker("background_remove_refuses_external_lock")
            refused=run(cid,*policy("check-background"),ok=False)
            # Non-simulated diagnostic must report the lock, not claim a clean
            # database while another process owns the transaction.
            assert refused.returncode!=0 and "lock" in refused.stdout.lower(), refused.stdout
            diagnostic(refused.stdout,"LOCK");marker("background_check_refuses_external_lock")
            assert run(cid,"sha256sum","/var/lib/dpkg/status").stdout==inventory_hash
            assert lock.exists() and lock.stat().st_ino==inode
            marker("blocked_operations_preserve_database_and_lock")
        run(cid,*policy("check-background"));marker("lock_release_preserves_database")
        # Exercise the actual APT prompt with a refusal before any removal,
        # and run the very same Java parser used by the GUI.
        def removal_plan():
            p=subprocess.run(["docker","exec","-i",cid,*policy("remove")],
                             input="n\n",text=True,stdout=subprocess.PIPE,
                             stderr=subprocess.STDOUT,timeout=30)
            print(p.stdout,flush=True)
            assert p.returncode!=0 and "[Y/n]" in p.stdout
            verdict=subprocess.check_output(["java","-cp",java,
                "com.terminal.elite.debian.DebianAptPolicySmoke","validate-removal","elite-fixture"],
                input=p.stdout,text=True).strip()
            return verdict
        assert removal_plan()=="true";marker("actual_single_removal_plan")
        run(cid,"/bin/sh","-ec",'''mkdir -p /tmp/dependent/DEBIAN
printf 'Package: elite-dependent\\nVersion: 1.0\\nArchitecture: all\\nMaintainer: Elite Test <test@example.invalid>\\nDepends: elite-fixture\\nDescription: Disposable dependent test\\n' > /tmp/dependent/DEBIAN/control
dpkg-deb --root-owner-group --build /tmp/dependent /tmp/elite-dependent.deb''')
        run(cid,*policy("install")[:-1],"/tmp/elite-dependent.deb")
        assert removal_plan()=="false";marker("actual_cascade_plan_rejected")
        simulation=run(cid,*policy("remove-simulate")).stdout
        def exact_removal_set(output):
            parsed=subprocess.check_output(["java","-cp",java,
                "com.terminal.elite.debian.DebianAptPolicySmoke","validate-removal-set","arm64","elite-fixture","elite-dependent"],
                input=output,text=True).splitlines()
            return set(parsed)
        approved={"elite-fixture","elite-dependent"}
        assert exact_removal_set(simulation)==approved;marker("native_cascade_simulation")
        live=subprocess.run(["docker","exec","-i",cid,*policy("remove")],
                            input="n\n",text=True,stdout=subprocess.PIPE,stderr=subprocess.STDOUT,timeout=30)
        assert live.returncode!=0 and "[Y/n]" in live.stdout and exact_removal_set(live.stdout)==approved
        marker("native_cascade_live_matches_simulation")
        # The production owner's pre-confirmation timeout closes stdin; it
        # must never authorize a native removal by supplying the default.
        before_cancel=run(cid,"sha256sum","/var/lib/dpkg/status").stdout
        eof=subprocess.run(["docker","exec","-i",cid,*policy("remove")],
                           input="",text=True,stdout=subprocess.PIPE,
                           stderr=subprocess.STDOUT,timeout=30)
        print(eof.stdout,flush=True)
        assert eof.returncode!=0 and "[Y/n]" in eof.stdout and exact_removal_set(eof.stdout)==approved
        marker("native_removal_eof_refuses_consent")
        assert run(cid,"sha256sum","/var/lib/dpkg/status").stdout==before_cancel
        for name in approved:
            assert run(cid,"dpkg-query","-W","-f=${db:Status-Status}",name).stdout.strip()=="installed"
        run(cid,"/bin/sh","-ec","test \"$(cat /usr/share/elite-fixture/data)\" = preserve")
        run(cid,*policy("check-background"))
        marker("native_cancel_preserves_database_and_releases_locks")
        assert run(cid,"dpkg-query","-W","-f=${db:Status-Status}","elite-dependent").stdout.strip()=="installed";marker("simulation_preserves_packages")
        run(cid,"/bin/sh","-ec","printf preserve > /tmp/elite-user-sentinel")
        # Read the real plan while the native APT process waits for consent.
        # Send y only if the exact set is the one explicitly approved above.
        with subprocess.Popen(["docker","exec","-i",cid,*policy("remove")],stdin=subprocess.PIPE,
                              stdout=subprocess.PIPE,stderr=subprocess.STDOUT,text=True,bufsize=1) as owned:
            prefix=""
            try:
                while len(prefix)<65536:
                    ch=owned.stdout.read(1)
                    if not ch:break
                    prefix+=ch
                    if prefix.endswith("[Y/n]"):break
                matches=prefix.endswith("[Y/n]") and exact_removal_set(prefix)==approved
                output,_=owned.communicate(input="y\n" if matches else "n\n",timeout=30)
                print(prefix+output,flush=True)
                assert matches and owned.returncode==0
            finally:
                if owned.poll() is None:
                    owned.stdin.close()
        for name in approved:
            assert run(cid,"dpkg-query","-W","-f=${db:Status-Status}",name,ok=False).stdout.strip()!="installed"
        run(cid,"/bin/sh","-ec","test \"$(cat /tmp/elite-user-sentinel)\" = preserve")
        run(cid,*policy("check"));marker("native_approved_cascade_removal")
        # Restore only the disposable target for the later upgrade tests.
        run(cid,*policy("install")[:-1],"/tmp/elite-fixture.deb")
        run(cid,"/bin/sh","-ec","test \"$(cat /usr/share/elite-fixture/data)\" = preserve")
        run(cid,"/bin/sh","-ec",'''sed -i 's/Package: elite-conflict/Package: elite-fixture/; s/Version: 1.0/Version: 2.0/; /^Conflicts:/d' /tmp/fixture/DEBIAN/control
mv /tmp/fixture/usr/share/elite-conflict /tmp/fixture/usr/share/elite-fixture
dpkg-deb --root-owner-group --build /tmp/fixture /tmp/elite-fixture-v2.deb
apt-mark hold elite-fixture''')
        held=run(cid,"dpkg-query","-W","-f="+chr(36)+"{db:Status-Want} "+chr(36)+"{db:Status-Status}","elite-fixture").stdout.strip()
        assert held=="hold installed",held
        p=run(cid,*policy("install")[:-1],"/tmp/elite-fixture-v2.deb",ok=False)
        assert p.returncode==100 and "held packages" in p.stdout.lower();marker("held_upgrade_refused")
        run(cid,"apt-mark","unhold","elite-fixture")
        run(cid,*policy("install")[:-1],"/tmp/elite-fixture-v2.deb")
        run(cid,"/bin/sh","-ec","test \"$(dpkg-query -W -f='${Version}' elite-fixture)\" = 2.0")
        marker("actual_upgrade")
        p=run(cid,*policy("install")[:-1],"/tmp/elite-fixture.deb",ok=False)
        assert p.returncode==100 and "downgrad" in p.stdout.lower();marker("downgrade_refused")
        run(cid,"/bin/sh","-ec","test \"$(dpkg-query -W -f='${Version}' elite-fixture)\" = 2.0 && test \"$(cat /usr/share/elite-fixture/data)\" = preserve")
        run(cid,*policy("check"));marker("final_integrity")
        def observed(action, name, version):
            data=run(cid,"/usr/bin/env","LC_ALL=C","/usr/bin/dpkg-query","-W",
                     "-f=${db:Status-Status}\\t${binary:Package}\\t${Architecture}\\t${Version}\\n").stdout
            return subprocess.check_output(["java","-cp",java,
                "com.terminal.elite.debian.DebianPackageJournalSmoke","observe",action,name,version],
                input=data,text=True).strip()
        assert observed("UPGRADE","elite-fixture","2.0")=="MATCHED";marker("journal_observes_actual_installed_version")
        assert observed("UPGRADE","elite-fixture","1.0")=="NOT_MATCHED";marker("journal_rejects_wrong_version")
        assert observed("REMOVE","elite-fixture","")=="NOT_MATCHED";marker("journal_refuses_false_removal")
        run(cid,"dpkg","-r","elite-fixture")
        assert observed("REMOVE","elite-fixture","")=="MATCHED";marker("journal_observes_actual_removal")
        run(cid,*policy("check"));marker("post_removal_integrity")
        # The default image is slim; verify the real C.UTF-8 locale rather than
        # pretending a Portuguese locale is installed.
        run(cid,"/bin/sh","-ec","LC_ALL=C.UTF-8 locale charmap | grep -Fx UTF-8")
        check_argv=policy("check")
        run(cid,"/usr/bin/env","LC_ALL=C.UTF-8",*check_argv);marker("managed_check_under_utf8")
        policy_data=run(cid,"/usr/bin/env","LC_ALL=C.UTF-8","/usr/bin/env","LC_ALL=C","apt-cache","policy","apt").stdout
        candidate=subprocess.check_output(["java","-cp",java,"com.terminal.elite.debian.DebianAptPolicySmoke","candidate"],input=policy_data,text=True).strip()
        actual=run(cid,"dpkg-query","-W","-f=${Version}","apt").stdout.strip()
        assert candidate==actual,(candidate,actual);marker("native_candidate_parser")
        # Compare the same native installed identities used by the product.
        names=["apt","libc6:arm64"]
        expected=[]
        for name in names:
            expected.extend([name,run(cid,"dpkg-query","-W","-f="+chr(36)+"{Version}",name).stdout.strip()])
        data=run(cid,"/usr/bin/env","LC_ALL=C","apt-cache","policy",*names).stdout
        compare=subprocess.check_output(["java","-cp",java,"com.terminal.elite.debian.DebianAptPolicySmoke","batch-policy","arm64",*expected],input=data,text=True).rstrip("\0").split("\0")
        assert run(cid,*compare).stdout.strip()=="", "unexpected upgrade in offline image"
        marker("native_batch_policy_multiarch")
        inventory=run(cid,"dpkg-query","-W","-f="+chr(36)+"{db:Status-Status}\\t"+chr(36)+"{binary:Package}\\t"+chr(36)+"{Version}\\n").stdout
        installed=[line.split("\t")[1:] for line in inventory.splitlines() if line.startswith("installed\t")]
        for offset in range(0,len(installed),32):
            batch=installed[offset:offset+32]
            data=run(cid,"/usr/bin/env","LC_ALL=C","apt-cache","policy",*[x[0] for x in batch]).stdout
            expected=[v for row in batch for v in row]
            compare=subprocess.check_output(["java","-cp",java,"com.terminal.elite.debian.DebianAptPolicySmoke","batch-policy","arm64",*expected],input=data,text=True).rstrip("\0").split("\0")
            assert run(cid,*compare).stdout.strip()==""
        marker("native_entire_installed_catalog")
        data=run(cid,"/usr/bin/env","LC_ALL=C","apt-cache","policy","libc6:arm64").stdout
        version=run(cid,"dpkg-query","-W","-f="+chr(36)+"{Version}","libc6:arm64").stdout.strip()
        assert subprocess.check_output(["java","-cp",java,"com.terminal.elite.debian.DebianAptPolicySmoke","detail-policy","arm64","libc6:arm64",version],input=data,text=True).strip()==version
        marker("native_detail_alias")
        policy_fixture="elite-fixture:\n  Installed: 1:2.0~rc1-1\n  Candidate: 1:2.0-1\n"
        compare=subprocess.check_output(["java","-cp",java,"com.terminal.elite.debian.DebianAptPolicySmoke","batch-policy","arm64","elite-fixture","1:2.0~rc1-1"],input=policy_fixture,text=True).rstrip("\0").split("\0")
        assert run(cid,*compare).stdout.strip()=="elite-fixture"
        marker("native_compare_epoch_tilde")
        index_argv=subprocess.check_output(["java","-cp",java,"com.terminal.elite.debian.DebianAptPolicySmoke","index-inventory"]).decode().rstrip("\0").split("\0")
        counts=run(cid,*index_argv).stdout.strip().split(" ")
        assert len(counts)==2 and int(counts[0])==0 and int(counts[1])>=0
        marker("native_index_absence")
        missing=run(cid,*policy("install")[:-1],"elite-nonexistent-package-xyz",ok=False)
        assert missing.returncode==100
        diagnostic(missing.stdout,"CANDIDATE");marker("native_missing_package_diagnostic")
        # APT must reject the unsigned local source. No trust bypass.
        run(cid,"/bin/sh","-ec","mkdir -p /tmp/elite-unsigned; printf 'deb file:/tmp/elite-unsigned ./\\n' >/tmp/elite-unsigned.list")
        unsigned=run(cid,*policy("refresh")[:-1],"-o","Dir::Etc::sourcelist=/tmp/elite-unsigned.list","-o","Dir::Etc::sourceparts=-","update",ok=False)
        assert unsigned.returncode==100
        diagnostic(unsigned.stdout,"TRUST");marker("native_unsigned_source_diagnostic")
        run(cid,*policy("check"));marker("failed_acquisition_preserves_integrity")
        # A temporary signed file repository, isolated from the user's sources.
        # A new test-only signing key is created in the ephemeral runner.
        repo=pathlib.Path(temp)/"signed-repo"
        pool=repo/"pool"
        pool.mkdir(parents=True)
        package=pool/"elite-fixture-v2.deb"
        docker("cp",cid+":/tmp/elite-fixture-v2.deb",str(package))
        data=package.read_bytes()
        metadata=("Package: elite-fixture\nVersion: 2.0\nArchitecture: all\n"
                  "Maintainer: Elite Test <test@example.invalid>\nDescription: Disposable fixture\n"
                  "Filename: pool/elite-fixture-v2.deb\nSize: "+str(len(data))+
                  "\nSHA256: "+hashlib.sha256(data).hexdigest()+"\n\n").encode()
        release=repo/"dists"/"stable"
        hashes=[]
        for component in ("main","extra"):
            relative=component+"/binary-arm64/Packages"
            target=release/relative
            target.parent.mkdir(parents=True)
            target.write_bytes(metadata)
            hashes.append(" "+hashlib.sha256(metadata).hexdigest()+" "+str(len(metadata))+" "+relative)
        release_file=release/"Release"
        release_file.write_text("Origin: Elite Disposable Test\nLabel: Elite Disposable Test\n"
            "Suite: stable\nCodename: stable\nDate: "+email.utils.formatdate(usegmt=True)+
            "\nArchitectures: arm64\nComponents: main extra\nDescription: Disposable test repository\nSHA256:\n"+
            "\n".join(hashes)+"\n")
        gnupg=pathlib.Path(temp)/"gnupg"
        gnupg.mkdir(mode=0o700)
        gpg=["gpg","--homedir",str(gnupg),"--batch","--yes"]
        subprocess.run(gpg+["--pinentry-mode","loopback","--passphrase","","--quick-gen-key",
            "Elite disposable fixture <test@example.invalid>","rsa2048","sign","1d"],check=True,timeout=45)
        subprocess.run(gpg+["--pinentry-mode","loopback","--passphrase","","--output",str(release/"InRelease"),
            "--clearsign",str(release_file)],check=True,timeout=30)
        keyring=pathlib.Path(temp)/"elite-test-keyring.gpg"
        with keyring.open("wb") as key:
            subprocess.run(gpg+["--export"],stdout=key,check=True,timeout=30)
        # Replace source configuration ONLY inside this disposable container.
        docker("cp",str(repo),cid+":/tmp/elite-signed")
        docker("cp",str(keyring),cid+":/tmp/elite-test-keyring.gpg")
        run(cid,"/bin/sh","-ec",'''chmod -R a+rX /tmp/elite-signed
chmod 644 /tmp/elite-test-keyring.gpg
mkdir -p /tmp/elite-original-sources
for source in /etc/apt/sources.list /etc/apt/sources.list.d/*.list /etc/apt/sources.list.d/*.sources; do
    [ ! -f "$source" ] || mv "$source" /tmp/elite-original-sources/
done
printf 'deb [signed-by=/tmp/elite-test-keyring.gpg] file:/tmp/elite-signed stable main extra\n' >/etc/apt/sources.list
dpkg -i /tmp/elite-fixture.deb''')
        # A refresh has its own native list lock, independent of DPKG.
        # Exercise it before using the authenticated disposable repository.
        lists_inode=lists_lock.stat().st_ino
        status_hash=run(cid,"sha256sum","/var/lib/dpkg/status").stdout
        before_indexes=run(cid,*index_argv).stdout
        with lists_lock.open("r+") as handle:
            fcntl.lockf(handle,fcntl.LOCK_EX|fcntl.LOCK_NB)
            refused=run(cid,*policy("refresh-background"),ok=False)
            assert refused.returncode==100 and "lock" in refused.stdout.lower()
            diagnostic(refused.stdout,"LOCK");marker("background_refresh_refuses_external_lists_lock")
            assert lists_lock.exists() and lists_lock.stat().st_ino==lists_inode
            assert run(cid,"sha256sum","/var/lib/dpkg/status").stdout==status_hash
            assert run(cid,*index_argv).stdout==before_indexes
            marker("blocked_refresh_preserves_indexes_database_and_lock")
        run(cid,*policy("refresh-background"));marker("native_signed_refresh")
        assert observed("UPGRADE","elite-fixture","1.0")=="MATCHED";marker("background_refresh_preserves_installed_version")
        present=run(cid,*index_argv).stdout.strip().split(" ")
        assert int(present[0])>=2 and int(present[0])<=int(present[1]),present
        marker("native_index_presence")
        data=run(cid,"/usr/bin/env","LC_ALL=C","apt-cache","policy","elite-fixture").stdout
        compare=subprocess.check_output(["java","-cp",java,"com.terminal.elite.debian.DebianAptPolicySmoke","batch-policy","arm64","elite-fixture","1.0"],input=data,text=True).rstrip("\0").split("\0")
        assert run(cid,*compare).stdout.strip()=="elite-fixture"
        marker("native_signed_catalog_candidate")
        run(cid,"apt-mark","hold","elite-fixture")
        refused=run(cid,*policy("upgrade-background"),ok=False)
        assert refused.returncode==100 and observed("UPGRADE","elite-fixture","1.0")=="MATCHED";marker("background_upgrade_held_refused")
        run(cid,"apt-mark","unhold","elite-fixture")
        run(cid,*policy("upgrade-background"))
        assert observed("UPGRADE","elite-fixture","2.0")=="MATCHED"
        marker("native_signed_candidate_install")
        marker("background_upgrade_exact_version")
        targets=run(cid,"apt-get","indextargets","--format","$(FILENAME)","Identifier: Packages").stdout.splitlines()
        assert len(targets)>=2
        run(cid,"rm","--",targets[0])
        partial=run(cid,*index_argv).stdout.strip().split(" ")
        assert 0<int(partial[0])<int(present[0]) and partial[1]==present[1],partial
        marker("native_index_partial")
        run(cid,*policy("check"));marker("native_signed_final_integrity")
        # Exact catalog parser against real installed package inventory.
        fmt=subprocess.check_output(["java","-cp",java,"com.terminal.elite.debian.DebianAptPolicySmoke","inventory-format"],text=True)
        actual=run(cid,"dpkg-query","-W",fmt).stdout
        parsed=subprocess.check_output(["java","-cp",java,"com.terminal.elite.debian.DebianAptPolicySmoke","inventory"],input=actual,text=True).splitlines()
        expected=run(cid,"dpkg-query","-W","-f="+chr(36)+"{db:Status-Status}\\t"+chr(36)+"{binary:Package}\\t"+chr(36)+"{Version}\\n").stdout
        assert set(parsed)=={line.split("\t",1)[1] for line in expected.splitlines() if line.startswith("installed\t")}
        marker("native_exact_catalog_inventory")
        # Interrupt the Java owner during a real APT postinst. The package
        # transaction must reach its natural exit and preserve fixture data.
        run(cid,"/bin/sh","-ec",'''mkdir -p /tmp/owner-fixture/DEBIAN /tmp/owner-fixture/usr/share/elite-owner-fixture
printf 'Package: elite-owner-fixture\nVersion: 1.0\nArchitecture: all\nMaintainer: Elite Test <test@example.invalid>\nDescription: Disposable owner fixture\n' >/tmp/owner-fixture/DEBIAN/control
printf '#!/bin/sh\nset -e\nprintf "ELITE_FIXTURE_POSTINST_START\\\\n"\nsleep 1\nprintf "done\\\\n" >/tmp/elite-owner-completed\n' >/tmp/owner-fixture/DEBIAN/postinst
chmod 755 /tmp/owner-fixture/DEBIAN/postinst
printf 'preserve\n' >/tmp/owner-fixture/usr/share/elite-owner-fixture/data
dpkg-deb --root-owner-group --build /tmp/owner-fixture /tmp/elite-owner-fixture.deb''')
        output=subprocess.check_output(["java","-cp",java,"com.terminal.elite.debian.DebianAptPolicySmoke","native-owner",
            "docker","exec","-i",cid,*policy("install")[:-1],"/tmp/elite-owner-fixture.deb"],text=True,timeout=40)
        print(output,flush=True)
        assert "ELITE_NATIVE_OWNER_NATURAL_EXIT" in output
        run(cid,"/bin/sh","-ec","test \"$(cat /tmp/elite-owner-completed)\" = done && test \"$(cat /usr/share/elite-owner-fixture/data)\" = preserve")
        assert observed("INSTALL","elite-owner-fixture","1.0")=="MATCHED"
        marker("native_owner_survives_java_interruption")
        run(cid,*policy("check"));marker("native_owner_final_integrity")
        # A real failing maintainer script must remain a failed operation.
        # Repair is explicit; an unrelated user sentinel must survive.
        run(cid,"/bin/sh","-ec",'''mkdir -p /tmp/recovery-fixture/DEBIAN /tmp/recovery-fixture/usr/share/elite-recovery-fixture
printf 'Package: elite-recovery-fixture\nVersion: 1.0\nArchitecture: all\nMaintainer: Elite Test <test@example.invalid>\nDescription: Disposable recovery fixture\n' >/tmp/recovery-fixture/DEBIAN/control
cat >/tmp/recovery-fixture/DEBIAN/postinst <<'EOF'
#!/bin/sh
set -e
if [ ! -f /tmp/elite-recovery-permitted ]; then
    echo ELITE_FIXTURE_CONFIGURATION_FAILED >&2
    exit 42
fi
printf 'configured\n' >/tmp/elite-recovery-completed
EOF
chmod 755 /tmp/recovery-fixture/DEBIAN/postinst
printf 'preserve\n' >/tmp/recovery-fixture/usr/share/elite-recovery-fixture/data
dpkg-deb --root-owner-group --build /tmp/recovery-fixture /tmp/elite-recovery-fixture.deb''')
        def assert_pending_inventory_rejected():
            data=run(cid,"/usr/bin/env","LC_ALL=C","/usr/bin/dpkg-query","-W",
                     "-f=${db:Status-Status}\\t${binary:Package}\\t${Architecture}\\t${Version}\\n").stdout
            rejected=subprocess.run(["java","-cp",java,
                "com.terminal.elite.debian.DebianPackageJournalSmoke","observe","INSTALL","elite-recovery-fixture","1.0"],
                input=data,text=True,stdout=subprocess.PIPE,stderr=subprocess.STDOUT,timeout=15)
            assert rejected.returncode==1 and "Inventário DPKG contém estado não final" in rejected.stdout,rejected.stdout
        failed=run(cid,*policy("install")[:-1],"/tmp/elite-recovery-fixture.deb",ok=False)
        assert failed.returncode==100 and "ELITE_FIXTURE_CONFIGURATION_FAILED" in failed.stdout
        assert_pending_inventory_rejected()
        marker("native_postinst_failure_not_install_success")
        pending_status=run(cid,"dpkg-query","-W","-f=${db:Status-Status}","elite-recovery-fixture").stdout.strip()
        assert pending_status=="half-configured",pending_status
        diagnostic_only=run(cid,*policy("check-background"),ok=False)
        assert diagnostic_only.returncode!=0 and "elite-recovery-fixture" in diagnostic_only.stdout
        assert run(cid,"dpkg-query","-W","-f=${db:Status-Status}","elite-recovery-fixture").stdout.strip()==pending_status
        marker("native_check_preserves_half_configured_state")
        failed_repair=run(cid,*policy("recover-background"),ok=False)
        assert failed_repair.returncode!=0 and "ELITE_FIXTURE_CONFIGURATION_FAILED" in failed_repair.stdout
        assert_pending_inventory_rejected()
        run(cid,"/bin/sh","-ec","test ! -e /tmp/elite-recovery-completed")
        marker("native_failed_recovery_not_reported_success")
        run(cid,"/usr/bin/touch","/tmp/elite-recovery-permitted")
        run(cid,*policy("recover-background"))
        assert observed("INSTALL","elite-recovery-fixture","1.0")=="MATCHED"
        run(cid,"/bin/sh","-ec","test \"$(cat /tmp/elite-recovery-completed)\" = configured && test \"$(cat /usr/share/elite-recovery-fixture/data)\" = preserve && test \"$(cat /tmp/elite-user-sentinel)\" = preserve")
        run(cid,*policy("check-background"))
        marker("native_explicit_recovery_after_cause_resolved")
        recovered_inventory=run(cid,"dpkg-query","-W","-f=${binary:Package} ${Version} ${db:Status-Status}\\n").stdout
        run(cid,*policy("recover-background"))
        assert run(cid,"dpkg-query","-W","-f=${binary:Package} ${Version} ${db:Status-Status}\\n").stdout==recovered_inventory
        run(cid,*policy("check-background"))
        marker("native_repeated_recovery_preserves_inventory")
        locale_sources=pathlib.Path("/usr/share/i18n")
        # Build an actual guest locale using the guest libc's localedef. The
        # source definitions are from the disposable runner, not the product.
        if (locale_sources/"locales"/"pt_BR").is_file() and (locale_sources/"charmaps"/"UTF-8.gz").is_file():
            docker("cp",str(locale_sources),cid+":/usr/share/i18n")
            run(cid,"/usr/bin/localedef","--no-archive","-i","pt_BR","-f","UTF-8","pt_BR.UTF-8")
            run(cid,"/bin/sh","-ec","LC_ALL=pt_BR.UTF-8 locale charmap | grep -Fx UTF-8; LC_ALL=pt_BR.UTF-8 locale decimal_point | grep -Fx ,")
            run(cid,"/usr/bin/env","LC_ALL=pt_BR.UTF-8",*policy("check"))
            marker("native_managed_check_under_portuguese")
        else:
            print("ELITE_APT_PORTUGUESE_LOCALE_NOT_AVAILABLE",flush=True)
    finally:
        docker("rm","-f",cid,ok=False)

# Separate disposable native ARM64 container: sudo needs setuid, so the
# no-new-privileges container above is deliberately not reused. No host
# mounts, privileged mode, user credentials or product changes. Network
# is used only for authenticated Debian package acquisition during setup.
import secrets
auth_cid=subprocess.check_output(["docker","run","-d","--rm","--network","bridge",
    image,"/bin/sleep","300"],text=True).strip()
try:
    run(auth_cid,*policy("refresh-background"))
    run(auth_cid,"/usr/bin/env","LC_ALL=C","DEBIAN_FRONTEND=noninteractive",
        "apt-get","-y","--no-install-recommends","-o","APT::Get::AllowUnauthenticated=false",
        "-o","Acquire::AllowInsecureRepositories=false","install","sudo")
    run(auth_cid,"dpkg-query","-W","-f=${Version}\\n","sudo")
    docker("network","disconnect","bridge",auth_cid)
    run(auth_cid,"/bin/sh","-ec",'''useradd -m -s /bin/sh elite-auth-pass
useradd -m -s /bin/sh elite-auth-free
useradd -m -s /bin/sh elite-auth-none
printf '%s\\n' 'elite-auth-pass ALL=(ALL:ALL) PASSWD: ALL' 'elite-auth-free ALL=(ALL:ALL) NOPASSWD: ALL' > /etc/sudoers.d/90-elite-auth-fixture
chmod 0440 /etc/sudoers.d/90-elite-auth-fixture
/usr/sbin/visudo -c''')
    password=secrets.token_urlsafe(24)
    wrong=secrets.token_urlsafe(24)
    assert password!=wrong
    # Random fixture secrets are supplied only through stdin and never logged.
    setup=subprocess.run(["docker","exec","-i",auth_cid,"/usr/sbin/chpasswd"],
        input="elite-auth-pass:"+password+"\nelite-auth-none:"+password+"\n",
        stdout=subprocess.PIPE,stderr=subprocess.STDOUT,text=True,timeout=30)
    assert setup.returncode==0
    def sudo_case(user,mode,secret,command):
        result=subprocess.run(["docker","exec","-i","--user",user,auth_cid,
            "/usr/bin/env","LC_ALL=C","/usr/bin/sudo",mode,"-k","-p","ELITE_SUDO_AUTH:","--",*command],
            input=secret,stdout=subprocess.PIPE,stderr=subprocess.STDOUT,text=True,timeout=30)
        assert password not in result.stdout and wrong not in result.stdout
        return result
    check=policy("check-background")
    baseline=run(auth_cid,"sha256sum","/var/lib/dpkg/status").stdout
    good=sudo_case("elite-auth-pass","-S",password+"\n",check)
    assert good.returncode==0 and "ELITE_SUDO_AUTH:" in good.stdout
    marker("native_sudo_password_authenticated_apt_check")
    refused=sudo_case("elite-auth-pass","-S",wrong+"\n",check)
    assert refused.returncode!=0 and "ELITE_SUDO_AUTH:" in refused.stdout and (
        "Sorry, try again." in refused.stdout or "incorrect password" in refused.stdout)
    marker("native_sudo_wrong_password_refused")
    noninteractive=sudo_case("elite-auth-pass","-n","",check)
    assert noninteractive.returncode!=0 and "password" in noninteractive.stdout.lower()
    marker("native_sudo_password_required_noninteractive_refused")
    free=sudo_case("elite-auth-free","-n","",check)
    assert free.returncode==0 and "ELITE_SUDO_AUTH:" not in free.stdout
    marker("native_sudo_passwordless_apt_check")
    noadmin=sudo_case("elite-auth-none","-S",password+"\n",check)
    assert noadmin.returncode!=0 and ("sudoers" in noadmin.stdout.lower() or "not allowed" in noadmin.stdout.lower())
    marker("native_sudo_nonadministrator_refused")
    assert run(auth_cid,"sha256sum","/var/lib/dpkg/status").stdout==baseline
    marker("native_sudo_checks_preserve_dpkg_database")
finally:
    docker("rm","-f",auth_cid,ok=False)
print("ELITE_APT_NATIVE_OK",len(passed_cases),flush=True)
