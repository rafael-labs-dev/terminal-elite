#!/usr/bin/env python3
"""Test production Bash launch contract on disposable ARM64 images."""
import json
import pathlib
import re
import subprocess
import sys

ROOT = pathlib.Path(__file__).resolve().parent.parent
SOURCE = ROOT / "android/java/com/terminal/elite/debian/DebianEnvironment.java"

def launch_values():
    source = SOURCE.read_text(encoding="utf-8")
    values = {}
    for key in ("PS1", "PROMPT_COMMAND"):
        matches = re.findall(r'("'+key+r'=(?:[^"\\]|\\.)*")', source)
        assert len(matches) == 1, key
        values[key] = json.loads(matches[0]).split("=", 1)[1]
    assert '"/bin/bash","--noprofile","--norc","-i"' in source
    assert '"LANG=C.UTF-8","TERM=xterm-256color","COLORTERM=truecolor"' in source
    return values

FIXTURE = r'''
set -eu
mode=$1
home=$(mktemp -d)
export HOME=$home
umask 077
cd "$home"
mkdir .ssh
printf '%s\n' 'preserved ssh configuration' > .ssh/config
printf '%s\n' 'preserved git configuration' > .gitconfig
printf '%s\n' 'set editing-mode emacs' > .inputrc
printf '%s\n' 'echo ELITE_UNEXPECTED_LOGIN_PROFILE' > .bash_profile
printf '%s\n' 'echo ELITE_UNEXPECTED_PROFILE' > .profile
if [ "$mode" != default ]; then
  cat > .bashrc <<'RC'
ELITE_START_COUNT=$((${ELITE_START_COUNT:-0}+1))
export ELITE_FIXTURE=loaded
PS1=WRONG_PROMPT
alias elite_startup_probe='printf "ELITE_ALIAS_OK\n"'
alias ls='ls -F'
LS_COLORS='di=01;35'
export LS_COLORS
RC
  if [ "$mode" = hook ]; then
    cat >> .bashrc <<'RC'
PROMPT_COMMAND='ELITE_HOOK_COUNT=$((${ELITE_HOOK_COUNT:-0}+1))'
RC
  elif [ "$mode" = array ]; then
    cat >> .bashrc <<'RC'
PROMPT_COMMAND=('ELITE_HOOK_COUNT=$((${ELITE_HOOK_COUNT:-0}+1))' 'ELITE_SECOND_HOOK=ok')
RC
  fi
  chmod 0400 .bashrc
fi
snapshot() {
  find . -type f -print0 | sort -z | xargs -0 -r sha256sum
  find . -type f -printf '%p %m\n' | sort
}
before=$(snapshot)
env -i PATH=/usr/sbin:/usr/bin:/sbin:/bin HOME="$home" USER="$2" LOGNAME="$2" \
 TMPDIR=/tmp LANG=C.UTF-8 TERM=xterm-256color COLORTERM=truecolor \
 PS1="$ELITE_PS1" PROMPT_COMMAND="$ELITE_PROMPT_COMMAND" \
 /bin/bash --noprofile --norc -i <<'COMMANDS'
unset HISTFILE
printf 'ELITE_ENV_%s_%s\n' "$TERM" "$COLORTERM"
printf 'ELITE_COUNT_%s\n' "${ELITE_START_COUNT:-0}"
printf 'ELITE_FIXTURE_%s\n' "${ELITE_FIXTURE:-absent}"
printf 'ELITE_HOOK_%s_%s\n' "${ELITE_HOOK_COUNT:-0}" "${ELITE_SECOND_HOOK:-absent}"
if alias elite_startup_probe >/dev/null 2>&1; then elite_startup_probe; fi
if alias ls | grep -q -- '--color=auto'; then echo ELITE_DEFAULT_LS_OK; elif alias ls | grep -q -- '-F'; then echo ELITE_CUSTOM_LS_OK; fi
if [ "${LS_COLORS:-}" = 'di=01;35' ]; then echo ELITE_CUSTOM_COLORS_OK; fi
test -n "$LS_COLORS" && echo ELITE_COLORS_AVAILABLE
cd /tmp
printf 'ELITE_COUNT_AFTER_%s\n' "${ELITE_START_COUNT:-0}"
exit 0
COMMANDS
cd "$home"
test "$before" = "$(snapshot)"
printf 'ELITE_FILES_UNCHANGED\n'
'''

