<template>
  <view class="page-wrap">
    <StudentSwitcher ref="switcherRef" @change="onStudentChange" />
    <text class="page-title">报名记录</text>
    <text class="page-sub">查看报名状态与审核进度</text>

    <!-- Tab filter -->
    <view class="tab-bar">
      <view
        v-for="(tab, idx) in tabs"
        :key="idx"
        class="tab-item"
        :class="{ active: activeTab === idx }"
        @click="switchTab(idx)"
      >{{ tab }}</view>
    </view>

    <!-- 课程 / 日期区间筛选：父接口仅支持 studentId，其余条件在已加载全量数据上本地过滤 -->
    <view class="filter-row">
      <picker mode="selector" :range="courseLabels" :value="courseIndex" @change="onCourseChange">
        <view class="filter-item">{{ courseLabel }} ▾</view>
      </picker>
      <picker mode="date" :value="dateFrom" @change="onDateFromChange">
        <view class="filter-item" :class="{ active: !!dateFrom }">{{ dateFrom || '开始日期' }}</view>
      </picker>
      <text class="filter-sep">至</text>
      <picker mode="date" :value="dateTo" @change="onDateToChange">
        <view class="filter-item" :class="{ active: !!dateTo }">{{ dateTo || '结束日期' }}</view>
      </picker>
      <text v-if="hasExtraFilter" class="filter-reset" @click="resetExtraFilters">重置</text>
    </view>
    <text v-if="extraFilterActive" class="filter-hint">筛选需完整比对，已加载全部 {{ list.length }} 条报名记录</text>

    <!-- Empty state -->
    <view v-if="filteredList.length === 0 && !hasMore && !loadingMore" class="empty-state">
      <text>暂无报名记录</text>
    </view>
    <view v-else-if="filteredList.length === 0 && loadingMore" class="empty-state">
      <text>加载中...</text>
    </view>

    <!-- Enrollment cards list -->
    <view
      v-for="e in filteredList"
      :key="e.id"
      class="enrollment-card content-card"
      :class="{ 'card-pending-payment': e.status === 2 }"
    >
      <!-- Card header: course name + status tag -->
      <view class="card-header">
        <text class="card-course-name">{{ e.courseName }}</text>
        <text class="status-tag" :style="statusStyle(e.status)">{{ statusMap[e.status] || '未知' }}</text>
      </view>

      <!-- Card body -->
      <view class="card-detail">
        <view class="card-row">
          <text class="card-label">学员</text>
          <text class="card-value">{{ e.studentName }}</text>
        </view>
        <view class="card-row">
          <text class="card-label">报名时间</text>
          <text class="card-value">{{ e.createTime }}</text>
        </view>
      </view>

      <!-- Highlighted payment notice for 待缴费 -->
      <view v-if="e.status === 2" class="payment-notice">
        <text v-if="!e.amount" class="payment-notice-text">价格待定</text>
        <text v-else class="payment-notice-text">需缴费 ¥{{ Number(e.amount).toFixed(2) }}</text>
        <button class="btn-pay" :disabled="payingId === e.id || !e.amount" @click="handlePay(e)">
          {{ payingId === e.id ? '处理中...' : '立即模拟缴费' }}
        </button>
      </view>

      <!-- INC-71：待审核的报名允许家长自行撤回。撤回前这条记录一直占着班级名额，
           并且系统按「不可重复报名」把该学员锁在这门课之外，填错也只能等教务拒绝。 -->
      <view v-if="e.status === 1" class="withdraw-bar">
        <button class="btn-withdraw" :disabled="withdrawingId === e.id" @click="handleWithdraw(e)">
          {{ withdrawingId === e.id ? '撤回中...' : '撤回报名' }}
        </button>
      </view>

      <!-- Audit remark -->
      <view v-if="e.auditRemark" class="audit-remark">
        <text class="remark-label">审核备注</text>
        <text class="remark-text">{{ e.auditRemark }}</text>
      </view>

      <!-- 报名合同/协议 -->
      <view v-if="contractsOf(e.id).length" class="contract-block">
        <text class="remark-label">合同 / 协议</text>
        <view v-for="c in contractsOf(e.id)" :key="c.id" class="contract-item">
          <view class="contract-line" @click="openContract(c)">
            <text class="contract-name">{{ c.fileName || '报名合同' }}</text>
            <text class="contract-status">{{ contractStatusText(c.status) }}</text>
            <text class="contract-link">查看</text>
          </view>
          <view class="contract-line contract-sign-line">
            <text class="contract-sign-info" v-if="c.signerName || c.signedTime">
              已由 {{ c.signerName || '家长' }} 于 {{ formatContractTime(c.signedTime) }} 签署（版本 {{ c.contractVersion || 'v1.0' }}）
            </text>
            <text v-else class="contract-sign-info">尚未签署</text>
            <text v-if="c.status === 1" class="contract-sign-btn" @click.stop="openSign(c)">阅读并签署</text>
          </view>
        </view>
      </view>
    </view>

    <!-- 上拉加载 / 没有更多 -->
    <view v-if="hasMore" class="list-end" @click="loadMoreData">
      <text>{{ loadingMore ? '加载中...' : '上拉加载更多' }}</text>
    </view>
    <view v-else-if="filteredList.length > 0" class="list-end">
      <text>没有更多了</text>
    </view>

    <!-- 电子签署弹窗 -->
    <view v-if="signVisible" class="dialog-mask" @click="signVisible = false">
      <view class="dialog" @click.stop>
        <text class="dialog-title">阅读并签署电子合同</text>
        <text class="dialog-sub">{{ signTarget?.fileName || '报名合同' }}</text>
        <scroll-view scroll-y class="sign-terms">
          <view class="term-item">1. 家长确认已完整阅读并同意本机构课程服务协议、退费规则及课堂管理制度。</view>
          <view class="term-item">2. 课程课时自缴费之日起生效，具体上课时间以机构排课通知为准。</view>
          <view class="term-item">3. 学员请假、调课、补课及退费均按机构现行制度办理，家长可通过家长端自助查询。</view>
          <view class="term-item">4. 本合同自家长在线签署之日起生效，与本机构留存的纸质文本具有同等法律效力。</view>
          <view class="term-item">5. 双方对合同内容发生争议时，应友好协商解决；协商不成的，按机构所在地法律处理。</view>
        </scroll-view>
        <input v-model="signerName" class="sign-input" placeholder="请输入签署人姓名" maxlength="20" />
        <view class="dialog-actions">
          <button class="btn-cancel" @click="signVisible = false">取消</button>
          <button class="btn-confirm" :loading="signing" :disabled="signing" @click="submitSign">确认签署</button>
        </view>
      </view>
    </view>
  </view>
