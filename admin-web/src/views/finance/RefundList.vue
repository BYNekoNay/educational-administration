<template>
  <div>
    <div class="page-header">
      <h3>退费管理</h3>
      <div style="display: flex; gap: 8px">
        <ExportButton url="/export/refunds" :params="exportParams" label="导出退费" />
        <el-button type="primary" @click="showRefundDialog">新增退费申请</el-button>
      </div>
    </div>
    <div class="refund-stats" style="margin-bottom:12px;display:flex;gap:12px">
      <el-card shadow="hover" style="flex:1">
        <div class="stat-label">待审核</div>
        <div class="stat-value" style="color:var(--el-color-warning)">{{ stats.pending }}</div>
      </el-card>
      <el-card shadow="hover" style="flex:1">
        <div class="stat-label">已通过</div>
        <div class="stat-value" style="color:var(--el-color-success)">{{ stats.approved }}</div>
      </el-card>
      <el-card shadow="hover" style="flex:1">
        <div class="stat-label">已驳回</div>
        <div class="stat-value" style="color:var(--el-color-danger)">{{ stats.rejected }}</div>
      </el-card>
      <el-card shadow="hover" style="flex:1">
        <div class="stat-label">通过金额合计</div>
        <div class="stat-value">¥{{ Number(stats.approvedAmount || 0).toFixed(2) }}</div>
      </el-card>
    </div>
    <div style="margin-bottom:12px;display:flex;gap:8px;flex-wrap:wrap;align-items:center">
      <el-input v-model="keyword" placeholder="搜索学员/申请人" clearable style="width:220px" @keyup.enter="handleSearch" />
      <!-- 状态筛选：与顶部统计卡同口径（1=待审核 2=已通过 3=已驳回），点统计卡可快捷定位 -->
      <el-select v-model="statusFilter" placeholder="全部状态" clearable style="width:140px" @change="handleSearch">
        <el-option :value="1" label="待审核" />
        <el-option :value="2" label="已通过" />
        <el-option :value="3" label="已驳回" />
        <el-option :value="4" label="已撤回" />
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
      <el-button type="primary" @click="handleSearch">搜索</el-button>
      <el-button @click="resetSearch">重置</el-button>
    </div>
    <el-table :data="tableData" v-loading="loading" border stripe @sort-change="handleSortChange">
      <el-table-column prop="id" label="ID" width="60" sortable="custom" />
      <el-table-column prop="studentName" label="学员" min-width="80" />
      <el-table-column prop="amount" label="退费金额" width="110" sortable="custom">
        <template #default="{ row }">¥{{ row.amount ? Number(row.amount).toFixed(2) : '0.00' }}</template>
      </el-table-column>
      <el-table-column prop="lessonCount" label="课时数" width="80" />
      <el-table-column prop="status" label="状态" width="90" sortable="custom">
        <template #default="{ row }">
          <el-tag :type="row.status === 1 ? 'warning' : row.status === 2 ? 'success' : row.status === 4 ? 'info' : 'danger'" size="small">
            {{ row.status === 1 ? '待审核' : row.status === 2 ? '已通过' : row.status === 4 ? '已撤回' : '已拒绝' }}
          </el-tag>
        </template>
      </el-table-column>
      <el-table-column prop="applicantName" label="申请人" min-width="80" />
      <el-table-column prop="auditRemark" label="审核备注" min-width="140" show-overflow-tooltip />
      <el-table-column prop="createTime" label="申请时间" width="170" sortable="custom" />
      <el-table-column label="操作" width="130" fixed="right">
        <template #default="{ row }">
          <div style="display: flex; gap: 4px; white-space: nowrap; align-items: center">
            <template v-if="row.status === 1 && canRefund">
              <el-button size="small" type="success" @click="handleAudit(row, 2)">通过</el-button>
              <el-button size="small" type="danger" @click="handleAudit(row, 3)">拒绝</el-button>
            </template>
            <span v-else style="color: #909399">—</span>
          </div>
        </template>
      </el-table-column>
      <template #empty>
        <EmptyState description="暂无符合条件的退费记录" action-text="新增退费申请" @action="showRefundDialog" />
      </template>
    </el-table>
    <el-pagination style="margin-top: 16px; justify-content: flex-end"
      v-model:current-page="pageNum" v-model:page-size="pageSize"
      :total="total" layout="sizes, total, prev, pager, next" :page-sizes="[10, 20, 50, 100]" @change="loadData" />

    <el-dialog title="新增退费申请" v-model="dialogVisible" width="450px">
      <el-form ref="formRef" :model="form" :rules="rules" label-width="100px">
        <el-form-item label="学员" prop="studentId">
          <el-select v-model="form.studentId" placeholder="请选择学员" filterable style="width:100%">
            <el-option v-for="s in studentList" :key="s.id" :label="s.name" :value="s.id" />
          </el-select>
        </el-form-item>
        <el-form-item label="报名记录" prop="enrollmentId">
          <el-select v-model="form.enrollmentId" filterable style="width:100%" placeholder="搜索选择报名记录" @change="onEnrollmentChange">
            <el-option v-for="e in enrollmentList" :key="e.id" :label="`${e.studentName || '学员' + e.studentId} - ${e.courseName || '课程' + e.courseId}`" :value="e.id" />
          </el-select>
        </el-form-item>
        <el-form-item label="缴费记录" prop="paymentRecordId">
          <el-select v-model="form.paymentRecordId" filterable style="width:100%" placeholder="搜索选择缴费记录" @change="onPaymentChange">
            <el-option v-for="p in paymentOptions" :key="p.id" :label="`${p.studentName || '学员' + p.studentId} ¥${p.amount || 0} (${p.payTime || ''})`" :value="p.id" />
          </el-select>
        </el-form-item>
        <el-form-item label="退费课时数" prop="lessonCount"><el-input-number v-model="form.lessonCount" :min="0.01" :precision="2" /></el-form-item>
        <el-form-item label="退费金额" prop="amount"><el-input-number v-model="form.amount" :min="0.01" :precision="2" /></el-form-item>
      </el-form>
      <template #footer>
        <el-button @click="dialogVisible = false">取消</el-button>
        <el-button type="primary" @click="handleCreateRefund" :loading="saving">提交申请</el-button>
      </template>
    </el-dialog>

    <el-dialog title="审核通过" v-model="auditVisible" width="420px">
      <el-form label-width="100px">
        <el-form-item label="退费记录"><span>{{ auditRow?.id }}</span></el-form-item>
        <el-form-item label="学员"><span>{{ auditRow?.studentName || auditRow?.studentId }}</span></el-form-item>
        <el-form-item label="退费金额">
          <el-input-number v-model="auditAmount" :min="0.01" :precision="2" style="width: 100%" />
        </el-form-item>
        <!-- V23：该报名加权实收单价与已享优惠，辅助财务判断折后退费上限 -->
        <div v-if="auditSummary" class="audit-summary">
          <p>该报名加权实收单价：<b>¥{{ auditSummary.unitPrice }}</b> / 课时</p>
          <p>
            已享优惠合计：<b class="discount">¥{{ auditSummary.discount }}</b>
            <span v-if="auditSummary.bonus > 0">，赠送课时：<b>{{ auditSummary.bonus }}</b></span>
          </p>
          <p class="summary-tip">退费按折后实收金额与剩余课时计算，不会按课程原价多退。</p>
        </div>
        <p style="color:#909399;font-size:13px;margin-top:8px">通过后将自动回退课时、写入流水并联动退班</p>
      </el-form>
      <template #footer>
        <el-button @click="auditVisible = false">取消</el-button>
        <el-button type="success" @click="confirmAudit" :loading="auditing">确认通过</el-button>
      </template>
    </el-dialog>
  </div>
