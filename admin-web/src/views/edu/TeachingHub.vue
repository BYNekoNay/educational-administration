<template>
  <div>
    <div class="page-header"><h3>教学成果中心</h3></div>
    <el-tabs v-model="activeTab">
      <el-tab-pane label="作业巡检" name="homeworks">
        <div class="filter-bar">
          <el-select v-model="homeworkFilter.classId" placeholder="全部班级" clearable filterable style="width:160px" @change="searchHomeworks">
            <el-option v-for="c in classOptions" :key="c.id" :label="c.className" :value="c.id" />
          </el-select>
          <el-select v-model="homeworkFilter.teacherId" placeholder="全部教师" clearable filterable style="width:150px" @change="searchHomeworks">
            <el-option v-for="t in teacherOptions" :key="t.id" :label="t.realName || t.username" :value="t.id" />
          </el-select>
          <el-input v-model="homeworkFilter.keyword" placeholder="搜索作业内容" clearable style="width:200px" @keyup.enter="searchHomeworks" />
          <el-button type="primary" @click="searchHomeworks">查询</el-button>
          <el-button @click="resetHomeworkFilter">重置</el-button>
          <el-button v-if="canBatch" type="success" @click="openCreateHomework">布置作业</el-button>
        </div>
        <BatchActionBar :count="selectedHomeworkCount" @clear="clearHomeworkSelection">
          <template v-if="canBatch">
            <el-button type="primary" size="small" @click="exportSelectedHomeworks">导出选中</el-button>
          </template>
        </BatchActionBar>
        <el-table
          :ref="setHomeworkTableRef"
          :data="homeworks"
          row-key="id"
          v-loading="homeworkLoading"
          border
          stripe
          @selection-change="handleHomeworkSelectionChange"
        >
          <el-table-column type="selection" width="44" />
          <el-table-column prop="className" label="班级" min-width="120" />
          <el-table-column prop="courseName" label="课程" min-width="110" />
          <el-table-column prop="teacherName" label="教师" width="100" />
          <el-table-column prop="content" label="作业内容" min-width="180" show-overflow-tooltip />
          <el-table-column label="应交/已交" width="110" align="center">
            <template #default="{ row }">{{ row.expectedCount }} / {{ row.submittedCount }}</template>
          </el-table-column>
          <el-table-column prop="pendingReviewCount" label="待批改" width="80" align="center" />
          <el-table-column prop="reviewedCount" label="已批改" width="80" align="center" />
          <el-table-column label="提交率" width="90" align="center">
            <template #default="{ row }">{{ row.submitRate }}%</template>
          </el-table-column>
          <el-table-column label="截止时间" width="160">
            <template #default="{ row }">{{ formatDeadline(row.deadline) }}</template>
          </el-table-column>
          <el-table-column label="操作" width="160" fixed="right">
            <template #default="{ row }">
              <el-button size="small" type="primary" data-readonly-allow @click="openSubmissions(row)">提交明细</el-button>
              <el-button v-if="canBatch" size="small" @click="openEditHomework(row)">编辑</el-button>
            </template>
          </el-table-column>
        </el-table>
        <el-pagination style="margin-top:16px;justify-content:flex-end" v-model:current-page="homeworkPageNum" v-model:page-size="homeworkPageSize" :total="homeworkTotal" layout="sizes, total, prev, pager, next" :page-sizes="[10,20,50]" @change="loadHomeworks" />
      </el-tab-pane>

      <el-tab-pane label="课堂瞬间监管" name="moments">
        <div class="filter-bar">
          <el-select v-model="momentFilter.status" placeholder="全部状态" clearable style="width:130px" @change="searchMoments">
            <el-option :value="1" label="正常" />
            <el-option :value="2" label="已隐藏" />
          </el-select>
          <el-select v-model="momentFilter.classId" placeholder="全部班级" clearable filterable style="width:160px" @change="searchMoments">
            <el-option v-for="c in classOptions" :key="c.id" :label="c.className" :value="c.id" />
          </el-select>
          <el-select v-model="momentFilter.teacherId" placeholder="全部教师" clearable filterable style="width:150px" @change="searchMoments">
            <el-option v-for="t in teacherOptions" :key="t.id" :label="t.realName || t.username" :value="t.id" />
          </el-select>
          <el-button type="primary" @click="searchMoments">查询</el-button>
        </div>
        <BatchActionBar :count="selectedMomentCount" @clear="clearMomentSelection">
          <template v-if="canBatch">
            <el-button type="primary" size="small" @click="exportSelectedMoments">导出选中</el-button>
            <el-button type="danger" size="small" :loading="batchHidingMoments" @click="batchHideMoments">
              批量下架
            </el-button>
          </template>
        </BatchActionBar>
        <el-table
          :ref="setMomentTableRef"
          :data="moments"
          row-key="id"
          v-loading="momentLoading"
          border
          stripe
          @selection-change="handleMomentSelectionChange"
        >
          <el-table-column type="selection" width="44" />
          <el-table-column prop="className" label="班级" width="120" />
          <el-table-column prop="teacherName" label="教师" width="100" />
          <el-table-column prop="content" label="内容" min-width="200" show-overflow-tooltip />
          <el-table-column label="图片" min-width="180">
            <template #default="{ row }">
              <div class="moment-images">
                <template v-for="(img, idx) in parseImages(row.imageUrls)" :key="idx">
                  <el-image v-if="momentImageMap[img]" :src="momentImageMap[img]" :preview-src-list="previewImages(row)" fit="cover" class="moment-img" />
                  <span v-else class="moment-img-placeholder">加载中</span>
                </template>
              </div>
            </template>
          </el-table-column>
          <el-table-column label="状态" width="90">
            <template #default="{ row }">
              <el-tag :type="row.status === 1 ? 'success' : 'info'">{{ row.status === 1 ? '正常' : '已隐藏' }}</el-tag>
            </template>
          </el-table-column>
          <el-table-column label="操作" width="100" fixed="right">
            <template #default="{ row }">
              <el-button v-if="row.status === 1" size="small" type="danger" @click="hideMoment(row)">下架</el-button>
            </template>
          </el-table-column>
        </el-table>
        <el-pagination style="margin-top:16px;justify-content:flex-end" v-model:current-page="momentPageNum" v-model:page-size="momentPageSize" :total="momentTotal" layout="sizes, total, prev, pager, next" :page-sizes="[10,20,50]" @change="loadMoments" />
      </el-tab-pane>

      <el-tab-pane label="成长报告监管" name="reports">
        <div class="filter-bar">
          <el-select v-model="reportFilter.status" placeholder="全部状态" clearable style="width:130px" @change="searchReports">
            <el-option :value="1" label="草稿" />
            <el-option :value="2" label="已发布" />
          </el-select>
          <el-select v-model="reportFilter.periodType" placeholder="全部周期" clearable style="width:130px" @change="searchReports">
            <el-option :value="1" label="月度" />
            <el-option :value="2" label="学期" />
          </el-select>
          <el-input v-model="reportFilter.keyword" placeholder="搜索学员姓名" clearable style="width:200px" @keyup.enter="searchReports" />
          <el-button type="primary" @click="searchReports">查询</el-button>
        </div>
        <BatchActionBar :count="selectedReportCount" @clear="clearReportSelection">
          <template v-if="canBatch">
            <el-button type="primary" size="small" @click="exportSelectedReports">导出选中</el-button>
          </template>
        </BatchActionBar>
        <el-table
          :ref="setReportTableRef"
          :data="reports"
          row-key="id"
          v-loading="reportLoading"
          border
          stripe
          @selection-change="handleReportSelectionChange"
        >
          <el-table-column type="selection" width="44" />
          <el-table-column prop="studentName" label="学员" width="110" />
          <el-table-column label="周期" min-width="180">
            <template #default="{ row }">
              {{ row.periodType === 2 ? `${row.periodStart} ~ ${row.periodEnd || ''} 学期` : (row.periodStart || '') }}
            </template>
          </el-table-column>
          <el-table-column label="状态" width="90">
            <template #default="{ row }">
              <el-tag :type="row.status === 2 ? 'success' : 'warning'">{{ row.status === 2 ? '已发布' : '草稿' }}</el-tag>
            </template>
          </el-table-column>
          <el-table-column prop="version" label="版本" width="70" align="center" />
          <el-table-column prop="publishedAt" label="发布时间" width="160" />
          <el-table-column prop="teacherComment" label="教师总评" min-width="220" show-overflow-tooltip />
        </el-table>
        <el-pagination style="margin-top:16px;justify-content:flex-end" v-model:current-page="reportPageNum" v-model:page-size="reportPageSize" :total="reportTotal" layout="sizes, total, prev, pager, next" :page-sizes="[10,20,50]" @change="loadReports" />
      </el-tab-pane>
    </el-tabs>

    <el-dialog :title="editingHomework ? '编辑作业' : '布置作业'" v-model="homeworkFormVisible" width="520px">
      <el-form ref="homeworkFormRef" :model="homeworkForm" :rules="homeworkRules" label-width="90px">
        <el-form-item label="课次" prop="lessonId">
          <el-select
            v-model="homeworkForm.lessonId"
            filterable
            :disabled="!!editingHomework"
            :loading="lessonLoading"
            placeholder="选择课次"
            style="width: 100%"
          >
            <el-option v-for="l in lessonOptions" :key="l.id" :label="lessonLabel(l)" :value="l.id ?? 0" />
          </el-select>
        </el-form-item>
        <el-form-item label="作业内容" prop="content">
          <el-input
            v-model="homeworkForm.content"
            type="textarea"
            :rows="4"
            maxlength="1000"
            show-word-limit
            placeholder="请输入作业内容"
          />
        </el-form-item>
        <el-form-item label="截止时间" prop="deadline">
          <el-date-picker
            v-model="homeworkForm.deadline"
            type="datetime"
            value-format="YYYY-MM-DDTHH:mm:ss"
            placeholder="请选择截止时间"
            style="width: 100%"
            :disabled-date="disabledPastDate"
          />
        </el-form-item>
      </el-form>
      <template #footer>
        <el-button @click="homeworkFormVisible = false">取消</el-button>
        <el-button type="primary" :loading="homeworkSaving" @click="submitHomeworkForm">保存</el-button>
      </template>
    </el-dialog>

    <el-dialog title="作业提交明细" v-model="submissionVisible" width="760px">
      <el-table :data="submissions" v-loading="submissionLoading" border stripe size="small">
        <el-table-column prop="studentName" label="学员" width="120" />
        <el-table-column label="状态" width="110">
          <template #default="{ row }">
            <el-tag :type="row.status === 2 ? 'success' : row.status === 1 ? 'warning' : 'info'">
              {{ row.status === 2 ? '已批改' : row.status === 1 ? '待批改' : '未提交' }}
            </el-tag>
          </template>
        </el-table-column>
        <el-table-column prop="score" label="得分/等级" width="100" />
        <el-table-column prop="teacherComment" label="批改评语" min-width="200" show-overflow-tooltip />
        <el-table-column prop="submittedAt" label="提交时间" width="160" />
      </el-table>
    </el-dialog>
  </div>
