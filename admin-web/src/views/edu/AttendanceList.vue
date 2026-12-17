<template>
  <div>
    <el-tabs v-model="activeTab" type="border-card">
      <!-- 考勤管理 tab -->
      <el-tab-pane label="考勤管理" name="attendance">
        <div class="page-header">
          <h3>考勤管理</h3>
          <el-button type="primary" @click="showAddDialog" :icon="Plus">新增考勤</el-button>
        </div>
        <div style="margin-bottom:12px;display:flex;gap:8px">
          <el-input v-model="keyword" placeholder="在当前页筛选学员或课次" clearable style="width:260px" />
        </div>
        <BatchActionBar :count="selectedCount" @clear="clear">
          <template v-if="canExport">
            <el-button type="primary" size="small" @click="exportSelected">导出选中</el-button>
          </template>
        </BatchActionBar>
        <el-table
          :ref="setTableRef"
          :data="filteredData"
          row-key="id"
          border
          stripe
          v-loading="loading"
          @sort-change="handleSortChange"
          @selection-change="handleSelectionChange"
        >
          <el-table-column type="selection" width="44" />
          <el-table-column prop="id" label="ID" width="70" sortable="custom" />
          <el-table-column prop="lessonInfo" label="课次信息" min-width="200" />
          <el-table-column prop="studentName" label="学员" min-width="80" />
          <el-table-column prop="status" label="考勤状态" width="100" sortable="custom">
            <template #default="{ row }">
              <el-tag :type="statusType(row.status)">{{ statusText(row.status) }}</el-tag>
            </template>
          </el-table-column>
          <el-table-column prop="deductLessons" label="扣课时" width="80" />
          <el-table-column prop="checkTime" label="考勤时间" width="170" sortable="custom" />
          <el-table-column prop="remark" label="备注" min-width="120" />
          <el-table-column label="操作" width="110" fixed="right">
            <template #default="{ row }">
              <el-button link type="primary" @click="showParentContact(row)">联系家长</el-button>
            </template>
          </el-table-column>
        </el-table>
        <el-pagination
          v-model:current-page="pageNum" :total="total" v-model:page-size="pageSize"
          layout="sizes, total, prev, pager, next" :page-sizes="[10, 20, 50, 100]"
          @current-change="loadData" @size-change="handleSizeChange" style="margin-top:16px"
        />
      </el-tab-pane>

      <!-- 请假审核 tab -->
      <el-tab-pane label="请假审核" name="leaveAudit">
        <div class="page-header">
          <h3>请假审核</h3>
        </div>
        <el-table :data="leaveList" border stripe v-loading="leaveLoading">
          <el-table-column prop="studentName" label="学生" min-width="100" />
          <el-table-column prop="lessonDate" label="请假日期" min-width="120">
            <template #default="{ row }">{{ row.lessonDate || '-' }}</template>
          </el-table-column>
          <el-table-column prop="reason" label="请假原因" min-width="180" show-overflow-tooltip />
          <el-table-column prop="status" label="状态" width="100">
            <template #default="{ row }">
              <el-tag :type="leaveStatusType(row.status)">{{ leaveStatusText(row.status) }}</el-tag>
            </template>
          </el-table-column>
          <el-table-column label="操作" width="300" fixed="right">
            <template #default="{ row }">
              <div style="display: flex; gap: 4px; white-space: nowrap; align-items: center">
                <template v-if="row.status === 1">
                  <el-button type="success" size="small" @click="handleApprove(row)">通过</el-button>
                  <el-button type="danger" size="small" @click="showRejectDialog(row)">拒绝</el-button>
                </template>
                <!-- 已批准请假：安排补课 + 撤销审批（恢复考勤为未录、扣回已回冲课时） -->
                <template v-else-if="row.status === 2">
                  <el-button type="primary" size="small" @click="openMakeupDialog(row)">安排补课</el-button>
                  <el-button type="warning" size="small" @click="handleRevokeLeave(row)">撤销审批</el-button>
                </template>
                <span v-else-if="row.status === 4" style="color: #999; font-size: 13px">家长已撤回</span>
                <span v-else-if="row.status === 5" style="color: #999; font-size: 13px">已失效</span>
                <span v-else style="color: #999; font-size: 13px">已拒绝</span>
              </div>
            </template>
          </el-table-column>
        </el-table>
        <el-pagination
          v-model:current-page="leavePageNum" :total="leaveTotal" v-model:page-size="leavePageSize"
          layout="sizes, total, prev, pager, next" :page-sizes="[10, 20, 50, 100]"
          @current-change="loadLeaveData" @size-change="handleLeaveSizeChange" style="margin-top:16px"
        />
      </el-tab-pane>

      <!-- 补课管理 tab（V18） -->
      <el-tab-pane label="补课管理" name="makeup">
        <div class="page-header">
          <h3>补课管理</h3>
          <el-button @click="loadMakeups">刷新</el-button>
        </div>
        <div style="margin-bottom:12px;display:flex;gap:8px;align-items:center">
          <el-select v-model="makeupStatusFilter" placeholder="全部状态" clearable style="width:160px" @change="handleMakeupFilterChange">
            <el-option :value="0" label="待补课" />
            <el-option :value="1" label="已完成" />
            <el-option :value="2" label="已取消" />
          </el-select>
        </div>
        <el-table :data="makeups" border stripe v-loading="makeupLoading">
          <el-table-column prop="id" label="ID" width="60" />
          <el-table-column prop="studentName" label="学员" min-width="90" />
          <el-table-column prop="courseName" label="课程" min-width="110" show-overflow-tooltip />
          <el-table-column label="补课时间" min-width="170">
            <template #default="{ row }">
              {{ row.targetDate || '-' }} {{ hhmm(row.startTime) }}<template v-if="row.endTime">-{{ hhmm(row.endTime) }}</template>
            </template>
          </el-table-column>
          <el-table-column prop="className" label="班级" min-width="110" show-overflow-tooltip />
          <el-table-column prop="teacherName" label="教师" width="90" />
          <el-table-column prop="classroomName" label="教室" width="90" />
          <el-table-column label="状态" width="90">
            <template #default="{ row }">
              <el-tag :type="row.status === 0 ? 'warning' : row.status === 1 ? 'success' : 'info'" size="small">
                {{ row.status === 0 ? '待补课' : row.status === 1 ? '已完成' : '已取消' }}
              </el-tag>
            </template>
          </el-table-column>
          <el-table-column label="操作" width="150" fixed="right">
            <template #default="{ row }">
              <template v-if="row.status === 0">
                <el-button type="success" size="small" @click="handleMakeupComplete(row)">完成</el-button>
                <el-button type="danger" size="small" @click="handleMakeupCancel(row)">取消</el-button>
              </template>
              <template v-else-if="row.status === 1">
                <el-button type="warning" size="small" @click="handleMakeupUncomplete(row)">撤销完成</el-button>
              </template>
              <span v-else style="color: #999; font-size: 13px">-</span>
            </template>
          </el-table-column>
        </el-table>
        <el-pagination
          v-model:current-page="makeupPageNum" :total="makeupTotal" v-model:page-size="makeupPageSize"
          layout="sizes, total, prev, pager, next" :page-sizes="[10, 20, 50, 100]"
          @current-change="loadMakeups" @size-change="handleMakeupSizeChange" style="margin-top:16px"
        />
      </el-tab-pane>
    </el-tabs>

    <!-- 安排补课弹窗（V18）：候选课次选择 -->
    <el-dialog title="安排补课" v-model="makeupDialogVisible" width="640px">
      <el-descriptions :column="2" border size="small" style="margin-bottom: 12px">
        <el-descriptions-item label="学员">{{ makeupLeave?.studentName || '-' }}</el-descriptions-item>
        <el-descriptions-item label="请假日期">{{ makeupLeave?.lessonDate || '-' }}</el-descriptions-item>
        <el-descriptions-item label="原因" :span="2">{{ makeupLeave?.reason || '-' }}</el-descriptions-item>
      </el-descriptions>
      <div v-if="makeupCandidatesLoading" v-loading="true" style="min-height:120px"></div>
      <template v-else-if="makeupCandidates.length === 0">
        <el-empty description="该课程暂无未来可插班课次" :image-size="80" />
      </template>
      <template v-else>
        <el-table
          :data="makeupCandidates" size="small" border highlight-current-row
          @current-change="makeupTarget = $event" style="width:100%"
        >
          <el-table-column label="补课日期" width="110">
            <template #default="{ row }">{{ row.targetDate }}</template>
          </el-table-column>
          <el-table-column label="时段" width="130">
            <template #default="{ row }">{{ hhmm(row.startTime) }}-{{ hhmm(row.endTime) }}</template>
          </el-table-column>
          <el-table-column prop="className" label="班级" min-width="130" show-overflow-tooltip />
          <el-table-column prop="teacherName" label="教师" width="90" />
          <el-table-column prop="classroomName" label="教室" width="90" />
        </el-table>
        <el-input v-model="makeupRemark" placeholder="备注（选填）" maxlength="255" style="margin-top: 10px" />
      </template>
      <template #footer>
        <el-button @click="makeupDialogVisible = false">取消</el-button>
        <el-button type="primary" :disabled="!makeupTarget" :loading="makeupSaving" @click="handleCreateMakeup">
          确认安排
        </el-button>
      </template>
    </el-dialog>

    <!-- 联系家长：管理端按学员读取绑定家长姓名与电话 -->
    <el-dialog v-model="contactVisible" title="联系家长" width="420px" destroy-on-close>
      <div v-loading="contactLoading">
        <el-descriptions :column="1" border size="small" style="margin-bottom: 12px">
          <el-descriptions-item label="学员">{{ contactStudent?.studentName || '-' }}</el-descriptions-item>
          <el-descriptions-item label="课次">{{ contactStudent?.lessonInfo || '-' }}</el-descriptions-item>
        </el-descriptions>
        <el-empty v-if="!contactLoading && contactParents.length === 0" description="该学员暂未绑定家长联系方式" :image-size="70" />
        <div v-else>
          <div v-for="p in contactParents" :key="p.parentUserId" class="contact-row">
            <span class="contact-name">
              {{ p.realName || p.username || '家长' }}<span v-if="p.relation" class="contact-relation">（{{ p.relation }}）</span>
            </span>
            <span class="contact-phone">{{ p.phone || '未留电话' }}</span>
          </div>
        </div>
      </div>
    </el-dialog>

    <!-- 新增考勤弹窗 -->
    <el-dialog v-model="dialogVisible" title="新增考勤记录" width="500px">
      <el-form :model="form" label-width="80px">
        <el-form-item label="课次">
          <!-- 后端仅允许 status 1/2（待上课/已完成）课次考勤，其余状态直接 409，故下拉只列可选课次 -->
          <el-select v-model="form.lessonId" placeholder="请选择课次" filterable style="width:100%">
            <el-option
              v-for="s in lessonOptions"
              :key="s.id"
              :label="scheduleOptionLabel(s)"
              :value="s.id"
            />
          </el-select>
        </el-form-item>
        <el-form-item label="学员">
          <el-select v-model="form.studentId" placeholder="请选择学员" filterable style="width:100%">
            <el-option v-for="st in studentList" :key="st.id" :label="st.name" :value="st.id" />
          </el-select>
        </el-form-item>
        <el-form-item label="考勤状态">
          <el-select v-model="form.status" style="width:100%">
            <el-option :value="1" label="到课" />
            <el-option :value="2" label="迟到" />
            <el-option :value="3" label="请假" />
            <el-option :value="4" label="缺勤" />
          </el-select>
        </el-form-item>
        <el-form-item label="扣课时">
          <!-- 扣减口径由服务端强制（到课/迟到扣 1，请假/缺勤不扣），前端仅展示规则，不再提供编辑 -->
          <span class="deduct-rule">到课/迟到扣 1 课时；请假/缺勤不扣</span>
        </el-form-item>
        <el-form-item label="备注">
          <el-input v-model="form.remark" />
        </el-form-item>
      </el-form>
      <template #footer>
        <el-button @click="dialogVisible = false">取消</el-button>
        <el-button type="primary" @click="handleSubmit" :loading="submitting">提交</el-button>
      </template>
    </el-dialog>

    <!-- 拒绝请假弹窗 -->
    <el-dialog v-model="rejectDialogVisible" title="拒绝请假" width="420px">
      <el-form label-width="80px">
        <el-form-item label="拒绝原因">
          <el-input
            v-model="rejectRemark"
            type="textarea"
            :rows="3"
            placeholder="请输入拒绝原因（可选）"
          />
        </el-form-item>
      </el-form>
      <template #footer>
        <el-button @click="rejectDialogVisible = false">取消</el-button>
        <el-button type="danger" :loading="rejecting" :disabled="rejecting" @click="handleReject">确认拒绝</el-button>
      </template>
    </el-dialog>
  </div>