</template>

<script setup lang="ts">
import { ref, reactive, computed, onMounted } from 'vue'
import { ElMessage, ElMessageBox } from 'element-plus'
import { refundApi, paymentApi, financeOptionApi } from '@/api/finance'
import { useRoute } from 'vue-router'

// V53：useRoute() 必须在 setup 顶层读取；放在 onMounted/异步函数内会恒返回 undefined
const route = useRoute()
import { showError } from '@/utils/error'
import { useAuthStore } from '@/stores/auth'
import ExportButton from '@/components/ExportButton.vue'
import EmptyState from '@/components/EmptyState.vue'
import type { Enrollment, PaymentRecord, RefundRecord, Student } from '@/types'

// 按钮级权限：仅持有退费菜单权限的角色可见行内审核按钮（防御性隐藏，避免点击后 403）
const canRefund = computed(() => useAuthStore().canWrite('menu:refund'))

const keyword = ref(''), sortField = ref(''), sortOrder = ref('')
const statusFilter = ref<number | undefined>(undefined)
// 申请日期区间（RefundRecord.createTime）
const dateRange = ref<[string, string] | []>([])
const loading = ref(false), saving = ref(false), auditing = ref(false)
const tableData = ref<RefundRecord[]>([])
const pageNum = ref(1), pageSize = ref(10), total = ref(0)
const dialogVisible = ref(false)
const studentList = ref<Student[]>([])
const enrollmentList = ref<Enrollment[]>([])
const paymentList = ref<PaymentRecord[]>([])
const form = reactive<Partial<RefundRecord>>({ studentId: null, enrollmentId: null, paymentRecordId: null, lessonCount: 0, amount: 0 })

