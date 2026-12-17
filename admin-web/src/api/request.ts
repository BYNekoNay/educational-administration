import axios, { type AxiosRequestConfig } from 'axios'
import { useAuthStore } from '@/stores/auth'
import { ElMessage } from 'element-plus'
import { getErrorMessage } from '@/utils/error'
import type { ApiResponse } from '@/types'

const instance = axios.create({
  baseURL: import.meta.env.VITE_API_BASE_URL || '/api',
  timeout: 10000
})

/** 只读角色允许的写方法白名单：自身账号动作，不修改业务数据 */
const READONLY_WRITE_WHITELIST = [
  /^\/auth\/logout$/,
  /^\/auth\/password$/,
  /^\/auth\/stream-ticket$/,
  /^\/auth\/download-ticket$/,
  /^\/notifications\/read-all$/,
  /^\/notifications\/\d+\/read$/
]

/**
 * 401 跳转单飞锁：页面并发多个请求同时 401 时，只允许第一个执行 logout + 整页跳转，
 * 否则多个请求同时改 location.href / 重复清登录态，会出现重复提示与跳转竞态。
 */
let isRedirectingToLogin = false

function redirectToLogin() {
  if (isRedirectingToLogin) return
  isRedirectingToLogin = true
  const authStore = useAuthStore()
  authStore.logout()
  window.location.href = '/login'
}

/** 单飞登出：401 等场景统一清登录态、关闭 SSE、跳登录页，供拦截器与导出按钮复用 */
export function handleUnauthorized() {
  redirectToLogin()
}

instance.interceptors.request.use((config) => {
  const authStore = useAuthStore()
  if (authStore.token) {
    config.headers.Authorization = `Bearer ${authStore.token}`
  }
  // 只读角色：前端先行拦截写请求（后端同样会 403），避免任何漏配按钮产生'看起来成功'的错觉
  const method = (config.method || 'get').toLowerCase()
  if (authStore.isReadOnly && method !== 'get') {
    const url = (config.url || '').split('?')[0]
    if (!READONLY_WRITE_WHITELIST.some((pattern) => pattern.test(url))) {
      ElMessage.warning('当前为只读模式，仅可查看，不能执行写操作')
      return Promise.reject(
        Object.assign(new Error('只读模式：不允许执行写操作'), { handled: true })
      )
    }
  }
  return config
})

instance.interceptors.response.use(
  (response) => {
    const data = response.data
    // 401 未登录 / Token 过期：清除登录态并跳转
    if (data.code === 401) {
      redirectToLogin()
      return Promise.reject(new Error(data.message))
    }
    // 强制改密：拦截器在"密码非本人设置"时对所有非白名单接口返回 403 + NEED_CHANGE_PASSWORD。
    // 必须单独处理——否则会被下面的通用 403 分支当成"权限不足"提示，用户永远不知道该去改密。
    if (data.code === 403 && data.message === 'NEED_CHANGE_PASSWORD') {
      if (!window.location.pathname.includes('/change-password')) {
        window.location.href = '/change-password'
      }
      return Promise.reject(new Error('请先修改密码'))
    }
    // 403 权限不足：提示后不跳转（用户可能在看板等公开页面）
    // 打 handled 标记：页面侧 catch 里再调 showError 时不重复弹（原先一次 403 弹两条）
    if (data.code === 403) {
      ElMessage.error(data.message || '权限不足')
      return Promise.reject(Object.assign(new Error(data.message || '权限不足'), { handled: true }))
    }
    if (data.code !== 0) {
      return Promise.reject(new Error(data.message || '请求失败'))
    }
    return data
  },
  (error) => {
    // 后端业务错误现在会同时返回对应 HTTP 状态码（4xx/5xx），响应体仍为 { code, message }。
    // 这里统一按 body.code 优先判断，保持与 HTTP 200 时代的登录过期/改密/权限提示行为一致。
    const responseData = error.response?.data
    const bodyCode = responseData?.code
    const httpStatus = error.response?.status

    if (httpStatus === 401 || bodyCode === 401) {
      redirectToLogin()
      return Promise.reject(error)
    }
    if ((httpStatus === 403 || bodyCode === 403) && responseData?.message === 'NEED_CHANGE_PASSWORD') {
      if (!window.location.pathname.includes('/change-password')) {
        window.location.href = '/change-password'
      }
      return Promise.reject(Object.assign(new Error('请先修改密码'), { handled: true }))
    }
    if (httpStatus === 403 || bodyCode === 403) {
      const message = responseData?.message || '权限不足'
      ElMessage.error(message)
      return Promise.reject(Object.assign(new Error(message), { handled: true }))
    }
    const msg = responseData?.message || getErrorMessage(error)
    if (msg) {
      ElMessage.error(msg)
      // 标记已提示，避免页面 catch → showError 二次弹
      error.handled = true
    }
    return Promise.reject(error)
  }
)

/**
 * 类型化客户端：响应拦截器已把后端统一响应体 { code, message, data } 解包为返回值，
 * 这里用接口约束返回类型（T 为业务数据类型），API 层方法即可获得完整类型提示。
 */
interface ApiClient {
  get<T = unknown>(url: string, config?: AxiosRequestConfig): Promise<ApiResponse<T>>
  post<T = unknown>(url: string, data?: unknown, config?: AxiosRequestConfig): Promise<ApiResponse<T>>
  put<T = unknown>(url: string, data?: unknown, config?: AxiosRequestConfig): Promise<ApiResponse<T>>
  delete<T = unknown>(url: string, config?: AxiosRequestConfig): Promise<ApiResponse<T>>
}

const request = instance as unknown as ApiClient

export default request