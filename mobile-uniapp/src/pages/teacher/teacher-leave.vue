<template>
  <view class="page-wrap">
    <text class="page-title">教师请假</text>
    <text class="page-sub">提交请假后由教务审批，并逐节安排代课教师</text>

    <!-- 提交请假 -->
    <view class="form-card">
      <view class="form-section">
        <text class="form-label">请假开始日期</text>
        <picker mode="date" :value="form.startDate" @change="onStartChange">
          <view class="form-picker">
            <text :class="form.startDate ? 'picker-text' : 'picker-placeholder'">
              {{ form.startDate || '请选择开始日期' }}
            </text>
            <view class="picker-arrow"></view>
          </view>
        </picker>
      </view>
      <view class="form-section">
        <text class="form-label">请假结束日期</text>
        <picker mode="date" :value="form.endDate" @change="onEndChange">
          <view class="form-picker">
            <text :class="form.endDate ? 'picker-text' : 'picker-placeholder'">
              {{ form.endDate || '请选择结束日期' }}
            </text>
            <view class="picker-arrow"></view>
          </view>
        </picker>
      </view>
      <view class="form-section">
        <text class="form-label">请假原因</text>
        <textarea class="wx-textarea" v-model="form.reason" placeholder="请说明请假原因，便于教务安排代课"
                  :maxlength="500" />
      </view>
      <button class="btn-primary" :disabled="submitting" @click="submitLeave">
        {{ submitting ? '提交中...' : '提交请假' }}
      </button>
    </view>

    <!-- 我的请假记录 -->
    <text class="section-header">我的请假记录</text>
    <view v-if="loading" class="empty-state"><text>加载中...</text></view>
    <view v-else-if="leaves.length === 0 && !hasMore" class="empty-state"><text>暂无请假记录</text></view>

    <view v-for="item in leaves" :key="item.id" class="leave-card">
      <view class="leave-card-header">
        <text class="leave-period">{{ item.startDate }} 至 {{ item.endDate }}</text>
        <text class="status-tag" :class="statusClass(item.status)">{{ statusText(item.status) }}</text>
      </view>

      <view class="leave-card-body">
        <view class="leave-row">
          <text class="leave-label">请假原因</text>
          <text class="leave-value reason">{{ item.reason }}</text>
        </view>
        <view class="leave-row">
          <text class="leave-label">安排进度</text>
          <text class="leave-value highlight">{{ item.resolvedLessonCount || 0 }} / {{ item.totalLessonCount || 0 }} 节</text>
        </view>
        <view v-if="item.auditRemark" class="leave-row">
          <text class="leave-label">审批备注</text>
          <text class="leave-value remark">{{ item.auditRemark }}</text>
        </view>
      </view>

      <!-- 受影响课次（按请假时段实时查询本人课表，仅展示仍待安排的课次） -->
      <view class="expand-bar" @click="toggleLessons(item)">
        <text>受影响课次（{{ item.totalLessonCount || 0 }} 节）</text>
        <text class="expand-action">{{ expandedId === item.id ? '收起' : '查看' }}</text>
      </view>
      <view v-if="expandedId === item.id" class="lesson-list">
        <view v-if="loadingLessons" class="lesson-empty">加载中...</view>
        <view v-else-if="affectedLessons.length === 0" class="lesson-empty">
          请假时段内已无待安排课次
        </view>
        <view v-for="l in affectedLessons" :key="l.id" class="lesson-row">
          <text class="lesson-time">{{ l.lessonDate }} {{ sliceTime(l.startTime) }}-{{ sliceTime(l.endTime) }}</text>
          <text class="lesson-name">{{ l.courseName || '' }} · {{ l.className || '' }}</text>
        </view>
      </view>

      <view class="leave-card-footer">
        <text class="leave-time">{{ formatTime(item.createTime) }}</text>
        <text v-if="item.status === 1" class="cancel-btn" @click="cancelLeave(item)">撤销申请</text>
      </view>
    </view>

    <view v-if="hasMore" class="list-end" @click="loadMoreLeaves">
      <text>{{ loading ? '加载中...' : '上拉加载更多' }}</text>
    </view>
    <view v-else-if="leaves.length > 0" class="list-end">
      <text>没有更多了</text>
    </view>
  </view>
</template>

<script setup>
import { ref, onMounted } from 'vue'
import { onReachBottom } from '@dcloudio/uni-app'
import { api } from '@/utils/request'
import { fetchAllPages, useInfiniteList } from '@/utils/pagination'

