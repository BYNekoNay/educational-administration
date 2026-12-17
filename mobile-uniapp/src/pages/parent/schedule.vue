<template>
  <view class="page-wrap">
    <StudentSwitcher ref="switcherRef" @change="onStudentChange" />
    <text class="page-title">学员课表</text>
    <text class="page-sub">近期课程安排（按课程分组）</text>

    <view class="schedule-actions">
      <button class="action-btn" @click="openShare">分享课表</button>
      <button class="action-btn action-btn-primary" @click="goEvaluations">课程评价</button>
    </view>

    <view v-if="loading" class="empty-state"><text>加载中...</text></view>
    <view v-else-if="groups.length === 0" class="empty-state">
      <text>暂无课次安排</text>
      <text class="empty-tip">完成报名并加入班级后会自动显示</text>
    </view>

    <!-- 按课程分组 -->
    <view v-for="g in groups" :key="g.courseId" class="course-group">
      <view class="group-header" @click="toggleGroup(g.courseId)">
        <view class="group-header-main">
          <text class="group-course-name">{{ g.courseName || '已退课程' }}</text>
          <text class="group-count">共{{ g.lessons.length }}次</text>
          <text class="group-next" v-if="g.nextLesson">
            {{ formatDay(g.nextLesson) }} {{ formatWeekdayShort(g.nextLesson) }}
          </text>
        </view>
        <view class="group-arrow" :class="{ 'group-arrow-down': !collapsedGroups.has(g.courseId) }"></view>
      </view>

      <!-- 折叠时显示摘要条 -->
      <view v-if="collapsedGroups.has(g.courseId) && g.nextLesson" class="collapsed-hint">
        <text class="collapsed-hint-date">{{ formatDay(g.nextLesson) }} {{ formatWeekday(g.nextLesson) }}</text>
        <text class="collapsed-hint-class">{{ g.className }}</text>
      </view>

      <!-- 展开时显示课次列表 -->
      <view v-if="!collapsedGroups.has(g.courseId)" class="lesson-list">
        <view v-for="lesson in g.lessons" :key="lesson.id" class="lesson-card" :class="{ 'lesson-card-leave': lesson.leaveStatus === 2 }">
          <view class="lesson-card-top">
            <view class="lesson-card-date">
              <text class="date-day">{{ formatDay(lesson.lessonDate) }}</text>
              <text class="date-weekday">{{ formatWeekday(lesson.lessonDate) }}</text>
            </view>
            <text class="lesson-tag" :class="tagClass(lesson)">{{ statusText(lesson) }}</text>
          </view>

          <view class="lesson-divider"></view>

          <view class="lesson-row">
            <view class="ic ic-sm ic-clock"></view>
            <text class="lesson-label">时间</text>
            <text class="lesson-value-strong">{{ hhmm(lesson.startTime) }} - {{ hhmm(lesson.endTime) }}</text>
          </view>
          <view class="lesson-row">
            <view class="ic ic-sm ic-book"></view>
            <text class="lesson-label">班级</text>
            <text class="lesson-value">{{ lesson.className || '—' }}</text>
          </view>
          <view class="lesson-row">
            <view class="ic ic-sm ic-teacher"></view>
            <text class="lesson-label">教师</text>
            <text class="lesson-value">{{ lesson.teacherName || '未指定' }}</text>
          </view>
          <view class="lesson-row">
            <view class="ic ic-sm ic-building"></view>
            <text class="lesson-label">教室</text>
            <text class="lesson-value">{{ lesson.classroomName || '—' }}</text>
          </view>
        </view>
      </view>
    </view>

    <!-- 课表分享 -->
    <view v-if="shareVisible" class="dialog-mask" @click="shareVisible = false">
      <view class="dialog" @click.stop>
        <text class="dialog-title">课表分享</text>
        <text class="dialog-sub">链接默认 72 小时有效，姓名/手机号已脱敏，可随时失效。</text>
        <view v-if="shares.length === 0" class="share-empty">暂无分享链接</view>
        <view v-for="s in shares" :key="s.id" class="share-row">
          <view class="share-info">
            <text class="share-status" :class="{ 'share-status-off': !isShareValid(s) }">{{ shareStatusText(s) }}</text>
            <text class="share-expire">到期 {{ formatShareTime(s.expireTime) }}</text>
          </view>
          <view class="share-actions" v-if="isShareValid(s)">
            <text class="share-action" @click="copyShare(s)">复制链接</text>
            <text class="share-action share-action-danger" @click="revokeShare(s)">失效</text>
          </view>
        </view>
        <view class="dialog-actions">
          <button class="btn-cancel" @click="shareVisible = false">关闭</button>
          <button class="btn-confirm" :loading="creatingShare" :disabled="creatingShare" @click="createShare">生成新链接</button>
        </view>
      </view>
    </view>
  </view>
