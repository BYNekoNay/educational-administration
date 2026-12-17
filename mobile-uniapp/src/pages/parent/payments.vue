<template>
  <view class="page-wrap">
    <StudentSwitcher ref="switcherRef" @change="onStudentChange" />

    <!-- Summary bar: total amount + total lessons -->
    <view class="summary-bar">
      <view class="summary-item">
        <text class="summary-value">¥{{ totalAmount }}</text>
        <text class="summary-label">累计缴费</text>
      </view>
      <view class="summary-divider"></view>
      <view class="summary-item">
        <text class="summary-value">{{ totalLessons }}</text>
        <text class="summary-label">购买课时</text>
      </view>
    </view>

    <!-- 课时账户摘要：剩余课时 / 到期日 / 历史欠费 -->
    <view class="account-bar">
      <view class="account-item">
        <text class="account-value">{{ remainingLessons }}</text>
        <text class="account-label">剩余课时</text>
      </view>
      <view class="account-divider"></view>
      <view class="account-item">
        <text class="account-value account-value-sm">{{ expireDateText }}</text>
        <text class="account-label">到期日</text>
      </view>
      <view class="account-divider"></view>
      <view class="account-item">
        <text class="account-value" :class="{ 'account-warn': arrears.hasArrears }">{{ arrearText }}</text>
        <text class="account-label">历史欠费</text>
      </view>
    </view>

    <!-- Payment cards -->
    <text class="section-header">缴费记录</text>

    <view v-if="payments.length === 0 && !firstLoaded" class="empty-state">
      <text class="empty-text">加载中...</text>
    </view>
    <view v-else-if="payments.length === 0" class="empty-state">
      <view class="ic ic-empty-box ic-inbox"></view>
      <text class="empty-text">暂无缴费记录</text>
    </view>

    <view v-for="p in payments" :key="p.id" class="payment-card" :class="{ 'payment-void': Number(p.status) === 2 }">
      <view class="card-top">
        <text class="course-name">{{ p.courseName || '课程 #' + p.courseId }}<text v-if="Number(p.status) === 2" class="tag tag-muted" style="margin-left:8px">已作废</text></text>
        <text class="pay-amount">¥{{ formatAmount(p.amount) }}</text>
      </view>
      <view class="card-detail">
        <view class="detail-row">
          <text class="detail-label">学生</text>
          <text class="detail-value">{{ p.studentName }}</text>
        </view>
        <view class="detail-row">
          <text class="detail-label">课时</text>
          <text class="detail-value">{{ p.lessonCount }} 课时</text>
        </view>
        <view class="detail-row">
          <text class="detail-label">支付方式</text>
          <text class="tag" :class="payTypeClass(p.payType)">{{ payTypeLabel(p.payType) }}</text>
        </view>
        <view class="detail-row">
          <text class="detail-label">缴费时间</text>
          <text class="detail-value">{{ formatTime(p.payTime) }}</text>
        </view>
        <view class="detail-row receipt-row">
          <text class="detail-label">电子收据</text>
          <text class="receipt-link" @click="goReceipt(p)">查看电子收据 ›</text>
        </view>
      </view>
    </view>

    <view v-if="hasMore" class="list-end" @click="loadMorePayments_">
      <text>{{ loadingMore ? '加载中...' : '上拉加载更多' }}</text>
    </view>
    <view v-else-if="payments.length > 0" class="list-end">
      <text>没有更多了</text>
    </view>
  </view>
</template>

<script setup>
import { ref, computed, onMounted } from 'vue'
import { onReachBottom, onShow } from '@dcloudio/uni-app'
import { api, getCurrentStudentId } from '@/utils/request'
import { parseDate } from '@/utils/date'
import { getErrorMessage } from '@/utils/error'
import { useInfiniteList, fetchAllPages, normalizePage } from '@/utils/pagination'
import StudentSwitcher from '@/components/StudentSwitcher.vue'

const PAGE_SIZE = 20
const studentId = ref(getCurrentStudentId())
const accounts = ref([])
const arrears = ref({ arrearLessons: 0, arrearAmount: 0, hasArrears: false })
const firstLoaded = ref(false)
// 分页列表只含已加载记录；顶部「累计缴费/购买课时」需全量口径，单独汇总
const summary = ref(null)

