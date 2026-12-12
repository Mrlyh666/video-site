# Agent 接入（L2）：VideoSite 运维 MCP Server

> 目标：让 agent 能**看**（状态/日志/只读库）、能**验**（跑全量验收）、能**发**（固定部署脚本），
> 而不是"直接把服务器交给它"。所有能力都是白名单 + 固定脚本，可审计。

## 1. 架构与边界

```
DSH (本地) ──stdio──> tools/mcp-videoserver/server.mjs
                          ├── ssh2 密码认证 ──> 192.168.1.101（docker ps / docker logs）
                          ├── mysql2 只读账号 ──> video_site 库（video_ro，仅 SELECT）
                          └── powershell.exe ──> scripts/verify.ps1 / scripts/deploy-remote.ps1
```

| 能做 | 不能做 |
|---|---|
| 查容器状态、站点 `/api/health` | 改代码（代码只在本地 git，agent 用编辑工具改） |
| 读 backend/nginx 日志（白名单容器） | 登录服务器随便跑命令（只有 3 条固定命令） |
| 只读查 16 张表（表白名单 + 自动 LIMIT） | 写库、DDL、导数据（账号权限层面就不允许） |
| 跑本地全量验收 `scripts/verify.ps1` | 在服务器上构建/测试（arm64 3.8G 会 OOM） |
| 执行固定部署脚本（重新构建镜像 + 健康检查） | 任意部署参数（脚本不接受外部命令） |

## 2. 安装

```powershell
cd "D:\研究生阶段\找工作\项目\claude code\mytodo\tools\mcp-videoserver"
npm install
Copy-Item .env.example .env   # 然后填 SSH_PASS / DB_PASSWORD
node smoke.mjs                # 秒级冒烟：status / db.query / logs.tail
node smoke.mjs --verify       # 额外跑 verify.run（约 2–3 分钟）
```

`.env`（**已 gitignore，不要提交**）：

```
SSH_HOST=192.168.1.101
SSH_USER=root
SSH_PASS=<服务器 root 密码>
DB_HOST=192.168.1.101
DB_USER=video_ro
DB_PASSWORD=<只读账号密码>
DB_NAME=video_site
```

只读账号（服务器上执行一次，管理员可在 1Panel 面板随时收回）：

```sql
CREATE USER IF NOT EXISTS 'video_ro'@'%' IDENTIFIED BY '<密码>';
GRANT SELECT ON video_site.* TO 'video_ro'@'%';
FLUSH PRIVILEGES;
```

## 3. 工具清单

| 工具 | 参数 | 返回 | 安全护栏 |
|---|---|---|---|
| `status` | 无 | 容器名/状态 + `site`/`api/health` HTTP 码 + 视频 API 片段 | 只读 |
| `logs.tail` | `service`(video-site-backend\|video-site-nginx), `since`(如 10m), `lines`(1–500), `grep` | 过滤后的日志行 | 容器白名单、命令用 `shellQuote` 拼、行数上限 |
| `verify.run` | `scope`(目前只 all) | 关键行（Tests run/验收/EXIT）+ 原始输出尾部 | 只跑仓库固定脚本 `scripts/verify.ps1` |
| `db.query` | `sql`(≤4000), `maxRows`(1–200) | 列名 + JSON 行 | 只允许 SELECT/SHOW/EXPLAIN；禁多语句；禁 INTO OUTFILE/LOAD_FILE/SLEEP/BENCHMARK/系统库；FROM/JOIN 表名白名单；无 LIMIT 自动补；15s 超时 |
| `deploy.run` | `confirm`(必须 true) | 部署脚本输出尾部 | 只执行 `scripts/deploy-remote.ps1`；脚本先备份、后替换、再健康检查 |

每次调用都会往 `tools/mcp-videoserver/audit.log` 追加一行（时间/工具/参数摘要/结果/耗时）。

## 4. 接入 DSH

本仓库自带 bundle：`tools/dsh-bundle-videoserver/`（只有配置，无代码）。

```powershell
# 安装后工具名形如 mcp__videoserver__status
plugin_manager install_bundle  target: "D:\研究生阶段\找工作\项目\claude code\mytodo\tools\dsh-bundle-videoserver"
```

用自己的 DSH 会话验证：`browser`/工具列表里应出现 `mcp__videoserver__status`、`mcp__videoserver__db_query` 等。
如果安装失败，按 DSH 的 plugin-development 说明手动把 `cordis.patch.yml` 内容合并进 profile 的 `cordis.patch.yml`。

**当前状态（2026-12-11）**：已用 `plugin_manager install_bundle` 装到 desktop profile（pnpm 链接本地目录、enabled），
返回 `application: restart-required`——**必须重启 DSH 主程序**，重启后新会话里才会出现 `mcp__videoserver__*` 工具。
装好后可用官方 `inspector` 或本仓库 `node tools/mcp-videoserver/smoke.mjs` 自测；`.env` 里的凭证重启后依然生效。

