<template>
  <view class="page-wrap">
    <text class="page-title">成长报告</text>
    <text class="page-sub">生成阶段统计、填写总评并发布给家长</text>

    <!-- 选择学员与周期 -->
    <view class="form-card">
      <text class="form-label">学员</text>
      <picker mode="selector" :range="studentLabels" :value="studentIndex" @change="onStudentChange">
        <view class="picker-field">{{ studentLabels[studentIndex] || '请选择学员' }}</view>
      </picker>

      <text class="form-label">周期类型</text>
      <view class="type-tabs">
        <text :class="['type-tab', { active: periodType === 1 }]" @click="setPeriodType(1)">月度</text>
        <text :class="['type-tab', { active: periodType === 2 }]" @click="setPeriodType(2)">学期</text>
      </view>

      <view class="date-row">
        <picker mode="date" :value="periodStart" @change="e => periodStart = e.detail.value">
          <view class="picker-field date-field">{{ periodStart || '开始日期' }}</view>
        </picker>
        <text class="date-sep">至</text>
        <picker mode="date" :value="periodEnd" @change="e => periodEnd = e.detail.value">
          <view class="picker-field date-field">{{ periodEnd || '结束日期' }}</view>
        </picker>
      </view>

      <button class="btn-primary generate-btn" :disabled="busy" @click="generate">
        {{ busy ? '处理中...' : '生成 / 重算报告' }}
      </button>
    </view>

    <!-- 当前报告 -->
    <view v-if="report" class="form-card">
      <view class="report-head">
        <text class="report-title">{{ periodText(report) }}</text>
        <text class="tag" :class="report.status === 2 ? 'tag-success' : 'tag-warning'">
          {{ report.status === 2 ? '已发布' : '草稿' }}
        </text>
      </view>
      <text class="report-meta">统计版本 v{{ report.version }} · {{ report.className || '' }}</text>

      <view class="stat-grid">
        <view class="stat-item">
          <text class="stat-value">{{ attRate() }}%</text>
          <text class="stat-label">出勤率</text>
        </view>
        <view class="stat-item">
          <text class="stat-value">{{ stat('lessonConsumed', 0) }}</text>
          <text class="stat-label">实消课时</text>
        </view>
        <view class="stat-item">
          <text class="stat-value">{{ stat('certificateCount', 0) }}</text>
          <text class="stat-label">考级证书</text>
        </view>
        <view class="stat-item">
          <text class="stat-value">{{ homework().submitted || 0 }}</text>
          <text class="stat-label">作业提交</text>
        </view>
      </view>

      <view class="score-box">
        <view class="score-row">
          <text class="score-label">数字评分</text>
          <text class="score-value">{{ homework().numericAvg || 0 }} 分（{{ homework().numericCount || 0 }} 次）</text>
        </view>
        <view class="score-row">
          <text class="score-label">等级折算</text>
          <text class="score-value">{{ homework().gradeAvg || 0 }} 分（{{ homework().gradeCount || 0 }} 次）</text>
        </view>
        <text class="score-note">{{ homework().gradeNote || '等级折算，仅供参考' }}</text>
        <view class="score-row">
          <text class="score-label">分类计数</text>
          <text class="score-value">
            数字 {{ homework().numericCount || 0 }} / 等级 {{ homework().gradeCount || 0 }}
            / 文字 {{ homework().otherCount || 0 }} / 未评分 {{ homework().ungradedCount || 0 }}
          </text>
        </view>
        <view v-if="distributionText()" class="score-row">
          <text class="score-label">等级分布</text>
          <text class="score-value">{{ distributionText() }}</text>
        </view>
      </view>

      <view v-if="tags().length" class="tag-row">
        <text v-for="t in tags()" :key="t" class="tag tag-primary">#{{ t }}</text>
      </view>

      <text class="form-label">教师总评</text>
      <textarea
        v-model="comment"
        class="comment-textarea"
        maxlength="1000"
        placeholder="写下本阶段的整体评价与下阶段建议..."
      />
      <button class="btn-secondary save-btn" :disabled="busy" @click="saveComment">保存总评</button>

      <view class="action-row">
        <button class="btn-secondary" :disabled="busy" @click="regenerate">重新生成统计</button>
        <button class="btn-primary" :disabled="busy || report.status === 2" @click="publish">
          {{ report.status === 2 ? '已发布' : '发布给家长' }}
        </button>
      </view>
      <text v-if="report.status === 2" class="publish-hint">
        报告已发布；重新生成统计后会回退为草稿，需再次发布确认。
      </text>
    </view>

    <!-- 该学员的历史报告 -->
    <text class="section-title">历史报告</text>
    <view v-if="reports.length === 0" class="empty-state"><text>暂无报告</text></view>
    <view v-else>
      <view v-for="r in reports" :key="r.id" class="history-item" @click="selectReport(r)">
        <view class="history-main">
          <text class="history-title">{{ periodText(r) }}</text>
          <text class="history-meta">v{{ r.version }} · {{ fmtTime(r.publishedAt) || '未发布' }}</text>
        </view>
        <text class="tag" :class="r.status === 2 ? 'tag-success' : 'tag-warning'">
          {{ r.status === 2 ? '已发布' : '草稿' }}
        </text>
      </view>
    </view>
  </view>
