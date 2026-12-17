/** CSV 列定义：label 为表头，value 取值函数 */
export interface CsvColumn<T> {
  label: string
  value: (row: T) => string | number | null | undefined
}

function escapeCell(value: unknown): string {
  let text = value == null ? '' : String(value)
  // 防 CSV 公式注入：Excel 会执行以 = + - @ 制表符/回车开头的单元格
  if (/^[=+\-@\t\r]/.test(text)) text = `'${text}`
  return /[",\n\r]/.test(text) ? `"${text.replace(/"/g, '""')}"` : text
}

/**
 * 前端生成并下载 CSV（用于「批量导出选中」）。
 * 带 UTF-8 BOM，保证 Excel 打开中文不乱码。
 */
export function exportCsv<T>(filename: string, rows: T[], columns: CsvColumn<T>[]) {
  const header = columns.map((col) => escapeCell(col.label)).join(',')
  const lines = rows.map((row) => columns.map((col) => escapeCell(col.value(row))).join(','))
  const content = '\uFEFF' + [header, ...lines].join('\r\n')
  const blob = new Blob([content], { type: 'text/csv;charset=utf-8;' })
  const url = URL.createObjectURL(blob)
  const link = document.createElement('a')
  link.href = url
  link.download = filename
  document.body.appendChild(link)
  link.click()
  document.body.removeChild(link)
  setTimeout(() => URL.revokeObjectURL(url), 1000)
}
