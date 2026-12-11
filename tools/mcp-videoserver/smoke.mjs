#!/usr/bin/env node
/**
 * smoke.mjs — 本地自测客户端
 *
 * 用法：
 *   node smoke.mjs            # 只测 status / db.query / logs.tail（秒级）
 *   node smoke.mjs --verify   # 额外跑 verify.run（约 2 分钟）
 *
 * 通过 MCP Client 以 stdio 启动 server.mjs，验证协议握手与各工具返回。
 */
import { Client } from '@modelcontextprotocol/sdk/client/index.js'
import { StdioClientTransport } from '@modelcontextprotocol/sdk/client/stdio.js'
import { dirname, join } from 'node:path'
import { fileURLToPath } from 'node:url'

const HERE = dirname(fileURLToPath(import.meta.url))
const runVerify = process.argv.includes('--verify')
const results = []

async function call(client, name, args = {}, opts = {}) {
  const t0 = Date.now()
  try {
    const r = await client.callTool({ name, arguments: args }, undefined, opts)
    const text = (r.content || []).map((c) => c.text).join('\n')
    results.push({ name, ok: !r.isError, ms: Date.now() - t0, preview: text.slice(0, 600) })
    console.log(`\n===== ${name} (${r.isError ? 'ERROR' : 'OK'}, ${Date.now() - t0}ms) =====\n${text.slice(0, 1500)}`)
  } catch (e) {
    results.push({ name, ok: false, ms: Date.now() - t0, preview: e.message })
    console.log(`\n===== ${name} (THROWN) =====\n${e.message}`)
  }
}

const transport = new StdioClientTransport({
  command: process.execPath,
  args: [join(HERE, 'server.mjs')],
  cwd: HERE,
  stderr: 'pipe',
})
const client = new Client({ name: 'videoserver-smoke', version: '1.0.0' })
await client.connect(transport)

const tools = await client.listTools()
console.log(`已暴露工具：${tools.tools.map((t) => t.name).join(', ')}`)

await call(client, 'status')
await call(client, 'db.query', { sql: 'SHOW TABLES' })
await call(client, 'db.query', { sql: 'SELECT id, username, created_at FROM users LIMIT 5' })
await call(client, 'db.query', { sql: 'DELETE FROM videos WHERE id = 1' }) // 预期被拦截
await call(client, 'logs.tail', { service: 'video-site-nginx', since: '2h', lines: 10, grep: 'ws' })
if (runVerify) await call(client, 'verify.run', {}, { timeout: 30 * 60 * 1000 })

await client.close()
const failed = results.filter((r) => !r.ok && r.name !== 'db.query')
console.log('\n===== 汇总 =====')
for (const r of results) console.log(`${r.ok ? '✔' : '✖'} ${r.name} ${r.ms}ms ${r.ok ? '' : r.preview.slice(0, 200)}`)
process.exit(failed.length ? 1 : 0)