</template>

<script setup lang="ts">
import { ref, computed, onMounted, watch } from 'vue'
import { useRoute } from 'vue-router'
import { Plus } from '@element-plus/icons-vue'
import { attendanceApi, scheduleApi, studentApi, leaveRequestApi, classApi, makeupApi } from '@/api/edu'

// V53：useRoute() 必须在 setup 顶层读取；放在 onMounted 里时组件实例已失活，恒定返回 undefined
const route = useRoute()
import { showError } from '@/utils/error'
import { ElMessage, ElMessageBox } from 'element-plus'
import { useAuthStore } from '@/stores/auth'
import BatchActionBar from '@/components/BatchActionBar.vue'
import { useTableSelection } from '@/composables/useTableSelection'
import { exportCsv } from '@/utils/csv'
import { hhmm } from '@/utils/date'
import type { Attendance, ClassStudent, LeaveRequest, ParentBinding, ScheduleLesson, Student } from '@/types'

// ─── 考勤管理 ───
const activeTab = ref('attendance')
const tableData = ref<Attendance[]>([])
const loading = ref(false)
const keyword = ref(''), sortField = ref(''), sortOrder = ref('')
const filteredData = computed(() => {
  if (!keyword.value) return tableData.value
  const kw = keyword.value.toLowerCase()
  return tableData.value.filter((r: Attendance) =>
    (r.studentName && String(r.studentName).toLowerCase().includes(kw)) ||
    (r.lessonInfo && String(r.lessonInfo).toLowerCase().includes(kw))
  )
})
const pageNum = ref(1)
const pageSize = ref(10)
const total = ref(0)

