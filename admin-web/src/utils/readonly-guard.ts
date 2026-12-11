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

/** 只读按钮文案：命中则放行（先于写操作判断） */
const READ_ONLY_LABEL = /查询|搜索|刷新|重置|导出|下载|查看|详情|预览|打印|复制|返回|取消|关闭|展开|收起|上一页|下一页|全选|清空|筛选/

/** 写操作按钮文案：命中则置灰并拦截 */
const WRITE_LABEL = /新增|新建|创建|添加|编辑|修改|删除|移除|作废|撤销|撤回|审核|审批|指派|派课|保存|提交|导入|发证|结课|归档|终止|停用|启用|重置密码|排课|调课|续费|发放|确认|绑定|解绑|退班|停课|复课|发布|生成|调整|回复|标记|处理/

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

/** 是否为写操作按钮文案 */
function isWriteAction(text: string): boolean {
  if (!text || !WRITE_LABEL.test(text)) return false
  return !READ_ONLY_LABEL.test(text)
}

function markButtons() {
  const readOnly = isReadOnly()
  document.body.classList.toggle('readonly-mode', readOnly)
  document.querySelectorAll<HTMLElement>(BUTTON_SELECTOR).forEach((el) => {
    const blocked = readOnly && isWriteAction(normalize(el))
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
  if (!el || !isWriteAction(normalize(el))) return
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
