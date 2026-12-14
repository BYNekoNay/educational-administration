import type { ScheduleLesson } from '@/types'

/**
 * 调课审核悬浮小课表：只做纯计算，便于单测与复用。
 *
 * <p>展示口径：左侧是「原日期」该班课表，右侧是「期望日期」该班课表，
 * 并把本条课次按期望时间摆到右侧（灰色幽灵条），用来判断调课后是否与同班其他课次撞时段。
 * 教师/教室冲突不在本组件兜底，审核通过时后端仍会走完整冲突校验。</p>
 */

export type MiniSlotKind = 'orig' | 'moved' | 'other'

export interface MiniSlot {
  id?: number
  start: string
  end: string
  time: string
  periodName?: string
  teacherName?: string
  classroomName?: string
  status?: number
  kind: MiniSlotKind
  conflict: boolean
  tag: string
}

export interface MiniColumn {
  date: string
  weekday: string
  slots: MiniSlot[]
}

export interface MiniSchedule {
  columns: MiniColumn[]
  sameDay: boolean
  from: string
  to: string
  conflict: boolean
  conflictText: string
}

interface MiniScheduleInput {
  lessonId?: number
  lessonDate?: string
  startTime?: string
  endTime?: string
  expectTime?: string | null
}

const WEEKDAYS = ['周日', '周一', '周二', '周三', '周四', '周五', '周六']

const STATUS_TEXT: Record<number, string> = { 1: '待上课', 2: '已完成', 3: '已取消', 4: '已调课' }

/** "09:00:00" / "09:00" → "09:00" */
export function hhmm(value?: string | null): string {
  return (value || '').slice(0, 5)
}

function toMinutes(value: string): number {
  const [h, m] = value.split(':').map((n) => Number(n) || 0)
  return h * 60 + m
}

function fromMinutes(total: number): string {
  const h = Math.floor(total / 60) % 24
  const m = total % 60
  return `${String(h).padStart(2, '0')}:${String(m).padStart(2, '0')}`
}

/** 期望时间可能是 "2026-07-30T10:00:00" 或 "2026-07-30 10:00"，统一拆成日期与时刻 */
export function splitExpect(expectTime?: string | null): { date: string; time: string } | null {
  if (!expectTime) return null
  const text = String(expectTime).replace('T', ' ')
  const date = text.slice(0, 10)
  const time = text.slice(11, 16)
  if (!date || !time) return null
  return { date, time }
}

export function weekdayOf(date: string): string {
  const d = new Date(`${date}T00:00:00`)
  return Number.isNaN(d.getTime()) ? '' : WEEKDAYS[d.getDay()]
}

function overlaps(aStart: string, aEnd: string, bStart: string, bEnd: string): boolean {
  return toMinutes(aStart) < toMinutes(bEnd) && toMinutes(bStart) < toMinutes(aEnd)
}

function toSlot(lesson: ScheduleLesson, kind: MiniSlotKind, tag: string): MiniSlot {
  const start = hhmm(lesson.startTime)
  const end = hhmm(lesson.endTime)
  return {
    id: lesson.id,
    start,
    end,
    time: `${start}–${end}`,
    periodName: lesson.periodName || '',
    teacherName: lesson.teacherName || '',
    classroomName: lesson.classroomName || '',
    status: lesson.status,
    kind,
    conflict: false,
    tag,
  }
}

function sortSlots(slots: MiniSlot[]): MiniSlot[] {
  return slots.slice().sort((a, b) => toMinutes(a.start) - toMinutes(b.start))
}

export function buildMiniSchedule(lessons: ScheduleLesson[], input: MiniScheduleInput): MiniSchedule {
  const origDate = input.lessonDate || ''
  const origStart = hhmm(input.startTime)
  const origEnd = hhmm(input.endTime)
  const expect = splitExpect(input.expectTime)
  const targetDate = expect?.date || origDate
  const targetStart = expect?.time || origStart
  const duration = Math.max(1, toMinutes(origEnd) - toMinutes(origStart))
  const targetEnd = fromMinutes(toMinutes(targetStart) + duration)
  const sameDay = targetDate === origDate

  const moved: MiniSlot = {
    id: input.lessonId,
    start: targetStart,
    end: targetEnd,
    time: `${targetStart}–${targetEnd}`,
    kind: 'moved',
    conflict: false,
    tag: '调课后',
    status: 1,
  }

  const origSlots = sortSlots(
    lessons
      .filter((l) => l.lessonDate === origDate)
      .map((l) => toSlot(l, l.id === input.lessonId ? 'orig' : 'other',
        l.id === input.lessonId ? '原课次' : (STATUS_TEXT[l.status || 1] || '待上课')))
  )

  const targetOthers = sortSlots(
    lessons
      .filter((l) => l.lessonDate === targetDate && l.id !== input.lessonId)
      .map((l) => toSlot(l, 'other', STATUS_TEXT[l.status || 1] || '待上课'))
  )

  const clashes: MiniSlot[] = []
  if (expect) {
    for (const slot of targetOthers) {
      if (overlaps(moved.start, moved.end, slot.start, slot.end)) {
        slot.conflict = true
        clashes.push(slot)
      }
    }
  }

  const movedSlot = { ...moved, conflict: clashes.length > 0 }
  const targetSlots = sortSlots([...targetOthers, movedSlot])

  const columns: MiniColumn[] = sameDay
    ? [{
        date: targetDate,
        weekday: weekdayOf(targetDate),
        // 无期望时间时不画「调课后」幽灵条，否则会出现两条一模一样的时间
        slots: sortSlots(expect ? [...origSlots, movedSlot] : origSlots),
      }]
    : [
        { date: origDate, weekday: weekdayOf(origDate), slots: origSlots },
        { date: targetDate, weekday: weekdayOf(targetDate), slots: targetSlots },
      ]

  const from = [origDate, targetDate].filter(Boolean).sort()[0] || origDate
  const to = [origDate, targetDate].filter(Boolean).sort().slice(-1)[0] || targetDate

  return {
    columns,
    sameDay,
    from,
    to,
    conflict: clashes.length > 0,
    conflictText: clashes.length > 0
      ? `与同班 ${clashes.map((c) => c.time).join('、')} 时段重叠，通过前请确认是否合班或取消原课次`
      : '',
  }
}