</template>

<script setup lang="ts">
import { ref, reactive, computed, onMounted, onBeforeUnmount } from 'vue'
import axios from 'axios'
import { normalizeProtectedFileUrl } from '@/utils/protectedFile'
import { parseDateTimeValue } from '@/utils/date'
import { ElMessage, ElMessageBox } from 'element-plus'
import { teachingHubApi, classApi, teacherApi, scheduleApi } from '@/api/edu'
import { showError } from '@/utils/error'
import { useAuthStore } from '@/stores/auth'
import BatchActionBar from '@/components/BatchActionBar.vue'
import { useTableSelection } from '@/composables/useTableSelection'
import { exportCsv } from '@/utils/csv'
import type { ClassGroup, ScheduleLesson, TeacherInfo, TeachingGrowthReportRow, TeachingHomeworkRow, TeachingMomentRow } from '@/types'

const activeTab = ref('homeworks')

// ---- 批量选择 ----
const canBatch = computed(() => {
  try { return useAuthStore().canWrite('menu:teaching-hub') } catch { return false }
})
const {
  selectedRows: selectedHomeworks,
  selectedCount: selectedHomeworkCount,
  handleSelectionChange: handleHomeworkSelectionChange,
  setTableRef: setHomeworkTableRef,
  clear: clearHomeworkSelection,
} = useTableSelection<TeachingHomeworkRow>()
const {
  selectedRows: selectedMoments,
  selectedCount: selectedMomentCount,
  handleSelectionChange: handleMomentSelectionChange,
  setTableRef: setMomentTableRef,
  clear: clearMomentSelection,
} = useTableSelection<TeachingMomentRow>()
const {
  selectedRows: selectedReports,
  selectedCount: selectedReportCount,
  handleSelectionChange: handleReportSelectionChange,
  setTableRef: setReportTableRef,
  clear: clearReportSelection,
} = useTableSelection<TeachingGrowthReportRow>()
const batchHidingMoments = ref(false)

