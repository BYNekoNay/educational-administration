<template>
  <div>
    <div class="page-header">
      <h3>排课管理</h3>
      <ExportButton url="/export/schedules" :params="exportParams" label="导出课表" />
    </div>

    <el-tabs v-model="activeTab">
      <el-tab-pane label="课次管理" name="lessons">
        <div style="margin-bottom:12px;display:flex;gap:8px;align-items:center;flex-wrap:wrap">
          <el-button type="warning" @click="autoVisible = true">智能排课</el-button>
          <el-button type="success" @click="showBatchDialog">批量排课</el-button>
          <el-button @click="importVisible = true">批量导入</el-button>
          <el-button type="primary" @click="openDialog(null)">新增课次</el-button>
        </div>
    <div style="margin-bottom:12px;display:flex;gap:8px;flex-wrap:wrap;align-items:center">
      <el-input v-model="keyword" placeholder="搜索班级/教师/教室" clearable style="width:220px" @keyup.enter="handleSearch" />
      <el-date-picker
        v-model="dateRange"
        type="daterange"
        value-format="YYYY-MM-DD"
        range-separator="至"
        start-placeholder="开始日期"
        end-placeholder="结束日期"
        style="width:260px"
        @change="handleSearch"
      />
      <el-select v-model="teacherFilter" placeholder="全部教师" clearable filterable style="width:150px" @change="handleSearch">
        <el-option v-for="t in teacherList" :key="t.id" :label="t.realName || t.username" :value="t.id" />
      </el-select>
      <el-select v-model="classFilter" placeholder="全部班级" clearable filterable style="width:170px" @change="handleSearch">
        <el-option v-for="c in classList" :key="c.id" :label="c.className" :value="c.id" />
      </el-select>
      <el-select v-model="statusFilter" placeholder="全部状态" clearable style="width:120px" @change="handleSearch">
        <el-option :value="1" label="待上课" />
        <el-option :value="2" label="已完成" />
        <el-option :value="3" label="已取消" />
        <el-option :value="4" label="已调课" />
      </el-select>
      <el-button type="primary" @click="handleSearch">搜索</el-button>
      <el-button @click="resetSearch">重置</el-button>
    </div>
    <el-table :data="tableData" v-loading="loading" border stripe @sort-change="handleSortChange"
              :row-class-name="rowClassName">
      <el-table-column prop="id" label="ID" width="60" sortable="custom" />
      <el-table-column prop="className" label="班级" min-width="140" />
      <el-table-column prop="teacherName" label="教师" min-width="110">
        <template #default="{ row }">
          <span>{{ row.teacherName || '-' }}</span>
          <el-tag v-if="row.sourceLessonId" size="small" type="success" style="margin-left:6px">代课</el-tag>
        </template>
      </el-table-column>
      <el-table-column prop="classroomName" label="教室" min-width="100" />
      <el-table-column prop="lessonDate" label="日期" width="110" sortable="custom" />
      <el-table-column prop="startTime" label="开始" width="100" sortable="custom">
        <template #default="{ row }">{{ row.startTime?.slice(0, 5) || '-' }}</template>
      </el-table-column>
      <el-table-column prop="endTime" label="结束" width="100">
        <template #default="{ row }">{{ row.endTime?.slice(0, 5) || '-' }}</template>
      </el-table-column>
      <el-table-column prop="status" label="状态" width="120" sortable="custom">
        <template #default="{ row }">
          <el-tag v-if="row.status===1" type="warning">待上课</el-tag>
          <el-tag v-else-if="row.status===2" type="success">已完成</el-tag>
          <el-tag v-if="row.status===2 && row.attendancePending===1" type="warning" size="small" style="margin-left:4px">待补录</el-tag>
          <el-tag v-else-if="row.status===3" type="info">已取消</el-tag>
          <template v-else-if="row.status===4">
            <el-tag type="danger">已调课</el-tag>
            <el-tag v-if="replacedLessonIds.has(row.id)" type="info" size="small" style="margin-left:4px">已代课替换</el-tag>
          </template>
        </template>
      </el-table-column>
      <el-table-column label="操作" width="300" fixed="right">
        <template #default="{ row }">
          <div style="display: flex; gap: 4px; white-space: nowrap; align-items: center">
            <el-tooltip :content="row.status !== 1 ? '仅待上课课次可编辑' : ''" :disabled="row.status === 1">
              <el-button size="small" :disabled="row.status !== 1" @click="openDialog(row)">编辑</el-button>
            </el-tooltip>
            <el-tooltip :content="row.status !== 1 ? '仅待上课课次可结课' : ''" :disabled="row.status === 1">
              <el-button size="small" type="success" :disabled="row.status !== 1" @click="handleComplete(row)">结课</el-button>
            </el-tooltip>
            <el-tooltip :content="row.status !== 2 ? '仅已完成课次可撤销结课' : ''" :disabled="row.status === 2">
              <el-button size="small" type="warning" :disabled="row.status !== 2" @click="handleUncomplete(row)">撤销结课</el-button>
            </el-tooltip>
            <el-tooltip :content="row.status !== 1 ? '仅待上课课次可删除' : ''" :disabled="row.status === 1">
              <el-button size="small" type="danger" :disabled="row.status !== 1" @click="handleDelete(row)">删除</el-button>
            </el-tooltip>
          </div>
        </template>
      </el-table-column>
      <template #empty>
        <EmptyState description="暂无符合条件的课次" action-text="重置筛选" @action="resetSearch" />
      </template>
    </el-table>
    <el-pagination v-if="total > 0"
      style="margin-top:16px;justify-content:flex-end"
      v-model:current-page="pageNum" v-model:page-size="pageSize"
      :total="total" layout="sizes, total, prev, pager, next" :page-sizes="[10, 20, 50, 100]"
      @change="loadData"
    />

    <!-- 新增/编辑课次弹窗 -->
    <el-dialog :title="isEdit?'编辑课次':'新增课次'" v-model="dialogVisible" width="500px">
      <el-form ref="formRef" :model="form" :rules="rules" label-width="80px">
        <el-form-item label="班级" prop="classId">
          <el-select v-model="form.classId" placeholder="请选择班级" filterable style="width:100%">
            <el-option v-for="c in classList" :key="c.id" :label="c.className" :value="c.id" />
          </el-select>
        </el-form-item>
        <el-form-item label="教师" prop="teacherId">
          <el-select v-model="form.teacherId" placeholder="请选择教师" filterable style="width:100%">
            <el-option v-for="t in teacherList" :key="t.id" :label="t.realName || t.username" :value="t.id">
              <span>{{ t.realName || t.username }}</span>
              <el-tag v-for="sp in (t.specialties || [])" :key="sp.id"
                      size="small" type="info" style="margin-left:4px;font-size:10px">
                {{ sp.name }}
              </el-tag>
            </el-option>
          </el-select>
        </el-form-item>
        <el-form-item label="教室" prop="classroomId">
          <el-select v-model="form.classroomId" placeholder="请选择教室" filterable style="width:100%">
            <el-option v-for="r in roomList" :key="r.id" :label="r.name" :value="r.id" />
          </el-select>
        </el-form-item>
        <el-form-item label="日期" prop="lessonDate">
          <el-date-picker v-model="form.lessonDate" type="date" placeholder="选择日期" value-format="YYYY-MM-DD" style="width:100%" />
        </el-form-item>
        <el-form-item label="开始时间" prop="startTime">
          <el-time-picker v-model="form.startTime" placeholder="开始时间" value-format="HH:mm:ss" style="width:100%" />
        </el-form-item>
        <el-form-item label="结束时间" prop="endTime">
          <el-time-picker v-model="form.endTime" placeholder="结束时间" value-format="HH:mm:ss" style="width:100%" />
        </el-form-item>
        <el-form-item v-if="isEdit" label="状态">
          <span style="color:#909399;font-size:12px">状态变更请走调课/取消流程，此处不可修改</span>
        </el-form-item>
      </el-form>
      <template #footer>
        <el-button @click="dialogVisible=false">取消</el-button>
        <el-button type="primary" @click="handleSave" :loading="saving">保存</el-button>
      </template>
    </el-dialog>

    <el-dialog title="智能排课" v-model="autoVisible" width="560px">
      <el-form :model="autoForm" label-width="90px">
        <el-form-item label="班级">
          <el-select v-model="autoForm.classId" filterable style="width:100%">
            <el-option v-for="c in classList" :key="c.id" :label="c.className" :value="c.id" />
          </el-select>
        </el-form-item>
        <el-form-item label="教师">
          <el-select v-model="autoForm.teacherId" filterable style="width:100%">
            <el-option v-for="t in teacherList" :key="t.id" :label="t.realName || t.username" :value="t.id" />
          </el-select>
        </el-form-item>
        <el-form-item label="指定教室">
          <el-select v-model="autoForm.classroomId" clearable placeholder="自动选择容量合适的教室" style="width:100%">
            <el-option v-for="r in roomList" :key="r.id" :label="`${r.name}（${r.capacity}人）`" :value="r.id" />
          </el-select>
        </el-form-item>
        <el-form-item label="日期范围">
          <el-date-picker v-model="autoDateRange" type="daterange" value-format="YYYY-MM-DD" range-separator="至" start-placeholder="开始日期" end-placeholder="结束日期" style="width:100%" />
        </el-form-item>
        <el-form-item label="上课时间">
          <el-time-picker v-model="autoForm.startTime" value-format="HH:mm:ss" placeholder="开始" style="width:47%" />
          <span style="margin:0 8px">至</span>
          <el-time-picker v-model="autoForm.endTime" value-format="HH:mm:ss" placeholder="结束" style="width:47%" />
        </el-form-item>
        <el-form-item label="上课星期">
          <el-checkbox-group v-model="autoForm.weekdays">
            <el-checkbox v-for="day in weekdayOptions" :key="day.value" :value="day.value">{{ day.label }}</el-checkbox>
          </el-checkbox-group>
        </el-form-item>
        <el-form-item label="课次数量">
          <el-input-number v-model="autoForm.lessonCount" :min="1" :max="100" />
        </el-form-item>
      </el-form>
      <template #footer>
        <el-button @click="autoVisible=false">取消</el-button>
        <el-button type="primary" :loading="autoScheduling" @click="handleAutoSchedule">生成课表</el-button>
      </template>
    </el-dialog>

    <!-- 智能排课结果：逐条展示排课依据（可展开查看完整原因） -->
    <el-dialog title="智能排课结果" v-model="autoResultVisible" width="760px">
      <div v-if="autoResult" style="margin-bottom:12px">
        请求生成 <b>{{ autoResult.requestedCount }}</b> 节，实际生成
        <b style="color:#67c23a">{{ autoResult.generatedCount }}</b> 节
        <span style="color:#909399;font-size:12px;margin-left:8px">点击行首箭头可展开完整排课依据</span>
      </div>
      <el-table :data="autoResult?.items || []" border size="small" max-height="420">
        <el-table-column type="expand">
          <template #default="{ row }">
            <div class="auto-reason-detail">{{ row.reason }}</div>
          </template>
        </el-table-column>
        <el-table-column label="日期" width="110">
          <template #default="{ row }">{{ row.lesson.lessonDate }}</template>
        </el-table-column>
        <el-table-column label="时间" width="130">
          <template #default="{ row }">{{ row.lesson.startTime?.slice(0, 5) }} - {{ row.lesson.endTime?.slice(0, 5) }}</template>
        </el-table-column>
        <el-table-column label="教室" width="110">
          <template #default="{ row }">
            {{ roomList.find(r => r.id === row.lesson.classroomId)?.name || row.lesson.classroomId }}
          </template>
        </el-table-column>
        <el-table-column label="排课依据" min-width="300">
          <template #default="{ row }">
            <span class="auto-reason-text">{{ row.reason }}</span>
          </template>
        </el-table-column>
      </el-table>
      <template #footer>
        <el-button type="primary" @click="autoResultVisible = false">知道了</el-button>
      </template>
    </el-dialog>

    <!-- 批量排课弹窗 -->
    <el-dialog title="批量排课" v-model="batchVisible" width="700px">
      <div v-for="(item,idx) in batchItems" :key="idx" style="margin-bottom:12px;display:flex;gap:8px;align-items:center">
        <el-select v-model="item.classId" size="small" style="width:120px" placeholder="班级" filterable>
          <el-option v-for="c in classList" :key="c.id" :label="c.className" :value="c.id" />
        </el-select>
        <el-select v-model="item.teacherId" size="small" style="width:100px" placeholder="教师" filterable>
          <el-option v-for="t in teacherList" :key="t.id" :label="t.realName || t.username" :value="t.id" />
        </el-select>
        <el-select v-model="item.classroomId" size="small" style="width:100px" placeholder="教室" filterable>
          <el-option v-for="r in roomList" :key="r.id" :label="r.name" :value="r.id" />
        </el-select>
        <el-date-picker v-model="item.lessonDate" type="date" size="small" value-format="YYYY-MM-DD" style="width:120px" placeholder="日期" />
        <el-time-picker v-model="item.startTime" size="small" value-format="HH:mm:ss" style="width:110px" placeholder="开始" />
        <el-time-picker v-model="item.endTime" size="small" value-format="HH:mm:ss" style="width:110px" placeholder="结束" />
        <el-button size="small" type="danger" @click="batchItems.splice(idx,1)">X</el-button>
      </div>
      <el-button size="small" @click="batchItems.push({classId:null,teacherId:null,classroomId:null,lessonDate:'',startTime:'',endTime:'',status:1})">+ 添加行</el-button>
      <template #footer>
        <el-button @click="batchVisible=false">取消</el-button>
        <el-button type="primary" @click="handleBatchCreate" :loading="batching">批量创建</el-button>
      </template>
    </el-dialog>

    <!-- Excel 批量导入（逐行冲突检测，冲突行跳过并报行号） -->
    <ImportDialog
      v-model="importVisible"
      title="排课导入"
      template-url="/edu/schedules/import-template"
      import-url="/edu/schedules/import"
      success-text="排课导入完成"
      @success="loadData"
    />
      </el-tab-pane>

      <el-tab-pane label="排课时段" name="periods">
        <div style="margin-bottom:12px;display:flex;gap:8px;align-items:center">
          <span style="color:#909399;font-size:13px">时段用于周网格按节次排课；修改仅影响未来新建课次，历史课次时间不变。</span>
          <el-button v-if="canEditPeriod" type="primary" style="margin-left:auto" @click="openPeriodDialog(null)">新增时段</el-button>
        </div>
        <el-table :data="periods" v-loading="periodLoading" border stripe>
          <el-table-column prop="slotOrder" label="节次序号" width="100" />
          <el-table-column prop="name" label="时段名称" min-width="120" />
          <el-table-column prop="startTime" label="开始时间" width="120" />
          <el-table-column prop="endTime" label="结束时间" width="120" />
          <el-table-column v-if="canEditPeriod" label="操作" width="150">
            <template #default="{ row }">
              <el-button size="small" @click="openPeriodDialog(row)">编辑</el-button>
              <el-button size="small" type="danger" @click="handleDeletePeriod(row)">删除</el-button>
            </template>
          </el-table-column>
        </el-table>

        <el-dialog :title="periodIsEdit ? '编辑时段' : '新增时段'" v-model="periodDialogVisible" width="400px">
          <el-form :model="periodForm" label-width="90px">
            <el-form-item label="节次序号"><el-input-number v-model="periodForm.slotOrder" :min="1" :max="99" /></el-form-item>
            <el-form-item label="时段名称"><el-input v-model="periodForm.name" placeholder="如：第一节" /></el-form-item>
            <el-form-item label="开始时间"><el-time-picker v-model="periodForm.startTime" value-format="HH:mm:ss" style="width:100%" /></el-form-item>
            <el-form-item label="结束时间"><el-time-picker v-model="periodForm.endTime" value-format="HH:mm:ss" style="width:100%" /></el-form-item>
          </el-form>
          <template #footer>
            <el-button @click="periodDialogVisible = false">取消</el-button>
            <el-button type="primary" :loading="periodSaving" @click="handleSavePeriod">保存</el-button>
          </template>
        </el-dialog>
      </el-tab-pane>
    </el-tabs>
  </div>
