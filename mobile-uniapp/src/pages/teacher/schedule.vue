<template>
  <view class="page-wrap">
    <text class="page-title">我的课表</text>
    <text class="page-sub">按日期分组查看授课安排</text>

    <!-- 周/月视图切换 -->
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

    <view v-if="loading && groups.length === 0" class="empty-state"><text>加载中...</text></view>
    <view v-else-if="groups.length === 0 && !hasMore" class="empty-state">
      <text>{{ emptyText }}</text>
      <text class="empty-tip">排课后会自动显示在这里</text>
    </view>

    <view v-else>
      <view
        v-for="g in groups"
        :key="g.date"
        class="day-group"
        :class="{ 'day-group-today': g.date === todayStr }"
      >
        <view class="day-header">
          <text class="day-date">{{ g.date }}</text>
          <text class="day-weekday">{{ weekday(g.date) }}</text>
          <text v-if="g.date === todayStr" class="day-today-badge">今天</text>
        </view>

        <view class="cell-group">
          <view
            v-for="lesson in g.lessons"
            :key="lesson.id"
            class="cell schedule-card"
            :class="{ 'schedule-pending': lesson.status === 1 }"
            @click="onLessonClick(lesson)"
          >
            <view class="cell-body">
              <view class="schedule-top">
                <text class="schedule-course">{{ lesson.courseName || '课程' }}</text>
                <text class="tag" :class="tagClass(lesson.status)">{{ statusText(lesson.status) }}</text>
              </view>
              <view class="schedule-info">
                <text class="schedule-row"><view class="ic ic-sm ic-clock"></view> {{ hhmm(lesson.startTime) }} - {{ hhmm(lesson.endTime) }}</text>
              </view>
              <view class="schedule-info">
                <text class="schedule-row"><view class="ic ic-sm ic-book"></view> {{ lesson.className || '—' }}</text>
                <text class="schedule-row"><view class="ic ic-sm ic-building"></view> {{ lesson.classroomName || '—' }}</text>
              </view>
            </view>
            <view v-if="lesson.status === 1" class="cell-footer">
              <button v-if="isStarted(lesson)" class="complete-btn" @click.stop="completeLesson(lesson)">确认结课</button>
              <view v-else class="cell-arrow"></view>
            </view>
          </view>
        </view>
      </view>
    </view>

    <view v-if="hasMore" class="list-end" @click="loadMoreLessons">
      <text>{{ loading ? '加载中...' : '上拉加载更多' }}</text>
    </view>
    <view v-else-if="lessons.length > 0" class="list-end">
      <text>没有更多了</text>
    </view>
  </view>
</template>

<script setup>
import { ref, computed, onMounted } from 'vue'
import { onReachBottom } from '@dcloudio/uni-app'
import { api } from '@/utils/request'
import { getErrorMessage } from '@/utils/error'
import { useInfiniteList } from '@/utils/pagination'
import { groupLessonsByDate, isToday, todayPlusDays } from '@/utils/schedule-summary'
import { hhmm } from '@/utils/date'

const PAGE_SIZE = 20
const todayStr = todayPlusDays(0)
const completingId = ref(null)

// 周/月视图：周视图沿用原有按日期分组列表，月视图展示整月课次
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

function applyPeriod() {
  const d = anchor.value
  if (viewMode.value === 'week') {
    const start = startOfWeek(d)
    dateFrom.value = fmtDate(start)
    dateTo.value = fmtDate(addDays(start, 6))
  } else {
    dateFrom.value = `${d.getFullYear()}-${pad2(d.getMonth() + 1)}-01`
    dateTo.value = fmtDate(new Date(d.getFullYear(), d.getMonth() + 1, 0))
  }
}
applyPeriod()

const periodLabel = computed(() => {
  if (viewMode.value === 'week') {
    return `${dateFrom.value.slice(5)} ~ ${dateTo.value.slice(5)}`
  }
  return `${anchor.value.getFullYear()}年${anchor.value.getMonth() + 1}月`
})
const emptyText = computed(() => viewMode.value === 'week' ? '本周暂无课次安排' : '本月暂无课次安排')

const {
  list: lessons,
  hasMore,
  loading,
  reset: resetLessons,
  loadMore: loadMoreLessonsPage,
} = useInfiniteList(async ({ pageNum, pageSize }) => {
  const res = await api({ url: `/api/teacher/lessons?pageNum=${pageNum}&pageSize=${pageSize}&dateFrom=${dateFrom.value}&dateTo=${dateTo.value}` })
  // 后端已按当前教师过滤，无需客户端再按 teacherId 过滤（类型不一致时会误清空列表）
  return res.data || { records: [], total: 0 }
}, { pageSize: PAGE_SIZE })

function setMode(mode) {
  if (viewMode.value === mode) return
  viewMode.value = mode
  applyPeriod()
  fetchSchedule()
}

function shiftPeriod(delta) {
  if (viewMode.value === 'week') {
    anchor.value = addDays(anchor.value, delta * 7)
  } else {
    anchor.value = new Date(anchor.value.getFullYear(), anchor.value.getMonth() + delta, 1)
  }
  applyPeriod()
  fetchSchedule()
}

function goToday() {
  anchor.value = new Date()
  applyPeriod()
  fetchSchedule()
}