</template>

<script setup>
import { ref, reactive, computed, onMounted } from 'vue'
import { onShow } from '@dcloudio/uni-app'
import { api, getCurrentStudentId } from '@/utils/request'
import { getErrorMessage } from '@/utils/error'
import { hhmm } from '@/utils/date'
import StudentSwitcher from '@/components/StudentSwitcher.vue'

const rawLessons = ref([])
const loading = ref(false)
const studentId = ref(getCurrentStudentId())
const collapsedGroups = reactive(new Set())

function toggleGroup(courseId) {
  if (collapsedGroups.has(courseId)) {
    collapsedGroups.delete(courseId)
  } else {
    collapsedGroups.add(courseId)
  }
}

function onStudentChange(id) {
  studentId.value = id
  collapsedGroups.clear()
  // 先清空旧学员课表：若新学员请求失败，不能把上一个学员的课表挂在新学员名下
  rawLessons.value = []
  fetchSchedule()
}

const groups = computed(() => {
  const map = new Map()
  for (const l of rawLessons.value) {
    const key = l.courseId || 0
    if (!map.has(key)) {
      map.set(key, { courseId: key, courseName: l.courseName, className: '', nextLesson: null, lessons: [] })
    }
    map.get(key).lessons.push(l)
  }
  for (const g of map.values()) {
    g.lessons.sort((a, b) => (a.lessonDate > b.lessonDate ? 1 : -1))
    // 摘一个班级名 + 未来第一节课日期作为摘要
    if (g.lessons.length > 0) {
      g.className = g.lessons[0].className || ''
      const future = g.lessons.find(l => !isPast(l.lessonDate))
      g.nextLesson = future ? future.lessonDate : g.lessons[g.lessons.length - 1].lessonDate
    }
  }
  return Array.from(map.values())
})

function formatDay(d) {
  if (!d) return ''
  const s = typeof d === 'string' ? d.substring(0, 10) : d
  return s
}
function formatWeekday(d) {
  if (!d) return ''
  const s = typeof d === 'string' ? d.substring(0, 10) : d
  const [y, m, day] = s.split('-').map(Number)
  const date = new Date(y, m - 1, day)
  const names = ['周日','周一','周二','周三','周四','周五','周六']
  return names[date.getDay()]
}
function formatWeekdayShort(d) {
  if (!d) return ''
  const s = typeof d === 'string' ? d.substring(0, 10) : d
  const [y, m, day] = s.split('-').map(Number)
  const date = new Date(y, m - 1, day)
  const names = ['周日','周一','周二','周三','周四','周五','周六']
  return names[date.getDay()]
}
function isToday(d) {
  if (!d) return false
  const s = typeof d === 'string' ? d.substring(0, 10) : d
  const today = new Date()
  const [y, m, day] = s.split('-').map(Number)
  return today.getFullYear() === y && today.getMonth() === m - 1 && today.getDate() === day
}
function isPast(d) {
  if (!d) return false
  const s = typeof d === 'string' ? d.substring(0, 10) : d
  const [y, m, day] = s.split('-').map(Number)
  const date = new Date(y, m - 1, day)
  const today = new Date()
  today.setHours(0, 0, 0, 0)
  return date < today
}

// INC-22：不能只看日期就判"已完成"——当天还没上完的课、以及已排课但老师还没点完成的课
// 都会显示成"已完成"，家长以为已经上过了。改为：只有课次状态=2（已完成）或日期已过才叫已完成。
function isFinished(lesson) {
  if (lesson.status === 2) return true
  return isPast(lesson.lessonDate)
}

function statusText(lesson) {
  if (lesson.leaveStatus === 2) return '已请假'
  if (lesson.leaveStatus === 1) return '请假中'
  if (lesson.status === 3) return '已取消'
  if (lesson.status === 4) return '已调课'
  if (isFinished(lesson)) return '已完成'
  if (isToday(lesson.lessonDate)) return '今日'
  return '待上课'
}
function tagClass(lesson) {
  if (lesson.leaveStatus === 2) return 'tag-leave'
  if (lesson.leaveStatus === 1) return 'tag-warning'
  if (lesson.status === 3) return 'tag-muted'
  if (lesson.status === 4) return 'tag-warning'
  if (isFinished(lesson)) return 'tag-success'
  if (isToday(lesson.lessonDate)) return 'tag-primary'
  return 'tag-info'
}

