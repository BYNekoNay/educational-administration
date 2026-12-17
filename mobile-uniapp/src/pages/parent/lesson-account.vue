<template>
  <view class="page-wrap">
    <StudentSwitcher ref="switcherRef" @change="onStudentChange" />

    <!-- Summary header -->
    <view class="summary-bar">
      <view class="summary-item">
        <text class="summary-value">{{ totalRemaining }}</text>
        <text class="summary-label">剩余总课时</text>
      </view>
      <view class="summary-divider"></view>
      <view class="summary-item">
        <text class="summary-value">{{ accounts.length }}</text>
        <text class="summary-label">在学课程</text>
      </view>
    </view>

    <!-- Account cards with progress -->
    <text class="section-header">课时账户</text>

    <view v-if="accounts.length === 0" class="empty-state">
      <view class="ic ic-empty-box ic-inbox"></view>
      <text class="empty-text">暂无课时账户</text>
    </view>

    <view v-for="a in accounts" :key="a.id" class="account-card">
      <!-- Card header: course name + expiry -->
      <view class="card-top">
        <view class="course-info">
          <text class="course-name">{{ a.courseName || '课程 #' + a.courseId }}</text>
          <text class="expire-tag" :class="{ 'expire-warn': isExpiringSoon(a) }">
            {{ a.expireDate ? '有效期至 ' + a.expireDate : '永久有效' }}
          </text>
        </view>
      </view>

      <!-- Progress bar section -->
      <view class="progress-section">
        <view class="progress-header">
          <text class="progress-label">消耗进度</text>
          <text class="progress-percent" :class="progressColorClass(a)">{{ calcPercent(a) }}%</text>
        </view>
        <view class="progress-track">
          <view
            class="progress-fill"
            :class="progressBarClass(a)"
            :style="{ width: calcPercent(a) + '%' }"
          ></view>
        </view>
        <view class="progress-meta">
          <text class="meta-consumed">已消耗 {{ calcConsumed(a) }} 课时</text>
          <text class="meta-total">共 {{ a.totalLessons }} 课时</text>
        </view>
      </view>

      <!-- Remaining stat + 一键续费 -->
      <view class="remaining-row">
        <view class="remaining-info">
          <text class="remaining-value" :class="remainingColorClass(a)">{{ a.remainingLessons }}</text>
          <text class="remaining-label">剩余课时</text>
        </view>
        <view class="remaining-actions">
          <view class="remaining-badge" v-if="a.remainingLessons <= 0">
            <text class="badge-text">已用完</text>
          </view>
          <view class="remaining-badge badge-low" v-else-if="a.remainingLessons <= 3">
            <text class="badge-text">即将用完</text>
          </view>
          <view class="remaining-badge badge-ok" v-else>
            <text class="badge-text">正常</text>
          </view>
          <button
            v-if="a.coursePrice != null && a.courseTotalLessons > 0"
            class="btn-primary renew-btn"
            @click="openRenew(a)"
          >一键续费</button>
        </view>
      </view>
    </view>

    <!-- 一键续费弹窗 -->
    <view v-if="renewTarget" class="overlay" @click="renewTarget = null">
      <view class="renew-panel" @click.stop>
        <view class="renew-header">
          <text class="renew-title">一键续费</text>
          <text class="renew-close" @click="renewTarget = null">×</text>
        </view>
        <scroll-view scroll-y class="renew-body">
          <text class="renew-course">{{ renewTarget.courseName || ('课程 #' + renewTarget.courseId) }}</text>
          <text class="renew-meta">当前剩余 {{ renewTarget.remainingLessons }} 课时</text>

          <!-- 阶梯课时包（V23） -->
          <text class="renew-label">选择课时包</text>
          <view v-if="packages.length > 0" class="pkg-list">
            <view
              v-for="p in packages"
              :key="p.id"
              class="pkg-card"
              :class="{ active: selectedPackageId === p.id }"
              @click="pickPackage(p.id)"
            >
              <text class="pkg-name">{{ p.name || (p.lessonCount + ' 课时包') }}</text>
              <text class="pkg-desc">
                {{ p.lessonCount }} 课时<text v-if="Number(p.giftLessons) > 0"> + 赠 {{ p.giftLessons }}</text>
              </text>
              <text class="pkg-price">¥{{ Number(p.price).toFixed(2) }}</text>
            </view>
          </view>
          <text v-else class="pkg-empty">该课程暂无课时包，按课时自由购买</text>

          <text class="renew-label">选择课时档位（不使用课时包时生效）</text>
          <view class="chips">
            <text
              v-for="opt in quickLessons"
              :key="opt" class="chip"
              :class="{ active: selectedPackageId == null && lessons === opt }"
              @click="pickLessons(opt)"
            >{{ opt }} 节</text>
          </view>
          <input v-model.number="lessons" type="number" placeholder="或自定义课时数（1~200）"
                 class="renew-input" :disabled="selectedPackageId != null" @input="schedulePreview" />

          <text class="renew-label">优惠码</text>
          <input v-model="promoCode" placeholder="选填，如 WELCOME50" class="renew-input"
                 @input="schedulePreview" />

          <!-- 统一计价预览（V23）：彻底移除前端浮点自算 -->
          <view class="quote-box">
            <view v-if="quoteLoading" class="quote-loading">计价中...</view>
            <template v-else-if="quote">
              <view class="quote-row"><text>课程原价</text><text>¥{{ money(quote.originalAmount) }}</text></view>
              <view class="quote-row" v-if="Number(quote.packageDiscount) > 0">
                <text>套餐优惠</text><text class="quote-minus">-¥{{ money(quote.packageDiscount) }}</text>
              </view>
              <view class="quote-row" v-if="Number(quote.promotionDiscount) > 0">
                <text>优惠券</text><text class="quote-minus">-¥{{ money(quote.promotionDiscount) }}</text>
              </view>
              <view class="quote-row" v-if="Number(quote.bonusLessons) > 0">
                <text>赠送课时</text><text class="quote-gift">+{{ quote.bonusLessons }} 课时</text>
              </view>
              <view class="quote-row"><text>授予总课时</text><text>{{ quote.totalLessons }} 课时</text></view>
            </template>
            <view v-else class="quote-empty">请选择课时包/课时并确认优惠码</view>
          </view>

          <view class="amount-row">
            <text class="amount-label">应付金额</text>
            <text class="amount-value">¥{{ quote ? money(quote.payable) : '--' }}</text>
          </view>
          <text class="amount-tip">金额由机构统一计价引擎核算，模拟支付不产生真实扣款</text>
        </scroll-view>
        <view class="renew-actions">
          <button class="btn-primary" :disabled="renewing || quoteLoading" @click="doRenew">
            {{ renewing ? '支付中...' : quoteLoading ? '计价中...' : '确认并模拟支付' }}
          </button>
        </view>
      </view>
    </view>

    <!-- Flow records -->
    <text class="section-header">课时流水</text>

    <view v-if="flows.length === 0 && !flowsLoaded" class="empty-state">
      <text class="empty-text">加载中...</text>
    </view>
    <view v-else-if="flows.length === 0" class="empty-state">
      <view class="ic ic-empty-box ic-clipboard"></view>
      <text class="empty-text">暂无流水记录</text>
    </view>

    <view v-else class="cell-group">
      <view v-for="f in flows" :key="f.id" class="cell">
        <view class="cell-body">
          <text class="cell-title">{{ f.remark || '无备注' }}</text>
          <text class="cell-desc">余额 {{ f.afterBalance }}</text>
        </view>
        <view class="cell-footer">
          <text class="tag" :class="Number(f.changeAmount) >= 0 ? 'tag-success' : 'tag-danger'">
            {{ Number(f.changeAmount) >= 0 ? '+' + f.changeAmount : f.changeAmount }}
          </text>
        </view>
      </view>
    </view>

    <view v-if="flowsHasMore" class="list-end" @click="loadMoreFlows_">
      <text>{{ flowsLoading ? '加载中...' : '上拉加载更多' }}</text>
    </view>
    <view v-else-if="flows.length > 0" class="list-end">
      <text>没有更多了</text>
    </view>
  </view>
