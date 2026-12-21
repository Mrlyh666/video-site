import { describe, it, expect, beforeEach, afterEach, vi } from 'vitest'
import { mount, flushPromises, enableAutoUnmount } from '@vue/test-utils'
import { nextTick } from 'vue'
import AppBackground from '../AppBackground.vue'
import { useAppearance } from '../../composables/useAppearance'
import { sanitize } from '../../utils/appearanceAttrs'

// jsdom 里没有 vue-router：route.path 用普通对象模拟（scope 用例通过重新挂载覆盖两条分支）
const routeState = vi.hoisted(() => ({ path: '/' }))
const loadBgImageMock = vi.hoisted(() => vi.fn())

vi.mock('vue-router', () => ({
  useRoute: () => routeState
}))

vi.mock('../../utils/appearanceBg', () => ({
  loadBgImage: (...args) => loadBgImageMock(...args),
  revokeBgUrl: (url) => {
    if (url) URL.revokeObjectURL(url)
  },
  deleteBgImage: () => Promise.resolve()
}))

let settings

// 每个用例后卸载组件，避免残留 watcher 在下个用例的 mockReset 之后触发 loadBgImage
enableAutoUnmount(afterEach)

function mountBg() {
  return mount(AppBackground)
}

beforeEach(() => {
  loadBgImageMock.mockReset()
  ;({ settings } = useAppearance())
  settings.value = sanitize(null)
  let blobSeq = 0
  URL.createObjectURL = vi.fn(() => `blob:mock-${++blobSeq}`)
  URL.revokeObjectURL = vi.fn()
})

