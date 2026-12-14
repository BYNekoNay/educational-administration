import { describe, it, expect } from 'vitest'
import { buildMiniSchedule, splitExpect, weekdayOf } from '@/utils/miniSchedule'
import type { ScheduleLesson } from '@/types'

function lesson(patch: Partial<ScheduleLesson>): ScheduleLesson {
  return {
    classId: 7,
    teacherId: 3,
    classroomId: 2,
    lessonDate: '2026-07-29',
    startTime: '10:00:00',
    endTime: '10:40:00',
    status: 1,
    className: '素描提高K班',
    teacherName: '张老师',
    classroomName: '302',
    periodName: '第2节',
    ...patch,
  } as ScheduleLesson
}

describe('调课审核小课表', () => {
  it('跨天调课：左右两列，右列带调课后幽灵条', () => {
    const s = buildMiniSchedule(
      [lesson({ id: 11 })],
      { lessonId: 11, lessonDate: '2026-07-29', startTime: '10:00:00', endTime: '10:40:00', expectTime: '2026-07-30 10:00' }
    )
    expect(s.sameDay).toBe(false)
    expect(s.columns).toHaveLength(2)
    expect(s.columns[0].date).toBe('2026-07-29')
    expect(s.columns[0].slots[0].kind).toBe('orig')
    expect(s.columns[1].slots.map((x) => x.kind)).toEqual(['moved'])
    expect(s.columns[1].slots[0].time).toBe('10:00–10:40')
    expect(s.conflict).toBe(false)
    expect(s.from).toBe('2026-07-29')
    expect(s.to).toBe('2026-07-30')
  })

  it('目标日同时段已有同班课：冲突标记与提示', () => {
    const s = buildMiniSchedule(
      [
        lesson({ id: 11 }),
        lesson({ id: 12, lessonDate: '2026-07-30', startTime: '09:30:00', endTime: '10:30:00' }),
      ],
      { lessonId: 11, lessonDate: '2026-07-29', startTime: '10:00:00', endTime: '10:40:00', expectTime: '2026-07-30T10:00:00' }
    )
    expect(s.conflict).toBe(true)
    expect(s.conflictText).toContain('09:30–10:30')
    expect(s.columns[1].slots.find((x) => x.id === 12)?.conflict).toBe(true)
    expect(s.columns[1].slots.find((x) => x.kind === 'moved')?.conflict).toBe(true)
  })

  it('同日调时段：合并为一列，原时段与调课后都可见', () => {
    const s = buildMiniSchedule(
      [lesson({ id: 11, startTime: '09:00:00', endTime: '09:40:00' })],
      { lessonId: 11, lessonDate: '2026-07-29', startTime: '09:00:00', endTime: '09:40:00', expectTime: '2026-07-29 14:00' }
    )
    expect(s.sameDay).toBe(true)
    expect(s.columns).toHaveLength(1)
    expect(s.columns[0].slots.map((x) => x.kind)).toEqual(['orig', 'moved'])
    expect(s.columns[0].slots[1].time).toBe('14:00–14:40')
    expect(s.conflict).toBe(false)
  })

  it('期望时间缺失时只回显原课表，不画重复的调课后条', () => {
    const s = buildMiniSchedule(
      [lesson({ id: 11 })],
      { lessonId: 11, lessonDate: '2026-07-29', startTime: '10:00:00', endTime: '10:40:00', expectTime: null }
    )
    expect(s.sameDay).toBe(true)
    expect(s.columns[0].slots.map((x) => x.kind)).toEqual(['orig'])
    expect(s.conflict).toBe(false)
  })

  it('期望时间两种序列化格式都能解析', () => {
    expect(splitExpect('2026-07-30T10:00:00')).toEqual({ date: '2026-07-30', time: '10:00' })
    expect(splitExpect('2026-07-30 10:00')).toEqual({ date: '2026-07-30', time: '10:00' })
    expect(splitExpect(null)).toBeNull()
  })

  it('星期换算', () => {
    expect(weekdayOf('2026-07-29')).toBe('周三')
    expect(weekdayOf('2026-07-30')).toBe('周四')
  })
})
