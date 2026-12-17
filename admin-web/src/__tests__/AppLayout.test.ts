import { describe, it, expect, vi, beforeEach } from 'vitest'
import { nextTick } from 'vue'
import { mountPage } from './helpers'

vi.mock('@/api/auth', async () => {
  const { createAuthApiMocks } = await import('./mocks/factory')
  return createAuthApiMocks()
})

vi.mock('@/stores/auth', () => {
  const store = {
    menuTree: [] as unknown[],
    isReadOnly: false,
    userInfo: { realName: '管理员' },
    roleCode: 'SUPER_ADMIN',
    fetchMyMenus: vi.fn().mockResolvedValue([]),
    logout: vi.fn(),
  }
  return { useAuthStore: () => store }
})

vi.mock('@/stores/notification', () => {
  const store = {
    requestPermission: vi.fn(),
    connect: vi.fn(),
    disconnect: vi.fn(),
    fetchUnreadCount: vi.fn(),
    reset: vi.fn(),
  }
  return { useNotificationStore: () => store }
})

vi.mock('@/utils/readonly-guard', () => ({
  installReadonlyGuard: vi.fn(),
  uninstallReadonlyGuard: vi.fn(),
}))

vi.mock('vue-router', () => ({
  useRouter: () => ({ push: vi.fn() }),
  useRoute: () => ({ meta: { title: '' }, path: '/admin/dashboard' }),
}))

import AppLayout from '@/components/AppLayout.vue'

const COLLAPSE_KEY = 'eduadmin.sidebar-collapsed'

const stubs: Record<string, any> = {
  'el-container': { template: '<div><slot /></div>' },
  'el-aside': { template: '<aside :data-width="width"><slot /></aside>', props: ['width'] },
  'el-header': { template: '<header><slot /></header>' },
  'el-main': { template: '<main><slot /></main>' },
  'el-menu': { template: '<nav><slot /></nav>' },
  'el-breadcrumb': { template: '<nav><slot /></nav>' },
  'el-breadcrumb-item': { template: '<span><slot /></span>' },
  'el-dropdown': { template: '<div><slot /><slot name="dropdown" /></div>' },
  'el-dropdown-menu': { template: '<div><slot /></div>' },
  'el-dropdown-item': { template: '<div><slot /></div>' },
  'el-alert': { template: '<div class="el-alert"><slot /></div>' },
  // 折叠按钮包在 el-tooltip 内，需透传插槽才能点到
  'el-tooltip': { template: '<div><slot /></div>' },
  'router-view': { template: '<div class="router-view-stub" />' },
  MenuItem: true,
  NotificationBell: true,
}

function setViewportWidth(width: number) {
  Object.defineProperty(window, 'innerWidth', { value: width, configurable: true, writable: true })
}

function resizeTo(width: number) {
  setViewportWidth(width)
  window.dispatchEvent(new Event('resize'))
}

function asideWidth(wrapper: any) {
  return wrapper.find('aside').attributes('data-width')
}

describe('AppLayout 侧栏响应式折叠', () => {
  beforeEach(() => {
    localStorage.clear()
    setViewportWidth(1440)
  })

  it('宽屏（1440px）挂载不自动折叠', async () => {
    const w = mountPage(AppLayout, stubs)
    await nextTick()
    expect(asideWidth(w)).toBe('220px')
  })

  it('窄屏（718px）挂载自动折叠，且不覆盖用户记忆', async () => {
    setViewportWidth(718)
    const w = mountPage(AppLayout, stubs)
    await nextTick()
    expect(asideWidth(w)).toBe('64px')
    expect(localStorage.getItem(COLLAPSE_KEY)).toBeNull()
  })

  it('窄屏自动折叠后回到宽屏，恢复为用户记忆（无记忆则展开）', async () => {
    setViewportWidth(718)
    const w = mountPage(AppLayout, stubs)
    await nextTick()
    expect(asideWidth(w)).toBe('64px')

    resizeTo(1440)
    await nextTick()
    expect(asideWidth(w)).toBe('220px')
    expect(localStorage.getItem(COLLAPSE_KEY)).toBeNull()
  })

  it('用户记忆为折叠时，窄屏回到宽屏仍保持折叠', async () => {
    localStorage.setItem(COLLAPSE_KEY, '1')
    setViewportWidth(718)
    const w = mountPage(AppLayout, stubs)
    await nextTick()
    expect(asideWidth(w)).toBe('64px')

    resizeTo(1440)
    await nextTick()
    expect(asideWidth(w)).toBe('64px')
  })

  it('宽屏手动折叠会写入记忆，窄屏自动折叠不写', async () => {
    const w = mountPage(AppLayout, stubs)
    await nextTick()
    expect(asideWidth(w)).toBe('220px')

    await w.find('.collapse-btn').trigger('click')
    expect(asideWidth(w)).toBe('64px')
    expect(localStorage.getItem(COLLAPSE_KEY)).toBe('1')

    resizeTo(718)
    await nextTick()
    expect(asideWidth(w)).toBe('64px')

    // 手动展开后记忆更新为 0
    await w.find('.collapse-btn').trigger('click')
    expect(localStorage.getItem(COLLAPSE_KEY)).toBe('0')
    expect(asideWidth(w)).toBe('220px')
  })

  it('同一宽度内重复 resize 不产生抖动（保持在位）', async () => {
    setViewportWidth(718)
    const w = mountPage(AppLayout, stubs)
    await nextTick()
    resizeTo(700)
    await nextTick()
    resizeTo(680)
    await nextTick()
    expect(asideWidth(w)).toBe('64px')
  })
})
