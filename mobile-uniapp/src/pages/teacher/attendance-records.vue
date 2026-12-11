<template>
  <view class="page-wrap">
    <text class="page-title">考勤记录</text>
    <text class="page-sub">查看历史课次考勤详情</text>

    <!-- 周/月切换筛选（dateFrom/dateTo） -->
    <view class="view-bar">
      <view class="view-tabs">
        <text :class="['view-tab', { active: viewMode === 'week' }]" @click="setMode('week')">周视图</text>
        <text :class="['view-tab', { active: viewMode === 'month' }]" @click="setMode('month')">月视图</text>
      </view>
      <view class="period-nav">
        <text class="nav-btn" @click="shiftPeriod(-1)">‹</text>
        <text class="period-label">{{ periodLabel }}</text>
        <text class="nav-btn" @click="shiftPeriod(1)">›</text>
        <text class="today-btn" @click="goToday">今天</text>
      </view>
    </view>

    <!-- 日期组列表 -->
    <view v-if="records.length > 0" class="cell-group">
      <view
        class="cell record-cell"
        v-for="item in records"
        :key="item.id"
        @click="viewDetail(item)"
      >
        <view class="cell-body">
          <text class="cell-title">{{ item.lessonDate }} {{ item.startTime?.slice(0,5) }}-{{ item.endTime?.slice(0,5) }}</text>
          <text class="cell-desc">{{ item.courseName || '' }}{{ item.courseName && item.className ? ' · ' : '' }}{{ item.className || '' }}</text>
        </view>
        <view class="cell-footer">
          <text class="record-summary">{{ attendanceSummary(item) }}</text>
          <view class="cell-arrow"></view>
        </view>
      </view>
    </view>
    <view v-if="records.length === 0 && !hasMore && !loading" class="empty-state"><text>暂无考勤记录</text></view>
    <view v-if="records.length === 0 && loading" class="empty-state"><text>加载中...</text></view>

    <view v-if="hasMore" class="list-end" @click="loadMoreRecords">
      <text>{{ loading ? '加载中...' : '上拉加载更多' }}</text>
    </view>
    <view v-else-if="records.length > 0" class="list-end">
      <text>没有更多了</text>
    </view>

    <!-- 详情弹窗 -->
    <view v-if="detailVisible" class="overlay" @click="detailVisible = false">
      <view class="detail-panel" @click.stop>
        <view class="detail-header">
          <text class="detail-title">{{ detailLesson?.lessonDate }} {{ detailLesson?.startTime?.slice(0,5) }}-{{ detailLesson?.endTime?.slice(0,5) }}</text>
          <view class="ic ic-sm ic-close detail-close" @click="detailVisible = false"></view>
        </view>
        <text class="detail-class">{{ detailLesson?.courseName || '' }}{{ detailLesson?.courseName && detailLesson?.className ? ' · ' : '' }}{{ detailLesson?.className || '' }}</text>
        <scroll-view v-if="detailStudents.length > 0" scroll-y class="detail-list" :style="{ maxHeight: '50vh' }">
          <view class="detail-item" v-for="s in detailStudents" :key="s.studentId">
            <text class="detail-student">{{ s.studentName || '学员' + s.studentId }}</text>
            <text class="detail-status" :class="statusStyle(s.status)">{{ statusText(s.status) }}</text>
          </view>
        </scroll-view>
      </view>
    </view>
  </view>
</template>

<script setup>
import { ref, computed, onMounted } from 'vue'
import { onReachBottom } from '@dcloudio/uni-app'
import { api } from '@/utils/request'
import { todayLocalDate } from '@/utils/date'
import { useInfiniteList } from '@/utils/pagination'

const PAGE_SIZE = 20
const detailVisible = ref(false)
const detailLesson = ref(null)
const detailStudents = ref([])
const today = todayLocalDate()

const viewMode = ref('week')
const anchor = ref(new Date())
const dateFrom = ref('')
const dateTo = ref('')

function pad2(n) { return String(n).padStart(2, '0') }
function fmtDate(d) { return `${d.getFullYear()}-${pad2(d.getMonth() + 1)}-${pad2(d.getDate())}` }
function startOfWeek(d) {
  const x = new Date(d)
  const day = x.getDay() || 7
  x.setDate(x.getDate() - (day - 1))
  return x
}
function addDays(d, n) {
  const x = new Date(d)
  x.setDate(x.getDate() + n)
  return x
}

// 考勤只看历史与今日，区间末端统一截到 today
function applyPeriod() {
  const d = anchor.value
  if (viewMode.value === 'week') {
    const start = startOfWeek(d)
    dateFrom.value = fmtDate(start)
    dateTo.value = fmtDate(addDays(start, 6)) > today ? today : fmtDate(addDays(start, 6))
  } else {
    dateFrom.value = `${d.getFullYear()}-${pad2(d.getMonth() + 1)}-01`
    const last = fmtDate(new Date(d.getFullYear(), d.getMonth() + 1, 0))
    dateTo.value = last > today ? today : last
  }
}
applyPeriod()

const periodLabel = computed(() => {
  if (viewMode.value === 'week') return `${dateFrom.value.slice(5)} ~ ${dateTo.value.slice(5)}`
  return `${anchor.value.getFullYear()}年${anchor.value.getMonth() + 1}月`
})

