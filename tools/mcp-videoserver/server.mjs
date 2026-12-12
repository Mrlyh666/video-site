#!/usr/bin/env node
/**
 * VideoSite 运维 MCP server（stdio transport）
 *
 * 工具：
 *  - status        容器状态 + 站点/健康检查 HTTP 码
 *  - logs.tail     读 video-site-backend / video-site-nginx 日志并按关键字过滤
 *  - verify.run    执行仓库根 scripts/verify.ps1（前后端全量验收）
 *  - db.query      只读 SQL（video_ro 账号 + 表白名单 + 单语句 + 自动 LIMIT）
 *  - deploy.run    执行固定部署脚本 scripts/deploy-remote.ps1（必须 confirm:true）
 *
 * 设计约束：
 *  - stdout 只用于 MCP 协议，所有日志走 stderr
 *  - 凭证只从环境变量 / 本地 .env 读取，不写进代码，也不打印
 *  - 每次调用追加一行 audit.log（时间/工具/参数摘要/结果/耗时）
 */
import { McpServer } from '@modelcontextprotocol/sdk/server/mcp.js'
import { StdioServerTransport } from '@modelcontextprotocol/sdk/server/stdio.js'
import { z } from 'zod'
import { Client as SshClient } from 'ssh2'
import mysql from 'mysql2/promise'
import { spawn } from 'node:child_process'
import { appendFileSync, closeSync, existsSync, openSync, readFileSync, unlinkSync } from 'node:fs'
import { tmpdir } from 'node:os'
import { dirname, join, resolve } from 'node:path'
import { fileURLToPath } from 'node:url'

const HERE = dirname(fileURLToPath(import.meta.url))
const REPO_ROOT = process.env.REPO_ROOT || resolve(HERE, '..', '..')

/** 读取 tools/mcp-videoserver/.env（KEY=VALUE），环境变量优先 */
function loadEnv() {
  const file = join(HERE, '.env')
  if (!existsSync(file)) return
  for (const line of readFileSync(file, 'utf8').split(/\r?\n/)) {
    const m = line.match(/^\s*([A-Za-z_][A-Za-z0-9_]*)\s*=\s*(.*)\s*$/)
    if (m && process.env[m[1]] === undefined) process.env[m[1]] = m[2]
  }
}
loadEnv()

const SSH = {
  host: process.env.SSH_HOST || '192.168.1.101',
  port: Number(process.env.SSH_PORT || 22),
  username: process.env.SSH_USER || 'root',
  password: process.env.SSH_PASS || '',
}
const DB = {
  host: process.env.DB_HOST || SSH.host,
  port: Number(process.env.DB_PORT || 3306),
  user: process.env.DB_USER || 'video_ro',
  password: process.env.DB_PASSWORD || '',
  database: process.env.DB_NAME || 'video_site',
}
/** 只读可用表（与 docs/data-model.md 的 16 张表一致） */
const ALLOWED_TABLES = new Set([
  'users', 'admins', 'videos', 'messages', 'comments', 'danmaku', 'video_likes',
  'collect_groups', 'video_collects', 'video_uploads', 'follows', 'notifications',
  'collections', 'video_collections', 'video_embeddings', 'audit_rules',
])
const ALLOWED_CONTAINERS = new Set(['video-site-backend', 'video-site-nginx'])

const log = (...a) => process.stderr.write(`[mcp-videoserver] ${a.join(' ')}\n`)

function audit(tool, args, ok, ms, note = '') {
  try {
    const brief = JSON.stringify(args ?? {}).slice(0, 400)
    appendFileSync(join(HERE, 'audit.log'), `${new Date().toISOString()} ${tool} ok=${ok} ${ms}ms ${brief} ${note}\n`)
  } catch {
    /* 审计失败不影响主流程 */
  }
}

/** 在服务器上执行命令（ssh2 + 密码认证） */
function sshExec(cmd, timeoutMs = 30000) {
  return new Promise((resolvePromise, reject) => {
    const conn = new SshClient()
    let out = ''
    let err = ''
    const timer = setTimeout(() => {
      try { conn.end() } catch { /* ignore */ }
      reject(new Error(`SSH 超时（${timeoutMs}ms）：${cmd}`))
    }, timeoutMs)
    conn.on('ready', () => {
      conn.exec(cmd, (e, stream) => {
        if (e) { clearTimeout(timer); conn.end(); reject(e); return }
        stream.on('data', (d) => { out += d.toString('utf8') })
        stream.stderr.on('data', (d) => { err += d.toString('utf8') })
        stream.on('close', (code) => { clearTimeout(timer); conn.end(); resolvePromise({ code, out, err }) })
      })
    })
    conn.on('error', (e) => { clearTimeout(timer); reject(e) })
    conn.connect({ ...SSH, readyTimeout: 15000 })
  })
}

