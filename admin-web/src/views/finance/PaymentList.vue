<template>
  <div>
    <div class="page-header">
      <h3>收费管理</h3>
      <div style="display: flex; gap: 8px">
        <ExportButton url="/export/payments" :params="exportParams" label="导出缴费" />
        <el-button type="primary" @click="showPaymentDialog">新增收费</el-button>
      </div>
    </div>
    <div style="margin-bottom:12px;display:flex;gap:8px;flex-wrap:wrap;align-items:center">
      <el-input v-model="keyword" placeholder="搜索学员/课程" clearable style="width:220px" @keyup.enter="handleSearch" />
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
      <el-select v-model="payTypeFilter" placeholder="全部支付方式" clearable style="width:140px" @change="handleSearch">
        <el-option :value="1" label="现金" />
        <el-option :value="2" label="模拟支付" />
        <el-option :value="3" label="其他" />
      </el-select>
      <el-button type="primary" @click="handleSearch">搜索</el-button>
      <el-button @click="resetSearch">重置</el-button>
    </div>
    <el-table :data="tableData" v-loading="loading" border stripe @sort-change="handleSortChange">
      <el-table-column prop="id" label="ID" width="60" sortable="custom" />
      <el-table-column prop="studentName" label="学员" min-width="80" />
      <el-table-column prop="courseName" label="课程" min-width="100" />
      <el-table-column prop="lessonCount" label="课时数" width="80" sortable="custom" />
      <el-table-column prop="amount" label="金额" width="100" sortable="custom" />
      <el-table-column prop="payType" label="支付方式" width="100">
        <template #default="{ row }">{{ row.payType === 1 ? '现金' : row.payType === 2 ? '模拟支付' : '其他' }}</template>
      </el-table-column>
      <el-table-column prop="payTime" label="缴费时间" width="170" sortable="custom" />
      <el-table-column prop="receiptNo" label="收据编号" width="140">
        <template #default="{ row }">
          <span v-if="row.receiptNo" style="font-family: monospace">{{ row.receiptNo }}</span>
          <span v-else>-</span>
        </template>
      </el-table-column>
      <el-table-column prop="remark" label="备注" />
      <el-table-column prop="status" label="状态" width="90">
        <template #default="{ row }">
          <el-tag :type="row.status === 2 ? 'danger' : 'success'" size="small">
            {{ row.status === 2 ? '已作废' : '正常' }}
          </el-tag>
        </template>
      </el-table-column>
      <el-table-column label="操作" width="300" fixed="right">
        <template #default="{ row }">
          <template v-if="row.status !== 2">
            <el-button link type="primary" size="small" @click="openAdjust(row)">调整课时</el-button>
            <el-button link type="success" size="small" @click="openReceipt(row)">收据</el-button>
            <el-button link type="danger" size="small" @click="openRefund(row)">发起退费</el-button>
            <el-button link type="warning" size="small" @click="voidPayment(row)">作废</el-button>
          </template>
          <span v-else class="voided-tip" :title="row.voidReason">已作废{{ row.voidReason ? '：' + row.voidReason : '' }}</span>
        </template>
      </el-table-column>
      <template #empty>
        <EmptyState description="暂无符合条件的缴费记录" action-text="新增收费" @action="showPaymentDialog" />
      </template>
    </el-table>
    <el-pagination v-if="total > 0"
      style="margin-top: 16px; justify-content: flex-end"
      v-model:current-page="pageNum" v-model:page-size="pageSize"
      :total="total" layout="sizes, total, prev, pager, next" :page-sizes="[10, 20, 50, 100]"
      @change="loadData"
    />

    <!-- 收费登记弹窗 -->
    <el-dialog title="收费登记" v-model="dialogVisible" width="450px">
      <el-form ref="formRef" :model="form" :rules="rules" label-width="80px">
        <el-form-item label="报名记录" prop="enrollmentId">
          <el-select v-model="form.enrollmentId" filterable style="width:100%" placeholder="搜索选择报名记录" @change="onEnrollmentChange">
            <el-option v-for="e in payableEnrollments" :key="e.id" :label="`${e.studentName || '学员' + e.studentId} - ${e.courseName || '课程' + e.courseId}`" :value="e.id" />
          </el-select>
        </el-form-item>
        <el-form-item label="学员" prop="studentId">
          <el-select v-model="form.studentId" placeholder="由报名记录自动带出" filterable disabled style="width:100%">
            <el-option v-for="s in studentList" :key="s.id" :label="s.name" :value="s.id" />
          </el-select>
        </el-form-item>
        <el-form-item label="课程">
          <el-select v-model="form.courseId" placeholder="由报名记录自动带出" filterable disabled style="width:100%">
            <el-option v-for="c in courseList" :key="c.id" :label="c.name" :value="c.id" />
          </el-select>
        </el-form-item>
        <el-form-item label="课时包">
          <el-select v-model="form.packageId" clearable placeholder="不使用课时包（按课时计价）"
                     style="width:100%" @change="onPackageChange">
            <el-option v-for="p in packageOptions" :key="p.id" :label="packageLabel(p)" :value="p.id" />
          </el-select>
        </el-form-item>
        <el-form-item label="优惠码">
          <el-input v-model="form.promotionCode" placeholder="选填，如 WELCOME50" clearable
                    @change="requestPreview" />
        </el-form-item>
        <el-form-item label="课时数" prop="lessonCount">
          <el-input-number v-model="form.lessonCount" :min="1" :precision="2" :disabled="priced" />
        </el-form-item>
        <el-form-item label="金额" prop="amount">
          <el-input-number v-model="form.amount" :min="0.01" :precision="2" :disabled="priced" />
        </el-form-item>

        <!-- 统一计价预览（V23）：套餐/优惠券任一存在时由后端算价 -->
        <div v-if="priced" class="quote-panel" v-loading="quoteLoading">
          <div v-if="quote" class="quote-rows">
            <div class="quote-row"><span>课程原价</span><b>¥{{ fmtMoney(quote.originalAmount) }}</b></div>
            <div class="quote-row" v-if="Number(quote.packageDiscount) > 0">
              <span>套餐优惠（{{ quote.packageName || '课时包' }}）</span>
              <b class="quote-minus">-¥{{ fmtMoney(quote.packageDiscount) }}</b>
            </div>
            <div class="quote-row" v-if="Number(quote.promotionDiscount) > 0">
              <span>优惠券（{{ quote.promotionName || quote.promotionCode }}）</span>
              <b class="quote-minus">-¥{{ fmtMoney(quote.promotionDiscount) }}</b>
            </div>
            <div class="quote-row" v-if="Number(quote.bonusLessons) > 0">
              <span>赠送课时</span><b class="quote-gift">+{{ quote.bonusLessons }} 课时</b>
            </div>
            <div class="quote-row"><span>授予总课时</span><b>{{ quote.totalLessons }} 课时</b></div>
            <div class="quote-row quote-payable"><span>应收实付</span><b>¥{{ fmtMoney(quote.payable) }}</b></div>
          </div>
          <div v-else class="quote-empty">{{ quoteLoading ? '计价中...' : '请选择课时包或输入优惠码后自动算价' }}</div>
        </div>

        <el-form-item label="支付方式" prop="payType">
          <el-select v-model="form.payType"><el-option :value="2" label="模拟支付" /><el-option :value="1" label="现金" /><el-option :value="3" label="其他" /></el-select>
        </el-form-item>
        <el-form-item label="缴费类型">
          <el-select v-model="form.payCategory" clearable placeholder="自动判断（按历史缴费）" style="width:100%">
            <el-option :value="1" label="新报" />
            <el-option :value="2" label="续费" />
          </el-select>
        </el-form-item>
        <el-form-item label="支付时间" prop="payTime">
          <el-date-picker
            v-model="form.payTime"
            type="datetime"
            value-format="YYYY-MM-DDTHH:mm:ss"
            placeholder="选择支付时间"
            style="width:100%"
          />
        </el-form-item>
        <el-form-item label="备注"><el-input v-model="form.remark" /></el-form-item>
      </el-form>
      <template #footer>
        <el-button @click="dialogVisible = false">取消</el-button>
        <el-button type="primary" @click="handleCreatePayment" :loading="saving">确认收费并开通课时</el-button>
      </template>
    </el-dialog>
    <LessonAdjustDialog v-model="adjustVisible" :account="currentAccount" @adjusted="loadData" />

    <!-- 电子收据弹窗（V17）：票据样式 + 打印 -->
    <el-dialog title="电子缴费收据" v-model="receiptVisible" width="480px" class="receipt-dialog">
      <div v-if="receipt" class="receipt-sheet" id="receipt-sheet">
        <div class="rs-header">
          <div class="rs-org">{{ receipt.orgName || '机构电子收据' }}<span v-if="receipt.campus" class="rs-campus">（{{ receipt.campus }}）</span></div>
          <div class="rs-title">电子缴费收据</div>
        </div>
        <div class="rs-no-row">
          <span class="rs-label">收据编号</span>
          <span class="rs-no">{{ receipt.receiptNo || '-' }}</span>
          <span class="rs-status" :class="receipt.status === 'INVALID' ? 'rs-void' : 'rs-valid'">
            {{ receipt.status === 'INVALID' ? '已全额退费作废' : '有效' }}
          </span>
        </div>
        <table class="rs-table">
          <tbody>
            <tr><th>学员姓名</th><td>{{ receipt.studentName || '-' }}</td></tr>
            <tr><th>课程名称</th><td>{{ receipt.courseName || '-' }}</td></tr>
            <tr><th>缴费类型</th><td>{{ receipt.payCategoryText || '-' }}</td></tr>
            <tr><th>购买课时</th><td>{{ purchasedLessons }} 课时</td></tr>
            <tr v-if="Number(receipt.bonusLessons) > 0"><th>赠送课时</th><td>{{ receipt.bonusLessons }} 课时</td></tr>
            <tr v-if="receipt.originalAmount != null"><th>课程原价</th><td>¥{{ fmtMoney(receipt.originalAmount) }}</td></tr>
            <tr v-if="Number(receipt.discountAmount) > 0 && receipt.packageName">
              <th>课时包</th><td>{{ receipt.packageName }}</td>
            </tr>
            <tr v-if="Number(receipt.discountAmount) > 0">
              <th>优惠合计</th><td class="rs-discount">-¥{{ fmtMoney(receipt.discountAmount) }}</td>
            </tr>
            <tr v-if="receipt.promotionName"><th>优惠券</th><td>{{ receipt.promotionName }}</td></tr>
            <tr><th>课时单价</th><td>¥{{ fmtMoney(receipt.unitPrice) }}</td></tr>
            <tr class="rs-amount-row"><th>实付金额</th><td class="rs-amount">¥{{ fmtMoney(receipt.amount) }}</td></tr>
            <tr><th>支付方式</th><td>{{ receipt.payTypeText || '-' }}</td></tr>
            <tr><th>缴费时间</th><td>{{ fmtTime(receipt.payTime) }}</td></tr>
            <tr><th>机构地址</th><td>{{ receipt.address || '-' }}</td></tr>
            <tr><th>联系电话</th><td>{{ receipt.contactPhone || '-' }}</td></tr>
          </tbody>
        </table>
        <div class="rs-stamp">电子收据专用章</div>
      </div>
      <template #footer>
        <el-button @click="receiptVisible = false">关闭</el-button>
        <el-button type="primary" @click="printReceipt">打印收据</el-button>
      </template>
    </el-dialog>
  </div>
