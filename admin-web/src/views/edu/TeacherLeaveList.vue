<template>
  <div>
    <div class="page-header">
      <h3>教师请假</h3>
      <span v-if="pendingTotal > 0" class="pending-hint">
        待审核 <b>{{ pendingTotal }}</b> 条
      </span>
    </div>

    <!-- 状态筛选：默认聚焦待办；读取 query.status 支持看板待办直达 -->
    <div class="filter-bar">
      <el-radio-group v-model="filters.status" @change="onFilterChange">
        <el-radio-button :value="1">待审核</el-radio-button>
        <el-radio-button :value="4">部分已安排</el-radio-button>
        <el-radio-button :value="2">全部已安排</el-radio-button>
        <el-radio-button :value="3">已驳回</el-radio-button>
        <el-radio-button :value="5">已关闭</el-radio-button>
        <el-radio-button :value="null">全部</el-radio-button>
      </el-radio-group>
      <el-select v-model="filters.teacherId" placeholder="全部教师" clearable filterable
                 style="width:180px" @change="onFilterChange">
        <el-option v-for="t in teachers" :key="t.id" :label="t.realName || t.username" :value="t.id" />
      </el-select>
      <el-button @click="loadData">刷新</el-button>
    </div>

    <el-table :data="records" v-loading="loading" border stripe style="min-height:200px">
      <el-table-column prop="id" label="ID" width="60" />
      <el-table-column prop="teacherName" label="请假教师" min-width="100" />
      <el-table-column label="请假时段" min-width="180">
        <template #default="{ row }">{{ row.startDate }} 至 {{ row.endDate }}</template>
      </el-table-column>
      <el-table-column prop="reason" label="原因" min-width="220" show-overflow-tooltip />
      <el-table-column label="安排进度" width="120">
        <template #default="{ row }">
          <span :class="{ 'progress-partial': row.status === 4 }">
            {{ row.resolvedLessonCount || 0 }} / {{ row.totalLessonCount || 0 }}
          </span>
        </template>
      </el-table-column>
      <el-table-column prop="status" label="状态" width="110">
        <template #default="{ row }">
          <el-tag :type="statusTagType(row.status)" size="small">{{ statusLabel(row.status) }}</el-tag>
        </template>
      </el-table-column>
      <el-table-column prop="auditRemark" label="审批备注" min-width="160" show-overflow-tooltip />
      <el-table-column prop="createTime" label="提交时间" width="170">
        <template #default="{ row }">{{ fmtTime(row.createTime) }}</template>
      </el-table-column>
      <el-table-column label="操作" width="190" fixed="right">
        <template #default="{ row }">
          <template v-if="row.status === 1">
            <el-button size="small" type="success" @click="openDispatch(row, 'approve')">审批安排</el-button>
            <el-button size="small" type="danger" plain @click="handleReject(row)">驳回</el-button>
          </template>
          <el-button v-else-if="row.status === 4" size="small" type="primary"
                     @click="openDispatch(row, 'dispatch')">继续补派</el-button>
          <span v-else class="no-action">—</span>
        </template>
      </el-table-column>
    </el-table>

    <div style="margin-top:16px;display:flex;justify-content:flex-end">
      <el-pagination v-if="total > 0"
                     v-model:current-page="pageNum"
                     v-model:page-size="pageSize"
                     :total="total"
                     :page-sizes="[10, 20, 50, 100]"
                     layout="total, sizes, prev, pager, next"
                     @current-change="loadData"
                     @size-change="onSizeChange"
                     size="small" />
    </div>

    <!-- 审批 / 补派弹窗：实时受影响课次 + 三级候选代课教师 -->
    <el-dialog v-model="dialog.visible"
               :title="dialog.mode === 'approve' ? '审批教师请假 · 批量安排代课' : '教师请假 · 继续补派'"
               width="1040px" :close-on-click-modal="false">
      <div v-if="dialog.leave" class="dialog-tip">
        <b>{{ dialog.leave.teacherName }}</b> 请假 {{ dialog.leave.startDate }} 至 {{ dialog.leave.endDate }}：
        {{ dialog.leave.reason }}
        <span class="tip-note">（课次为审批时实时重查结果；已有待审调课单的课次将跳过）</span>
      </div>
      <el-empty v-if="!dialog.loading && dialog.lessons.length === 0"
                description="请假时段内没有待上课次，可直接驳回或与教师确认" />
      <el-table v-else :data="dialog.lessons" v-loading="dialog.loading" size="small" border>
        <el-table-column label="课次" width="140">
          <template #default="{ row }">{{ row.lessonDate }} {{ slice(row.startTime) }}</template>
        </el-table-column>
        <el-table-column label="课程 / 班级" min-width="170">
          <template #default="{ row }">{{ row.courseName || '-' }} · {{ row.className || '-' }}</template>
        </el-table-column>
        <el-table-column label="教室 / 时段" min-width="130">
          <template #default="{ row }">
            {{ row.classroomName || '-' }}<span v-if="row.periodName"> · {{ row.periodName }}</span>
          </template>
        </el-table-column>
        <el-table-column label="代课教师（三级候选）" min-width="330">
          <template #default="{ row }">
            <el-tag v-if="row.pendingAdjust" type="warning" size="small">
              已有待审调课，安排时跳过
            </el-tag>
            <el-select v-else v-model="dialog.assignments[row.lessonId]" filterable clearable
                       placeholder="选择代课教师" style="width:100%">
              <el-option v-for="c in row.candidates" :key="c.teacherId" :value="c.teacherId"
                         :label="`${c.teacherName} · ${c.tierLabel}${c.conflicted ? '（时段冲突）' : ''}`">
                <span>{{ c.teacherName }}</span>
                <el-tag size="small" :type="tierTagType(c.tier)" style="margin-left:6px">{{ c.tierLabel }}</el-tag>
                <span v-if="c.conflicted" class="conflict-hint">{{ c.conflictText }}</span>
              </el-option>
            </el-select>
          </template>
        </el-table-column>
      </el-table>
      <el-input v-model="dialog.remark" type="textarea" :rows="2" maxlength="500" show-word-limit
                style="margin-top:12px"
                :placeholder="dialog.mode === 'approve' ? '审批备注（选填，教师端可见）' : '补派备注（选填）'" />
      <template #footer>
        <el-button @click="dialog.visible = false">取消</el-button>
        <el-button type="primary" :loading="dialog.submitting" :disabled="dialog.lessons.length === 0"
                   @click="submitDispatch">确认安排</el-button>
      </template>
    </el-dialog>

    <!-- 三段式结果：已安排 / 已跳过 / 失败 -->
    <el-dialog v-model="result.visible" title="安排结果" width="760px">
      <div v-if="result.data" class="result-summary">
        <el-tag type="success" size="large">已安排 {{ result.data.resolvedCount }}</el-tag>
        <el-tag type="warning" size="large">已跳过 {{ result.data.skippedCount }}</el-tag>
        <el-tag type="danger" size="large">失败 {{ result.data.failedCount }}</el-tag>
        <span class="result-progress">
          进度 {{ result.data.resolvedLessonCount }} / {{ result.data.totalLessonCount }}，
          {{ result.data.status === 2 ? '已全部安排' : '仍可继续补派' }}
        </span>
      </div>
      <el-table v-if="result.data" :data="result.data.details" size="small" border style="margin-top:12px">
        <el-table-column prop="lessonId" label="课次ID" width="90" />
        <el-table-column label="结果" width="100">
          <template #default="{ row }">
            <el-tag :type="detailTagType(row.result)" size="small">{{ detailLabel(row.result) }}</el-tag>
          </template>
        </el-table-column>
        <el-table-column prop="message" label="说明" min-width="220" show-overflow-tooltip />
        <el-table-column prop="substituteLessonId" label="代课新课次" width="110" />
      </el-table>
      <template #footer>
        <el-button type="primary" @click="result.visible = false">知道了</el-button>
      </template>
    </el-dialog>
  </div>
