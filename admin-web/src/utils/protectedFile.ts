import axios from 'axios'
import { extractBlobErrorMessage, parseBlobMessage } from '@/utils/blobError'

export function normalizeProtectedFileUrl(url: string) {
  return url.startsWith('/files/') ? `/api${url}` : url
}

export async function openProtectedFile(url: string) {
  const popup = window.open('', '_blank')
  try {
    const token = localStorage.getItem('token') || ''
    const response = await axios.get(normalizeProtectedFileUrl(url), {
      responseType: 'blob',
      timeout: 30000,
      headers: token ? { Authorization: `Bearer ${token}` } : {}
    })
    // 后端 GlobalExceptionHandler 把错误（文件不存在/无权限等）包成 HTTP 200 + JSON Result，
    // axios 不会对 200 抛错，需自行识别 JSON 错误体，否则会把错误 JSON 当文件打开
    const blob: Blob = response.data
    if (blob && blob.type && blob.type.includes('application/json')) {
      const parsedMessage = await parseBlobMessage(blob)
      throw new Error(parsedMessage || '文件加载失败')
    }
    const objectUrl = URL.createObjectURL(blob)
    if (popup) popup.location.href = objectUrl
    else window.open(objectUrl, '_blank')
    window.setTimeout(() => URL.revokeObjectURL(objectUrl), 60_000)
  } catch (error) {
    popup?.close()
    // 401（Token 过期/被踢）：走统一登出，避免用户停留在已失效会话里反复报「文件加载失败」
    if ((error as any)?.response?.status === 401) {
      const { handleUnauthorized } = await import('@/api/request')
      handleUnauthorized()
    }
    // HTTP 200 + JSON 错误体已在 try 内转成普通 Error（无 response），保留其真实 message
    if (!(error as any)?.response && (error as any)?.message) {
      throw new Error((error as any).message)
    }
    // HTTP 4xx/5xx 的 response.data 是 Blob（内含 Result JSON），解析出真实 message 再抛
    const message = await extractBlobErrorMessage(error, '文件加载失败')
    throw new Error(message)
  }
}
