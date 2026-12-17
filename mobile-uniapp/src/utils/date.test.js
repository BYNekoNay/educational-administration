import { describe, it, expect } from 'vitest'
import { parseDate, hhmm } from './date'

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

describe('hhmm', () => {
  it('去掉后端 LocalTime 的秒，统一为 HH:mm', () => {
    expect(hhmm('09:00:00')).toBe('09:00')
    expect(hhmm('10:40:00.000')).toBe('10:40')
    expect(hhmm('09:00')).toBe('09:00')
  })

  it('兼容带日期前缀的时间串', () => {
    expect(hhmm('2026-12-20T18:30:00')).toBe('18:30')
    expect(hhmm('2026-12-20 18:30:00')).toBe('18:30')
  })

  it('空值返回空串，无法识别时原样返回', () => {
    expect(hhmm(null)).toBe('')
    expect(hhmm(undefined)).toBe('')
    expect(hhmm('  ')).toBe('')
    expect(hhmm('待定')).toBe('待定')
  })
})