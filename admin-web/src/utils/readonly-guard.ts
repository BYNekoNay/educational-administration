import { ElMessage } from 'element-plus'

/**
 * 全站只读（普通管理员 ADMIN）按钮守卫。
 *
 * 后端已统一拒绝所有非 GET 请求；这里做前端体验层兜底：
 * 1) 把「新增/编辑/删除/审核/作废…」等写操作按钮识别出来并置灰；
 * 2) 捕获阶段拦截点击，给出「只读模式」提示，避免请求发出后才报错；
 * 3) 查询/搜索/重置/导出/详情等只读按钮不受影响。
 *
 * 以 DOM 方式统一处理，避免在几十个页面里逐个加权限判断。
 */

/** 只读按钮文案：命中则放行（复合写词先于本规则判断） */
const READ_ONLY_LABEL = /查询|搜索|刷新|重置|导出|下载|查看|详情|预览|打印|复制|返回|取消|关闭|展开|收起|上一页|下一页|全选|清空|筛选/

/** 含只读词但实际为写操作的复合文案：优先按写操作拦截（如「重置密码」不能被「重置」短路放行） */
const WRITE_PRIORITY_LABEL = /重置密码/

/**
 * 写操作按钮文案：命中则置灰并拦截。
 *
 * 维护口径：新增写按钮文案时必须同步补到这里（否则只读账号能点开弹窗，
 * 只能靠后端 403 兜底）。凡是「打开即写」的入口（下架、改密、换师、显示/隐藏…）
 * 都要算写操作；纯导航、纯查看、自身账号动作（全部已读/退出登录）保持放行。
 */
const WRITE_LABEL = /新增|新建|创建|添加|编辑|修改|删除|移除|作废|撤销|撤回|审核|审批|指派|派课|保存|提交|导入|发证|颁发证书|更新证书|结课|归档|终止|停用|启用|禁用|重置密码|排课|调课|续费|发放|确认|绑定|解绑|退班|停课|复课|发布|下架|上架|生成|调整|回复|标记|处理|通过|驳回|拒绝|离职|跟进|转正|签到|核算薪资|强制核算|发起退费|分配权限|安排补课|布置作业|一键结算|一键站内通知|核销|催缴|充值|扣减|转班|代课|交接|改密|解锁|加入学员|爽约|继续补派|换师|显示|隐藏|录成绩|完成/

const BUTTON_SELECTOR = 'button, .el-button, .el-link, .el-dropdown-menu__item'
const BLOCKED_CLASS = 'is-readonly-blocked'
const BLOCKED_TITLE = '只读模式：不可执行写操作'
const STYLE_ID = 'readonly-guard-style'

let isReadOnly: () => boolean = () => false
let observer: MutationObserver | null = null
let frame = 0
let installed = false

function normalize(el: Element): string {
  return (el.textContent || '').replace(/\s+/g, '')
}

/** 是否为写操作按钮文案（导出供单测锁定文案口径） */
export function isWriteAction(text: string): boolean {
  if (!text) return false
  if (WRITE_PRIORITY_LABEL.test(text)) return true
  if (!WRITE_LABEL.test(text)) return false
  return !READ_ONLY_LABEL.test(text)
}

/** 强制改密页与显式声明 data-readonly-allow 的按钮放行（否则只读账号无法改密） */
function isAllowed(el: Element): boolean {
  const path = typeof window !== 'undefined' ? window.location.pathname : ''
  if (path.includes('/change-password')) return true
  return el.hasAttribute('data-readonly-allow') || !!el.closest('[data-readonly-allow]')
}

function markButtons() {
  const readOnly = isReadOnly()
  document.body.classList.toggle('readonly-mode', readOnly)
  document.querySelectorAll<HTMLElement>(BUTTON_SELECTOR).forEach((el) => {
    const blocked = readOnly && !isAllowed(el) && isWriteAction(normalize(el))
    el.classList.toggle(BLOCKED_CLASS, blocked)
    if (blocked) {
      el.setAttribute('title', BLOCKED_TITLE)
    } else if (el.getAttribute('title') === BLOCKED_TITLE) {
      el.removeAttribute('title')
    }
  })
}

function scheduleMark() {
  if (frame) return
  frame = window.requestAnimationFrame(() => {
    frame = 0
    markButtons()
  })
}

function onClickCapture(event: MouseEvent) {
  if (!isReadOnly()) return
  const target = event.target as HTMLElement | null
  const el = target?.closest?.(BUTTON_SELECTOR) as HTMLElement | null
  if (!el || isAllowed(el) || !isWriteAction(normalize(el))) return
  event.preventDefault()
  event.stopPropagation()
  ElMessage.warning('只读模式：当前账号仅可查看，不能执行写操作')
}

function ensureStyle() {
  if (document.getElementById(STYLE_ID)) return
  const style = document.createElement('style')
  style.id = STYLE_ID
  style.textContent = `
    .el-button.${BLOCKED_CLASS}, .el-link.${BLOCKED_CLASS}, .el-dropdown-menu__item.${BLOCKED_CLASS} {
      opacity: .45 !important;
      filter: grayscale(1);
      cursor: not-allowed !important;
    }
    .readonly-mode .el-switch { pointer-events: none; opacity: .55; }
  `
  document.head.appendChild(style)
}

/** 布局挂载时安装：isReadOnly 传入响应式取值函数 */
export function installReadonlyGuard(getter: () => boolean) {
  if (installed) return
  isReadOnly = getter
  installed = true
  ensureStyle()
  document.addEventListener('click', onClickCapture, true)
  observer = new MutationObserver(scheduleMark)
  observer.observe(document.body, { childList: true, subtree: true })
  markButtons()
}

/** 布局卸载时移除（登出/切换账号避免残留状态） */
export function uninstallReadonlyGuard() {
  if (!installed) return
  installed = false
  document.removeEventListener('click', onClickCapture, true)
  observer?.disconnect()
  observer = null
  if (frame) {
    window.cancelAnimationFrame(frame)
    frame = 0
  }
  document.body.classList.remove('readonly-mode')
  document.querySelectorAll<HTMLElement>(`.${BLOCKED_CLASS}`).forEach((el) => {
    el.classList.remove(BLOCKED_CLASS)
    if (el.getAttribute('title') === BLOCKED_TITLE) el.removeAttribute('title')
  })
}