</template>

<script setup lang="ts">
import { ref, reactive, computed, onMounted, nextTick } from 'vue'
import { ElMessage, ElMessageBox } from 'element-plus'
import { showError } from '@/utils/error'
import { scheduleApi, classApi, teacherApi, classroomApi, periodApi } from '@/api/edu'
import ExportButton from '@/components/ExportButton.vue'
import EmptyState from '@/components/EmptyState.vue'
import ImportDialog from './components/ImportDialog.vue'
import type { AutoScheduleResult, ClassGroup, Classroom, Period, ScheduleLesson, TeacherInfo } from '@/types'

const activeTab = ref('lessons')
const canEditPeriod = (() => {
  try {
    const raw = localStorage.getItem('userInfo')
    const info = raw ? JSON.parse(raw) : null
    return info?.roleCode === 'SUPER_ADMIN'
  } catch { return false }
})()

const loading = ref(false), saving = ref(false), batching = ref(false), autoScheduling = ref(false)
const keyword = ref(''), sortField = ref(''), sortOrder = ref('')
// 日期区间 / 教师 / 班级 / 状态筛选（后端 /edu/schedules 已支持 dateFrom/dateTo/teacherId/classId/status）
const dateRange = ref<string[] | null>([])
const teacherFilter = ref<number | undefined>(undefined)
const classFilter = ref<number | undefined>(undefined)
const statusFilter = ref<number | undefined>(undefined)
const tableData = ref<ScheduleLesson[]>([]), pageNum = ref(1), pageSize = ref(10), total = ref(0)
/** 本页已被代课子课次指向的旧课次（status=4 默认弱化展示，避免与代课新课次混淆） */
const replacedLessonIds = computed(() =>
  new Set(tableData.value.filter(r => r.sourceLessonId != null).map(r => r.sourceLessonId as number)))
