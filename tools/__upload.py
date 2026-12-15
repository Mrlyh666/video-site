#!/usr/bin/env python3
"""One-shot SFTP uploader for deployments (pairs of local -> remote).

Usage:
  python tools/__upload.py <local1> <remote1> [local2 <remote2> ...]

Credentials come from env (SSH_HOST/SSH_USER/SSH_PASS/SSH_PORT), same as
ssh_run.py. Never prints passwords; prints per-file byte counts.
"""
import os
import sys

import paramiko

HOST = os.environ.get("SSH_HOST", "192.168.1.101")
USER = os.environ.get("SSH_USER", "root")
PASS = os.environ.get("SSH_PASS", "lyh1234")
PORT = int(os.environ.get("SSH_PORT", "22"))

args = sys.argv[1:]
if not args or len(args) % 2 != 0:
    print("usage: __upload.py <local> <remote> [...]", file=sys.stderr)
    sys.exit(2)
pairs = list(zip(args[0::2], args[1::2]))

client = paramiko.SSHClient()
client.set_missing_host_key_policy(paramiko.AutoAddPolicy())
try:
    client.connect(hostname=HOST, port=PORT, username=USER, password=PASS,
                   timeout=15, banner_timeout=20, auth_timeout=20,
                   look_for_keys=False, allow_agent=False)
except Exception as exc:  # noqa: BLE001
    print(f"CONNECT_FAILED: {type(exc).__name__}: {exc}", file=sys.stderr)
    sys.exit(2)

try:
    sftp = client.open_sftp()
    for local, remote in pairs:
        size = os.path.getsize(local)
        sftp.put(local, remote)
        st = sftp.stat(remote)
        print(f"UPLOADED {local} -> {remote} ({size} bytes, remote {st.st_size})")
        assert st.st_size == size, f"size mismatch for {remote}"
    sftp.close()
    print("EXIT_CODE=0")
finally:
    client.close()
