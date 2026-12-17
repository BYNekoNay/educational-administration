<template>
  <view class="page-wrap">
    <text class="page-title">我的试听</text>
    <text class="page-sub">试听预约进度与已确认的上课安排</text>

    <view v-if="trials.length === 0" class="empty-state">
      <text>暂无试听预约</text>
      <text class="empty-hint">可在「课程报名」页点击「预约免费试听」提交</text>
    </view>

    <view v-else class="cell-group">
      <view v-for="t in trials" :key="t.id" class="cell trial-cell">
        <view class="cell-body">
          <view class="trial-head">
            <text class="trial-course">{{ t.courseName || '试听课程' }}</text>
            <text class="tag" :class="statusClass(t.status)">{{ statusText(t.status) }}</text>
          </view>
          <text class="trial-meta">学员：{{ t.studentName }}</text>
          <text v-if="t.preferredDate" class="trial-meta">期望日期：{{ t.preferredDate }}</text>
          <!-- 已确认/已到店：展示教务确认后的课次信息 -->
          <view v-if="(t.status === 1 || t.status === 2) && t.lessonDate" class="trial-lesson-box">
            <text class="trial-lesson-line">上课时间：{{ t.lessonDate }} {{ hhmm(t.startTime) }}<template v-if="t.endTime">-{{ hhmm(t.endTime) }}</template></text>
            <text v-if="t.className" class="trial-lesson-line">班级：{{ t.className }}</text>
            <text v-if="t.classroomName" class="trial-lesson-line">教室：{{ t.classroomName }}</text>
          </view>
          <text v-if="t.status === 2 && t.checkedInAt" class="trial-meta">已到店签到：{{ fmtTime(t.checkedInAt) }}</text>
          <text v-if="t.feedback" class="trial-meta trial-feedback">试听反馈：{{ t.feedback }}</text>
          <text v-if="t.status === 3" class="trial-meta trial-noshow">该次试听标记为爽约，如需试听请联系教务重新安排</text>
        </view>
        <view class="cell-footer">
          <button
            v-if="t.status === 0 || t.status === 1"
            class="btn-secondary trial-cancel-btn"
            @click="cancelTrial(t)"
          >取消预约</button>
        </view>
      </view>
    </view>
  </view>
</template>

<script setup>
import { ref, onMounted } from 'vue'
import { api } from '@/utils/request'
import { getErrorMessage } from '@/utils/error'
import { hhmm } from '@/utils/date'

const trials = ref([])
const cancelingId = ref(null)

function statusText(s) {
  return { 0: '待确认', 1: '已确认', 2: '已到店试听', 3: '爽约', 4: '已取消' }[Number(s)] || '未知'
}
function statusClass(s) {
  return { 0: 'tag-warning', 1: 'tag-info', 2: 'tag-success', 3: 'tag-danger', 4: 'tag-muted' }[Number(s)] || 'tag-muted'
}
function fmtTime(t) {
  if (!t) return ''
  return String(t).replace('T', ' ').slice(0, 16)
}

async function loadData() {
  try {
    const res = await api({ url: '/api/parent/trials' })
    trials.value = res.data || []
  } catch (e) {
    if (!e || !e._handled) uni.showToast({ title: getErrorMessage(e, '加载失败'), icon: 'none' })
  }
}

function cancelTrial(t) {
  if (cancelingId.value) return
  cancelingId.value = t.id
  uni.showModal({
    title: '取消预约',
    content: `确认取消「${t.studentName}」的试听预约？`,
    success: async (res) => {
      if (!res.confirm) { cancelingId.value = null; return }
      try {
        await api({ url: `/api/parent/trials/${t.id}/cancel`, method: 'PUT' })
        uni.showToast({ title: '已取消', icon: 'success' })
        loadData()
      } catch (e) {
        if (!e || !e._handled) uni.showToast({ title: getErrorMessage(e, '取消失败'), icon: 'none' })
      } finally {
        cancelingId.value = null
      }
    },
    fail: () => { cancelingId.value = null }
  })
}

onMounted(loadData)
</script>

<style scoped>
@import '@/styles/content.css';

.page-sub { font-size: 24rpx; color: #8C7E74; }

.trial-head { display: flex; justify-content: space-between; align-items: center; }
.trial-course { font-size: 30rpx; font-weight: 600; color: #2D2A26; }
.trial-meta { font-size: 24rpx; color: #8C7E74; margin-top: 8rpx; display: block; }
.trial-noshow { color: #DC2626; }
.trial-feedback { color: #4D4139; }
.empty-hint { font-size: 22rpx; color: #C4B8AE; margin-top: 8rpx; display: block; }

.trial-lesson-box {
  margin-top: 12rpx; padding: 16rpx 20rpx;
  background: #E0F7FA; border-left: 6rpx solid #0E7490; border-radius: 8rpx;
}
.trial-lesson-line { font-size: 24rpx; color: #0E7490; line-height: 1.7; display: block; }
.trial-cancel-btn { font-size: 26rpx; }
</style>
