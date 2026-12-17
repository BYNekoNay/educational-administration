/**
 * Blob 响应错误解析：axios 在 responseType='blob' 时，4xx/5xx 的 response.data 是 Blob，
 * 直接 showError 只会得到「Request failed with status code 400」，后端 Result.message 会丢失。
 */

/** 从 Blob/对象/字符串里提取后端 JSON 的 message（解析失败返回 null） */
export async function parseBlobMessage(data: any): Promise<string | null> {
  if (!data) return null
  if (typeof data === 'string') {
    try {
      const parsed = JSON.parse(data)
      return parsed && typeof parsed.message === 'string' && parsed.message ? parsed.message : null
    } catch {
      return null
    }
  }
  if (typeof data.text === 'function') {
    try {
      const text = await data.text()
      const parsed = JSON.parse(text)
      return parsed && typeof parsed.message === 'string' && parsed.message ? parsed.message : null
    } catch {
      return null
    }
  }
  if (typeof data === 'object' && typeof data.message === 'string' && data.message) {
    return data.message
  }
  return null
}

/** 从 axios 异常中解析后端可读消息，兜底返回 fallback */
export async function extractBlobErrorMessage(error: any, fallback = '操作失败'): Promise<string> {
  const parsed = await parseBlobMessage(error?.response?.data)
  if (parsed) return parsed
  if (error?.response?.status === 401) return '登录已过期，请重新登录'
  return fallback
}