</template>

<script setup>
import { ref, computed, onMounted, onUnmounted, watch } from 'vue'
import { onReachBottom, onShow } from '@dcloudio/uni-app'
import { api, getCurrentStudentId } from '@/utils/request'
import { getErrorMessage } from '@/utils/error'
import { useInfiniteList, normalizePage } from '@/utils/pagination'
import StudentSwitcher from '@/components/StudentSwitcher.vue'

const PAGE_SIZE = 20
const accounts = ref([])
const studentId = ref(getCurrentStudentId())
const flowsLoaded = ref(false)

const {
  list: flows,
  hasMore: flowsHasMore,
  loading: flowsLoading,
  reset: resetFlows,
  loadMore: loadMoreFlows,
} = useInfiniteList(async ({ pageNum, pageSize }) => {
  const sid = studentId.value
  if (!sid) return { records: [], total: 0 }
  const res = await api({
    url: `/api/finance/parent/students/${sid}/lesson-flows?pageNum=${pageNum}&pageSize=${pageSize}`,
  })
  return normalizePage(res.data)
}, { pageSize: PAGE_SIZE })

const totalRemaining = computed(() => {
  return Number(accounts.value.reduce((sum, a) => sum + (Number(a.remainingLessons) || 0), 0).toFixed(2))
})