</template>

<script setup>
import { ref, computed, onMounted, onUnmounted } from 'vue'
import { onReachBottom, onShow } from '@dcloudio/uni-app'
import { api, downloadProtectedFile, getCurrentStudentId } from '@/utils/request'
import { getErrorMessage } from '@/utils/error'
import { useInfiniteList } from '@/utils/pagination'
import StudentSwitcher from '@/components/StudentSwitcher.vue'

const PAGE_SIZE = 20
const activeTab = ref(0)
const tabs = ['全部', '待审核', '待缴费', '已完成', '已拒绝']
const statusMap = { 1: '待审核', 2: '待缴费', 3: '已完成', 4: '已拒绝', 5: '已失效', 6: '已退费', 7: '已撤回' }
const payingId = ref(null)
// INC-71：撤回待审核报名的进行中标记
const withdrawingId = ref(null)

/**
 * INC-71：家长撤回自己提交的待审核报名。
 * 后端为 PUT /api/parent/enrollments/{id}/withdraw，只允许撤回本人提交且仍待审核的记录。
 */
async function handleWithdraw(e) {
  const res = await new Promise((resolve) => {
    uni.showModal({
      title: '撤回报名',
      content: '撤回后该报名将关闭并释放名额，如仍需报名可重新提交。',
      confirmText: '确认撤回',
      success: resolve,
      fail: () => resolve({ confirm: false }),
    })
  })
  if (!res.confirm) return
  withdrawingId.value = e.id
  try {
    await api({ url: `/api/parent/enrollments/${e.id}/withdraw`, method: 'PUT', data: {} })
    uni.showToast({ title: '已撤回', icon: 'success' })
    e.status = 7
    e.auditRemark = e.auditRemark || '家长主动撤回'
    await resetList()
  } catch (err) {
    if (!err || !err._handled) uni.showToast({ title: getErrorMessage(err, '撤回失败'), icon: 'none' })
  } finally {
    withdrawingId.value = null
  }
}
const studentId = ref(getCurrentStudentId())
const contracts = ref([])
// ---- 课程 / 日期区间筛选（父端接口无对应查询参数，本地过滤）----
const courseOptions = ref([{ id: '', name: '全部课程' }])
const courseId = ref('')
const dateFrom = ref('')
const dateTo = ref('')
const courseLabels = computed(() => courseOptions.value.map(c => c.name))
const courseIndex = computed(() => {
  const idx = courseOptions.value.findIndex(c => String(c.id) === String(courseId.value))
  return idx < 0 ? 0 : idx
})
const courseLabel = computed(() => courseOptions.value[courseIndex.value]?.name || '全部课程')
const extraFilterActive = computed(() => !!courseId.value || !!dateFrom.value || !!dateTo.value)
const hasExtraFilter = computed(() => extraFilterActive.value || activeTab.value !== 0)
const signVisible = ref(false)
const signing = ref(false)
const signTarget = ref(null)
const signerName = ref('')

