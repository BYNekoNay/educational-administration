<template>
  <view class="page-wrap">
    <text class="page-title">我的评价</text>
    <text class="page-sub">家长对课次与课程/教师的评分与反馈</text>

    <view v-if="loading" class="empty-state"><text>加载中...</text></view>
    <template v-else>
      <view class="summary-card">
        <view class="summary-main">
          <text class="summary-score">{{ summary.averageRating || '0.0' }}</text>
          <text class="summary-unit">分</text>
        </view>
        <view class="summary-side">
          <text class="summary-total">共 {{ summary.total || 0 }} 条评价</text>
          <view class="summary-stars">{{ starText(Math.round(summary.averageRating || 0)) }}</view>
        </view>
      </view>

      <view class="dist-card">
        <view v-for="(count, star) in summary.distribution || {}" :key="star" class="dist-row">
          <text class="dist-label">{{ star }} 星</text>
          <view class="dist-bar">
            <view class="dist-bar-inner" :style="{ width: distPercent(count) }"></view>
          </view>
          <text class="dist-count">{{ count }}</text>
        </view>
      </view>

      <view v-if="!(summary.latest || []).length" class="empty-state">
        <text>暂无评价</text>
      </view>
      <view v-for="e in summary.latest || []" :key="e.id" class="eval-card">
        <view class="eval-top">
          <text class="eval-course">{{ e.courseName || '-' }}</text>
          <text class="eval-stars">{{ starText(e.rating) }}</text>
        </view>
        <text class="eval-meta">{{ e.studentName }} · {{ (e.createTime || '').replace('T', ' ').substring(0, 16) }}</text>
        <text class="eval-content">{{ e.content || '（未填写文字评价）' }}</text>
        <view v-if="e.reply" class="eval-reply">
          <text class="eval-reply-label">机构回复</text>
          <text class="eval-reply-text">{{ e.reply }}</text>
        </view>
      </view>
    </template>
  </view>
</template>

<script setup>
import { ref, onMounted } from 'vue'
import { api } from '@/utils/request'
import { getErrorMessage } from '@/utils/error'

const loading = ref(true)
const summary = ref({ total: 0, averageRating: 0, distribution: {}, latest: [] })

function starText(n) {
  const v = Number(n) || 0
  return '★'.repeat(v) + '☆'.repeat(Math.max(0, 5 - v))
}

function distPercent(count) {
  const total = Number(summary.value.total) || 0
  if (!total) return '0%'
  return `${Math.round((Number(count) || 0) / total * 100)}%`
}

async function load() {
  loading.value = true
  try {
    const res = await api({ url: '/api/teacher/evaluations/summary' })
    summary.value = res.data || summary.value
  } catch (e) {
    if (!e || !e._handled) uni.showToast({ title: getErrorMessage(e, '加载评价失败'), icon: 'none' })
  } finally {
    loading.value = false
  }
}

onMounted(load)
</script>

<style scoped>
@import '@/styles/content.css';

.summary-card {
  margin: 0 24rpx 16rpx;
  padding: 28rpx;
  border-radius: 20rpx;
  background: linear-gradient(135deg, #0E7490, #155E75);
  color: #FFF;
  display: flex;
  align-items: center;
  gap: 24rpx;
}
.summary-main { display: flex; align-items: baseline; }
.summary-score { font-size: 64rpx; font-weight: 700; }
.summary-unit { font-size: 24rpx; margin-left: 6rpx; opacity: 0.85; }
.summary-side { display: flex; flex-direction: column; gap: 8rpx; }
.summary-total { font-size: 24rpx; opacity: 0.9; }
.summary-stars { font-size: 28rpx; color: #FDE68A; letter-spacing: 2rpx; }
.dist-card {
  margin: 0 24rpx 16rpx;
  padding: 20rpx 24rpx;
  background: #FFF;
  border-radius: 16rpx;
}
.dist-row { display: flex; align-items: center; gap: 12rpx; padding: 6rpx 0; }
.dist-label { width: 70rpx; font-size: 22rpx; color: #8C7E74; }
.dist-bar { flex: 1; height: 14rpx; background: #F0ECE8; border-radius: 7rpx; overflow: hidden; }
.dist-bar-inner { height: 100%; background: #0E7490; border-radius: 7rpx; }
.dist-count { width: 50rpx; text-align: right; font-size: 22rpx; color: #8C7E74; }
.eval-card {
  background: #FFF;
  border-radius: 16rpx;
  margin: 0 24rpx 16rpx;
  padding: 24rpx 28rpx;
  box-shadow: 0 2rpx 12rpx rgba(45, 42, 38, 0.04);
}
.eval-top { display: flex; justify-content: space-between; align-items: center; }
.eval-course { font-size: 28rpx; font-weight: 600; color: #2D2A26; flex: 1; }
.eval-stars { font-size: 24rpx; color: #F59E0B; }
.eval-meta { display: block; font-size: 22rpx; color: #8C7E74; margin-top: 8rpx; }
.eval-content { display: block; font-size: 25rpx; color: #4D4139; margin-top: 10rpx; line-height: 1.6; }
.eval-reply { margin-top: 12rpx; background: #FAF8F5; border-radius: 12rpx; padding: 12rpx 16rpx; }
.eval-reply-label { font-size: 22rpx; color: #0E7490; margin-right: 8rpx; }
.eval-reply-text { font-size: 24rpx; color: #4D4139; }
.empty-state { text-align: center; padding: 60rpx 0; color: #8C7E74; font-size: 24rpx; }
</style>
