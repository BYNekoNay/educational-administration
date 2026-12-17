<template>
  <view class="page-wrap">
    <StudentSwitcher ref="switcherRef" @change="onStudentChange" />

    <!-- 可退费报名列表 -->
    <text class="section-header">可退费报名</text>

    <view v-if="available.length === 0" class="empty-state">
      <view class="ic ic-empty-box ic-inbox"></view>
      <text class="empty-text">暂无可退费的报名</text>
    </view>

    <view v-for="item in available" :key="item.enrollmentId" class="refund-card">
      <view class="card-top">
        <text class="course-name">{{ item.courseName }}</text>
        <text class="paid-amount">¥{{ formatAmount(item.paidAmount) }}</text>
      </view>
      <view class="card-detail">
        <view class="detail-row">
          <text class="detail-label">学员</text>
          <text class="detail-value">{{ item.studentName }}</text>
        </view>
        <view class="detail-row">
          <text class="detail-label">剩余课时</text>
          <text class="detail-value highlight">{{ item.remainingLessons }} 课时</text>
        </view>
      </view>
      <view class="card-action">
        <button class="refund-btn" @click="showConfirm(item)">申请退费</button>
      </view>
    </view>

    <!-- 退费记录 -->
    <text class="section-header" style="margin-top: 40rpx">退费记录</text>

    <view v-if="records.length === 0 && !recordsHasMore && !recordsLoading" class="empty-state">
      <view class="ic ic-empty-box ic-edit"></view>
      <text class="empty-text">暂无退费记录</text>
    </view>

    <view v-for="r in records" :key="r.id" class="record-card">
      <view class="card-top">
        <text class="course-name">{{ r.courseName || '-' }}</text>
        <text class="status-tag" :class="statusClass(r.status)">{{ statusText(r.status) }}</text>
      </view>
      <view class="card-detail">
        <view class="detail-row">
          <text class="detail-label">学员</text>
          <text class="detail-value">{{ r.studentName }}</text>
        </view>
        <view class="detail-row">
          <text class="detail-label">退费金额</text>
          <text class="detail-value refund-amount">¥{{ formatAmount(r.amount) }}</text>
        </view>
        <view class="detail-row">
          <text class="detail-label">申请时间</text>
          <text class="detail-value">{{ formatTime(r.createTime) }}</text>
        </view>
        <!-- A7：驳回原因展示（后端 auditRemark） -->
        <view v-if="Number(r.status) === 3 && r.auditRemark" class="audit-remark">
          <text class="audit-label">驳回原因</text>
          <text class="audit-text">{{ r.auditRemark }}</text>
        </view>
      </view>

      <!-- A5：待审核可撤回 -->
      <view v-if="Number(r.status) === 1" class="card-action">
        <button class="withdraw-btn" @click="withdrawRefund(r)">撤回申请</button>
      </view>

      <!-- 进度时间线：提交 → 审核 → 退款完成（缺失时间用中性占位） -->
      <view class="timeline-toggle" @click="toggleTimeline(r.id)">
        <text>{{ expandedId === r.id ? '收起进度' : '查看进度' }}</text>
      </view>
      <view v-if="expandedId === r.id" class="timeline">
        <view
          v-for="(step, idx) in timelineOf(r)"
          :key="idx"
          class="timeline-item"
          :class="step.state"
        >
          <view class="timeline-axis">
            <view class="timeline-dot"></view>
            <view v-if="idx < timelineOf(r).length - 1" class="timeline-line"></view>
          </view>
          <view class="timeline-body">
            <text class="timeline-title">{{ step.title }}</text>
            <text class="timeline-time">{{ step.time || '时间待同步' }}</text>
            <text v-if="step.desc" class="timeline-desc">{{ step.desc }}</text>
          </view>
        </view>
      </view>
    </view>

    <view v-if="recordsHasMore" class="list-end" @click="loadMoreRecords">
      <text>{{ recordsLoading ? '加载中...' : '上拉加载更多' }}</text>
    </view>
    <view v-else-if="records.length > 0" class="list-end">
      <text>没有更多了</text>
    </view>

    <!-- 确认弹窗 -->
    <view v-if="confirmVisible" class="modal-mask" @click="confirmVisible = false">
      <view class="modal-card" @click.stop>
        <text class="modal-title">确认退费申请</text>
        <view class="modal-body">
          <view class="modal-row">
            <text class="modal-label">课程</text>
            <text class="modal-value">{{ confirmItem.courseName }}</text>
          </view>
          <view class="modal-row">
            <text class="modal-label">学员</text>
            <text class="modal-value">{{ confirmItem.studentName }}</text>
          </view>
          <view class="modal-row">
            <text class="modal-label">剩余课时</text>
            <text class="modal-value">{{ confirmItem.remainingLessons }} 课时</text>
          </view>
        </view>
        <view class="modal-tip">
          退费金额将在财务审核后确定，审核通过后课时将自动回退。
        </view>
        <view class="modal-btns">
          <button class="modal-btn cancel" @click="confirmVisible = false">取消</button>
          <button class="modal-btn submit" :loading="submitting" :disabled="submitting" @click="doRefund">确认申请</button>
        </view>
      </view>
    </view>
  </view>
