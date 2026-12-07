#!/usr/bin/env bash
set -euo pipefail
umask 077
cd "$(dirname "${BASH_SOURCE[0]}")/.."
# Pinned Debian bootstrap and compatibility inputs; official review rebuilds Elite JNI from the checked-out source.
: "${ANDROID_SDK_ROOT:?}" "${ELITE_TEST_KEY_DIR:?}" "${ELITE_LAB:?}"
input_mode="${ELITE_DEBIAN_INPUT_MODE:-pinned-apks}"
[[ "$input_mode" == pinned-apks || "$input_mode" == source-audit ]]
ELITE_DEBIAN_NATIVE_DIR="${ELITE_DEBIAN_NATIVE_DIR:-$ELITE_LAB/artifacts/debian-native-arm64-stage11}"
tools="${ELITE_ANDROID_BUILD_TOOLS:-$ANDROID_SDK_ROOT/build-tools/35.0.0}"
platform="$ANDROID_SDK_ROOT/platforms/android-35/android.jar"
out=$(mktemp -d "${ELITE_TEST_BUILD_PARENT:-/tmp}/elite-debian-pty.XXXXXX")
echo "BUILD_DIR=$out"
variant="${1:-pty}"
[[ "$variant" == pty || "$variant" == offline || "$variant" == ui || "$variant" == preview || "$variant" == audit || "$variant" == review ]]
mkdir -p "$out/assets" "$out/stage/lib/arm64-v8a" "$out/classes" "$out/dex"
if [[ "$input_mode" == source-audit ]]; then
    [[ "$variant" == audit ]] || { echo "Source candidates are audit-only" >&2; exit 1; }
    : "${ELITE_DEBIAN_ROOTFS_FILE:?}"
    # The public audit builds JNI below from this checkout, not from a historical APK or external ELF.
    printf '%s  %s\n' f4174763674745d5aa978ea067da5da0c9d9bf0d9e780f3a5d12d6379f99de0a "$ELITE_DEBIAN_ROOTFS_FILE" | sha256sum -c -
    cp "$ELITE_DEBIAN_ROOTFS_FILE" "$out/assets/rootfs.tar.gz"
    echo ELITE_PUBLIC_ROOTFS_PIN_OK
else
    : "${ELITE_DEBIAN_PROBE_APK:?}" "${ELITE_TEST_BASE_APK:?}"
printf '%s  %s\n' 4d43c1d1690988c6bbb86d661fbf023c7be692de2940b1ab1578a7f67780a6dd "$ELITE_DEBIAN_PROBE_APK" 1f1345445ac6a91f42380b706c6d67dc96e6dec0e328653c1c4f1f4e33a2a822 "$ELITE_TEST_BASE_APK" | sha256sum -c -
"$tools/apksigner" verify "$ELITE_DEBIAN_PROBE_APK"
"$tools/apksigner" verify "$ELITE_TEST_BASE_APK"
mkdir -p "$out/assets" "$out/stage/lib/arm64-v8a" "$out/classes" "$out/dex"
python3 - "$ELITE_DEBIAN_PROBE_APK" "$ELITE_TEST_BASE_APK" "$out" "$variant" <<'PY'
import sys,hashlib
from zipfile import ZipFile
from pathlib import Path
p,j,out=Path(sys.argv[1]),Path(sys.argv[2]),Path(sys.argv[3])
variant=sys.argv[4]
items={
"assets/rootfs.tar.gz":"f4174763674745d5aa978ea067da5da0c9d9bf0d9e780f3a5d12d6379f99de0a",
"lib/arm64-v8a/libelite_jni.so":"4452244fc99c1d1b92b606039190879791ce310898258ed2b497d3731576db5f"}
for name,sha in items.items():
 if variant=="review" and name.endswith("/libelite_jni.so"): continue
 with ZipFile(j if name.endswith("/libelite_jni.so") else p) as z:
  assert z.namelist().count(name)==1
  data=z.read(name)
 assert hashlib.sha256(data).hexdigest()==sha,name
 (out/(name if name.startswith("assets/") else "stage/"+name)).write_bytes(data)
