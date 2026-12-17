import { describe, it, expect } from 'vitest'
import { parseDateTimeValue } from '@/utils/date'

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