const {
  list: payments,
  hasMore,
  loading: loadingMore,
  reset: resetPayments,
  loadMore: loadMorePayments,
} = useInfiniteList(async ({ pageNum, pageSize }) => {
  const sid = studentId.value
  if (!sid) return { records: [], total: 0 }
  const res = await api({
    url: `/api/parent/payments?studentId=${sid}&pageNum=${pageNum}&pageSize=${pageSize}`,
  })
  return normalizePage(res.data)
}, { pageSize: PAGE_SIZE })

const remainingLessons = computed(() =>
  Number(accounts.value.reduce((sum, a) => sum + (Number(a.remainingLessons) || 0), 0).toFixed(2))
)

const expireDateText = computed(() => {
  const dates = accounts.value
    .map(a => a.expireDate)
    .filter(Boolean)
    .sort()
  return dates.length ? dates[0] : '—'
})

const arrearText = computed(() => {
  if (!arrears.value.hasArrears) return '无'
  return `${Number(arrears.value.arrearLessons || 0)} 课时`
})

function goReceipt(p) {
  uni.navigateTo({ url: `/pages/parent/receipt?paymentId=${p.id}` })
}

function sumOf(rows, field) {
  return rows.reduce((sum, p) => sum + (Number(p[field]) || 0), 0)
}

const totalAmount = computed(() => {
  const amount = summary.value ? summary.value.amount : sumOf(payments.value.filter((p) => Number(p.status) !== 2), 'amount')
  return amount.toFixed(2)
})

const totalLessons = computed(() => {
  return summary.value ? summary.value.lessons : sumOf(payments.value.filter((p) => Number(p.status) !== 2), 'lessonCount')
})

function payTypeLabel(type) {
  const map = { 1: '现金', 2: '模拟支付', 3: '其他' }
  return map[type] || '未知'
}

function payTypeClass(type) {
  const map = { 1: 'tag-success', 2: 'tag-primary', 3: 'tag-muted' }
  return map[type] || 'tag-muted'
}

function formatAmount(amount) {
  return (Number(amount) || 0).toFixed(2)
}

function formatTime(t) {
  if (!t) return '-'
  const d = parseDate(t)
  if (!d) return t
  const pad = (n) => String(n).padStart(2, '0')
  return `${d.getFullYear()}-${pad(d.getMonth() + 1)}-${pad(d.getDate())} ${pad(d.getHours())}:${pad(d.getMinutes())}`
}

/** 切换孩子时必须先清空旧状态：resetPayments 失败会被吞掉，否则新孩子名下会残留上一个孩子的列表与合计 */
function resetStudentState() {
  payments.value = []
  accounts.value = []
  arrears.value = { arrearLessons: 0, arrearAmount: 0, hasArrears: false }
  summary.value = null
  firstLoaded.value = false
}

function onStudentChange(id) {
  if (String(id) === String(studentId.value)) return
  studentId.value = id
  resetStudentState()
  loadData()
}

/** 顶部摘要需要全量缴费记录，逐页拉取后汇总（后端无家长端汇总接口） */
async function loadSummary(sid) {
  try {
    const all = await fetchAllPages(async ({ pageNum, pageSize }) => {
      const res = await api({
        url: `/api/parent/payments?studentId=${sid}&pageNum=${pageNum}&pageSize=${pageSize}`,
      })
      return normalizePage(res.data)
    }, { pageSize: 200 })
    if (sid !== studentId.value) return
    const valid = all.filter((p) => Number(p.status) !== 2)
    summary.value = { amount: sumOf(valid, 'amount'), lessons: sumOf(valid, 'lessonCount') }
  } catch (e) {
    // 汇总失败时回退为「已加载记录合计」，不阻塞列表
    if (sid === studentId.value) summary.value = null
  }
}

async function loadData() {
  if (!studentId.value) {
    resetStudentState()
    firstLoaded.value = true
    return
  }
  const sid = studentId.value
  // 列表/合计先清空：任何一个子请求失败都不会让上一个孩子的数据继续挂在新孩子名下
  resetStudentState()
  const [, accountRes, arrearRes] = await Promise.all([
    resetPayments().catch(() => null),
    api({ url: `/api/finance/parent/students/${sid}/lesson-account` }).catch(() => null),
    api({ url: `/api/finance/parent/students/${sid}/arrears` }).catch(() => null),
    loadSummary(sid),
  ])
  // 多子女快速切换：过期响应不得覆盖当前学员
  if (sid !== studentId.value) return
  accounts.value = accountRes?.data || []
  arrears.value = arrearRes?.data || { arrearLessons: 0, arrearAmount: 0, hasArrears: false }
  firstLoaded.value = true
}