// ---- 批量选择（无批量写接口，仅提供选中导出） ----
const canExport = computed(() => {
  try { return useAuthStore().canWrite('menu:attendance') } catch { return false }
})
const {
  selectedRows,
  selectedCount,
  handleSelectionChange,
  setTableRef,
  clear,
} = useTableSelection<Attendance>()

function exportSelected() {
  if (!canExport.value) return
  if (selectedRows.value.length === 0) {
    ElMessage.warning('请先选择要导出的考勤记录')
    return
  }
  exportCsv(`考勤记录_${new Date().toISOString().slice(0, 10)}.csv`, selectedRows.value, [
    { label: 'ID', value: (r) => r.id },
    { label: '课次信息', value: (r) => r.lessonInfo },
    { label: '学员', value: (r) => r.studentName },
    { label: '考勤状态', value: (r) => statusText(Number(r.status)) },
    { label: '扣课时', value: (r) => r.deductLessons },
    { label: '考勤时间', value: (r) => r.checkTime },
    { label: '备注', value: (r) => r.remark },
  ])
  ElMessage.success(`已导出 ${selectedRows.value.length} 条`)
}
const dialogVisible = ref(false)
// 提交防重锁：涉课时扣减，进行中禁止重复提交
const submitting = ref(false)
const scheduleList = ref<ScheduleLesson[]>([])
const studentList = ref<Student[]>([])
const allStudents = ref<Student[]>([])
const form = ref({ lessonId: null as number | null, studentId: null as number | null, status: 1, remark: '' })