</template>

<script setup>
import { ref, computed, onMounted } from 'vue'
import { api } from '@/utils/request'
import { getErrorMessage } from '@/utils/error'

const students = ref([])
const studentIndex = ref(0)
const periodType = ref(1)
const periodStart = ref('')
const periodEnd = ref('')
const report = ref(null)
const reports = ref([])
const comment = ref('')
const busy = ref(false)

const studentLabels = computed(() => students.value.map(s =>
  `${s.studentName || ('学员' + s.studentId)}${s.className ? ' · ' + s.className : ''}`))

function currentStudent() {
  return students.value[studentIndex.value] || null
}

function setPeriodType(type) {
  periodType.value = type
  const now = new Date()
  const y = now.getFullYear()
  if (type === 2) {
    periodStart.value = `${y}-01-01`
    periodEnd.value = `${y}-12-31`
  } else {
    const m = now.getMonth() + 1
    const lastDay = new Date(y, m, 0).getDate()
    periodStart.value = `${y}-${String(m).padStart(2, '0')}-01`
    periodEnd.value = `${y}-${String(m).padStart(2, '0')}-${String(lastDay).padStart(2, '0')}`
  }
}

function parseStats() {
  if (!report.value || !report.value.statsJson) return {}
  try {
    return JSON.parse(report.value.statsJson) || {}
  } catch (e) {
    return {}
  }
}

function stat(key, fallback) {
  const value = parseStats()[key]
  return value != null ? value : fallback
}

function homework() {
  return parseStats().homework || {}
}

function attRate() {
  const rate = Number((parseStats().attendance || {}).rate)
  return Number.isFinite(rate) ? Math.round(rate * 100) : 0
}

function tags() {
  const list = parseStats().growthTags
  return Array.isArray(list) ? list : []
}

