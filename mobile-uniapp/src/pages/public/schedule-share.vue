<template>
  <view class="share-page">
    <view v-if="loading" class="state-box"><text>加载中...</text></view>
    <view v-else-if="error" class="state-box">
      <text class="state-title">链接不可用</text>
      <text class="state-tip">{{ error }}</text>
    </view>
    <view v-else>
      <view class="share-header">
        <text class="share-title">{{ data.studentName }} 的课表</text>
        <text class="share-sub">{{ data.contactPhone }} · 有效期至 {{ formatTime(data.expireTime) }}</text>
      </view>

      <view v-if="!data.lessons || data.lessons.length === 0" class="state-box">
        <text>暂无课次安排</text>
      </view>

      <view v-for="l in data.lessons" :key="l.id" class="lesson-card">
        <view class="lesson-top">
          <text class="lesson-date">{{ l.lessonDate }} {{ weekday(l.lessonDate) }}</text>
          <text class="lesson-status">{{ statusText(l) }}</text>
        </view>
        <view class="lesson-row">
          <text class="lesson-label">时间</text>
          <text class="lesson-value">{{ (l.startTime || '').slice(0, 5) }} - {{ (l.endTime || '').slice(0, 5) }}</text>
        </view>
        <view class="lesson-row">
          <text class="lesson-label">课程</text>
          <text class="lesson-value">{{ l.courseName || '-' }}</text>
        </view>
        <view class="lesson-row">
          <text class="lesson-label">班级</text>
          <text class="lesson-value">{{ l.className || '-' }}</text>
        </view>
        <view class="lesson-row">
          <text class="lesson-label">教师</text>
          <text class="lesson-value">{{ l.teacherName || '-' }}</text>
        </view>
        <view class="lesson-row">
          <text class="lesson-label">教室</text>
          <text class="lesson-value">{{ l.classroomName || '-' }}</text>
        </view>
      </view>

      <text class="share-footer">本页面由家长分享，仅只读展示，姓名与手机号已脱敏。</text>
    </view>
  </view>
</template>

<script setup>
import { ref } from 'vue'
import { onLoad } from '@dcloudio/uni-app'
import { api } from '@/utils/request'
import { getErrorMessage } from '@/utils/error'

const loading = ref(true)
const error = ref('')
const data = ref({})

onLoad(async (query) => {
  const token = query?.token
  if (!token) {
    loading.value = false
    error.value = '缺少分享令牌'
    return
  }
  try {
    const res = await api({ url: `/api/public/schedule-shares/${token}` })
    data.value = res.data || {}
  } catch (e) {
    error.value = getErrorMessage(e, '链接已失效或不存在')
  } finally {
    loading.value = false
  }
})

function weekday(d) {
  if (!d) return ''
  const [y, m, day] = String(d).substring(0, 10).split('-').map(Number)
  const names = ['周日', '周一', '周二', '周三', '周四', '周五', '周六']
  return names[new Date(y, m - 1, day).getDay()]
}

function statusText(l) {
  if (l.status === 3) return '已取消'
  if (l.status === 4) return '已调课'
  if (l.status === 2) return '已完成'
  const today = new Date()
  const [y, m, day] = String(l.lessonDate || '').substring(0, 10).split('-').map(Number)
  const date = new Date(y, m - 1, day)
  today.setHours(0, 0, 0, 0)
  if (date.getTime() === today.getTime()) return '今日'
  return date < today ? '已完成' : '待上课'
}

function formatTime(t) {
  return t ? String(t).replace('T', ' ').substring(0, 16) : '-'
}
</script>

<style scoped>
.share-page {
  min-height: 100vh;
  background: #FAF8F5;
  padding: 24rpx 0 40rpx;
}
.share-header {
  margin: 0 24rpx 20rpx;
  padding: 28rpx;
  background: linear-gradient(135deg, #0E7490, #155E75);
  border-radius: 20rpx;
  color: #FFF;
}
.share-title { display: block; font-size: 36rpx; font-weight: 700; }
.share-sub { display: block; font-size: 22rpx; opacity: 0.85; margin-top: 10rpx; }
.lesson-card {
  background: #FFF;
  border-radius: 16rpx;
  margin: 0 24rpx 16rpx;
  padding: 24rpx 28rpx;
  box-shadow: 0 2rpx 12rpx rgba(45, 42, 38, 0.04);
}
.lesson-top {
  display: flex;
  justify-content: space-between;
  align-items: center;
  padding-bottom: 12rpx;
  border-bottom: 1rpx solid #F0ECE8;
  margin-bottom: 10rpx;
}
.lesson-date { font-size: 28rpx; font-weight: 700; color: #2D2A26; }
.lesson-status { font-size: 22rpx; color: #0E7490; background: #ECFEFF; padding: 4rpx 14rpx; border-radius: 16rpx; }
.lesson-row { display: flex; padding: 6rpx 0; }
.lesson-label { width: 90rpx; font-size: 24rpx; color: #8C7E74; flex-shrink: 0; }
.lesson-value { font-size: 25rpx; color: #2D2A26; flex: 1; }
.state-box { text-align: center; padding: 100rpx 40rpx; }
.state-title { display: block; font-size: 32rpx; font-weight: 600; color: #2D2A26; }
.state-tip { display: block; font-size: 24rpx; color: #8C7E74; margin-top: 12rpx; }
.share-footer {
  display: block;
  text-align: center;
  font-size: 22rpx;
  color: #8C7E74;
  padding: 30rpx 40rpx 0;
}
</style>