function exportSelectedHomeworks() {
  if (!canBatch.value) return
  if (selectedHomeworks.value.length === 0) {
    ElMessage.warning('请先选择要导出的作业')
    return
  }
  exportCsv(`作业巡检_${new Date().toISOString().slice(0, 10)}.csv`, selectedHomeworks.value, [
    { label: '班级', value: (r) => r.className },
    { label: '课程', value: (r) => r.courseName },
    { label: '教师', value: (r) => r.teacherName },
    { label: '作业内容', value: (r) => r.content },
    { label: '应交', value: (r) => r.expectedCount },
    { label: '已交', value: (r) => r.submittedCount },
    { label: '待批改', value: (r) => r.pendingReviewCount },
    { label: '已批改', value: (r) => r.reviewedCount },
    { label: '提交率(%)', value: (r) => r.submitRate },
    { label: '创建时间', value: (r) => r.createTime },
  ])
  ElMessage.success(`已导出 ${selectedHomeworks.value.length} 条`)
}

function exportSelectedMoments() {
  if (!canBatch.value) return
  if (selectedMoments.value.length === 0) {
    ElMessage.warning('请先选择要导出的课堂瞬间')
    return
  }
  exportCsv(`课堂瞬间_${new Date().toISOString().slice(0, 10)}.csv`, selectedMoments.value, [
    { label: '班级', value: (r) => r.className },
    { label: '教师', value: (r) => r.teacherName },
    { label: '内容', value: (r) => r.content },
    { label: '状态', value: (r) => (r.status === 1 ? '正常' : '已隐藏') },
    { label: '创建时间', value: (r) => r.createTime },
  ])
  ElMessage.success(`已导出 ${selectedMoments.value.length} 条`)
}