function distributionText() {
  const dist = homework().gradeDistribution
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

function onStudentChange(e) {
  studentIndex.value = Number(e.detail.value)
  report.value = null
  comment.value = ''
  loadReports()
}

function selectReport(r) {
  report.value = r
  comment.value = r.teacherComment || ''
  periodType.value = Number(r.periodType) || 1
  periodStart.value = r.periodStart || periodStart.value
  periodEnd.value = r.periodEnd || periodEnd.value
}

async function loadStudents() {
  try {
    const res = await api({ url: '/api/teacher/growth-reports/students' })
    students.value = res.data || []
    if (students.value.length) await loadReports()
  } catch (e) {
    if (!e || !e._handled) uni.showToast({ title: getErrorMessage(e, '加载学员失败'), icon: 'none' })
  }
}

async function loadReports() {
  const student = currentStudent()
  if (!student) return
  try {
    const res = await api({ url: `/api/teacher/growth-reports?studentId=${student.studentId}` })
    reports.value = res.data || []
  } catch (e) {
    if (!e || !e._handled) uni.showToast({ title: getErrorMessage(e, '加载报告失败'), icon: 'none' })
  }
}

async function generate() {
  if (busy.value) return
  const student = currentStudent()
  if (!student) return uni.showToast({ title: '请选择学员', icon: 'none' })
  if (!periodStart.value || !periodEnd.value) {
    return uni.showToast({ title: '请选择统计周期', icon: 'none' })
  }
  busy.value = true
  try {
    const res = await api({
      url: '/api/teacher/growth-reports',
      method: 'POST',
      data: {
        studentId: student.studentId,
        periodType: periodType.value,
        periodStart: periodStart.value,
        periodEnd: periodEnd.value
      }
    })
    report.value = res.data
    comment.value = res.data.teacherComment || ''
    uni.showToast({ title: '统计已生成', icon: 'success' })
    await loadReports()
  } catch (e) {
    if (!e || !e._handled) uni.showToast({ title: getErrorMessage(e, '生成失败'), icon: 'none' })
  } finally {
    busy.value = false
  }
}

async function regenerate() {
  if (busy.value || !report.value) return
  busy.value = true
  try {
    const res = await api({
      url: `/api/teacher/growth-reports/${report.value.id}/regenerate`,
      method: 'POST',
      data: { version: report.value.version }
    })
    report.value = res.data
    comment.value = res.data.teacherComment || comment.value
    uni.showToast({ title: '统计已重算', icon: 'success' })
    await loadReports()
  } catch (e) {
    if (!e || !e._handled) uni.showToast({ title: getErrorMessage(e, '重算失败'), icon: 'none' })
  } finally {
    busy.value = false
  }
}

async function saveComment() {
  if (busy.value || !report.value) return
  busy.value = true
  try {
    const res = await api({
      url: `/api/teacher/growth-reports/${report.value.id}/comment`,
      method: 'PUT',
      data: { comment: comment.value }
    })
    report.value = res.data
    uni.showToast({ title: '总评已保存', icon: 'success' })
  } catch (e) {
    if (!e || !e._handled) uni.showToast({ title: getErrorMessage(e, '保存失败'), icon: 'none' })
  } finally {
    busy.value = false
  }
}

async function publish() {
  if (busy.value || !report.value) return
  if (!comment.value.trim()) {
    return uni.showToast({ title: '请先填写教师总评', icon: 'none' })
  }
  busy.value = true
  try {
    // 发布前先保存最新总评，避免用户改了未保存直接发布
    await api({
      url: `/api/teacher/growth-reports/${report.value.id}/comment`,
      method: 'PUT',
      data: { comment: comment.value }
    })
    const res = await api({
      url: `/api/teacher/growth-reports/${report.value.id}/publish`,
      method: 'PUT'
    })
    report.value = res.data
    uni.showToast({ title: '已发布给家长', icon: 'success' })
    await loadReports()
  } catch (e) {
    if (!e || !e._handled) uni.showToast({ title: getErrorMessage(e, '发布失败'), icon: 'none' })
  } finally {
    busy.value = false
  }
}

onMounted(() => {
  setPeriodType(1)
  loadStudents()
})
</script>

<style scoped>
@import '@/styles/content.css';

.page-sub { font-size: 24rpx; color: #8C7E74; }

.form-card {
  margin: 16rpx 24rpx;
  padding: 24rpx;
  background: #FFFFFF;
  border-radius: 20rpx;
  box-shadow: 0 4rpx 16rpx rgba(14, 116, 144, 0.06);
}
.form-label { display: block; margin-top: 18rpx; font-size: 24rpx; color: #8C7E74; }
.form-label:first-child { margin-top: 0; }
.picker-field {
  margin-top: 8rpx;
  padding: 18rpx 20rpx;
  background: #F7F5F2;
  border-radius: 10rpx;
  font-size: 27rpx;
  color: #2D2A26;
}
.type-tabs { display: flex; gap: 16rpx; margin-top: 10rpx; }
.type-tab {
  padding: 10rpx 36rpx; border-radius: 999rpx;
  background: #F5F0ED; color: #8C7E74; font-size: 26rpx;
}
.type-tab.active { background: #0E7490; color: #FFF; }
.date-row { display: flex; align-items: center; gap: 12rpx; margin-top: 10rpx; }
.date-field { flex: 1; text-align: center; }
.date-sep { font-size: 24rpx; color: #8C7E74; }
.generate-btn { margin-top: 24rpx; }

.report-head { display: flex; justify-content: space-between; align-items: center; }
.report-title { font-size: 30rpx; font-weight: 700; color: #2D2A26; }
.report-meta { display: block; margin-top: 6rpx; font-size: 22rpx; color: #A89C93; }

.stat-grid {
  display: grid; grid-template-columns: repeat(4, 1fr); gap: 8rpx;
  margin-top: 18rpx; padding: 16rpx 0; background: #F7FBFC; border-radius: 12rpx;
}
.stat-item { display: flex; flex-direction: column; align-items: center; }
.stat-value { font-size: 32rpx; font-weight: 700; color: #0E7490; }
.stat-label { font-size: 22rpx; color: #8C7E74; margin-top: 4rpx; }

.score-box { margin-top: 16rpx; padding: 16rpx; background: #FFF8E1; border-radius: 10rpx; }
.score-row { display: flex; justify-content: space-between; padding: 4rpx 0; gap: 12rpx; }
.score-label { font-size: 24rpx; color: #8C7E74; white-space: nowrap; }
.score-value { font-size: 24rpx; color: #2D2A26; font-weight: 600; text-align: right; }
.score-note { display: block; margin-top: 4rpx; font-size: 21rpx; color: #A89C93; }

.tag-row { display: flex; flex-wrap: wrap; gap: 10rpx; margin-top: 16rpx; }

.comment-textarea {
  width: 100%; min-height: 200rpx; margin-top: 8rpx; padding: 18rpx;
  box-sizing: border-box; background: #F7F5F2; border-radius: 10rpx;
  font-size: 26rpx; color: #2D2A26;
}
.save-btn { margin-top: 16rpx; }
.action-row { display: flex; gap: 16rpx; margin-top: 20rpx; }
.action-row button { flex: 1; }
.publish-hint { display: block; margin-top: 12rpx; font-size: 22rpx; color: #A89C93; line-height: 1.5; }

.section-title { display: block; margin: 28rpx 24rpx 8rpx; font-size: 28rpx; font-weight: 600; color: #2D2A26; }
.history-item {
  display: flex; justify-content: space-between; align-items: center;
  margin: 12rpx 24rpx; padding: 20rpx 24rpx;
  background: #FFFFFF; border-radius: 16rpx;
}
.history-title { font-size: 27rpx; color: #2D2A26; font-weight: 600; }
.history-meta { display: block; margin-top: 4rpx; font-size: 22rpx; color: #A89C93; }
</style>
