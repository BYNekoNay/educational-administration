import { formatBadge, shouldShowBadge } from './unread-count'

// tabBar 页面路由（与 pages.json 中 tabBar.list 保持一致）
const TAB_BAR_ROUTES = [
  'pages/home/index',
  'pages/schedule/index',
  'pages/messages/index',
]

/**
 * 安全同步消息 tabBar 角标（index=2）。
 * - 仅当页面栈顶是 tabBar 页时才调用，避免在非 tabBar 页/跳转竞态下触发未捕获 Promise 拒绝；
 * - 所有 API 均传 fail 回调兜底，页面切换瞬间失败也不向上抛错。
 */
export function syncTabBarBadge(count, index = 2) {
  const pages = typeof getCurrentPages === 'function' ? getCurrentPages() : []
  if (!pages.length) return
  const route = String(pages[pages.length - 1].route || '').replace(/^\//, '')
  if (!TAB_BAR_ROUTES.includes(route)) return
  if (shouldShowBadge(count)) {
    uni.setTabBarBadge({
      index,
      text: formatBadge(count),
      fail: () => {},
    })
  } else {
    uni.removeTabBarBadge({
      index,
      fail: () => {},
    })
  }
}

export default { syncTabBarBadge }