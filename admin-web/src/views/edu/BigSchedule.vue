<template>
  <div class="bigschedule-page">
    <div class="page-header"><h3>大课表</h3></div>

    <!-- 打印标题（仅打印时可见） -->
    <div class="print-only print-title">大课表 · {{ rangeLabel }}</div>

    <!-- 过滤栏 -->
    <div class="no-print" style="display:flex;gap:12px;align-items:center;flex-wrap:wrap;margin:12px 0">
      <el-input
        v-model="keyword"
        placeholder="搜索课程/班级/教师/教室"
        clearable
        style="width:220px"
        :prefix-icon="Search"
        @input="onKeywordInput"
        @keyup.enter="onKeywordEnter"
      />
      <el-select v-model="filters.courseId" placeholder="全部课程" clearable style="width:150px" @change="loadLessons">
        <el-option v-for="c in courseList" :key="c.id" :label="c.name" :value="c.id" />
      </el-select>
      <el-select v-model="filters.classId" placeholder="全部班级" clearable style="width:150px" @change="loadLessons">
        <el-option v-for="c in classList" :key="c.id" :label="c.className" :value="c.id" />
      </el-select>
      <el-select v-model="filters.teacherId" placeholder="全部教师" clearable style="width:130px" @change="loadLessons">
        <el-option v-for="t in teacherList" :key="t.id" :label="t.realName || t.username" :value="t.id" />
      </el-select>
      <el-select v-model="filters.classroomId" placeholder="全部教室" clearable style="width:150px" @change="loadLessons">
        <el-option v-for="r in roomList" :key="r.id" :label="r.name" :value="r.id" />
      </el-select>
      <el-select v-model="filters.status" placeholder="全部状态" clearable style="width:120px" @change="loadLessons">
        <el-option label="待上课" :value="1" />
        <el-option label="已完成" :value="2" />
        <el-option label="已取消" :value="3" />
        <el-option label="已调课" :value="4" />
      </el-select>
    </div>

    <!-- 导航 + 模式切换 -->
    <div class="no-print" style="display:flex;align-items:center;justify-content:space-between;margin-bottom:12px">
      <div style="display:flex;align-items:center;gap:8px">
        <el-button size="small" @click="prev" :icon="ArrowLeft" circle />
        <span style="font-size:16px;font-weight:600;min-width:160px;text-align:center">{{ rangeLabel }}</span>
        <el-button size="small" @click="next" :icon="ArrowRight" circle />
        <el-button size="small" @click="goToday">今天</el-button>
        <el-button size="small" :icon="Printer" @click="printView">打印视图</el-button>
      </div>
      <el-radio-group v-model="viewMode" size="small" @change="onViewModeChange">
        <el-radio-button value="month">月</el-radio-button>
        <el-radio-button value="week">周</el-radio-button>
      </el-radio-group>
      <!-- 编辑模式开关：原 inline-prompt 关闭态无文字，复测员漏看——改为常显标签 -->
      <div v-if="viewMode === 'week' && canEdit" style="display:flex;align-items:center;gap:6px;margin-left:12px">
        <el-switch v-model="editMode" />
        <span style="font-size:13px;color:var(--el-text-color-secondary)">
          编辑模式{{ editMode ? '（拖拽课程卡到目标时段即可调整）' : '' }}
        </span>
      </div>
    </div>

    <!-- 视图 -->
    <div v-loading="loading" style="min-height:300px">
      <MonthlyCalendar v-if="viewMode === 'month'" :lessons="displayLessons" :year="year" :month="month" />
      <EditableWeekGrid
        v-else-if="viewMode === 'week' && editMode"
        :lessons="displayLessons"
        :weekDays="weekDayLabels"
        :weekDates="weekDateStrs"
        :can-edit="true"
        @schedule-move="onScheduleMove"
      />
      <WeeklyCalendar v-else-if="viewMode === 'week'" :lessons="displayLessons" :weekDays="weekDayLabels" :weekDates="weekDateStrs" />
    </div>

    <!-- 拖拽调课确认弹窗 -->
    <el-dialog v-model="moveDialogVisible" title="确认快速调课" width="520px">
      <div v-if="pendingMove" class="move-confirm">
        <p class="move-line"><span class="move-label">原时间</span>{{ fmtLessonTime(pendingMove.lesson) }}</p>
        <p class="move-line"><span class="move-label">新时间</span>{{ pendingMove.target.lessonDate }} {{ sliceTime(pendingMove.target.startTime) }}-{{ sliceTime(pendingMove.target.endTime) }}</p>
        <p class="move-line"><span class="move-label">班级/教师/教室</span>{{ pendingMove.lesson.className || '—' }} / {{ pendingMove.lesson.teacherName || '—' }} / {{ pendingMove.lesson.classroomName || '—' }}</p>
        <p class="move-line"><span class="move-label">影响范围</span>将通知 {{ notifyScope.parentCount }} 位家长{{ notifyScope.teacherName ? ' 与教师 ' + notifyScope.teacherName : '' }}</p>
        <el-input v-model="moveReason" type="textarea" :rows="2" placeholder="调整原因（可选，将写入操作日志与通知内容）" />
      </div>
      <template #footer>
        <el-button @click="moveDialogVisible = false">取消</el-button>
        <el-button type="primary" :loading="moving" @click="confirmQuickAdjust">确认调课</el-button>
      </template>
    </el-dialog>
  </div>
