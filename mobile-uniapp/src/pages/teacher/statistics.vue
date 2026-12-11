<template>
  <view class="page-wrap">
    <text class="page-title">课时统计</text>
    <text class="page-sub">本月教学数据概览</text>

    <!-- Stats cards -->
    <view class="stats-row">
      <view class="stat-card">
        <text class="stat-value">{{ stats.mainLessons }}</text>
        <text class="stat-label">已排课时</text>
      </view>
      <view class="stat-card">
        <text class="stat-value">{{ stats.subLessons }}</text>
        <text class="stat-label">已完成课时</text>
      </view>
      <view class="stat-card">
        <text class="stat-value">{{ stats.attendanceRate }}%</text>
        <text class="stat-label">到课率</text>
      </view>
      <view class="stat-card">
        <text class="stat-value">{{ stats.completionRate }}%</text>
        <text class="stat-label">完成率</text>
      </view>
    </view>

    <!-- 区间筛选：周/月快捷 + 自定义日期 + 课程/班级本地筛选 -->
    <view class="filter-card">
      <view class="filter-head">
        <text class="filter-title">授课明细区间</text>
        <view class="range-tabs">
          <text :class="['range-tab', { active: rangeMode === 'week' }]" @click="setRange('week')">本周</text>
          <text :class="['range-tab', { active: rangeMode === 'month' }]" @click="setRange('month')">本月</text>
          <text :class="['range-tab', { active: rangeMode === 'quarter' }]" @click="setRange('quarter')">近三月</text>
        </view>
      </view>
      <view class="date-row">
        <picker mode="date" :value="dateFrom" @change="e => { dateFrom = e.detail.value; rangeMode = 'custom'; loadRange() }">
          <view class="date-field">{{ dateFrom || '开始日期' }}</view>
        </picker>
        <text class="date-sep">至</text>
        <picker mode="date" :value="dateTo" @change="e => { dateTo = e.detail.value; rangeMode = 'custom'; loadRange() }">
          <view class="date-field">{{ dateTo || '结束日期' }}</view>
        </picker>
      </view>
      <view class="filter-row">
        <picker mode="selector" :range="courseOptions" :value="courseIndex" @change="e => courseIndex = Number(e.detail.value)">
          <view class="filter-field">课程：{{ courseOptions[courseIndex] || '全部' }}</view>
        </picker>
        <picker mode="selector" :range="classOptions" :value="classIndex" @change="e => classIndex = Number(e.detail.value)">
          <view class="filter-field">班级：{{ classOptions[classIndex] || '全部' }}</view>
        </picker>
      </view>
      <view class="range-summary">
        <text>共 {{ filteredRangeLessons.length }} 课次 · 已完成 {{ rangeDoneCount }} · 待上课 {{ rangePendingCount }}</text>
      </view>
    </view>

    <view v-if="rangeLoading" class="empty-state"><text>明细加载中...</text></view>
    <view v-else-if="filteredRangeLessons.length === 0" class="empty-state"><text>该区间暂无授课记录</text></view>
    <scroll-view v-else scroll-y class="range-list" :style="{ maxHeight: '45vh' }">
      <view class="cell-group">
        <view v-for="l in filteredRangeLessons" :key="l.id" class="cell range-item">
          <view class="cell-body">
            <view class="range-item-top">
              <text class="range-date">{{ l.lessonDate }} {{ l.startTime?.slice(0,5) }}-{{ l.endTime?.slice(0,5) }}</text>
              <text class="detail-status" :class="statusClass(l.status)">{{ statusLabel(l.status) }}</text>
            </view>
            <text class="range-class">{{ l.courseName || '' }}{{ l.courseName && l.className ? ' · ' : '' }}{{ l.className || '' }}</text>
          </view>
        </view>
      </view>
    </scroll-view>

    <!-- Monthly trend -->
    <view class="section-header">近6个月授课趋势</view>
    <view v-if="trends.length > 0" class="cell-group">
      <view
        class="cell trend-cell"
        v-for="(item, idx) in trends"
        :key="idx"
        @click="showMonthDetail(item)"
      >
        <view class="cell-body">
          <text class="cell-title">{{ item.month }}</text>
        </view>
        <view class="cell-footer">
          <text class="trend-count">{{ item.count }} 课时</text>
        </view>
      </view>
    </view>
    <view v-if="trends.length === 0" class="empty-state"><text>暂无授课记录</text></view>

    <!-- 月份详情弹窗 -->
    <view v-if="detailVisible" class="overlay" @click="detailVisible = false">
      <view class="detail-panel" @click.stop>
        <view class="detail-header">
          <text class="detail-title">{{ detailMonth }} 授课明细</text>
          <view class="ic ic-sm ic-close detail-close" @click="detailVisible = false"></view>
        </view>
        <view v-if="detailLoading" class="detail-loading"><text>加载中...</text></view>
        <view v-else-if="detailLessons.length === 0" class="empty-state"><text>该月无授课记录</text></view>
        <scroll-view v-else scroll-y class="detail-list" :style="{ maxHeight: detailMaxHeight }">
          <view class="detail-item" v-for="l in detailLessons" :key="l.id">
            <view class="detail-item-top">
              <text class="detail-date">{{ fmtLessonDate(l.lessonDate) }}</text>
              <text class="detail-time">{{ l.startTime?.slice(0,5) }}-{{ l.endTime?.slice(0,5) }}</text>
              <text class="detail-status" :class="statusClass(l.status)">{{ statusLabel(l.status) }}</text>
            </view>
            <text class="detail-class">{{ l.courseName || '' }}{{ l.courseName && l.className ? ' · ' : '' }}{{ l.className || '' }}</text>
          </view>
        </scroll-view>
      </view>
    </view>
  </view>
