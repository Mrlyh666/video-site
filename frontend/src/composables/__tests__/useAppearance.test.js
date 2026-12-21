import { describe, it, expect, beforeEach, vi } from 'vitest'
import { DEFAULT_APPEARANCE } from '../../utils/appearanceAttrs'

// localStorage mock（照抄 useDanmakuSettings.test.js:3-11 的写法）
const storage = new Map()
const localStorageMock = {
  getItem: vi.fn(key => storage.get(key) ?? null),
  setItem: vi.fn((key, val) => storage.set(key, val)),
  removeItem: vi.fn(key => storage.delete(key)),
  clear: vi.fn(() => storage.clear())
}
globalThis.localStorage = localStorageMock

// matchMedia 假实现：matches 读可变状态，addEventListener 的回调存下来供手动触发
const mediaState = { prefersDark: false, prefersReducedMotion: false }
const mediaListeners = { dark: [], motion: [] }
function makeMatchMedia() {
  return vi.fn(query => {
    const isDark = query.includes('dark')
    const key = isDark ? 'dark' : 'motion'
    return {
      media: query,
      get matches() {
        return isDark ? mediaState.prefersDark : mediaState.prefersReducedMotion
      },
      addEventListener: vi.fn((type, cb) => {
        if (type === 'change') mediaListeners[key].push(cb)
      }),
      removeEventListener: vi.fn(),
      addListener: vi.fn(),
      removeListener: vi.fn(),
      dispatchEvent: vi.fn(),
      onchange: null
    }
  })
}
globalThis.matchMedia = makeMatchMedia()

/** 模块级单例：每个用例都要重置模块再动态 import，否则状态会串 */
async function loadModule() {
  vi.resetModules()
  return await import('../useAppearance')
}

function resetHtml() {
  const el = document.documentElement
  el.removeAttribute('data-theme')
  el.removeAttribute('data-accent')
  el.removeAttribute('data-motion')
  el.removeAttribute('data-density')
  el.classList.remove('dark')
}

beforeEach(() => {
  storage.clear()
  mediaState.prefersDark = false
  mediaState.prefersReducedMotion = false
  mediaListeners.dark.length = 0
  mediaListeners.motion.length = 0
  localStorageMock.setItem.mockImplementation((key, val) => storage.set(key, val))
  localStorageMock.getItem.mockImplementation(key => storage.get(key) ?? null)
  resetHtml()
})

describe('useAppearance 读取存档', () => {
  it('无存档时等于默认值', async () => {
    const { useAppearance } = await loadModule()
    const { settings } = useAppearance()
    expect(settings.value).toEqual(DEFAULT_APPEARANCE)
  })

  it('有存档时加载存档', async () => {
    storage.set('appearance-settings', JSON.stringify({
      theme: 'dark', accent: 'blue', reduceMotion: 'on',
      background: { type: 'solid', solid: '#123456', blur: 12 },
      layout: { sidebar: 'mini', density: 'compact' }
    }))
    const { useAppearance } = await loadModule()
    const { settings } = useAppearance()
    expect(settings.value.theme).toBe('dark')
    expect(settings.value.accent).toBe('blue')
    expect(settings.value.reduceMotion).toBe('on')
    expect(settings.value.background.type).toBe('solid')
    expect(settings.value.background.solid).toBe('#123456')
    expect(settings.value.background.blur).toBe(12)
    expect(settings.value.layout.sidebar).toBe('mini')
    expect(settings.value.layout.density).toBe('compact')
  })

  it('存档坏 JSON 时回退默认且不抛', async () => {
    storage.set('appearance-settings', 'not-json{')
    const { useAppearance } = await loadModule()
    const { settings } = useAppearance()
    expect(settings.value).toEqual(DEFAULT_APPEARANCE)
  })

  it('存档字段非法时逐字段回退默认', async () => {
    storage.set('appearance-settings', JSON.stringify({ theme: 'purple', background: { blur: 'abc' } }))
    const { useAppearance } = await loadModule()
    const { settings } = useAppearance()
    expect(settings.value.theme).toBe('system')
    expect(settings.value.background.blur).toBe(8)
  })
})