</template>

<script setup lang="ts">
import { ref, reactive, computed, onMounted, watch } from 'vue'
import { useRoute, useRouter } from 'vue-router'
import { ElMessage, ElMessageBox } from 'element-plus'
import { showError } from '@/utils/error'
import { paymentApi, financeOptionApi, lessonAccountApi, pricingApi } from '@/api/finance'
import ExportButton from '@/components/ExportButton.vue'
import EmptyState from '@/components/EmptyState.vue'
import LessonAdjustDialog from './components/LessonAdjustDialog.vue'
import type {
  Course, CoursePackageItem, Enrollment, LessonAccount, PaymentReceipt, PaymentRecord,
  PricingQuote, Student,
} from '@/types'

const keyword = ref(''), sortField = ref(''), sortOrder = ref('')
// 日期区间 / 支付方式（后端 /finance/payments 已支持 startDate/endDate/payType）
const dateRange = ref<[string, string] | []>([])
const payTypeFilter = ref<number | undefined>(undefined)
const router = useRouter()
const route = useRoute()
const loading = ref(false), saving = ref(false)
const tableData = ref<PaymentRecord[]>([])
const pageNum = ref(1), pageSize = ref(10), total = ref(0)
const dialogVisible = ref(false)
const studentList = ref<Student[]>([])
const courseList = ref<Course[]>([])
const enrollmentList = ref<Enrollment[]>([])
// 后端仅允许 status=2(审核通过)/3(已缴费，续费) 的报名缴费，其余状态会 409，这里提前过滤避免无效选项
const payableEnrollments = computed(() => enrollmentList.value.filter((e: Enrollment) => e.status === 2 || e.status === 3))
// 后端会强制用报名记录的 studentId/courseId 覆盖前端传值，选择报名后自动带出，禁止手工改动
function onEnrollmentChange(id: number | null) {
  const e = enrollmentList.value.find((x: Enrollment) => x.id === id)
  form.studentId = e ? e.studentId : null
  form.courseId = e ? e.courseId : null
  // 切换报名时清空套餐/优惠码与预览，避免把上一单的优惠带到新报名
  form.packageId = null
  form.promotionCode = ''
  form.bizNo = newBizNo()
  quote.value = null
  packageOptions.value = []
  if (form.courseId) loadPackages(form.courseId)
  // 原实现把课时/金额写死 24 / 2400，与所选课程无关；改为按课程单价联动
  applyCoursePricing(e?.courseId ?? null)
}

