/**
 * 第29章 Task 9：设置页（Settings.vue）测试。
 *
 * 覆盖：四个分组导航、外观/布局分组读写 appearance-settings、播放分组只写
 * danmaku-settings / video-volume（绝不写进 appearance-settings）、背景图上传
 * （超限报错不改设置 / 合法图片写入 imageId / 换图先删旧图 / 删除图片清空设置）、
 * 每组"恢复默认"、路由注册（requiresAuth === false），以及 R9：滑块更新必须是
 * number（即使组件层吐出字符串，调用处 Number() 兜底）。
 */
import { describe, it, expect, beforeEach, afterEach, vi } from 'vitest'
import { mount, flushPromises, enableAutoUnmount } from '@vue/test-utils'
import { nextTick } from 'vue'
import ElementPlus, { ElMessage } from 'element-plus'
import Settings from '../Settings.vue'
import { useAppearance } from '../../composables/useAppearance'
import { sanitize } from '../../utils/appearanceAttrs'
import { DEFAULT_DANMAKU_SETTINGS } from '../../composables/useDanmakuSettings'
import { DEFAULT_VIDEO_VOLUME } from '../../composables/useVideoVolume'

// 背景图 IO 全部 mock（jsdom 无 IndexedDB / canvas）；compressImage/saveBgImage 由用例按需编排
const bgMock = vi.hoisted(() => ({
  compressImage: vi.fn(),
  saveBgImage: vi.fn(),
  deleteBgImage: vi.fn()
}))

vi.mock('../../utils/appearanceBg', async (importOriginal) => {
  const actual = await importOriginal()
  return {
    ...actual,
    compressImage: (...args) => bgMock.compressImage(...args),
    saveBgImage: (...args) => bgMock.saveBgImage(...args),
    deleteBgImage: (...args) => bgMock.deleteBgImage(...args)
  }
})

const messageErrorSpy = vi.spyOn(ElMessage, 'error').mockImplementation(() => {})

enableAutoUnmount(afterEach)

let settings

function mountSettings() {
  return mount(Settings, {
    global: { plugins: [ElementPlus] }
  })
}

/** 把一个 File 塞进 file input 并触发 change */
async function chooseFile(wrapper, file) {
  const input = wrapper.find('input[type="file"]')
  Object.defineProperty(input.element, 'files', { value: [file], configurable: true })
  await input.trigger('change')
}

function storedAppearance() {
  return JSON.parse(localStorage.getItem('appearance-settings'))
}

beforeEach(() => {
  localStorage.clear()
  messageErrorSpy.mockClear()
  ;({ settings } = useAppearance())
  settings.value = sanitize(null)
  bgMock.compressImage.mockReset()
  bgMock.saveBgImage.mockReset()
  bgMock.deleteBgImage.mockReset()
  bgMock.deleteBgImage.mockImplementation(() => Promise.resolve())
})

describe('Settings 分组导航', () => {
  it('四个分组导航项存在：外观 / 背景 / 播放 / 布局', () => {
    const wrapper = mountSettings()
    const text = wrapper.text()
    expect(text).toContain('外观')
    expect(text).toContain('背景')
    expect(text).toContain('播放')
    expect(text).toContain('布局')
  })

  it('不出现字号缩放控件（无「字号」文案、无 fontScale 输入）', () => {
    const wrapper = mountSettings()
    expect(wrapper.text()).not.toContain('字号')
    expect(wrapper.html()).not.toContain('fontScale')
  })
})

describe('Settings 外观分组', () => {
  it('主题选 dark → appearance-settings.theme === dark', async () => {
    const wrapper = mountSettings()
    wrapper.findComponent('.theme-radio').vm.$emit('update:modelValue', 'dark')
    await nextTick()
    expect(storedAppearance().theme).toBe('dark')
  })

  it('主题色选 blue → accent === blue', async () => {
    const wrapper = mountSettings()
    await wrapper.find('.accent-blue').trigger('click')
    await nextTick()
    expect(storedAppearance().accent).toBe('blue')
  })

  it('减少动效选 on → reduceMotion === on', async () => {
    const wrapper = mountSettings()
    wrapper.findComponent('.motion-radio').vm.$emit('update:modelValue', 'on')
    await nextTick()
    expect(storedAppearance().reduceMotion).toBe('on')
  })
})

