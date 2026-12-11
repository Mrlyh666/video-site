<template>
  <div class="admin-audit-rules">
    <!-- 顶部：启用数（上限 30）+ 新增 -->
    <div class="toolbar">
      <el-tag :type="enabledCount >= MAX_ENABLED ? 'warning' : 'success'" size="small">
        已启用 {{ enabledCount }}/{{ MAX_ENABLED }}
      </el-tag>
      <span class="toolbar-sub">只有启用的规则会参与 AI 提示的向量检索，改完规则请到视频详情点「重新分析」验证</span>
      <el-button type="primary" @click="openCreate">新增规则</el-button>
    </div>

    <!-- 规则表格：正文过长截断，hover 看全文 -->
    <el-table v-loading="loading" :data="rules" stripe border row-key="id" style="width: 100%">
      <el-table-column prop="id" label="ID" width="60" />
      <el-table-column prop="title" label="标题" min-width="160" show-overflow-tooltip />
      <el-table-column prop="content" label="正文" min-width="320" show-overflow-tooltip />
      <el-table-column prop="category" label="分类" width="120" />
      <el-table-column label="启用" width="90">
        <template #default="{ row }">
          <el-switch
            :model-value="row.enabled === 1"
            :loading="togglingId === row.id"
            @change="value => toggleEnabled(row, value)"
          />
        </template>
      </el-table-column>
      <el-table-column label="更新时间" width="150">
        <template #default="{ row }">{{ formatDate(row.updatedAt) || '—' }}</template>
      </el-table-column>
      <el-table-column label="操作" width="140" fixed="right">
        <template #default="{ row }">
          <el-button link type="primary" size="small" @click="openEdit(row)">编辑</el-button>
          <el-button link type="danger" size="small" @click="handleDelete(row)">删除</el-button>
        </template>
      </el-table-column>
    </el-table>

    <!-- 新增 / 编辑弹窗：字段长度与 audit_rules 表列长对齐，避免 allow-create 打穿 DB -->
    <el-dialog v-model="dialogVisible" :title="dialogTitle" width="640px">
      <el-form :model="form" label-width="80px">
        <el-form-item label="标题" required>
          <el-input
            v-model="form.title"
            maxlength="100"
            show-word-limit
            placeholder="规则短名，如「标题与内容不符」"
          />
        </el-form-item>
        <el-form-item label="正文" required>
          <el-input
            v-model="form.content"
            type="textarea"
            :rows="5"
            maxlength="2000"
            show-word-limit
            placeholder="规则正文，命中后会注入 AI 提示词；写得越具体，提示越准"
          />
        </el-form-item>
        <el-form-item label="分类">
          <el-select
            v-model="form.category"
            filterable
            allow-create
            default-first-option
            clearable
            placeholder="选择已有分类，或直接输入新分类（≤32 字）"
            style="width: 100%"
          >
            <el-option v-for="item in categories" :key="item" :label="item" :value="item" />
          </el-select>
        </el-form-item>
      </el-form>
      <template #footer>
        <el-button @click="dialogVisible = false">取消</el-button>
        <el-button type="primary" :loading="submitting" @click="saveRule">保存</el-button>
      </template>
    </el-dialog>
  </div>
</template>

<script setup>
import { ref, computed, onMounted } from 'vue'
import { ElMessage, ElMessageBox } from 'element-plus'
import { listAuditRules, createAuditRule, updateAuditRule, setAuditRuleEnabled, deleteAuditRule } from '../../api/admin'

// 与 backend AuditRuleService 的校验 / audit_rules 表列长保持一致
const MAX_ENABLED = 30
const MAX_TITLE = 100
const MAX_CONTENT = 2000
const MAX_CATEGORY = 32
const DEFAULT_CATEGORY = 'general'
// 种子规则用到的分类，作为 allow-create 的候选
const DEFAULT_CATEGORIES = ['general', '内容安全', '标题党', '医疗健康', '版权', '广告导流']

const rules = ref([])
const loading = ref(false)

const dialogVisible = ref(false)
const editingId = ref(null)
const submitting = ref(false)
// 正在切换启用状态的规则 id（只锁那一行 switch）
const togglingId = ref(null)
const form = ref({ title: '', content: '', category: DEFAULT_CATEGORY })

