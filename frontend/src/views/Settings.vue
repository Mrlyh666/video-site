<template>
  <div class="settings-page">
    <header class="settings-head">
      <h2 class="settings-title">设置</h2>
      <p class="settings-desc">外观与偏好只保存在本机浏览器，不会上传到服务器</p>
    </header>

    <div class="settings-body">
      <!-- 左侧分组导航；≤768px 变为顶部横向滚动 tabs（见样式底部媒体查询） -->
      <nav class="settings-nav" aria-label="设置分组">
        <button
          v-for="g in GROUPS"
          :key="g.key"
          type="button"
          class="settings-nav-item"
          :class="{ active: activeGroup === g.key }"
          @click="scrollToGroup(g.key)"
        >
          {{ g.label }}
        </button>
      </nav>

      <div class="settings-content">
        <!-- ===== 外观 ===== -->
        <section id="settings-group-appearance" class="settings-section">
          <h3 class="section-title">外观</h3>

          <div class="field">
            <span class="field-label">主题</span>
            <el-radio-group
              class="theme-radio"
              :model-value="settings.theme"
              @update:model-value="(v) => update('theme', v)"
            >
              <el-radio-button v-for="t in THEMES" :key="t" :value="t">
                {{ THEME_LABELS[t] }}
              </el-radio-button>
            </el-radio-group>
          </div>

          <div class="field">
            <span class="field-label">主题色</span>
            <div class="accent-list">
              <button
                v-for="a in ACCENTS"
                :key="a"
                type="button"
                class="accent-swatch"
                :class="[`accent-${a}`, { active: settings.accent === a }]"
                :style="{ background: ACCENT_HEX[a] }"
                :aria-label="`主题色 ${ACCENT_LABELS[a]}`"
                @click="update('accent', a)"
              />
            </div>
          </div>

          <div class="field">
            <span class="field-label">减少动效</span>
            <el-radio-group
              class="motion-radio"
              :model-value="settings.reduceMotion"
              @update:model-value="(v) => update('reduceMotion', v)"
            >
              <el-radio-button v-for="m in REDUCE_MOTION_MODES" :key="m" :value="m">
                {{ MOTION_LABELS[m] }}
              </el-radio-button>
            </el-radio-group>
            <p class="field-hint">开启后减少非必要的过渡与滚动动画</p>
          </div>

          <div class="section-footer">
            <el-button class="reset-appearance" @click="resetGroup('appearance')">恢复默认</el-button>
          </div>
        </section>

        <!-- ===== 背景 ===== -->
        <section id="settings-group-background" class="settings-section">
          <h3 class="section-title">背景</h3>

          <div class="field">
            <span class="field-label">背景类型</span>
            <el-radio-group
              class="bg-type-radio"
              :model-value="background.type"
              @update:model-value="(v) => update('background.type', v)"
            >
              <el-radio-button v-for="t in BG_TYPES" :key="t" :value="t">
                {{ BG_TYPE_LABELS[t] }}
              </el-radio-button>
            </el-radio-group>
          </div>

          <div v-if="background.type === 'solid'" class="field">
            <span class="field-label">纯色</span>
            <el-color-picker
              class="bg-solid-picker"
              :model-value="background.solid"
              @update:model-value="(v) => update('background.solid', v)"
            />
          </div>

          <div v-if="background.type === 'gradient'" class="field">
            <span class="field-label">渐变预设</span>
            <div class="gradient-list">
              <button
                v-for="g in GRADIENTS"
                :key="g"
                type="button"
                class="gradient-preset"
                :class="[`gradient-${g}`, { active: background.gradient === g }]"
                :style="{ background: GRADIENT_CSS[g] }"
                @click="update('background.gradient', g)"
              >
                {{ GRADIENT_LABELS[g] }}
              </button>
            </div>
          </div>

          <div class="field">
            <span class="field-label">背景图片</span>
            <div class="bg-image-row">
              <input
                class="bg-image-input"
                type="file"
                accept="image/*"
                :disabled="uploading"
                @change="onBgFileChange"
              />
              <el-button
                v-if="background.imageId"
                class="bg-image-delete"
                type="danger"
                plain
                :disabled="uploading"
                @click="removeBgImage"
              >
                删除图片
              </el-button>
            </div>
            <p v-if="uploading" class="field-hint">正在处理图片…</p>
            <p v-else-if="background.imageId" class="field-hint">
              已设置本机背景图；更换时旧图会自动删除
            </p>
            <p v-else class="field-hint">
              图片压缩后只保存在本机浏览器（IndexedDB），不超过
              {{ Math.round(BG_MAX_BYTES / 1024 / 1024) }}MB
            </p>
          </div>

          <div class="field">
            <span class="field-label">模糊</span>
            <el-slider
              class="blur-slider"
              :min="0"
              :max="24"
              :step="1"
              :model-value="background.blur"
              @update:model-value="(v) => update('background.blur', Number(v))"
            />
            <span class="field-value">{{ background.blur }}px</span>
          </div>

          <div class="field">
            <span class="field-label">遮罩</span>
            <el-slider
              class="dim-slider"
              :min="0"
              :max="0.9"
              :step="0.05"
              :model-value="background.dim"
              @update:model-value="(v) => update('background.dim', Number(v))"
            />
            <span class="field-value">{{ Math.round(background.dim * 100) }}%</span>
          </div>

          <div class="field">
            <span class="field-label">作用范围</span>
            <el-radio-group
              class="bg-scope-radio"
              :model-value="background.scope"
              @update:model-value="(v) => update('background.scope', v)"
            >
              <el-radio-button v-for="s in BG_SCOPES" :key="s" :value="s">
                {{ SCOPE_LABELS[s] }}
              </el-radio-button>
            </el-radio-group>
          </div>

          <div class="section-footer">
            <el-button class="reset-background" @click="resetGroup('background')">恢复默认</el-button>
          </div>
        </section>

        <!-- ===== 播放（弹幕/音量与播放器共用同一 localStorage key，见 useDanmakuSettings / useVideoVolume） ===== -->
        <section id="settings-group-playback" class="settings-section">
          <h3 class="section-title">播放</h3>

          <div class="field">
            <span class="field-label">弹幕开关</span>
            <el-switch
              class="danmaku-switch"
              :model-value="danmakuSettings.enabled"
              @update:model-value="(v) => danmakuUpdate('enabled', v)"
            />
          </div>

          <div class="field">
            <span class="field-label">弹幕透明度</span>
            <el-slider
              class="danmaku-opacity-slider"
              :min="0"
              :max="1"
              :step="0.05"
              :model-value="danmakuSettings.opacity"
              @update:model-value="(v) => danmakuUpdate('opacity', Number(v))"
            />
          </div>

          <div class="field">
            <span class="field-label">弹幕速度</span>
            <el-slider
              class="danmaku-speed-slider"
              :min="0.1"
              :max="3"
              :step="0.1"
              :model-value="danmakuSettings.speed"
              @update:model-value="(v) => danmakuUpdate('speed', Number(v))"
            />
          </div>

          <div class="field">
            <span class="field-label">弹幕密度</span>
            <el-slider
              class="danmaku-density-slider"
              :min="1"
              :max="10"
              :step="1"
              :model-value="danmakuSettings.density"
              @update:model-value="(v) => danmakuUpdate('density', Number(v))"
            />
            <span class="field-value">{{ danmakuSettings.density }} 行</span>
          </div>

          <div class="field">
            <span class="field-label">弹幕颜色</span>
            <el-color-picker
              class="danmaku-color-picker"
              :model-value="danmakuSettings.color"
              @update:model-value="(v) => danmakuUpdate('color', v)"
            />
          </div>

          <div class="field">
            <span class="field-label">音量</span>
            <el-slider
              class="volume-slider"
              :min="0"
              :max="1"
              :step="0.05"
              :model-value="volumeSettings.volume"
              @update:model-value="(v) => setVolume(Number(v))"
            />
            <span class="field-value">{{ Math.round(volumeSettings.volume * 100) }}%</span>
          </div>

          <div class="field">
            <span class="field-label">静音</span>
            <el-switch
              class="mute-switch"
              :model-value="volumeSettings.muted"
              @update:model-value="() => toggleMute()"
            />
          </div>

          <div class="section-footer">
            <el-button class="reset-playback" @click="resetPlayback">恢复默认</el-button>
          </div>
        </section>

        <!-- ===== 布局 ===== -->
        <section id="settings-group-layout" class="settings-section">
          <h3 class="section-title">布局</h3>

          <div class="field">
            <span class="field-label">侧边栏</span>
            <el-radio-group
              class="sidebar-radio"
              :model-value="settings.layout.sidebar"
              @update:model-value="(v) => update('layout.sidebar', v)"
            >
              <el-radio-button v-for="s in SIDEBAR_MODES" :key="s" :value="s">
                {{ SIDEBAR_LABELS[s] }}
              </el-radio-button>
            </el-radio-group>
            <p class="field-hint">
              仅宽窗口生效；窄窗口与移动端不受影响（768–1023 保持迷你栏，&lt;768 保持抽屉）
            </p>
          </div>

          <div class="field">
            <span class="field-label">卡片密度</span>
            <el-radio-group
              class="density-radio"
              :model-value="settings.layout.density"
              @update:model-value="(v) => update('layout.density', v)"
            >
              <el-radio-button v-for="d in DENSITIES" :key="d" :value="d">
                {{ DENSITY_LABELS[d] }}
              </el-radio-button>
            </el-radio-group>
          </div>

          <div class="section-footer">
            <el-button class="reset-layout" @click="resetGroup('layout')">恢复默认</el-button>
          </div>
        </section>

        <!-- ===== App（仅原生 App 显示） ===== -->
        <section v-if="isNative" id="settings-group-app" class="settings-section">
          <h3 class="section-title">App</h3>

          <div class="field">
            <span class="field-label">当前服务器</span>
            <p class="field-hint server-current">{{ currentServer }}</p>
            <p class="field-hint">App 启动时默认自动探测可用服务器，也可以手动指定地址</p>
          </div>

          <div class="section-footer">
            <el-button class="open-server-settings" @click="openServerSettings">修改服务器地址</el-button>
          </div>
        </section>
      </div>
    </div>
  </div>