function rowClassName({ row }: { row: ScheduleLesson }) {
  return row.status === 4 && row.id != null && replacedLessonIds.value.has(row.id) ? 'replaced-row' : ''
}
const dialogVisible = ref(false), batchVisible = ref(false), autoVisible = ref(false), isEdit = ref(false)
const autoResultVisible = ref(false)
const autoResult = ref<AutoScheduleResult | null>(null)
const importVisible = ref(false)
const periods = ref<Period[]>([]), periodLoading = ref(false)
const periodDialogVisible = ref(false), periodIsEdit = ref(false), periodSaving = ref(false)
const periodForm = reactive<Partial<Period>>({ id: undefined, slotOrder: 1, name: '', startTime: '', endTime: '' })
const classList = ref<ClassGroup[]>([])
const teacherList = ref<TeacherInfo[]>([])
const roomList = ref<Classroom[]>([])
const form = reactive<Partial<ScheduleLesson>>({ classId: null, teacherId: null, classroomId: null, lessonDate: '', startTime: '', endTime: '' })
const formRef = ref()
const rules = {
  classId: [{ required: true, message: '请选择班级', trigger: 'change' }],
  teacherId: [{ required: true, message: '请选择教师', trigger: 'change' }],
  classroomId: [{ required: true, message: '请选择教室', trigger: 'change' }],
  lessonDate: [{ required: true, message: '请选择日期', trigger: 'change' }],
  startTime: [{ required: true, message: '请选择开始时间', trigger: 'change' }],
  endTime: [{ required: true, message: '请选择结束时间', trigger: 'change' }],
}
const batchItems = ref<Array<Partial<ScheduleLesson>>>([{ classId: null, teacherId: null, classroomId: null, lessonDate: '', startTime: '', endTime: '', status: 1 }])
const autoDateRange = ref<string[]>([])
const autoForm = reactive({
  classId: null as number | null,
  teacherId: null as number | null,
  classroomId: null as number | null,
  startTime: '09:00:00',
  endTime: '10:00:00',
  lessonCount: 12,
  weekdays: [6] as number[],
})
const weekdayOptions = [
  { value: 1, label: '周一' }, { value: 2, label: '周二' }, { value: 3, label: '周三' },
  { value: 4, label: '周四' }, { value: 5, label: '周五' }, { value: 6, label: '周六' }, { value: 7, label: '周日' }
]