// ─── 联系家长 ───
const contactVisible = ref(false)
const contactLoading = ref(false)
const contactStudent = ref<Attendance | null>(null)
const contactParents = ref<ParentBinding[]>([])

async function showParentContact(row: Attendance) {
  contactStudent.value = row
  contactParents.value = []
  contactVisible.value = true
  if (!row.studentId) return
  contactLoading.value = true
  try {
    const res = await studentApi.listParents(row.studentId)
    contactParents.value = res.data || []
  } catch (e) {
    showError(e, '加载家长联系方式失败')
  } finally {
    contactLoading.value = false
  }
}

function statusType(s: number) { return s === 1 ? 'success' : s === 2 ? 'warning' : s === 3 ? 'info' : 'danger' }
function statusText(s: number) { return { 1: '到课', 2: '迟到', 3: '请假', 4: '缺勤', 5: '已作废' }[s] || s }

function scheduleOptionLabel(s: ScheduleLesson): string {
  const cn = s.className || ''
  const date = s.lessonDate || ''
  const st = s.startTime || ''
  const status = Number(s.status) === 2 ? ' [已完成]' : ''
  return `${cn} ${date} ${st}${status}`.trim()
}

// 仅待上课(1)/已完成(2)课次可考勤（其余状态后端 409 拒绝），下拉只列可选课次
const lessonOptions = computed(() => (scheduleList.value || []).filter((s: ScheduleLesson) => Number(s.status) === 1 || Number(s.status) === 2))

