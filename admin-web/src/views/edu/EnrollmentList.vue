<template>
  <div>
    <div class="page-header">
      <h3>报名审核</h3>
      <ExportButton url="/export/enrollments" :params="exportParams" label="导出报名" />
    </div>
    <div style="margin-bottom:12px;display:flex;gap:8px;flex-wrap:wrap;align-items:center">
      <el-input v-model="keyword" placeholder="搜索学员/课程" clearable style="width:220px" @keyup.enter="handleSearch" />
      <el-select v-model="courseFilter" placeholder="全部课程" clearable filterable style="width:160px" @change="handleSearch">
        <el-option v-for="c in courseOptions" :key="c.id" :label="c.name" :value="c.id" />
      </el-select>
      <el-select v-model="classFilter" placeholder="全部班级" clearable filterable style="width:170px" @change="handleSearch">
        <el-option v-for="c in classOptions" :key="c.id" :label="c.className" :value="c.id" />
      </el-select>
      <el-date-picker
        v-model="dateRange"
        type="daterange"
        value-format="YYYY-MM-DD"
        range-separator="至"
        start-placeholder="开始日期"
        end-placeholder="结束日期"
        style="width:250px"
        @change="handleSearch"
      />
      <el-select v-model="statusFilter" placeholder="全部状态" clearable style="width:140px" @change="handleSearch">
        <el-option :value="1" label="待审核" />
        <el-option :value="2" label="待缴费" />
        <el-option :value="3" label="已完成" />
        <el-option :value="4" label="已拒绝" />
        <el-option :value="5" label="已失效" />
        <el-option :value="6" label="已退费" />
        <el-option :value="7" label="已撤回" />
      </el-select>
      <el-button type="primary" @click="handleSearch">搜索</el-button>
      <el-button @click="resetSearch">重置</el-button>
      <el-button
        v-if="canAuditEnrollment"
        type="success"
        :disabled="!selectedRows.length"
        :loading="batchApproving"
        @click="handleBatchApprove"
      >批量通过（{{ selectedRows.length }}）</el-button>
    </div>
    <el-table ref="tableRef" :data="tableData" v-loading="loading" border stripe
              @sort-change="handleSortChange" @selection-change="onSelectionChange">
      <el-table-column type="selection" width="45" :selectable="selectableRow" />
      <el-table-column prop="id" label="ID" width="60" sortable="custom" />
      <el-table-column prop="studentName" label="学员" min-width="80" />
      <el-table-column prop="parentName" label="家长" min-width="80" />
      <el-table-column prop="courseName" label="课程" min-width="100" />
      <el-table-column prop="className" label="意向班级" min-width="120" />
      <el-table-column prop="status" label="状态" width="100" sortable="custom">
        <template #default="{ row }">
          <el-tag v-if="row.status === 1" type="warning">待审核</el-tag>
          <el-tag v-else-if="row.status === 2" type="primary">待缴费</el-tag>
          <el-tag v-else-if="row.status === 3" type="success">已完成</el-tag>
          <el-tag v-else-if="row.status === 4" type="danger">已拒绝</el-tag>
          <el-tag v-else-if="row.status === 5" type="info">已失效</el-tag>
          <el-tag v-else-if="row.status === 6" type="info">已退费</el-tag>
          <el-tag v-else-if="row.status === 7" type="info">已撤回</el-tag>
          <el-tag v-else type="info">未知</el-tag>
        </template>
      </el-table-column>
      <el-table-column label="合同状态" width="100">
        <template #default="{ row }">
          <el-tag :type="contractStatusTag(row.contractStatus)">{{ contractStatusText(row.contractStatus) }}</el-tag>
        </template>
      </el-table-column>
      <el-table-column prop="auditorName" label="审核人" min-width="80" />
      <el-table-column prop="auditRemark" label="审核备注" min-width="120" />
      <el-table-column prop="createTime" label="申请时间" width="170" sortable="custom" />
      <el-table-column label="留位" width="120">
        <template #default="{ row }">
          <span v-if="row.status === 2" :class="{ 'hold-expired': holdExpired(row) }">{{ holdText(row) }}</span>
          <span v-else style="color: #999">--</span>
        </template>
      </el-table-column>
      <el-table-column label="操作" width="320" fixed="right">
        <template #default="{ row }">
          <div style="display: flex; gap: 4px; white-space: nowrap; align-items: center">
            <el-button size="small" @click="openContracts(row)">合同</el-button>
            <template v-if="row.status === 1 && canAuditEnrollment">
              <el-button size="small" type="success" @click="quickApprove(row)" :loading="auditing">通过</el-button>
              <el-button size="small" type="primary" @click="openPay(row)">通过并收款</el-button>
              <el-button size="small" type="danger" @click="showReject(row)">拒绝</el-button>
            </template>
            <span v-else style="color: #999">--</span>
          </div>
        </template>
      </el-table-column>
      <template #empty>
        <EmptyState description="暂无符合条件的报名记录" action-text="重置筛选" @action="resetSearch" />
      </template>
    </el-table>
    <el-pagination
      style="margin-top: 16px; justify-content: flex-end"
      v-model:current-page="pageNum" v-model:page-size="pageSize"
      :total="total" layout="sizes, total, prev, pager, next" :page-sizes="[10, 20, 50, 100]"
      @change="loadData"
    />

    <!-- 通过并收款弹窗：单事务完成「审核通过 + 缴费入账」 -->
    <el-dialog title="通过并收款" v-model="payVisible" width="460px">
      <el-form ref="payFormRef" :model="payForm" :rules="payRules" label-width="90px">
        <el-form-item label="学员 / 课程">{{ payRow?.studentName || '-' }} · {{ payRow?.courseName || '-' }}</el-form-item>
        <el-form-item label="课时数" prop="lessonCount">
          <el-input-number v-model="payForm.lessonCount" :min="0.01" :precision="2" style="width: 100%" />
        </el-form-item>
        <el-form-item label="实收金额" prop="amount">
          <el-input-number v-model="payForm.amount" :min="0.01" :precision="2" style="width: 100%" />
        </el-form-item>
        <el-form-item label="支付方式" prop="payType">
          <el-select v-model="payForm.payType" style="width: 100%">
            <el-option :value="2" label="模拟支付" />
            <el-option :value="1" label="现金" />
            <el-option :value="3" label="其他" />
          </el-select>
        </el-form-item>
        <el-form-item label="备注"><el-input v-model="payForm.remark" placeholder="选填" /></el-form-item>
      </el-form>
      <template #footer>
        <el-button @click="payVisible = false">取消</el-button>
        <el-button type="primary" :loading="paying" @click="submitPay">确认收款并完成报名</el-button>
      </template>
    </el-dialog>

    <!-- 拒绝原因弹窗 -->
    <el-dialog title="拒绝原因" v-model="rejectVisible" width="400px">
      <el-input v-model="rejectRemark" placeholder="请输入拒绝原因" type="textarea" :rows="3" />
      <template #footer>
        <el-button @click="rejectVisible = false">取消</el-button>
        <el-button type="danger" @click="handleAudit(rejectRow, 4)" :loading="auditing">确认拒绝</el-button>
      </template>
    </el-dialog>

    <!-- 报名合同/协议归档 -->
    <el-dialog title="报名合同 / 协议" v-model="contractVisible" width="680px">
      <div v-if="contractRow" style="margin-bottom:12px;color:#606266">
        {{ contractRow.studentName || '-' }} · {{ contractRow.courseName || '-' }}
      </div>
      <el-table :data="contracts" v-loading="contractLoading" border size="small">
        <el-table-column prop="fileName" label="文件" min-width="180" show-overflow-tooltip />
        <el-table-column label="状态" width="90">
          <template #default="{ row }">
            <el-tag v-if="row.status === 1" type="warning" size="small">待签署</el-tag>
            <el-tag v-else-if="row.status === 2" type="success" size="small">已签署</el-tag>
            <el-tag v-else-if="row.status === 4" type="danger" size="small">已终止</el-tag>
            <el-tag v-else type="info" size="small">已归档</el-tag>
          </template>
        </el-table-column>
        <el-table-column prop="createTime" label="上传时间" width="165" />
        <el-table-column label="签署信息" min-width="210">
          <template #default="{ row }">
            <div v-if="row.signerName || row.signedTime">
              <div>{{ row.signerName || '-' }} · {{ formatTime(row.signedTime) }}</div>
              <div style="font-size:12px;color:#909399">
                版本 {{ row.contractVersion || '-' }} · IP {{ row.signIp || '-' }}
              </div>
            </div>
            <span v-else style="color:#909399">未签署</span>
          </template>
        </el-table-column>
        <el-table-column label="操作" width="330">
          <template #default="{ row }">
            <el-button size="small" link type="primary" @click="viewContract(row)">查看</el-button>
            <el-button v-if="row.signedPdfUrl" size="small" link type="success" data-readonly-allow @click="openContractPdf(row.signedPdfUrl)">归档PDF</el-button>
            <el-button v-if="row.status === 1" size="small" link type="success" @click="setContractStatus(row, 2)">标记签署</el-button>
            <el-button v-if="row.status === 2" size="small" link type="warning" @click="archiveContract(row)">归档</el-button>
            <el-button v-if="row.status === 2" size="small" link type="danger" @click="terminateContract(row)">终止</el-button>
            <el-button v-if="row.status === 1" size="small" link type="danger" @click="removeContract(row)">删除</el-button>
          </template>
        </el-table-column>
      </el-table>
      <div style="margin-top:16px">
        <UploadFile
          v-model="contractFiles"
          action="/files/upload"
          accept=".jpg,.jpeg,.png,.pdf,.doc,.docx"
          :limit="1"
          tip="支持图片/PDF/Word，单文件最大 10MB；上传后自动关联到当前报名"
          @success="onContractUploaded"
        />
      </div>
      <template #footer>
        <el-button @click="contractVisible = false">关闭</el-button>
      </template>
    </el-dialog>

    <!-- 批量通过结果：部分失败逐条展示原因 -->
    <BatchResultDialog v-model="batchResultVisible" title="批量通过结果" :result="batchResult" />
  </div>
