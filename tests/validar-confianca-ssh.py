#!/usr/bin/env python3
"""Native ARM64 OpenSSH trust regression. Not Android/PRoot proof."""
import errno
import os
import pathlib
import pty
import re
import select
import subprocess
import sys
import time

root = pathlib.Path(__file__).resolve().parents[1]
source = (root / "android/java/com/terminal/elite/debian/DebianConnections.java").read_text()
start = source.index('Collections.addAll(args,f.sftp?"/usr/bin/sftp":"/usr/bin/ssh"')
end = source.index("if(f.key.isEmpty())", start)
# Parse the static option pairs from the actual production launch contract.
block = source[start:end]
opts = re.findall(r'"-o","([^"]+)"', block)
# UserKnownHostsFile is a Java concatenation; resolve the fixture home below.
assert opts.count("UserKnownHostsFile=") == 1
opts.remove("UserKnownHostsFile=")
assert opts.count("StrictHostKeyChecking=ask") == 1
assert "VerifyHostKeyDNS=no" in opts and "UpdateHostKeys=no" in opts
assert "HashKnownHosts=yes" in opts and "GlobalKnownHostsFile=/dev/null" in opts
assert '"-F","/dev/null"' in block
assert '"UserKnownHostsFile="+home+"/.ssh/elite_known_hosts"' in block
assert '"PreferredAuthentications=publickey","-i",home+"/.ssh/"+f.key' in source
assert 'metadata.equals("600:1")||metadata.equals("644:1")' in source and 'Files.isRegularFile(trust,LinkOption.NOFOLLOW_LINKS)' in source
assert '"/bin/chmod","0600",home+"/.ssh/elite_known_hosts"' not in source
server_source=(root / "android/java/com/terminal/elite/debian/DebianRemote.java").read_text()
forward_line=re.search(r'"\s*(DisableForwarding yes\\n[^"]+)"',server_source)
assert forward_line is not None, "Missing managed forwarding policy"
forward_policy=forward_line.group(1).replace("\\n","\n")
assert set(forward_policy.splitlines())=={
    "DisableForwarding yes","AllowStreamLocalForwarding no","AllowTcpForwarding no",
    "AllowAgentForwarding no","X11Forwarding no","PermitTunnel no","GatewayPorts no"}


def run(*args, timeout=45):
    p = subprocess.run(args, stdout=subprocess.PIPE, stderr=subprocess.STDOUT, timeout=timeout)
    if p.returncode:
        raise RuntimeError("command failed: " + str(args[:4]) + "\n" + p.stdout.decode(errors="replace")[-3000:])
    return p.stdout

cid = run("docker", "run", "-d", "--rm", "--security-opt", "no-new-privileges",
          sys.argv[1], "/bin/sleep", "420").decode().strip()
def guest(*args, user=None, timeout=45):
    cmd = ["docker", "exec"] + (["--user", user] if user else []) + [cid]
    return run(*cmd, *args, timeout=timeout)

def ssh_args(sftp=False):
    args = ["/usr/bin/sftp" if sftp else "/usr/bin/ssh", "-F", "/dev/null"]
    for option in opts:
        args += ["-o", option]
    args += ["-o", "UserKnownHostsFile=/home/elite-client/.ssh/elite_known_hosts",
             "-o", "PreferredAuthentications=publickey", "-i", "/home/elite-client/.ssh/client",
             "-P" if sftp else "-p", "2222"]
    return args

def interactive(args, response=None, fingerprint=None):
    master, slave = pty.openpty()
    process = subprocess.Popen(["docker", "exec", "-it", "--user", "elite-client", cid,
                                "/usr/bin/env", "LC_ALL=C", "TERM=xterm", *args],
                               stdin=slave, stdout=slave, stderr=slave, close_fds=True)
    os.close(slave)
    output = bytearray()
    replied = False
    try:
        end = time.monotonic() + 30
        while time.monotonic() < end:
            readable, _, _ = select.select([master], [], [], 0.2)
            if readable:
                try:
                    data = os.read(master, 8192)
                except OSError as e:
                    if e.errno == errno.EIO:
                        break
                    raise
                if not data:
                    break
                output.extend(data)
                assert len(output) < 65536
            if response is not None and not replied and b"Are you sure you want to continue connecting" in output:
                assert fingerprint is not None and fingerprint.encode() in output, "fingerprint not displayed"
                # Test responses are sent only after the native prompt.
                os.write(master, response.encode() + b"\n")
                replied = True
            if process.poll() is not None and not readable:
                break
        code = process.wait(timeout=4)
        if response is not None:
            assert replied, "TOFU prompt not observed"
        return code, bytes(output)
    finally:
        os.close(master)
        if process.poll() is None:
            process.kill()
            process.wait()