/** 缴费记录候选：选定报名后仅展示该报名下的缴费，避免跨报名误选 */
const paymentOptions = computed(() => {
  const validPayments = paymentList.value.filter((p: PaymentRecord) => p.status !== 2)
  if (!form.enrollmentId) return validPayments
  return validPayments.filter((p: PaymentRecord) => p.enrollmentId === form.enrollmentId)
})

/** 当前选中缴费记录的可退金额上限（实付金额；后端审核时仍按剩余课时复核） */
const selectedPayment = computed(() =>
  paymentList.value.find((p: PaymentRecord) => p.id === form.paymentRecordId) || null)
const maxRefundable = computed(() => Number(selectedPayment.value?.amount || 0))

function onEnrollmentChange(id: number | null) {
  const e = enrollmentList.value.find((x: Enrollment) => x.id === id)
  if (e?.studentId) form.studentId = e.studentId
  // 报名切换后清空不属于该报名的缴费记录
  if (form.paymentRecordId && !paymentOptions.value.some(p => p.id === form.paymentRecordId)) {
    form.paymentRecordId = null
  }
}

function onPaymentChange(id: number | null) {
  const p = paymentList.value.find((x: PaymentRecord) => x.id === id)
  if (!p) return
  if (p.studentId) form.studentId = p.studentId
  if (p.enrollmentId) form.enrollmentId = p.enrollmentId
  // 默认按整笔缴费退费，用户可再手工调整
  form.lessonCount = Number(p.lessonCount || 0)
  form.amount = Number(p.amount || 0)
}

// ---- 退费申请字段级校验 ----
const formRef = ref()
function validateLessonCount(_rule: unknown, value: unknown, callback: (e?: Error) => void) {
  if (value == null || Number(value) <= 0) return callback(new Error('退费课时数必须大于 0'))
  callback()
}
function validateAmount(_rule: unknown, value: unknown, callback: (e?: Error) => void) {
  const n = Number(value)
  if (value == null || n <= 0) return callback(new Error('退费金额必须大于 0'))
  // 可退金额上限按所选缴费记录实付金额校验（后端审核时按剩余课时与实收复核）
  if (maxRefundable.value > 0 && n > maxRefundable.value) {
    return callback(new Error(`退费金额不能超过该笔缴费实付金额 ¥${maxRefundable.value.toFixed(2)}`))
  }
  callback()
}
const rules = {
  studentId: [{ required: true, message: '请选择学员', trigger: 'change' }],
  enrollmentId: [{ required: true, message: '请选择报名记录', trigger: 'change' }],
  paymentRecordId: [{ required: true, message: '请选择缴费记录', trigger: 'change' }],
  lessonCount: [{ validator: validateLessonCount, trigger: 'blur' }],
  amount: [{ validator: validateAmount, trigger: 'blur' }],
}

async function loadOptions() {
  // 财务对 /api/edu/* 一律 403，改调财务专用只读下拉；allSettled 避免一拒全丢
  const [sRes, eRes, pRes] = await Promise.allSettled([
    financeOptionApi.students(),
    financeOptionApi.enrollments(),
    paymentApi.list({ pageNum: 1, pageSize: 200 }),
  ])
  if (sRes.status === 'fulfilled') studentList.value = (sRes.value.data || []) as any
  if (eRes.status === 'fulfilled') enrollmentList.value = (eRes.value.data || []) as any
  if (pRes.status === 'fulfilled') paymentList.value = (pRes.value.data?.records || []) as any
  const failed = [sRes, eRes, pRes].filter(r => r.status === 'rejected').length
  if (failed) ElMessage.warning(`部分选项数据加载失败（${failed} 项）`)
}

