"""Local administration on the Miyo VPS. Do not pass credentials as arguments."""
import argparse
import contextlib
import getpass
import os
import re
import sqlite3
import subprocess
import sys
import tempfile
import time
from pathlib import Path

import miyo

CONFIG = Path("/etc/miyo-ai")


def status():
    now = int(time.time())
    day, _ = miyo.start_times(now)
    with contextlib.closing(sqlite3.connect(
            "file:/var/lib/miyo-ai/miyo.sqlite3?mode=ro", uri=True)) as db:
        today, month = miyo.totals(db, now)
        count, users = db.execute("SELECT count(*),count(DISTINCT uid) FROM calls WHERE ts>=?",
                                  (day,)).fetchone()
        reports = db.execute("SELECT count(*) FROM feedback WHERE ts>=?", (day,)).fetchone()[0]
        print(f"UTC today: {count} AI attempts by {users} users, {reports} feedback attempts")
        print(f"Reserved today USD {today / 1e6:.3f} / {miyo.DAY / 1e6:.2f}")
        print(f"Reserved this month USD {month / 1e6:.3f} / {miyo.MONTH / 1e6:.2f}")
    for name in ("provider", "feedback"):
        print(name, "configured" if (CONFIG / name).stat().st_size else "off")
    subprocess.run(["systemctl", "is-active", "miyo-ai", "nginx", "miyo-renew.timer"], check=True)


def main():
    parser = argparse.ArgumentParser()
    parser.add_argument("command", choices=["status", "ai-on", "ai-off", "feedback-rotate", "feedback-off"])
    command = parser.parse_args().command
    if command == "status":
        status()
        return
    provider = command.startswith("ai-")
    name = "provider" if provider else "feedback"
    value = ""
    if not command.endswith("-off"):
        if not sys.stdin.isatty():
            sys.exit("Run interactively in a trusted SSH terminal.")
        pattern = r"sk-proj-[A-Za-z0-9_-]{40,}" if provider else r"https://discord\.com/api/webhooks/\d+/[\w-]{20,}"
        value = getpass.getpass("New dedicated credential (hidden): ").strip()
        if not re.fullmatch(pattern, value):
            sys.exit("Unexpected format. Nothing changed.")
    with tempfile.NamedTemporaryFile(mode="w", dir=CONFIG, delete=False) as f:
        f.write(value)
        f.flush()
        os.fsync(f.fileno())
    os.replace(f.name, CONFIG / name)
    subprocess.run(["systemctl", "restart", "miyo-ai"], check=True)
    status()


if __name__ == "__main__":
    main()