const {
  list,
  hasMore,
  loading: loadingMore,
  reset: resetList,
  loadMore: loadMoreList,
} = useInfiniteList(async ({ pageNum, pageSize }) => {
  const sid = studentId.value
  const url = sid
    ? `/api/parent/enrollments?pageNum=${pageNum}&pageSize=${pageSize}&studentId=${sid}`
    : `/api/parent/enrollments?pageNum=${pageNum}&pageSize=${pageSize}`
  const res = await api({ url })
  return res.data || { records: [], total: 0 }
}, { pageSize: PAGE_SIZE })

function formatContractTime(t) {
  if (!t) return '-'
  return String(t).replace('T', ' ').substring(0, 16)
}

function openSign(c) {
  signTarget.value = c
  signerName.value = ''
  signVisible.value = true
}

async function submitSign() {
  if (signing.value) return
  if (!signerName.value.trim()) {
    uni.showToast({ title: '请输入签署人姓名', icon: 'none' })
    return
  }
  signing.value = true
  try {
    await api({
      url: `/api/parent/contracts/${signTarget.value.id}/sign`,
      method: 'POST',
      data: { signerName: signerName.value.trim() }
    })
    uni.showToast({ title: '签署成功，已生成归档 PDF', icon: 'success' })
    signVisible.value = false
    await loadContracts()
  } catch (e) {
    if (!e || !e._handled) uni.showToast({ title: getErrorMessage(e, '签署失败'), icon: 'none' })
  } finally {
    signing.value = false
  }
}

function contractsOf(enrollmentId) {
  return contracts.value.filter(c => Number(c.enrollmentId) === Number(enrollmentId))
}
function contractStatusText(s) {
  return { 1: '待签署', 2: '已签署', 3: '已归档', 4: '已终止' }[Number(s)] || ''
}
const blobRevokeTimers = new Map()

/** H5 端延迟释放 blob: URL；页面卸载时立即清定时器并释放，避免泄漏 */
function scheduleBlobRevoke(url, delay = 30000) {
  // #ifdef H5
  if (typeof url !== 'string' || !url.startsWith('blob:')) return
  const oldTimer = blobRevokeTimers.get(url)
  if (oldTimer) clearTimeout(oldTimer)
  const timer = window.setTimeout(() => {
    window.URL.revokeObjectURL(url)
    blobRevokeTimers.delete(url)
  }, delay)
  blobRevokeTimers.set(url, timer)
  // #endif
}

async function openContract(c) {
  try {
    const targetUrl = c.signedPdfUrl || c.fileUrl
    const url = await downloadProtectedFile(targetUrl)
    if (!url) return uni.showToast({ title: '合同文件不存在', icon: 'none' })
    const isImage = /\.(png|jpe?g|gif|webp)$/i.test(targetUrl || '')
    if (isImage) {
      uni.previewImage({ urls: [url] })
      scheduleBlobRevoke(url)
    } else {
      // #ifdef H5
      window.open(url, '_blank')
      // H5 的 downloadProtectedFile 返回 blob: 地址：新标签页打开后延迟释放，
      // 立即 revoke 会导致新标签页读不到内容；不释放则每次查看都泄漏一份文件内存
      scheduleBlobRevoke(url)
      // #endif
      // #ifndef H5
      uni.showToast({ title: '请在电脑端查看该格式合同', icon: 'none' })
      // #endif
    }
  } catch (e) {
    if (!e || !e._handled) uni.showToast({ title: getErrorMessage(e, '打开合同失败'), icon: 'none' })
  }
}