</template>

<script setup lang="ts">
import { ref, reactive, computed, onMounted, onUnmounted } from 'vue'
import { useRoute } from 'vue-router'
import { ElMessage, ElMessageBox } from 'element-plus'
import { enrollmentApi, courseApi, classApi } from '@/api/edu'

// V53：useRoute() 提到 setup 顶层，避免 onMounted 中调用恒返回 undefined 吞掉待办查询参数
const route = useRoute()
import { showError } from '@/utils/error'
import { openProtectedFile } from '@/utils/protectedFile'
import UploadFile from '@/components/UploadFile.vue'
import ExportButton from '@/components/ExportButton.vue'
import BatchResultDialog from '@/components/BatchResultDialog.vue'
import EmptyState from '@/components/EmptyState.vue'
import { useAuthStore } from '@/stores/auth'
import type { BatchOperationResult, Enrollment } from '@/types'

// 按钮级权限：仅持有报名审核菜单权限的角色可见行内审核按钮（防御性隐藏，避免点击后 403）
// 单测环境未安装 pinia 时 useAuthStore 不可用，降级为隐藏按钮（后端仍强校验）
const canAuditEnrollment = computed(() => {
  try { return useAuthStore().canWrite('menu:enrollment') } catch { return false }
})

const loading = ref(false), auditing = ref(false)
const keyword = ref(''), sortField = ref(''), sortOrder = ref('')
const tableData = ref<Enrollment[]>([])
const pageNum = ref(1), pageSize = ref(10), total = ref(0)
// 状态筛选（后端 page() 已支持该参数；此前后端不接收，前端也没有控件）
const statusFilter = ref<number | undefined>(undefined)
// 课程 / 班级 / 申请日期区间筛选
const courseFilter = ref<number | undefined>(undefined)
const classFilter = ref<number | undefined>(undefined)
const dateRange = ref<[string, string] | []>([])
const classOptions = ref<any[]>([])
const rejectVisible = ref(false), rejectRow = ref<Enrollment | null>(null), rejectRemark = ref('')

