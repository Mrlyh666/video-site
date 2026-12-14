<template>
  <div class="admin-ai-settings" v-loading="loading">
    <!-- 顶部：三路能力可用状态徽标（读各能力的 available） -->
    <div class="toolbar">
      <el-tag
        v-for="badge in capBadges"
        :key="badge.cap"
        size="small"
        :type="badge.available ? 'success' : 'info'"
      >
        {{ badge.label }} {{ badge.available ? '可用' : '不可用' }}
      </el-tag>
      <span class="toolbar-sub">配置保存在数据库，保存后即时生效，无需重启后端</span>
    </div>

    <!-- Chat：对话补全（多一个 maxTokens） -->
    <el-card class="settings-card" header="Chat（对话补全）">
      <el-form label-width="110px">
        <el-form-item label="启用">
          <el-switch v-model="forms.chat.enabled" />
        </el-form-item>
        <el-form-item label="服务地址">
          <el-input v-model="forms.chat.baseUrl" maxlength="300" placeholder="https://api.example.com/v1" />
        </el-form-item>
        <el-form-item label="模型">
          <el-input v-model="forms.chat.model" maxlength="100" placeholder="Qwen/Qwen2.5-7B-Instruct" />
        </el-form-item>
        <el-form-item label="API Key">
          <div class="key-row">
            <el-input
              v-model="forms.chat.apiKey"
              type="password"
              show-password
              autocomplete="new-password"
              placeholder="留空保持不变"
            />
            <el-button :loading="savingGroup === 'chat'" @click="clearApiKey('chat')">清除</el-button>
          </div>
          <div class="key-masked">当前密钥：{{ maskedKey('chat') }}</div>
        </el-form-item>
        <el-form-item label="Max Tokens">
          <el-input-number v-model="forms.chat.maxTokens" :min="64" :max="4096" :step="64" />
        </el-form-item>
      </el-form>
      <div class="card-actions">
        <el-button type="primary" :loading="savingGroup === 'chat'" @click="saveGroup('chat')">保存</el-button>
        <el-button :loading="testingCap === 'chat'" @click="testConnection('chat')">测试连接</el-button>
      </div>
      <el-alert
        v-if="testResults.chat"
        class="test-result"
        :type="testResults.chat.ok ? 'success' : 'error'"
        :title="testResults.chat.message"
        :description="`耗时 ${testResults.chat.latencyMs} ms`"
        :closable="false"
        show-icon
      />
    </el-card>

    <!-- Embed：向量（dim 只读，改维度会使已存向量作废） -->
    <el-card class="settings-card" header="Embed（向量）">
      <el-form label-width="110px">
        <el-form-item label="启用">
          <el-switch v-model="forms.embed.enabled" />
        </el-form-item>
        <el-form-item label="服务地址">
          <el-input v-model="forms.embed.baseUrl" maxlength="300" placeholder="https://api.example.com/v1" />
        </el-form-item>
        <el-form-item label="模型">
          <el-input v-model="forms.embed.model" maxlength="100" placeholder="text-embedding-v4" />
        </el-form-item>
        <el-form-item label="API Key">
          <div class="key-row">
            <el-input
              v-model="forms.embed.apiKey"
              type="password"
              show-password
              autocomplete="new-password"
              placeholder="留空保持不变"
            />
            <el-button :loading="savingGroup === 'embed'" @click="clearApiKey('embed')">清除</el-button>
          </div>
          <div class="key-masked">当前密钥：{{ maskedKey('embed') }}</div>
        </el-form-item>
        <el-form-item label="向量维度">
          <el-tooltip content="改维度会使已存向量作废" placement="top">
            <span class="dim-wrap">
              <el-input :model-value="dimText()" disabled />
            </span>
          </el-tooltip>
        </el-form-item>
      </el-form>
      <div class="card-actions">
        <el-button type="primary" :loading="savingGroup === 'embed'" @click="saveGroup('embed')">保存</el-button>
        <el-button :loading="testingCap === 'embed'" @click="testConnection('embed')">测试连接</el-button>
      </div>
      <el-alert
        v-if="testResults.embed"
        class="test-result"
        :type="testResults.embed.ok ? 'success' : 'error'"
        :title="testResults.embed.message"
        :description="`耗时 ${testResults.embed.latencyMs} ms`"
        :closable="false"
        show-icon
      />
    </el-card>

    <!-- Rerank：重排（暂无调用方，预留） -->
    <el-card class="settings-card" header="Rerank（重排）">
      <el-alert class="card-note" type="info" title="暂无调用方（预留）" :closable="false" show-icon />
      <el-form label-width="110px">
        <el-form-item label="启用">
          <el-switch v-model="forms.rerank.enabled" />
        </el-form-item>
        <el-form-item label="服务地址">
          <el-input v-model="forms.rerank.baseUrl" maxlength="300" placeholder="https://api.example.com/v1" />
        </el-form-item>
        <el-form-item label="模型">
          <el-input v-model="forms.rerank.model" maxlength="100" placeholder="BAAI/bge-reranker-v2-m3" />
        </el-form-item>
        <el-form-item label="API Key">
          <div class="key-row">
            <el-input
              v-model="forms.rerank.apiKey"
              type="password"
              show-password
              autocomplete="new-password"
              placeholder="留空保持不变"
            />
            <el-button :loading="savingGroup === 'rerank'" @click="clearApiKey('rerank')">清除</el-button>
          </div>
          <div class="key-masked">当前密钥：{{ maskedKey('rerank') }}</div>
        </el-form-item>
      </el-form>
      <div class="card-actions">
        <el-button type="primary" :loading="savingGroup === 'rerank'" @click="saveGroup('rerank')">保存</el-button>
        <el-button :loading="testingCap === 'rerank'" @click="testConnection('rerank')">测试连接</el-button>
      </div>
      <el-alert
        v-if="testResults.rerank"
        class="test-result"
        :type="testResults.rerank.ok ? 'success' : 'error'"
        :title="testResults.rerank.message"
        :description="`耗时 ${testResults.rerank.latencyMs} ms`"
        :closable="false"
        show-icon
      />
    </el-card>

    <!-- 全局：超时 + 建议标签白名单 + 建议缓存时长 -->
    <el-card class="settings-card" header="全局参数">
      <el-form label-width="110px">
        <el-form-item label="连接超时(秒)">
          <el-input-number v-model="forms.global.connectTimeoutSeconds" :min="1" :max="60" />
        </el-form-item>
        <el-form-item label="读取超时(秒)">
          <el-input-number v-model="forms.global.readTimeoutSeconds" :min="1" :max="60" />
        </el-form-item>
        <el-form-item label="建议标签">
          <el-select
            v-model="forms.global.suggestTags"
            multiple
            filterable
            allow-create
            default-first-option
            placeholder="输入标签后回车添加，如：游戏、攻略"
            style="width: 100%"
          >
            <el-option v-for="tag in tagOptions" :key="tag" :label="tag" :value="tag" />
          </el-select>
          <div class="field-tip">AI 建议视频标签的白名单，最多 50 个、每个不超过 20 字</div>
        </el-form-item>
        <el-form-item label="建议缓存(分钟)">
          <el-input-number v-model="forms.global.suggestCacheMinutes" :min="1" :max="1440" :step="10" />
        </el-form-item>
      </el-form>
      <div class="card-actions">
        <el-button type="primary" :loading="savingGroup === 'global'" @click="saveGroup('global')">保存</el-button>
      </div>
    </el-card>
  </div>