// ---- V23 套餐 / 优惠券 / 计价预览 ----
const packageOptions = ref<CoursePackageItem[]>([])
const quote = ref<PricingQuote | null>(null)
const quoteLoading = ref(false)
let quoteSeq = 0

const priced = computed(() =>
  form.packageId != null || !!(form.promotionCode && form.promotionCode.trim()))

const purchasedLessons = computed(() => {
  if (!receipt.value) return 0
  return Math.max(0, Number(receipt.value.lessonCount || 0) - Number(receipt.value.bonusLessons || 0))
})

function packageLabel(p: CoursePackageItem) {
  const gift = Number(p.giftLessons || 0)
  return `${p.name || p.lessonCount + ' 课时包'} · ${p.lessonCount} 课时${gift > 0 ? ` + 赠 ${gift}` : ''} · ¥${Number(p.price).toFixed(2)}`
}

function newBizNo(): string {
  const c = globalThis.crypto as Crypto | undefined
  if (c && typeof c.randomUUID === 'function') return c.randomUUID()
  return `biz-${Date.now()}-${Math.random().toString(16).slice(2, 10)}`
}

async function loadPackages(courseId: number) {
  try {
    const res = await pricingApi.packages(courseId)
    packageOptions.value = res.data || []
  } catch { packageOptions.value = [] }
}