// ---- 勾选批量通过 ----
const tableRef = ref()
const selectedRows = ref<Enrollment[]>([])
const batchApproving = ref(false)
const batchResultVisible = ref(false)
const batchResult = ref<BatchOperationResult | null>(null)

function onSelectionChange(rows: Enrollment[]) { selectedRows.value = rows }
/** 仅待审核记录可勾选批量通过 */
function selectableRow(row: Enrollment) { return row.status === 1 }

/** 导出参数：与当前筛选保持一致 */
const exportParams = computed(() => ({
  keyword: keyword.value || '',
  status: statusFilter.value ?? '',
  courseId: courseFilter.value ?? '',
  classId: classFilter.value ?? '',
  dateFrom: dateRange.value?.[0] || '',
  dateTo: dateRange.value?.[1] || '',
}))

async function handleBatchApprove() {
  const ids = selectedRows.value
    .filter(r => r.status === 1 && r.id != null)
    .map(r => r.id as number)
  if (!ids.length) { ElMessage.warning('请先勾选待审核的报名记录'); return }
  try {
    await ElMessageBox.confirm(
      `确认批量通过 ${ids.length} 条报名申请？通过后进入待缴费并锁定 24 小时，失败项会逐条列出原因。`,
      '批量通过',
      { confirmButtonText: '确认通过', cancelButtonText: '取消', type: 'success' }
    )
  } catch { return /* 用户取消 */ }
  batchApproving.value = true
  try {
    const res = await enrollmentApi.batchApprove(ids)
    batchResult.value = res.data || null
    batchResultVisible.value = true
    tableRef.value?.clearSelection()
    loadData()
  } catch (e) { showError(e, '批量通过失败') } finally { batchApproving.value = false }
}