def test(image, uid, mode, values):
    login = "root" if uid == 0 else "elite-test"
    cmd = ["docker", "run", "--rm", "-i", "--network", "none", "--user",
           f"{uid}:{uid}", "--cap-drop", "ALL", "--security-opt",
           "no-new-privileges", "--env", "ELITE_PS1="+values["PS1"],
           "--env", "ELITE_PROMPT_COMMAND="+values["PROMPT_COMMAND"],
           image, "/bin/bash", "-c", FIXTURE, "fixture", mode, login]
    result = subprocess.run(cmd, stdout=subprocess.PIPE, stderr=subprocess.PIPE,
                            text=True, encoding="utf-8", timeout=45)
    out = result.stdout
    prompt_output = result.stderr
    def require(ok, label):
        if not ok:
            raise AssertionError(f"{image} uid={uid} {mode} {label}\nSTDOUT:\n{out}\nSTDERR:\n{prompt_output}")
    def marker(value):
        return value in out.splitlines()
    require(result.returncode == 0, "shell failed")
    require("\x1b[96m" in prompt_output and "\x1b[1;97m" in prompt_output and "\x1b[94m" in prompt_output, "ANSI palette")
    visible = re.sub(r"\x1b\[[0-?]*[ -/]*[@-~]", "", prompt_output)
    require("╭─ Terminal Elite ◆ /tmp/tmp." in visible and
            "╭─ Terminal Elite ◆ /tmp\n╰─ ⟫ " in visible, "two-line dynamic prompt")
    require("WRONG_PROMPT" not in visible, "approved PS1 overridden")
    require(marker("ELITE_ENV_xterm-256color_truecolor"), "terminal environment")
    require(not marker("ELITE_UNEXPECTED_LOGIN_PROFILE") and not marker("ELITE_UNEXPECTED_PROFILE"), "unexpected login profile")
    require(marker("ELITE_FILES_UNCHANGED"), "startup/config files modified")
    require(marker("ELITE_COLORS_AVAILABLE"), "missing LS_COLORS")
    if mode == "default":
        require(marker("ELITE_COUNT_0") and marker("ELITE_COUNT_AFTER_0") and marker("ELITE_FIXTURE_absent"), "unexpected startup")
        require(marker("ELITE_DEFAULT_LS_OK"), "default alias")
    else:
        require(marker("ELITE_COUNT_1") and marker("ELITE_COUNT_AFTER_1") and marker("ELITE_FIXTURE_loaded"), "startup not exactly once")
        require(marker("ELITE_ALIAS_OK") and marker("ELITE_CUSTOM_LS_OK") and marker("ELITE_CUSTOM_COLORS_OK"), "customization lost")
    if mode in ("hook", "array"):
        hooks = re.findall(r"^ELITE_HOOK_(\d+)_(\w+)$", out, re.M)
        require(bool(hooks) and int(hooks[-1][0]) > 0, "user hook not executed")
        if mode == "array":
            require(hooks[-1][1] == "ok", "array hook lost")
    print("ELITE_PROMPT_SCENARIO_OK", image, uid, mode, flush=True)

def main():
    assert len(sys.argv) == 3
    values = launch_values()
    count = 0
    for image in sys.argv[1:]:
        for uid in (0, 1000):
            for mode in ("default", "custom", "hook", "array"):
                test(image, uid, mode, values)
                count += 1
    print("ELITE_PROMPT_REGRESSION_OK", count)

if __name__ == "__main__":
    main()