const auditVisible = ref(false), auditRow = ref<RefundRecord | null>(null), auditAmount = ref(0)

/** 该报名加权实收单价 = 累计实付 / 累计授予课时（含赠课），以及累计已享优惠与赠课 */
const auditSummary = computed(() => {
  const row = auditRow.value
  if (!row || !row.enrollmentId) return null
  const payments = paymentList.value.filter((p: PaymentRecord) => p.enrollmentId === row.enrollmentId && p.status !== 2)
  if (!payments.length) return null
  const totalAmount = payments.reduce((s, p) => s + Number(p.amount || 0), 0)
  const totalLessons = payments.reduce((s, p) => s + Number(p.lessonCount || 0), 0)
  const discount = payments.reduce((s, p) => s + Number(p.discountAmount || 0), 0)
  const bonus = payments.reduce((s, p) => s + Number(p.bonusLessons || 0), 0)
  return {
    unitPrice: totalLessons > 0 ? (totalAmount / totalLessons).toFixed(2) : '--',
    discount: discount.toFixed(2),
    bonus,
  }
})

async function loadData() {
  loading.value = true
  try {
    const res = await refundApi.list({ pageNum: pageNum.value, pageSize: pageSize.value, sortField: sortField.value || undefined, sortOrder: sortOrder.value || undefined,
      // 后端已支持 keyword（按学员姓名/课程名匹配）；清空时传空串而不是残留上一次的关键字
      keyword: keyword.value || '',
      status: statusFilter.value,
      startDate: dateRange.value?.[0] || undefined,
      endDate: dateRange.value?.[1] || undefined } as any)
    tableData.value = res.data?.records ?? []
    total.value = res.data?.total ?? 0
  } catch (e) { showError(e, '加载退费记录失败') }
  finally { loading.value = false }
}

function handleSearch() { pageNum.value = 1; loadData() }
function resetSearch() {
  keyword.value = ''
  sortField.value = ''
  sortOrder.value = ''
  statusFilter.value = undefined
  dateRange.value = []
  pageNum.value = 1
  loadData()
}
function handleSortChange({ prop, order }: { prop: string; order: string | null }) {
  sortField.value = order ? prop : ''
  sortOrder.value = order === 'ascending' ? 'asc' : order === 'descending' ? 'desc' : ''
  pageNum.value = 1; loadData()
}

function resetRefundForm() {
  Object.keys(form).forEach(k => delete (form as any)[k])
  Object.assign(form, { studentId: null, enrollmentId: null, paymentRecordId: null, lessonCount: 0, amount: 0 })
}

function showRefundDialog() {
  if (studentList.value.length === 0) loadOptions()
  resetRefundForm()
  formRef.value?.clearValidate()
  dialogVisible.value = true
}

/** 导出参数：与当前筛选保持一致（/export/refunds 使用 startDate/endDate） */
const exportParams = computed(() => ({
  keyword: keyword.value || '',
  status: statusFilter.value ?? '',
  startDate: dateRange.value?.[0] || '',
  endDate: dateRange.value?.[1] || '',
}))

/**
 * 收费记录行内「发起退费」跳转预填：?studentId=&enrollmentId=&paymentId=
 * 选项需异步加载，任一下拉加载失败也不阻断弹窗；缺失字段尽量从缴费/报名记录回填。
 */
async function applyQueryPrefill() {
  const query = route?.query || {}
  const studentId = Number(query.studentId)
  const enrollmentId = Number(query.enrollmentId)
  const paymentId = Number(query.paymentId)
  const hasQuery = [studentId, enrollmentId, paymentId].some(v => Number.isFinite(v) && v > 0)
  if (!hasQuery) return

  if (studentList.value.length === 0) await loadOptions()

  if (Number.isFinite(studentId) && studentId > 0) form.studentId = studentId
  if (Number.isFinite(enrollmentId) && enrollmentId > 0) form.enrollmentId = enrollmentId
  if (Number.isFinite(paymentId) && paymentId > 0) {
    form.paymentRecordId = paymentId
    const payment = paymentList.value.find((p: PaymentRecord) => p.id === paymentId)
    if (payment) {
      if (!form.studentId && payment.studentId) form.studentId = payment.studentId
      if (!form.enrollmentId && payment.enrollmentId) form.enrollmentId = payment.enrollmentId
      form.lessonCount = Number(payment.lessonCount || 0)
      form.amount = Number(payment.amount || 0)
    }
  }

  const enrollment = enrollmentList.value.find((e: Enrollment) => e.id === form.enrollmentId)
  if (!form.studentId && enrollment?.studentId) form.studentId = enrollment.studentId
  if (!enrollment && form.enrollmentId) {
    ElMessage.warning('未找到该报名记录，可能状态已变更，请手动确认')
  }
  dialogVisible.value = true
}