print("PINNED_DEBIAN_BOOTSTRAP_OK" if variant=="review" else "PINNED_DEBIAN_BOOTSTRAP_JNI_OK")
PY
fi
# Both the disposable source audit and production-shaped review build JNI from this checkout.
# Reuse the official pinned NDK and CMake configuration already used in CI.
if [[ "$variant" == review || "$input_mode" == source-audit ]]; then
    ndk="$ANDROID_SDK_ROOT/ndk/27.2.12479018"
    if [[ ! -f "$ndk/build/cmake/android.toolchain.cmake" ]]; then
        echo "Official review requires pinned NDK 27.2.12479018" >&2
        exit 1
    fi
    grep -qx 'Pkg.Revision = 27.2.12479018' "$ndk/source.properties"
    cmake -S . -B "$out/native" -DCMAKE_BUILD_TYPE=Release \
        -DCMAKE_TOOLCHAIN_FILE="$ndk/build/cmake/android.toolchain.cmake" \
        -DANDROID_ABI=arm64-v8a -DANDROID_PLATFORM=android-21 \
        -DANDROID_SUPPORT_FLEXIBLE_PAGE_SIZES=ON -DELITE_BUILD_JNI=ON -DBUILD_TESTING=OFF
    cmake --build "$out/native" -j2
    lib="$out/native/libelite_jni.so"
    test -f "$lib"
    python3 scripts/verificar-exportacoes-jni.py "$lib"
    python3 - "$lib" <<'ELF'
import re,subprocess,sys
p=sys.argv[1]
def read(*args):return subprocess.check_output(['readelf',*args,p],text=True)
h=read('-h'); assert re.search(r'Class:\s+ELF64',h) and re.search(r'Machine:\s+AArch64',h)
assert re.search(r'Type:\s+DYN',h)
segments=[l.split() for l in read('-lW').splitlines() if l.strip().startswith('LOAD ')]
assert segments
for f in segments:
 assert int(f[-1],16)>=16384 and int(f[1],16)%16384==int(f[2],16)%16384
 assert not ('W' in ''.join(f[6:-1]) and 'E' in ''.join(f[6:-1]))
assert '(TEXTREL)' not in read('-dW')
print('ELITE_JNI_ARM64_16K_OK')
ELF
    install -m 644 "$lib" "$out/stage/lib/arm64-v8a/libelite_jni.so"
    echo "JNI_SHA256=$(sha256sum "$lib" | cut -d' ' -f1)"
    echo ELITE_JNI_SOURCE_BUILD_OK
fi
# Source-built compatibility components validated in the stage 11 audit.
python3 - "$ELITE_DEBIAN_NATIVE_DIR" "$out/stage/lib/arm64-v8a" "$input_mode" <<'NATIVE'
from pathlib import Path
import hashlib,sys
source,target=map(Path,sys.argv[1:3]); mode=sys.argv[3]
expected={
"libprobe_proot.so":"3c1b35b1963e1774e28fed41eae8ba91ebf22e639723498e8c4f2c2e3ffd4d19",
"libprobe_loader.so":"4765fd0139fa54a1fd959fc0e4c7745a78b415bef3bd61f618d92d925c12bd76",
"libtalloc.so":"8b34a74797a49d22159aca4119423ab1a12cc0d95b284f5b06afa2f28e44a304",
"libandroid-shmem.so":"415e6449a41416fe50aa2b56b4d0d97901c989af1474e8f5f4355225efa106a2"}
if mode == "source-audit":
    # The source-only variant is disposable, never review/production.
    # It validates the manifest produced by the isolated source build.
    import re
    records={}
    for line in (source/"SHA256SUMS").read_text().splitlines():
        sha,name=line.split(maxsplit=1)
        assert name in expected and name not in records and re.fullmatch("[0-9a-f]{64}",sha)
        records[name]=sha
    assert set(records)==set(expected)
    expected=records
for name,sha in expected.items():
    p=source/name
    assert p.is_file() and not p.is_symlink(), name
    data=p.read_bytes()
    assert hashlib.sha256(data).hexdigest()==sha,name
    (target/name).write_bytes(data)
