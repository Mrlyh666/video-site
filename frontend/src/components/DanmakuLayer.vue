<template>
  <div ref="layerRef" class="danmaku-layer" :style="{ opacity: settings.opacity }" v-show="settings.enabled">
    <span
      v-for="d in activeDanmakus"
      :key="d._key"
      :class="['danmaku-item', d.type]"
      :style="itemStyle(d)"
    >{{ d.content }}</span>
  </div>
</template>

<script setup>
import { ref, watch, onMounted, onUnmounted, nextTick } from 'vue'
import {
  computeAnimationDuration,
  computeDisplayDuration,
  computeScrollTravel,
  pickRow,
  normalizeColor
} from './danmakuUtils'

const props = defineProps({
  // <video> 元素（ref），组件自行监听 timeupdate 同步弹幕
  videoEl: { type: Object, default: null },
  // 弹幕列表 [{ id, content, timeOffset, type, color }]
  danmakus: { type: Array, default: () => [] },
  // 弹幕设置 { enabled, opacity, speed, density, color }
  settings: {
    type: Object,
    default: () => ({ enabled: true, opacity: 1, speed: 1, density: 5, color: '#ffffff' })
  }
})

// 当前活跃显示的弹幕
const activeDanmakus = ref([])
// 已展示过的弹幕 id，防止重复
const shownIds = new Set()
// 排序后的弹幕队列（按 timeOffset 升序）
const queue = []
// 队列指针
let queueIndex = 0
// 每行当前弹幕数（用于选行）
const occupancy = []
// 视频容器宽度（px），由 ResizeObserver 维护
const containerWidth = ref(0)

// 弹幕层 ref
const layerRef = ref(null)

// ResizeObserver 实例
let resizeObserver = null

function ensureOccupancy(rows) {
  while (occupancy.length < rows) occupancy.push(0)
}

function itemStyle(d) {
  const style = { color: normalizeColor(d.color) }
  // 刚发送的弹幕添加白色发光，与历史弹幕区分
  if (d._justSent) {
    style.textShadow = '0 0 4px rgba(255, 255, 255, 0.9), 0 0 8px rgba(255, 255, 255, 0.5), 0 0 2px rgba(0, 0, 0, 0.8)'
  }
  const rows = Math.max(1, props.settings.density)
  if (d.type === 'scroll') {
    const row = d._row
    style.top = `${(row / rows) * 80 + 6}%`
    // 速度倍率影响动画时长
    const duration = computeAnimationDuration(d.content, props.settings.speed)
    style.animationDuration = `${duration}s`
    // 滚动距离基于容器宽度（响应式），而非固定 120vw
    const travel = computeScrollTravel(containerWidth.value, d._width || 0)
    style['--danmaku-travel'] = `${travel}px`
  } else if (d.type === 'top') {
    style.top = '6%'
    style.animationDuration = `${4 / Math.max(0.1, props.settings.speed)}s`
  } else if (d.type === 'bottom') {
    style.bottom = '12%'
    style.animationDuration = `${4 / Math.max(0.1, props.settings.speed)}s`
  }
  return style
}

function renderDanmaku(d, durationOverride) {
  const key = `${d.id}_${Math.random().toString(36).slice(2, 8)}`
  const rows = Math.max(1, props.settings.density)
  ensureOccupancy(rows)
  const row = pickRow(occupancy, rows)
  const item = { ...d, _key: key, _row: row }
  activeDanmakus.value.push(item)
  occupancy[row]++

  // 使用覆盖时长（历史弹幕剩余展示时长）或默认时长
  const displayDuration = durationOverride || computeDisplayDuration(d.content, props.settings.speed, d.type)
  setTimeout(() => {
    activeDanmakus.value = activeDanmakus.value.filter(x => x._key !== key)
    if (item._row >= 0 && item._row < occupancy.length) {
      occupancy[item._row] = Math.max(0, occupancy[item._row] - 1)
    }
  }, displayDuration * 1000)
}

function flushDanmaku(currentTimeMs) {
  // 队列已排好序，从指针处扫描可展示的弹幕
  while (queueIndex < queue.length) {
    const d = queue[queueIndex]
    if (d.timeOffset > currentTimeMs) break
    queueIndex++
    if (!shownIds.has(d.id)) {
      shownIds.add(d.id)
      renderDanmaku(d)
    }
  }
}