// 选定课次后将学员下拉收窄为该班级在读学员（后端校验学员班级归属，跨班学员会 409）；加载失败保留全量兜底
watch(() => form.value.lessonId, async (lid) => {
  if (!lid) return
  const lesson = (scheduleList.value || []).find((s: ScheduleLesson) => s.id === lid)
  if (!lesson?.classId) return
  try {
    const res = await classApi.students(lesson.classId, { pageSize: 100 })
    const records = res.data?.records || []
    if (records.length > 0) {
      studentList.value = records.map((cs: ClassStudent) => ({ id: cs.studentId, name: cs.studentName || `学员${cs.studentId}` }))
    }
  } catch { /* 保持全量学员列表兜底 */ }
})

async function loadOptions() {
  try {
    const [sRes, stRes] = await Promise.all([
      scheduleApi.list({ pageNum: 1, pageSize: 200 }),
      studentApi.list({ pageNum: 1, pageSize: 100 }),
    ])
    scheduleList.value = sRes.data?.records || []
    studentList.value = stRes.data?.records || []
    allStudents.value = studentList.value
  } catch { /* ignore */ }
}

async function loadData() {
  loading.value = true
  try {
    const r = await attendanceApi.list({ pageNum: pageNum.value, pageSize: pageSize.value, sortField: sortField.value || undefined, sortOrder: sortOrder.value || undefined })
    tableData.value = r.data.records
    total.value = r.data.total
    clear()
  } catch (e) { showError(e, '加载考勤数据失败') }
  finally { loading.value = false }
}

function handleSizeChange() {
  pageNum.value = 1
  loadData()
}

function handleSortChange({ prop, order }: { prop: string; order: string | null }) {
  sortField.value = order ? prop : ''
  sortOrder.value = order === 'ascending' ? 'asc' : order === 'descending' ? 'desc' : ''
  pageNum.value = 1; loadData()
}

function showAddDialog() {
  form.value = { lessonId: null, studentId: null, status: 1, remark: '' }
  studentList.value = allStudents.value
  dialogVisible.value = true
  // 确保下拉数据已加载
  if (scheduleList.value.length === 0) loadOptions()
}

/**
 * 薪资页「去补录」入口：带 ?lessonId= 跳转时直接打开新增考勤弹窗并预选课次。
 * 历史课次可能不在首页下拉里，先按 id 补齐选项。
 */
async function openAddDialogForLesson(lessonId: number) {
  if (!scheduleList.value.some((s) => s.id === lessonId)) {
    try {
      const res = await scheduleApi.getById(lessonId)
      if (res.data) scheduleList.value.push(res.data)
    } catch {
      /* 课次不存在/无权限时保持下拉为空，用户可手动选择 */
    }
  }
  showAddDialog()
  form.value.lessonId = lessonId
}

async function handleSubmit() {
  if (submitting.value) return
  if (!form.value.lessonId) { ElMessage.warning('请选择课次'); return }
  if (!form.value.studentId) { ElMessage.warning('请选择学员'); return }
  submitting.value = true
  try {
    await attendanceApi.create(form.value)
    ElMessage.success('提交成功')
    dialogVisible.value = false
    pageNum.value = 1
    loadData()
  } catch (e) { showError(e, '提交失败') }
  finally { submitting.value = false }
}

// ─── 请假审核 ───
const leaveList = ref<LeaveRequest[]>([])
const leaveLoading = ref(false)
const leavePageNum = ref(1)
const leavePageSize = ref(10)
const leaveTotal = ref(0)
const rejectDialogVisible = ref(false)
const rejectRemark = ref('')
const rejectingRow = ref<LeaveRequest | null>(null)
// 拒绝弹窗防连点锁：审核是状态机写操作，双击会发重复请求
const rejecting = ref(false)

