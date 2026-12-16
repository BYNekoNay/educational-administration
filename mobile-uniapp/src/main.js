import { createSSRApp } from 'vue'
import App from './App.vue'

/** 无需登录即可访问的页面：登录、注册、公开课表分享 */
const PUBLIC_PAGES = ['/pages/login/login', '/pages/register/register', '/pages/public/schedule-share']

/** 从本地缓存读取当前登录角色（userInfo 为登录/注册接口返回的 data） */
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
  return String(url || '').split('?')[0].split('#')[0]
}

/**
 * 页面访问守卫（navigateTo / redirectTo / reLaunch / switchTab 统一拦截）：
 * 1) 未登录访问非公开页面 → 取消本次导航并 reLaunch 到登录页；
 * 2) 家长 / 教师跨端访问另一角色的页面 → 取消导航并提示，避免越权页面进入后满屏 403。
 * 返回 false 表示取消本次导航。
 */
function guardNavigation(url) {
  const path = pathOf(url)
  if (!path) return true
  const token = uni.getStorageSync('token') || ''
  if (!token) {
    if (PUBLIC_PAGES.includes(path)) return true
    uni.reLaunch({ url: '/pages/login/login' })
    return false
  }
  const role = currentRole()
  if (path.startsWith('/pages/parent/') && role !== 'PARENT') {
    uni.showToast({ title: '该页面仅家长账号可访问', icon: 'none' })
    return false
  }
  if (path.startsWith('/pages/teacher/') && role !== 'TEACHER') {
    uni.showToast({ title: '该页面仅教师账号可访问', icon: 'none' })
    return false
  }
  return true
}

const NAV_METHODS = ['navigateTo', 'redirectTo', 'reLaunch', 'switchTab']

export function createApp() {
  const app = createSSRApp(App)
  // 全局路由守卫：拦截所有页面跳转入口（包括代码里直接调 uni.navigateTo 的路径）
  for (const method of NAV_METHODS) {
    uni.addInterceptor(method, {
      invoke(args) {
        return guardNavigation(args && args.url)
      },
    })
  }
  return { app }
}