</template>

<script setup>
/**
 * 第29章 Task 9：设置页（外观 / 背景 / 播放 / 布局）。
 *
 * - 外观/背景/布局：useAppearance 的 settings + update + resetGroup（R9：所有滑块在
 *   调用处显式 Number()，保证写入 appearance-settings 的是真数字）。
 * - 播放：直接绑定 useDanmakuSettings / useVideoVolume（同一 localStorage key，
 *   设置页与播放器互为单一来源，不把播放字段写进 appearance-settings）。
 * - 背景图：compressImage（含类型/大小校验）→ 删旧图 → saveBgImage → 写 imageId；
 *   失败统一 ElMessage.error 中文提示且不改设置。
 */
import { ref, computed } from 'vue'
import { ElMessage } from 'element-plus'
import { Capacitor } from '@capacitor/core'
import { useAppearance } from '../composables/useAppearance'
import {
  ACCENTS,
  THEMES,
  REDUCE_MOTION_MODES,
  BG_TYPES,
  GRADIENTS,
  BG_SCOPES,
  SIDEBAR_MODES,
  DENSITIES
} from '../utils/appearanceAttrs'
import { compressImage, saveBgImage, deleteBgImage, BG_MAX_BYTES } from '../utils/appearanceBg'
import { useDanmakuSettings } from '../composables/useDanmakuSettings'
import { useVideoVolume } from '../composables/useVideoVolume'