</template>

<script setup lang="ts">
import { ref, reactive, computed, onMounted, onBeforeUnmount } from 'vue'
import { ElMessage } from 'element-plus'
import { ArrowLeft, ArrowRight, Printer, Search } from '@element-plus/icons-vue'
import { scheduleApi, courseApi, classApi, teacherApi, classroomApi } from '@/api/edu'
import { showError } from '@/utils/error'
import { useAuthStore } from '@/stores/auth'
import MonthlyCalendar from './components/MonthlyCalendar.vue'
import WeeklyCalendar from './components/WeeklyCalendar.vue'
import EditableWeekGrid from './components/EditableWeekGrid.vue'
import { buildQuickAdjustPayload, type DropTarget } from './components/useScheduleDrag'
import type { ClassGroup, Classroom, Course, ScheduleLesson, ScheduleQueryParams, TeacherInfo } from '@/types'

// 模式
const viewMode = ref<'month' | 'week'>('week')
const currentDate = ref(new Date())
const loading = ref(false)

// P1 拖拽编辑：仅教务管理员/超级管理员可开启（后端 quick-adjust 亦校验角色，双保险）
const authStore = useAuthStore()
const canEdit = computed(() => ['SUPER_ADMIN', 'EDU_ADMIN'].includes(authStore.roleCode))
const editMode = ref(false)

// 关键字搜索（防抖 300ms）
const keyword = ref('')
let searchTimer: ReturnType<typeof setTimeout> | null = null
function onKeywordInput() {
  if (searchTimer) clearTimeout(searchTimer)
  searchTimer = setTimeout(() => loadLessons(), 300)
}
// 回车立即搜索：先取消挂起的防抖，避免"回车一次、请求两发"
function onKeywordEnter() {
  if (searchTimer) { clearTimeout(searchTimer); searchTimer = null }
  loadLessons()
}
onBeforeUnmount(() => {
  // 页面销毁后防抖回调不应再触发请求
  if (searchTimer) { clearTimeout(searchTimer); searchTimer = null }
})

// 过滤
const filters = reactive({ courseId: null as number | null, classId: null as number | null, teacherId: null as number | null, classroomId: null as number | null, status: null as number | null })

/**
 * V22 代课展示：
 * - 已被代课新课次（sourceLessonId 指向）替换的 status=4 旧课次默认折叠，避免同一时段出现两张"有效"课卡；
 * - 新课次教师名追加「（代课）」标签，与主讲区分。
 */
const replacedLessonIds = computed(() =>
  new Set(lessons.value.filter(l => l.sourceLessonId != null).map(l => l.sourceLessonId as number)))
const displayLessons = computed(() => lessons.value
  .filter(l => !(l.status === 4 && l.id != null && replacedLessonIds.value.has(l.id)))
  .map(l => l.sourceLessonId
    ? { ...l, teacherName: `${l.teacherName || ''}（代课）` }
    : l))

// 选项列表
const courseList = ref<Course[]>([])
const classList = ref<ClassGroup[]>([])
const teacherList = ref<TeacherInfo[]>([])
const roomList = ref<Classroom[]>([])

// 课次数据
const lessons = ref<ScheduleLesson[]>([])

// 计算日期范围
const year = computed(() => currentDate.value.getFullYear())
const month = computed(() => currentDate.value.getMonth() + 1)

