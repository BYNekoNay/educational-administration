<template>
  <view class="page-wrap">
    <!-- Warm gradient header -->
    <view class="header-gradient">
      <view class="page-title-area">
        <text class="page-title">我的课表</text>
        <text class="page-subtitle">{{ isParent ? '查看孩子的课程安排' : '查看我的授课安排' }}</text>
      </view>
    </view>

    <!-- Student switcher (parent only) -->
    <StudentSwitcher v-if="isParent" :key="switcherKey" @change="onStudentChange" />

    <!-- 查看完整课表 -->
    <view class="quick-actions">
      <view class="action-card" @click="goSchedule">
        <view class="ic ic-sm ic-calendar"></view>
        <text class="action-label">查看完整课表</text>
        <text class="action-desc">{{ isParent ? '近期课程安排与调课信息' : '我的授课排班详情' }}</text>
      </view>
    </view>

    <view v-if="loading" class="empty-state"><text>加载中...</text></view>

    <template v-else>
      <!-- 视图切换：列表 / 周网格（七列横向滚动，适配 375px 窄屏） -->
      <view class="view-toggle">
        <text class="view-tab" :class="{ active: viewMode === 'list' }" @click="viewMode = 'list'">列表</text>
        <text class="view-tab" :class="{ active: viewMode === 'grid' }" @click="viewMode = 'grid'">周网格</text>
      </view>

      <scroll-view v-if="viewMode === 'grid'" scroll-x class="week-scroll">
        <view class="week-grid">
          <view v-for="d in weekDays" :key="d.date" class="week-col">
            <text class="week-col-title">{{ d.label }}</text>
            <text class="week-col-date">{{ d.date.slice(5) }}</text>
            <view v-for="l in d.lessons" :key="l.id" class="week-card" @click="goSchedule">
              <text class="week-card-time">{{ (l.startTime || '').slice(0, 5) }}</text>
              <text class="week-card-name">{{ l.courseName || '课程' }}</text>
              <text class="week-card-sub">{{ l.className || '' }}{{ teacherText(l) }}</text>
            </view>
            <text v-if="!d.lessons.length" class="week-empty">无课</text>
          </view>
        </view>
      </scroll-view>

      <template v-if="viewMode === 'list'">
      <!-- 今日概览 -->
      <view class="section-header">今日概览</view>
      <view class="cell-group">
        <view v-if="todayLessons.length === 0" class="cell">
          <view class="cell-body" style="text-align: center; padding: 40rpx 0;">
            <text class="cell-title" style="color: var(--text-secondary, #8C7E74)">今天没有课程安排</text>
          </view>
        </view>
        <view
          v-for="lesson in todayLessons"
          :key="lesson.id"
          class="cell lesson-cell"
          :class="{ 'lesson-cell-leave': lesson.leaveStatus === 2 }"
          @click="goSchedule"
        >
          <view class="cell-body">
            <view class="lesson-top">
              <text class="lesson-course">{{ lesson.courseName || '课程' }}</text>
              <text class="tag" :class="tagClass(lesson)">{{ statusText(lesson) }}</text>
            </view>
            <text class="lesson-meta">{{ hhmm(lesson.startTime) }} - {{ hhmm(lesson.endTime) }}</text>
            <text class="lesson-sub">{{ lesson.className || '班级' }} · {{ lesson.classroomName || '教室' }}{{ teacherText(lesson) }}</text>
          </view>
        </view>
      </view>

      <!-- 未来7天 -->
      <view v-if="upcomingGroups.length > 0" class="section-header">未来 7 天</view>
      <view v-for="g in upcomingGroups" :key="g.date" class="day-group">
        <view class="day-header">
          <text class="day-date">{{ g.date }}</text>
          <text class="day-weekday">{{ weekday(g.date) }}</text>
        </view>
        <view class="cell-group">
          <view
            v-for="lesson in g.lessons"
            :key="lesson.id"
            class="cell lesson-cell"
            :class="{ 'lesson-cell-leave': lesson.leaveStatus === 2 }"
            @click="goSchedule"
          >
            <view class="cell-body">
              <view class="lesson-top">
                <text class="lesson-course">{{ lesson.courseName || '课程' }}</text>
                <text class="tag" :class="tagClass(lesson)">{{ statusText(lesson) }}</text>
              </view>
              <text class="lesson-meta">{{ hhmm(lesson.startTime) }} - {{ hhmm(lesson.endTime) }}</text>
              <text class="lesson-sub">{{ lesson.className || '班级' }} · {{ lesson.classroomName || '教室' }}{{ teacherText(lesson) }}</text>
            </view>
          </view>
        </view>
      </view>
      </template>
    </template>
  </view>
</template>

