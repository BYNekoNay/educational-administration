// API 基础地址
//
// H5 开发：Vite 代理 /api → localhost:8080，BASE_URL 留空
// H5 发布：需配置反向代理（nginx）将 /api 转发到后端
//
// 小程序 / App：框架具备编译能力，但**本次交付与验收不包含这两端**。
// 原因（不是配置遗漏，是平台硬约束）：微信小程序强制 HTTPS、要求已备案域名并加入
// 服务器域名白名单，且禁止 localhost；因此下方不能也不应写死任何开发环境地址——
// 硬编码 http://localhost 会让真机请求必然失败且报错隐晦。
// 若后续要正式发布小程序，请通过 manifest.json 的自定义字段或构建期环境变量注入
// 已备案的 HTTPS 地址，替换下面的 __MP_BASE_URL__ 占位。
// #ifdef MP-WEIXIN
const BASE_URL = '__MP_BASE_URL__'
// #endif
// #ifdef APP-PLUS
const BASE_URL = '__MP_BASE_URL__'
// #endif
// #ifdef H5
const BASE_URL = ''
// #endif

import { getErrorMessage } from './error'

// 防止并发 401 时重复跳转登录页（多个请求同时失败会各触发一次导航）
let isRedirectingToLogin = false

/**
 * 统一清除本地会话缓存：token、用户信息、已绑定学员列表与当前选中学员。
 * 登出 / 401 / 改密退出 / 登录与注册写入新凭据前都必须调用——
 * 只清 token 会把上一个账号的 students/currentStudentId 留给下一个账号，
 * 出现「切号后看到上一个孩子的课表/课时」的串数据问题。
 */
export function clearSession() {
  for (const key of ['token', 'userInfo', 'students', 'currentStudentId']) {
    try {
      uni.removeStorageSync(key)
    } catch {
      // 单个 key 清除失败不影响其余清理
    }
  }
}

function handleUnauthorized() {
  clearSession()
  if (isRedirectingToLogin) return
  isRedirectingToLogin = true
  uni.showToast({ title: '登录已过期，请重新登录', icon: 'none' })
  // reLaunch 清空导航栈，避免用户返回到已失效的页面
  uni.reLaunch({
    url: '/pages/login/login',
    complete: () => { isRedirectingToLogin = false },
  })
}

/**
 * 统一封装 uni.request。
 * 自动注入 Authorization token，使用 Vite 代理转发到后端。
 */
export function api(options) {
  const token = uni.getStorageSync('token') || ''
  return uni.request({
    ...options,
    url: BASE_URL + options.url,
    header: {
      Authorization: token ? `Bearer ${token}` : '',
      ...options.header,
    },
  }).then(res => {
    // 注意：uni.request 以 Promise 调用时，HTTP 4xx/5xx 仍会 resolve（仅网络层故障才 reject），
    // 因此 401 必须在这里按 statusCode / 业务码判断，不能放到 .catch。
    const data = res.data || {}
    if (res.statusCode === 401 || data.code === 401) {
      // 仅当 401 对应本次请求使用的 token 时才清理会话，
      // 避免旧请求迟到的 401 清掉用户重新登录后的新会话
      if ((uni.getStorageSync('token') || '') === token) {
        handleUnauthorized()
      }
      const err = new Error(data.message || '登录已过期')
      err._handled = true
      return Promise.reject(err)
    }
    // 强制改密：后端在"密码非本人设置"时对所有非白名单接口返回 403 + NEED_CHANGE_PASSWORD。
    // 这里直接把人送到改密页——否则教师端会表现为"所有功能都打不开"，且没有任何提示。
    if ((res.statusCode === 403 || data.code === 403) && data.message === 'NEED_CHANGE_PASSWORD') {
      const pages = typeof getCurrentPages === 'function' ? getCurrentPages() : []
      const current = pages.length ? (pages[pages.length - 1].route || '') : ''
      if (!current.includes('change-password')) {
        uni.reLaunch({ url: '/pages/auth/change-password' })
      }
      const err = new Error('请先修改密码')
      err._handled = true
      return Promise.reject(err)
    }
    if (res.statusCode >= 400) {
      // 网关/代理返回的非 JSON 错误（如 502/504 HTML 页面）：按状态码映射提示
      const msg = (typeof data === 'object' && data.message) || getErrorMessage({ statusCode: res.statusCode }, '请求失败')
      uni.showToast({ title: msg, icon: 'none' })
      const err = new Error(msg)
      err._handled = true
      return Promise.reject(err)
    }
    if (data.code !== 0) {
      const msg = data.message || '请求失败'
      uni.showToast({ title: msg, icon: 'none' })
      const err = new Error(msg)
      err._handled = true // 标记已处理，避免 .catch 再次弹窗
      return Promise.reject(err)
    }
    return data
  }).catch(err => {
    // 已在 .then 处理过的业务/401 错误不再重复提示
    if (err && err._handled) {
      return Promise.reject(err)
    }
    // 网络层错误（超时、DNS 失败等）：显示具体信息
    const msg = getErrorMessage(err, '请求失败')
    uni.showToast({ title: msg, icon: 'none' })
    if (err && typeof err === 'object') err._handled = true
    return Promise.reject(err)
  })
}