// 监听弹幕列表变化：合并新弹幕到队列并重新排序
function rebuildQueue() {
  const incoming = props.danmakus.filter(d => !shownIds.has(d.id))
  if (incoming.length === 0) return
  incoming.forEach(d => {
    if (!queue.find(q => q.id === d.id)) queue.push(d)
  })
  queue.sort((a, b) => a.timeOffset - b.timeOffset)
  // 重置指针到合适位置
  queueIndex = 0
}

function onTimeUpdate() {
  const el = props.videoEl
  if (!el) return
  flushDanmaku(el.currentTime * 1000)
}

// WS 实时弹幕到达时，若已过该时间点则立即展示
function flushPending(currentTimeMs) {
  // 重新扫描整个队列（WS 可能插入了更早的弹幕）
  for (let i = 0; i < queue.length; i++) {
    const d = queue[i]
    if (d.timeOffset > currentTimeMs) continue
    if (shownIds.has(d.id)) continue

    shownIds.add(d.id)

    // 历史弹幕按时间偏移延迟渲染，模拟"滚动回放"效果
    // 每 1 秒历史延迟 100ms 渲染，最多 3 秒
    const elapsed = currentTimeMs - d.timeOffset
    const delay = Math.min(elapsed / 1000 * 100, 3000)
    if (delay === 0) {
      renderDanmaku(d)
    } else {
      setTimeout(() => {
        renderDanmaku(d)
      }, delay)
    }
  }
}

// 监听容器尺寸变化，更新滚动距离
function setupResizeObserver() {
  if (!layerRef.value || typeof ResizeObserver === 'undefined') return
  resizeObserver = new ResizeObserver(entries => {
    for (const entry of entries) {
      containerWidth.value = entry.contentRect.width
    }
  })
  resizeObserver.observe(layerRef.value)
}

// window.resize 兜底（ResizeObserver 可能不及时触发）
function onWindowResize() {
  if (layerRef.value) {
    containerWidth.value = layerRef.value.getBoundingClientRect().width
  }
}

watch(() => props.danmakus, () => {
  rebuildQueue()
  const el = props.videoEl
  if (el && el.currentTime) flushPending(el.currentTime * 1000)
}, { deep: true })

onMounted(() => {
  rebuildQueue()
  if (props.videoEl) {
    props.videoEl.addEventListener('timeupdate', onTimeUpdate)
    // 挂载时立即渲染已过时间点的弹幕（历史弹幕 + WS 实时弹幕）
    flushPending(props.videoEl.currentTime * 1000)
  }
  nextTick(() => {
    setupResizeObserver()
  })
  window.addEventListener('resize', onWindowResize)
})

onUnmounted(() => {
  if (props.videoEl) {
    props.videoEl.removeEventListener('timeupdate', onTimeUpdate)
  }
  if (resizeObserver) {
    resizeObserver.disconnect()
  }
  window.removeEventListener('resize', onWindowResize)
  activeDanmakus.value = []
})

defineExpose({ flushPending })
</script>

<style scoped>
.danmaku-layer {
  position: absolute;
  inset: 0;
  overflow: hidden;
  pointer-events: none;
  z-index: 5;
}
.danmaku-item {
  position: absolute;
  left: 100%;
  white-space: nowrap;
  font-size: 18px;
  font-weight: 600;
  text-shadow: 0 0 2px rgba(0, 0, 0, 0.8), 0 0 4px rgba(0, 0, 0, 0.5);
  will-change: transform;
  user-select: none;
}
/* 滚动弹幕：从右滑到左，距离基于容器宽度（--danmaku-travel） */
.danmaku-item.scroll {
  animation: danmaku-scroll linear forwards;
}
@keyframes danmaku-scroll {
  from { transform: translateX(0); }
  to { transform: translateX(calc(-1 * var(--danmaku-travel, 120vw))); }
}
/* 顶部弹幕：居中淡入淡出 */
.danmaku-item.top,
.danmaku-item.bottom {
  left: 50%;
  transform: translateX(-50%);
  animation: danmaku-fade ease-in-out forwards;
}
@keyframes danmaku-fade {
  0% { opacity: 0; }
  15% { opacity: 1; }
  85% { opacity: 1; }
  100% { opacity: 0; }
}
</style>
