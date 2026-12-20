import { describe, it, expect, beforeEach, afterEach, vi } from 'vitest'
import { mount, enableAutoUnmount } from '@vue/test-utils'
import { nextTick } from 'vue'
import AppLayout from '../AppLayout.vue'
import { useAppearance } from '../../composables/useAppearance'
import { sanitize } from '../../utils/appearanceAttrs'

// router.push spy（vi 在 hoisted 工厂里可用）：断言汉堡不再跳首页
const pushMock = vi.hoisted(() => vi.fn())

// vue-router mock：route 必须是 reactive，路由变化才能触发组件里的 computed 重算；
// __testRoute 额外导出供测试改写 route.path
vi.mock('vue-router', async () => {
  const { reactive } = await import('vue')
  const route = reactive({ path: '/' })
  return {
    useRoute: () => route,
    useRouter: () => ({ push: pushMock }),
    __testRoute: route
  }
})

// ws store mock：AppLayout 挂载时会 connect/refreshUnread，空实现即可
vi.mock('../../stores/ws', () => ({
  useWsStore: () => ({
    connect: () => {},
    refreshUnread: () => {},
    refreshMessagesUnread: () => {},
    unreadCount: 0
  })
}))

import { __testRoute as route } from 'vue-router'

// 每个用例后卸载组件：清掉 watcher，并让 onUnmounted 复位 body.overflow
enableAutoUnmount(afterEach)

let settings
let update

/** 改写窗口宽度并派发 resize（AppLayout 用 viewportWidth ref 跟随） */
function setViewport(width) {
  Object.defineProperty(window, 'innerWidth', { value: width, configurable: true, writable: true })
  window.dispatchEvent(new Event('resize'))
}

function mountLayout() {
  return mount(AppLayout, {
    global: { stubs: { AppHeader: true, AppSidebar: true, RouterLink: true } }
  })
}

/** AppSidebar stub 原样声明了 mini prop，直接读 prop 而不是猜 DOM 属性 */
function sidebarMini(wrapper) {
  return wrapper.findComponent({ name: 'AppSidebar' }).props('mini')
}

/** AppHeader 已 stub，点汉堡 = 从 stub 上派发 toggle-sidebar 事件 */
function clickHamburger(wrapper) {
  wrapper.findComponent({ name: 'AppHeader' }).vm.$emit('toggle-sidebar')
}

beforeEach(() => {
  localStorage.clear()
  route.path = '/'
  pushMock.mockReset()
  ;({ settings, update } = useAppearance())
  settings.value = sanitize(null)
  document.body.style.overflow = ''
})

describe('AppLayout 侧边栏形态偏好与汉堡切换', () => {
  it('1280 + auto：首页 mini=true，/search mini=false（与改造前一致）', async () => {
    setViewport(1280)
    route.path = '/'
    let wrapper = mountLayout()
    expect(sidebarMini(wrapper)).toBe(true)
    wrapper.unmount()

    route.path = '/search'
    wrapper = mountLayout()
    expect(sidebarMini(wrapper)).toBe(false)
    wrapper.unmount()
  })

  it('1280 + expanded：首页 mini=false（显式偏好压过首页默认迷你栏）', async () => {
    setViewport(1280)
    route.path = '/'
    settings.value.layout.sidebar = 'expanded'
    const wrapper = mountLayout()
    expect(sidebarMini(wrapper)).toBe(false)
    wrapper.unmount()
  })

  it('1280 + mini：/search 的 mini=true（显式偏好忽略 route.path）', async () => {
    setViewport(1280)
    route.path = '/search'
    settings.value.layout.sidebar = 'mini'
    const wrapper = mountLayout()
    expect(sidebarMini(wrapper)).toBe(true)
    wrapper.unmount()
  })

  it('900 + expanded：仍为 true（768–1023 恒迷你栏，优先于偏好）', async () => {
    setViewport(900)
    route.path = '/'
    settings.value.layout.sidebar = 'expanded'
    const wrapper = mountLayout()
    expect(sidebarMini(wrapper)).toBe(true)
    wrapper.unmount()
  })

  it('430 + mini：仍为 false（移动端恒完整栏，优先于偏好）', async () => {
    setViewport(430)
    route.path = '/'
    settings.value.layout.sidebar = 'mini'
    const wrapper = mountLayout()
    expect(sidebarMini(wrapper)).toBe(false)
    wrapper.unmount()
  })

  it('汉堡：1280 + auto 在 /search 点击后 mini 变 true，且不再 router.push 跳首页', async () => {
    setViewport(1280)
    route.path = '/search'
    const wrapper = mountLayout()
    expect(sidebarMini(wrapper)).toBe(false)

    clickHamburger(wrapper)
    await nextTick()
    expect(sidebarMini(wrapper)).toBe(true)
    expect(pushMock).not.toHaveBeenCalled()
    wrapper.unmount()
  })

  it('临时状态跨路由存活：切换后路由从 /search 改到非首页，mini 不被重置', async () => {
    setViewport(1280)
    route.path = '/search'
    const wrapper = mountLayout()
    clickHamburger(wrapper)
    await nextTick()
    expect(sidebarMini(wrapper)).toBe(true)

    // auto 在非首页本应 mini=false；若临时状态被路由变化重置就会变 false
    route.path = '/watch/123'
    await nextTick()
    expect(sidebarMini(wrapper)).toBe(true)
    wrapper.unmount()
  })

  it('临时状态不写回：localStorage 字节不变；重新 mount 后回到偏好值', async () => {
    setViewport(1280)
    route.path = '/search'
    settings.value.layout.sidebar = 'auto'
    // 预置一份真实格式的存档，切换前后字节必须完全相同
    localStorage.setItem('appearance-settings', JSON.stringify(sanitize(null)))
    const before = localStorage.getItem('appearance-settings')

    const wrapper = mountLayout()
    expect(sidebarMini(wrapper)).toBe(false)
    clickHamburger(wrapper)
    await nextTick()
    expect(sidebarMini(wrapper)).toBe(true)
    expect(localStorage.getItem('appearance-settings')).toBe(before)
    wrapper.unmount()

    // 刷新（重新挂载）后没有临时状态，回到偏好 auto 在 /search 的取值
    const remounted = mountLayout()
    expect(sidebarMini(remounted)).toBe(false)
    remounted.unmount()
  })

  it('偏好变更重置临时状态：切换后 update(layout.sidebar) 立即跟随新偏好', async () => {
    setViewport(1280)
    route.path = '/search'
    const wrapper = mountLayout()
    clickHamburger(wrapper)
    await nextTick()
    expect(sidebarMini(wrapper)).toBe(true)

    update('layout.sidebar', 'expanded')
    await nextTick()
    expect(sidebarMini(wrapper)).toBe(false)
    wrapper.unmount()
  })

  it('移动端：430 点击汉堡打开抽屉（sidebar-open 类），再点一次关闭', async () => {
    setViewport(430)
    const wrapper = mountLayout()
    expect(wrapper.classes()).not.toContain('sidebar-open')

    clickHamburger(wrapper)
    await nextTick()
    expect(wrapper.classes()).toContain('sidebar-open')

    clickHamburger(wrapper)
    await nextTick()
    expect(wrapper.classes()).not.toContain('sidebar-open')
    wrapper.unmount()
  })
})