export function uploadFile(filePath) {
  const token = uni.getStorageSync('token') || ''
  return new Promise((resolve, reject) => {
    uni.uploadFile({
      url: BASE_URL + '/api/files/upload',
      filePath,
      name: 'file',
      header: { Authorization: token ? `Bearer ${token}` : '' },
      success(res) {
        if (res.statusCode === 401) {
          // 仅当 401 对应本次上传使用的 token 时才清理会话，避免旧请求迟到误踢新登录会话
          if ((uni.getStorageSync('token') || '') === token) {
            handleUnauthorized()
          }
          const err = new Error('登录已过期')
          err._handled = true
          reject(err)
          return
        }
        if (res.statusCode < 200 || res.statusCode >= 300) {
          let serverMsg = ''
          try {
            const body = typeof res.data === 'string' ? JSON.parse(res.data) : res.data
            serverMsg = body && body.message ? String(body.message) : ''
          } catch {
            // 非 JSON 错误体按状态码兜底
          }
          const msg = serverMsg || getErrorMessage({ statusCode: res.statusCode }, '上传失败')
          // 与业务错误一致：统一在此提示并标记已处理，调用页 catch 不再重复弹窗
          uni.showToast({ title: msg, icon: 'none' })
          const err = new Error(msg)
          err._handled = true
          reject(err)
          return
        }
        try {
          const data = typeof res.data === 'string' ? JSON.parse(res.data) : res.data
          if (data.code !== 0) {
            const msg = data.message || '上传失败'
            // 统一在此提示并标记已处理，调用页 catch 不再重复弹窗
            uni.showToast({ title: msg, icon: 'none' })
            const err = new Error(msg)
            err._handled = true
            throw err
          }
          resolve(data.data.url)
        } catch (error) {
          if (error && error._handled) {
            reject(error)
            return
          }
          const msg = getErrorMessage(error, '上传失败')
          uni.showToast({ title: msg, icon: 'none' })
          const err = error instanceof Error ? error : new Error(msg)
          err._handled = true
          reject(err)
        }
      },
      fail(error) {
        const msg = getErrorMessage(error, '上传失败')
        uni.showToast({ title: msg, icon: 'none' })
        const err = error instanceof Error ? error : new Error(msg)
        err._handled = true
        reject(err)
      },
    })
  })
}