// 当前周的 7 个日期（周一~周日，yyyy-MM-dd），供可编辑周网格按列定位
const weekDateStrs = computed(() => {
  const mon = getMonday(currentDate.value)
  return Array.from({ length: 7 }, (_, i) => {
    const d = new Date(mon.getFullYear(), mon.getMonth(), mon.getDate() + i)
    return toDateStr(d)
  })
})

// 周范围标签
const rangeLabel = computed(() => {
  if (viewMode.value === 'month') return `${year.value}年${month.value}月`
  const monday = getMonday(currentDate.value)
  const sunday = new Date(monday.getTime() + 6 * 86400000)
  if (monday.getMonth() === sunday.getMonth())
    return `${monday.getMonth() + 1}月${monday.getDate()}日 - ${sunday.getDate()}日`
  return `${monday.getMonth() + 1}/${monday.getDate()} - ${sunday.getMonth() + 1}/${sunday.getDate()}`
})

// 周几标签
const weekDayLabels = computed(() => {
  const monday = getMonday(currentDate.value)
  return Array.from({ length: 7 }, (_, i) => {
    const d = new Date(monday.getTime() + i * 86400000)
    return `${d.getMonth() + 1}/${d.getDate()} 周${'一二三四五六日'[i]}`
  })
})

// P1 快速调课对话框状态
const moveDialogVisible = ref(false)
const pendingMove = ref<{ lesson: ScheduleLesson; target: DropTarget } | null>(null)
const notifyScope = reactive({ teacherId: 0, teacherName: '', parentCount: 0 })
const moveReason = ref('')
const moving = ref(false)

function toDateStr(d: Date) {
  return `${d.getFullYear()}-${String(d.getMonth() + 1).padStart(2, '0')}-${String(d.getDate()).padStart(2, '0')}`
}

function getMonday(d: Date): Date {
  const day = d.getDay() || 7
  return new Date(d.getFullYear(), d.getMonth(), d.getDate() - day + 1)
}

// 展示时间："HH:mm:ss" → "HH:mm"
function sliceTime(t?: string | null): string {
  return t ? String(t).slice(0, 5) : ''
}

// 展示原时间：yyyy-MM-dd HH:mm-HH:mm
function fmtLessonTime(lesson: ScheduleLesson): string {
  if (!lesson) return ''
  return `${lesson.lessonDate || ''} ${sliceTime(lesson.startTime)}-${sliceTime(lesson.endTime)}`
}

// 切换月/周视图时退出编辑模式并按新视图刷新
function onViewModeChange() {
  editMode.value = false
  // 月视图翻页会把锚点钉在「当月 1 日」，直接切周视图会落在上月末那一周导致页面空白；
  // 切到 week 时若锚点仍是 1 日，归一为今天（2026-11-26 修复）
  if (viewMode.value === 'week' && currentDate.value.getDate() === 1) {
    const t = new Date()
    if (year.value === t.getFullYear() && month.value === t.getMonth() + 1) {
      currentDate.value = t
    }
  }
  loadLessons()
}

// 网格 drop 后的处理：查询影响范围并弹出确认对话框
async function onScheduleMove(payload: { lesson: ScheduleLesson; target: DropTarget }) {
  if (!canEdit.value || !payload || !payload.lesson) return
  pendingMove.value = payload
  moveReason.value = ''
  notifyScope.teacherId = 0
  notifyScope.teacherName = ''
  notifyScope.parentCount = 0
  moveDialogVisible.value = true
  try {
    const res = await scheduleApi.notifyScope(payload.lesson.id!)
    const scope = res.data || {}
    notifyScope.teacherId = scope.teacherId ?? 0
    notifyScope.teacherName = scope.teacherName || ''
    notifyScope.parentCount = scope.parentCount ?? 0
  } catch (e) {
    showError(e, '查询影响范围失败')
  }
}

// 确认快速调课：直接更新原课次时间（免审批），成功后刷新课表
async function confirmQuickAdjust() {
  const move = pendingMove.value
  if (!move) return
  moving.value = true
  try {
    const data = buildQuickAdjustPayload(move.lesson, move.target, moveReason.value)
    await scheduleApi.quickAdjust(move.lesson.id!, data)
    ElMessage.success('调课成功，原课次时间已更新并通知相关人员')
    moveDialogVisible.value = false
    pendingMove.value = null
    loadLessons()
  } catch (e) {
    showError(e, '快速调课失败')
  } finally {
    moving.value = false
  }
}