const {
  list: rawRecords,
  hasMore,
  loading,
  reset: resetRecords,
  loadMore: loadMoreRecordsPage,
} = useInfiniteList(async ({ pageNum, pageSize }) => {
  // 周/月区间 + dateTo 截断，避免未来课次挤占分页
  const res = await api({ url: `/api/teacher/lessons?pageNum=${pageNum}&pageSize=${pageSize}&dateFrom=${dateFrom.value}&dateTo=${dateTo.value}` })
  return res.data || { records: [], total: 0 }
}, { pageSize: PAGE_SIZE })

function reloadRecords() {
  resetRecords().catch(e => {
    if (!e || !e._handled) uni.showToast({ title: '加载记录失败', icon: 'none' })
  })
}

function setMode(mode) {
  if (viewMode.value === mode) return
  viewMode.value = mode
  applyPeriod()
  reloadRecords()
}

function shiftPeriod(delta) {
  const candidate = viewMode.value === 'week'
    ? addDays(anchor.value, delta * 7)
    : new Date(anchor.value.getFullYear(), anchor.value.getMonth() + delta, 1)
  // 不允许翻到未来区间
  if (delta > 0 && fmtDate(candidate) > today) {
    uni.showToast({ title: '已到当前时间', icon: 'none' })
    return
  }
  anchor.value = candidate
  applyPeriod()
  reloadRecords()
}

function goToday() {
  anchor.value = new Date()
  applyPeriod()
  reloadRecords()
}

const records = computed(() => rawRecords.value
  .filter(l => l.lessonDate <= today)
  .filter(l => !(l.lessonDate === today && Number(l.status) === 1)))

function statusText(s) { return { 1: '到课', 2: '迟到', 3: '请假', 4: '缺勤', 5: '已作废' }[s] || '未考勤' }
function statusStyle(s) { return { 1: 's-present', 2: 's-late', 3: 's-leave', 4: 's-absent' }[s] || '' }
function attendanceSummary(item) {
  const c = item.completed || item.lessonDate
  return c ? '已完成' : '已过期'
}

async function viewDetail(item) {
  detailLesson.value = item
  detailStudents.value = []
  detailVisible.value = true
  try {
    const aR = await api({ url: `/api/teacher/lessons/${item.id}/attendances` })
    detailStudents.value = aR.data || []
  } catch (e) {
    if (!e || !e._handled) uni.showToast({ title: '加载考勤详情失败', icon: 'none' })
  }
}

async function loadMoreRecords() {
  if (!hasMore.value || loading.value) return
  try {
    await loadMoreRecordsPage()
  } catch (e) {
    if (!e || !e._handled) uni.showToast({ title: '加载记录失败', icon: 'none' })
  }
}

onMounted(async () => {
  try {
    await resetRecords()
  } catch (e) {
    if (!e || !e._handled) uni.showToast({ title: '加载记录失败', icon: 'none' })
  }
})
onReachBottom(loadMoreRecords)
</script>

<style scoped>
@import '@/styles/content.css';

.view-bar {
  margin: 0 24rpx 20rpx;
  padding: 16rpx 20rpx;
  background: #FFF;
  border-radius: 20rpx;
  box-shadow: 0 4rpx 16rpx rgba(14, 116, 144, 0.06);
}
.view-tabs {
  display: flex;
  background: #F5F0ED;
  border-radius: 14rpx;
  padding: 4rpx;
}
.view-tab {
  flex: 1;
  text-align: center;
  padding: 12rpx 0;
  font-size: 26rpx;
  color: #8C7E74;
  border-radius: 12rpx;
}
.view-tab.active {
  background: #FFF;
  color: #0E7490;
  font-weight: 600;
  box-shadow: 0 2rpx 8rpx rgba(14, 116, 144, 0.12);
}
.period-nav {
  display: flex;
  align-items: center;
  justify-content: center;
  gap: 16rpx;
  margin-top: 14rpx;
}
.nav-btn { font-size: 36rpx; color: #0E7490; padding: 0 20rpx; line-height: 1; }
.period-label {
  font-size: 26rpx;
  font-weight: 600;
  color: #2D2A26;
  min-width: 220rpx;
  text-align: center;
}
.today-btn {
  font-size: 22rpx;
  color: #0E7490;
  background: #E6F7FA;
  padding: 6rpx 18rpx;
  border-radius: 999rpx;
}

.record-cell {
  min-height: auto;
  padding: 24rpx 32rpx;
  cursor: pointer;
}
.record-cell:active {
  background: #F0F8FA;
}
.record-summary {
  font-size: 24rpx;
  color: #8C7E74;
  margin-right: 12rpx;
}

.list-end {
  text-align: center;
  padding: 24rpx 0 40rpx;
  font-size: 22rpx;
  color: #B8ADA4;
}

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
  max-height: 75vh;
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
  padding: 32rpx 32rpx 4rpx;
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
.detail-class {
  font-size: 24rpx;
  color: #0E7490;
  padding: 0 32rpx 20rpx;
}
.detail-list {
  padding: 0 32rpx 48rpx;
}
.detail-item {
  display: flex;
  justify-content: space-between;
  align-items: center;
  padding: 20rpx 0;
  border-bottom: 1rpx solid #F5F0ED;
}
.detail-student {
  font-size: 28rpx;
  color: #2D2A26;
}
.detail-status {
  font-size: 24rpx;
  padding: 4rpx 16rpx;
  border-radius: 10rpx;
  font-weight: 500;
}
.s-present { background: #D1FAE5; color: #065F46; }
.s-late { background: #FEF3C7; color: #92400E; }
.s-leave { background: #F3F4F6; color: #6B7280; }
.s-absent { background: #FEE2E2; color: #991B1B; }
</style>