<script setup>
import { ref, computed, onMounted } from 'vue'
import { onShow } from '@dcloudio/uni-app'
import StudentSwitcher from '@/components/StudentSwitcher.vue'
import { api, getCurrentStudentId } from '@/utils/request'
import { getErrorMessage } from '@/utils/error'
import { fetchAllPages } from '@/utils/pagination'
import { filterUpcoming, groupLessonsByDate, isToday, todayPlusDays } from '@/utils/schedule-summary'
import { hhmm } from '@/utils/date'

const isParent = ref(true)
const loading = ref(false)
const studentId = ref(getCurrentStudentId())
const switcherKey = ref(0)

/** V53：从缓存同步当前角色，onShow 必须先执行，避免教师首次进 Tab 误走家长分支直接 return */
function syncRole() {
  try {
    const stored = uni.getStorageSync('userInfo')
    const info = typeof stored === 'string' ? JSON.parse(stored) : stored
    isParent.value = (info?.roleCode || '') !== 'TEACHER'
  } catch (e) {
    isParent.value = true
  }
  if (isParent.value) {
    studentId.value = getCurrentStudentId()
  }
}
// 窗口内全部课次（今日 ~ 今日+7）
const lessons = ref([])
// 视图模式：list（今日+未来7天列表）/ grid（周一至周日网格）
const viewMode = ref('list')

function onStudentChange(id) {
  studentId.value = id
  lessons.value = []
  loadSchedule()
}

const todayLessons = computed(() => lessons.value.filter(l => isToday(l.lessonDate)))
const upcomingGroups = computed(() => groupLessonsByDate(lessons.value).filter(g => g.date !== todayPlusDays(0)))

/** 周网格：复用 schedule-summary 的分组结果，只补 7 天空列，不改变其函数签名 */
const weekDays = computed(() => {
  const map = {}
  groupLessonsByDate(lessons.value).forEach(g => { map[g.date] = g.lessons })
  return Array.from({ length: 7 }, (_, i) => {
    const date = todayPlusDays(i)
    return { date, label: isToday(date) ? '今天' : weekday(date), lessons: map[date] || [] }
  })
})

function weekday(d) {
  if (!d) return ''
  const [y, m, day] = String(d).substring(0, 10).split('-').map(Number)
  const names = ['周日', '周一', '周二', '周三', '周四', '周五', '周六']
  return names[new Date(y, m - 1, day).getDay()]
}
function isPast(d) {
  if (!d) return false
  const [y, m, day] = String(d).substring(0, 10).split('-').map(Number)
  const date = new Date(y, m - 1, day)
  const today = new Date()
  today.setHours(0, 0, 0, 0)
  return date < today
}
function statusText(lesson) {
  if (lesson.leaveStatus === 2) return '已请假'
  if (lesson.leaveStatus === 1) return '请假中'
  if (lesson.status === 3) return '已取消'
  if (lesson.status === 4) return '已调课'
  if (lesson.status === 2) return '已完成'
  if (isPast(lesson.lessonDate)) return '已完成'
  if (isToday(lesson.lessonDate)) return '今日'
  return '待上课'
}
function teacherText(lesson) {
  return isParent.value && lesson.teacherName ? ` · 教师：${lesson.teacherName}` : ''
}
function tagClass(lesson) {
  if (lesson.leaveStatus === 2) return 'tag-leave'
  if (lesson.leaveStatus === 1) return 'tag-warning'
  if (lesson.status === 3) return 'tag-muted'
  if (lesson.status === 4) return 'tag-warning'
  if (lesson.status === 2) return 'tag-success'
  if (isPast(lesson.lessonDate)) return 'tag-success'
  if (isToday(lesson.lessonDate)) return 'tag-primary'
  return 'tag-info'
}

async function loadSchedule() {
  loading.value = true
  try {
    const from = todayPlusDays(0)
    const to = todayPlusDays(7)
    let list = []
    if (isParent.value) {
      const sid = studentId.value
      if (!sid) {
        lessons.value = []
        return
      }
      const res = await api({ url: `/api/parent/students/${sid}/schedule` })
      if (sid !== studentId.value) return
      list = res.data || []
    } else {
      // 7 天窗口内需要完整课次，逐页拉全避免 pageSize 上限截断
      list = await fetchAllPages(async ({ pageNum, pageSize }) => {
        const res = await api({
          url: `/api/teacher/lessons?pageNum=${pageNum}&pageSize=${pageSize}&dateFrom=${from}&dateTo=${to}`,
        })
        return res.data || { records: [], total: 0 }
      })
    }
    // 仅保留今日 ~ 未来 7 天窗口内的课次
    lessons.value = filterUpcoming(list, from, to)
  } catch (e) {
    // 业务/HTTP 错误 api() 已弹 toast（_handled），此处仅兜底未处理异常
    if (!e || !e._handled) uni.showToast({ title: getErrorMessage(e, '加载失败'), icon: 'none' })
  } finally {
    loading.value = false
  }
}

function goSchedule() {
  const url = isParent.value ? '/pages/parent/schedule' : '/pages/teacher/schedule'
  uni.navigateTo({ url })
}