function leaveStatusType(s: number) {
  return s === 1 ? 'warning' : s === 2 ? 'success' : (s === 4 || s === 5) ? 'info' : 'danger'
}
function leaveStatusText(s: number) {
  return { 1: '待审核', 2: '已通过', 3: '已拒绝', 4: '已撤回', 5: '已失效' }[s] || s
}

async function loadLeaveData() {
  leaveLoading.value = true
  try {
    const r = await leaveRequestApi.list({ pageNum: leavePageNum.value, pageSize: leavePageSize.value })
    leaveList.value = r.data?.records || []
    leaveTotal.value = r.data?.total || 0
  } catch (e) { showError(e, '加载请假数据失败') }
  finally { leaveLoading.value = false }
}

function handleLeaveSizeChange() {
  leavePageNum.value = 1
  loadLeaveData()
}

async function handleApprove(row: LeaveRequest) {
  try {
    await ElMessageBox.confirm('确定通过该请假申请？', '确认', { type: 'info' })
  } catch { return }
  try {
    await leaveRequestApi.audit(row.id!, { status: 2, remark: '' })
    ElMessage.success('已通过')
    loadLeaveData()
  } catch (e) { showError(e, '审核失败') }
}

function showRejectDialog(row: LeaveRequest) {
  if (rejecting.value) return
  rejectingRow.value = row
  rejectRemark.value = ''
  rejectDialogVisible.value = true
}

async function handleReject() {
  if (!rejectingRow.value || rejecting.value) return
  rejecting.value = true
  try {
    await leaveRequestApi.audit(rejectingRow.value.id!, { status: 3, remark: rejectRemark.value })
    ElMessage.success('已拒绝')
    rejectDialogVisible.value = false
    loadLeaveData()
  } catch (e) { showError(e, '审核失败') } finally { rejecting.value = false }
}

/** 撤销请假审批：二次确认 + 必填原因；成功后考勤回到未录、课时扣回 */
async function handleRevokeLeave(row: LeaveRequest) {
  try {
    const { value } = await ElMessageBox.prompt(
      '撤销后该请假回到待审核，对应考勤恢复为未录，并扣回审批时回冲的课时。请填写撤销原因：',
      '撤销请假审批',
      {
        inputPlaceholder: '请输入撤销原因（必填）',
        inputValidator: (v: string) => (v && v.trim() ? true : '撤销原因不能为空'),
        confirmButtonText: '确认撤销',
        cancelButtonText: '取消',
        type: 'warning',
      },
    )
    await leaveRequestApi.revoke(row.id!, value.trim())
    ElMessage.success('已撤销审批')
    loadLeaveData()
  } catch (e) {
    if (e === 'cancel' || e === 'close') return
    showError(e, '撤销审批失败')
  }
}

// 切换到请假审核 tab 时自动加载数据
watch(activeTab, (val) => {
  if (val === 'leaveAudit' && leaveList.value.length === 0) {
    loadLeaveData()
  }
})

// ─── 通用 ───
// showError 统一取自 utils/error：拦截器已弹出的错误带 handled 标记，避免二次提示

onMounted(async () => {
  // 待办工作台跳转携带 ?tab=leaveAudit：直接落到「请假审核」页签
  if (route?.query?.tab === 'leaveAudit') activeTab.value = 'leaveAudit'
  // 列表先发起请求，选项加载并行进行，避免下拉接口慢时首屏空白
  loadData()
  await loadOptions()
  // 薪资页「去补录」跳转携带 ?lessonId=：直接打开新增考勤弹窗
  const lessonId = Number(route?.query?.lessonId)
  if (Number.isFinite(lessonId) && lessonId > 0) openAddDialogForLesson(lessonId)
})

// ==================== 补课管理（V18） ====================
const makeups = ref<Record<string, unknown>[]>([])
const makeupLoading = ref(false)
const makeupPageNum = ref(1), makeupPageSize = ref(10), makeupTotal = ref(0)
const makeupStatusFilter = ref<number | null>(null)
// 安排补课弹窗
const makeupDialogVisible = ref(false)
const makeupLeave = ref<Record<string, unknown> | null>(null)
const makeupCandidates = ref<Record<string, unknown>[]>([])
const makeupCandidatesLoading = ref(false)
const makeupTarget = ref<Record<string, unknown> | null>(null)
const makeupRemark = ref('')
const makeupSaving = ref(false)

function handleMakeupFilterChange() {
  makeupPageNum.value = 1
  loadMakeups()
}