const statusColors = {
  1: { bg: '#FFFBEB', color: '#F59E0B' },
  2: { bg: '#ECFEFF', color: '#0E7490' },
  3: { bg: '#ECFDF5', color: '#10B981' },
  4: { bg: '#FEF2F2', color: '#E11D48' },
  5: { bg: '#F5F0ED', color: '#8C7E74' },
  6: { bg: '#FFEBEE', color: '#C62828' },
  7: { bg: '#F5F0ED', color: '#8C7E74' }
}

function statusStyle(status) {
  const c = statusColors[status]
  if (!c) return {}
  return { background: c.bg, color: c.color }
}

const filteredList = computed(() => {
  // 统一转 Number 防止 uni storage 字符串化导致 === 失败
  const sid = studentId.value != null ? Number(studentId.value) : null
  let result = sid ? list.value.filter(e => e.studentId != null && Number(e.studentId) === sid) : list.value
  if (activeTab.value !== 0) result = result.filter(e => e.status === activeTab.value)
  if (courseId.value) result = result.filter(e => String(e.courseId) === String(courseId.value))
  if (dateFrom.value || dateTo.value) {
    result = result.filter(e => {
      const day = String(e.createTime || '').slice(0, 10)
      if (!day) return false
      if (dateFrom.value && day < dateFrom.value) return false
      if (dateTo.value && day > dateTo.value) return false
      return true
    })
  }
  return result
})

function onStudentChange(id) {
  studentId.value = id
  list.value = []
  activeTab.value = 0
  courseId.value = ''
  dateFrom.value = ''
  dateTo.value = ''
  fetchData()
}

function switchTab(idx) {
  if (activeTab.value === idx) return
  activeTab.value = idx
  refetch()
}

function onCourseChange(e) {
  const opt = courseOptions.value[Number(e.detail.value)]
  courseId.value = opt ? opt.id : ''
  refetch()
}

function onDateFromChange(e) {
  dateFrom.value = e.detail.value
  if (dateTo.value && dateFrom.value > dateTo.value) dateTo.value = ''
  refetch()
}

function onDateToChange(e) {
  dateTo.value = e.detail.value
  if (dateFrom.value && dateTo.value && dateTo.value < dateFrom.value) dateFrom.value = ''
  refetch()
}

function resetExtraFilters() {
  courseId.value = ''
  dateFrom.value = ''
  dateTo.value = ''
  if (activeTab.value !== 0) {
    activeTab.value = 0
  }
  refetch()
}

/** 筛选条件变化 / 切 Tab：回到第 1 页；本地筛选需全量比对时自动加载全部页 */
function refetch() {
  fetchData({ loadAll: extraFilterActive.value || activeTab.value !== 0 })
}

async function fetchData({ loadAll = false } = {}) {
  try {
    await resetList()
    if (loadAll) await loadAllPages()
    await ensureAmounts()
    await loadContracts()
  } catch (e) {
    if (!e || !e._handled) uni.showToast({ title: '加载失败', icon: 'none' })
  }
}

/** 连续翻页直到没有更多（上限 50 页兜底），保证本地筛选结果完整 */
async function loadAllPages() {
  let guard = 0
  while (hasMore.value && !loadingMore.value && guard < 50) {
    await loadMoreList()
    guard++
  }
}

async function loadMoreData() {
  if (!hasMore.value || loadingMore.value) return
  try {
    await loadMoreList()
    await ensureAmounts()
  } catch (e) {
    if (!e || !e._handled) uni.showToast({ title: '加载失败', icon: 'none' })
  }
}

async function loadCourseOptions() {
  try {
    const r = await api({ url: '/api/parent/courses' })
    const arr = Array.isArray(r.data) ? r.data : []
    courseOptions.value = [
      { id: '', name: '全部课程' },
      ...arr.map(c => ({ id: c.id, name: c.name || ('课程 #' + c.id) }))
    ]
  } catch (e) {
    courseOptions.value = [{ id: '', name: '全部课程' }]
  }
}