describe('AppBackground', () => {
  it("type: 'none' 时什么也不渲染", async () => {
    const wrapper = mountBg()
    await flushPromises()
    expect(wrapper.find('.app-bg').exists()).toBe(false)
  })

  it("type: 'solid' 时渲染纯色层，颜色来自设置", async () => {
    settings.value = sanitize({ background: { type: 'solid', solid: '#123456' } })
    const wrapper = mountBg()
    await nextTick()
    const layer = wrapper.find('.app-bg-solid')
    expect(layer.exists()).toBe(true)
    expect(layer.attributes('style')).toMatch(/background-color:\s*(#123456|rgb\(18, 52, 86\))/i)
  })

  it("type: 'gradient' 时渲染渐变层", async () => {
    settings.value = sanitize({ background: { type: 'gradient', gradient: 'dusk' } })
    const wrapper = mountBg()
    await nextTick()
    const layer = wrapper.find('.app-bg-gradient')
    expect(layer.exists()).toBe(true)
    expect(layer.attributes('style')).toContain('linear-gradient')
  })

  it("type: 'image' 时加载本机图片并显示 <img src='blob:...'>", async () => {
    loadBgImageMock.mockResolvedValue(new Blob(['img'], { type: 'image/png' }))
    settings.value = sanitize({ background: { type: 'image', imageId: 'id-1' } })
    const wrapper = mountBg()
    await flushPromises()
    expect(loadBgImageMock).toHaveBeenCalledWith('id-1')
    const img = wrapper.find('img.app-bg-image')
    expect(img.exists()).toBe(true)
    expect(img.attributes('src')).toMatch(/^blob:/)
  })

  it('imageId 变化时释放旧的 objectURL（恰好一次）并换新图', async () => {
    loadBgImageMock.mockResolvedValue(new Blob(['a'], { type: 'image/png' }))
    settings.value = sanitize({ background: { type: 'image', imageId: 'id-a' } })
    const wrapper = mountBg()
    await flushPromises()
    expect(wrapper.find('img.app-bg-image').attributes('src')).toBe('blob:mock-1')

    loadBgImageMock.mockResolvedValue(new Blob(['b'], { type: 'image/png' }))
    settings.value.background.imageId = 'id-b'
    await flushPromises()
    expect(URL.revokeObjectURL).toHaveBeenCalledTimes(1)
    expect(URL.revokeObjectURL).toHaveBeenCalledWith('blob:mock-1')
    expect(wrapper.find('img.app-bg-image').attributes('src')).toBe('blob:mock-2')
  })

  it('竞态：换图后旧请求的结果被丢弃', async () => {
    let resolveA
    loadBgImageMock.mockImplementationOnce(() => new Promise((resolve) => { resolveA = resolve }))
    settings.value = sanitize({ background: { type: 'image', imageId: 'id-a' } })
    const wrapper = mountBg()
    await flushPromises()
    expect(wrapper.find('img.app-bg-image').exists()).toBe(false)

    loadBgImageMock.mockResolvedValueOnce(new Blob(['b'], { type: 'image/png' }))
    settings.value.background.imageId = 'id-b'
    await flushPromises()
    const src = wrapper.find('img.app-bg-image').attributes('src')
    expect(src).toBe('blob:mock-1')

    // 旧请求迟到的结果不应覆盖新图
    resolveA(new Blob(['a'], { type: 'image/png' }))
    await flushPromises()
    expect(wrapper.find('img.app-bg-image').attributes('src')).toBe(src)
    expect(URL.createObjectURL).toHaveBeenCalledTimes(1)
  })

  it('图片加载失败时降级为不渲染并 console.warn', async () => {
    const warn = vi.spyOn(console, 'warn').mockImplementation(() => {})
    loadBgImageMock.mockRejectedValue(new Error('boom'))
    settings.value = sanitize({ background: { type: 'image', imageId: 'bad' } })
    const wrapper = mountBg()
    await flushPromises()
    expect(wrapper.find('.app-bg').exists()).toBe(false)
    expect(warn).toHaveBeenCalled()
    warn.mockRestore()
  })

  it("scope: 'home' 时只在 '/' 渲染（其它路径不渲染，回到 '/' 恢复）", async () => {
    settings.value = sanitize({ background: { type: 'solid', scope: 'home' } })

    routeState.path = '/search'
    let wrapper = mountBg()
    await nextTick()
    expect(wrapper.find('.app-bg').exists()).toBe(false)
    wrapper.unmount()

    routeState.path = '/'
    wrapper = mountBg()
    await nextTick()
    expect(wrapper.find('.app-bg').exists()).toBe(true)
    wrapper.unmount()
  })

  it('遮罩层透明度等于 settings.background.dim', async () => {
    loadBgImageMock.mockResolvedValue(new Blob(['img'], { type: 'image/png' }))
    settings.value = sanitize({ background: { type: 'image', imageId: 'id-1', dim: 0.3 } })
    const wrapper = mountBg()
    await flushPromises()
    expect(wrapper.find('.app-bg-dim').attributes('style')).toContain('opacity: 0.3')
  })

  it('模糊值写入根层 --bg-blur 变量', async () => {
    settings.value = sanitize({ background: { type: 'gradient', gradient: 'ocean', blur: 12 } })
    const wrapper = mountBg()
    await nextTick()
    expect(wrapper.find('.app-bg').attributes('style')).toContain('--bg-blur: 12px')
  })

  it('模糊滤镜写入根层 style：blur=4 时为 blur(4px)', async () => {
    settings.value = sanitize({ background: { type: 'gradient', gradient: 'ocean', blur: 4 } })
    const wrapper = mountBg()
    await nextTick()
    expect(wrapper.find('.app-bg').attributes('style')).toContain('blur(4px)')
  })

  it('blur=0 时滤镜为 blur(0px)（无视觉模糊，不报错）', async () => {
    settings.value = sanitize({ background: { type: 'solid', solid: '#123456', blur: 0 } })
    const wrapper = mountBg()
    await nextTick()
    expect(wrapper.find('.app-bg').attributes('style')).toContain('blur(0px)')
  })

  it('blur/dim 变化只更新样式：不重载图片、不释放当前 objectURL', async () => {
    loadBgImageMock.mockResolvedValue(new Blob(['img'], { type: 'image/png' }))
    settings.value = sanitize({ background: { type: 'image', imageId: 'id-1', blur: 2, dim: 0.2 } })
    const wrapper = mountBg()
    await flushPromises()
    expect(loadBgImageMock).toHaveBeenCalledTimes(1)
    const src = wrapper.find('img.app-bg-image').attributes('src')

    settings.value.background.blur = 10
    settings.value.background.dim = 0.6
    await nextTick()
    await flushPromises()

    expect(loadBgImageMock).toHaveBeenCalledTimes(1)
    expect(URL.revokeObjectURL).not.toHaveBeenCalled()
    expect(wrapper.find('img.app-bg-image').attributes('src')).toBe(src)
    expect(wrapper.find('.app-bg').attributes('style')).toContain('--bg-blur: 10px')
    expect(wrapper.find('.app-bg').attributes('style')).toContain('blur(10px)')
    expect(wrapper.find('.app-bg-dim').attributes('style')).toContain('opacity: 0.6')
  })

  it('卸载时释放 objectURL', async () => {
    loadBgImageMock.mockResolvedValue(new Blob(['img'], { type: 'image/png' }))
    settings.value = sanitize({ background: { type: 'image', imageId: 'id-1' } })
    const wrapper = mountBg()
    await flushPromises()
    wrapper.unmount()
    expect(URL.revokeObjectURL).toHaveBeenCalledWith('blob:mock-1')
  })
})