function exportSelectedReports() {
  if (!canBatch.value) return
  if (selectedReports.value.length === 0) {
    ElMessage.warning('请先选择要导出的成长报告')
    return
  }
  exportCsv(`成长报告_${new Date().toISOString().slice(0, 10)}.csv`, selectedReports.value, [
    { label: '学员', value: (r) => r.studentName },
    { label: '周期类型', value: (r) => (r.periodType === 2 ? '学期' : '月度') },
    { label: '周期开始', value: (r) => r.periodStart },
    { label: '周期结束', value: (r) => r.periodEnd },
    { label: '状态', value: (r) => (r.status === 2 ? '已发布' : '草稿') },
    { label: '版本', value: (r) => r.version },
    { label: '发布时间', value: (r) => r.publishedAt },
    { label: '教师总评', value: (r) => r.teacherComment },
  ])
  ElMessage.success(`已导出 ${selectedReports.value.length} 条`)
}

async function batchHideMoments() {
  if (!canBatch.value) return
  const targets = selectedMoments.value.filter((row) => row.id != null && row.status === 1)
  if (targets.length === 0) {
    ElMessage.warning('所选课堂瞬间均已是隐藏状态')
    return
  }
  try {
    await ElMessageBox.confirm(
      `确认下架所选 ${targets.length} 条课堂瞬间？家长端将不再可见。`,
      '批量下架确认',
      { type: 'warning' }
    )
  } catch {
    return
  }
  batchHidingMoments.value = true
  let success = 0
  let failed = 0
  for (const row of targets) {
    try {
      await teachingHubApi.hideMoment(row.id!)
      success++
    } catch {
      failed++
    }
  }
  batchHidingMoments.value = false
  if (success > 0) ElMessage.success(`已下架 ${success} 条`)
  if (failed > 0) ElMessage.warning(`${failed} 条下架失败`)
  loadMoments()
}