describe('useAppearance update', () => {
  it('合法值返回 true 并持久化', async () => {
    const { useAppearance } = await loadModule()
    const { update } = useAppearance()
    expect(update('theme', 'dark')).toBe(true)
    expect(JSON.parse(storage.get('appearance-settings')).theme).toBe('dark')
  })

  it('非法值返回 false 且存档不变', async () => {
    const { useAppearance } = await loadModule()
    const { settings, update } = useAppearance()
    expect(update('theme', 'dark')).toBe(true)
    const saved = storage.get('appearance-settings')
    expect(update('theme', 'purple')).toBe(false)
    expect(settings.value.theme).toBe('dark')
    expect(storage.get('appearance-settings')).toBe(saved)
  })

  it('其余非法值同样不写入', async () => {
    const { useAppearance } = await loadModule()
    const { settings, update } = useAppearance()
    expect(update('accent', 'cyan')).toBe(false)
    expect(update('reduceMotion', 1)).toBe(false)
    expect(update('background.solid', 'red')).toBe(false)
    expect(update('background.blur', 'abc')).toBe(false)
    expect(update('background.dim', null)).toBe(false)
    expect(update('background.imageId', 42)).toBe(false)
    expect(update('layout.sidebar', 'wide')).toBe(false)
    expect(update('nope', 1)).toBe(false)
    expect(settings.value).toEqual(DEFAULT_APPEARANCE)
    expect(storage.has('appearance-settings')).toBe(false)
  })

  it('点号路径写入子树，数值字段夹取', async () => {
    const { useAppearance } = await loadModule()
    const { settings, update } = useAppearance()
    expect(update('background.blur', 30)).toBe(true)
    expect(settings.value.background.blur).toBe(24)
    expect(update('background.dim', 2)).toBe(true)
    expect(settings.value.background.dim).toBe(0.9)
    expect(update('layout.sidebar', 'mini')).toBe(true)
    expect(settings.value.layout.sidebar).toBe('mini')
    const saved = JSON.parse(storage.get('appearance-settings'))
    expect(saved.background.blur).toBe(24)
    expect(saved.layout.sidebar).toBe('mini')
  })

  it('imageId 接受字符串与 null', async () => {
    const { useAppearance } = await loadModule()
    const { settings, update } = useAppearance()
    expect(update('background.imageId', 'id-1')).toBe(true)
    expect(settings.value.background.imageId).toBe('id-1')
    expect(update('background.imageId', null)).toBe(true)
    expect(settings.value.background.imageId).toBe(null)
  })
})

describe('useAppearance 单例', () => {
  it('两次调用返回同一个 settings ref', async () => {
    const { useAppearance } = await loadModule()
    const a = useAppearance()
    const b = useAppearance()
    expect(a.settings).toBe(b.settings)
    a.update('accent', 'pink')
    expect(b.settings.value.accent).toBe('pink')
  })
})

describe('useAppearance reset / resetGroup', () => {
  it('reset 恢复默认并持久化', async () => {
    const { useAppearance } = await loadModule()
    const { settings, update, reset } = useAppearance()
    update('theme', 'dark')
    update('background.blur', 20)
    update('layout.density', 'compact')
    reset()
    expect(settings.value).toEqual(DEFAULT_APPEARANCE)
    expect(JSON.parse(storage.get('appearance-settings'))).toEqual(DEFAULT_APPEARANCE)
  })

  it('resetGroup("background") 只重置 background 子树', async () => {
    const { useAppearance } = await loadModule()
    const { settings, update, resetGroup } = useAppearance()
    update('theme', 'dark')
    update('background.type', 'solid')
    update('background.blur', 20)
    update('layout.density', 'compact')
    expect(resetGroup('background')).toBe(true)
    expect(settings.value.background).toEqual(DEFAULT_APPEARANCE.background)
    expect(settings.value.theme).toBe('dark')
    expect(settings.value.layout.density).toBe('compact')
  })

  it('resetGroup("appearance") / ("layout") 只动各自字段', async () => {
    const { useAppearance } = await loadModule()
    const { settings, update, resetGroup } = useAppearance()
    update('theme', 'dark')
    update('accent', 'green')
    update('background.type', 'solid')
    update('layout.sidebar', 'mini')
    expect(resetGroup('appearance')).toBe(true)
    expect(settings.value.theme).toBe('system')
    expect(settings.value.accent).toBe('red')
    expect(settings.value.background.type).toBe('solid')
    expect(resetGroup('layout')).toBe(true)
    expect(settings.value.layout).toEqual(DEFAULT_APPEARANCE.layout)
    expect(settings.value.background.type).toBe('solid')
  })

  it('未知分组返回 false 且不改设置', async () => {
    const { useAppearance } = await loadModule()
    const { settings, update, resetGroup } = useAppearance()
    update('theme', 'dark')
    expect(resetGroup('nope')).toBe(false)
    expect(settings.value.theme).toBe('dark')
  })
})