async function handleCreateRefund() {
  const valid = await formRef.value?.validate().catch(() => false)
  if (!valid) { ElMessage.warning('请检查退费申请表单填写'); return }
  saving.value = true
  try {
    await refundApi.create({ ...form })
    ElMessage.success('退费申请已提交')
    dialogVisible.value = false
    loadData()
    loadStats()
  } catch (e) { showError(e, '提交失败') } finally { saving.value = false }
}

async function handleAudit(row: RefundRecord, status: number) {
  if (status === 3) {
    // 驳回必须填原因（与调课审核口径一致），落库到 refund_record.audit_remark
    let remark: string
    try {
      const { value } = await ElMessageBox.prompt('请填写驳回原因（家长端可见）', '拒绝退费申请', {
        confirmButtonText: '确认拒绝',
        cancelButtonText: '取消',
        inputPlaceholder: '如：已超出退费期限',
        inputPattern: /\S+/,
        inputErrorMessage: '驳回原因不能为空',
        type: 'warning',
      })
      remark = value
    } catch { return /* 用户取消 */ }
    try { await doAudit(row.id!, 3, 0, remark) } catch (e) { showError(e, '操作失败') }
  } else {
    // 审核弹窗需要展示该报名的加权实收单价与已享优惠，确保缴费记录已加载
    if (paymentList.value.length === 0) await loadOptions()
    auditRow.value = row; auditAmount.value = row.amount || 0; auditVisible.value = true
  }
}

async function confirmAudit() {
  if (auditAmount.value == null || !Number.isFinite(Number(auditAmount.value)) || Number(auditAmount.value) <= 0) {
    ElMessage.warning('请输入大于 0 的退费金额')
    return
  }
  auditing.value = true
  try {
    await doAudit(auditRow.value!.id!, 2, auditAmount.value)
    auditVisible.value = false
  } catch (e) {
    showError(e, '审核失败')
  } finally {
    auditing.value = false
  }
}

async function doAudit(id: number, status: number, refundAmount: number, remark?: string) {
  await refundApi.audit(id, { status, refundAmount, ...(remark ? { remark } : {}) } as any)
  ElMessage.success(status === 2 ? '审核通过：已回退课时、写入流水并退班' : '已拒绝')
  loadData()
  loadStats()
}

const stats = ref<{ pending: number; approved: number; rejected: number; approvedAmount: number }>(
  { pending: 0, approved: 0, rejected: 0, approvedAmount: 0 },
)

async function loadStats() {
  try {
    const res = await refundApi.stats()
    if (res.data) stats.value = res.data
  } catch {
    // 统计失败不阻塞列表：不弹 toast（列表本身已能反映数据）
  }
}

onMounted(async () => {
  // 待办工作台跳转携带 ?status=1：预置状态筛选，直达「待审核」
  const qs = route?.query?.status
  const n = qs != null ? Number(qs) : NaN
  if (!Number.isNaN(n) && n > 0) statusFilter.value = n
  loadData(); loadStats()
  await applyQueryPrefill()
})
</script>

<style scoped>
.stat-label {
  font-size: 13px;
  color: var(--el-text-color-secondary);
}
.stat-value {
  margin-top: 6px;
  font-size: 22px;
  font-weight: 600;
  line-height: 1.2;
}
.audit-summary {
  margin: 4px 0 8px;
  padding: 10px 12px;
  background: #F0F9FF;
  border: 1px solid #BAE6FD;
  border-radius: 8px;
  font-size: 13px;
  color: var(--neutral-500);
}
.audit-summary p { margin: 2px 0; line-height: 1.6; }
.audit-summary b { color: var(--neutral-700); }
.audit-summary .discount { color: #10B981; }
.audit-summary .summary-tip { color: var(--neutral-400); font-size: 12px; }
</style>