try:
    assert guest("dpkg", "--print-architecture").strip() == b"arm64"
    guest("/bin/sh", "-ec", "printf '#!/bin/sh\\nexit 101\\n' >/usr/sbin/policy-rc.d; chmod 755 /usr/sbin/policy-rc.d")
    guest("apt-get", "-o", "APT::Update::Error-Mode=any",
          "-o", "Acquire::AllowInsecureRepositories=false",
          "-o", "Acquire::AllowDowngradeToInsecureRepositories=false", "update", timeout=100)
    guest("/usr/bin/env", "DEBIAN_FRONTEND=noninteractive", "apt-get", "-y",
          "--no-install-recommends", "--no-remove", "-o", "APT::Get::AllowUnauthenticated=false",
          "install", "openssh-client", "openssh-server", timeout=140)
    run("docker", "network", "disconnect", "bridge", cid)
    guest("/bin/sh", "-ec", r'''
        useradd -m -s /bin/sh elite-client
        useradd -m -s /bin/sh elite-peer
        passwd -d elite-peer >/dev/null
        install -d -m 700 -o elite-client -g elite-client /home/elite-client/.ssh
        install -d -m 700 -o elite-peer -g elite-peer /home/elite-peer/.ssh
        install -d -m 755 /run/sshd
        ssh-keygen -q -t ed25519 -N '' -f /tmp/elite-fixture-host
        ssh-keygen -q -t ed25519 -N '' -f /tmp/elite-fixture-wrong
    ''')
    guest("ssh-keygen", "-q", "-t", "ed25519", "-N", "", "-f",
          "/home/elite-client/.ssh/client", user="elite-client")
    guest("/bin/sh", "-ec", r'''
        install -m 600 -o elite-peer -g elite-peer /home/elite-client/.ssh/client.pub /home/elite-peer/.ssh/authorized_keys
        cat >/tmp/elite-fixture-sshd.conf <<'CONF'
Port 2222
ListenAddress 127.0.0.1
AddressFamily inet
HostKey /tmp/elite-fixture-host
PidFile /run/elite-fixture.pid
PermitRootLogin no
AllowUsers elite-peer
PubkeyAuthentication yes
PasswordAuthentication no
KbdInteractiveAuthentication no
PermitEmptyPasswords no
UsePAM no
StrictModes yes
Subsystem sftp internal-sftp
CONF
        printf '%s' "$1" >>/tmp/elite-fixture-sshd.conf
        /usr/sbin/sshd -t -f /tmp/elite-fixture-sshd.conf
        /usr/sbin/sshd -f /tmp/elite-fixture-sshd.conf
    ''',"elite-sshd-fixture",forward_policy)
    fingerprint = guest("ssh-keygen", "-lf", "/tmp/elite-fixture-host.pub").decode().split()[1]
    known = "/home/elite-client/.ssh/elite_known_hosts"
    endpoint = "elite-peer@127.0.0.1"
    command = ssh_args() + ["--", endpoint, "printf ELITE_SSH_FIXTURE_OK"]
    # Unknown host: declining must not persist trust or execute the remote command.
    code, out = interactive(command, "no", fingerprint)
    assert code == 255 and b"ELITE_SSH_FIXTURE_OK" not in out, out[-1200:]
    guest("/bin/sh", "-ec", 'test ! -s "$1"', "trust", known, user="elite-client")
    print("ELITE_SSH_TOFU_REFUSAL_OK", flush=True)
    code, out = interactive(command, "yes", fingerprint)
    assert code == 0 and b"ELITE_SSH_FIXTURE_OK" in out, out[-1200:]
    trusted = guest("cat", known, user="elite-client")
    assert trusted.startswith(b"|1|") and b"127.0.0.1" not in trusted
    metadata = guest("stat", "-c", "%a:%h", known, user="elite-client").strip()
    print("ELITE_SSH_NATIVE_TRUST_METADATA", metadata.decode(), flush=True)
    assert metadata in (b"600:1", b"644:1"), metadata
    assert guest("stat", "-c", "%a", "/home/elite-client/.ssh", user="elite-client").strip() == b"700"
    print("ELITE_SSH_TOFU_FINGERPRINT_HASHED_TRUST_OK", flush=True)
    code, out = interactive(command)
    assert code == 0 and b"Are you sure" not in out and b"ELITE_SSH_FIXTURE_OK" in out
    assert guest("cat", known, user="elite-client") == trusted
    wrong = guest("cat", "/tmp/elite-fixture-wrong.pub").split()
    wrong_line = b"[127.0.0.1]:2222 " + b" ".join(wrong[:2]) + b"\n"
    # Write only the synthetic fixture's trust file.
    def replace_trust(data):
        p = subprocess.run(["docker", "exec", "-i", "--user", "elite-client", cid,
                            "/bin/sh", "-ec", 'cat >"$1"', "trust", known],
                           input=data, stdout=subprocess.PIPE, stderr=subprocess.STDOUT, timeout=10)
        assert p.returncode == 0
    replace_trust(wrong_line)
    code, out = interactive(command)
    assert code == 255 and b"REMOTE HOST IDENTIFICATION HAS CHANGED" in out, out[-1200:]
    assert b"ELITE_SSH_FIXTURE_OK" not in out and guest("cat", known, user="elite-client") == wrong_line
    replace_trust(trusted)
    print("ELITE_SSH_CHANGED_HOST_REJECTED_UNCHANGED_OK", flush=True)
    # Pinned SFTP uses the identical option set and a disposable file.
    guest("/bin/sh", "-ec", 'printf "%s" ELITE_SFTP_DATA > /home/elite-client/upload', user="elite-client")
    batch = b"put /home/elite-client/upload fixture\nget fixture /home/elite-client/download\nrm fixture\n"
    result = subprocess.run(["docker", "exec", "-i", "--user", "elite-client", cid,
                             *ssh_args(True), "-b", "-", "--", endpoint],
                            input=batch, stdout=subprocess.PIPE, stderr=subprocess.STDOUT, timeout=30)
    assert result.returncode == 0, result.stdout[-2000:]
    assert guest("cat", "/home/elite-client/download", user="elite-client") == b"ELITE_SFTP_DATA"
    guest("/bin/sh", "-ec", "test ! -e /home/elite-peer/fixture")
    assert guest("cat", known, user="elite-client") == trusted
    print("ELITE_SFTP_PINNED_ROUNDTRIP_OK", flush=True)
    # Verify the server's effective policy, then exercise denied requests on
    # the isolated peer. Never target a real host/socket or expose a port.
    effective=guest("/usr/sbin/sshd","-T","-f","/tmp/elite-fixture-sshd.conf").decode().splitlines()
    for directive in ("disableforwarding yes","allowstreamlocalforwarding no",
                      "allowtcpforwarding no","allowagentforwarding no",
                      "x11forwarding no","permittunnel no"):
        assert directive in effective, directive
    deny_args=ssh_args()
    index=deny_args.index("ClearAllForwardings=yes")
    deny_args[index]="ClearAllForwardings=no"
    for label,request in [
        ("tcp","127.0.0.1:2223:127.0.0.1:2222"),
        ("streamlocal","/tmp/elite-denied-forward.sock:/tmp/elite-nonexistent.sock")]:
        denied=subprocess.run(["docker","exec","--user","elite-client",cid,
                               *deny_args,"-o","BatchMode=yes","-o","ExitOnForwardFailure=yes",
                               "-N","-R",request,"--",endpoint],
                              stdout=subprocess.PIPE,stderr=subprocess.STDOUT,timeout=15)
        assert denied.returncode==255 and b"remote port forwarding failed" in denied.stdout.lower(), denied.stdout[-1500:]
        print("ELITE_SSH_SERVER_FORWARDING_DENIED",label,flush=True)
    guest("/bin/sh","-ec","test ! -e /tmp/elite-denied-forward.sock")
    assert guest("cat",known,user="elite-client")==trusted
    print("ELITE_SSH_NATIVE_TRUST_REFERENCE_OK", flush=True)
finally:
    run("docker", "rm", "-f", cid)