print("ELITE_SOURCE_NATIVE_CANDIDATE_HASHES_OK" if mode=="source-audit" else "ELITE_SOURCE_NATIVE_HASHES_OK")
NATIVE
if [[ "$variant" == offline || "$variant" == ui || "$variant" == preview || "$variant" == audit || "$variant" == review ]]; then
    cp -a android/product/assets/. "$out/assets/"
    # Package the candidate Linux monitor in the source-only audit. Do not
    # activate it in the existing generation or change the approved rootfs.
    if [[ "$input_mode" == source-audit ]]; then
        python3 scripts/preparar-monitor-elite.py build "$out/assets/linux-elite" "${ELITE_MONITOR_CC:-aarch64-linux-gnu-gcc}"
    fi
    python3 - "$ELITE_LAB/artifacts/debian-security-20261202" "$out/assets/security" <<'SECURITY'
import sys,hashlib,json
from pathlib import Path
source,target=map(Path,sys.argv[1:])
target.mkdir()
records=json.loads(Path("docs/insumos/debian-security-debs.json").read_text())
assert set(records)=={"libzstd1","login.defs","passwd"}
for name,record in records.items():
    path=source/(name+".deb")
    assert path.is_file() and not path.is_symlink()
    data=path.read_bytes()
    assert len(data)==int(record["Size"]) and hashlib.sha256(data).hexdigest()==record["SHA256"],name
    (target/path.name).write_bytes(data)
print("ELITE_OFFLINE_SECURITY_DEBS_PINNED_OK")
SECURITY
    mapfile -t java_sources < <(find java/com/terminal/elite/engine android/java/com/terminal/elite/engine android/java/com/terminal/elite/debian android/debiantest/java -name '*.java' -print | sort)
    java_sources+=(android/java/com/terminal/elite/packages/PackageQuerySocket.java)
    java_sources+=(android/java/com/terminal/elite/product/EliteAccountPanel.java android/java/com/terminal/elite/product/EliteSetupPanel.java android/java/com/terminal/elite/product/EliteDialogs.java android/java/com/terminal/elite/product/BlackNeonScreen.java android/java/com/terminal/elite/product/DirectoryPicker.java android/java/com/terminal/elite/product/StorageLocations.java android/java/com/terminal/elite/product/SecondaryScreens.java android/java/com/terminal/elite/product/PackageCatalogDialog.java)
    manifest=android/debiantest/AndroidManifest.xml
    if [[ "$variant" == offline ]]; then
        # Disposable test only; actual Android UID has no INTERNET permission.
        manifest="$out/AndroidManifest.xml"
        sed '/<uses-permission android:name="android.permission.INTERNET"/d' android/debiantest/AndroidManifest.xml > "$manifest"
    fi
    if [[ "$variant" == audit ]]; then
        manifest="$out/AndroidManifest.xml"
        python3 - "$manifest" <<'MANIFEST'
import sys,xml.etree.ElementTree as E
ns='http://schemas.android.com/apk/res/android'; E.register_namespace('android',ns)
tree=E.parse('android/debiantest/AndroidManifest.xml'); root=tree.getroot(); original=root.get('package')
root.set('package','com.terminal.elite.debian.audit')
for node in root.iter():
 name=node.get('{'+ns+'}name','')
 if node.tag in ('application','activity','service','instrumentation') and name.startswith('.'):
  node.set('{'+ns+'}name',original+name)
 if node.tag=='instrumentation':node.set('{'+ns+'}targetPackage',root.get('package'))
 if node.tag=='application':node.set('{'+ns+'}label','Terminal Elite Auditoria')
tree.write(sys.argv[1],encoding='utf-8',xml_declaration=True)
MANIFEST
    fi
    if [[ "$variant" == preview || "$variant" == review ]]; then
        # Same runtime and resources, without instrumentation entry points.
        filtered=()
        for file in "${java_sources[@]}"; do
            [[ "$file" == *Instrumentation.java ]] || filtered+=("$file")
        done
        java_sources=("${filtered[@]}")
        manifest="$out/AndroidManifest.xml"
        sed '/<instrumentation /d' android/debiantest/AndroidManifest.xml > "$manifest"
        if [[ "$variant" == review ]]; then
            # Local owner evaluation only; official identity, unsigned until the
            # separate permanent-signing guard approves the candidate.
            python3 - "$manifest" <<'REVIEW'