describe('Settings 布局分组', () => {
  it('侧边栏选 expanded → layout.sidebar === expanded', async () => {
    const wrapper = mountSettings()
    wrapper.findComponent('.sidebar-radio').vm.$emit('update:modelValue', 'expanded')
    await nextTick()
    expect(storedAppearance().layout.sidebar).toBe('expanded')
  })

  it('密度选 compact → layout.density === compact', async () => {
    const wrapper = mountSettings()
    wrapper.findComponent('.density-radio').vm.$emit('update:modelValue', 'compact')
    await nextTick()
    expect(storedAppearance().layout.density).toBe('compact')
  })

  it('分组文案注明窄窗口与移动端不受影响', () => {
    const wrapper = mountSettings()
    expect(wrapper.text()).toContain('窄窗口与移动端不受影响')
  })
})

describe('Settings 播放分组', () => {
  it('改弹幕开关只写 danmaku-settings，不写 appearance-settings', async () => {
    const wrapper = mountSettings()
    wrapper.findComponent('.danmaku-switch').vm.$emit('update:modelValue', false)
    await nextTick()
    expect(JSON.parse(localStorage.getItem('danmaku-settings')).enabled).toBe(false)
    // 播放操作绝不落 appearance-settings：整个流程里该 key 应保持不存在
    expect(localStorage.getItem('appearance-settings')).toBeNull()
  })

  it('改音量写 video-volume；弹幕透明度滑块传字符串也落成 number（R9）', async () => {
    const wrapper = mountSettings()
    wrapper.findComponent('.volume-slider').vm.$emit('update:modelValue', 0.42)
    await nextTick()
    expect(JSON.parse(localStorage.getItem('video-volume')).volume).toBe(0.42)

    wrapper.findComponent('.danmaku-opacity-slider').vm.$emit('update:modelValue', '0.5')
    await nextTick()
    const danmaku = JSON.parse(localStorage.getItem('danmaku-settings'))
    expect(danmaku.opacity).toBe(0.5)
    expect(typeof danmaku.opacity).toBe('number')
  })

  it('播放分组「恢复默认」→ 两个既有 key 回到默认值', async () => {
    localStorage.setItem(
      'danmaku-settings',
      JSON.stringify({ enabled: false, opacity: 0.3, speed: 2, density: 8, color: '#ff0000' })
    )
    localStorage.setItem('video-volume', JSON.stringify({ volume: 0.3, muted: true }))
    const wrapper = mountSettings()
    await wrapper.find('.reset-playback').trigger('click')
    await nextTick()
    expect(JSON.parse(localStorage.getItem('danmaku-settings'))).toEqual(DEFAULT_DANMAKU_SETTINGS)
    expect(JSON.parse(localStorage.getItem('video-volume'))).toEqual(DEFAULT_VIDEO_VOLUME)
  })
})