const classOptions = ref<ClassGroup[]>([])
const teacherOptions = ref<TeacherInfo[]>([])

const homeworks = ref<TeachingHomeworkRow[]>([])
const homeworkLoading = ref(false)
const homeworkPageNum = ref(1), homeworkPageSize = ref(10), homeworkTotal = ref(0)
const homeworkFilter = reactive<{ classId: number | null; teacherId: number | null; keyword: string }>({ classId: null, teacherId: null, keyword: '' })

const moments = ref<TeachingMomentRow[]>([])
const momentLoading = ref(false)
const momentPageNum = ref(1), momentPageSize = ref(10), momentTotal = ref(0)
const momentFilter = reactive<{ status: number | null; classId: number | null; teacherId: number | null }>({ status: null, classId: null, teacherId: null })

const reports = ref<TeachingGrowthReportRow[]>([])
const reportLoading = ref(false)
const reportPageNum = ref(1), reportPageSize = ref(10), reportTotal = ref(0)
const reportFilter = reactive<{ status: number | null; periodType: number | null; keyword: string }>({ status: null, periodType: null, keyword: '' })

const submissionVisible = ref(false), submissionLoading = ref(false)
const submissions = ref<Array<Record<string, any>>>([])

async function loadOptions() {
  try {
    const [cRes, tRes] = await Promise.all([
      classApi.list({ pageNum: 1, pageSize: 200 }),
      teacherApi.list(),
    ])
    classOptions.value = cRes.data?.records || []
    teacherOptions.value = tRes.data || []
  } catch (e) { /* 选项失败不阻塞主表 */ }
}

async function loadHomeworks() {
  homeworkLoading.value = true
  try {
    const r = await teachingHubApi.homeworks({
      pageNum: homeworkPageNum.value, pageSize: homeworkPageSize.value,
      classId: homeworkFilter.classId ?? undefined,
      teacherId: homeworkFilter.teacherId ?? undefined,
      keyword: homeworkFilter.keyword || undefined,
    })
    homeworks.value = r.data?.records || []
    homeworkTotal.value = r.data?.total || 0
    clearHomeworkSelection()
  } catch (e) { showError(e, '作业巡检加载失败') } finally { homeworkLoading.value = false }
}
function searchHomeworks() { homeworkPageNum.value = 1; loadHomeworks() }
function resetHomeworkFilter() { homeworkFilter.classId = null; homeworkFilter.teacherId = null; homeworkFilter.keyword = ''; searchHomeworks() }

// ---- 作业布置 / 编辑（截止时间必填且不得早于当前时间）----
const homeworkFormVisible = ref(false)
const homeworkSaving = ref(false)
const homeworkFormRef = ref()
const editingHomework = ref<TeachingHomeworkRow | null>(null)
const lessonOptions = ref<ScheduleLesson[]>([])
const lessonLoading = ref(false)
const homeworkForm = reactive({ lessonId: null as number | null, content: '', deadline: '' })
const homeworkRules = {
  lessonId: [{ required: true, message: '请选择课次', trigger: 'change' }],
  content: [{ required: true, message: '请输入作业内容', trigger: 'blur' }],
  deadline: [
    { required: true, message: '请选择截止时间', trigger: 'change' },
    {
      validator: (_rule: unknown, value: string, callback: (e?: Error) => void) => {
        if (!value) return callback(new Error('请选择截止时间'))
        const ts = parseDateTimeValue(String(value))
        if (Number.isNaN(ts) || ts < Date.now()) return callback(new Error('截止时间不能早于当前时间'))
        callback()
      },
      trigger: 'change',
    },
  ],
}