async function loadContracts() {
  const sid = studentId.value
  try {
    const url = sid ? `/api/parent/contracts?studentId=${sid}` : '/api/parent/contracts'
    const r = await api({ url })
    if (sid !== studentId.value) return
    contracts.value = r.data || []
  } catch {
    contracts.value = []
  }
}

/** 报名记录不带 amount，这里按需查课程价补全（一次性拉取所有课程，避免 N+1） */
async function ensureAmounts() {
  const ids = [...new Set(list.value.filter(e => e.status === 2).map(e => e.courseId).filter(Boolean))]
  if (ids.length === 0) return
  try {
    const r = await api({ url: `/api/parent/courses` })
    const arr = r.data || []
    const priceMap = new Map(arr.map(c => [c.id, c.price]))
    list.value.forEach(e => { if (priceMap.has(e.courseId)) e.amount = priceMap.get(e.courseId) })
  } catch { /* skip */ }
}

async function handlePay(enrollment) {
  payingId.value = enrollment.id
  try {
    await api({
      url: '/api/parent/payments',
      method: 'POST',
      data: { enrollmentId: enrollment.id },
    })
    uni.showToast({ title: '缴费成功', icon: 'success' })
    // 筛选/非全部 Tab 依赖全量比对，缴费后重新拉全量，避免只刷第一页导致列表截断
    await fetchData({ loadAll: hasExtraFilter.value })
  } catch (e) {
    if (!e || !e._handled) uni.showToast({ title: getErrorMessage(e, '缴费失败'), icon: 'none' })
  } finally {
    payingId.value = null
  }
}

onMounted(() => {
  loadCourseOptions()
  fetchData()
})
onReachBottom(loadMoreData)
onUnmounted(() => {
  // #ifdef H5
  blobRevokeTimers.forEach((timer, url) => {
    clearTimeout(timer)
    window.URL.revokeObjectURL(url)
  })
  blobRevokeTimers.clear()
  // #endif
})
const switcherRef = ref(null)
onShow(() => { switcherRef.value?.refresh?.() })
</script>

<style scoped>
@import '@/styles/content.css';

.enrollment-card {
  margin-bottom: 24rpx;
}

.list-end {
  text-align: center;
  padding: 24rpx 0 40rpx;
  font-size: 22rpx;
  color: #B8ADA4;
}

