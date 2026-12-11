import { describe, it, expect, vi, beforeEach } from 'vitest'
import { createPinia, setActivePinia } from 'pinia'
import { mountPage } from './helpers'

vi.mock('@/api/auth', async () => {
  const { createAuthApiMocks } = await import('./mocks/factory')
  return createAuthApiMocks()
})

import { dashboardApi, statisticsApi } from '@/api/auth'
import { useAuthStore } from '@/stores/auth'
import Dashboard from '@/views/dashboard/Dashboard.vue'

describe('Dashboard.vue', () => {
  beforeEach(() => { vi.clearAllMocks() })
  function m(role = '') {
    const pinia = createPinia()
    setActivePinia(pinia)
    if (role) useAuthStore().roleCode = role
    return mountPage(Dashboard, {}, [pinia])
  }

  it('renders title', () => { expect(m().html()).toContain('运营数据看板') })
  it('renders stat card labels', () => {
    const t = m().text()
    expect(t).toContain('在册学员')
    expect(t).toContain('本月课次')
    expect(t).toContain('本月营收')
    expect(t).toContain('到课率')
  })
  it('renders export buttons', () => {
    const t = m('SUPER_ADMIN').text()
    expect(t).toContain('导出台账')
    expect(t).toContain('导出课时消耗')
    expect(t).toContain('导出薪资')
  })
  it('hides export buttons for non-finance roles', () => {
    const t = m('EDU_ADMIN').text()
    expect(t).not.toContain('导出台账')
    expect(t).not.toContain('导出薪资')
  })
  it('renders multidimensional statistics', () => {
    const t = m('SUPER_ADMIN').text()
    expect(t).toContain('多维运营分析')
    expect(t).toContain('教师工作量')
    expect(t).toContain('学员流失率')
    expect(t).toContain('班级活跃度')
    expect(t).toContain('课程盈利')
    expect(t).toContain('收费率')
  })
  it('hides finance-only tabs when role is unresolved', () => {
    // 角色码未解析（空）时不能闪现财务页签
    const t = m().text()
    expect(t).toContain('学员流失率')
    expect(t).not.toContain('课程盈利')
    expect(t).not.toContain('收费率')
  })
  it('renders 流失预警 tab content and loads risk warning APIs', () => {
    const t = m('EDU_ADMIN').text()
    // el-tab-pane 在测试中被 stub 为仅渲染内容，页签标题不进入文本；断言内容面板已挂载
    expect(t).toContain('风险学员总数')
    expect(vi.mocked(statisticsApi.riskSummary)).toHaveBeenCalled()
    expect(vi.mocked(statisticsApi.riskWarnings)).toHaveBeenCalled()
  })
  it('calls dashboard API', () => { m(); expect(vi.mocked(dashboardApi.get)).toHaveBeenCalled() })
  it('calls todos API for todo workbench', () => { m(); expect(vi.mocked(dashboardApi.todos)).toHaveBeenCalled() })
  it('renders todo workbench with categories and items', async () => {
    vi.mocked(dashboardApi.todos).mockResolvedValueOnce({
      data: {
        categories: [
          { key: 'enrollment', label: '待审核报名', count: 3, visible: true, route: '/edu/enrollments', query: { status: 1 } },
          { key: 'refund', label: '待审核退费', count: 1, visible: true, route: '/finance/refunds', query: { status: 1 } },
          { key: 'risk', label: '高风险待跟进', count: 2, visible: true, route: null, query: {} },
        ],
        items: [
          { key: 'enrollment', bizId: 11, title: '张三 报名「钢琴基础」', detail: '待审核报名', createTime: '2026-11-30T09:00:00', route: '/edu/enrollments', query: { status: 1 } },
          { key: 'risk', bizId: 22, title: '李四（高风险）', detail: '连续缺勤', createTime: null, route: null, query: {} },
        ],
      },
    } as any)
    const w = m()
    await new Promise(resolve => setTimeout(resolve, 0))
    expect(w.text()).toContain('待办工作台')
    expect(w.text()).toContain('待审核报名')
    expect(w.text()).toContain('待审核退费')
    expect(w.text()).toContain('高风险待跟进')
    expect(w.text()).toContain('张三 报名「钢琴基础」')
    expect(w.text()).toContain('李四（高风险）')
  })
  it('hides todo workbench when todos API returns empty', () => {
    const w = m()
    expect(w.text()).not.toContain('待办工作台')
  })
  it('calls multidimensional statistics APIs', () => {
    m()
    expect(vi.mocked(statisticsApi.teacherWorkload)).toHaveBeenCalled()
    expect(vi.mocked(statisticsApi.studentLoss)).toHaveBeenCalled()
    expect(vi.mocked(statisticsApi.classActivity)).toHaveBeenCalled()
    expect(vi.mocked(statisticsApi.courseProfit)).toHaveBeenCalled()
    expect(vi.mocked(statisticsApi.paymentRate)).toHaveBeenCalled()
  })
})
