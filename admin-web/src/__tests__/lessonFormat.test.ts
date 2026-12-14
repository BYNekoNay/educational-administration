import { describe, it, expect } from 'vitest'
import { formatLessons } from '@/utils/lesson'

describe('formatLessons', () => {
  it('整数课时不带小数', () => {
    expect(formatLessons(2)).toBe('2')
    expect(formatLessons('18')).toBe('18')
    expect(formatLessons('5.00')).toBe('5')
  })

  it('历史半课时保留有效小数', () => {
    expect(formatLessons(0.5)).toBe('0.5')
    expect(formatLessons('1.50')).toBe('1.5')
    expect(formatLessons(2.25)).toBe('2.25')
  })

  it('空值按 0 处理', () => {
    expect(formatLessons(null)).toBe('0')
    expect(formatLessons(undefined)).toBe('0')
    expect(formatLessons('')).toBe('0')
  })
})