// 教师请假独立状态映射（1/2/3/4/5），与学员请假 leave-status.js 的 1/2/3 语义无关
const TEACHER_LEAVE_STATUS = {
  1: { text: '待审核', cls: 'status-pending' },
  2: { text: '全部已安排', cls: 'status-done' },
  3: { text: '已驳回', cls: 'status-rejected' },
  4: { text: '部分已安排', cls: 'status-partial' },
  5: { text: '已关闭', cls: 'status-closed' },
}

const PAGE_SIZE = 20
const submitting = ref(false)
const cancelingId = ref(null)
const expandedId = ref(null)
const affectedLessons = ref([])
const loadingLessons = ref(false)

const {
  list: leaves,
  hasMore,
  loading,
  reset: resetLeaves,
  loadMore: loadMoreLeavesPage,
} = useInfiniteList(async ({ pageNum, pageSize }) => {
  const res = await api({ url: `/api/teacher/leaves?pageNum=${pageNum}&pageSize=${pageSize}` })
  return res.data || { records: [], total: 0 }
}, { pageSize: PAGE_SIZE })

const form = ref({ startDate: '', endDate: '', reason: '' })

function statusText(s) {
  return (TEACHER_LEAVE_STATUS[s] || {}).text || '未知'
}
function statusClass(s) {
  return (TEACHER_LEAVE_STATUS[s] || {}).cls || ''
}
function sliceTime(t) {
  return t ? String(t).slice(0, 5) : '-'
}
function formatTime(t) {
  if (!t) return '-'
  return String(t).replace('T', ' ').slice(0, 16)
}

function onStartChange(e) {
  form.value.startDate = e.detail.value
  // 结束日期不得早于开始日期
  if (form.value.endDate && form.value.endDate < form.value.startDate) {
    form.value.endDate = form.value.startDate
  }
}
function onEndChange(e) {
  form.value.endDate = e.detail.value
}

async function fetchLeaves() {
  try {
    await resetLeaves()
  } catch (e) {
    if (!e || !e._handled) uni.showToast({ title: '加载请假记录失败', icon: 'none' })
  }
}

async function loadMoreLeaves() {
  if (!hasMore.value || loading.value) return
  try {
    await loadMoreLeavesPage()
  } catch (e) {
    if (!e || !e._handled) uni.showToast({ title: '加载请假记录失败', icon: 'none' })
  }
}

async function submitLeave() {
  if (submitting.value) return
  const f = form.value
  if (!f.startDate || !f.endDate) return uni.showToast({ title: '请选择请假日期', icon: 'none' })
  if (!f.reason.trim()) return uni.showToast({ title: '请输入请假原因', icon: 'none' })
  if (f.endDate < f.startDate) return uni.showToast({ title: '结束日期不能早于开始日期', icon: 'none' })

  submitting.value = true
  try {
    await api({
      url: '/api/teacher/leaves',
      method: 'POST',
      data: { startDate: f.startDate, endDate: f.endDate, reason: f.reason.trim() },
    })
    uni.showToast({ title: '请假已提交，等待教务审批' })
    form.value = { startDate: '', endDate: '', reason: '' }
    await fetchLeaves()
  } catch (e) {
    if (!e || !e._handled) uni.showToast({ title: '提交失败', icon: 'none' })
  } finally {
    submitting.value = false
  }
}

async function cancelLeave(item) {
  if (cancelingId.value) return
  cancelingId.value = item.id
  let res = { confirm: false }
  try {
    res = await new Promise(resolve => {
      uni.showModal({
        title: '撤销确认',
        content: `确定撤销 ${item.startDate} 至 ${item.endDate} 的请假申请吗？`,
        success: resolve,
        fail: () => resolve({ confirm: false }),
      })
    })
    if (!res.confirm) return
    await api({ url: `/api/teacher/leaves/${item.id}/cancel`, method: 'PUT' })
    uni.showToast({ title: '已撤销' })
    await fetchLeaves()
  } catch (e) {
    if (!e || !e._handled) uni.showToast({ title: '撤销失败', icon: 'none' })
  } finally {
    cancelingId.value = null
  }
}

async function toggleLessons(item) {
  if (expandedId.value === item.id) {
    expandedId.value = null
    return
  }
  expandedId.value = item.id
  affectedLessons.value = []
  loadingLessons.value = true
  try {
    // 复用教师课表接口：请假时段内仍为待上课（status=1）的课次即尚未安排的课次
    const records = await fetchAllPages(async ({ pageNum, pageSize }) => {
      const res = await api({
        url: `/api/teacher/lessons?pageNum=${pageNum}&pageSize=${pageSize}&dateFrom=${item.startDate}&dateTo=${item.endDate}`,
      })
      return res.data || { records: [], total: 0 }
    })
    affectedLessons.value = records.filter(l => Number(l.status) === 1)
  } catch (e) {
    if (!e || !e._handled) uni.showToast({ title: '加载课次失败', icon: 'none' })
  } finally {
    loadingLessons.value = false
  }
}