const dialogTitle = computed(() => (editingId.value ? '编辑规则' : '新增规则'))
const enabledCount = computed(() => rules.value.filter(rule => rule.enabled === 1).length)

/**
 * 分类候选 = 种子分类 ∪ 现有规则的分类 ∪ 当前表单值。
 * 最后一项保证编辑一条自定义分类的规则时，el-select 能正确回填并显示该值。
 */
const categories = computed(() => {
  const set = new Set(DEFAULT_CATEGORIES)
  for (const rule of rules.value) {
    if (rule.category) set.add(rule.category)
  }
  if (form.value.category) set.add(form.value.category)
  return Array.from(set)
})

async function fetchRules() {
  loading.value = true
  try {
    const res = await listAuditRules()
    rules.value = res.data || []
  } catch (e) {
    // 错误已在拦截器处理
  } finally {
    loading.value = false
  }
}

function openCreate() {
  editingId.value = null
  form.value = { title: '', content: '', category: DEFAULT_CATEGORY }
  dialogVisible.value = true
}

function openEdit(row) {
  editingId.value = row.id
  form.value = {
    title: row.title || '',
    content: row.content || '',
    // 自定义分类也原样回填（categories 计算属性会把它并进候选项）
    category: row.category || DEFAULT_CATEGORY
  }
  dialogVisible.value = true
}

async function saveRule() {
  const title = (form.value.title || '').trim()
  const content = (form.value.content || '').trim()
  const category = (form.value.category || '').trim() || DEFAULT_CATEGORY

  // 前端先挡一遍（后端还会校验），文案与后端一致，避免提交后才看到报错
  if (!title) return ElMessage.warning('规则标题不能为空')
  if (title.length > MAX_TITLE) return ElMessage.warning(`规则标题不能超过 ${MAX_TITLE} 个字符`)
  if (!content) return ElMessage.warning('规则正文不能为空')
  if (content.length > MAX_CONTENT) return ElMessage.warning(`规则正文不能超过 ${MAX_CONTENT} 个字符`)
  if (category.length > MAX_CATEGORY) return ElMessage.warning(`规则分类不能超过 ${MAX_CATEGORY} 个字符`)

  submitting.value = true
  try {
    const payload = { title, content, category }
    if (editingId.value) {
      await updateAuditRule(editingId.value, payload)
      ElMessage.success('已保存规则')
    } else {
      await createAuditRule(payload)
      ElMessage.success('已新增规则（默认启用）')
    }
    dialogVisible.value = false
    fetchRules()
  } catch (e) {
    // 错误已在拦截器处理（如启用规则已达 30 条）
  } finally {
    submitting.value = false
  }
}

/**
 * 启用 / 停用。switch 绑的是 :model-value，失败时不改行状态，视觉上自动回到原值。
 * 启用方向超过 30 条时后端报业务错误，拦截器已弹 toast。
 */
async function toggleEnabled(row, value) {
  togglingId.value = row.id
  try {
    const res = await setAuditRuleEnabled(row.id, value)
    row.enabled = res.data && res.data.enabled != null ? res.data.enabled : (value ? 1 : 0)
    ElMessage.success(value ? '已启用' : '已停用')
  } catch (e) {
    // 失败保持原状态（row.enabled 不变）
  } finally {
    togglingId.value = null
  }
}

async function handleDelete(row) {
  try {
    await ElMessageBox.confirm(
      `确定删除规则「${row.title}」吗？删除后 AI 不会再参考这条规则。`,
      '删除规则',
      { type: 'warning', confirmButtonText: '确认删除' }
    )
  } catch { return }
  try {
    await deleteAuditRule(row.id)
    ElMessage.success('已删除')
    fetchRules()
  } catch (e) {
    // 错误已在拦截器处理
  }
}

function formatDate(dateStr) {
  if (!dateStr) return ''
  const d = new Date(dateStr)
  const pad = n => String(n).padStart(2, '0')
  return `${d.getFullYear()}-${pad(d.getMonth() + 1)}-${pad(d.getDate())} ${pad(d.getHours())}:${pad(d.getMinutes())}`
}

onMounted(fetchRules)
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
</style>
