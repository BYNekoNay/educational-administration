import { defineStore } from 'pinia'
import { ref } from 'vue'
import { notificationApi } from '@/api/notification'

export const useNotificationStore = defineStore('notification', () => {
  const unreadCount = ref(0)
  let eventSource: EventSource | null = null
  let reconnectTimer: ReturnType<typeof setTimeout> | null = null
  let stableTimer: ReturnType<typeof setTimeout> | null = null
  // 连续失败次数：仅在连接持续存活 30s 后归零；disconnect() 不清零，
  // 否则 onerror → disconnect → connect 链路会把退避计数反复重置为 1；
  // onopen 立即归零则会在多标签互踢（1-2s 断线）时退化成固定频率无限刷接口
  let retryAttempts = 0
  // 连接代际序号：connect()/disconnect() 均自增。await streamTicket() 期间可能发生
  // 登出/切换账号/新连接发起，序号变化说明本次连接已过期，不能再挂 EventSource 或继续重连
  let connectSeq = 0

  async function fetchUnreadCount() {
    try {
      const res = await notificationApi.unreadCount()
      unreadCount.value = res.data || 0
    } catch {
      // ignore
    }
  }

  /** 退避重连：2s→4s→…→封顶 5min，实际延迟取 [base/2, base] 的随机值，错开多标签重连峰值 */
  function scheduleReconnect() {
    retryAttempts++
    const base = Math.min(1000 * Math.pow(2, retryAttempts), 5 * 60 * 1000)
    const delay = base / 2 + Math.random() * (base / 2)
    reconnectTimer = setTimeout(connect, delay)
  }

  async function connect() {
    disconnect()
    const seq = ++connectSeq
    // 未登录（无 token）时不建立 SSE：避免登出/token 失效后仍周期性发起无效连接
    if (!localStorage.getItem('token')) return
    // 先用正常 Bearer 鉴权换一次性票据（60s、单次使用），避免把 JWT 拼进 URL
    let ticket = ''
    try {
      const res = await notificationApi.streamTicket()
      // await 期间已登出/切换账号/重连：丢弃本次结果，不建连也不重连
      if (seq !== connectSeq) return
      ticket = res.data?.ticket || ''
    } catch {
      if (seq !== connectSeq) return
      // token 已被清除时不再退避重连，避免登出后无限空转
      if (!localStorage.getItem('token')) return
      scheduleReconnect()
      return
    }
    if (seq !== connectSeq) return
    if (!localStorage.getItem('token')) return
    if (!ticket) { scheduleReconnect(); return }
    const url = notificationApi.streamUrl(ticket)
    const es = new EventSource(url)
    eventSource = es

    es.onopen = () => {
      // 连接稳定存活 30s 后才重置退避计数，并重新对齐未读数
      fetchUnreadCount()
      if (stableTimer) clearTimeout(stableTimer)
      stableTimer = setTimeout(() => {
        if (seq === connectSeq && eventSource === es) {
          retryAttempts = 0
        }
        stableTimer = null
      }, 30000)
    }

    es.addEventListener('notification', (e) => {
      try {
        const data = JSON.parse(e.data)
        unreadCount.value++
        // Toast 通知
        if (window.Notification && Notification.permission === 'granted') {
          new Notification(data.title, { body: data.content })
        }
      } catch {
        // parse error, ignore
      }
    })

    es.onerror = () => {
      // 已被新连接/登出取代的旧 EventSource 报错不再触发重连
      if (seq !== connectSeq) return
      disconnect()
      // 后端每个用户仅保留一个 SseEmitter（新订阅会踢掉旧连接），多标签页固定间隔
      // 重连会互相踢成死循环；改为指数退避 + 随机抖动 + 上限
      scheduleReconnect()
    }
  }

  function disconnect() {
    connectSeq++
    if (reconnectTimer) {
      clearTimeout(reconnectTimer)
      reconnectTimer = null
    }
    if (stableTimer) {
      clearTimeout(stableTimer)
      stableTimer = null
    }
    if (eventSource) {
      eventSource.close()
      eventSource = null
    }
  }

  // 请求浏览器通知权限
  function requestPermission() {
    if (window.Notification && Notification.permission === 'default') {
      // 浮空 Promise 必须兜底：部分环境会以 TypeError 拒绝，
      // 未捕获会经全局 error-guard 弹出英文"系统异常"提示
      const p = Notification.requestPermission() as unknown as Promise<string> | undefined
      if (p && typeof p.catch === 'function') p.catch(() => {})
    }
  }

  // 登出/切换账号时清零未读数，避免短暂显示上一用户的角标
  function reset() {
    unreadCount.value = 0
  }

  return { unreadCount, fetchUnreadCount, connect, disconnect, requestPermission, reset }
})