async function loadData() {
  loading.value = true
  try {
    const res = await enrollmentApi.list({
      pageNum: pageNum.value,
      pageSize: pageSize.value,
      keyword: keyword.value || undefined,
      status: statusFilter.value,
      courseId: courseFilter.value,
      classId: classFilter.value,
      dateFrom: dateRange.value?.[0] || undefined,
      dateTo: dateRange.value?.[1] || undefined,
      sortField: sortField.value || undefined,
      sortOrder: sortOrder.value || undefined,
    } as any)
    tableData.value = res.data.records; total.value = res.data.total
  } catch (e) { showError(e, '加载报名列表失败') }
  finally { loading.value = false }
}

function handleSearch() { pageNum.value = 1; loadData() }
function resetSearch() {
  keyword.value = ''
  statusFilter.value = undefined
  courseFilter.value = undefined
  classFilter.value = undefined
  dateRange.value = []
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

// ---- 合同状态（后端列表记录的非持久化字段；null/未知值统一兜底）----
function contractStatusText(v?: string | null) {
  // 字段缺失（旧后端未返回）视为未签合同；无法识别的新值兜底为未知
  if (!v) return '未签'
  switch (v) {
    case 'SIGNED': return '已签'
    case 'PENDING': return '待签'
    case 'TERMINATED': return '已终止'
    case 'NONE': return '未签'
    default: return '未知'
  }
}
function contractStatusTag(v?: string | null): 'success' | 'warning' | 'danger' | 'info' {
  switch (v) {
    case 'SIGNED': return 'success'
    case 'PENDING': return 'warning'
    case 'TERMINATED': return 'danger'
    case 'NONE': return 'info'
    default: return 'info'
  }
}

function showReject(row: Enrollment) { rejectRow.value = row; rejectRemark.value = ''; rejectVisible.value = true }

/** 通过：支持填写备注（选填，落库到审核备注列）。原先直接通过无输入入口 */
async function quickApprove(row: Enrollment) {
  let remark = ''
  try {
    const { value } = await ElMessageBox.prompt(
      `${row.studentName || ''}（${row.courseName || ''}）通过后进入待缴费并锁定 24 小时，确认通过？`,
      '通过报名申请',
      {
        confirmButtonText: '确认通过',
        cancelButtonText: '取消',
        inputPlaceholder: '通过备注（选填，家长端可见）',
        type: 'success',
      }
    )
    remark = value || ''
  } catch { return /* 用户取消 */ }
  await handleAudit(row, 2, remark)
}

async function handleAudit(row: Enrollment | null, status: number, remark?: string) {
  auditing.value = true
  try {
    // 拒绝取弹窗 rejectRemark，通过取 prompt 传入的备注。
    // blank 时不传给后端：后端对 blank 不落库，避免覆写已有审核备注（原先硬传空串是覆写隐患）
    const finalRemark = status === 4 ? rejectRemark.value : (remark || '')
    await enrollmentApi.audit(row!.id!, { status, ...(finalRemark ? { remark: finalRemark } : {}) } as any)
    ElMessage.success(status === 2 ? '审核通过，进入待缴费' : '已拒绝')
    rejectVisible.value = false
    loadData()
  } catch (e) { showError(e, '审核失败') } finally { auditing.value = false }
}

// ---- 通过并收款（U2）----
const payVisible = ref(false)
const paying = ref(false)
const payRow = ref<Enrollment | null>(null)
const payForm = reactive({ lessonCount: 0, amount: 0, payType: 2, remark: '' })
const payFormRef = ref()
function positiveValidator(label: string) {
  return (_rule: unknown, value: unknown, callback: (e?: Error) => void) => {
    if (value == null || Number(value) <= 0) return callback(new Error(`${label}必须大于 0`))
    callback()
  }
}
const payRules = {
  lessonCount: [{ validator: positiveValidator('课时数'), trigger: 'blur' }],
  amount: [{ validator: positiveValidator('实收金额'), trigger: 'blur' }],
  payType: [{ required: true, message: '请选择支付方式', trigger: 'change' }],
}
const courseOptions = ref<any[]>([])

async function loadCourses() {
  try {
    const res = await courseApi.list({ pageNum: 1, pageSize: 200 })
    courseOptions.value = res.data?.records || []
  } catch { /* 课程下拉失败不阻塞报名列表 */ }
}

async function loadClasses() {
  try {
    const res = await classApi.list({ pageNum: 1, pageSize: 200 })
    classOptions.value = res.data?.records || []
  } catch { /* 班级下拉失败不阻塞报名列表 */ }
}

function openPay(row: Enrollment) {
  payRow.value = row
  const c = courseOptions.value.find((x: any) => x.id === (row as any).courseId)
  payForm.lessonCount = Number(c?.totalLessons || 0)
  payForm.amount = Number(c?.price || 0)
  payForm.payType = 2
  payForm.remark = ''
  payFormRef.value?.clearValidate()
  payVisible.value = true
}

async function submitPay() {
  if (!payRow.value?.id) return
  const valid = await payFormRef.value?.validate().catch(() => false)
  if (!valid) { ElMessage.warning('请检查课时数、金额与支付方式'); return }
  paying.value = true
  try {
    await enrollmentApi.approveAndPay(payRow.value.id, {
      amount: payForm.amount || undefined,
      lessonCount: payForm.lessonCount || undefined,
      payType: payForm.payType,
      remark: payForm.remark || undefined,
    })
    ElMessage.success('已通过并完成收款')
    payVisible.value = false
    loadData()
  } catch (e) { showError(e, '通过并收款失败') } finally { paying.value = false }
}

// ---- 报名合同/协议归档 ----
const contractVisible = ref(false)
const contractLoading = ref(false)
const contractRow = ref<Enrollment | null>(null)
const contracts = ref<any[]>([])
const contractFiles = ref<string[]>([])

async function openContracts(row: Enrollment) {
  contractRow.value = row
  contractVisible.value = true
  contractFiles.value = []
  await loadContracts()
}

async function loadContracts() {
  if (!contractRow.value?.id) return
  contractLoading.value = true
  try {
    const res = await enrollmentApi.contracts(contractRow.value.id)
    contracts.value = res.data || []
  } catch (e) { showError(e, '加载合同失败') }
  finally { contractLoading.value = false }
}

async function onContractUploaded(url: string) {
  if (!contractRow.value?.id || !url) return
  try {
    await enrollmentApi.addContract(contractRow.value.id, { fileUrl: url })
    ElMessage.success('合同已关联')
    contractFiles.value = []
    await loadContracts()
  } catch (e) { showError(e, '关联合同失败') }
}

async function viewContract(row: any) {
  try {
    await openProtectedFile(row.signedPdfUrl || row.fileUrl)
  } catch (e: any) { showError(e, '文件打开失败') }
}

async function openContractPdf(url: string) {
  try {
    await openProtectedFile(url)
  } catch (e: any) { showError(e, '归档PDF打开失败') }
}

function formatTime(t?: string | null) {
  if (!t) return '-'
  return String(t).replace('T', ' ').substring(0, 16)
}

async function archiveContract(row: any) {
  try {
    await enrollmentApi.archiveContract(contractRow.value!.id!, row.id)
    ElMessage.success('已归档')
    await loadContracts()
  } catch (e) { showError(e, '归档合同失败') }
}

async function terminateContract(row: any) {
  let reason = ''
  try {
    const result = await ElMessageBox.prompt('请填写终止原因（写入合同备注并留痕）', '终止合同', {
      type: 'warning',
      inputPattern: /\S+/,
      inputErrorMessage: '终止原因不能为空'
    })
    reason = result.value
  } catch { return }
  try {
    await enrollmentApi.terminateContract(contractRow.value!.id!, row.id, { reason })
    ElMessage.success('合同已终止')
    await loadContracts()
  } catch (e) { showError(e, '终止合同失败') }
}

async function setContractStatus(row: any, status: number) {
  try {
    await enrollmentApi.updateContract(contractRow.value!.id!, row.id, { status })
    ElMessage.success(status === 2 ? '已标记签署' : '已归档')
    await loadContracts()
  } catch (e) { showError(e, '更新合同状态失败') }
}

async function removeContract(row: any) {
  try {
    await ElMessageBox.confirm('确定删除该合同附件？', '提示', { type: 'warning' })
  } catch { return }
  try {
    await enrollmentApi.deleteContract(contractRow.value!.id!, row.id)
    ElMessage.success('已删除')
    await loadContracts()
  } catch (e) { showError(e, '删除合同失败') }
}

// ---- 24h 留位倒计时（status=2 展示；超时由后端 60s 定时任务置为已失效）----
const now = ref(Date.now())
let holdTimer: ReturnType<typeof setInterval> | null = null

function holdRemainMs(row: Enrollment) {
  const t = (row as any).holdExpireTime
  if (!t) return null
  return new Date(t).getTime() - now.value
}
function holdExpired(row: Enrollment) {
  const ms = holdRemainMs(row)
  return ms != null && ms <= 0
}
function holdText(row: Enrollment) {
  const ms = holdRemainMs(row)
  if (ms == null) return '--'
  if (ms <= 0) return '已超时'
  const total = Math.floor(ms / 1000)
  return `${Math.floor(total / 3600)}h ${Math.floor((total % 3600) / 60)}m`
}

onMounted(() => {
  // 待办工作台跳转携带 ?status=1：预置状态筛选，直达「待审核」
  const qs = route?.query?.status
  const n = qs != null ? Number(qs) : NaN
  if (!Number.isNaN(n) && n > 0) statusFilter.value = n
  loadData()
  loadCourses()
  loadClasses()
  holdTimer = setInterval(() => { now.value = Date.now() }, 30_000)
})

onUnmounted(() => {
  if (holdTimer) { clearInterval(holdTimer); holdTimer = null }
})
</script>

<style scoped>
.hold-expired { color: #f56c6c; font-weight: 600; }
</style>