describe('useAppearance apply', () => {
  // 直接改 settings.value 再调 apply()：不借 update()（它内部已经调过 apply），
  // 否则导出的 apply 换成空函数这些断言照样通过。
  it('写入 data-theme / data-accent / data-density / data-motion，深色加 class dark', async () => {
    const { useAppearance } = await loadModule()
    const { settings, apply } = useAppearance()
    const el = document.documentElement

    settings.value.theme = 'dark'
    apply()
    expect(el.getAttribute('data-theme')).toBe('dark')
    expect(el.classList.contains('dark')).toBe(true)

    settings.value.accent = 'purple'
    settings.value.layout.density = 'compact'
    settings.value.reduceMotion = 'on'
    apply()
    expect(el.getAttribute('data-accent')).toBe('purple')
    expect(el.getAttribute('data-density')).toBe('compact')
    expect(el.getAttribute('data-motion')).toBe('reduce')

    settings.value.theme = 'light'
    settings.value.reduceMotion = 'off'
    apply()
    expect(el.getAttribute('data-theme')).toBe('light')
    expect(el.classList.contains('dark')).toBe(false)
    expect(el.hasAttribute('data-motion')).toBe(false)
  })
})

describe('useAppearance initAppearance', () => {
  it('Review Focus 2: matchMedia change 时跟随系统，显式取值后不再跟随', async () => {
    const { useAppearance, initAppearance } = await loadModule()
    const { update } = useAppearance()
    const el = document.documentElement

    initAppearance()
    expect(el.getAttribute('data-theme')).toBe('light')
    expect(mediaListeners.dark.length).toBe(1)

    mediaState.prefersDark = true
    mediaListeners.dark.forEach(cb => cb({ matches: true }))
    expect(el.getAttribute('data-theme')).toBe('dark')
    expect(el.classList.contains('dark')).toBe(true)

    update('theme', 'light')
    mediaListeners.dark.forEach(cb => cb({ matches: true }))
    expect(el.getAttribute('data-theme')).toBe('light')
    expect(el.classList.contains('dark')).toBe(false)
  })

  it('重复调用不重复挂监听', async () => {
    const { initAppearance } = await loadModule()
    initAppearance()
    initAppearance()
    expect(mediaListeners.dark.length).toBe(1)
    expect(mediaListeners.motion.length).toBe(1)
  })

  it('Review Focus 2: reduceMotion=system 时跟随系统，显式 off 后不再跟随', async () => {
    const { useAppearance, initAppearance } = await loadModule()
    const { update } = useAppearance()
    const el = document.documentElement

    initAppearance()
    expect(mediaListeners.motion.length).toBe(1)
    expect(el.hasAttribute('data-motion')).toBe(false)

    mediaState.prefersReducedMotion = true
    mediaListeners.motion.forEach(cb => cb({ matches: true }))
    expect(el.getAttribute('data-motion')).toBe('reduce')

    update('reduceMotion', 'off')
    mediaListeners.motion.forEach(cb => cb({ matches: true }))
    expect(el.hasAttribute('data-motion')).toBe(false)
  })

  it('只有 addListener 的老环境（Safari <14）也能跟随系统', async () => {
    const legacyListeners = { dark: [], motion: [] }
    globalThis.matchMedia = vi.fn(query => {
      const isDark = query.includes('dark')
      const key = isDark ? 'dark' : 'motion'
      return {
        media: query,
        get matches() {
          return isDark ? mediaState.prefersDark : mediaState.prefersReducedMotion
        },
        addListener: vi.fn(cb => legacyListeners[key].push(cb)),
        removeListener: vi.fn()
      }
    })
    try {
      const { initAppearance } = await loadModule()
      const el = document.documentElement

      initAppearance()
      expect(legacyListeners.dark.length).toBe(1)
      expect(legacyListeners.motion.length).toBe(1)

      mediaState.prefersDark = true
      legacyListeners.dark.forEach(cb => cb({ matches: true }))
      expect(el.getAttribute('data-theme')).toBe('dark')

      mediaState.prefersReducedMotion = true
      legacyListeners.motion.forEach(cb => cb({ matches: true }))
      expect(el.getAttribute('data-motion')).toBe('reduce')
    } finally {
      globalThis.matchMedia = makeMatchMedia()
    }
  })
})