function disabledPastDate(date: Date) {
  const today = new Date()
  today.setHours(0, 0, 0, 0)
  return date.getTime() < today.getTime()
}

function lessonLabel(l: ScheduleLesson) {
  const time = l.startTime ? ` ${String(l.startTime).slice(0, 5)}` : ''
  return `${l.lessonDate || ''}${time} ${l.className || ''}${l.courseName ? ` · ${l.courseName}` : ''}`.trim()
}

function formatDeadline(v?: string | null) {
  if (!v) return '未设置'
  return String(v).replace('T', ' ').substring(0, 16)
}

async function loadLessonOptions() {
  lessonLoading.value = true
  try {
    const r = await scheduleApi.list({ pageNum: 1, pageSize: 200, classId: homeworkFilter.classId ?? undefined })
    lessonOptions.value = r.data?.records || []
  } catch (e) { showError(e, '课次加载失败') } finally { lessonLoading.value = false }
}

function openCreateHomework() {
  editingHomework.value = null
  homeworkForm.lessonId = null
  homeworkForm.content = ''
  homeworkForm.deadline = ''
  homeworkFormRef.value?.clearValidate()
  homeworkFormVisible.value = true
  loadLessonOptions()
}

function openEditHomework(row: TeachingHomeworkRow) {
  editingHomework.value = row
  homeworkForm.lessonId = row.lessonId ?? null
  homeworkForm.content = row.content || ''
  homeworkForm.deadline = row.deadline ? String(row.deadline).replace(' ', 'T').substring(0, 19) : ''
  homeworkFormRef.value?.clearValidate()
  homeworkFormVisible.value = true
  // 编辑时课次锁定，但仍需要选项用于回显名称
  if (!lessonOptions.value.length) loadLessonOptions()
}

async function submitHomeworkForm() {
  const valid = await homeworkFormRef.value?.validate().catch(() => false)
  if (!valid) return
  homeworkSaving.value = true
  try {
    const payload = {
      content: homeworkForm.content,
      deadline: homeworkForm.deadline,
    }
    if (editingHomework.value?.id) {
      await teachingHubApi.updateHomework(editingHomework.value.id, payload)
      ElMessage.success('作业已更新')
    } else {
      await teachingHubApi.createHomework({ ...payload, lessonId: homeworkForm.lessonId })
      ElMessage.success('作业已布置')
    }
    homeworkFormVisible.value = false
    loadHomeworks()
  } catch (e) { showError(e, '作业保存失败') } finally { homeworkSaving.value = false }
}

async function openSubmissions(row: TeachingHomeworkRow) {
  submissionVisible.value = true
  submissionLoading.value = true
  submissions.value = []
  try {
    const r = await teachingHubApi.submissions(row.id!)
    submissions.value = r.data || []
  } catch (e) { showError(e, '提交明细加载失败') } finally { submissionLoading.value = false }
}

