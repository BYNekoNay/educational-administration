/**
 * 本地时区日期工具。
 *
 * 为什么需要它：`new Date().toISOString()` 返回的是 **UTC** 时间，而后端
 * `salaryMonth`（'yyyy-MM'）与 `LocalDate` 字段都按**服务端本地时区**序列化。
 * 在 UTC+8 下，每月 1 日 00:00–08:00 之间 `toISOString().slice(0, 7)` 会得到
 * 「上个月」，一键结算就会算错月份；取日期时同理会得到「前一天」。
 *
 * 因此凡是要与后端 LocalDate / 'yyyy-MM' 做比较或回填的地方，
 * 一律用这里的本地时区取值，不要直接用 toISOString()。
 */

function pad2(n: number): string {
  return String(n).padStart(2, '0')
}

/**
 * 当前**本地时区**日期，格式 'yyyy-MM-dd'
 * @param d 便于测试注入固定时间
 */
export function todayLocalDate(d: Date = new Date()): string {
  return `${d.getFullYear()}-${pad2(d.getMonth() + 1)}-${pad2(d.getDate())}`
}

/**
 * 当前**本地时区**年月，格式 'yyyy-MM'（对齐后端 salaryMonth 入参格式）
 * @param d 便于测试注入固定时间
 */
export function currentYearMonth(d: Date = new Date()): string {
  return `${d.getFullYear()}-${pad2(d.getMonth() + 1)}`
}

/**
 * 解析后端/Element Plus 的 datetime 字符串（如 `2026-12-20T18:00:00`）为本地时间毫秒。
 * 先替换 T 为空格再替换连字符，避免 `2026/12/20T18:00:00` 在 Chromium/WebKit 中解析为 NaN。
 */
export function parseDateTimeValue(value: string): number {
  return new Date(String(value).replace('T', ' ').replace(/-/g, '/')).getTime()
}

/**
 * 课次时间统一显示为 'HH:mm'（去掉后端 LocalTime 序列化的秒），与移动端口径一致。
 * 兼容 '09:00:00' / '09:00' / '09:00:00.000' / '2026-12-20T09:00:00'。
 * @param value 原始时间串
 * @returns 命中时返回 'HH:mm'；无值返回空串；无法识别时原样返回
 */
export function hhmm(value?: string | null): string {
  if (value === null || value === undefined) return ''
  const s = String(value).trim()
  if (!s) return ''
  const m = s.match(/(\d{1,2}:\d{2})/)
  return m ? m[1] : s
}