`cordis.patch.yml` 关键点（serverName 决定工具前缀）：

```yaml
- insert:
    - id: mcp-videoserver
      name: '@deepseek-ai/dsh-mcp-client'
      config:
        serverName: videoserver
        transport: stdio
        command: node
        args: ['<仓库>\\tools\\mcp-videoserver\\server.mjs']
        cwd: '<仓库>\\tools\\mcp-videoserver'
        failOnStartupError: true
```

凭证不写进 bundle 配置（DSH 会清理明文凭证）：server 自己读 `tools/mcp-videoserver/.env`。

## 5. 部署脚本（deploy.run 背后）

```powershell
pwsh scripts/deploy-remote.ps1 -DryRun   # 只校验产物 + 打印步骤
pwsh scripts/deploy-remote.ps1           # 真部署
```

流程（`scripts/deploy-remote.py`）：校验本地产物 → 备份旧 jar/前端到 `/srv/wd/backups/` →
上传 jar 到 `/opt/video-site/`、dist 解压到 `/usr/share/nginx/html` →
`docker compose build backend && up -d` → 轮询 `/api/health` 最多 90s。

**回滚**：

```bash
cd /opt/video-site
cp /srv/wd/backups/video-site-<时间>.jar video-site-1.0.0.jar
rm -rf /usr/share/nginx/html/* && tar -xzf /srv/wd/backups/html-<时间>.tar.gz -C /usr/share/nginx/html
docker compose build backend && docker compose up -d
```

## 6. 今天踩到的坑（都写进 scripts/verify.ps1 注释了）

| 现象 | 原因 | 对策 |
|---|---|---|
| `verify.ps1` 报"后端测试失败（退出码 ）" | PS 5.1 把无 BOM 的 UTF-8 当 GBK → 中文串语法错误 | `.ps1` 保持纯 ASCII（或存 UTF-8 with BOM） |
| 同样报错但脚本语法正确 | 被 node 子进程拉起时 `$LASTEXITCODE` 为空，`$null -ne 0` 恒真 | 用子进程 `ExitCode` |
| `Start-Process` 报"不是有效的 Win32 应用程序" | 环境里 PATHEXT 不完整，`Get-Command mvn` 命中了无扩展名的 shell 脚本 | 显式 `mvn.cmd` / `npm.cmd` |
| `未提供文件名称，无法启动进程` | 该环境 `$env:ComSpec` 为空 | 兜底 `C:\Windows\System32\cmd.exe` |
| python 报找不到 `...\claude` | 仓库路径含空格且参数没加引号 | 参数整体加引号 |
| `db.query` 报 Unknown column 'ban_status' | 生产库比 master 旧（12-10 部署后没再发版，C-1 封禁未上线） | 部署新版本后再查；或先确认列存在 |
| `verify.run` 里 mvn 报 `The forked VM terminated without properly saying goodbye` | 在 MCP/工具进程树里 surefire fork 的测试 JVM 起不来（同一脚本从普通终端跑正常） | `verify.run` 检测到该错误后自动用 `-DforkCount=0` 重跑（`scripts/verify.ps1` 支持环境变量 `VERIFY_MVN_EXTRA` 追加 mvn 参数） |
| 同上，重跑后报 `'npm' 不是内部或外部命令` | 工具进程树的 `PATHEXT` 缺 `.CMD`，嵌套 `npm run test` 解析不到 npm.cmd | `verify.ps1` 启动时把 `PATHEXT` 归一化为完整默认值 |
| MCP 客户端 60s 超时（`MCP error -32001: Request timed out`） | SDK 客户端默认 60s 请求超时，而全量验收要 ~80s | 调用方（smoke.mjs / DSH）需放宽 timeout；工具本身不受影响 |

## 7. 实测记录（2026-12-11，全部通过）

| 工具 | 结果 |
|---|---|
| `status` | OK（backend Up、nginx Up；站点 200、`/api/health` 200） |
| `db.query` | `SHOW TABLES` 14 张；`SELECT ... FROM users` 正常；`DELETE ...` 被拦截"只允许 SELECT / SHOW / EXPLAIN 语句" |
| `logs.tail` | `video-site-nginx` + `grep ws` 命中 `GET /ws?userId=2 101` 行 |
| `verify.run` | `exit=0`（80s；后端在 `-DforkCount=0` 下全绿，前端 60 tests + build 30.8s） |
| `deploy.run` | `-DryRun` 通过（jar 38361 KB、dist 466 KB，步骤/备份/健康检查计划正确）；真实部署未执行 |

> `verify.run` 首次运行会先在子进程里正常跑 mvn，遇到 surefire fork 失败自动重试一次，所以耗时约 80s。

## 8. 已知未验证

- `deploy.run` 真实部署未在本次会话执行（只过 `-DryRun`）。真正部署前建议先手动跑一次 `pwsh scripts/deploy-remote.ps1` 看输出。
- 生产库当前缺 `users.ban_status` 等 ch23-C1 列：**线上版本落后 master**，下次部署即可补齐。