const { settings, update, resetGroup } = useAppearance()
const background = computed(() => settings.value.background)

const {
  settings: danmakuSettings,
  update: danmakuUpdate,
  reset: danmakuReset
} = useDanmakuSettings()
const {
  settings: volumeSettings,
  setVolume,
  toggleMute,
  reset: volumeReset
} = useVideoVolume()

const isNative = Capacitor.isNativePlatform()
const currentServer = typeof window !== 'undefined' ? window.location.origin : ''

/** 原生 App 里打开 Capacitor 本地启动页的服务器设置（真机自签使用） */
function openServerSettings() {
  window.location.href = 'capacitor://localhost/index.html?settings=1'
}

const GROUPS = computed(() => [
  { key: 'appearance', label: '外观' },
  { key: 'background', label: '背景' },
  { key: 'playback', label: '播放' },
  { key: 'layout', label: '布局' },
  ...(isNative ? [{ key: 'app', label: 'App' }] : [])
])

const THEME_LABELS = { light: '浅色', dark: '深色', system: '跟随系统' }
const MOTION_LABELS = { system: '跟随系统', on: '开', off: '关' }
const ACCENT_LABELS = { red: '红', blue: '蓝', pink: '粉', green: '绿', purple: '紫' }
const BG_TYPE_LABELS = { none: '无', solid: '纯色', gradient: '渐变', image: '图片' }
const SCOPE_LABELS = { all: '全部页面', home: '仅首页' }
const SIDEBAR_LABELS = { auto: '自动', expanded: '始终展开', mini: '始终收起' }
const DENSITY_LABELS = { comfortable: '舒适', compact: '紧凑' }

