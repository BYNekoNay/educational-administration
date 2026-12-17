import { describe, it, expect } from 'vitest'
import { parseDate } from './date'

describe('parseDate', () => {
  it('解析后端 LocalDateTime / LocalDate 字符串（兼容 iOS Safari）', () => {
    const dt = parseDate('2026-12-20T18:00:00')
    expect(dt).not.toBeNull()
    expect(dt.getFullYear()).toBe(2026)
    expect(dt.getMonth()).toBe(11)
    expect(dt.getDate()).toBe(20)
    expect(dt.getHours()).toBe(18)

    const date = parseDate('2026-12-20')
    expect(date).not.toBeNull()
    expect(date.getMonth()).toBe(11)
    expect(date.getDate()).toBe(20)
  })

  it('支持数字时间戳，非法数字返回 null', () => {
    const dt = parseDate(1766224800000)
    expect(dt).not.toBeNull()
    expect(dt.getTime()).toBe(1766224800000)
    expect(parseDate(Number.NaN)).toBeNull()
    expect(parseDate(Number.POSITIVE_INFINITY)).toBeNull()
  })

  it('空值或非法值返回 null，不产生 Invalid Date', () => {
    expect(parseDate('')).toBeNull()
    expect(parseDate(null)).toBeNull()
    expect(parseDate('not-a-date')).toBeNull()
  })
})