import sys,xml.etree.ElementTree as E
ns='http://schemas.android.com/apk/res/android'; E.register_namespace('android',ns)
tree=E.parse(sys.argv[1]);root=tree.getroot();original=root.get('package')
assert original=='com.terminal.elite.debian.test'
assert not root.findall('instrumentation')
root.set('package','com.terminal.elite')
root.set('{'+ns+'}sharedUserId','com.terminal.elite')
root.set('{'+ns+'}versionCode','1090')
root.set('{'+ns+'}versionName','1.0.5')
for node in root.iter():
 name=node.get('{'+ns+'}name','')
 if node.tag in ('application','activity','service') and name.startswith('.'):
  node.set('{'+ns+'}name',original+name)
tree.write(sys.argv[1],encoding='utf-8',xml_declaration=True)
REVIEW
        fi
    fi
    "$tools/aapt2" compile --dir android/product/res -o "$out/visual.zip"
    resource_args=("$out/visual.zip")
else
    java_sources=(java/com/terminal/elite/engine/NativeSession.java android/debianprobe/java/com/terminal/elite/debian/probe/PtyProbe.java)
    manifest=android/debianprobe/AndroidManifest.xml
    resource_args=()
fi
classpath="$platform"
extra_dex=()
link_args=()
if [[ "$variant" != pty ]]; then
    apksig="$ANDROID_SDK_ROOT/build-tools/35.0.0/lib/apksigner.jar"
    printf '%s  %s\n' 00ef9948f843fe395d2440ae3ef41405b8040a6d5d46493bd1902ac0ee6deae7 "$apksig" | sha256sum -c -
    python3 - "$apksig" "$out/apksig.jar" <<'APKSIG'
import sys
from zipfile import ZipFile
with ZipFile(sys.argv[1]) as source, ZipFile(sys.argv[2],"w") as target:
    for name in source.namelist():
        if name.startswith("com/android/apksig/") and name.endswith(".class"):
            target.writestr(name,source.read(name))