</template>

<script setup lang="ts">
import { ref, reactive, onMounted } from 'vue'
import { useRoute } from 'vue-router'
import { ElMessage, ElMessageBox } from 'element-plus'
import { teacherLeaveApi, teacherApi } from '@/api/edu'
import { showError } from '@/utils/error'
import type { AffectedLesson, LeaveDispatchResult, TeacherInfo, TeacherLeaveItem } from '@/types'

const route = useRoute()
const loading = ref(false)
const records = ref<TeacherLeaveItem[]>([])
const pageNum = ref(1)
const pageSize = ref(20)
const total = ref(0)
const pendingTotal = ref(0)
const teachers = ref<TeacherInfo[]>([])

const filters = reactive<{ status: number | null; teacherId: number | null }>({ status: 1, teacherId: null })

function statusLabel(s: number | undefined) {
  return ({ 1: '待审核', 2: '全部已安排', 3: '已驳回', 4: '部分已安排', 5: '已关闭' } as Record<number, string>)[s as number] || '未知'
}
function statusTagType(s: number | undefined): 'primary' | 'success' | 'info' | 'warning' | 'danger' {
  const map: Record<number, 'primary' | 'success' | 'info' | 'warning' | 'danger'> =
    { 1: 'warning', 2: 'success', 3: 'danger', 4: 'primary', 5: 'info' }
  return map[s as number] || 'info'
}
function tierTagType(tier: number): 'success' | 'warning' | 'info' {
  return tier === 1 ? 'success' : tier === 2 ? 'warning' : 'info'
}
function detailLabel(r: string) {
  return ({ RESOLVED: '已安排', SKIPPED: '已跳过', FAILED: '失败' } as Record<string, string>)[r] || r
}
function detailTagType(r: string): 'success' | 'warning' | 'danger' {
  return r === 'RESOLVED' ? 'success' : r === 'SKIPPED' ? 'warning' : 'danger'
}
function slice(t?: string | null) {
  return t ? String(t).slice(0, 5) : '-'
}
function fmtTime(t?: string | null) {
  if (!t) return '-'
  return String(t).replace('T', ' ').slice(0, 16)
}