</template>

<script setup>
import { ref, reactive, computed, onMounted } from 'vue'
import { api } from '@/utils/request'
import { fetchAllPages } from '@/utils/pagination'
const stats = reactive({ mainLessons: 0, subLessons: 0, attendanceRate: 0, completionRate: 0 })
const trends = ref([])

// 区间筛选状态
const rangeMode = ref('month')
const dateFrom = ref('')
const dateTo = ref('')
const rangeLessons = ref([])
const rangeLoading = ref(false)
const courseIndex = ref(0)
const classIndex = ref(0)
let rangeSeq = 0

const courseOptions = computed(() => {
  const names = [...new Set(rangeLessons.value.map(l => l.courseName).filter(Boolean))]
  return ['全部课程', ...names]
})
const classOptions = computed(() => {
  const names = [...new Set(rangeLessons.value.map(l => l.className).filter(Boolean))]
  return ['全部班级', ...names]
})
const filteredRangeLessons = computed(() => {
  const course = courseIndex.value > 0 ? courseOptions.value[courseIndex.value] : ''
  const className = classIndex.value > 0 ? classOptions.value[classIndex.value] : ''
  return rangeLessons.value.filter(l => {
    if (course && l.courseName !== course) return false
    if (className && l.className !== className) return false
    return true
  })
})
const rangeDoneCount = computed(() => filteredRangeLessons.value.filter(l => Number(l.status) === 2).length)
const rangePendingCount = computed(() => filteredRangeLessons.value.filter(l => Number(l.status) === 1).length)

function pad2(n) { return String(n).padStart(2, '0') }
function toYmd(d) { return `${d.getFullYear()}-${pad2(d.getMonth() + 1)}-${pad2(d.getDate())}` }
function startOfWeek(d) {
  const x = new Date(d)
  const day = x.getDay() || 7
  x.setDate(x.getDate() - (day - 1))
  return x
}
function endOfWeek(d) {
  const x = startOfWeek(d)
  x.setDate(x.getDate() + 6)
  return x
}

function setRange(mode) {
  rangeMode.value = mode
  const now = new Date()
  if (mode === 'week') {
    dateFrom.value = toYmd(startOfWeek(now))
    dateTo.value = toYmd(endOfWeek(now))
  } else if (mode === 'quarter') {
    const start = new Date(now)
    start.setDate(start.getDate() - 89)
    dateFrom.value = toYmd(start)
    dateTo.value = toYmd(now)
  } else {
    dateFrom.value = `${now.getFullYear()}-${pad2(now.getMonth() + 1)}-01`
    dateTo.value = toYmd(new Date(now.getFullYear(), now.getMonth() + 1, 0))
  }
  courseIndex.value = 0
  classIndex.value = 0
  loadRange()
}