async function loadMorePayments_() {
  if (!hasMore.value || loadingMore.value) return
  try {
    await loadMorePayments()
  } catch (e) {
    if (!e || !e._handled) uni.showToast({ title: getErrorMessage(e, '加载失败'), icon: 'none' })
  }
}

onMounted(loadData)
onReachBottom(loadMorePayments_)
const switcherRef = ref(null)
onShow(() => { switcherRef.value?.refresh?.() })
</script>

<style scoped>
@import '@/styles/content.css';

/* ─── Summary Bar ─── */
.summary-bar {
  display: flex;
  align-items: center;
  justify-content: center;
  margin: 24rpx 24rpx 0;
  padding: 32rpx 0;
  background: linear-gradient(135deg, #0E7490, #06B6D4);
  border-radius: 24rpx;
  box-shadow: 0 6rpx 24rpx rgba(14, 116, 144, 0.2);
}

.summary-item {
  flex: 1;
  display: flex;
  flex-direction: column;
  align-items: center;
}

.summary-value {
  font-size: 48rpx;
  font-weight: 700;
  color: #FFFFFF;
  line-height: 1.2;
}

.summary-label {
  font-size: 22rpx;
  color: rgba(255, 255, 255, 0.75);
  margin-top: 6rpx;
}

.summary-divider {
  width: 2rpx;
  height: 56rpx;
  background: rgba(255, 255, 255, 0.25);
  border-radius: 2rpx;
}

/* ─── 课时账户摘要 ─── */
.account-bar {
  display: flex;
  align-items: center;
  margin: 16rpx 24rpx 0;
  padding: 22rpx 12rpx;
  background: #FFFFFF;
  border: 1rpx solid #E8E0DA;
  border-radius: 20rpx;
  box-shadow: 0 4rpx 16rpx rgba(45, 42, 38, 0.04);
}

.account-item {
  flex: 1;
  display: flex;
  flex-direction: column;
  align-items: center;
  min-width: 0;
}

.account-value {
  font-size: 32rpx;
  font-weight: 700;
  color: #0E7490;
  line-height: 1.2;
}

.account-value-sm {
  font-size: 26rpx;
  font-weight: 600;
}

.account-warn {
  color: #D97706;
}

.account-label {
  font-size: 21rpx;
  color: #8C7E74;
  margin-top: 6rpx;
}

.account-divider {
  width: 1rpx;
  height: 44rpx;
  background: #F0ECE8;
}

/* ─── Empty State ─── */
.empty-state {
  display: flex;
  flex-direction: column;
  align-items: center;
  padding: 64rpx 0;
}

.empty-icon {
  font-size: 64rpx;
  margin-bottom: 16rpx;
}

.empty-text {
  font-size: 28rpx;
  color: #8C7E74;
}

/* ─── Payment Card ─── */
.payment-card {
  background: #FFFFFF;
  margin: 16rpx 24rpx;
  border-radius: 28rpx;
  padding: 32rpx;
  box-shadow: 0 4rpx 20rpx rgba(45, 42, 38, 0.06);
  border: 1rpx solid #E8E0DA;
}

.card-top {
  display: flex;
  justify-content: space-between;
  align-items: center;
  margin-bottom: 24rpx;
  padding-bottom: 24rpx;
  border-bottom: 1rpx solid #F0ECE8;
}

.course-name {
  font-size: 32rpx;
  font-weight: 600;
  color: #2D2A26;
  flex: 1;
  min-width: 0;
  overflow: hidden;
  text-overflow: ellipsis;
  white-space: nowrap;
}

.pay-amount {
  font-size: 40rpx;
  font-weight: 700;
  color: #0E7490;
  flex-shrink: 0;
  margin-left: 16rpx;
}

/* ─── Detail Rows ─── */
.card-detail {
  display: flex;
  flex-direction: column;
  gap: 16rpx;
}

.detail-row {
  display: flex;
  justify-content: space-between;
  align-items: center;
}

.detail-label {
  font-size: 24rpx;
  color: #8C7E74;
}

.detail-value {
  font-size: 24rpx;
  color: #4D4139;
  font-weight: 500;
}

.receipt-row {
  margin-top: 8rpx;
  padding-top: 12rpx;
  border-top: 1rpx dashed #E8E0DA;
}

.receipt-link {
  font-size: 24rpx;
  color: #0E7490;
  font-weight: 600;
}

.list-end {
  text-align: center;
  padding: 24rpx 0 40rpx;
  font-size: 22rpx;
  color: #B8ADA4;
}
</style>