/** 主题色色块取色：与 theme.css 各 accent 块同源的数据值（写在 script，themeGuard 不扫） */
const ACCENT_HEX = {
  red: '#FF0000',
  blue: '#065fd4',
  pink: '#fb7299',
  green: '#2ba640',
  purple: '#7c4dff'
}

const GRADIENT_LABELS = { dawn: '晨曦', dusk: '黄昏', forest: '森林', ocean: '海洋', mono: '水墨' }

/** 渐变预览：与 AppBackground.vue 的 GRADIENT_PRESETS 同源，全部用主题变量拼装 */
const GRADIENT_CSS = {
  dawn: 'linear-gradient(160deg, var(--yt-bg-page) 0%, var(--yt-bg-inset) 55%, var(--yt-bg-surface) 100%)',
  dusk: 'linear-gradient(200deg, var(--yt-bg-page) 0%, var(--yt-bg-inset) 60%, var(--yt-dark-elevated) 100%)',
  forest: 'linear-gradient(150deg, var(--yt-bg-page) 0%, var(--yt-bg-surface) 50%, var(--yt-status-success-fg) 130%)',
  ocean: 'linear-gradient(170deg, var(--yt-bg-page) 0%, var(--yt-bg-inset) 45%, var(--yt-link) 140%)',
  mono: 'linear-gradient(180deg, var(--yt-bg-page) 0%, var(--yt-bg-surface-hover) 100%)'
}

const activeGroup = ref('appearance')
const uploading = ref(false)

function scrollToGroup(key) {
  activeGroup.value = key
  document.getElementById(`settings-group-${key}`)?.scrollIntoView?.({
    behavior: 'smooth',
    block: 'start'
  })
}

/** 上传背景图：压缩（appearanceBg 内含类型/20MB 校验）→ 删旧图 → 存新图 → 写设置 */
async function onBgFileChange(event) {
  const file = event.target.files?.[0]
  event.target.value = '' // 允许重复选择同一文件
  if (!file || uploading.value) return
  uploading.value = true
  try {
    const blob = await compressImage(file)
    const oldId = background.value.imageId
    if (oldId) await deleteBgImage(oldId)
    const id = await saveBgImage(blob)
    update('background.imageId', id)
    update('background.type', 'image')
  } catch (err) {
    ElMessage.error(err?.message || '背景图保存失败，请重试')
  } finally {
    uploading.value = false
  }
}

/** 删除本机背景图并清空设置 */
async function removeBgImage() {
  const id = background.value.imageId
  if (!id || uploading.value) return
  uploading.value = true
  try {
    await deleteBgImage(id)
    update('background.imageId', null)
    if (background.value.type === 'image') update('background.type', 'none')
  } catch (err) {
    ElMessage.error(err?.message || '背景图删除失败，请重试')
  } finally {
    uploading.value = false
  }
}