const groups = computed(() => {
  // 最新日期在前
  return groupLessonsByDate(lessons.value).slice().reverse()
})

function weekday(d) {
  if (!d) return ''
  const [y, m, day] = String(d).substring(0, 10).split('-').map(Number)
  const names = ['周日', '周一', '周二', '周三', '周四', '周五', '周六']
  return names[new Date(y, m - 1, day).getDay()]
}
function statusText(s) { return { 1: '待上课', 2: '已完成', 3: '已取消', 4: '已调课' }[s] || '未知' }
function tagClass(s) { return { 1: 'tag-primary', 2: 'tag-success', 3: 'tag-muted', 4: 'tag-warning' }[s] || 'tag-muted' }

async function fetchSchedule() {
  try {
    await resetLessons()
  } catch (e) {
    if (!e || !e._handled) uni.showToast({ title: getErrorMessage(e, '加载失败'), icon: 'none' })
  }
}

async function loadMoreLessons() {
  if (!hasMore.value || loading.value) return
  try {
    await loadMoreLessonsPage()
  } catch (e) {
    if (!e || !e._handled) uni.showToast({ title: getErrorMessage(e, '加载失败'), icon: 'none' })
  }
}

// 仅"待上课"课次可跳转考勤；带上 lessonDate，点名页才能定位到非今天的课次
function onLessonClick(lesson) {
  if (lesson.status !== 1) return
  const date = lesson.lessonDate ? `&lessonDate=${lesson.lessonDate}` : ''
  uni.navigateTo({ url: `/pages/teacher/attendance?lessonId=${lesson.id}${date}` })
}

// 课次开始后才允许教师确认结课
function isStarted(lesson) {
  if (!lesson.lessonDate) return false
  const time = lesson.startTime || '00:00:00'
  return new Date(`${lesson.lessonDate}T${time}`) <= new Date()
}

async function completeLesson(lesson) {
  if (completingId.value) return
  completingId.value = lesson.id
  let res = false
  try {
    res = await new Promise((resolve) => {
      uni.showModal({
        title: '确认结课',
        content: '结课后该课次将计入已完成课时与薪资核算，确定吗？',
        success: (r) => resolve(r.confirm),
        fail: () => resolve(false)
      })
    })
    if (!res) return
    await api({ url: `/api/teacher/lessons/${lesson.id}/complete`, method: 'POST' })
    uni.showToast({ title: '已确认结课', icon: 'success' })
    fetchSchedule()
  } catch (e) {
    if (!e || !e._handled) uni.showToast({ title: getErrorMessage(e, '结课失败'), icon: 'none' })
  } finally {
    completingId.value = null
  }
}

onMounted(fetchSchedule)
onReachBottom(loadMoreLessons)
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
.nav-btn {
  font-size: 36rpx;
  color: #0E7490;
  padding: 0 20rpx;
  line-height: 1;
}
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

.schedule-card {
  min-height: auto;
  padding: 24rpx 32rpx;
}
.schedule-pending {
  cursor: pointer;
}
.schedule-pending:active {
  background: #F0F8FA;
}
.schedule-top {
  display: flex;
  justify-content: space-between;
  align-items: center;
  margin-bottom: 12rpx;
}
.schedule-course {
  font-size: 30rpx;
  font-weight: 600;
  color: #2D2A26;
}
.schedule-info {
  display: flex;
  flex-wrap: wrap;
  gap: 8rpx 32rpx;
  margin-top: 6rpx;
}
.schedule-row {
  font-size: 24rpx;
  color: #8C7E74;
}
.complete-btn {
  margin: 0;
  padding: 0 24rpx;
  height: 56rpx;
  line-height: 56rpx;
  font-size: 22rpx;
  color: #0E7490;
  background: #E6F7FA;
  border-radius: 28rpx;
  border: none;
}
.complete-btn::after { border: none; }

.day-group-today {
  background: linear-gradient(180deg, rgba(14,116,144,0.06), rgba(14,116,144,0));
  border-radius: 24rpx;
  margin: 0 12rpx;
  padding-top: 8rpx;
}
.list-end {
  text-align: center;
  padding: 24rpx 0 40rpx;
  font-size: 22rpx;
  color: #B8ADA4;
}
.day-header {
  display: flex;
  align-items: baseline;
  gap: 12rpx;
  padding: 16rpx 28rpx 12rpx;
}
.day-date {
  font-size: 28rpx;
  font-weight: 600;
  color: #0E7490;
}
.day-weekday {
  font-size: 24rpx;
  color: #8C7E74;
}
.day-today-badge {
  font-size: 20rpx;
  color: #D97706;
  background: #FFF7E6;
  padding: 2rpx 12rpx;
  border-radius: 12rpx;
}

.tag-primary { background: #FFF7E6; color: #D97706; }
.tag-success { background: #ECFDF5; color: #10B981; }
.tag-warning { background: #FEF3C7; color: #B45309; }
.tag-muted { background: #F0F0F0; color: #888; }
.tag { display: inline-block; font-size: 22rpx; font-weight: 500; padding: 4rpx 16rpx; border-radius: 16rpx; flex-shrink: 0; }

.empty-state {
  text-align: center;
  padding: 80rpx 0;
}
.empty-tip {
  display: block;
  font-size: 24rpx;
  color: #8C7E74;
  margin-top: 12rpx;
}
</style>