</template>

<script setup>
import { ref, onMounted } from 'vue'
import { onReachBottom, onShow } from '@dcloudio/uni-app'
import { api, getCurrentStudentId } from '@/utils/request'
import { parseDate } from '@/utils/date'
import { getErrorMessage } from '@/utils/error'
import { useInfiniteList } from '@/utils/pagination'
import StudentSwitcher from '@/components/StudentSwitcher.vue'

const PAGE_SIZE = 20
const available = ref([])
const studentId = ref(getCurrentStudentId())
const confirmVisible = ref(false)
const confirmItem = ref({})
const submitting = ref(false)
const expandedId = ref(null)

const {
  list: records,
  hasMore: recordsHasMore,
  loading: recordsLoading,
  reset: resetRecords,
  loadMore: loadMoreRecordsPage,
} = useInfiniteList(async ({ pageNum, pageSize }) => {
  const sid = studentId.value
  if (!sid) return { records: [], total: 0 }
  const res = await api({ url: `/api/parent/refunds?studentId=${sid}&pageNum=${pageNum}&pageSize=${pageSize}` })
  return res.data || { records: [], total: 0 }
}, { pageSize: PAGE_SIZE })

function statusText(s) {
  const map = { 1: '待审核', 2: '已通过', 3: '已驳回', 4: '已撤回' }
  return map[s] || '未知'
}

function statusClass(s) {
  const map = { 1: 'status-pending', 2: 'status-approved', 3: 'status-rejected', 4: 'status-withdrawn' }
  return map[s] || ''
}

function formatAmount(v) {
  return (Number(v) || 0).toFixed(2)
}

function formatTime(t) {
  if (!t) return '-'
  const d = parseDate(t)
  if (!d) return t
  const pad = (n) => String(n).padStart(2, '0')
  return `${d.getFullYear()}-${pad(d.getMonth() + 1)}-${pad(d.getDate())} ${pad(d.getHours())}:${pad(d.getMinutes())}`
}

function toggleTimeline(id) {
  expandedId.value = expandedId.value === id ? null : id
}

/**
 * 退费进度时间线：提交 → 审核 → 退款完成。
 * 后端仅返回 createTime/status，审核与退款时间缺失时用「时间待同步」中性占位，不臆造数据。
 */
function timelineOf(r) {
  const status = Number(r.status)
  if (status === 4) {
    return [
      {
        title: '提交退费申请',
        time: formatTime(r.createTime),
        desc: `退费金额 ¥${formatAmount(r.amount)}`,
        state: 'done',
      },
      {
        title: '申请已撤回',
        time: '时间待同步',
        desc: '您已撤回该退费申请，如需退费请重新提交',
        state: 'rejected',
      },
      {
        title: '流程已结束',
        time: '时间待同步',
        desc: '撤回后不再进入审核与退款流程',
        state: 'pending',
      },
    ]
  }
  const auditTime = r.auditTime || r.reviewTime || ''
  const refundTime = r.refundTime || r.finishTime || ''
  const auditState = status === 1 ? 'current' : status === 3 ? 'rejected' : 'done'
  const refundState = status === 2 ? 'current' : 'pending'
  return [
    {
      title: '提交退费申请',
      time: formatTime(r.createTime),
      desc: `退费金额 ¥${formatAmount(r.amount)}`,
      state: 'done',
    },
    {
      title: status === 3 ? '审核未通过' : status === 2 ? '审核已通过' : '等待审核',
      time: auditTime ? formatTime(auditTime) : '时间待同步',
      desc: status === 1 ? '财务审核中，请耐心等待' : status === 3 ? '如有疑问请联系机构教务' : '',
      state: auditState,
    },
    {
      title: '退款完成',
      time: refundTime ? formatTime(refundTime) : '时间待同步',
      desc: status === 2 ? '审核已通过，到账时间以财务实际处理为准' : status === 3 ? '审核未通过，不进入退款流程' : '审核通过后进入退款流程',
      state: refundState,
    },
  ]
}