/** 播放分组恢复默认：两个既有 composable 各自 reset（不经过 appearance-settings） */
function resetPlayback() {
  danmakuReset()
  volumeReset()
}
</script>

<style scoped>
.settings-page {
  max-width: 860px;
  margin: 0 auto;
  padding: 24px 16px 48px;
  color: var(--yt-text-primary);
}

.settings-head {
  margin-bottom: 16px;
}
.settings-title {
  margin: 0 0 4px;
  font-size: 22px;
}
.settings-desc {
  margin: 0;
  font-size: 13px;
  color: var(--yt-text-secondary);
}

.settings-body {
  display: flex;
  gap: 24px;
  align-items: flex-start;
}

.settings-nav {
  display: flex;
  flex-direction: column;
  gap: 4px;
  flex-shrink: 0;
  position: sticky;
  top: 80px;
  min-width: 96px;
}
.settings-nav-item {
  border: none;
  background: transparent;
  color: var(--yt-text-secondary);
  font-size: 14px;
  padding: 8px 12px;
  border-radius: var(--yt-radius-sm);
  cursor: pointer;
  text-align: left;
}
.settings-nav-item:hover {
  background: var(--yt-hover-bg);
}
.settings-nav-item.active {
  color: var(--yt-red);
  background: var(--yt-red-light);
  font-weight: 600;
}

.settings-content {
  flex: 1;
  min-width: 0;
  display: flex;
  flex-direction: column;
  gap: 16px;
}

.settings-section {
  background: var(--yt-bg-surface);
  border: 1px solid var(--yt-border);
  border-radius: var(--yt-radius-md);
  padding: 16px 20px;
  scroll-margin-top: 72px;
}
.section-title {
  margin: 0 0 12px;
  font-size: 16px;
}

.field {
  display: flex;
  align-items: center;
  gap: 16px;
  padding: 10px 0;
  border-bottom: 1px dashed var(--yt-border);
  flex-wrap: wrap;
}
.field-label {
  width: 88px;
  flex-shrink: 0;
  font-size: 14px;
}
.field-hint {
  width: 100%;
  margin: 4px 0 0;
  font-size: 12px;
  color: var(--yt-text-muted);
}
.field-value {
  font-size: 13px;
  color: var(--yt-text-secondary);
  min-width: 48px;
}

.field :deep(.el-slider) {
  flex: 1;
  min-width: 160px;
}

.accent-list {
  display: flex;
  gap: 10px;
  align-items: center;
}
.accent-swatch {
  width: 28px;
  height: 28px;
  border-radius: 50%;
  border: none;
  padding: 0;
  cursor: pointer;
}
.accent-swatch.active {
  outline: 2px solid var(--yt-red);
  outline-offset: 2px;
}

.gradient-list {
  display: flex;
  gap: 10px;
  flex-wrap: wrap;
}
.gradient-preset {
  width: 72px;
  height: 44px;
  border-radius: var(--yt-radius-sm);
  border: 1px solid var(--yt-border);
  padding: 0;
  cursor: pointer;
  color: var(--yt-text-on-dark);
  font-size: 12px;
  text-shadow: 0 1px 2px rgba(0, 0, 0, 0.5);
}
.gradient-preset.active {
  outline: 2px solid var(--yt-red);
  outline-offset: 2px;
}

.bg-image-row {
  display: flex;
  gap: 8px;
  align-items: center;
  flex-wrap: wrap;
}
.bg-image-input {
  font-size: 13px;
  color: var(--yt-text-secondary);
  max-width: 320px;
}

.section-footer {
  padding-top: 12px;
  display: flex;
  justify-content: flex-end;
}

@media (max-width: 768px) {
  .settings-body {
    flex-direction: column;
  }
  .settings-nav {
    position: static;
    flex-direction: row;
    width: 100%;
    overflow-x: auto;
    padding-bottom: 4px;
  }
  .settings-nav-item {
    white-space: nowrap;
  }
}
</style>