async function loadOptions() {
  try {
    const [clRes, tRes, rRes] = await Promise.all([
      classApi.list({ pageNum: 1, pageSize: 200 }),
      teacherApi.list(),
      classroomApi.list({ pageNum: 1, pageSize: 200 }),
    ])
    classList.value = clRes.data?.records || []
    if ((clRes.data?.total || 0) > classList.value.length) {
      ElMessage.warning(`班级数量超过 ${classList.value.length}，下拉仅显示前 ${classList.value.length} 个`)
    }
    teacherList.value = tRes.data || []
    // 仅保留启用中的教室：后端对停用教室排课直接 409 拒绝，下拉里展示只会误导
    const allRooms = rRes.data?.records || []
    roomList.value = allRooms.filter((r: Classroom) => r.status === 1)
    if ((rRes.data?.total || 0) > allRooms.length) {
      ElMessage.warning(`教室数量超过 ${allRooms.length}，下拉仅显示前 ${allRooms.length} 个`)
    }
  } catch (e) { showError(e, '加载排课选项失败') }
}

async function loadData() {
  loading.value = true
  try {
    const r = await scheduleApi.list({
      pageNum: pageNum.value,
      pageSize: pageSize.value,
      keyword: keyword.value || undefined,
      dateFrom: dateRange.value?.[0] || undefined,
      dateTo: dateRange.value?.[1] || undefined,
      teacherId: teacherFilter.value,
      classId: classFilter.value,
      status: statusFilter.value,
      sortField: sortField.value || undefined,
      sortOrder: sortOrder.value || undefined,
    })
    tableData.value = r.data?.records || []; total.value = r.data?.total || 0
  } catch (e) {
    showError(e, '加载课次失败')
  } finally { loading.value = false }
}

