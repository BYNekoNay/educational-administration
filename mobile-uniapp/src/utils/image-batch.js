/**
 * 受保护图片批量下载工具。
 *
 * 背景：H5 端 uni.downloadFile 返回 blob: URL，若用 Promise.all 全量并发，
 * 九宫格一次 9 张会同时建立 9 个 XHR 且 blob 长期驻留内存。
 * 这里提供限流下载与 blob URL 释放两个小工具。
 */

/**
 * 以最大并发数 limit 依次执行 fn，保持结果顺序。
 * 单张失败返回空串，不阻断其余图片。
 *
 * @param {Array} items 待处理列表
 * @param {number} limit 最大并发数（>=1）
 * @param {(item: any, index: number) => Promise<any>} fn 处理函数
 * @returns {Promise<Array>} 与 items 等长的结果数组
 */
export async function mapWithLimit(items, limit, fn) {
  const list = Array.isArray(items) ? items : []
  if (list.length === 0) return []
  const concurrency = Math.max(1, Math.min(Number(limit) || 1, list.length))
  const results = new Array(list.length).fill('')
  let cursor = 0

  async function worker() {
    while (cursor < list.length) {
      const index = cursor
      cursor += 1
      try {
        results[index] = await fn(list[index], index)
      } catch (e) {
        results[index] = ''
      }
    }
  }

  await Promise.all(Array.from({ length: concurrency }, () => worker()))
  return results
}

/** 释放本页创建的所有 blob: URL（非 blob 地址自动跳过） */
export function revokeObjectUrls(urls) {
  if (!Array.isArray(urls)) return
  for (const url of urls) {
    if (typeof url === 'string' && url.startsWith('blob:')) {
      try {
        URL.revokeObjectURL(url)
      } catch (e) {
        // 忽略：部分端无 URL.revokeObjectURL
      }
    }
  }
}