/** 家长撤回待审核退费申请（仅本人、仅待审核） */
async function withdrawRefund(r) {
  const res = await new Promise((resolve) => {
    uni.showModal({
      title: '撤回退费申请',
      content: '撤回后该申请将关闭，如需退费可重新申请。',
      confirmText: '确认撤回',
      success: resolve,
      fail: () => resolve({ confirm: false }),
    })
  })
  if (!res.confirm) return
  try {
    await api({
      url: `/api/parent/refunds/${r.id}/withdraw`,
      method: 'POST',
      data: {},
    })
    uni.showToast({ title: '已撤回', icon: 'success' })
    loadData()
  } catch (e) {
    if (!e || !e._handled) uni.showToast({ title: getErrorMessage(e, '撤回失败'), icon: 'none' })
  }
}

function onStudentChange(id) {
  studentId.value = id
  records.value = []
  expandedId.value = null
  loadData()
}

function showConfirm(item) {
  confirmItem.value = item
  confirmVisible.value = true
}

async function doRefund() {
  submitting.value = true
  try {
    await api({
      url: '/api/parent/refunds',
      method: 'POST',
      data: { enrollmentId: confirmItem.value.enrollmentId }
    })
    uni.showToast({ title: '退费申请已提交', icon: 'success' })
    confirmVisible.value = false
    loadData()
  } catch (e) {
    if (!e || !e._handled) uni.showToast({ title: getErrorMessage(e, '提交失败'), icon: 'none' })
  } finally {
    submitting.value = false
  }
}

async function loadData() {
  if (!studentId.value) return
  const sid = studentId.value
  try {
    const [availRes] = await Promise.all([
      api({ url: `/api/parent/refunds/available?studentId=${sid}` }),
      resetRecords(),
    ])
    if (sid !== studentId.value) return
    available.value = availRes.data || []
  } catch (e) {
    if (!e || !e._handled) uni.showToast({ title: '加载失败', icon: 'none' })
  }
}

async function loadMoreRecords() {
  if (!recordsHasMore.value || recordsLoading.value) return
  try {
    await loadMoreRecordsPage()
  } catch (e) {
    if (!e || !e._handled) uni.showToast({ title: '加载失败', icon: 'none' })
  }
}

onMounted(loadData)
onReachBottom(loadMoreRecords)
const switcherRef = ref(null)
onShow(() => { switcherRef.value?.refresh?.() })
</script>

<style scoped>
/* 复用 content.css 基础样式（.section-header, .page-wrap 等） */
@import '@/styles/content.css';