function shellQuote(s) {
  return `'${String(s).replace(/'/g, `'\\''`)}'`
}

/** SQL 只读校验 */
function assertReadOnly(sql, maxRows) {
  const s = String(sql ?? '').trim()
  if (!s) throw new Error('sql 不能为空')
  if (!/^(select|show|explain)\b/i.test(s)) throw new Error('只允许 SELECT / SHOW / EXPLAIN 语句')
  if (/;/.test(s.replace(/;\s*$/, ''))) throw new Error('不允许多条语句（检测到分号）')
  if (/\b(into\s+(outfile|dumpfile)|load_file|sleep\s*\(|benchmark\s*\(|information_schema|performance_schema|mysql\s*\.)/i.test(s)) {
    throw new Error('SQL 包含不允许的关键字（写文件/延时/系统库）')
  }
  const refs = [...s.matchAll(/\b(?:from|join)\s+([a-zA-Z_][a-zA-Z0-9_]*)/gi)].map((m) => m[1].toLowerCase())
  for (const t of refs) {
    if (!ALLOWED_TABLES.has(t)) throw new Error(`表不在白名单：${t}（允许：${[...ALLOWED_TABLES].join(', ')}）`)
  }
  if (/^select\b/i.test(s) && !/\blimit\b/i.test(s)) return `${s} LIMIT ${maxRows}`
  return s
}

/**
 * 执行本地 PowerShell 脚本。
 *
 * 关键：输出重定向到临时文件，而不是让子进程继承 MCP server 的 stdout/stderr 管道。
 * 原因：mvn surefire 会 fork 测试 JVM（cmd.exe /X /C "...java -jar surefirebooter..."），
 * 当整条链路的标准输出是 node 的管道时，fork 出来的 JVM 会 "terminated without properly
 * saying goodbye" 直接崩掉（2026-12-11 实测）。重定向到文件后 fork 的句柄是普通文件，稳定。
 */
function runLocalPowerShell(scriptPath, timeoutMs, extraEnv = {}) {
  return new Promise((resolvePromise) => {
    const started = Date.now()
    const outFile = join(tmpdir(), `videoserver-script-${Date.now()}.log`)
    const psExe = join(process.env.SystemRoot || 'C:\\Windows', 'System32', 'WindowsPowerShell', 'v1.0', 'powershell.exe')
    // 把子进程 stdout/stderr 直接接到文件句柄：既避免继承 MCP 的管道（会让 surefire fork 的 JVM 崩），
    // 又不用经过 cmd.exe 做重定向（引号转义在 MCP 子进程里不可靠）。
    const fd = openSync(outFile, 'w')
    let settled = false
    const finish = (code) => {
      if (settled) return
      settled = true
      let output = ''
      try { closeSync(fd) } catch { /* ignore */ }
      try { output = readFileSync(outFile, 'utf8') } catch { /* 文件可能还没落盘 */ }
      try { unlinkSync(outFile) } catch { /* ignore */ }
      resolvePromise({ code, output, ms: Date.now() - started })
    }
    const child = spawn(
      psExe,
      ['-NoProfile', '-ExecutionPolicy', 'Bypass', '-File', scriptPath],
      { cwd: REPO_ROOT, env: { ...process.env, ...extraEnv }, stdio: ['ignore', fd, fd], windowsHide: true },
    )
    const timer = setTimeout(() => { try { child.kill() } catch { /* ignore */ } finish(-1) }, timeoutMs)
    child.on('error', () => { clearTimeout(timer); finish(-1) })
    child.on('exit', (code) => { clearTimeout(timer); finish(code ?? -1) })
  })
}

function tailLines(text, n) {
  const lines = String(text).replace(/\r\n/g, '\n').split('\n')
  return lines.slice(-n).join('\n')
}

const server = new McpServer({ name: 'videoserver', version: '1.0.0' })

// ---------- status ----------
server.tool(
  'status',
  '查看 VideoSite 部署状态：容器运行状态 + 站点/健康检查 HTTP 状态码',
  {},
  async () => {
    const t0 = Date.now()
    try {
      const ps = await sshExec(
        "docker ps --filter name=video-site --format '{{.Names}}|{{.Status}}'",
        20000,
      )
      const health = await sshExec(
        'echo "site=$(curl -s -o /dev/null -w %{http_code} http://127.0.0.1:8080/)"; ' +
        'echo "api/health=$(curl -s -o /dev/null -w %{http_code} http://127.0.0.1:8080/api/health)"; ' +
        'echo "videos_API=$(curl -s http://127.0.0.1:8080/api/videos?pageNum=1\&pageSize=1 | head -c 120)"',
        20000,
      )
      const text = [
        '== 容器 ==',
        ps.out.trim() || '(无输出)',
        '',
        '== 站点 ==',
        health.out.trim() || '(无输出)',
      ].join('\n')
      audit('status', {}, true, Date.now() - t0)
      return { content: [{ type: 'text', text }] }
    } catch (e) {
      audit('status', {}, false, Date.now() - t0, e.message)
      return { isError: true, content: [{ type: 'text', text: `status 失败：${e.message}` }] }
    }
  },
)

// ---------- logs.tail ----------
server.tool(
  'logs.tail',
  '读取服务器容器日志（只允许 video-site-backend / video-site-nginx），按关键字过滤',
  {
    service: z.enum(['video-site-backend', 'video-site-nginx']).describe('容器名'),
    since: z.string().regex(/^\d+[smhd]$/).optional().default('10m').describe('时间窗口，如 10m / 1h / 30s'),
    lines: z.number().int().min(1).max(500).optional().default(100).describe('最多返回行数'),
    grep: z.string().max(100).optional().describe('大小写不敏感的子串过滤，如 ERROR / 500'),
  },
  async ({ service, since, lines, grep }) => {
    const t0 = Date.now()
    try {
      if (!ALLOWED_CONTAINERS.has(service)) throw new Error(`容器不在白名单：${service}`)
      const cmd = `docker logs --since ${shellQuote(since)} --tail ${lines * 10} ${shellQuote(service)} 2>&1`
      const r = await sshExec(cmd, 30000)
      let text = r.out
      if (grep) {
        const needle = grep.toLowerCase()
        text = text
          .split('\n')
          .filter((l) => l.toLowerCase().includes(needle))
          .join('\n')
      }
      text = tailLines(text, lines)
      const summary = `${service} · since=${since} · ${grep ? `grep="${grep}" · ` : ''}返回 ${text ? text.split('\n').length : 0} 行\n` +
        '─'.repeat(40) + '\n' + (text || '(窗口内无匹配日志)')
      audit('logs.tail', { service, since, lines, grep }, true, Date.now() - t0)
      return { content: [{ type: 'text', text: summary }] }
    } catch (e) {
      audit('logs.tail', { service, since, grep }, false, Date.now() - t0, e.message)
      return { isError: true, content: [{ type: 'text', text: `logs.tail 失败：${e.message}` }] }
    }
  },
)

// ---------- verify.run ----------
server.tool(
  'verify.run',
  '运行仓库根目录的 scripts/verify.ps1（后端全量测试 + 前端 test&build），返回汇总行与退出码',
  { scope: z.enum(['all', 'backend', 'frontend']).optional().default('all').describe('目前只支持 all') },
  async ({ scope }) => {
    const t0 = Date.now()
    try {
      if (scope !== 'all') throw new Error('当前只支持 scope=all（scripts/verify.ps1 一条命令跑完前后端）')
      const script = join(REPO_ROOT, 'scripts', 'verify.ps1')
      if (!existsSync(script)) throw new Error(`找不到脚本：${script}`)
      let r = await runLocalPowerShell(script, 30 * 60 * 1000)
      let retryNote = ''
      if (r.code !== 0 && /forked VM terminated without properly saying goodbye/i.test(r.output ?? '')) {
        // MCP/工具进程树里 surefire 的 fork 起不来（见 docs/pitfalls.md），退化为进程内跑测试
        retryNote = '\n[自动重试] surefire fork 在非交互进程树中启动失败，已用 -DforkCount=0 重跑。'
        r = await runLocalPowerShell(script, 30 * 60 * 1000, { VERIFY_MVN_EXTRA: '-DforkCount=0' })
      }
      const combined = `${retryNote}\n${r.output ?? ''}`
      const summaryLine = combined
        .split(/\r?\n/)
        .filter((l) => /Tests run:|验收|EXIT=|Failed to execute goal|BUILD SUCCESS|BUILD FAILURE|built in|surefire|Tests in error|<<< (FAILURE|ERROR)/.test(l))
        .slice(-16)
        .join('\n')
      audit('verify.run', { scope }, r.code === 0, Date.now() - t0, `exit=${r.code}`)
      return {
        isError: r.code !== 0,
        content: [{
          type: 'text',
          text: `verify.ps1 exit=${r.code}（${Math.round(r.ms / 1000)}s）\n--- 关键行 ---\n${summaryLine || '(无)'}\n--- 原始输出尾部 ---\n${tailLines(combined, 120)}`,
        }],
      }
    } catch (e) {
      audit('verify.run', { scope }, false, Date.now() - t0, e.message)
      return { isError: true, content: [{ type: 'text', text: `verify.run 失败：${e.message}` }] }
    }
  },
)

// ---------- db.query ----------
server.tool(
  'db.query',
  '只读查询 video_site 库（表白名单 14 张 + 只允许 SELECT/SHOW/EXPLAIN + 自动 LIMIT）',
  {
    sql: z.string().min(1).max(4000).describe('单条只读 SQL，不要带分号结尾'),
    maxRows: z.number().int().min(1).max(200).optional().default(50).describe('最大返回行数'),
  },
  async ({ sql, maxRows }) => {
    const t0 = Date.now()
    let conn
    try {
      if (!DB.password) throw new Error('DB_PASSWORD 未配置：请按 docs/agent-tools.md 创建 video_ro 账号并写入 tools/mcp-videoserver/.env')
      const safeSql = assertReadOnly(sql, maxRows)
      conn = await mysql.createConnection({ ...DB, connectTimeout: 8000, multipleStatements: false })
      const [rows, fields] = await conn.query({ sql: safeSql, timeout: 15000 })
      const arr = Array.isArray(rows) ? rows : [rows]
      const truncated = arr.length > maxRows
      const shown = arr.slice(0, maxRows)
      const text = [
        `SQL: ${safeSql}`,
        `行数: ${arr.length}${truncated ? `（已截断到 ${maxRows}）` : ''}`,
        fields?.length ? `列: ${fields.map((f) => f.name).join(', ')}` : '',
        '─'.repeat(40),
        JSON.stringify(shown, null, 2).slice(0, 12000),
      ].filter(Boolean).join('\n')
      audit('db.query', { sql, maxRows }, true, Date.now() - t0, `rows=${arr.length}`)
      return { content: [{ type: 'text', text }] }
    } catch (e) {
      audit('db.query', { sql, maxRows }, false, Date.now() - t0, e.message)
      return { isError: true, content: [{ type: 'text', text: `db.query 失败：${e.message}` }] }
    } finally {
      if (conn) await conn.end().catch(() => {})
    }
  },
)

// ---------- deploy.run ----------
server.tool(
  'deploy.run',
  '部署到 192.168.1.101（只执行固定脚本 scripts/deploy-remote.ps1，不接受其它参数）',
  { confirm: z.boolean().describe('必须显式传 true 才会执行部署') },
  async ({ confirm }) => {
    const t0 = Date.now()
    try {
      if (confirm !== true) throw new Error('需要 confirm:true 才会执行部署')
      const script = join(REPO_ROOT, 'scripts', 'deploy-remote.ps1')
      if (!existsSync(script)) throw new Error(`找不到固定部署脚本：${script}（部署脚本一经确认后可运行）`)
      const r = await runLocalPowerShell(script, 40 * 60 * 1000)
      const combined = r.output ?? ''
      audit('deploy.run', {}, r.code === 0, Date.now() - t0, `exit=${r.code}`)
      return {
        isError: r.code !== 0,
        content: [{
          type: 'text',
          text: `deploy-remote.ps1 exit=${r.code}（${Math.round(r.ms / 1000)}s）\n${tailLines(combined, 40)}`,
        }],
      }
    } catch (e) {
      audit('deploy.run', {}, false, Date.now() - t0, e.message)
      return { isError: true, content: [{ type: 'text', text: `deploy.run 失败：${e.message}` }] }
    }
  },
)

const transport = new StdioServerTransport()
await server.connect(transport)
log(`started; repo=${REPO_ROOT}; ssh=${SSH.host}; db=${DB.host}/${DB.database}; dbUser=${DB.user}`)