function onPackageChange() {
  requestPreview()
}

async function requestPreview() {
  if (!form.courseId) { quote.value = null; return }
  if (!priced.value) { quote.value = null; return }
  const seq = ++quoteSeq
  quoteLoading.value = true
  try {
    const res = await pricingApi.preview({
      courseId: form.courseId,
      packageId: form.packageId ?? null,
      promotionCode: form.promotionCode?.trim() || undefined,
      // 选套餐后课时由套餐决定；未选套餐才传自定义课时
      lessons: form.packageId != null ? undefined : Number(form.lessonCount) || undefined,
      studentId: form.studentId ?? null,
    })
    if (seq === quoteSeq) {
      quote.value = res.data || null
      if (quote.value) {
        form.lessonCount = Number(quote.value.totalLessons)
        form.amount = Number(quote.value.payable)
      }
    }
  } catch (e) {
    if (seq === quoteSeq) {
      quote.value = null
      if (!priced.value) return
      showError(e, '计价预览失败')
    }
  } finally {
    if (seq === quoteSeq) quoteLoading.value = false
  }
}

// 单价 = 课程总价 / 课程总课时；默认买 24 课时（不超过课程总课时）
function applyCoursePricing(courseId: number | null | undefined) {
  const c = courseList.value.find((x: Course) => x.id === courseId)
  const total = Number(c?.totalLessons || 0)
  const price = Number(c?.price || 0)
  if (!total || !price) {
    form.lessonCount = 24
    form.amount = 2400
    return
  }
  const count = Math.min(24, total)
  form.lessonCount = count
  form.amount = Math.round((price / total) * count * 100) / 100
}
const form = reactive<Partial<PaymentRecord>>({
  enrollmentId: null, studentId: null, courseId: null,
  lessonCount: 24, amount: 2400, payType: 2, payTime: '', remark: '',
  packageId: null, promotionCode: '', bizNo: newBizNo(),
  payCategory: undefined,
})

