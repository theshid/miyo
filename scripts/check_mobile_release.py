"""Block credential-bearing builds and direct mobile access to the AI provider."""
import argparse
import re
import subprocess
import sys
import zipfile
from pathlib import Path

SECRET = re.compile(
    rb"sk-(?:proj-|svcacct-|admin-)?[a-zA-Z0-9_-]{32,}"
    rb"|https://(?:canary\.|ptb\.)?discord(?:app)?\.com/api/(?:v\d+/)?webhooks/\d+/[\w-]{20,}"
    rb"|-----BEGIN (?:RSA |EC |OPENSSH )?PRIVATE KEY-----"
    rb"|gh[pousr]_[A-Za-z0-9_]{30,}|github_pat_[a-zA-Z0-9_]{40,}"
)
DIRECT = re.compile(rb"OPENAI_API_KEY|api\.openai\.com", re.IGNORECASE)


def check(data, mobile):
    # Check plain text, DEX strings, and UTF-16 XML/resources. Never print matches.
    for value in (data, data.replace(b"\x00", b"")):
        if SECRET.search(value) or (mobile and DIRECT.search(value)):
            return False
    return True


def scan_source():
    files = subprocess.check_output(["git", "ls-files", "-z", "--cached", "--others",
                                     "--exclude-standard"]).decode().split("\0")
    failed = []
    for path in map(Path, files):
        if not path.is_file() or path.is_symlink() or path.parts[0] == ".codex":
            continue
        mobile = path.suffix in (".kt", ".kts", ".java", ".xml", ".gradle", ".properties")
        if not check(path.read_bytes(), mobile):
            failed.append(str(path))
    return failed


def scan_apk(path):
    with zipfile.ZipFile(path) as apk:
        if "classes.dex" not in apk.namelist() or "AndroidManifest.xml" not in apk.namelist():
            return ["invalid APK"]
        return [item.filename for item in apk.infolist() if not check(apk.read(item), True)]


if __name__ == "__main__":
    parser = argparse.ArgumentParser()
    parser.add_argument("--apk", type=Path)
    args = parser.parse_args()
    failures = scan_apk(args.apk) if args.apk else scan_source()
    if failures:
        for filename in failures:
            print("Blocked potential credential or direct provider access in", repr(filename), file=sys.stderr)
        sys.exit(1)
    print("Mobile release guard passed:", args.apk or "source")
