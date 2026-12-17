import { describe, it, expect } from 'vitest'
import { buildMiniSchedule, splitExpect, weekdayOf } from '@/utils/miniSchedule'
import type { ScheduleLesson } from '@/types'

let seq = 1
function lesson(patch: Partial<ScheduleLesson>): ScheduleLesson {
  return {
    id: seq++,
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

const INPUT = {
  lessonId: 101,
  classId: 7,
  teacherId: 3,
  classroomId: 2,
  lessonDate: '2026-07-29',
  startTime: '10:00:00',
  endTime: '10:40:00',
  expectTime: '2026-07-30 10:00',
  className: '素描提高K班',
  courseName: '素描',
  classroomName: '302',
  teacherName: '张老师',
}

describe('调课审核两日课表', () => {
  it('跨天调课：两列都是整日课表，含其他班级', () => {
    const s = buildMiniSchedule([
      lesson({ id: 101 }),
      lesson({ id: 102, classId: 9, className: '钢琴考级F班', teacherId: 5, classroomName: 'B202', startTime: '09:00:00', endTime: '09:40:00' }),
      lesson({ id: 103, classId: 3, className: '中国舞启蒙班', teacherId: 9, classroomName: 'C101', lessonDate: '2026-07-30', startTime: '14:00:00', endTime: '15:30:00' }),
    ], INPUT)

    expect(s.sameDay).toBe(false)
    expect(s.columns).toHaveLength(2)
    expect(s.columns[0].slots.map((x) => x.id)).toEqual([102, 101])
    expect(s.columns[1].slots.map((x) => x.kind)).toEqual(['moved', 'other'])
    // 原课次在本班列高亮，其他班级不高亮
    expect(s.columns[0].slots.find((x) => x.id === 101)?.focus).toBe(true)
    expect(s.columns[0].slots.find((x) => x.id === 102)?.focus).toBe(false)
    expect(s.columns[1].slots.find((x) => x.kind === 'other')?.className).toBe('中国舞启蒙班')
  })

  it('调至时段与同班/同教师/同教室课次重叠时按类别标记', () => {
    const s = buildMiniSchedule([
      lesson({ id: 101 }),
      // 同班：09:30–10:30 与调后 10:00–11:40 重叠（换到别的教室，避免叠加教室冲突）
      lesson({ id: 104, classId: 7, teacherId: 8, classroomId: 5, lessonDate: '2026-07-30', startTime: '09:30:00', endTime: '10:30:00' }),
      // 同教师（张老师）：10:00–10:40
      lesson({ id: 105, classId: 2, teacherId: 3, classroomId: 6, lessonDate: '2026-07-30', startTime: '10:00:00', endTime: '10:40:00', className: '少儿美术启蒙班' }),
      // 同教室（302）：10:10–10:50，与调后 10:00–10:40 重叠
      lesson({ id: 106, classId: 9, teacherId: 9, classroomId: 2, lessonDate: '2026-07-30', startTime: '10:10:00', endTime: '10:50:00', className: '声乐班' }),
      // 不重叠：08:00–08:40 同班
      lesson({ id: 107, classId: 7, teacherId: 8, lessonDate: '2026-07-30', startTime: '08:00:00', endTime: '08:40:00' }),
    ], INPUT)

    const byId = (id: number) => s.columns[1].slots.find((x) => x.id === id)
    expect(byId(104)?.conflict).toBe(true)
    expect(byId(104)?.conflictTags).toEqual(['同班'])
    expect(byId(105)?.conflictTags).toEqual(['教师'])
    expect(byId(106)?.conflictTags).toEqual(['教室'])
    expect(byId(107)?.conflict).toBe(false)
    expect(s.conflict).toBe(true)
    expect(s.conflictText).toContain('同班')
    expect(s.conflictText).toContain('同教师')
    expect(s.conflictText).toContain('同教室')
  })

  it('已取消课次不占时段、不参与冲突', () => {
    const s = buildMiniSchedule([
      lesson({ id: 101 }),
      lesson({ id: 108, classId: 7, lessonDate: '2026-07-30', startTime: '10:00:00', endTime: '11:40:00', status: 3 }),
    ], INPUT)
    expect(s.columns[1].slots.map((x) => x.kind)).toEqual(['moved'])
    expect(s.conflict).toBe(false)
  })

  it('同日调时段：合并成一列，按时间排序', () => {
    const s = buildMiniSchedule([
      lesson({ id: 101, startTime: '09:00:00', endTime: '09:40:00' }),
      lesson({ id: 109, classId: 4, teacherId: 9, lessonDate: '2026-07-29', startTime: '15:00:00', endTime: '15:40:00', className: '硬笔书法班' }),
    ], { ...INPUT, startTime: '09:00:00', endTime: '09:40:00', expectTime: '2026-07-29 14:00' })

    expect(s.sameDay).toBe(true)
    expect(s.columns).toHaveLength(1)
    expect(s.columns[0].slots.map((x) => x.kind)).toEqual(['orig', 'moved', 'other'])
    expect(s.columns[0].slots.map((x) => x.start)).toEqual(['09:00', '14:00', '15:00'])
  })

  it('同日调时段与自身原时段重叠时不误报冲突', () => {
    const s = buildMiniSchedule([
      lesson({ id: 101, startTime: '09:00:00', endTime: '09:40:00' }),
    ], { ...INPUT, startTime: '09:00:00', endTime: '09:40:00', expectTime: '2026-07-29 09:20' })
    expect(s.sameDay).toBe(true)
    expect(s.conflict).toBe(false)
  })

  it('同日调时段与其它课次冲突时高亮真实冲突课次', () => {
    const s = buildMiniSchedule([
      lesson({ id: 101, startTime: '09:00:00', endTime: '09:40:00' }),
      lesson({ id: 110, classId: 7, teacherId: 8, classroomId: 5, lessonDate: '2026-07-29', startTime: '10:00:00', endTime: '10:40:00', className: '书法班' }),
    ], { ...INPUT, startTime: '09:00:00', endTime: '09:40:00', expectTime: '2026-07-29 10:10' })
    expect(s.sameDay).toBe(true)
    expect(s.conflict).toBe(true)
    expect(s.conflictText).toContain('同班')
    const other = s.columns[0].slots.find((x) => x.id === 110)
    expect(other?.conflict).toBe(true)
    expect(other?.conflictTags).toContain('同班')
  })

  it('无期望时间时只回显原日整日课表', () => {
    const s = buildMiniSchedule([lesson({ id: 101 })], { ...INPUT, expectTime: null })
    expect(s.sameDay).toBe(true)
    expect(s.columns[0].slots.map((x) => x.kind)).toEqual(['orig'])
    expect(s.conflict).toBe(false)
  })

  it('期望时间两种序列化格式都能解析，星期换算正确', () => {
    expect(splitExpect('2026-07-30T10:00:00')).toEqual({ date: '2026-07-30', time: '10:00' })
    expect(splitExpect('2026-07-30 10:00')).toEqual({ date: '2026-07-30', time: '10:00' })
    expect(splitExpect(null)).toBeNull()
    expect(weekdayOf('2026-07-29')).toBe('周三')
    expect(weekdayOf('2026-07-30')).toBe('周四')
  })
})