describe('Settings 背景分组', () => {
  it('选超过 20MB 的文件 → ElMessage.error 且 background.type 仍为 none', async () => {
    bgMock.compressImage.mockRejectedValue(
      new Error('图片不能超过 20MB（当前 21.0MB），请换一张更小的图片')
    )
    const wrapper = mountSettings()
    const bigFile = new File(['x'], 'big.png', { type: 'image/png' })
    Object.defineProperty(bigFile, 'size', { value: 21 * 1024 * 1024, configurable: true })
    await chooseFile(wrapper, bigFile)
    await flushPromises()
    expect(messageErrorSpy).toHaveBeenCalledTimes(1)
    expect(messageErrorSpy.mock.calls[0][0]).toContain('20MB')
    // 失败不落库：appearance-settings 保持不存在，内存态也仍是 none
    expect(localStorage.getItem('appearance-settings')).toBeNull()
    expect(settings.value.background.type).toBe('none')
  })

  it('选合法图片 → type === image 且 imageId 非空', async () => {
    bgMock.compressImage.mockResolvedValue(new Blob(['compressed'], { type: 'image/jpeg' }))
    bgMock.saveBgImage.mockResolvedValue('bg_new_id')
    const wrapper = mountSettings()
    await chooseFile(wrapper, new File(['img'], 'pic.png', { type: 'image/png' }))
    await flushPromises()
    expect(bgMock.saveBgImage).toHaveBeenCalledTimes(1)
    const stored = storedAppearance()
    expect(stored.background.type).toBe('image')
    expect(stored.background.imageId).toBe('bg_new_id')
    expect(messageErrorSpy).not.toHaveBeenCalled()
  })

  it('已有背景图时换图：先 deleteBgImage 旧 id，再写入新 id', async () => {
    settings.value = sanitize({ background: { type: 'image', imageId: 'bg_old' } })
    bgMock.compressImage.mockResolvedValue(new Blob(['compressed'], { type: 'image/jpeg' }))
    bgMock.saveBgImage.mockResolvedValue('bg_new_id')
    const wrapper = mountSettings()
    await chooseFile(wrapper, new File(['img'], 'pic2.png', { type: 'image/png' }))
    await flushPromises()
    expect(bgMock.deleteBgImage).toHaveBeenCalledWith('bg_old')
    expect(storedAppearance().background.imageId).toBe('bg_new_id')
  })

  it('删除图片 → deleteBgImage 调用旧 id 且设置清空（type 回 none）', async () => {
    settings.value = sanitize({ background: { type: 'image', imageId: 'bg_old' } })
    const wrapper = mountSettings()
    await wrapper.find('.bg-image-delete').trigger('click')
    await flushPromises()
    expect(bgMock.deleteBgImage).toHaveBeenCalledWith('bg_old')
    const stored = storedAppearance()
    expect(stored.background.imageId).toBeNull()
    expect(stored.background.type).toBe('none')
  })

  it('类型选 gradient + 预设选 ocean + 范围选 home → 全部写入 appearance-settings', async () => {
    const wrapper = mountSettings()
    wrapper.findComponent('.bg-type-radio').vm.$emit('update:modelValue', 'gradient')
    await nextTick()
    await wrapper.find('.gradient-ocean').trigger('click')
    await nextTick()
    wrapper.findComponent('.bg-scope-radio').vm.$emit('update:modelValue', 'home')
    await nextTick()
    const stored = storedAppearance()
    expect(stored.background.type).toBe('gradient')
    expect(stored.background.gradient).toBe('ocean')
    expect(stored.background.scope).toBe('home')
  })

  it('模糊滑块传字符串 → 落库为 number 18（R9：拖动不失效）', async () => {
    const wrapper = mountSettings()
    wrapper.findComponent('.blur-slider').vm.$emit('update:modelValue', '18')
    await nextTick()
    const blur = storedAppearance().background.blur
    expect(blur).toBe(18)
    expect(typeof blur).toBe('number')
  })

  it('遮罩滑块传字符串 → 落库为 number 0.3（R9）', async () => {
    const wrapper = mountSettings()
    wrapper.findComponent('.dim-slider').vm.$emit('update:modelValue', '0.3')
    await nextTick()
    const dim = storedAppearance().background.dim
    expect(dim).toBe(0.3)
    expect(typeof dim).toBe('number')
  })
})

describe('Settings 恢复默认', () => {
  it('每个分组底部都有「恢复默认」按钮', () => {
    const wrapper = mountSettings()
    expect(wrapper.find('.reset-appearance').exists()).toBe(true)
    expect(wrapper.find('.reset-background').exists()).toBe(true)
    expect(wrapper.find('.reset-playback').exists()).toBe(true)
    expect(wrapper.find('.reset-layout').exists()).toBe(true)
  })

  it('点外观分组「恢复默认」→ theme 回 system、accent 回 red', async () => {
    const wrapper = mountSettings()
    wrapper.findComponent('.theme-radio').vm.$emit('update:modelValue', 'dark')
    await nextTick()
    await wrapper.find('.accent-blue').trigger('click')
    await nextTick()
    expect(storedAppearance().theme).toBe('dark')
    expect(storedAppearance().accent).toBe('blue')

    await wrapper.find('.reset-appearance').trigger('click')
    await nextTick()
    const stored = storedAppearance()
    expect(stored.theme).toBe('system')
    expect(stored.accent).toBe('red')
  })
})

describe('Settings 路由', () => {
  it('/settings 已注册：name === Settings 且 meta.requiresAuth === true（S9：登录后才可用）', async () => {
    const router = (await import('../../router/index.js')).default
    const route = router.getRoutes().find((r) => r.name === 'Settings')
    expect(route).toBeTruthy()
    expect(route.path).toBe('/settings')
    expect(route.meta.requiresAuth).toBe(true)
  })
})