onMounted(fetchLeaves)
onReachBottom(loadMoreLeaves)
</script>

<style scoped>
@import '@/styles/content.css';

.form-card {
  background: #FFFFFF;
  border-radius: 28rpx;
  margin: 24rpx;
  padding: 28rpx 32rpx 36rpx;
  border: 2rpx solid #E8E0DA;
  box-shadow: 0 4rpx 16rpx rgba(45, 42, 38, 0.06);
}
.form-section { margin-bottom: 24rpx; }
.form-label {
  display: block;
  font-size: 26rpx;
  font-weight: 500;
  color: #4D4139;
  margin-bottom: 12rpx;
}
.form-picker {
  display: flex;
  align-items: center;
  justify-content: space-between;
  height: 88rpx;
  background: #F5F0ED;
  border-radius: 18rpx;
  padding: 0 28rpx;
  border: 2rpx solid transparent;
}
.picker-text { font-size: 28rpx; color: #4D4139; flex: 1; }
.picker-placeholder { font-size: 28rpx; color: #C4B8AE; flex: 1; }
.picker-arrow {
  width: 14rpx;
  height: 14rpx;
  border-top: 3rpx solid #C4B8AE;
  border-right: 3rpx solid #C4B8AE;
  transform: rotate(45deg);
  margin-left: 16rpx;
  flex-shrink: 0;
}

.leave-card {
  background: #FFFFFF;
  border-radius: 28rpx;
  margin: 24rpx 24rpx 0;
  padding: 28rpx 32rpx;
  border: 2rpx solid #E8E0DA;
  box-shadow: 0 4rpx 16rpx rgba(45, 42, 38, 0.06);
}
.leave-card-header {
  display: flex;
  justify-content: space-between;
  align-items: center;
  margin-bottom: 20rpx;
  padding-bottom: 16rpx;
  border-bottom: 1rpx solid #F0ECE8;
}
.leave-period { font-size: 30rpx; font-weight: 600; color: #2D2A26; }
.leave-row {
  display: flex;
  justify-content: space-between;
  align-items: flex-start;
  margin-bottom: 14rpx;
}
.leave-label { font-size: 26rpx; color: #8C7E74; flex-shrink: 0; margin-right: 20rpx; }
.leave-value { font-size: 26rpx; color: #4D4139; font-weight: 500; text-align: right; flex: 1; }
.leave-value.highlight { color: #0E7490; font-weight: 600; }
.leave-value.reason { font-weight: 400; word-break: break-all; }
.leave-value.remark { font-weight: 400; color: #D97706; word-break: break-all; }

.expand-bar {
  display: flex;
  justify-content: space-between;
  align-items: center;
  margin-top: 8rpx;
  padding-top: 16rpx;
  border-top: 1rpx solid #F0ECE8;
  font-size: 24rpx;
  color: #0E7490;
}
.expand-action { font-weight: 600; }
.lesson-list { margin-top: 12rpx; }
.lesson-row {
  display: flex;
  flex-direction: column;
  padding: 12rpx 16rpx;
  margin-bottom: 8rpx;
  background: #F7FAFC;
  border-radius: 12rpx;
}
.lesson-time { font-size: 24rpx; color: #2D2A26; font-weight: 500; }
.lesson-name { font-size: 22rpx; color: #8C7E74; margin-top: 4rpx; }
.lesson-empty { font-size: 24rpx; color: #C4B8AE; padding: 12rpx 0; }

.leave-card-footer {
  display: flex;
  justify-content: space-between;
  align-items: center;
  margin-top: 16rpx;
  padding-top: 12rpx;
  border-top: 1rpx solid #F0ECE8;
}
.leave-time { font-size: 22rpx; color: #C4B8AE; }
.cancel-btn { font-size: 24rpx; color: #E11D48; }

.list-end {
  text-align: center;
  padding: 24rpx 0 40rpx;
  font-size: 22rpx;
  color: #B8ADA4;
}

.status-tag {
  display: inline-block;
  font-size: 22rpx;
  font-weight: 500;
  padding: 4rpx 18rpx;
  border-radius: 20rpx;
  line-height: 1.5;
}
.status-pending { background: #FEF3C7; color: #92400E; }
.status-done { background: #D1FAE5; color: #065F46; }
.status-rejected { background: #FFE4E6; color: #9F1239; }
.status-partial { background: #DBEAFE; color: #1D4ED8; }
.status-closed { background: #E5E7EB; color: #4B5563; }
</style>