async function loadMoments() {
  momentLoading.value = true
  try {
    const r = await teachingHubApi.moments({
      pageNum: momentPageNum.value, pageSize: momentPageSize.value,
      status: momentFilter.status ?? undefined,
      classId: momentFilter.classId ?? undefined,
      teacherId: momentFilter.teacherId ?? undefined,
    })
    moments.value = r.data?.records || []
    momentTotal.value = r.data?.total || 0
    clearMomentSelection()
    loadMomentImages()
  } catch (e) { showError(e, '课堂瞬间加载失败') } finally { momentLoading.value = false }
}
function searchMoments() { momentPageNum.value = 1; loadMoments() }
function parseImages(raw?: string | null): string[] {
  if (!raw) return []
  try { const arr = JSON.parse(raw); return Array.isArray(arr) ? arr : [] } catch { return [] }
}
// 受保护的 /api/files 需要 JWT，不能直接塞进 el-image；统一带 Token 拉取为 Blob URL 后再渲染与预览
const momentImageMap = reactive<Record<string, string>>({})
let momentObjectUrls: string[] = []
let teachingHubUnmounted = false
function previewImages(row: TeachingMomentRow): string[] {
  return parseImages(row.imageUrls).map((url) => momentImageMap[url]).filter((url): url is string => !!url)
}
async function fetchProtectedImageBlobUrl(url: string): Promise<string> {
  const token = localStorage.getItem('token') || ''
  const response = await axios.get(normalizeProtectedFileUrl(url), {
    responseType: 'blob',
    timeout: 30000,
    headers: token ? { Authorization: `Bearer ${token}` } : {}
  })
  const blob: Blob = response.data
  if (blob && blob.type && blob.type.includes('application/json')) return ''
  return URL.createObjectURL(blob)
}
async function loadMomentImages() {
  const urls = Array.from(new Set(moments.value.flatMap((row) => parseImages(row.imageUrls))))
  const missing = urls.filter((url) => !momentImageMap[url])
  if (missing.length) {
    const loaded = await Promise.all(missing.map(async (url) => {
      try {
        const blobUrl = await fetchProtectedImageBlobUrl(url)
        return blobUrl ? { url, blobUrl } : null
      } catch { return null /* 单张加载失败不阻塞列表 */ }
    }))
    if (teachingHubUnmounted) {
      loaded.forEach((item) => { if (item) URL.revokeObjectURL(item.blobUrl) })
      return
    }
    loaded.forEach((item) => {
      if (!item) return
      // 同一 url 可能被并发批次写入，只保留一份引用，避免重复与泄漏
      const existing = momentImageMap[item.url]
      if (existing) {
        URL.revokeObjectURL(item.blobUrl)
        return
      }
      momentImageMap[item.url] = item.blobUrl
      momentObjectUrls.push(item.blobUrl)
    })
  }
  if (teachingHubUnmounted) return
  const keep = new Set(urls)
  for (const key of Object.keys(momentImageMap)) {
    if (!keep.has(key)) {
      URL.revokeObjectURL(momentImageMap[key])
      momentObjectUrls = momentObjectUrls.filter((url) => url !== momentImageMap[key])
      delete momentImageMap[key]
    }
  }
}
onBeforeUnmount(() => {
  teachingHubUnmounted = true
  momentObjectUrls.forEach((url) => URL.revokeObjectURL(url))
  momentObjectUrls = []
  Object.keys(momentImageMap).forEach((key) => delete momentImageMap[key])
})
async function hideMoment(row: TeachingMomentRow) {
  try { await ElMessageBox.confirm('确定下架该课堂瞬间？家长端将不再可见。', '提示', { type: 'warning' }) } catch { return }
  try {
    await teachingHubApi.hideMoment(row.id!)
    ElMessage.success('已下架')
    loadMoments()
  } catch (e) { showError(e, '下架失败') }
}

async function loadReports() {
  reportLoading.value = true
  try {
    const r = await teachingHubApi.growthReports({
      pageNum: reportPageNum.value, pageSize: reportPageSize.value,
      status: reportFilter.status ?? undefined,
      periodType: reportFilter.periodType ?? undefined,
      keyword: reportFilter.keyword || undefined,
    })
    reports.value = r.data?.records || []
    reportTotal.value = r.data?.total || 0
    clearReportSelection()
  } catch (e) { showError(e, '成长报告加载失败') } finally { reportLoading.value = false }
}
function searchReports() { reportPageNum.value = 1; loadReports() }

onMounted(() => { loadOptions(); loadHomeworks(); loadMoments(); loadReports() })
</script>

<style scoped>
.filter-bar { display: flex; gap: 8px; flex-wrap: wrap; margin-bottom: 12px; }
.moment-images { display: flex; gap: 4px; flex-wrap: wrap; }
.moment-img { width: 40px; height: 40px; border-radius: 4px; }
</style>
