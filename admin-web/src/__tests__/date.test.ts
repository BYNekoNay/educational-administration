import { describe, it, expect } from 'vitest'
import { parseDateTimeValue, hhmm } from '@/utils/date'

describe('parseDateTimeValue', () => {
  it('解析带 T 的 datetime 字符串（TeachingHub 截止时间）', () => {
    const ts = parseDateTimeValue('2026-12-20T18:00:00')
    expect(Number.isNaN(ts)).toBe(false)
    expect(new Date(ts).getFullYear()).toBe(2026)
    expect(new Date(ts).getMonth()).toBe(11)
    expect(new Date(ts).getDate()).toBe(20)
    expect(new Date(ts).getHours()).toBe(18)
  })

  it('无效字符串仍返回 NaN 交由校验器拦截', () => {
    expect(Number.isNaN(parseDateTimeValue('not-a-date'))).toBe(true)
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
  })

  it('空值返回空串，无法识别时原样返回', () => {
    expect(hhmm(null)).toBe('')
    expect(hhmm(undefined)).toBe('')
    expect(hhmm('  ')).toBe('')
    expect(hhmm('待定')).toBe('待定')
  })
})