/* ─── Empty State ─── */
.empty-state {
  display: flex;
  flex-direction: column;
  align-items: center;
  padding: 64rpx 0;
}
.empty-icon { font-size: 64rpx; margin-bottom: 16rpx; }
.empty-text { font-size: 28rpx; color: #8C7E74; }

/* ─── Refund Card ─── */
.refund-card {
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

.paid-amount {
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

.detail-label { font-size: 24rpx; color: #8C7E74; }
.detail-value { font-size: 24rpx; color: #4D4139; font-weight: 500; }
.highlight { color: #0E7490; font-weight: 600; }

/* ─── Action Button ─── */
.card-action {
  margin-top: 24rpx;
  padding-top: 20rpx;
  border-top: 1rpx solid #F0ECE8;
}

.refund-btn {
  width: 100%;
  height: 72rpx;
  line-height: 72rpx;
  font-size: 28rpx;
  font-weight: 600;
  color: #FFFFFF;
  background: linear-gradient(135deg, #E65100, #F57C00);
  border: none;
  border-radius: 16rpx;
  text-align: center;
}

.refund-btn::after { border: none; }

.withdraw-btn {
  width: 100%;
  height: 88rpx;
  line-height: 88rpx;
  font-size: 28rpx;
  color: #8C7E74;
  background: #FAF8F5;
  border: 1rpx solid #E8E0DA;
  border-radius: 16rpx;
  text-align: center;
}
.withdraw-btn::after { border: none; }

.audit-remark {
  margin-top: 12rpx;
  padding: 12rpx 16rpx;
  background: #FFF5F5;
  border-radius: 12rpx;
}
.audit-label {
  display: block;
  font-size: 22rpx;
  color: #C62828;
  font-weight: 600;
}
.audit-text {
  display: block;
  margin-top: 4rpx;
  font-size: 24rpx;
  color: #8C7E74;
  line-height: 1.5;
  word-break: break-all;
}
.status-withdrawn { background: #F0ECE8; color: #8C7E74; }

/* ─── Record Card ─── */
.record-card {
  background: #FFFFFF;
  margin: 16rpx 24rpx;
  border-radius: 28rpx;
  padding: 32rpx;
  box-shadow: 0 4rpx 20rpx rgba(45, 42, 38, 0.06);
  border: 1rpx solid #E8E0DA;
}

.status-tag {
  font-size: 22rpx;
  font-weight: 600;
  padding: 6rpx 16rpx;
  border-radius: 12rpx;
  flex-shrink: 0;
  margin-left: 16rpx;
}

.status-pending   { background: #FFF3E0; color: #E65100; }
.status-approved  { background: #E8F5E9; color: #2E7D32; }
.status-rejected  { background: #FFEBEE; color: #C62828; }

.refund-amount { color: #C62828; font-weight: 700; font-size: 26rpx; }

.list-end {
  text-align: center;
  padding: 24rpx 0 40rpx;
  font-size: 22rpx;
  color: #B8ADA4;
}

/* ─── 进度时间线 ─── */
.timeline-toggle {
  margin-top: 20rpx;
  padding-top: 16rpx;
  border-top: 1rpx dashed #E8E0DA;
  text-align: right;
}
.timeline-toggle text { font-size: 24rpx; color: #0E7490; font-weight: 600; }

.timeline { margin-top: 16rpx; }
.timeline-item { display: flex; gap: 16rpx; }
.timeline-axis {
  display: flex;
  flex-direction: column;
  align-items: center;
  width: 24rpx;
  flex-shrink: 0;
}
.timeline-dot {
  width: 16rpx;
  height: 16rpx;
  border-radius: 50%;
  background: #D8D0C8;
  margin-top: 8rpx;
  flex-shrink: 0;
}
.timeline-line {
  width: 2rpx;
  flex: 1;
  min-height: 48rpx;
  background: #EDE6DF;
}
.timeline-body { flex: 1; min-width: 0; padding-bottom: 20rpx; }
.timeline-title { display: block; font-size: 25rpx; font-weight: 600; color: #4D4139; }
.timeline-time { display: block; margin-top: 4rpx; font-size: 21rpx; color: #A89C93; }
.timeline-desc { display: block; margin-top: 4rpx; font-size: 21rpx; color: #8C7E74; }

.timeline-item.done .timeline-dot { background: #10B981; }
.timeline-item.current .timeline-dot { background: #0E7490; box-shadow: 0 0 0 6rpx rgba(14, 116, 144, 0.15); }
.timeline-item.rejected .timeline-dot { background: #DC2626; }
.timeline-item.current .timeline-title { color: #0E7490; }
.timeline-item.rejected .timeline-title { color: #DC2626; }

/* ─── Modal ─── */
.modal-mask {
  position: fixed; inset: 0; z-index: 999;
  background: rgba(0,0,0,0.45);
  display: flex; align-items: flex-end;
}

.modal-card {
  width: 100%; background: #FFFFFF;
  border-radius: 32rpx 32rpx 0 0;
  padding: 48rpx 32rpx 32rpx;
}

.modal-title {
  font-size: 36rpx; font-weight: 700; color: #2D2A26;
  display: block; text-align: center; margin-bottom: 32rpx;
}

.modal-body {
  display: flex; flex-direction: column; gap: 20rpx;
  padding: 0 16rpx; margin-bottom: 24rpx;
}

.modal-row { display: flex; justify-content: space-between; align-items: center; }
.modal-label { font-size: 28rpx; color: #8C7E74; }
.modal-value { font-size: 28rpx; color: #2D2A26; font-weight: 600; }

.modal-tip {
  font-size: 24rpx; color: #8C7E74; line-height: 1.6;
  padding: 20rpx 16rpx; background: #FFF8E1;
  border-radius: 16rpx; margin: 0 0 32rpx 0;
}

.modal-btns { display: flex; gap: 20rpx; }
.modal-btn {
  flex: 1; height: 88rpx; line-height: 88rpx;
  font-size: 30rpx; font-weight: 600;
  border-radius: 20rpx; border: none; text-align: center;
}

.modal-btn.cancel { background: #F5F0EB; color: #8C7E74; }
.modal-btn.submit {
  color: #FFFFFF;
  background: linear-gradient(135deg, #0E7490, #06B6D4);
}

.modal-btn::after { border: none; }
</style>
