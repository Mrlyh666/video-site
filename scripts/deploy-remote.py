#!/usr/bin/env python3
"""
deploy-remote.py — 把本地已构建的产物发布到 192.168.1.101（VideoSite）

只做固定流程，不接受任意命令：
  1. 校验本地产物（backend/target/video-site-*.jar、frontend/dist/index.html）
  2. 服务器备份：旧 jar → /srv/wd/backups/video-site-<时间>.jar，
     旧前端 → /srv/wd/backups/html-<时间>.tar.gz
  3. 上传新 jar 到 /opt/video-site/video-site-1.0.0.jar
  4. 上传 dist.tar.gz 到 /tmp/，解压覆盖 /usr/share/nginx/html
  5. docker compose build backend && up -d，轮询 /api/health 最多 90 秒
  6. 任一步失败：打印错误，退出码非 0（不做自动回滚，回滚步骤见 docs/agent-tools.md）

用法：
  python scripts/deploy-remote.py              # 真部署
  python scripts/deploy-remote.py --dry-run    # 只校验产物 + 打印将执行的步骤

凭证：环境变量 SSH_HOST / SSH_USER / SSH_PASS / SSH_PORT
（会被 scripts/deploy-remote.ps1 从 tools/mcp-videoserver/.env 自动加载）
"""
import argparse
import glob
import os
import subprocess
import sys
import tarfile
import tempfile
import time
from pathlib import Path

REPO = Path(__file__).resolve().parent.parent
REMOTE_COMPOSE = "/opt/video-site/docker-compose.yml"
REMOTE_JAR = "/opt/video-site/video-site-1.0.0.jar"
REMOTE_HTML = "/usr/share/nginx/html"
BACKUP_DIR = "/srv/wd/backups"
STAMP = time.strftime("%Y%m%d_%H%M%S")

JAR_GLOB = str(REPO / "backend" / "target" / "video-site-*.jar")
DIST_DIR = REPO / "frontend" / "dist"


def fail(msg: str, code: int = 1):
    print(f"[deploy] 失败：{msg}", file=sys.stderr)
    sys.exit(code)


def step(msg: str):
    print(f"\n[deploy] {msg}", flush=True)


def check_artifacts():
    jars = [p for p in glob.glob(JAR_GLOB) if "original-" not in os.path.basename(p)]
    if not jars:
        fail(f"找不到后端 jar（{JAR_GLOB}）：请先在 backend 执行 mvn -gs settings.xml package -DskipTests")
    jar = Path(sorted(jars)[-1])
    if not (DIST_DIR / "index.html").exists():
        fail(f"找不到前端构建产物（{DIST_DIR / 'index.html'}）：请先在 frontend 执行 npm run build")
    return jar


def make_dist_tar() -> Path:
    fd, out = tempfile.mkstemp(suffix=".tar.gz", prefix="video-site-dist-")
    os.close(fd)
    with tarfile.open(out, "w:gz") as tf:
        for p in DIST_DIR.rglob("*"):
            if p.is_file():
                tf.add(p, arcname=str(p.relative_to(DIST_DIR)))
    return Path(out)


def ssh_client():
    try:
        import paramiko
    except ImportError:
        fail("缺少 paramiko：pip install paramiko")
    host = os.environ.get("SSH_HOST", "192.168.1.101")
    port = int(os.environ.get("SSH_PORT", "22"))
    user = os.environ.get("SSH_USER", "root")
    password = os.environ.get("SSH_PASS", "")
    if not password:
        fail("SSH_PASS 未设置：请在 tools/mcp-videoserver/.env 或环境变量里配置")
    client = paramiko.SSHClient()
    client.set_missing_host_key_policy(paramiko.AutoAddPolicy())
    client.connect(host, port=port, username=user, password=password, timeout=20)
    return client


def run_remote(client, cmd: str, timeout: int = 600):
    print(f"  $ {cmd}")
    stdin, stdout, stderr = client.exec_command(cmd, timeout=timeout, get_pty=False)
    out = stdout.read().decode("utf-8", "replace")
    err = stderr.read().decode("utf-8", "replace")
    code = stdout.channel.recv_exit_status()
    tail = "\n".join((out + err).strip().splitlines()[-25:])
    if tail:
        print("\n".join(f"    {line}" for line in tail.splitlines()))
    if code != 0:
        fail(f"远程命令退出码 {code}：{cmd}")
    return out + err


def main():
    ap = argparse.ArgumentParser()
    ap.add_argument("--dry-run", action="store_true", help="只校验产物与打印步骤，不动服务器")
    args = ap.parse_args()

    jar = check_artifacts()
    dist_tar = make_dist_tar()
    step(f"产物：{jar.name}（{jar.stat().st_size // 1024} KB）+ dist {dist_tar.stat().st_size // 1024} KB")

    plan = [
        f"备份旧 jar → {BACKUP_DIR}/video-site-{STAMP}.jar",
        f"备份旧前端 → {BACKUP_DIR}/html-{STAMP}.tar.gz",
        f"上传 jar → {REMOTE_JAR}",
        f"上传 dist → {REMOTE_HTML}",
        f"cd /opt/video-site && docker compose -f {REMOTE_COMPOSE} build backend && up -d",
        "轮询 http://127.0.0.1:8080/api/health 最多 90s",
    ]
    if args.dry_run:
        step("dry-run：将执行以下步骤")
        for p in plan:
            print(f"  - {p}")
        os.unlink(dist_tar)
        return

    client = ssh_client()
    sftp = client.open_sftp()
    try:
        run_remote(client, f"mkdir -p {BACKUP_DIR} /opt/video-site/.incoming")
        step("服务器备份")
        run_remote(
            client,
            f"cp {REMOTE_JAR} {BACKUP_DIR}/video-site-{STAMP}.jar 2>/dev/null || true; "
            f"tar -czf {BACKUP_DIR}/html-{STAMP}.tar.gz -C {REMOTE_HTML} . 2>/dev/null || true; "
            f"ls -l {BACKUP_DIR} | tail -4",
        )

        step("上传产物")
        sftp.put(str(jar), "/opt/video-site/.incoming/video-site-1.0.0.jar")
        sftp.put(str(dist_tar), "/tmp/video-site-dist.tar.gz")

        step("替换 jar 与前端并重启")
        run_remote(
            client,
            f"mv /opt/video-site/.incoming/video-site-1.0.0.jar {REMOTE_JAR} && "
            f"rm -rf {REMOTE_HTML}/* && tar -xzf /tmp/video-site-dist.tar.gz -C {REMOTE_HTML} && "
            f"rm -f /tmp/video-site-dist.tar.gz && "
            f"cd /opt/video-site && docker compose -f {REMOTE_COMPOSE} build backend && "
            f"docker compose -f {REMOTE_COMPOSE} up -d",
            timeout=900,
        )

        step("健康检查")
        ok = False
        for i in range(1, 31):
            out = run_remote(
                client,
                "curl -s -o /dev/null -w '%{http_code}' http://127.0.0.1:8080/api/health || true",
                timeout=30,
            )
            code = out.strip()
            print(f"  第 {i} 次：HTTP {code}")
            if code == "200":
                ok = True
                break
            time.sleep(3)
        if not ok:
            run_remote(client, "docker logs --tail 40 video-site-backend 2>&1 || true", timeout=60)
            fail("健康检查超时：/api/health 未返回 200（回滚步骤见 docs/agent-tools.md）")

        step("成功（DEPLOY OK）站点：http://192.168.1.101:8080")
    finally:
        sftp.close()
        client.close()
        try:
            os.unlink(dist_tar)
        except OSError:
            pass


if __name__ == "__main__":
    main()