function calcConsumed(a) {
  const total = Number(a.totalLessons) || 0
  const remaining = Number(a.remainingLessons) || 0
  return Math.max(0, Number((total - remaining).toFixed(2)))
}

function calcPercent(a) {
  const total = Number(a.totalLessons) || 0
  if (total === 0) return 0
  const consumed = calcConsumed(a)
  return Math.min(100, Math.round((consumed / total) * 100))
}

function isExpiringSoon(a) {
  if (!a.expireDate) return false
  // 'YYYY-MM-DD' 直接 new Date 会按 UTC 零点解析，东八区会偏差一整天；
  // 转成 'YYYY/MM/DD' 按本地时间解析（iOS Safari 亦兼容）
  const expire = new Date(String(a.expireDate).replace(/-/g, '/'))
  const now = new Date()
  const diff = (expire - now) / (1000 * 60 * 60 * 24)
  return diff <= 30 && diff > 0
}

function progressColorClass(a) {
  const pct = calcPercent(a)
  if (pct >= 90) return 'percent-danger'
  if (pct >= 70) return 'percent-warning'
  return 'percent-normal'
}

function progressBarClass(a) {
  const pct = calcPercent(a)
  if (pct >= 90) return 'bar-danger'
  if (pct >= 70) return 'bar-warning'
  return 'bar-normal'
}

function remainingColorClass(a) {
  const r = Number(a.remainingLessons) || 0
  if (r <= 0) return 'remain-empty'
  if (r <= 3) return 'remain-low'
  return 'remain-ok'
}

function onStudentChange(id) {
  studentId.value = id
  flowsLoaded.value = false
  // 清空旧账户与流水：resetFlows 失败时不残留上一个孩子的课时数据
  accounts.value = []
  flows.value = []
  loadData()
}

// ---- 一键续费（V23：套餐 + 优惠码 + 服务端计价） ----
const renewTarget = ref(null)
const lessons = ref(20)
const renewing = ref(false)
const quickLessons = [10, 20, 40]
const packages = ref([])
const selectedPackageId = ref(null)
const promoCode = ref('')
const quote = ref(null)
const quoteLoading = ref(false)
// 同一笔续费的幂等键：打开弹窗时生成，失败重试/误触连点复用同一个值；成功后清空
const renewBizNo = ref('')
let quoteSeq = 0
let previewTimer = null

function money(v) {
  if (v === null || v === undefined || v === '') return '--'
  return Number(v).toFixed(2)
}

function newBizNo() {
  const c = globalThis.crypto
  if (c && typeof c.randomUUID === 'function') return c.randomUUID()
  return `biz-${Date.now()}-${Math.random().toString(16).slice(2, 10)}`
}

async function loadPackages(a) {
  try {
    const r = await api({ url: `/api/finance/parent/courses/${a.courseId}/packages` })
    packages.value = r.data || []
  } catch (e) {
    packages.value = []
  }
}

function openRenew(a) {
  renewTarget.value = a
  lessons.value = 20
  selectedPackageId.value = null
  promoCode.value = ''
  quote.value = null
  renewBizNo.value = newBizNo()
  loadPackages(a)
  requestPreview()
}

