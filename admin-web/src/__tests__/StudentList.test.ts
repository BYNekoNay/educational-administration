import { describe, it, expect, vi, beforeEach } from 'vitest'
import { nextTick } from 'vue'
import { mount } from '@vue/test-utils'
import { mountPage } from './helpers'

vi.mock('@/api/edu', async () => {
  const { createEduApiMocks } = await import('./mocks/factory')
  return createEduApiMocks()
})

import { studentApi } from '@/api/edu'
import StudentList from '@/views/edu/StudentList.vue'
import StudentRowActions from '@/views/edu/components/StudentRowActions.vue'

function m() { return mountPage(StudentList, { 'el-button': { template: '<button><slot /></button>' }, 'el-dialog': { template: '<div v-if="modelValue" class="el-dialog"><slot /><slot name="footer" /></div>', props: ['modelValue'] } }) }

/** 行操作组件依赖 el-dropdown 的具名插槽；原生未注册组件不会渲染 #dropdown，必须显式打桩 */
const ROW_ACTION_STUBS = {
  'el-button': { template: '<button><slot /></button>', props: ['type', 'size', 'link'], emits: ['click'] },
  'el-dropdown': { template: '<div><slot /><slot name="dropdown" /></div>' },
  'el-dropdown-menu': { template: '<div><slot /></div>' },
  'el-dropdown-item': { template: '<div><slot /></div>' },
}

describe('StudentList.vue', () => {
  beforeEach(() => { vi.clearAllMocks() })
  it('renders title', () => { expect(m().html()).toContain('学员管理') })
  it('renders add button', () => { expect(m().text()).toContain('新增学员') })
  it('calls list API', () => { m(); expect(vi.mocked(studentApi.list)).toHaveBeenCalled() })
  it('add opens dialog', async () => {
    const w = m()
    await w.findAll('button').find(b => b.text() === '新增学员')!.trigger('click')
    await nextTick()
    expect(w.find('.el-dialog').exists()).toBe(true)
  })
  it('row actions collapse into more dropdown and expose lifecycle commands', () => {
    const w = mount(StudentRowActions, {
      props: { row: { id: 1, name: '张三', status: 1 } as any },
      global: { stubs: ROW_ACTION_STUBS },
    })
    const text = w.text()
    expect(text).toContain('详情')
    expect(text).toContain('更多')
    // 下拉项在测试环境中直接展开渲染：确认生命周期操作仍可见
    expect(text).toContain('转班')
    expect(text).toContain('停课')
    expect(text).toContain('异动记录')
    expect(text).not.toContain('复课')
  })
  it('shows resume instead of suspend for suspended student', () => {
    const w = mount(StudentRowActions, {
      props: { row: { id: 2, name: '李四', status: 2 } as any },
      global: { stubs: ROW_ACTION_STUBS },
    })
    expect(w.text()).toContain('复课')
    expect(w.text()).not.toContain('停课')
  })
})