export function downloadProtectedFile(url) {
  if (!url) return Promise.resolve('')
  const token = uni.getStorageSync('token') || ''
  const protectedUrl = url.startsWith('/files/') ? `/api${url}` : url
  // 外部绝对 URL 不带 Authorization，避免把当前登录凭据泄露给第三方域名
  const isAbsolute = /^https?:\/\//i.test(url)
  let sameOrigin = false
  if (isAbsolute && typeof window !== 'undefined' && window.location) {
    try {
      sameOrigin = new URL(url).origin === window.location.origin
    } catch {
      sameOrigin = false
    }
  }
  const includeAuth = !isAbsolute || sameOrigin
  return new Promise((resolve, reject) => {
    uni.downloadFile({
      // 外部绝对 URL 原样使用，拼接 BASE_URL 会把第三方地址变成非法路径
      url: isAbsolute ? protectedUrl : BASE_URL + protectedUrl,
      header: includeAuth && token ? { Authorization: `Bearer ${token}` } : {},
      success(result) {
        const headers = result.header || {}
        const contentType = String(headers['content-type'] || headers['Content-Type'] || '')
        // 后端业务异常现在返回 4xx/5xx + JSON（GlobalExceptionHandler 同步 HTTP 状态码），
        // 若把错误响应当成文件路径 resolve，会把错误内容塞给 <image> 导致静默裂图。
        if (result.statusCode === 200 && contentType.includes('application/json')) {
          uni.showToast({ title: '附件无权访问', icon: 'none' })
          const err = new Error('附件无权访问')
          err._handled = true
          reject(err)
          return
        }
        if (result.statusCode === 200) {
          resolve(result.tempFilePath)
        } else if (result.statusCode === 401) {
          if (includeAuth && (uni.getStorageSync('token') || '') === token) {
            handleUnauthorized()
          }
          const err = new Error('登录已过期')
          err._handled = true
          reject(err)
        } else if (result.statusCode === 403) {
          uni.showToast({ title: '无权访问该附件', icon: 'none' })
          const err = new Error('无权访问该附件')
          err._handled = true
          reject(err)
        } else {
          reject(new Error('附件下载失败'))
        }
      },
      fail: reject,
    })
  })
}

export function getMyStudents() {
  try {
    return uni.getStorageSync('students') || []
  } catch {
    return []
  }
}

/**
 * 重新拉取家长绑定的学员列表并写入缓存。
 * 若 currentStudentId 已不在新列表中则清除，交由 getCurrentStudentId() 重新取第一个，
 * 避免「绑定了新孩子，但各页面仍按旧 id（已解绑/不存在）取数」。
 * @returns {Promise<Array>} 最新的学员列表
 */
export async function refreshMyStudents() {
  const res = await api({ url: '/api/parent/students' })
  const list = res.data || []
  uni.setStorageSync('students', list)
  const saved = uni.getStorageSync('currentStudentId')
  // 存储里可能是字符串、接口给的是数字，统一按字符串比较避免误判「已不在列表中」
  if (!saved || !list.some(s => String(s.id || s.studentId) === String(saved))) {
    uni.removeStorageSync('currentStudentId')
  }
  return list
}

/**
 * 获取当前选中的学员 ID。
 * 优先读取用户手动切换后持久化的 currentStudentId，
 * 若不存在则回退到学员列表第一个。
 */
export function getCurrentStudentId() {
  const students = getMyStudents()
  if (students.length === 0) return null
  const saved = uni.getStorageSync('currentStudentId')
  if (saved && students.some(s => String(s.id || s.studentId) === String(saved))) {
    return saved
  }
  const first = students[0].id || students[0].studentId
  uni.setStorageSync('currentStudentId', first)
  return first
}

/**
 * 设置当前选中学员并持久化。
 * @param {number|string} id - 学员 ID
 * @returns {number|string} 设置后的 ID
 */
export function setCurrentStudentId(id) {
  uni.setStorageSync('currentStudentId', id)
  return id
}

/**
 * @deprecated 使用 getCurrentStudentId() 代替
 */
export function getDefaultStudentId() {
  return getCurrentStudentId()
}
