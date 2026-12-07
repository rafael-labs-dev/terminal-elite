#!/usr/bin/env python3
"""Run the exact policy arguments against disposable Debian, not Android/PRoot."""
import fcntl
import os
import pathlib
import subprocess
import sys
import tempfile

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
def marker(label):
    print("ELITE_APT_NATIVE_CASE_OK",label,flush=True)
with tempfile.TemporaryDirectory() as temp:
    lock=pathlib.Path(temp)/"lock-frontend"
    lock.touch()
    cid=subprocess.check_output(["docker","run","-d","--rm","--network","none",
        "--cap-drop","ALL","--cap-add","CHOWN","--cap-add","DAC_OVERRIDE","--cap-add","FOWNER",
        "--cap-add","SETUID","--cap-add","SETGID","--cap-add","SYS_CHROOT",
        "--security-opt","no-new-privileges","--mount",f"type=bind,src={lock},dst=/var/lib/dpkg/lock-frontend",
        image,"/bin/sleep","300"],text=True).strip()
    try:
        run(cid,"/bin/sh","-c","test \"$(dpkg --print-architecture)\" = arm64 && test \"$(cat /etc/debian_version)\" = 13.8")
        run(cid,*policy("check"));marker("clean_check")
        run(cid,"/bin/sh","-ec",'''mkdir -p /tmp/fixture/DEBIAN /tmp/fixture/usr/share/elite-fixture
printf 'Package: elite-fixture\\nVersion: 1.0\\nArchitecture: all\\nMaintainer: Elite Test <test@example.invalid>\\nDescription: Disposable test\\n' > /tmp/fixture/DEBIAN/control
printf 'preserve\\n' > /tmp/fixture/usr/share/elite-fixture/data
dpkg-deb --root-owner-group --build /tmp/fixture /tmp/elite-fixture.deb
dpkg --unpack /tmp/elite-fixture.deb''')
        p=run(cid,*policy("check"),ok=False)
        assert p.returncode!=0 and "elite-fixture" in p.stdout;marker("audit_detects_unconfigured")
        run(cid,*policy("recover"));marker("explicit_recovery")
        run(cid,"/bin/sh","-ec","test \"$(dpkg-query -W -f=\${db:Status-Status} elite-fixture)\" = installed && test \"$(cat /usr/share/elite-fixture/data)\" = preserve")
        run(cid,*policy("check"));marker("recovery_postcondition")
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
        run(cid,*policy("check"));marker("lock_release_preserves_database")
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
        run(cid,"/bin/sh","-ec","dpkg -r elite-dependent; test \"$(cat /usr/share/elite-fixture/data)\" = preserve")
        run(cid,"/bin/sh","-ec",'''sed -i 's/Package: elite-conflict/Package: elite-fixture/; s/Version: 1.0/Version: 2.0/; /^Conflicts:/d' /tmp/fixture/DEBIAN/control
mv /tmp/fixture/usr/share/elite-conflict /tmp/fixture/usr/share/elite-fixture
dpkg-deb --root-owner-group --build /tmp/fixture /tmp/elite-fixture-v2.deb
apt-mark hold elite-fixture''')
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
        print("ELITE_APT_NATIVE_OK 28",flush=True)
    finally:
        docker("rm","-f",cid,ok=False)