// ---- 收费登记字段级校验 ----
const formRef = ref()
function validateLessonCount(_rule: unknown, value: unknown, callback: (e?: Error) => void) {
  if (priced.value) {
    if (!quote.value) return callback(new Error('请先生成计价预览（检查课时包/优惠码）'))
    return callback()
  }
  if (value == null || Number(value) <= 0) return callback(new Error('课时数必须大于 0'))
  callback()
}
function validateAmount(_rule: unknown, value: unknown, callback: (e?: Error) => void) {
  if (priced.value) {
    if (!quote.value) return callback(new Error('请先生成计价预览（检查课时包/优惠码）'))
    if (Number(quote.value.payable) <= 0) return callback(new Error('应收金额必须大于 0'))
    return callback()
  }
  if (value == null || Number(value) <= 0) return callback(new Error('缴费金额必须大于 0'))
  callback()
}
const rules = {
  enrollmentId: [{ required: true, message: '请选择报名记录', trigger: 'change' }],
  studentId: [{ required: true, message: '请选择报名记录以带出学员', trigger: 'change' }],
  lessonCount: [{ validator: validateLessonCount, trigger: 'blur' }],
  amount: [{ validator: validateAmount, trigger: 'blur' }],
  payType: [{ required: true, message: '请选择支付方式', trigger: 'change' }],
  payTime: [{ required: true, message: '请选择支付时间', trigger: 'change' }],
}

// ---- 电子收据（V17）----
const receiptVisible = ref(false)
const receipt = ref<PaymentReceipt | null>(null)

function fmtMoney(v?: number | null) {
  return v === null || v === undefined ? '--' : Number(v).toFixed(2)
}
function fmtTime(t?: string | null) {
  return t ? String(t).replace('T', ' ').slice(0, 16) : '-'
}

async function openReceipt(row: PaymentRecord) {
  try {
    const res = await paymentApi.receipt(row.id!)
    receipt.value = res.data || null
    receiptVisible.value = true
  } catch (e) {
    showError(e, '收据加载失败')
  }
}

/** 打印：仅输出收据节点内容（隐藏页面其余部分，打印结束恢复） */
function printReceipt() {
  const sheet = document.getElementById('receipt-sheet')
  if (!sheet) return
  const printWindow = window.open('', '_blank', 'width=720,height=900')
  if (!printWindow) {
    ElMessage.warning('浏览器拦截了打印窗口，请允许弹出窗口后重试')
    return
  }
  printWindow.document.write(`<!DOCTYPE html><html><head><title>电子缴费收据</title>
    <style>
      body { font-family: 'Microsoft YaHei', sans-serif; margin: 24px; color: #2D2A26; }
      .rs-header { text-align: center; border-bottom: 2px dashed #D9CFC6; padding-bottom: 12px; }
      .rs-org { font-size: 20px; font-weight: 700; }
      .rs-campus { font-size: 12px; font-weight: 400; color: #8C7E74; }
      .rs-title { display: inline-block; margin-top: 8px; font-size: 15px; color: #0E7490;
        border: 1px solid #0E7490; border-radius: 999px; padding: 2px 16px; }
      .rs-no-row { display: flex; align-items: center; gap: 8px; padding: 10px 0;
        border-bottom: 2px dashed #D9CFC6; font-size: 13px; }
      .rs-no { flex: 1; font-weight: 700; font-family: monospace; }
      .rs-valid { color: #10B981; font-weight: 700; }
      .rs-void { color: #DC2626; font-weight: 700; }
      table { width: 100%; border-collapse: collapse; }
      th, td { text-align: left; padding: 6px 4px; font-size: 13px; border-bottom: 1px solid #F0ECE8; }
      th { width: 90px; color: #8C7E74; font-weight: 400; }
      .rs-amount { font-size: 22px; color: #D97706; font-weight: 700; }
      .rs-stamp { margin-top: 16px; text-align: right; color: rgba(225,29,72,.45);
        font-size: 13px; font-weight: 700; transform: rotate(-12deg); }
    </style></head><body>${sheet.innerHTML}</body></html>`)
  printWindow.document.close()
  printWindow.focus()
  printWindow.print()
}