/** 导出参数：与当前筛选保持一致 */
const exportParams = computed(() => ({
  keyword: keyword.value || '',
  dateFrom: dateRange.value?.[0] || '',
  dateTo: dateRange.value?.[1] || '',
  teacherId: teacherFilter.value ?? '',
  classId: classFilter.value ?? '',
  status: statusFilter.value ?? '',
}))

function handleSearch() { pageNum.value = 1; loadData() }
function resetSearch() {
  keyword.value = ''
  dateRange.value = []
  teacherFilter.value = undefined
  classFilter.value = undefined
  statusFilter.value = undefined
  sortField.value = ''
  sortOrder.value = ''
  pageNum.value = 1
  loadData()
}
function handleSortChange({ prop, order }: { prop: string; order: string | null }) {
  sortField.value = order ? prop : ''
  sortOrder.value = order === 'ascending' ? 'asc' : order === 'descending' ? 'desc' : ''
  pageNum.value = 1; loadData()
}

function openDialog(row: ScheduleLesson | null) {
  isEdit.value = !!row
  if (row) {
    form.id = row.id
    form.classId = row.classId
    form.teacherId = row.teacherId
    form.classroomId = row.classroomId
    form.lessonDate = row.lessonDate
    form.startTime = row.startTime
    form.endTime = row.endTime
  } else {
    form.id = undefined
    form.classId = null
    form.teacherId = null
    form.classroomId = null
    form.lessonDate = ''
    form.startTime = ''
    form.endTime = ''
  }
  dialogVisible.value = true
  nextTick(() => formRef.value?.clearValidate?.())
}