describe('useAppearance 背景图清理', () => {
  // R1（Task 6 已落地 appearanceBg.js）：reset / resetGroup('background')
  // 在 imageId 非空时必须删除 IndexedDB 里的背景图。
  it('reset() 在 imageId 非空时调用 deleteBgImage', async () => {
    const deleteBgImage = vi.fn(() => Promise.resolve())
    vi.resetModules()
    vi.doMock('../../utils/appearanceBg', () => ({ deleteBgImage }))
    try {
      const { useAppearance } = await import('../useAppearance')
      const { update, reset } = useAppearance()
      update('background.imageId', 'id-1')
      reset()
      expect(deleteBgImage).toHaveBeenCalledWith('id-1')
    } finally {
      vi.doUnmock('../../utils/appearanceBg')
    }
  })

  it('resetGroup("background") 在 imageId 非空时调用 deleteBgImage', async () => {
    const deleteBgImage = vi.fn(() => Promise.resolve())
    vi.resetModules()
    vi.doMock('../../utils/appearanceBg', () => ({ deleteBgImage }))
    try {
      const { useAppearance } = await import('../useAppearance')
      const { update, resetGroup } = useAppearance()
      update('background.imageId', 'id-2')
      resetGroup('background')
      expect(deleteBgImage).toHaveBeenCalledWith('id-2')
    } finally {
      vi.doUnmock('../../utils/appearanceBg')
    }
  })
})

describe('useAppearance 存储不可用', () => {
  it('Review Focus 1: setItem 抛异常时 update 不抛、内存态仍生效、apply 仍写属性', async () => {
    localStorageMock.setItem.mockImplementation(() => {
      throw new Error('QuotaExceeded')
    })
    const { useAppearance } = await loadModule()
    const { settings, update, apply } = useAppearance()
    const el = document.documentElement

    expect(() => update('theme', 'dark')).not.toThrow()
    expect(settings.value.theme).toBe('dark')
    expect(storage.has('appearance-settings')).toBe(false)

    // 清掉 update 内部 apply() 写下的属性，再只靠 apply() 重新写回，
    // 这样断言依赖的是被测函数本身，而不是 update 的副作用。
    resetHtml()
    expect(el.hasAttribute('data-theme')).toBe(false)
    settings.value.theme = 'dark'
    apply()
    expect(el.getAttribute('data-theme')).toBe('dark')
    expect(el.classList.contains('dark')).toBe(true)
    expect(storage.has('appearance-settings')).toBe(false)
  })
})

describe('useAppearance 跨标签页同步（S8）', () => {
  /** 模拟「另一个标签页」改了 localStorage 后浏览器派发的 storage 事件 */
  function storageEvent(key) {
    return new StorageEvent('storage', { key })
  }

  it('其他标签页改主题 → 本页 settings 与 html 属性同步', async () => {
    const { useAppearance, initAppearance } = await loadModule()
    const { settings } = useAppearance()
    const el = document.documentElement
    initAppearance()
    expect(el.getAttribute('data-theme')).toBe('light')

    // 另一标签页写入 dark 主题（本页 setItem 不会触发 storage，这里直接改存储再派发事件）
    storage.set('appearance-settings', JSON.stringify({ ...DEFAULT_APPEARANCE, theme: 'dark', accent: 'blue' }))
    globalThis.dispatchEvent(storageEvent('appearance-settings'))

    expect(settings.value.theme).toBe('dark')
    expect(settings.value.accent).toBe('blue')
    expect(el.getAttribute('data-theme')).toBe('dark')
    expect(el.classList.contains('dark')).toBe(true)
  })

  it('其他标签页 clear()（key=null）→ 重读存档回到默认值', async () => {
    const { useAppearance, initAppearance } = await loadModule()
    const { update, settings } = useAppearance()
    const el = document.documentElement
    update('theme', 'dark')
    initAppearance()
    expect(el.getAttribute('data-theme')).toBe('dark')

    storage.clear()
    globalThis.dispatchEvent(storageEvent(null))

    expect(settings.value).toEqual(DEFAULT_APPEARANCE)
    expect(el.getAttribute('data-theme')).toBe('light')
    expect(el.classList.contains('dark')).toBe(false)
  })

  it('无关 key 的 storage 事件不动作', async () => {
    const { useAppearance, initAppearance } = await loadModule()
    const { update, settings } = useAppearance()
    update('theme', 'dark')
    initAppearance()

    globalThis.dispatchEvent(storageEvent('danmaku-settings'))

    expect(settings.value.theme).toBe('dark')
  })

  it('重复调用 initAppearance 不重复挂 storage 监听', async () => {
    const { initAppearance } = await loadModule()
    const storageListeners = []
    const original = globalThis.addEventListener
    globalThis.addEventListener = vi.fn((type, cb) => {
      if (type === 'storage') storageListeners.push(cb)
    })
    try {
      initAppearance()
      initAppearance()
      expect(storageListeners.length).toBe(1)
    } finally {
      globalThis.addEventListener = original
    }
  })
})
