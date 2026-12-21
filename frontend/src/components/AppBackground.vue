<template>
  <div
    v-if="visible"
    class="app-bg"
    :style="{ '--bg-blur': blurValue, filter: `blur(${blurValue})` }"
    aria-hidden="true"
  >
    <div
      v-if="background.type === 'solid'"
      class="app-bg-solid"
      :style="{ backgroundColor: background.solid }"
    />
    <div
      v-else-if="background.type === 'gradient'"
      class="app-bg-gradient"
      :style="{ background: gradientCss }"
    />
    <img
      v-else-if="background.type === 'image' && objectUrl"
      class="app-bg-image"
      :src="objectUrl"
      alt=""
    />
    <div class="app-bg-dim" :style="{ opacity: dimValue }" />
  </div>
</template>

<script setup>
import { computed, ref, watch, onUnmounted } from 'vue'
import { useRoute } from 'vue-router'
import { useAppearance } from '../composables/useAppearance'
import { loadBgImage, revokeBgUrl } from '../utils/appearanceBg'

/**
 * 渐变预设：全部用主题变量拼装，禁止写死颜色（themeGuard 会扫描本文件）。
 * 收尾色用超出 100% 的位置压深/提亮边缘，深浅色主题都自然过渡。
 */
const GRADIENT_PRESETS = {
  dawn: 'linear-gradient(160deg, var(--yt-bg-page) 0%, var(--yt-bg-inset) 55%, var(--yt-bg-surface) 100%)',
  dusk: 'linear-gradient(200deg, var(--yt-bg-page) 0%, var(--yt-bg-inset) 60%, var(--yt-dark-elevated) 100%)',
  forest: 'linear-gradient(150deg, var(--yt-bg-page) 0%, var(--yt-bg-surface) 50%, var(--yt-status-success-fg) 130%)',
  ocean: 'linear-gradient(170deg, var(--yt-bg-page) 0%, var(--yt-bg-inset) 45%, var(--yt-link) 140%)',
  mono: 'linear-gradient(180deg, var(--yt-bg-page) 0%, var(--yt-bg-surface-hover) 100%)'
}

const { settings } = useAppearance()
const route = useRoute()

const background = computed(() => settings.value.background)
const blurValue = computed(() => `${background.value.blur}px`)
const dimValue = computed(() => String(background.value.dim))
const gradientCss = computed(() => GRADIENT_PRESETS[background.value.gradient] || GRADIENT_PRESETS.dawn)

const objectUrl = ref('')
/** 请求序号：背景切换后，旧请求迟到的结果直接丢弃（竞态护栏） */
const loadSeq = ref(0)
const loadFailed = ref(false)

const visible = computed(
  () =>
    background.value.type !== 'none' &&
    !(background.value.scope === 'home' && route.path !== '/') &&
    !loadFailed.value
)

function applyBackground() {
  loadSeq.value += 1
  const seq = loadSeq.value
  loadFailed.value = false
  revokeBgUrl(objectUrl.value)
  objectUrl.value = ''
  if (background.value.type !== 'image' || !background.value.imageId) return
  const id = background.value.imageId
  loadBgImage(id)
    .then((blob) => {
      if (seq !== loadSeq.value) return // 过期请求：丢弃
      if (!blob) return
      objectUrl.value = URL.createObjectURL(blob)
    })
    .catch((err) => {
      if (seq !== loadSeq.value) return
      loadFailed.value = true
      console.warn('[AppBackground] 背景图加载失败，已降级为无背景:', err)
    })
}

// 只有背景类型或图片主键变化才走完整重载（revoke 旧 URL + 读 IndexedDB）；
// blur/dim/gradient 等纯样式字段由 computed 绑定直接响应，不挂 watcher，
// 避免图片模式下拖动滑块每档都重载一次（闪烁 + 多余 IDB 读）。
watch([() => background.value.type, () => background.value.imageId], applyBackground, { immediate: true })

onUnmounted(() => {
  loadSeq.value += 1
  revokeBgUrl(objectUrl.value)
  objectUrl.value = ''
})
</script>

<style scoped>
/* 模糊滤镜写在根层内联样式上（与 --bg-blur 同源，见 template 绑定）；外扩 inset 防边缘露白。
   层级在内容之下（z-index: -1），不拦截任何指针事件 */
.app-bg {
  position: fixed;
  inset: calc(-1 * var(--bg-blur));
  z-index: -1;
  pointer-events: none;
}
.app-bg-solid,
.app-bg-gradient,
.app-bg-image {
  position: absolute;
  inset: 0;
  width: 100%;
  height: 100%;
}
.app-bg-image {
  object-fit: cover;
}
.app-bg-dim {
  position: absolute;
  inset: 0;
  background: var(--yt-bg-page);
}
</style>
