import { createSSRApp } from 'vue'
import App from './App.vue'
import { installNavigationGuard } from './utils/navigation-guard'

export function createApp() {
  const app = createSSRApp(App)
  // 全局路由守卫：拦截所有页面跳转入口（包括代码里直接调 uni.navigateTo 的路径）
  installNavigationGuard()
  return { app }
}