async function handleSave() {
  const valid = await formRef.value?.validate().catch(() => false)
  if (!valid) { ElMessage.warning('请完整填写班级、教师、教室与时间'); return }
  if (!form.startTime || !form.endTime) { ElMessage.warning('请选择开始与结束时间'); return }
  if (form.endTime <= form.startTime) { ElMessage.warning('结束时间必须晚于开始时间'); return }
  saving.value = true
  try {
    // 后端新增强制 status=1、更新明确不接受客户端 status（状态变更走调课/取消流程），故不传 status
    const payload = {
      classId: form.classId ?? undefined,
      teacherId: form.teacherId ?? undefined,
      classroomId: form.classroomId ?? undefined,
      lessonDate: form.lessonDate || undefined,
      startTime: form.startTime || undefined,
      endTime: form.endTime || undefined,
    }
    if (isEdit.value) {
      // 编辑态必然有 id
      await scheduleApi.update(form.id!, payload)
      ElMessage.success('已更新')
    } else {
      await scheduleApi.create(payload)
      ElMessage.success('已创建')
    }
    dialogVisible.value = false
    loadData()
  } catch (e) {
    showError(e, isEdit.value ? '更新失败' : '创建失败')
  } finally { saving.value = false }
}

async function handleComplete(row: ScheduleLesson) {
  try {
    await ElMessageBox.confirm('确认该课次已完成？结课后将计入教师薪资与课时统计。', '确认结课', { type: 'warning' })
  } catch { return }
  try {
    await scheduleApi.complete(row.id!)
    ElMessage.success('已确认结课')
    loadData()
  } catch (e) {
    showError(e, '结课失败')
  }
}

