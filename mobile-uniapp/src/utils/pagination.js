import { ref } from 'vue'

/**
 * 移动端分页工具。
 *
 * 后端 PageQuery 的 pageSize 上限为 200，历史页面用 pageSize=20~200 一次性拉取，
 * 数据量超过该值时会静默截断。这里提供两种收敛方式：
 * 1. useInfiniteList：真正需要展示的列表，走 pageNum + onReachBottom 增量加载；
 * 2. fetchAllPages：选择器/区间数据，一次性拉取全部分页再合并，避免截断。
 */

/** 默认每页条数（与 messages 页保持一致） */
export const DEFAULT_PAGE_SIZE = 20

/**
 * 兼容后端列表两种返回：旧版 List 与新版 PageResult({ total, pageNum, pageSize, records })，统一为分页结构。
 * @param {any} data
 * @returns {{records: any[], total: number}}
 */
export function normalizePage(data) {
  if (Array.isArray(data)) return { records: data, total: data.length }
  if (!data || typeof data !== 'object') return { records: [], total: 0 }
  return { records: Array.isArray(data.records) ? data.records : [], total: Number(data.total || 0) }
}

/**
 * 逐页拉取并合并全部数据。
 * @param {(params: {pageNum: number, pageSize: number}) => Promise<{records?: any[], total?: number}>} fetchPage
 * @param {{pageSize?: number, maxPages?: number}} [options]
 * @returns {Promise<any[]>}
 */
export async function fetchAllPages(fetchPage, { pageSize = 200, maxPages = 50 } = {}) {
  const all = []
  for (let pageNum = 1; pageNum <= maxPages; pageNum++) {
    const res = await fetchPage({ pageNum, pageSize })
    const records = res?.records || []
    all.push(...records)
    const total = Number(res?.total || 0)
    if (records.length < pageSize) break
    if (total > 0 && all.length >= total) break
  }
  return all
}

/**
 * 上拉增量加载状态机。
 * @param {(params: {pageNum: number, pageSize: number}) => Promise<{records?: any[], total?: number}>} fetchPage
 * @param {{pageSize?: number, keyOf?: (item: any) => any}} [options]
 */
export function useInfiniteList(fetchPage, { pageSize = DEFAULT_PAGE_SIZE, keyOf = (item) => item?.id } = {}) {
  const list = ref([])
  const pageNum = ref(1)
  const hasMore = ref(true)
  const loading = ref(false)
  let requestSeq = 0

  async function load(reset = false) {
    // 增量加载时防重；reset 允许打断上一次请求（如切换学员/筛选）
    if (!reset && loading.value) return
    if (!reset && !hasMore.value) return
    const targetPage = reset ? 1 : pageNum.value
    const seq = ++requestSeq
    loading.value = true
    try {
      const res = await fetchPage({ pageNum: targetPage, pageSize })
      if (seq !== requestSeq) return
      const records = res?.records || []
      const total = Number(res?.total || 0)
      if (reset) {
        list.value = records
      } else {
        // 分页期间若有新数据插入，按主键去重，避免同一条重复展示
        const existing = new Set(list.value.map(keyOf))
        list.value = list.value.concat(records.filter(item => !existing.has(keyOf(item))))
      }
      pageNum.value = targetPage + 1
      hasMore.value = records.length >= pageSize && (total <= 0 || list.value.length < total)
    } finally {
      if (seq === requestSeq) loading.value = false
    }
  }

  function reset() {
    return load(true)
  }

  function loadMore() {
    return load(false)
  }

  return { list, pageNum, hasMore, loading, reset, loadMore }
}