function pickLessons(n) {
  selectedPackageId.value = null
  lessons.value = n
  requestPreview()
}

function pickPackage(id) {
  selectedPackageId.value = selectedPackageId.value === id ? null : id
  requestPreview()
}

/** 输入防抖 250ms，避免逐字符打接口 */
function schedulePreview() {
  if (previewTimer) clearTimeout(previewTimer)
  previewTimer = setTimeout(requestPreview, 250)
}

// 页面卸载时清理未触发的防抖定时器：否则离开页面后仍会拿旧参数请求报价并写已销毁的组件状态
onUnmounted(() => {
  if (previewTimer) {
    clearTimeout(previewTimer)
    previewTimer = null
  }
})

async function requestPreview() {
  const a = renewTarget.value
  if (!a) return
  const n = Number(lessons.value)
  if (selectedPackageId.value == null && (!Number.isFinite(n) || !Number.isInteger(n) || n < 1 || n > 200)) {
    quote.value = null
    return
  }
  const seq = ++quoteSeq
  quoteLoading.value = true
  try {
    const r = await api({
      url: '/api/finance/pricing/preview',
      method: 'POST',
      data: {
        studentId: studentId.value,
        courseId: a.courseId,
        packageId: selectedPackageId.value,
        promotionCode: promoCode.value.trim() || undefined,
        lessons: selectedPackageId.value == null ? n : undefined,
      },
    })
    if (seq === quoteSeq) quote.value = r.data || null
  } catch (e) {
    if (seq === quoteSeq) quote.value = null
    if (!e || !e._handled) uni.showToast({ title: getErrorMessage(e, '计价失败'), icon: 'none' })
  } finally {
    if (seq === quoteSeq) quoteLoading.value = false
  }
}

// 弹窗内切换学员时作废当前预览
watch(studentId, () => { if (renewTarget.value) requestPreview() })

async function doRenew() {
  const a = renewTarget.value
  if (!a || renewing.value || quoteLoading.value) return
  if (!quote.value) {
    return uni.showToast({ title: '请先生成计价预览', icon: 'none' })
  }
  const n = Number(lessons.value)
  if (selectedPackageId.value == null && (!Number.isFinite(n) || !Number.isInteger(n) || n < 1 || n > 200)) {
    return uni.showToast({ title: '课时数须为 1~200 的整数', icon: 'none' })
  }
  renewing.value = true
  try {
    if (!renewBizNo.value) renewBizNo.value = newBizNo()
    const r = await api({
      url: '/api/finance/parent/renewals',
      method: 'POST',
      data: {
        studentId: studentId.value,
        courseId: a.courseId,
        lessons: selectedPackageId.value == null ? n : undefined,
        packageId: selectedPackageId.value,
        promotionCode: promoCode.value.trim() || undefined,
        bizNo: renewBizNo.value,
        payMethod: 'WECHAT',
      }
    })
    renewBizNo.value = ''
    uni.showToast({ title: '续费成功', icon: 'success' })
    renewTarget.value = null
    await loadData()
    // 续费后直达电子收据页（后端返回 paymentId）
    if (r.data && r.data.paymentId) {
      uni.navigateTo({ url: `/pages/parent/receipt?paymentId=${r.data.paymentId}` })
    }
  } catch (e) {
    if (!e || !e._handled) uni.showToast({ title: getErrorMessage(e, '续费失败'), icon: 'none' })
  } finally {
    renewing.value = false
  }
}

async function loadData() {
  if (!studentId.value) {
    flowsLoaded.value = true
    return
  }
  const sid = studentId.value
  try {
    const [aR] = await Promise.all([
      api({ url: `/api/finance/parent/students/${sid}/lesson-account` }),
      resetFlows(),
    ])
    // 竞态守卫：加载期间切换学员时丢弃旧学员响应，避免账户/流水串号
    if (sid !== studentId.value) return
    accounts.value = aR.data || []
  } catch (e) {
    // request.js 已对业务/HTTP 错误弹过提示（_handled），此处仅兜底未处理异常
    if (!e || !e._handled) uni.showToast({ title: getErrorMessage(e, '加载失败'), icon: 'none' })
  } finally {
    // 失败也要结束加载态，否则页面会一直停在骨架屏/loading，无法重试
    if (sid === studentId.value) flowsLoaded.value = true
  }
}