</template>

<script setup>
import { ref, reactive, computed, onMounted } from 'vue'
import { ElMessage, ElMessageBox } from 'element-plus'
import { getAiSettings, updateAiSettingGroup, testAiSetting } from '../../api/admin'

// 与 backend AiSettingsService 的校验 / 清除语义保持一致
const BASE_URL_MAX = 300
const MODEL_MAX = 100
const API_KEY_MAX = 200
const MAX_TOKENS_MIN = 64
const MAX_TOKENS_MAX = 4096
const TIMEOUT_MIN = 1
const TIMEOUT_MAX = 60
const TAGS_MAX_COUNT = 50
const TAG_MAX_LENGTH = 20
const CACHE_MINUTES_MIN = 1
const CACHE_MINUTES_MAX = 1440
// 与后端约定：apiKey = "-" 表示清除（DB 写空串，粘滞、不回落环境变量）
const CLEAR_KEY_SENTINEL = '-'

const CAPABILITIES = ['chat', 'embed', 'rerank']
const CAP_LABELS = { chat: 'Chat', embed: 'Embed', rerank: 'Rerank' }

const loading = ref(false)
// 后端 AiSettingsView：chat/embed/rerank（含 available、apiKeyMasked）+ global
const view = ref({ chat: null, embed: null, rerank: null, global: null })

