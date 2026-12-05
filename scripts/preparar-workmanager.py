#!/usr/bin/env python3
"""Materialize pinned AndroidX runtime, preserving exact resource/manifest declarations."""
import hashlib
import io
import json
from pathlib import Path, PurePosixPath
import sys
import xml.etree.ElementTree as E
from zipfile import ZipFile

A = "{http://schemas.android.com/apk/res/android}"
T = "{http://schemas.android.com/tools}"
E.register_namespace("android", A[1:-1])
def require(ok, msg):
    if not ok:
        raise ValueError(msg)
def safe(name):
    p=PurePosixPath(name)
    return not p.is_absolute() and ".." not in p.parts and "\\" not in name
def unpack(source, output, manifest):
    records=json.loads(Path("docs/insumos/workmanager-dependencias.json").read_text())
    output.mkdir()
    jars=output/"jars";jars.mkdir()
    res=output/"res";res.mkdir()
    notices=output/"notices";notices.mkdir()
    services={}
    namespaces=set()
    classes=set()
    root=E.parse(manifest).getroot()
    app=root.find("application"); pkg=root.get("package")
    def jar(data,dest):
        with ZipFile(io.BytesIO(data)) as z, ZipFile(dest,"w") as out:
            for name in z.namelist():
                require(safe(name),"Unsafe JAR path")
                if name.startswith("META-INF/services/") and not name.endswith("/"):
                    services.setdefault(name,set()).update(x.strip() for x in z.read(name).decode().splitlines() if x.strip() and not x.lstrip().startswith("#"))
                if name.endswith(".class") and not name.startswith("META-INF/"):
                    require(name not in classes,"Duplicate class "+name)
                    classes.add(name);out.writestr(name,z.read(name))
                if any(x in name.upper() for x in ("LICENSE","NOTICE","COPYING")) and name.startswith("META-INF/") and not name.endswith("/"):
                    target=notices/(dest.stem+"-"+name.replace("/","_"))
                    target.write_bytes(z.read(name))
    for entry in records:
        name=entry["name"]
        f=source/name;data=f.read_bytes()
        require(len(data)==entry["size"] and hashlib.sha256(data).hexdigest()==entry["sha256"],"Dependency hash "+name)
        pom=f.with_suffix(".pom")
        require(hashlib.sha256(pom.read_bytes()).hexdigest()==entry["pom_sha256"],"POM hash "+name)
        (notices/(pom.name+".txt")).write_bytes(pom.read_bytes())
        if name.endswith(".aar"):
            with ZipFile(io.BytesIO(data)) as z:
                lib=E.fromstring(z.read("AndroidManifest.xml"));namespaces.add(lib.get("package"))
                for n in z.namelist():
                    require(safe(n),"Unsafe AAR path")
                    if n.startswith("res/") and not n.endswith("/"):
                        dst=res/f.stem/n[4:];dst.parent.mkdir(parents=True,exist_ok=True);dst.write_bytes(z.read(n))
                    elif n=="classes.jar" or n.startswith("libs/") and n.endswith(".jar"):
                        jar(z.read(n),jars/(f.stem+"-"+n.replace("/","_")))
                    elif n.startswith("META-INF/") and not n.endswith("/") and any(x in PurePosixPath(n).name.upper() for x in ("LICENSE","NOTICE","COPYING","COPYRIGHT","THIRD-PARTY","THIRD_PARTY")):
                        # AAR-level notices are not necessarily present in classes.jar.
                        target=notices/(f.stem+"-aar-"+n.replace("/","_"))
                        require(not target.exists(),"Duplicate AAR notice "+n)
                        target.write_bytes(z.read(n))
                if name.startswith("work-runtime-"):
                    for node in lib:
                        if node.tag=="uses-permission":
                            if not any(x.get(A+"name")==node.get(A+"name") for x in root.findall("uses-permission")):
                                root.insert(1,node)
                    for node in lib.find("application"):
                        if node.tag not in ("receiver","service"):continue
                        if node.get(A+"name")=="androidx.work.impl.diagnostics.DiagnosticsReceiver":continue
                        for child in node.iter():
                            child.attrib={k:v for k,v in child.attrib.items() if not k.startswith(T)}
                        app.append(node)
                if name.startswith("room-runtime-"):
                    for node in lib.find("application"):
                        if node.tag=="service":
                            node.attrib={k:v for k,v in node.attrib.items() if not k.startswith(T)}
                            app.append(node)
                if name.startswith("core-1.12.0"):
                    for node in lib:
                        if node.tag in ("permission","uses-permission"):
                            node.attrib={k:v.replace("$"+"{applicationId}",pkg) for k,v in node.attrib.items() if not k.startswith(T)}
                            root.insert(1,node)
        else:
            jar(data,jars/name)
    for name,lines in services.items():
        dst=output/"stage"/name;dst.parent.mkdir(parents=True,exist_ok=True)
        dst.write_text("\n".join(sorted(lines))+"\n")
    (output/"packages.txt").write_text(":".join(sorted(namespaces)))
    E.ElementTree(root).write(manifest,encoding="utf-8",xml_declaration=True)
    print("ELITE_WORKMANAGER_RUNTIME_PINNED",len(records),len(classes))
if __name__=="__main__":
    unpack(*map(Path,sys.argv[1:]))