/** 撤销结课：二次确认 + 必填原因；薪资已确认/发放时后端会拒绝并给出提示 */
async function handleUncomplete(row: ScheduleLesson) {
  try {
    const { value } = await ElMessageBox.prompt(
      '撤销后课次回到待上课，可重新录入考勤；若该月薪资已确认或已发放将无法撤销。请填写撤销原因：',
      '撤销结课',
      {
        inputPlaceholder: '请输入撤销原因（必填）',
        inputValidator: (v: string) => (v && v.trim() ? true : '撤销原因不能为空'),
        confirmButtonText: '确认撤销',
        cancelButtonText: '取消',
        type: 'warning',
      },
    )
    await scheduleApi.uncomplete(row.id!, value.trim())
    ElMessage.success('已撤销结课')
    loadData()
  } catch (e) {
    if (e === 'cancel' || e === 'close') return
    showError(e, '撤销结课失败')
  }
}

async function handleDelete(row: ScheduleLesson) {
  try {
    await ElMessageBox.confirm('确定删除？', '提示', { type: 'warning' })
  } catch { return } // 用户取消
  try {
    await scheduleApi.delete(row.id!)
    ElMessage.success('已删除')
    // 删掉末页最后一条时回退一页，否则会停在空白的末页
    if (tableData.value.length === 1 && pageNum.value > 1) pageNum.value -= 1
    loadData()
  } catch (e) {
    showError(e, '删除失败')
  }
}

function showBatchDialog() {
  batchItems.value = [{ classId: null, teacherId: null, classroomId: null, lessonDate: '', startTime: '', endTime: '', status: 1 }]
  batchVisible.value = true
}

async function handleBatchCreate() {
  if (batching.value) return
  if (!batchItems.value.length) { ElMessage.warning('请至少添加一行排课'); return }
  const invalidIdx = batchItems.value.findIndex(it =>
    !it.classId || !it.teacherId || !it.classroomId || !it.lessonDate || !it.startTime || !it.endTime)
  if (invalidIdx >= 0) { ElMessage.warning(`第 ${invalidIdx + 1} 行请完整填写班级、教师、教室、日期与起止时间`); return }
  const badTimeIdx = batchItems.value.findIndex(it => String(it.endTime || '') <= String(it.startTime || ''))
  if (badTimeIdx >= 0) { ElMessage.warning(`第 ${badTimeIdx + 1} 行结束时间必须晚于开始时间`); return }
  batching.value = true
  try {
    await scheduleApi.batchCreate(batchItems.value)
    ElMessage.success('批量排课成功')
    batchVisible.value = false
    loadData()
  } catch (e) {
    showError(e, '批量排课失败')
  } finally { batching.value = false }
}