async function loadTeachers() {
  try {
    const res = await teacherApi.list()
    teachers.value = res.data || []
  } catch { /* 下拉数据失败不阻塞列表 */ }
}

async function loadData() {
  loading.value = true
  try {
    const params: { pageNum: number; pageSize: number; status?: number; teacherId?: number } =
      { pageNum: pageNum.value, pageSize: pageSize.value }
    if (filters.status != null) params.status = filters.status
    if (filters.teacherId != null) params.teacherId = filters.teacherId
    const res = await teacherLeaveApi.page(params)
    records.value = res.data?.records || []
    total.value = res.data?.total || 0
  } catch (e) { showError(e, '加载教师请假失败') }
  finally { loading.value = false }
}

async function loadPendingTotal() {
  try {
    const res = await teacherLeaveApi.page({ pageNum: 1, pageSize: 1, status: 1 })
    pendingTotal.value = res.data?.total || 0
  } catch { /* 提示性数据，失败不阻塞 */ }
}

function onFilterChange() {
  pageNum.value = 1
  loadData()
}
function onSizeChange() {
  pageNum.value = 1
  loadData()
}

// ---- 审批 / 补派 ----
const dialog = reactive({
  visible: false,
  mode: 'approve' as 'approve' | 'dispatch',
  leave: null as TeacherLeaveItem | null,
  lessons: [] as AffectedLesson[],
  assignments: {} as Record<number, number | null>,
  remark: '',
  loading: false,
  submitting: false,
})

