<template>
  <view class="page-wrap">
    <StudentSwitcher @change="onStudentChange" />
    <text class="page-title">成长报告</text>
    <text class="page-sub">老师发布的阶段成长报告</text>

    <view v-if="!studentId" class="empty-state"><text>请先绑定学员</text></view>
    <template v-else>
      <view v-if="reports.length === 0" class="empty-state"><text>暂无已发布的成长报告</text></view>
      <view v-else>
        <view v-for="r in reports" :key="r.id" class="report-card">
          <view class="report-head">
            <text class="report-title">{{ periodText(r) }}</text>
            <text class="tag tag-success">已发布</text>
          </view>
          <text class="report-time">发布于 {{ fmtTime(r.publishedAt) }}</text>

          <view class="stat-grid">
            <view class="stat-item">
              <text class="stat-value">{{ attRate(r) }}%</text>
              <text class="stat-label">出勤率</text>
            </view>
            <view class="stat-item">
              <text class="stat-value">{{ consumed(r) }}</text>
              <text class="stat-label">实消课时</text>
            </view>
            <view class="stat-item">
              <text class="stat-value">{{ certCount(r) }}</text>
              <text class="stat-label">考级证书</text>
            </view>
            <view class="stat-item">
              <text class="stat-value">{{ homeworkSubmitted(r) }}</text>
              <text class="stat-label">作业提交</text>
            </view>
          </view>

          <view v-if="homework(r).numericCount > 0 || homework(r).gradeCount > 0" class="score-box">
            <view v-if="homework(r).numericCount > 0" class="score-row">
              <text class="score-label">数字评分</text>
              <text class="score-value">{{ homework(r).numericAvg }} 分（{{ homework(r).numericCount }} 次）</text>
            </view>
            <view v-if="homework(r).gradeCount > 0" class="score-row">
              <text class="score-label">等级折算</text>
              <text class="score-value">{{ homework(r).gradeAvg }} 分（{{ homework(r).gradeCount }} 次）</text>
            </view>
            <text v-if="homework(r).gradeCount > 0" class="score-note">{{ homework(r).gradeNote || '等级折算，仅供参考' }}</text>
            <view v-if="distributionText(r)" class="score-row">
              <text class="score-label">等级分布</text>
              <text class="score-value">{{ distributionText(r) }}</text>
            </view>
          </view>

          <view v-if="tags(r).length" class="tag-row">
            <text v-for="t in tags(r)" :key="t" class="tag tag-primary">#{{ t }}</text>
          </view>

          <view v-if="r.teacherComment" class="comment-box">
            <text class="comment-label">教师总评</text>
            <text class="comment-text">{{ r.teacherComment }}</text>
          </view>
        </view>
      </view>
    </template>
  </view>
</template>

<script setup>
import { ref, onMounted } from 'vue'
import { api, getCurrentStudentId } from '@/utils/request'
import { getErrorMessage } from '@/utils/error'
import StudentSwitcher from '@/components/StudentSwitcher.vue'

const studentId = ref(getCurrentStudentId())
const reports = ref([])

function onStudentChange(id) {
  studentId.value = id
  loadData()
}

function parseStats(r) {
  if (!r || !r.statsJson) return {}
  try {
    return JSON.parse(r.statsJson) || {}
  } catch (e) {
    return {}
  }
}

function homework(r) {
  return parseStats(r).homework || {}
}

function attRate(r) {
  const attendance = parseStats(r).attendance || {}
  const rate = Number(attendance.rate)
  return Number.isFinite(rate) ? Math.round(rate * 100) : 0
}

function consumed(r) {
  return parseStats(r).lessonConsumed != null ? parseStats(r).lessonConsumed : 0
}

function certCount(r) {
  return parseStats(r).certificateCount != null ? parseStats(r).certificateCount : 0
}

function homeworkSubmitted(r) {
  return homework(r).submitted != null ? homework(r).submitted : 0
}

function tags(r) {
  const list = parseStats(r).growthTags
  return Array.isArray(list) ? list : []
}

function distributionText(r) {
  const dist = homework(r).gradeDistribution
  if (!dist || typeof dist !== 'object') return ''
  return Object.keys(dist).map(k => `${k}×${dist[k]}`).join('  ')
}

function periodText(r) {
  const start = r.periodStart || ''
  if (Number(r.periodType) === 2) return `${start} ~ ${r.periodEnd || ''} 学期报告`
  const parts = String(start).split('-')
  if (parts.length >= 2) return `${parts[0]}年${Number(parts[1])}月成长报告`
  return '阶段成长报告'
}

function fmtTime(t) {
  if (!t) return ''
  return String(t).replace('T', ' ').slice(0, 16)
}

async function loadData() {
  if (!studentId.value) return
  const sid = studentId.value
  try {
    const res = await api({ url: `/api/parent/students/${sid}/growth-reports` })
    if (sid !== studentId.value) return
    reports.value = res.data || []
  } catch (e) {
    if (!e || !e._handled) uni.showToast({ title: getErrorMessage(e, '加载失败'), icon: 'none' })
  }
}

onMounted(loadData)
</script>

<style scoped>
@import '@/styles/content.css';

.page-sub { font-size: 24rpx; color: #8C7E74; }

.report-card {
  margin: 16rpx 24rpx;
  padding: 24rpx;
  background: #FFFFFF;
  border-radius: 20rpx;
  box-shadow: 0 4rpx 16rpx rgba(14, 116, 144, 0.06);
}
.report-head { display: flex; justify-content: space-between; align-items: center; }
.report-title { font-size: 30rpx; font-weight: 700; color: #2D2A26; }
.report-time { display: block; margin-top: 8rpx; font-size: 22rpx; color: #A89C93; }

.stat-grid {
  display: grid;
  grid-template-columns: repeat(4, 1fr);
  gap: 8rpx;
  margin-top: 20rpx;
  padding: 16rpx 0;
  background: #F7FBFC;
  border-radius: 12rpx;
}
.stat-item { display: flex; flex-direction: column; align-items: center; }
.stat-value { font-size: 32rpx; font-weight: 700; color: #0E7490; }
.stat-label { font-size: 22rpx; color: #8C7E74; margin-top: 4rpx; }

.score-box { margin-top: 16rpx; padding: 16rpx; background: #FFF8E1; border-radius: 10rpx; }
.score-row { display: flex; justify-content: space-between; padding: 4rpx 0; }
.score-label { font-size: 24rpx; color: #8C7E74; }
.score-value { font-size: 25rpx; color: #2D2A26; font-weight: 600; }
.score-note { display: block; margin-top: 4rpx; font-size: 21rpx; color: #A89C93; }

.tag-row { display: flex; flex-wrap: wrap; gap: 10rpx; margin-top: 16rpx; }

.comment-box {
  margin-top: 16rpx;
  padding: 18rpx;
  border-radius: 10rpx;
  background: #E8F5E9;
  border-left: 6rpx solid #10B981;
}
.comment-label { font-size: 23rpx; color: #4d6b52; display: block; margin-bottom: 6rpx; }
.comment-text { font-size: 26rpx; color: #333; line-height: 1.6; }
</style>