async function handleAutoSchedule() {
  if (autoScheduling.value) return
  if (!autoForm.classId || !autoForm.teacherId || !autoDateRange.value || autoDateRange.value.length !== 2) {
    ElMessage.warning('请选择班级、教师和日期范围')
    return
  }
  if (!autoForm.startTime || !autoForm.endTime) {
    ElMessage.warning('请选择上课开始与结束时间')
    return
  }
  if (autoForm.endTime <= autoForm.startTime) {
    ElMessage.warning('结束时间必须晚于开始时间')
    return
  }
  if (!autoForm.weekdays || autoForm.weekdays.length === 0) {
    ElMessage.warning('请至少选择一个上课星期')
    return
  }
  const autoRange = autoDateRange.value
  autoScheduling.value = true
  try {
    // classId/teacherId 已由上方必选校验保证非空，显式取值为满足接口类型
    const res = await scheduleApi.autoSchedule({
      ...autoForm,
      classId: autoForm.classId,
      teacherId: autoForm.teacherId,
      startDate: autoRange[0],
      endDate: autoRange[1]
    })
    autoResult.value = res.data || null
    autoVisible.value = false
    autoResultVisible.value = true
    ElMessage.success(`智能排课完成，共生成 ${res.data?.generatedCount ?? 0} 节`)
    loadData()
  } catch (e) {
    showError(e, '智能排课失败')
  } finally {
    autoScheduling.value = false
  }
}

async function loadPeriods() {
  periodLoading.value = true
  try {
    const r = await periodApi.list()
    periods.value = r.data || []
  } catch (e) { showError(e, '加载排课时段失败') } finally { periodLoading.value = false }
}

function openPeriodDialog(row: Period | null) {
  periodIsEdit.value = !!row
  if (row) Object.assign(periodForm, row)
  else Object.assign(periodForm, { id: undefined, slotOrder: (periods.value.length || 0) + 1, name: '', startTime: '', endTime: '' })
  periodDialogVisible.value = true
}

async function handleSavePeriod() {
  if (!periodForm.slotOrder) { ElMessage.warning('请填写节次序号'); return }
  if (!periodForm.name || !periodForm.name.trim()) { ElMessage.warning('请填写时段名称'); return }
  const start = periodForm.startTime
  const end = periodForm.endTime
  if (!start || !end) { ElMessage.warning('请选择开始/结束时间'); return }
  if (end <= start) { ElMessage.warning('结束时间必须晚于开始时间'); return }
  periodSaving.value = true
  try {
    if (periodIsEdit.value) {
      await periodApi.update(periodForm.id!, periodForm)
      ElMessage.success('已更新；仅影响未来新建课次，历史课次时间不变')
    } else {
      await periodApi.create(periodForm)
      ElMessage.success('已新增时段')
    }
    periodDialogVisible.value = false
    loadPeriods()
  } catch (e) { showError(e, periodIsEdit.value ? '更新时段失败' : '新增时段失败') } finally { periodSaving.value = false }
}

async function handleDeletePeriod(row: Period) {
  try { await ElMessageBox.confirm(`确定删除「${row.name}」？被课次引用的时段不可删除。`, '提示', { type: 'warning' }) } catch { return }
  try {
    await periodApi.delete(row.id!)
    ElMessage.success('已删除时段')
    loadPeriods()
  } catch (e) { showError(e, '删除时段失败') }
}

onMounted(() => { loadOptions(); loadData(); loadPeriods() })
</script>

<style scoped>
/* 已被代课新课次替换的旧课次：默认弱化，避免教务把 status=4 的旧课次当作有效排课 */
:deep(.replaced-row) {
  opacity: 0.55;
}
:deep(.replaced-row td) {
  background: var(--neutral-50, #fafafa) !important;
}
.auto-reason-detail {
  padding: 8px 12px;
  color: #606266;
  font-size: 13px;
  line-height: 1.6;
  background: #fafafa;
  border-radius: 4px;
}
.auto-reason-text {
  display: block;
  color: #606266;
  font-size: 12px;
  line-height: 1.5;
  white-space: normal;
  word-break: break-all;
}
</style>