/* 课程 / 日期筛选 */
.filter-row {
  display: flex;
  align-items: center;
  flex-wrap: wrap;
  gap: 12rpx;
  padding: 0 32rpx 8rpx;
}
.filter-item {
  font-size: 23rpx;
  color: #8C7E74;
  background: #F5F0ED;
  padding: 10rpx 20rpx;
  border-radius: 12rpx;
  line-height: 1.4;
}
.filter-item.active { background: #E0F5F9; color: #0E7490; }
.filter-sep { font-size: 22rpx; color: #B8ADA4; }
.filter-reset { font-size: 23rpx; color: #0E7490; margin-left: auto; }
.filter-hint {
  display: block;
  padding: 4rpx 32rpx 12rpx;
  font-size: 21rpx;
  color: #B8ADA4;
}

.card-pending-payment {
  border: 2rpx solid #0E7490;
  box-shadow: 0 4rpx 24rpx rgba(14, 116, 144, 0.12);
}

.card-header {
  display: flex;
  justify-content: space-between;
  align-items: center;
  margin-bottom: 20rpx;
}

.card-course-name {
  font-size: 30rpx;
  font-weight: 600;
  color: #2D2A26;
  flex: 1;
  min-width: 0;
  overflow: hidden;
  text-overflow: ellipsis;
  white-space: nowrap;
}

.status-tag {
  display: inline-block;
  font-size: 22rpx;
  font-weight: 500;
  padding: 6rpx 20rpx;
  border-radius: 20rpx;
  line-height: 1.5;
  flex-shrink: 0;
  margin-left: 16rpx;
}

.card-detail {
  margin-bottom: 8rpx;
}

.payment-notice {
  background: linear-gradient(135deg, #ECFEFF, #F0FDFA);
  border-radius: 16rpx;
  padding: 20rpx 24rpx;
  margin-top: 16rpx;
  text-align: center;
}

.payment-notice-text {
  display: block;
  font-size: 26rpx;
  font-weight: 600;
  color: #0E7490;
  letter-spacing: 2rpx;
  margin-bottom: 16rpx;
}

.btn-pay {
  background: #0E7490;
  color: #FFF;
  font-size: 28rpx;
  font-weight: 600;
  border-radius: 40rpx;
  padding: 16rpx 0;
  border: none;
  line-height: 1.4;
}
.btn-pay[disabled] {
  background: #A0C4D0;
  color: #FFF;
}

/* INC-71：撤回待审核报名 */
.withdraw-bar {
  margin-top: 16rpx;
  display: flex;
  justify-content: flex-end;
}
.btn-withdraw {
  background: transparent;
  color: #8C7E74;
  font-size: 26rpx;
  border: 1rpx solid #D8D0C8;
  border-radius: 40rpx;
  padding: 10rpx 32rpx;
  line-height: 1.4;
}
.btn-withdraw[disabled] {
  color: #C4BDB6;
  border-color: #E8E4DF;
}

.audit-remark {
  background: #F9F6F3;
  border-radius: 16rpx;
  padding: 16rpx 24rpx;
  margin-top: 16rpx;
}

.remark-label {
  display: block;
  font-size: 22rpx;
  color: #8C7E74;
  margin-bottom: 8rpx;
}

.remark-text {
  display: block;
  font-size: 26rpx;
  color: #4D4139;
  line-height: 1.6;
}

.contract-block {
  background: #F9F6F3;
  border-radius: 16rpx;
  padding: 16rpx 24rpx;
  margin-top: 16rpx;
}
.contract-item {
  display: flex;
  flex-direction: column;
  padding: 12rpx 0;
  border-bottom: 1rpx solid #EFE7E1;
}
.contract-item:last-child { border-bottom: none; }
.contract-line {
  display: flex;
  align-items: center;
  gap: 12rpx;
}
.contract-sign-line {
  margin-top: 4rpx;
  justify-content: space-between;
}
.contract-sign-info {
  font-size: 22rpx;
  color: #8C7E74;
  flex: 1;
  min-width: 0;
}
.contract-sign-btn {
  font-size: 24rpx;
  color: #0E7490;
  font-weight: 600;
  padding: 4rpx 16rpx;
  border: 1rpx solid #0E7490;
  border-radius: 20rpx;
  flex-shrink: 0;
}
.dialog-mask {
  position: fixed;
  left: 0; right: 0; top: 0; bottom: 0;
  background: rgba(0, 0, 0, 0.45);
  display: flex;
  align-items: center;
  justify-content: center;
  z-index: 999;
}
.dialog {
  width: 620rpx;
  background: #FFF;
  border-radius: 20rpx;
  padding: 32rpx;
  box-sizing: border-box;
}
.dialog-title {
  display: block;
  font-size: 32rpx;
  font-weight: 700;
  color: #2D2A26;
}
.dialog-sub {
  display: block;
  font-size: 24rpx;
  color: #8C7E74;
  margin: 8rpx 0 16rpx;
}
.sign-terms {
  height: 360rpx;
  background: #FAF8F5;
  border-radius: 12rpx;
  padding: 16rpx 20rpx;
  box-sizing: border-box;
}
.term-item {
  font-size: 24rpx;
  color: #4D4139;
  line-height: 1.7;
  margin-bottom: 10rpx;
}
.sign-input {
  margin-top: 16rpx;
  height: 76rpx;
  border: 1rpx solid #E5DDD6;
  border-radius: 12rpx;
  padding: 0 20rpx;
  font-size: 26rpx;
}
.dialog-actions {
  display: flex;
  gap: 20rpx;
  margin-top: 24rpx;
}
.btn-cancel, .btn-confirm {
  flex: 1;
  height: 76rpx;
  line-height: 76rpx;
  border-radius: 12rpx;
  font-size: 28rpx;
}
.btn-cancel { background: #F3EEE9; color: #4D4139; }
.btn-confirm { background: #0E7490; color: #FFF; }
.contract-name {
  flex: 1;
  min-width: 0;
  font-size: 24rpx;
  color: #4D4139;
  overflow: hidden;
  text-overflow: ellipsis;
  white-space: nowrap;
}
.contract-status {
  font-size: 22rpx;
  color: #8C7E74;
}
.contract-link {
  font-size: 24rpx;
  color: #0E7490;
}
</style>
