import { afterEach, describe, expect, it } from 'vitest'
import { installReadonlyGuard, isWriteAction, uninstallReadonlyGuard } from '@/utils/readonly-guard'

/**
 * 只读守卫文案口径回归：
 * 线上实测发现「下架 / 改密 / 换师 / 显示隐藏 / 完成补课」等写入口未被前端守卫识别，
 * 只读管理员能点开弹窗（只能靠后端 403 兜底）。这里锁定文案口径，防止再次回退。
 */
describe('readonly guard label coverage', () => {
  const writeLabels = [
    // V60 既有写词
    '新增', '编辑', '删除', '作废', '审核', '保存', '提交', '导入', '发证', '归档', '停用', '启用',
    '重置密码', '排课', '调课', '确认', '发布', '生成', '标记', '处理', '通过', '驳回', '拒绝',
    '分配权限', '安排补课', '布置作业', '一键结算本月', '核销', '催缴', '充值', '扣减', '转班', '代课',
    // 本轮补齐的写入口
    '下架', '批量下架', '上架', '改密', '解锁', '加入学员', '爽约', '继续补派', '换师',
    '批量显示', '批量隐藏', '显示', '隐藏', '颁发证书', '更新证书', '批量录成绩',
    '一键站内通知家长（3）', '强制核算', '完成', '完成补课'
  ]

  const readLabels = [
    '查询', '搜索', '刷新', '重置', '导出', '下载', '查看', '详情', '预览', '打印', '复制',
    '返回', '取消', '关闭', '展开', '收起', '上一页', '下一页', '全选', '清空', '筛选',
    // 有意放行的查看/导航/自身账号动作
    '提交明细', '归档PDF', '全部已读', '联系家长', '评分回测', '收据', '合同', '证书',
    '预览当前证书文件', '去补录', '历史', '今天', '未来一周', '未来一个月', '异动记录',
    '更多▾', '选择文件', '退出登录', '知道了', '确定', '分享课表'
  ]

  it('识别全部写操作文案', () => {
    for (const label of writeLabels) {
      expect(isWriteAction(label), `应判定为写操作：${label}`).toBe(true)
    }
  })

  it('不误伤只读/导航/自身账号文案', () => {
    for (const label of readLabels) {
      // 提交明细 / 归档PDF 命中写词但由 data-readonly-allow 放行，这里单独断言
      if (label === '提交明细' || label === '归档PDF') continue
      expect(isWriteAction(label), `不应判定为写操作：${label}`).toBe(false)
    }
  })

  it('复合文案优先按写操作处理', () => {
    expect(isWriteAction('重置密码')).toBe(true)
    expect(isWriteAction('确认收款并完成报名')).toBe(true)
    expect(isWriteAction('撤销完成')).toBe(true)
  })

  it('空文案不拦截', () => {
    expect(isWriteAction('')).toBe(false)
  })
})

describe('readonly guard DOM behaviour', () => {
  afterEach(() => {
    uninstallReadonlyGuard()
    document.body.innerHTML = ''
  })

  it('只读模式下置灰写按钮并放行 data-readonly-allow 按钮', () => {
    document.body.innerHTML = `
      <button id="w1">下架</button>
      <button id="w2">改密</button>
      <button id="r1">查询</button>
      <button id="a1" data-readonly-allow>提交明细</button>
      <button id="a2" data-readonly-allow>归档PDF</button>
    `
    installReadonlyGuard(() => true)

    expect(document.getElementById('w1')!.classList.contains('is-readonly-blocked')).toBe(true)
    expect(document.getElementById('w2')!.classList.contains('is-readonly-blocked')).toBe(true)
    expect(document.getElementById('r1')!.classList.contains('is-readonly-blocked')).toBe(false)
    expect(document.getElementById('a1')!.classList.contains('is-readonly-blocked')).toBe(false)
    expect(document.getElementById('a2')!.classList.contains('is-readonly-blocked')).toBe(false)
  })

  it('捕获阶段拦截写按钮点击，放行只读与 allow 按钮', () => {
    document.body.innerHTML = `
      <button id="w1">下架</button>
      <button id="r1">查询</button>
      <button id="a1" data-readonly-allow>提交明细</button>
    `
    installReadonlyGuard(() => true)

    const blocked = new MouseEvent('click', { bubbles: true, cancelable: true })
    document.getElementById('w1')!.dispatchEvent(blocked)
    expect(blocked.defaultPrevented).toBe(true)

    const allowed = new MouseEvent('click', { bubbles: true, cancelable: true })
    document.getElementById('r1')!.dispatchEvent(allowed)
    expect(allowed.defaultPrevented).toBe(false)

    const allowAttr = new MouseEvent('click', { bubbles: true, cancelable: true })
    document.getElementById('a1')!.dispatchEvent(allowAttr)
    expect(allowAttr.defaultPrevented).toBe(false)
  })

  it('非只读账号不拦截任何按钮', () => {
    document.body.innerHTML = '<button id="w1">下架</button>'
    installReadonlyGuard(() => false)

    expect(document.getElementById('w1')!.classList.contains('is-readonly-blocked')).toBe(false)
    const ev = new MouseEvent('click', { bubbles: true, cancelable: true })
    document.getElementById('w1')!.dispatchEvent(ev)
    expect(ev.defaultPrevented).toBe(false)
  })
})