async function openDispatch(row: TeacherLeaveItem, mode: 'approve' | 'dispatch') {
  dialog.mode = mode
  dialog.leave = row
  dialog.lessons = []
  dialog.assignments = {}
  dialog.remark = ''
  dialog.visible = true
  dialog.loading = true
  try {
    const res = await teacherLeaveApi.affectedLessons(row.id!)
    dialog.lessons = res.data || []
    for (const lesson of dialog.lessons) {
      if (lesson.pendingAdjust) {
        dialog.assignments[lesson.lessonId] = null
        continue
      }
      // 默认选中首个无时段冲突的候选（候选已按 tier 升序）
      const preferred = lesson.candidates.find(c => !c.conflicted) || lesson.candidates[0]
      dialog.assignments[lesson.lessonId] = preferred ? preferred.teacherId : null
    }
  } catch (e) { showError(e, '加载受影响课次失败') }
  finally { dialog.loading = false }
}

async function submitDispatch() {
  if (!dialog.leave?.id || dialog.submitting) return
  const assignments = Object.entries(dialog.assignments)
    .filter(([, teacherId]) => teacherId != null)
    .map(([lessonId, teacherId]) => ({ lessonId: Number(lessonId), targetTeacherId: teacherId as number }))
  if (assignments.length === 0) {
    ElMessage.warning('请至少为 1 节课次选择代课教师')
    return
  }
  dialog.submitting = true
  try {
    const payload = { assignments, remark: dialog.remark.trim() || undefined }
    const res = dialog.mode === 'approve'
      ? await teacherLeaveApi.approve(dialog.leave.id, payload)
      : await teacherLeaveApi.dispatch(dialog.leave.id, payload)
    result.data = res.data || null
    result.visible = true
    dialog.visible = false
    loadData()
    loadPendingTotal()
  } catch (e) { showError(e, '安排代课失败') }
  finally { dialog.submitting = false }
}

const result = reactive({ visible: false, data: null as LeaveDispatchResult | null })

async function handleReject(row: TeacherLeaveItem) {
  try {
    const { value } = await ElMessageBox.prompt('请填写驳回原因（教师端可见）', '驳回教师请假', {
      inputType: 'textarea',
      inputPlaceholder: '如：该时段无可用代课教师，请调整请假日期',
      inputValidator: (v: string) => (v && v.trim() ? true : '驳回原因不能为空'),
      confirmButtonText: '确认驳回',
      cancelButtonText: '取消',
    })
    await teacherLeaveApi.reject(row.id!, value.trim())
    ElMessage.success('已驳回')
    loadData()
    loadPendingTotal()
  } catch (e: any) {
    if (e === 'cancel' || e === 'close') return
    showError(e, '驳回失败')
  }
}

onMounted(() => {
  const q = route.query.status
  if (q != null && q !== '') {
    const parsed = Number(q)
    filters.status = Number.isNaN(parsed) ? null : parsed
  }
  loadTeachers()
  loadData()
  loadPendingTotal()
})
</script>

<style scoped>
.pending-hint { font-size: var(--text-sm); color: var(--neutral-500); }
.pending-hint b { color: var(--accent-amber); font-size: var(--text-lg); }
.filter-bar { display: flex; align-items: center; gap: 12px; margin-bottom: 12px; flex-wrap: wrap; }
.progress-partial { color: var(--accent-amber); font-weight: var(--font-semibold); }
.no-action { color: var(--neutral-300); }
.dialog-tip {
  margin-bottom: 12px;
  padding: 10px 12px;
  background: var(--el-color-primary-light-9);
  border-radius: var(--radius-md);
  font-size: 13px;
  line-height: 1.6;
}
.tip-note { color: var(--neutral-400); }
.conflict-hint { margin-left: 8px; color: var(--el-color-danger); font-size: 12px; }
.result-summary { display: flex; align-items: center; gap: 12px; flex-wrap: wrap; }
.result-progress { color: var(--neutral-500); font-size: 13px; }
</style>