// 用户手工改课时数时，金额跟着重算（仍可再手工改金额）。
// 必须放在 form 定义之后：watch 的 getter 在 setup 阶段会立即执行一次
watch(() => form.lessonCount, (n) => {
  // 套餐/优惠券模式下金额由计价引擎决定，不再前端自算
  if (priced.value) {
    if (form.packageId == null) requestPreview()
    return
  }
  const c = courseList.value.find((x: Course) => x.id === form.courseId)
  const total = Number(c?.totalLessons || 0)
  const price = Number(c?.price || 0)
  if (total && price && n) {
    form.amount = Math.round((price / total) * Number(n) * 100) / 100
  }
})

async function loadOptions() {
  // 财务对 /api/edu/* 一律 403（只能超管/教务），改调财务专用只读下拉。
  // 用 allSettled：原 Promise.all 任一失败即整体 reject，连成功的响应也被丢弃，
  // 导致弹窗里学员/课程/报名全空。
  const [sRes, cRes, eRes] = await Promise.allSettled([
    financeOptionApi.students(),
    financeOptionApi.courses(),
    financeOptionApi.enrollments(),
  ])
  if (sRes.status === 'fulfilled') studentList.value = (sRes.value.data || []) as any
  if (cRes.status === 'fulfilled') courseList.value = (cRes.value.data || []) as any
  if (eRes.status === 'fulfilled') enrollmentList.value = (eRes.value.data || []) as any
  const failed = [sRes, cRes, eRes].filter(r => r.status === 'rejected').length
  if (failed) ElMessage.warning(`部分下拉数据加载失败（${failed} 项）`)
}

// ---- 调整课时入口：列表里只有学员名/课程名，需按 studentId+courseId 回查账户 ----
const adjustVisible = ref(false)
const currentAccount = ref<LessonAccount | null>(null)

/** 导出参数：与当前筛选保持一致（/export/payments 使用 startDate/endDate） */
const exportParams = computed(() => ({
  keyword: keyword.value || '',
  startDate: dateRange.value?.[0] || '',
  endDate: dateRange.value?.[1] || '',
  payType: payTypeFilter.value ?? '',
}))

/** 行内发起退费：携带学员/报名/缴费三个 ID 跳转退费页，由 RefundList 自动预填 */
function openRefund(row: PaymentRecord) {
  if (!row.enrollmentId) {
    ElMessage.warning('该缴费记录缺少报名信息，无法发起退费')
    return
  }
  router.push({
    path: '/finance/refunds',
    query: {
      studentId: row.studentId != null ? String(row.studentId) : undefined,
      enrollmentId: String(row.enrollmentId),
      paymentId: row.id != null ? String(row.id) : undefined,
    },
  })
}