async function loadRange() {
  if (!dateFrom.value || !dateTo.value) return
  const seq = ++rangeSeq
  rangeLoading.value = true
  try {
    // 区间明细按统计口径拉全所有分页，避免 pageSize 上限导致静默截断
    const records = await fetchAllPages(async ({ pageNum, pageSize }) => {
      const res = await api({ url: `/api/teacher/lessons?pageNum=${pageNum}&pageSize=${pageSize}&dateFrom=${dateFrom.value}&dateTo=${dateTo.value}` })
      return res.data || { records: [], total: 0 }
    })
    if (seq !== rangeSeq) return
    rangeLessons.value = records
    if (courseIndex.value >= courseOptions.value.length) courseIndex.value = 0
    if (classIndex.value >= classOptions.value.length) classIndex.value = 0
  } catch (e) {
    if (seq !== rangeSeq) return
    if (!e || !e._handled) uni.showToast({ title: '区间明细加载失败', icon: 'none' })
  } finally {
    if (seq === rangeSeq) rangeLoading.value = false
  }
}

// 弹窗状态
const detailVisible = ref(false)
const detailMonth = ref('')
const detailLessons = ref([])
const detailLoading = ref(false)
const detailMaxHeight = '60vh'

onMounted(async () => {
  setRange('month')
  try {
    const overviewRes = await api({ url: '/api/teacher/statistics' })
    const overview = overviewRes.data || {}
    stats.mainLessons = overview.thisMonth?.scheduledLessonCount ?? overview.thisMonth?.lessonCount ?? 0
    stats.subLessons = overview.thisMonth?.completedLessonCount ?? 0
    stats.attendanceRate = Math.round((overview.attendanceRate || 0) * 100)
    stats.completionRate = Math.round((overview.completionRate || 0) * 100)
  } catch (e) {
    if (!e || !e._handled) uni.showToast({ title: '统计数据加载失败', icon: 'none' })
  }
  try {
    const monthlyRes = await api({ url: '/api/teacher/statistics/monthly' })
    trends.value = (monthlyRes.data || []).slice(-6).map(item => ({
      month: item.month,
      count: item.lessonCount || 0
    }))
  } catch (e) {
    if (!e || !e._handled) uni.showToast({ title: '趋势数据加载失败', icon: 'none' })
  }
})

function fmtLessonDate(d) {
  if (!d) return '-'
  const parts = String(d).split('-')
  return parts.length === 3 ? `${parseInt(parts[1])}/${parseInt(parts[2])}` : String(d)
}

function statusLabel(s) {
  return { 1: '待上课', 2: '已完成', 3: '已取消', 4: '已调课' }[s] || ''
}
function statusClass(s) {
  return { 1: 's-pending', 2: 's-done', 3: 's-cancel', 4: 's-adjust' }[s] || ''
}

async function showMonthDetail(item) {
  detailMonth.value = item.month  // e.g. "2026-07"
  detailVisible.value = true
  detailLoading.value = true
  detailLessons.value = []
  try {
    const [y, m] = item.month.split('-')
    const dateFrom = `${y}-${m}-01`
    const lastDay = new Date(parseInt(y), parseInt(m), 0).getDate()
    const dateTo = `${y}-${m}-${String(lastDay).padStart(2, '0')}`
    // 月度明细是「该月全部课次」的统计口径，逐页拉全，避免 pageSize 上限截断
    const records = await fetchAllPages(async ({ pageNum, pageSize }) => {
      const res = await api({ url: `/api/teacher/lessons?pageNum=${pageNum}&pageSize=${pageSize}&dateFrom=${dateFrom}&dateTo=${dateTo}` })
      return res.data || { records: [], total: 0 }
    })
    detailLessons.value = records.filter(l => Number(l.status) !== 3)
  } catch (e) {
    if (!e || !e._handled) uni.showToast({ title: '加载失败', icon: 'none' })
  } finally {
    detailLoading.value = false
  }
}
</script>

<style scoped>
@import '@/styles/content.css';

.stats-row {
  display: flex;
  margin: 0 32rpx 16rpx;
  background: #FFF;
  border-radius: 16rpx;
  overflow: hidden;
}
.stat-card {
  flex: 1;
  display: flex;
  flex-direction: column;
  align-items: center;
  padding: 32rpx 16rpx;
  position: relative;
}
.stat-card + .stat-card::before {
  content: '';
  position: absolute;
  left: 0;
  top: 24rpx;
  bottom: 24rpx;
  width: 1rpx;
  background: #F0F0F0;
}
.stat-card .stat-value {
  font-size: 48rpx;
  font-weight: 700;
  color: #0E7490;
}
.stat-card .stat-label {
  font-size: 24rpx;
  color: #8C7E74;
  margin-top: 8rpx;
}