function prev() {
  // 月视图翻页保留当前「日」（并夹到 28 以内避免 2 月越界），
  // 否则锚点被钉在 1 日会让随后切周视图落在上月末（2026-11-26 修复）
  if (viewMode.value === 'month') currentDate.value = new Date(year.value, month.value - 2, Math.min(currentDate.value.getDate(), 28))
  else currentDate.value = new Date(currentDate.value.getTime() - 7 * 86400000)
  loadLessons()
}

function next() {
  if (viewMode.value === 'month') currentDate.value = new Date(year.value, month.value, Math.min(currentDate.value.getDate(), 28))
  else currentDate.value = new Date(currentDate.value.getTime() + 7 * 86400000)
  loadLessons()
}

function goToday() {
  currentDate.value = new Date()
  loadLessons()
}

/** 打印当前视图：@media print 隐藏筛选/导航，保留课表网格并横向适配 A4 */
function printView() {
  window.print()
}

async function loadOptions() {
  try {
    const [cRes, clRes, tRes, rRes] = await Promise.all([
      courseApi.list({ pageNum: 1, pageSize: 200 }),
      classApi.list({ pageNum: 1, pageSize: 200 }),
      teacherApi.list(),
      classroomApi.list({ pageNum: 1, pageSize: 200 }),
    ])
    courseList.value = cRes.data?.records || []
    classList.value = clRes.data?.records || []
    teacherList.value = tRes.data || []
    roomList.value = rRes.data?.records || []
  } catch {
    // 选项加载失败时降级为空列表，不阻塞课表主体加载
  }
}

async function loadLessons() {
  loading.value = true
  try {
    const { dateFrom, dateTo } = getDateRange()
    // 后端单页上限为 200，请求 500 会被静默截断，这里按上限请求并在超限时提示
    const params: ScheduleQueryParams = { pageNum: 1, pageSize: 200, dateFrom, dateTo }
    if (keyword.value?.trim()) params.keyword = keyword.value.trim()
    if (filters.courseId) params.courseId = filters.courseId
    if (filters.classId) params.classId = filters.classId
    if (filters.teacherId) params.teacherId = filters.teacherId
    if (filters.classroomId) params.classroomId = filters.classroomId
    if (filters.status) params.status = filters.status
    const res = await scheduleApi.list(params)
    const records = res.data?.records || []
    lessons.value = records
    const total = res.data?.total || 0
    if (total > records.length) {
      ElMessage.warning(`当前范围共 ${total} 条课次，仅显示前 ${records.length} 条，请缩小日期范围或筛选条件`)
    }
  } catch (e) {
    showError(e, '加载课表失败')
  } finally {
    loading.value = false
  }
}

function getDateRange() {
  if (viewMode.value === 'month') {
    const first = new Date(year.value, month.value - 1, 1)
    const last = new Date(year.value, month.value, 0)
    return { dateFrom: toDateStr(first), dateTo: toDateStr(last) }
  }
  // week
  const mon = getMonday(currentDate.value)
  const sun = new Date(mon.getTime() + 6 * 86400000)
  return { dateFrom: toDateStr(mon), dateTo: toDateStr(sun) }
}

onMounted(async () => {
  await loadOptions()
  loadLessons()
})
</script>

<style scoped>
.move-confirm { font-size: 14px; color: #303133; }
.move-line { display: flex; gap: 8px; margin: 8px 0; line-height: 1.6; }
.move-label { flex-shrink: 0; color: #909399; }
.print-only { display: none; }
</style>

<style>
/* 打印视图：隐藏侧栏/头部/筛选与导航，仅保留课表网格；横向页面避免列被压缩 */
@media print {
  .app-aside,
  .app-header,
  .no-print {
    display: none !important;
  }
  .app-main {
    padding: 0 !important;
    overflow: visible !important;
  }
  .el-container {
    height: auto !important;
    display: block !important;
  }
  .bigschedule-page {
    width: 100%;
  }
  .bigschedule-page .print-only {
    display: block !important;
    margin: 0 0 8px;
    font-size: 18px;
    font-weight: 600;
    text-align: center;
  }
  .bigschedule-page .monthly-cal,
  .bigschedule-page .schedule-calendar,
  .bigschedule-page .editable-week-grid {
    width: 100% !important;
    min-width: 0 !important;
    /* 横向适配：A4 横向可容纳 7 列，缩放到 72% 避免溢出被裁切 */
    zoom: 0.72;
  }
  @page {
    size: A4 landscape;
    margin: 8mm;
  }
}
</style>
