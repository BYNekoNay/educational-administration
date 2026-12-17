import type { ScheduleLesson } from '@/types'

/**
 * 调课审核悬浮小课表：只做纯计算，便于单测与复用。
 *
 * <p>显示口径：原日期、期望日期各一列，列内是该日「全校」课表（不止本班），
 * 按开始时间排序，用来判断调课后会不会和同班、同教师、同教室的其他课次撞时段。
 * 本条课次在原日期列标「原课次」，在期望日期列按原课时长摆一条「调课后」幽灵条。</p>
 */

export type MiniSlotKind = 'orig' | 'moved' | 'other'

export interface MiniSlot {
  id?: number
  start: string
  end: string
  time: string
  className?: string
  courseName?: string
  periodName?: string
  teacherName?: string
  classroomName?: string
  status?: number
  kind: MiniSlotKind
  conflict: boolean
  conflictTags: string[]
  focus: boolean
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

export interface MiniScheduleInput {
  lessonId?: number
  classId?: number
  teacherId?: number
  classroomId?: number
  /** 代课场景：课次的实际教师会换成目标教师，冲突按目标教师算 */
  targetTeacherId?: number | null
  lessonDate?: string
  startTime?: string
  endTime?: string
  expectTime?: string | null
  className?: string
  courseName?: string
  classroomName?: string
  teacherName?: string
  periodName?: string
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

function toSlot(
  lesson: ScheduleLesson,
  kind: MiniSlotKind,
  tag: string,
  focus: boolean
): MiniSlot {
  const start = hhmm(lesson.startTime)
  const end = hhmm(lesson.endTime)
  return {
    id: lesson.id,
    start,
    end,
    time: `${start}–${end}`,
    className: lesson.className || '',
    courseName: lesson.courseName || '',
    periodName: lesson.periodName || '',
    teacherName: lesson.teacherName || '',
    classroomName: lesson.classroomName || '',
    status: lesson.status,
    kind,
    conflict: false,
    conflictTags: [],
    focus,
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
  const effectiveTeacherId = input.targetTeacherId ?? input.teacherId

  const display = lessons.filter((l) => l.status !== 3) // 已取消课次不占时段
  const toMini = (l: ScheduleLesson, tag?: string): MiniSlot =>
    toSlot(
      l,
      l.id === input.lessonId ? 'orig' : 'other',
      tag || (l.id === input.lessonId ? '原课次' : (STATUS_TEXT[l.status || 1] || '待上课')),
      l.classId === input.classId
    )

  const origSlots = sortSlots(
    display.filter((l) => l.lessonDate === origDate).map((l) => toMini(l, l.id === input.lessonId ? '原课次' : undefined))
  )

  // 目标日：本班原有课次照常列出；本条课次在原日期列（跨天时不在目标日），同日则保留原时段
  const targetOthers = display
    .filter((l) => l.lessonDate === targetDate && (sameDay || l.id !== input.lessonId))
    .map((l) => toMini(l, l.id === input.lessonId ? '原时段' : undefined))

  const moved: MiniSlot = {
    id: input.lessonId,
    start: targetStart,
    end: targetEnd,
    time: `${targetStart}–${targetEnd}`,
    className: input.className || '',
    courseName: input.courseName || '',
    periodName: input.periodName || '',
    teacherName: input.teacherName || '',
    classroomName: input.classroomName || '',
    kind: 'moved',
    conflict: false,
    conflictTags: [],
    focus: true,
    tag: '调课后',
  }

  const clash: MiniSlot[] = []
  const classClashes: MiniSlot[] = []
  const teacherClashes: MiniSlot[] = []
  const roomClashes: MiniSlot[] = []

  if (expect) {
    for (const slot of targetOthers) {
      // 同日调课时 targetOthers 会保留本条课次原时段，跳过自身避免误报“同班/同教师/同教室”
      if (slot.id === input.lessonId) continue
      if (!overlaps(moved.start, moved.end, slot.start, slot.end)) continue
      const lesson = display.find((l) => l.id === slot.id)
      if (!lesson) continue
      const tags: string[] = []
      if (lesson.classId === input.classId) { tags.push('同班'); classClashes.push(slot) }
      if (effectiveTeacherId != null && lesson.teacherId === effectiveTeacherId) { tags.push('教师'); teacherClashes.push(slot) }
      if (input.classroomId != null && lesson.classroomId === input.classroomId) { tags.push('教室'); roomClashes.push(slot) }
      if (tags.length > 0) {
        slot.conflict = true
        slot.conflictTags = tags
        clash.push(slot)
      }
    }
  }

  const movedSlot = { ...moved, conflict: clash.length > 0 }
  const targetSlots = sortSlots([...targetOthers, movedSlot])

  const columns: MiniColumn[] = sameDay
    ? [{
        date: targetDate,
        weekday: weekdayOf(targetDate),
        slots: sortSlots(expect ? [...targetOthers, movedSlot] : origSlots),
      }]
    : [
        { date: origDate, weekday: weekdayOf(origDate), slots: origSlots },
        { date: targetDate, weekday: weekdayOf(targetDate), slots: targetSlots },
      ]

  const from = [origDate, targetDate].filter(Boolean).sort()[0] || origDate
  const to = [origDate, targetDate].filter(Boolean).sort().slice(-1)[0] || targetDate

  const detail: string[] = []
  const brief = (list: MiniSlot[]) => list.slice(0, 2).map((s) => `${s.start}–${s.end}${s.className ? ` ${s.className}` : ''}`).join('、')
  if (classClashes.length) detail.push(`同班 ${brief(classClashes)}`)
  if (teacherClashes.length) detail.push(`同教师 ${brief(teacherClashes)}`)
  if (roomClashes.length) detail.push(`同教室 ${brief(roomClashes)}`)

  return {
    columns,
    sameDay,
    from,
    to,
    conflict: clash.length > 0,
    conflictText: clash.length > 0
      ? `调至 ${targetStart}–${targetEnd} 与 ${detail.join('；')} 时段重叠，通过前请核对`
      : '',
  }
}