.trend-cell {
  min-height: 88rpx;
  cursor: pointer;
}
.trend-cell:active {
  background: #F0F8FA;
}
.trend-count {
  font-size: 28rpx;
  font-weight: 600;
  color: #0E7490;
}

/* ─── 区间筛选 ─── */
.filter-card {
  margin: 0 24rpx 20rpx;
  padding: 24rpx;
  background: #FFF;
  border-radius: 20rpx;
  box-shadow: 0 4rpx 16rpx rgba(14, 116, 144, 0.06);
}
.filter-head {
  display: flex;
  justify-content: space-between;
  align-items: center;
}
.filter-title {
  font-size: 28rpx;
  font-weight: 600;
  color: #2D2A26;
}
.range-tabs { display: flex; gap: 12rpx; }
.range-tab {
  padding: 8rpx 24rpx;
  border-radius: 999rpx;
  background: #F5F0ED;
  color: #8C7E74;
  font-size: 24rpx;
}
.range-tab.active { background: #0E7490; color: #FFF; }
.date-row { display: flex; align-items: center; gap: 12rpx; margin-top: 18rpx; }
.date-field {
  min-width: 220rpx;
  padding: 14rpx 16rpx;
  background: #F7F5F2;
  border-radius: 10rpx;
  font-size: 24rpx;
  color: #2D2A26;
  text-align: center;
}
.date-sep { font-size: 24rpx; color: #8C7E74; }
.filter-row { display: flex; gap: 16rpx; margin-top: 16rpx; }
.filter-field {
  padding: 14rpx 20rpx;
  background: #F7F5F2;
  border-radius: 10rpx;
  font-size: 24rpx;
  color: #2D2A26;
}
.range-summary {
  margin-top: 16rpx;
  font-size: 24rpx;
  color: #0E7490;
}
.range-list { margin: 0 24rpx 20rpx; }
.range-item {
  min-height: auto;
  padding: 20rpx 28rpx;
}
.range-item-top {
  display: flex;
  justify-content: space-between;
  align-items: center;
  gap: 12rpx;
}
.range-date { font-size: 26rpx; font-weight: 600; color: #2D2A26; }
.range-class { display: block; margin-top: 6rpx; font-size: 24rpx; color: #0E7490; }

/* ─── 弹窗 ─── */
.overlay {
  position: fixed;
  inset: 0;
  background: rgba(0,0,0,.4);
  display: flex;
  align-items: flex-end;
  justify-content: center;
  z-index: 999;
}
.detail-panel {
  width: 100%;
  max-height: 80vh;
  background: #FFF;
  border-radius: 24rpx 24rpx 0 0;
  overflow: hidden;
  display: flex;
  flex-direction: column;
}
.detail-header {
  display: flex;
  justify-content: space-between;
  align-items: center;
  padding: 32rpx 32rpx 20rpx;
  border-bottom: 1rpx solid #F0F0F0;
}
.detail-title {
  font-size: 32rpx;
  font-weight: 700;
  color: #2D2A26;
}
.detail-close {
  font-size: 36rpx;
  color: #C4B8AE;
  padding: 8rpx;
}
.detail-loading, .empty-state {
  padding: 80rpx 0;
  text-align: center;
  color: #8C7E74;
  font-size: 26rpx;
}
.detail-list {
  padding: 0 32rpx 48rpx;
}
.detail-item {
  padding: 24rpx 0;
  border-bottom: 1rpx solid #F5F0ED;
}
.detail-item:last-child {
  border-bottom: none;
}
.detail-item-top {
  display: flex;
  justify-content: space-between;
  align-items: center;
  margin-bottom: 6rpx;
}
.detail-date {
  font-size: 26rpx;
  font-weight: 600;
  color: #2D2A26;
}
.detail-time {
  font-size: 24rpx;
  color: #8C7E74;
}
.detail-class {
  font-size: 24rpx;
  color: #0E7490;
}

.detail-status {
  font-size: 22rpx;
  padding: 2rpx 12rpx;
  border-radius: 10rpx;
  font-weight: 500;
}
.s-pending { background: #FEF3C7; color: #92400E; }
.s-done { background: #D1FAE5; color: #065F46; }
.s-cancel { background: #F3F4F6; color: #6B7280; }
.s-adjust { background: #E0F2FE; color: #0369A1; }
</style>