APKSIG
    cp "$ANDROID_SDK_ROOT/build-tools/35.0.0/NOTICE.txt" "$out/assets/licencas/Android-build-tools-35-NOTICE.txt"
    classpath="$platform:$out/apksig.jar"
    extra_dex+=("$out/apksig.jar")
    if [[ "$manifest" != "$out/AndroidManifest.xml" ]]; then
        cp "$manifest" "$out/AndroidManifest.xml"; manifest="$out/AndroidManifest.xml"
    fi
    python3 scripts/preparar-workmanager.py "$ELITE_LAB/artifacts/workmanager-2.10.5" "$out/workmanager" "$manifest"
    mkdir -p "$out/r"
    work_res=()
    for dir in "$out"/workmanager/res/*; do
        [[ -d "$dir" ]] || continue
        archive="$out/workmanager-$(basename "$dir").zip"
        "$tools/aapt2" compile --dir "$dir" -o "$archive"
        work_res+=(-R "$archive")
    done
    link_args=(--auto-add-overlay --java "$out/r" --extra-packages "$(cat "$out/workmanager/packages.txt")")
    resource_args=("${work_res[@]}" -R "$out/visual.zip")
    for jar in "$out"/workmanager/jars/*.jar; do
        classpath="$classpath:$jar";extra_dex+=("$jar")
    done
    cp -a "$out/workmanager/notices" "$out/assets/licencas/workmanager"
    cp docs/insumos/workmanager-dependencias.json "$out/assets/licencas/workmanager/INVENTARIO.json"
    if [[ -d "$out/workmanager/stage/META-INF" ]]; then cp -a "$out/workmanager/stage/META-INF" "$out/stage/"; fi

fi
 "$tools/aapt2" link -I "$platform" --manifest "$manifest" -A "$out/assets" -o "$out/base.apk" "${link_args[@]}" "${resource_args[@]}"
if [[ -d "$out/r" ]]; then
    while IFS= read -r file; do java_sources+=("$file"); done < <(find "$out/r" -name '*.java' | sort)
fi
javac --release 8 -encoding UTF-8 -Xlint:all,-options -Werror -cp "$classpath" -d "$out/classes" "${java_sources[@]}"
mapfile -t classes < <(find "$out/classes" -name '*.class' -print | sort)
"$tools/d8" --release --min-api 29 --lib "$platform" --output "$out/dex" "${classes[@]}" "${extra_dex[@]}"
cp "$out"/dex/classes*.dex "$out/stage/"
(cd "$out/stage" && zip -q -0 "$out/base.apk" classes*.dex lib/arm64-v8a/*.so)
if [[ -d "$out/stage/META-INF" ]]; then (cd "$out/stage" && zip -q -r "$out/base.apk" META-INF); fi
"$tools/zipalign" -P 16 -f 4 "$out/base.apk" "$out/aligned.apk"
if [[ "$variant" == review ]]; then
    apk="$out/Terminal-Elite-1090-1.0.5-unsigned.apk"
    cp "$out/aligned.apk" "$apk"
    python3 scripts/verificar-identidade-produto.py unsigned "$apk" --aapt2 "$tools/aapt2"
else
    apk="$out/debian-$variant-probe.apk"
    "$tools/apksigner" sign --ks "$ELITE_TEST_KEY_DIR/test-only.p12" --ks-pass pass:android --key-pass pass:android --v4-signing-enabled false --out "$apk" "$out/aligned.apk"
    "$tools/apksigner" verify "$apk"
fi
"$tools/zipalign" -c -P 16 4 "$apk"
sha256sum "$apk"
echo "APK=$apk"
if [[ "$variant" == review || "$input_mode" == source-audit ]]; then
    python3 - "$apk" "$out/native/libelite_jni.so" <<'JNI'
from zipfile import ZipFile
from pathlib import Path
import hashlib,sys
with ZipFile(sys.argv[1]) as z:
    name="lib/arm64-v8a/libelite_jni.so"
    assert z.namelist().count(name)==1
    actual=hashlib.sha256(z.read(name)).hexdigest()
    assert actual==hashlib.sha256(Path(sys.argv[2]).read_bytes()).hexdigest()
    assert actual!="4452244fc99c1d1b92b606039190879791ce310898258ed2b497d3731576db5f"
    print("ELITE_PACKAGED_JNI_SOURCE_SHA256_OK",actual)
JNI
fi
python3 - "$apk" <<'CHECK'
import io,sys,tarfile
from zipfile import ZipFile
with ZipFile(sys.argv[1]) as z:
 allowed={'assets/security/'+n+'.deb' for n in ('libzstd1','login.defs','passwd')}
 assert not any(n.endswith('.apk') or (n.endswith('.deb') and n not in allowed) for n in z.namelist())
 # Keep the retired Android userland/catalog out of every active Debian build.
 for name in z.namelist():
  assert not name.startswith('assets/runtime/'),name
  assert not any(name.endswith('/'+lib) for lib in ('libelite_dash.so','libelite_node.so')),name
 # DEX backend isolation is verified independently below.
 with tarfile.open(fileobj=io.BytesIO(z.read('assets/rootfs.tar.gz')),mode='r:gz') as t:
  members=t.getmembers()
  assert len(members)<5000
  assert all(not m.name.startswith('/') and '..' not in m.name.split('/') and (m.isfile() or m.isdir() or m.issym()) and not m.mode&0o6000 for m in members)
  st=next(m for m in members if m.name.lstrip('./')=='var/lib/dpkg/status')
  names={line.split(': ',1)[1] for line in t.extractfile(st).read().decode().splitlines() if line.startswith('Package: ')}
  assert len(names)==78
  assert not names.intersection({'nodejs','npm','git','python3','gcc','tree'})
  print('DEBIAN_MINIMAL_INVENTORY_OK',len(names))
CHECK
python3 scripts/verificar-dex-debian.py "$apk" "$variant"
if [[ "$input_mode" == source-audit ]]; then
    python3 scripts/preparar-monitor-elite.py verify "$apk"
fi
if [[ "$variant" == offline || "$variant" == ui || "$variant" == audit || "$variant" == preview || "$variant" == review ]]; then
    python3 scripts/auditar-apk-debian.py "$apk" --aapt2 "$tools/aapt2" --variant "$variant" --output "$out/security-inventory.json" --require-independent
fi
echo DEBIAN_PTY_APK_OK