/** 收费作废/冲正：二次确认 + 必填原因，成功后可看到课时回冲与报名释放 */
async function voidPayment(row: PaymentRecord) {
  if (row.status === 2) return
  let reason = ''
  try {
    const { value } = await ElMessageBox.prompt(
      `作废后将回冲 ${row.lessonCount ?? 0} 课时并释放报名关联，且不可恢复。请填写作废原因：`,
      `作废收费 #${row.id}`,
      {
        inputPlaceholder: '请输入作废原因（必填）',
        inputValidator: (v: string) => (v && v.trim() ? true : '作废原因不能为空'),
        confirmButtonText: '确认作废',
        cancelButtonText: '取消',
        type: 'warning',
      },
    )
    reason = String(value).trim()
    await paymentApi.voidPayment(row.id!, reason)
    ElMessage.success('已作废并回冲课时')
    loadData()
  } catch (e: any) {
    if (e === 'cancel' || e === 'close') return
    // INC-61：这是该报名最后一笔有效缴费，作废会连带退班，必须再确认一次
    const msg: string = e?.response?.data?.message || e?.message || ''
    if (msg.includes('最后一笔有效缴费')) {
      try {
        await ElMessageBox.confirm(
          '这是该报名最后一笔有效缴费。作废后课时将清零，并把学员移出所在班级（退班），该联动不可自动恢复。是否继续？',
          '作废将连带退班',
          { type: 'error', confirmButtonText: '仍要作废并退班', cancelButtonText: '取消' },
        )
      } catch (ce) {
        if (ce === 'cancel' || ce === 'close') return
        throw ce
      }
      try {
        await paymentApi.voidPayment(row.id!, reason || '作废收费', true)
      } catch (re) {
        showError(re, '作废收费失败')
        return
      }
      ElMessage.success('已作废并连带退班')
      loadData()
      return
    }
    showError(e, '作废收费失败')
  }
}

async function openAdjust(row: PaymentRecord) {
  if (!row.studentId || !row.courseId) {
    ElMessage.warning('该缴费记录缺少学员或课程信息')
    return
  }
  try {
    const res = await lessonAccountApi.lookup(row.studentId, row.courseId)
    currentAccount.value = res.data
    adjustVisible.value = true
  } catch (e) {
    showError(e, '未找到该学员在此课程下的课时账户')
  }
}

async function loadData() {
  loading.value = true
  try {
    const res = await paymentApi.list({ pageNum: pageNum.value, pageSize: pageSize.value, sortField: sortField.value || undefined, sortOrder: sortOrder.value || undefined,
      // 后端已支持 keyword（按学员姓名/课程名匹配）；清空时传空串而不是残留上一次的关键字
      keyword: keyword.value || '',
      startDate: dateRange.value?.[0] || undefined,
      endDate: dateRange.value?.[1] || undefined,
      payType: payTypeFilter.value } as any)
    tableData.value = res.data?.records ?? []
    total.value = res.data?.total ?? 0
  } catch (e) { showError(e, '加载收费记录失败') }
  finally { loading.value = false }
}