// 表单。apiKey 输入框只承载「新密钥」，从不回填掩码：空 = 保持不变
const forms = reactive({
  chat: { enabled: false, baseUrl: '', model: '', apiKey: '', maxTokens: null },
  embed: { enabled: false, baseUrl: '', model: '', apiKey: '' },
  rerank: { enabled: false, baseUrl: '', model: '', apiKey: '' },
  global: { connectTimeoutSeconds: null, readTimeoutSeconds: null, suggestTags: [], suggestCacheMinutes: null }
})

const savingGroup = ref(null)
const testingCap = ref(null)
// 测试连接结果：{ ok, latencyMs, message }，null = 还没测过
const testResults = reactive({ chat: null, embed: null, rerank: null })

const capBadges = computed(() =>
  CAPABILITIES.map(cap => ({
    cap,
    label: CAP_LABELS[cap],
    available: !!(view.value[cap] && view.value[cap].available)
  }))
)

// 建议标签候选项 = 当前已选标签（allow-create 下输入新值即可，候选项保证已选值能正常回显）
const tagOptions = computed(() =>
  Array.from(new Set((forms.global.suggestTags || []).map(tag => (tag || '').trim()).filter(Boolean)))
)

function maskedKey(cap) {
  const masked = view.value[cap] && view.value[cap].apiKeyMasked
  return masked || '未设置'
}

function dimText() {
  const dim = view.value.embed && view.value.embed.dim
  return dim == null ? '' : String(dim)
}

/** 把后端视图同步进表单；刻意不碰各卡的 apiKey 输入框（只承载新密钥） */
function applyView(next) {
  view.value = next || { chat: null, embed: null, rerank: null, global: null }
  for (const cap of CAPABILITIES) {
    const capability = next && next[cap]
    if (!capability) continue
    forms[cap].enabled = !!capability.enabled
    forms[cap].baseUrl = capability.baseUrl || ''
    forms[cap].model = capability.model || ''
  }
  if (next && next.chat) {
    forms.chat.maxTokens = next.chat.maxTokens ?? null
  }
  if (next && next.global) {
    forms.global.connectTimeoutSeconds = next.global.connectTimeoutSeconds ?? null
    forms.global.readTimeoutSeconds = next.global.readTimeoutSeconds ?? null
    forms.global.suggestTags = Array.isArray(next.global.suggestTags) ? [...next.global.suggestTags] : []
    forms.global.suggestCacheMinutes = next.global.suggestCacheMinutes ?? null
  }
}

async function fetchSettings() {
  loading.value = true
  try {
    const res = await getAiSettings()
    applyView(res.data)
  } catch (e) {
    // 错误已在拦截器处理
  } finally {
    loading.value = false
  }
}

/** 能力分组校验（文案与 AiSettingsService 一致），返回错误信息或空串 */
function validateCapability(cap) {
  const form = forms[cap]
  const baseUrl = (form.baseUrl || '').trim()
  if (baseUrl) {
    if (baseUrl.length > BASE_URL_MAX) return `baseUrl 长度不能超过 ${BASE_URL_MAX} 字符`
    if (!baseUrl.startsWith('http://') && !baseUrl.startsWith('https://')) {
      return 'baseUrl 必须以 http:// 或 https:// 开头'
    }
  }
  if ((form.model || '').trim().length > MODEL_MAX) return `model 长度不能超过 ${MODEL_MAX} 字符`
  if ((form.apiKey || '').trim() === '-') return 'apiKey 不能为 "-"：请使用清除按钮'
  if ((form.apiKey || '').trim().length > API_KEY_MAX) return `apiKey 长度不能超过 ${API_KEY_MAX} 字符`
  if (cap === 'chat' && form.maxTokens != null
      && (form.maxTokens < MAX_TOKENS_MIN || form.maxTokens > MAX_TOKENS_MAX)) {
    return `maxTokens 必须在 ${MAX_TOKENS_MIN}–${MAX_TOKENS_MAX} 之间`
  }
  return ''
}

/** 全局分组校验，返回错误信息或空串 */
function validateGlobal() {
  const g = forms.global
  if (g.connectTimeoutSeconds != null
      && (g.connectTimeoutSeconds < TIMEOUT_MIN || g.connectTimeoutSeconds > TIMEOUT_MAX)) {
    return `连接超时必须在 ${TIMEOUT_MIN}–${TIMEOUT_MAX} 秒之间`
  }
  if (g.readTimeoutSeconds != null
      && (g.readTimeoutSeconds < TIMEOUT_MIN || g.readTimeoutSeconds > TIMEOUT_MAX)) {
    return `读取超时必须在 ${TIMEOUT_MIN}–${TIMEOUT_MAX} 秒之间`
  }
  const tags = g.suggestTags || []
  if (tags.length > TAGS_MAX_COUNT) return `建议标签最多 ${TAGS_MAX_COUNT} 个`
  if (tags.some(tag => (tag || '').trim().length > TAG_MAX_LENGTH)) {
    return `单个标签长度不能超过 ${TAG_MAX_LENGTH} 字符`
  }
  if (g.suggestCacheMinutes != null
      && (g.suggestCacheMinutes < CACHE_MINUTES_MIN || g.suggestCacheMinutes > CACHE_MINUTES_MAX)) {
    return `建议缓存时长必须在 ${CACHE_MINUTES_MIN}–${CACHE_MINUTES_MAX} 分钟之间`
  }
  return ''
}