onMounted(() => {
  syncRole()
})
// tabBar 页切走再切回不会重建，用 onShow 保证每次显示都刷新，并同步切换后的学员
onShow(() => {
  syncRole()
  // Tab 页缓存期间学员切换器不会重建：每次显示递增 key 强制重新读取最新学员列表与当前学员
  if (isParent.value) switcherKey.value++
  loadSchedule()
})
</script>

<style scoped>
@import '@/styles/content.css';

.header-gradient {
  background: linear-gradient(135deg, #0E7490, #06B6D4);
  border-radius: 0 0 48rpx 48rpx;
  padding: 0 0 32rpx;
  min-height: 200rpx;
}
.page-title-area {
  padding: 48rpx 32rpx 24rpx;
}
.page-title {
  display: block;
  font-size: 38rpx;
  font-weight: 700;
  color: #FFFFFF;
}
.page-subtitle {
  display: block;
  font-size: 24rpx;
  color: rgba(255, 255, 255, 0.78);
  margin-top: 8rpx;
}
.quick-actions {
  padding: 24rpx 24rpx 0;
}
.action-card {
  background: var(--bg-card, #FFFFFF);
  border-radius: 28rpx;
  padding: 40rpx 32rpx;
  text-align: center;
  box-shadow: var(--shadow-card, 0 4rpx 20rpx rgba(45,42,38,0.06));
  border: 1rpx solid var(--border, #E8E0DA);
}
.action-emoji {
  display: block;
  font-size: 64rpx;
  margin-bottom: 16rpx;
}
.action-label {
  display: block;
  font-size: 32rpx;
  font-weight: 600;
  color: var(--text-primary, #2D2A26);
  margin-bottom: 8rpx;
}
.action-desc {
  display: block;
  font-size: 24rpx;
  color: var(--text-secondary, #8C7E74);
}

.lesson-cell { min-height: auto; padding: 24rpx 32rpx; }
.lesson-cell-leave { opacity: 0.6; }
.lesson-top {
  display: flex;
  justify-content: space-between;
  align-items: center;
  margin-bottom: 8rpx;
}
.lesson-course {
  font-size: 30rpx;
  font-weight: 600;
  color: #2D2A26;
}
.lesson-meta {
  display: block;
  font-size: 26rpx;
  color: #4D4139;
  margin-bottom: 4rpx;
}
.lesson-sub {
  display: block;
  font-size: 24rpx;
  color: #8C7E74;
}

.day-group { margin-top: 8rpx; }
.day-header {
  display: flex;
  align-items: baseline;
  gap: 12rpx;
  padding: 8rpx 32rpx 12rpx;
}
.day-date {
  font-size: 26rpx;
  font-weight: 600;
  color: #0E7490;
}
.day-weekday {
  font-size: 22rpx;
  color: #8C7E74;
}

/* tag 样式沿用 content.css；此处补充 tag-leave/tag-info 兜底 */
.tag-leave { background: #F0FDF4; color: #059669; }
.tag-info { background: #ECFEFF; color: #0E7490; }
.tag-primary { background: #FFF7E6; color: #D97706; }
.tag-success { background: #ECFDF5; color: #10B981; }
.tag-warning { background: #FEF3C7; color: #B45309; }
.tag-muted { background: #F0F0F0; color: #888; }
.tag { display: inline-block; font-size: 22rpx; font-weight: 500; padding: 4rpx 16rpx; border-radius: 16rpx; }

.empty-state {
  text-align: center;
  padding: 80rpx 0;
}
/* 视图切换与周网格 */
.view-toggle { display: flex; gap: 12rpx; margin: 16rpx 24rpx 0; }
.view-tab {
  padding: 10rpx 28rpx;
  font-size: 26rpx;
  color: #8C7E74;
  background: #F3F4F6;
  border-radius: 999rpx;
}
.view-tab.active { color: #FFFFFF; background: #0E7490; }
.week-scroll { width: 100%; margin-top: 16rpx; }
.week-grid { display: flex; padding: 0 16rpx 24rpx; }
.week-col { width: 200rpx; flex-shrink: 0; margin-right: 12rpx; }
.week-col-title { display: block; font-size: 26rpx; font-weight: 600; color: #2C2A28; text-align: center; }
.week-col-date { display: block; font-size: 22rpx; color: #8C7E74; text-align: center; margin-bottom: 8rpx; }
.week-card {
  background: #FFFFFF;
  border-left: 6rpx solid #0E7490;
  border-radius: 12rpx;
  padding: 10rpx 12rpx;
  margin-bottom: 10rpx;
}
.week-card-time { display: block; font-size: 22rpx; color: #0E7490; }
.week-card-name { display: block; font-size: 24rpx; color: #2C2A28; }
.week-card-sub { display: block; font-size: 20rpx; color: #8C7E74; }
.week-empty { display: block; font-size: 22rpx; color: #C0C4CC; text-align: center; padding: 16rpx 0; }
</style>
