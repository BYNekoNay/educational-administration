/**
 * 移动端全局路由守卫（V53）。
 * 1）navigateTo/redirectTo/reLaunch/switchTab 走 uni.addInterceptor；
 * 2）H5 地址栏直接打开/刷新时拦截器不触发，由 App.vue 在 onLaunch/onShow 调用 enforceInitialRoute 兜底。
 */
const PUBLIC_PAGES = ['/pages/login/login', '/pages/register/register', '/pages/public/schedule-share']
const NAV_METHODS = ['navigateTo', 'redirectTo', 'reLaunch', 'switchTab']

function currentRole() {
  try {
    const stored = uni.getStorageSync('userInfo')
    const info = typeof stored === 'string' ? JSON.parse(stored) : stored
    return (info && info.roleCode) || ''
  } catch {
    return ''
  }
}

/** 取 URL 的路径部分（去掉 query / hash） */
function pathOf(url) {
  let path = String(url || '').split('?')[0].split('#')[0]
  if (path && !path.startsWith('/')) path = '/' + path
  return path
}

function roleDeniedReason(path, role) {
  if (path.startsWith('/pages/parent/') && role !== 'PARENT') return '该页面仅家长账号可访问'
  if (path.startsWith('/pages/teacher/') && role !== 'TEACHER') return '该页面仅教师账号可访问'
  return ''
}

/** 拦截代码导航：返回 false 取消本次导航 */
export function guardNavigation(url) {
  const path = pathOf(url)
  if (!path) return true
  const token = uni.getStorageSync('token') || ''
  if (!token) {
    if (PUBLIC_PAGES.includes(path)) return true
    uni.reLaunch({ url: '/pages/login/login' })
    return false
  }
  const denied = roleDeniedReason(path, currentRole())
  if (denied) {
    uni.showToast({ title: denied, icon: 'none' })
    return false
  }
  return true
}

/** 安装 uni 导航拦截器（main.js 启动时调用一次） */
export function installNavigationGuard() {
  for (const method of NAV_METHODS) {
    uni.addInterceptor(method, {
      invoke(args) {
        return guardNavigation(args && args.url)
      },
    })
  }
}

/**
 * 首屏/H5 直接刷新兜底：拦截器只拦代码跳转，地址栏直开越权页面不会经过 invoke。
 * 路由不合法时主动 reLaunch 到登录页或首页，避免页面挂载后满屏 403。
 */
export function enforceInitialRoute(routePath) {
  let path = pathOf(routePath)
  if (!path) {
    try {
      const pages = typeof getCurrentPages === 'function' ? getCurrentPages() : []
      const current = pages && pages.length ? pages[pages.length - 1] : null
      path = current && current.route ? pathOf(current.route) : ''
    } catch {
      path = ''
    }
  }
  if (!path) return
  const token = uni.getStorageSync('token') || ''
  if (!token) {
    if (!PUBLIC_PAGES.includes(path)) {
      uni.reLaunch({ url: '/pages/login/login' })
    }
    return
  }
  const denied = roleDeniedReason(path, currentRole())
  if (denied) {
    uni.showToast({ title: denied, icon: 'none' })
    uni.reLaunch({ url: '/pages/home/index' })
  }
}