async function fetchSchedule() {
  if (!studentId.value) {
    uni.showToast({ title: '未找到学员', icon: 'none' })
    rawLessons.value = []
    return
  }
  const sid = studentId.value
  loading.value = true
  try {
    const res = await api({ url: `/api/parent/students/${sid}/schedule` })
    if (sid !== studentId.value) return
    rawLessons.value = res.data || []
  } catch (e) {
    // request.js 已对业务/HTTP 错误弹过提示（_handled），此处仅兜底未处理异常
    if (!e || !e._handled) uni.showToast({ title: getErrorMessage(e, '加载课表失败'), icon: 'none' })
  } finally {
    if (sid === studentId.value) loading.value = false
  }
}

onMounted(fetchSchedule)

// ---- 课表分享 ----
const shareVisible = ref(false)
const shares = ref([])
const creatingShare = ref(false)

function goEvaluations() {
  uni.navigateTo({ url: '/pages/parent/evaluations' })
}

async function openShare() {
  if (!studentId.value) {
    uni.showToast({ title: '未找到学员', icon: 'none' })
    return
  }
  shareVisible.value = true
  await loadShares()
}

async function loadShares() {
  if (!studentId.value) return
  try {
    const res = await api({ url: `/api/parent/schedule-shares?studentId=${studentId.value}` })
    shares.value = res.data || []
  } catch {
    shares.value = []
  }
}

async function createShare() {
  if (creatingShare.value) return
  if (!studentId.value) return
  creatingShare.value = true
  try {
    await api({
      url: '/api/parent/schedule-shares',
      method: 'POST',
      data: { studentId: studentId.value, expireHours: 72 }
    })
    uni.showToast({ title: '链接已生成', icon: 'success' })
    await loadShares()
  } catch (e) {
    if (!e || !e._handled) uni.showToast({ title: getErrorMessage(e, '生成失败'), icon: 'none' })
  } finally {
    creatingShare.value = false
  }
}

function isShareValid(s) {
  if (!s || s.status !== 1) return false
  return new Date(String(s.expireTime).replace('T', ' ').replace(/-/g, '/')).getTime() > Date.now()
}

function shareStatusText(s) {
  return isShareValid(s) ? '有效' : '已失效'
}

function formatShareTime(t) {
  return t ? String(t).replace('T', ' ').substring(0, 16) : '-'
}