async function loadMoreFlows_() {
  if (!flowsHasMore.value || flowsLoading.value) return
  try {
    await loadMoreFlows()
  } catch (e) {
    if (!e || !e._handled) uni.showToast({ title: getErrorMessage(e, '加载失败'), icon: 'none' })
  }
}

onMounted(loadData)
onReachBottom(loadMoreFlows_)
const switcherRef = ref(null)
onShow(() => { switcherRef.value?.refresh?.() })
</script>

<style scoped>
@import '@/styles/content.css';

.list-end {
  text-align: center;
  padding: 24rpx 0 40rpx;
  font-size: 22rpx;
  color: #B8ADA4;
}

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

/* ─── Account Card ─── */
.account-card {
  background: #FFFFFF;
  margin: 16rpx 24rpx;
  border-radius: 28rpx;
  padding: 32rpx;
  box-shadow: 0 4rpx 20rpx rgba(45, 42, 38, 0.06);
  border: 1rpx solid #E8E0DA;
}

.card-top {
  margin-bottom: 28rpx;
}

.course-name {
  display: block;
  font-size: 32rpx;
  font-weight: 600;
  color: #2D2A26;
  margin-bottom: 8rpx;
}

.expire-tag {
  display: inline-block;
  font-size: 22rpx;
  color: #8C7E74;
  background: #F5F0ED;
  padding: 4rpx 16rpx;
  border-radius: 20rpx;
}

.expire-warn {
  color: #D97706;
  background: #FEF3C7;
}

/* ─── Progress Bar ─── */
.progress-section {
  margin-bottom: 28rpx;
}

.progress-header {
  display: flex;
  justify-content: space-between;
  align-items: center;
  margin-bottom: 12rpx;
}

.progress-label {
  font-size: 24rpx;
  color: #8C7E74;
}

.progress-percent {
  font-size: 28rpx;
  font-weight: 700;
}

