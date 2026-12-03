#!/usr/bin/env python3
"""Fail closed on product package, shared UID, release version, ABI or certificate."""
import argparse
import hashlib
import os
import re
import subprocess
import sys
from pathlib import Path

PACKAGE = "com.terminal.elite"
CERT = "9f543792feed96f5b7d95c83372744caf96bf2de47cd60194e4902438fb9d86d"
BASE_VERSION = 1033

def run(*args):
    return subprocess.check_output(args, stderr=subprocess.PIPE, timeout=120)

def require(condition, message):
    if not condition:
        raise ValueError(message)

def check_identity(badging, manifest, baseline=False):
    match = re.search(r"^package: name='([^']+)' versionCode='([0-9]+)'", badging, re.M)
    require(match is not None, "Manifest package/version unavailable")
    require(match.group(1) == PACKAGE, "Unexpected applicationId")
    version = int(match.group(2))
    require(version == BASE_VERSION if baseline else version > BASE_VERSION, "Unexpected versionCode")
    uid = re.findall(r'(?m)^\s*A: (?:http://schemas.android.com/apk/res/android:|android:)sharedUserId(?:\(0x[0-9a-fA-F]+\))?="([^"]+)"', manifest)
    require(uid == [PACKAGE], "sharedUserId absent or unexpected")
    # A maximum SDK can silently change shared UID membership on new installations.
    require(not re.search(r'(?m)^\s*A: (?:http://schemas.android.com/apk/res/android:|android:)sharedUserMaxSdkVersion\b',manifest),
            "sharedUserMaxSdkVersion requires a separately approved migration")
    abi = re.search(r"^native-code:\s*(.*)$", badging, re.M)
    require(abi is not None and re.findall(r"'([^']+)'",abi.group(1)) == ["arm64-v8a"], "Unexpected native ABI")
    return version

def check_signature(output):
    require(re.search(r"(?m)^Verifies\s*$",output) is not None, "APK verification unsuccessful")
    require(re.findall(r"(?m)^Number of signers:\s*(\d+)\s*$",output)==["1"],"Unexpected number of signers")
    require(re.findall(r"(?m)^Signer #\d+ certificate SHA-256 digest:\s*([0-9a-fA-F]{64})\s*$",output)==[CERT],"Certificate mismatch")
    for scheme in ("v2","v3"):
        require(re.search(r"(?m)^Verified using "+scheme+r" scheme \([^\n]+\): true\s*$",output) is not None,scheme+" verification absent")

def check_apk(args):
    apk=str(args.apk)
    version=check_identity(run(args.aapt2,"dump","badging",apk).decode(),
                           run(args.aapt2,"dump","xmltree",apk,"--file","AndroidManifest.xml").decode(),
                           args.baseline)
    if args.mode=="signed":
        # Verify the real manifest SDK first. Then exercise the v2-only API
        # range as well: a minSdk >= 28 can otherwise report v2=false even
        # when a valid v2 signature is present. Never change the manifest.
        run(args.apksigner,"verify",apk)
        check_signature(run(args.apksigner,"verify","--min-sdk-version","24","--verbose","--print-certs",apk).decode())
    print("PASS",PACKAGE,"versionCode",version,args.mode)

def check_keystore(args):
    # Only the public certificate leaves keytool; the password is read from the environment.
    require(bool(os.environ.get("ELITE_PASSWORD")),"ELITE_PASSWORD unavailable")
    keyargs=("-keystore",str(args.keystore),"-storetype","PKCS12","-alias","terminal-elite","-storepass:env","ELITE_PASSWORD")
    info=run(args.keytool,"-J-Duser.language=en","-J-Duser.country=US","-list","-v",*keyargs).decode()
    require(re.search(r"(?m)^Entry type: PrivateKeyEntry\s*$",info) is not None,"Alias is not a private key entry")
    public=run(args.keytool,"-exportcert",*keyargs)
    require(hashlib.sha256(public).hexdigest()==CERT,"Permanent certificate mismatch")
    print("PASS permanent certificate and alias")

def main():
    p=argparse.ArgumentParser()
    sub=p.add_subparsers(dest="mode",required=True)
    for name in ("unsigned","signed"):
        s=sub.add_parser(name)
        s.add_argument("apk",type=Path)
        s.add_argument("--aapt2",required=True)
        s.add_argument("--apksigner",default="apksigner")
        s.add_argument("--baseline",action="store_true",help="Only historical 1033 audit; never use for a new release")
    s=sub.add_parser("keystore")
    s.add_argument("keystore",type=Path)
    s.add_argument("--keytool",default="keytool")
    a=p.parse_args()
    try:
        if a.mode=="keystore": check_keystore(a)
        else: check_apk(a)
    except (ValueError,OSError,subprocess.SubprocessError) as e:
        # Never emit subprocess stderr or environment/secret values.
        print("FAIL:",str(e) if isinstance(e,ValueError) else type(e).__name__,file=sys.stderr)
        return 1
    return 0
if __name__=="__main__":
    sys.exit(main())
