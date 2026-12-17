/**
 * 本地时区日期工具。
 *
 * 为什么需要它：`new Date().toISOString()` 返回的是 **UTC** 时间，而后端
 * `ScheduleLesson.lessonDate`（LocalDate）与 `salaryMonth`（'yyyy-MM'）都按
 * **服务端本地时区**序列化。在 UTC+8 下，每天 00:00–08:00 之间
 * `toISOString().slice(0, 10)` 会得到「前一天」；每月 1 日 08:00 前
 * `toISOString().slice(0, 7)` 会得到「上个月」。
 *
 * 因此凡是要与后端 LocalDate / 'yyyy-MM' 做字符串比较或回填的地方，
 * 一律用这里的本地时区取值，不要直接用 toISOString()。
 */

function pad2(n) {
  return String(n).padStart(2, '0')
}

/**
 * 当前**本地时区**日期，格式 'yyyy-MM-dd'
 * （对齐后端 LocalDate 序列化结果，可直接与 lessonDate 比较）
 * @param {Date} [d] 便于测试注入固定时间
 * @returns {string}
 */
export function todayLocalDate(d = new Date()) {
  return `${d.getFullYear()}-${pad2(d.getMonth() + 1)}-${pad2(d.getDate())}`
}

/**
 * 当前**本地时区**年月，格式 'yyyy-MM'
 * （对齐后端 salaryMonth 入参格式）
 * @param {Date} [d] 便于测试注入固定时间
 * @returns {string}
 */
export function currentYearMonth(d = new Date()) {
  return `${d.getFullYear()}-${pad2(d.getMonth() + 1)}`
}

/**
 * 安全解析后端日期/时间字符串（iOS Safari 不认 yyyy-MM-ddTHH:mm:ss 或 yyyy-MM-dd）。
 * @param {string|number|Date} value
 * @returns {Date|null}
 */
export function parseDate(value) {
  if (value === null || value === undefined || value === '') return null
  if (typeof value === 'number') return Number.isFinite(value) ? new Date(value) : null
  if (value instanceof Date) return Number.isNaN(value.getTime()) ? null : value
  const normalized = String(value).trim().replace('T', ' ').replace(/-/g, '/')
  const d = new Date(normalized)
  return Number.isNaN(d.getTime()) ? null : d
}

/**
 * 课次时间统一显示为 'HH:mm'（去掉后端 LocalTime 序列化的秒），与 Web 端口径一致。
 * 兼容 '09:00:00' / '09:00' / '09:00:00.000' / '2026-12-20T09:00:00'。
 * @param {string|null|undefined} value
 * @returns {string} 命中时返回 'HH:mm'；无值返回空串；无法识别时原样返回
 */
export function hhmm(value) {
  if (value === null || value === undefined) return ''
  const s = String(value).trim()
  if (!s) return ''
  const m = s.match(/(\d{1,2}:\d{2})/)
  return m ? m[1] : s
}