function shareLink(s) {
  // H5 部署在 /mobile/ 下，使用 hash 路由
  // #ifdef H5
  const base = window.location.pathname.replace(/#.*$/, '')
  return `${window.location.origin}${base}#/pages/public/schedule-share?token=${s.token}`
  // #endif
  // #ifndef H5
  return s.token
  // #endif
}

function copyShare(s) {
  uni.setClipboardData({
    data: shareLink(s),
    success: () => uni.showToast({ title: '链接已复制', icon: 'success' })
  })
}

async function revokeShare(s) {
  try {
    await api({ url: `/api/parent/schedule-shares/${s.id}/revoke`, method: 'PUT' })
    uni.showToast({ title: '链接已失效', icon: 'none' })
    await loadShares()
  } catch (e) {
    if (!e || !e._handled) uni.showToast({ title: getErrorMessage(e, '操作失败'), icon: 'none' })
  }
}
const switcherRef = ref(null)
onShow(() => { switcherRef.value?.refresh?.() })
</script>

<style scoped>
@import '@/styles/content.css';

.course-group {
  margin: 0 24rpx 32rpx;
}

.group-header {
  display: flex;
  align-items: center;
  justify-content: space-between;
  padding: 24rpx 12rpx 16rpx;
  cursor: pointer;
}

.group-header-main {
  display: flex;
  align-items: baseline;
  gap: 12rpx;
  flex: 1;
  min-width: 0;
  flex-wrap: wrap;
}

.group-course-name {
  font-size: 32rpx;
  font-weight: 700;
  color: #2D2A26;
  flex-shrink: 0;
  max-width: 65%;
  overflow: hidden;
  text-overflow: ellipsis;
  white-space: nowrap;
}

.group-count {
  font-size: 22rpx;
  color: #0E7490;
  background: #ECFEFF;
  padding: 2rpx 12rpx;
  border-radius: 12rpx;
  flex-shrink: 0;
}

.group-next {
  font-size: 22rpx;
  color: #8C7E74;
  flex-shrink: 0;
}

.group-arrow {
  width: 16rpx;
  height: 16rpx;
  border-right: 2.5rpx solid #B5ADA5;
  border-bottom: 2.5rpx solid #B5ADA5;
  transform: rotate(-135deg);
  margin-left: 12rpx;
  transition: transform 0.25s;
  flex-shrink: 0;
}

.group-arrow-down {
  transform: rotate(45deg);
}

.collapsed-hint {
  display: flex;
  align-items: center;
  gap: 16rpx;
  padding: 12rpx 12rpx 24rpx;
}

.collapsed-hint-date {
  font-size: 24rpx;
  color: #0E7490;
  font-weight: 500;
}

.collapsed-hint-class {
  font-size: 24rpx;
  color: #8C7E74;
}

.lesson-list {
  overflow: hidden;
}

.lesson-card {
  background: #FFF;
  border-radius: 16rpx;
  padding: 24rpx 28rpx;
  margin-bottom: 16rpx;
  box-shadow: 0 2rpx 12rpx rgba(45, 42, 38, 0.04);
}

.lesson-card-leave {
  opacity: 0.55;
  border: 2rpx dashed #C4D7DB;
}

.lesson-card-top {
  display: flex;
  justify-content: space-between;
  align-items: center;
  margin-bottom: 4rpx;
}

.lesson-card-date {
  display: flex;
  align-items: baseline;
  gap: 12rpx;
}

.date-day {
  font-size: 32rpx;
  font-weight: 700;
  color: #2D2A26;
}

.date-weekday {
  font-size: 22rpx;
  color: #8C7E74;
}

.lesson-tag {
  display: inline-block;
  font-size: 22rpx;
  font-weight: 500;
  padding: 4rpx 16rpx;
  border-radius: 16rpx;
  line-height: 1.5;
  flex-shrink: 0;
}

.tag-info { background: #ECFEFF; color: #0E7490; }
.tag-primary { background: #FFF7E6; color: #D97706; }
.tag-success { background: #ECFDF5; color: #10B981; }
.tag-warning { background: #FEF3C7; color: #B45309; }
.tag-muted { background: #F0F0F0; color: #888; }
.tag-leave { background: #F0FDF4; color: #059669; border: 1rpx solid #A7F3D0; }

.lesson-divider {
  height: 1rpx;
  background: #F0ECE8;
  margin: 16rpx 0;
}

.lesson-row {
  display: flex;
  align-items: center;
  padding: 8rpx 0;
  gap: 12rpx;
}

.lesson-label {
  font-size: 24rpx;
  color: #8C7E74;
  width: 96rpx;
  flex-shrink: 0;
}

.lesson-value {
  font-size: 26rpx;
  color: #2D2A26;
  flex: 1;
  min-width: 0;
  overflow: hidden;
  text-overflow: ellipsis;
  white-space: nowrap;
}

.lesson-value-strong {
  font-size: 28rpx;
  color: #2D2A26;
  font-weight: 600;
  flex: 1;
}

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

.schedule-actions {
  display: flex;
  gap: 16rpx;
  padding: 0 24rpx 16rpx;
}
.action-btn {
  flex: 1;
  height: 68rpx;
  line-height: 68rpx;
  font-size: 26rpx;
  border-radius: 34rpx;
  background: #FFF;
  color: #0E7490;
  border: 1rpx solid #0E7490;
}
.action-btn-primary {
  background: #0E7490;
  color: #FFF;
}
.dialog-mask {
  position: fixed;
  left: 0; right: 0; top: 0; bottom: 0;
  background: rgba(0, 0, 0, 0.45);
  display: flex;
  align-items: center;
  justify-content: center;
  z-index: 999;
}
.dialog {
  width: 620rpx;
  background: #FFF;
  border-radius: 20rpx;
  padding: 32rpx;
  box-sizing: border-box;
}
.dialog-title {
  display: block;
  font-size: 32rpx;
  font-weight: 700;
  color: #2D2A26;
}
.dialog-sub {
  display: block;
  font-size: 24rpx;
  color: #8C7E74;
  margin: 8rpx 0 20rpx;
  line-height: 1.5;
}
.dialog-actions {
  display: flex;
  gap: 20rpx;
  margin-top: 24rpx;
}
.btn-cancel, .btn-confirm {
  flex: 1;
  height: 76rpx;
  line-height: 76rpx;
  border-radius: 12rpx;
  font-size: 28rpx;
}
.btn-cancel { background: #F3EEE9; color: #4D4139; }
.btn-confirm { background: #0E7490; color: #FFF; }
.share-empty {
  text-align: center;
  color: #8C7E74;
  font-size: 24rpx;
  padding: 30rpx 0;
}
.share-row {
  display: flex;
  align-items: center;
  justify-content: space-between;
  padding: 16rpx 0;
  border-bottom: 1rpx solid #F0ECE8;
}
.share-info { display: flex; flex-direction: column; gap: 4rpx; }
.share-status { font-size: 26rpx; color: #0E7490; font-weight: 600; }
.share-status-off { color: #8C7E74; }
.share-expire { font-size: 22rpx; color: #8C7E74; }
.share-actions { display: flex; gap: 20rpx; }
.share-action { font-size: 24rpx; color: #0E7490; }
.share-action-danger { color: #E11D48; }
</style>