/** 保存一个分组；成功后用返回的最新视图刷新整页（徽标会跟着变） */
async function saveGroup(group) {
  const errMsg = group === 'global' ? validateGlobal() : validateCapability(group)
  if (errMsg) return ElMessage.warning(errMsg)

  savingGroup.value = group
  try {
    const data = group === 'global'
      ? {
          connectTimeoutSeconds: forms.global.connectTimeoutSeconds,
          readTimeoutSeconds: forms.global.readTimeoutSeconds,
          suggestTags: forms.global.suggestTags,
          suggestCacheMinutes: forms.global.suggestCacheMinutes
        }
      : {
          enabled: forms[group].enabled,
          baseUrl: (forms[group].baseUrl || '').trim(),
          model: (forms[group].model || '').trim(),
          apiKey: (forms[group].apiKey || '').trim(),
          ...(group === 'chat' ? { maxTokens: forms.chat.maxTokens } : {})
        }
    const res = await updateAiSettingGroup(group, data)
    applyView(res.data)
    // 新密钥已提交，清空输入框（掩码显示在下方，输入框只承载下一次的新密钥）
    if (group !== 'global') forms[group].apiKey = ''
    ElMessage.success('已保存，配置即时生效')
  } catch (e) {
    // 错误已在拦截器处理（如校验失败的业务错误）
  } finally {
    savingGroup.value = null
  }
}

/** 清除已存密钥：发送特殊值 "-"（空串粘滞入库，不会回落到环境变量） */
async function clearApiKey(cap) {
  try {
    await ElMessageBox.confirm(
      '清除后不再使用该密钥（不会回落到环境变量）',
      `清除 ${CAP_LABELS[cap]} API Key`,
      { type: 'warning', confirmButtonText: '确认清除' }
    )
  } catch { return }
  savingGroup.value = cap
  try {
    const res = await updateAiSettingGroup(cap, { apiKey: CLEAR_KEY_SENTINEL })
    applyView(res.data)
    forms[cap].apiKey = ''
    ElMessage.success('已清除密钥')
  } catch (e) {
    // 错误已在拦截器处理
  } finally {
    savingGroup.value = null
  }
}

/** 测试连接：拿表单当前值（未保存也可以）发一次最小真实请求 */
async function testConnection(cap) {
  const errMsg = validateCapability(cap)
  if (errMsg) return ElMessage.warning(errMsg)

  testingCap.value = cap
  testResults[cap] = null
  try {
    const res = await testAiSetting({
      capability: cap,
      baseUrl: (forms[cap].baseUrl || '').trim(),
      model: (forms[cap].model || '').trim(),
      apiKey: (forms[cap].apiKey || '').trim()
    })
    testResults[cap] = res.data // { ok, latencyMs, message }
  } catch (e) {
    // 错误已在拦截器处理（网络失败 / 业务错误）
  } finally {
    testingCap.value = null
  }
}

onMounted(fetchSettings)
</script>

<style scoped>
.toolbar {
  display: flex;
  flex-wrap: wrap;
  align-items: center;
  gap: 12px;
  margin-bottom: 20px;
}

.toolbar-sub {
  flex: 1;
  min-width: 240px;
  font-size: 12px;
  color: var(--el-text-color-secondary);
}

.settings-card {
  margin-bottom: 20px;
}

.card-note {
  margin-bottom: 16px;
}

.key-row {
  display: flex;
  gap: 12px;
  width: 100%;
}

.key-masked {
  width: 100%;
  margin-top: 4px;
  font-size: 12px;
  color: var(--el-text-color-secondary);
}

.field-tip {
  width: 100%;
  margin-top: 4px;
  font-size: 12px;
  color: var(--el-text-color-secondary);
}

.dim-wrap {
  display: inline-block;
  width: 240px;
}

.card-actions {
  display: flex;
  gap: 12px;
}

.test-result {
  margin-top: 12px;
}
</style>