.percent-normal { color: #0E7490; }
.percent-warning { color: #D97706; }
.percent-danger { color: #DC2626; }

.progress-track {
  height: 16rpx;
  background: #F0ECE8;
  border-radius: 8rpx;
  overflow: hidden;
}

.progress-fill {
  height: 100%;
  border-radius: 8rpx;
  transition: width 0.6s cubic-bezier(0.25, 1, 0.5, 1);
  min-width: 4rpx;
}

.bar-normal {
  background: linear-gradient(90deg, #0E7490, #06B6D4);
}

.bar-warning {
  background: linear-gradient(90deg, #D97706, #F59E0B);
}

.bar-danger {
  background: linear-gradient(90deg, #DC2626, #F87171);
}

.progress-meta {
  display: flex;
  justify-content: space-between;
  margin-top: 10rpx;
}

.meta-consumed {
  font-size: 22rpx;
  color: #8C7E74;
}

.meta-total {
  font-size: 22rpx;
  color: #8C7E74;
}

/* ─── Remaining Row ─── */
.remaining-row {
  display: flex;
  justify-content: space-between;
  align-items: center;
  padding-top: 24rpx;
  border-top: 1rpx solid #F0ECE8;
}

.remaining-info {
  display: flex;
  align-items: baseline;
  gap: 8rpx;
}

.remaining-value {
  font-size: 44rpx;
  font-weight: 700;
  line-height: 1;
}

.remain-ok { color: #0E7490; }
.remain-low { color: #D97706; }
.remain-empty { color: #999; }

.remaining-label {
  font-size: 24rpx;
  color: #8C7E74;
}

/* ─── Status Badge ─── */
.remaining-badge {
  padding: 6rpx 20rpx;
  border-radius: 20rpx;
}

.remaining-actions {
  display: flex;
  align-items: center;
  gap: 16rpx;
}

.renew-btn {
  font-size: 24rpx;
  padding: 8rpx 24rpx;
  line-height: 1.6;
}

/* ─── 一键续费弹窗 ─── */
.overlay {
  position: fixed;
  inset: 0;
  background: rgba(0,0,0,.4);
  display: flex;
  align-items: flex-end;
  justify-content: center;
  z-index: 999;
}
.renew-panel {
  width: 100%;
  max-height: 85vh;
  background: #FFF;
  border-radius: 24rpx 24rpx 0 0;
  overflow: hidden;
  display: flex;
  flex-direction: column;
}
.renew-header {
  display: flex;
  justify-content: space-between;
  align-items: center;
  padding: 32rpx 32rpx 8rpx;
}
.renew-title { font-size: 32rpx; font-weight: 700; color: #2D2A26; }
.renew-close { font-size: 40rpx; color: #C4B8AE; padding: 8rpx; }
.renew-body { padding: 0 32rpx; }
.renew-course { font-size: 30rpx; font-weight: 600; color: #2D2A26; display: block; margin-top: 8rpx; }
.renew-meta { font-size: 24rpx; color: #8C7E74; display: block; margin: 8rpx 0 20rpx; }
.renew-label { font-size: 24rpx; color: #8C7E74; display: block; margin-bottom: 12rpx; }
.chips { display: flex; gap: 16rpx; margin-bottom: 20rpx; }
.chip {
  font-size: 28rpx;
  color: #8C7E74;
  background: #F5F0ED;
  padding: 12rpx 36rpx;
  border-radius: 999rpx;
}
.chip.active { background: #0E7490; color: #FFF; }
.renew-input {
  width: 100%;
  padding: 16rpx 20rpx;
  box-sizing: border-box;
  border: 1rpx solid #E8E0DA;
  border-radius: 8rpx;
  font-size: 26rpx;
  margin-bottom: 20rpx;
}

/* V23 课时包卡片 */
.pkg-list { display: flex; flex-wrap: wrap; gap: 16rpx; margin-bottom: 20rpx; }
.pkg-card {
  flex: 1 1 30%;
  min-width: 190rpx;
  padding: 18rpx 16rpx;
  background: #F5F0ED;
  border: 2rpx solid transparent;
  border-radius: 16rpx;
  display: flex;
  flex-direction: column;
  gap: 6rpx;
}
.pkg-card.active { background: #E0F5F9; border-color: #0E7490; }
.pkg-name { font-size: 26rpx; font-weight: 600; color: #2D2A26; }
.pkg-desc { font-size: 22rpx; color: #8C7E74; }
.pkg-price { font-size: 28rpx; font-weight: 700; color: #D97706; }
.pkg-empty { font-size: 24rpx; color: #C4B8AE; display: block; margin-bottom: 20rpx; }

/* V23 计价明细 */
.quote-box {
  margin-top: 8rpx;
  padding: 20rpx 24rpx;
  background: #F0F9FF;
  border: 1rpx solid #BAE6FD;
  border-radius: 14rpx;
}
.quote-row {
  display: flex;
  justify-content: space-between;
  font-size: 24rpx;
  color: #4D4139;
  padding: 6rpx 0;
}
.quote-minus { color: #10B981; font-weight: 600; }
.quote-gift { color: #0E7490; font-weight: 600; }
.quote-loading, .quote-empty { font-size: 24rpx; color: #8C7E74; }
.amount-row {
  display: flex;
  justify-content: space-between;
  align-items: baseline;
  margin-top: 24rpx;
  padding-top: 20rpx;
  border-top: 1rpx dashed #E8E0DA;
}
.amount-label { font-size: 26rpx; color: #8C7E74; }
.amount-value { font-size: 44rpx; font-weight: 700; color: #D97706; }
.amount-tip { font-size: 22rpx; color: #C4B8AE; display: block; margin-top: 8rpx; }
.renew-actions { padding: 24rpx 32rpx 48rpx; }

.badge-ok {
  background: #E0F5F9;
}
.badge-ok .badge-text {
  color: #0E7490;
  font-size: 22rpx;
  font-weight: 500;
}

.badge-low {
  background: #FEF3C7;
}
.badge-low .badge-text {
  color: #D97706;
  font-size: 22rpx;
  font-weight: 500;
}

.remaining-badge:first-of-type {
  background: #F5F0ED;
}
.remaining-badge:first-of-type .badge-text {
  color: #999;
  font-size: 22rpx;
  font-weight: 500;
}
</style>
