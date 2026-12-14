/**
 * 课时数展示格式化。
 *
 * <p>课时是「节数」而不是金额：历史数据可能存在 0.5 课时（旧版迟到扣减口径遗留），
 * 整数不带小数，半课时保留一位，避免出现 ¥2.00 这类把课时误当金额的展示。</p>
 */
export function formatLessons(value?: number | string | null): string {
  const n = Number(value || 0)
  if (!Number.isFinite(n)) return '0'
  return Number.isInteger(n) ? String(n) : n.toFixed(2).replace(/0+$/, '').replace(/\.$/, '')
}