function handleSearch() { pageNum.value = 1; loadData() }
function resetSearch() {
  keyword.value = ''
  dateRange.value = []
  payTypeFilter.value = undefined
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

function formatLocalTime(d: Date): string {
  const pad = (n: number) => String(n).padStart(2, '0')
  // 必须输出 ISO-8601（日期与时间之间为 'T'）：后端 payTime 为 LocalDateTime 且无 @JsonFormat/全局日期配置，
  // Jackson 仅接受 'T' 分隔符，空格分隔会被拒绝为 400，导致管理端收费始终失败
  return `${d.getFullYear()}-${pad(d.getMonth() + 1)}-${pad(d.getDate())}T${pad(d.getHours())}:${pad(d.getMinutes())}:${pad(d.getSeconds())}`
}

function showPaymentDialog() {
  // 每次打开都复位表单，避免上次取消/提交后的残留值被误用到新收费单
  form.enrollmentId = null
  form.studentId = null
  form.courseId = null
  form.lessonCount = 24
  form.amount = 2400
  form.payType = 2
  form.payCategory = undefined
  form.payTime = formatLocalTime(new Date())
  form.remark = ''
  form.packageId = null
  form.promotionCode = ''
  form.bizNo = newBizNo()
  quote.value = null
  packageOptions.value = []
  formRef.value?.clearValidate()
  if (studentList.value.length === 0) loadOptions()
  dialogVisible.value = true
}

async function handleCreatePayment() {
  const valid = await formRef.value?.validate().catch(() => false)
  if (!valid) { ElMessage.warning('请检查缴费表单填写'); return }
  saving.value = true
  try {
    await paymentApi.create({
      enrollmentId: form.enrollmentId,
      studentId: form.studentId,
      courseId: form.courseId,
      lessonCount: priced.value ? quote.value!.totalLessons : form.lessonCount,
      amount: priced.value ? quote.value!.payable : form.amount,
      payType: form.payType,
      payCategory: form.payCategory,
      payTime: form.payTime || formatLocalTime(new Date()),
      remark: form.remark,
      packageId: form.packageId ?? null,
      promotionCode: form.promotionCode?.trim() || undefined,
      bizNo: form.bizNo,
    })
    ElMessage.success('收费成功，已自动开通课时账户并写入流水')
    dialogVisible.value = false
    pageNum.value = 1
    loadData()
  } catch (e) {
    showError(e, '收费失败')
  } finally { saving.value = false }
}

onMounted(async () => {
  loadData()
  // 报名列表「去收款」跳转：?enrollmentId=xx 自动打开收费弹窗并预填报名记录
  const enrollmentId = Number(route.query?.enrollmentId)
  if (Number.isFinite(enrollmentId) && enrollmentId > 0) {
    await loadOptions()
    const target = enrollmentList.value.find((e: Enrollment) => e.id === enrollmentId)
    if (!target) {
      ElMessage.warning('未找到该报名记录（可能已缴费或状态已变更）')
      return
    }
    showPaymentDialog()
    form.enrollmentId = enrollmentId
    onEnrollmentChange(enrollmentId)
  }
})
</script>

<style scoped>
/* 电子收据票据样式（弹窗内展示；打印走独立窗口，样式内联在 printReceipt 中） */
.receipt-sheet {
  position: relative;
  background: #FFFDF8;
  border: 1px solid #E8E0DA;
  border-radius: 8px;
  padding: 8px 4px 16px;
  overflow: hidden;
}
.rs-header { text-align: center; border-bottom: 2px dashed #D9CFC6; padding: 12px 16px; }
.rs-org { font-size: 18px; font-weight: 700; }
.rs-campus { font-size: 12px; font-weight: 400; color: #8C7E74; }
.rs-title {
  display: inline-block; margin-top: 8px; font-size: 14px; color: #0E7490;
  border: 1px solid #0E7490; border-radius: 999px; padding: 2px 16px;
}
.rs-no-row {
  display: flex; align-items: center; gap: 8px;
  padding: 10px 16px; background: #F7F3EE;
  border-bottom: 2px dashed #D9CFC6;
}
.rs-label { font-size: 12px; color: #8C7E74; }
.rs-no { flex: 1; font-weight: 700; font-family: monospace; }
.rs-valid { color: #10B981; font-weight: 700; font-size: 12px; }
.rs-void { color: #DC2626; font-weight: 700; font-size: 12px; }
.rs-table { width: 100%; border-collapse: collapse; }
.rs-table th, .rs-table td { text-align: left; padding: 7px 16px; font-size: 13px; border-bottom: 1px solid #F0ECE8; }
.rs-table th { width: 90px; color: #8C7E74; font-weight: 400; }
.rs-amount { font-size: 22px; color: #D97706; font-weight: 700; }
.rs-discount { color: #10B981; font-weight: 700; }
.voided-tip { font-size: 12px; color: #C0C4CC; }
.rs-stamp {
  margin: 8px 24px 0 0;
  text-align: right;
  color: rgba(225, 29, 72, 0.45);
  font-size: 13px;
  font-weight: 700;
  transform: rotate(-12deg);
}

/* V23 计价预览 */
.quote-panel {
  margin: 0 0 16px 80px;
  padding: 10px 12px;
  background: #F0F9FF;
  border: 1px solid #BAE6FD;
  border-radius: 8px;
}
.quote-rows { display: flex; flex-direction: column; gap: 4px; }
.quote-row { display: flex; justify-content: space-between; font-size: 13px; color: var(--neutral-500); }
.quote-row b { color: var(--neutral-700); font-weight: 600; }
.quote-minus { color: #10B981; }
.quote-gift { color: #0E7490; }
.quote-payable { padding-top: 6px; border-top: 1px dashed #BAE6FD; }
.quote-payable b { color: #D97706; font-size: 18px; }
.quote-empty { font-size: 13px; color: var(--neutral-400); }
</style>