function handleMakeupSizeChange() {
  makeupPageNum.value = 1
  loadMakeups()
}

async function loadMakeups() {
  makeupLoading.value = true
  try {
    const res = await makeupApi.page({
      pageNum: makeupPageNum.value,
      pageSize: makeupPageSize.value,
      status: makeupStatusFilter.value ?? undefined,
    })
    makeups.value = (res.data.records as Record<string, unknown>[]) || []
    makeupTotal.value = res.data.total
  } catch (e) { showError(e, '补课记录加载失败') }
  finally { makeupLoading.value = false }
}

async function openMakeupDialog(row: Record<string, unknown>) {
  makeupLeave.value = row
  makeupTarget.value = null
  makeupRemark.value = ''
  makeupCandidates.value = []
  makeupDialogVisible.value = true
  makeupCandidatesLoading.value = true
  try {
    const res = await makeupApi.candidates(row.id as number)
    makeupCandidates.value = (res.data as Record<string, unknown>[]) || []
  } catch (e) { showError(e, '候选课次加载失败') }
  finally { makeupCandidatesLoading.value = false }
}

async function handleCreateMakeup() {
  if (!makeupTarget.value) { ElMessage.warning('请选择补课课次'); return }
  makeupSaving.value = true
  try {
    await makeupApi.create({
      leaveRequestId: makeupLeave.value!.id as number,
      targetScheduleId: makeupTarget.value.targetScheduleId as number,
      remark: makeupRemark.value || undefined,
    })
    ElMessage.success('补课已安排，已通知家长')
    makeupDialogVisible.value = false
    loadMakeups()
  } catch (e) { showError(e, '补课安排失败') }
  finally { makeupSaving.value = false }
}

async function handleMakeupComplete(row: Record<string, unknown>) {
  try {
    await ElMessageBox.confirm(`确认学员「${row.studentName}」已完成该次补课？`, '完成补课', { type: 'success' })
  } catch { return /* canceled */ }
  try {
    await makeupApi.complete(row.id as number)
    ElMessage.success('已标记完成')
    loadMakeups()
  } catch (e) { showError(e, '操作失败') }
}

/** A10 撤销补课完成：回到待补课，不影响已录考勤与课时 */
async function handleMakeupUncomplete(row: Record<string, unknown>) {
  try {
    const { value } = await ElMessageBox.prompt(
      '撤销后该补课回到待补课，已录入的考勤与课时不受影响。请填写撤销原因：',
      '撤销补课完成',
      {
        inputPlaceholder: '请输入撤销原因（必填）',
        inputValidator: (v: string) => (v && v.trim() ? true : '撤销原因不能为空'),
        confirmButtonText: '确认撤销',
        cancelButtonText: '取消',
        type: 'warning',
      },
    )
    await makeupApi.uncomplete(row.id as number, value.trim())
    ElMessage.success('已撤销完成')
    loadMakeups()
  } catch (e) {
    if (e === 'cancel' || e === 'close') return
    showError(e, '操作失败')
  }
}

async function handleMakeupCancel(row: Record<string, unknown>) {
  try {
    await ElMessageBox.confirm('确认取消该补课预约？将通知家长。', '取消补课', { type: 'warning' })
  } catch { return /* canceled */ }
  try {
    await makeupApi.cancel(row.id as number)
    ElMessage.success('已取消并通知家长')
    loadMakeups()
  } catch (e) { showError(e, '操作失败') }
}

// 切到补课页签时加载
watch(activeTab, (tab) => {
  if (tab === 'makeup' && makeups.value.length === 0 && makeupTotal.value === 0) loadMakeups()
})
</script>

<style scoped>
.page-header { display: flex; justify-content: space-between; align-items: center; margin-bottom: 16px }
.page-header h3 { margin: 0 }
.deduct-rule { color: var(--el-text-color-secondary); font-size: 13px }
.contact-row { display: flex; justify-content: space-between; align-items: center; padding: 10px 0; border-bottom: 1px solid var(--el-border-color-lighter); }
.contact-row:last-child { border-bottom: none; }
.contact-name { font-size: 14px; color: var(--el-text-color-primary); }
.contact-relation { color: var(--el-text-color-secondary); font-size: 12px; }
.contact-phone { font-size: 14px; color: var(--el-color-primary); }
</style>
