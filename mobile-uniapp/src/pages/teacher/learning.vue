<template>
  <view class="page-wrap">
    <text class="page-title">学情管理</text>
    <text class="page-sub">作业发布与成长点评</text>

    <!-- Lesson list -->
    <view v-if="lessons.length > 0" class="cell-group">
      <view
        class="cell lesson-cell"
        v-for="lesson in lessons"
        :key="lesson.id"
        @click="openLesson(lesson)"
      >
        <view class="cell-body">
          <text class="cell-title">{{ lesson.lessonDate }} {{ lesson.startTime?.slice(0,5) }}-{{ lesson.endTime?.slice(0,5) }}</text>
          <text class="cell-desc">{{ lesson.courseName || '' }}{{ lesson.courseName && lesson.className ? ' · ' : '' }}{{ lesson.className || '' }}</text>
        </view>
        <view class="cell-footer">
          <view class="cell-arrow"></view>
        </view>
      </view>
    </view>
    <view v-if="lessons.length === 0" class="empty-state"><text>暂无课次</text></view>

    <!-- 弹窗 -->
    <view v-if="currentLesson" class="overlay" @click="closePanel">
      <view class="mgmt-panel" @click.stop>
        <view class="mgmt-header">
          <text class="mgmt-title">{{ currentLesson.lessonDate }} {{ currentLesson.startTime?.slice(0,5) }}-{{ currentLesson.endTime?.slice(0,5) }}</text>
          <view class="ic ic-sm ic-close mgmt-close" @click="closePanel"></view>
        </view>
        <text class="mgmt-class">{{ currentLesson.courseName || '' }}{{ currentLesson.courseName && currentLesson.className ? ' · ' : '' }}{{ currentLesson.className || '' }}</text>

        <view class="tab-bar">
          <text :class="['tab-item', tab === 0 ? 'active' : '']" @click="tab = 0">作业</text>
          <text :class="['tab-item', tab === 1 ? 'active' : '']" @click="tab = 1">评语</text>
        </view>

        <!-- Homework -->
        <scroll-view v-if="tab === 0" scroll-y class="panel-body" :style="{ maxHeight: '45vh' }">
          <view v-if="homeworks.length === 0" class="empty-state"><text>暂无已发布作业</text></view>
          <view v-for="h in homeworks" :key="h.id" class="hw-item">
            <text class="hw-content">{{ h.content }}</text>
            <image v-if="h.attachmentDisplayUrl" :src="h.attachmentDisplayUrl" mode="aspectFit" class="hw-attachment" />
            <text class="hw-time">{{ h.createTime }}</text>
            <text v-if="h.deadline" class="hw-time">截止：{{ fmtDeadline(h.deadline) }}</text>
            <view class="hw-review-entry" @click="goHomeworkReview(h)">
              <text class="hw-review-progress">批改进度 {{ h.submittedCount ?? '-' }}/{{ h.rosterCount ?? '-' }} 已交<template v-if="h.reviewedCount"> · 已批 {{ h.reviewedCount }}</template></text>
              <text class="hw-review-go">批改 ›</text>
            </view>
          </view>
          <view class="input-section">
            <textarea v-model="hwContent" placeholder="输入作业内容..." class="wx-textarea" />
            <view class="deadline-row">
              <text class="deadline-label">截止时间 <text class="required">*</text></text>
              <view class="deadline-fields">
                <picker mode="date" :value="deadlineDate" @change="onDeadlineDateChange">
                  <view class="deadline-field" :class="{ error: deadlineError }">{{ deadlineDate || '选择日期' }}</view>
                </picker>
                <picker mode="time" :value="deadlineTime" @change="onDeadlineTimeChange">
                  <view class="deadline-field" :class="{ error: deadlineError }">{{ deadlineTime || '选择时间' }}</view>
                </picker>
              </view>
              <text v-if="deadlineError" class="field-error">{{ deadlineError }}</text>
            </view>
            <button class="btn-secondary attachment-btn" @click="chooseAttachment">{{ attachmentUrl ? '已选择附件' : '上传作业图片' }}</button>
          </view>
          <view class="panel-actions">
            <button class="btn-primary" :loading="publishing" :disabled="publishing" @click="publishHomework">发布作业</button>
          </view>
        </scroll-view>

        <!-- Comments -->
        <scroll-view v-if="tab === 1" scroll-y class="panel-body" :style="{ maxHeight: '45vh' }">
          <view v-if="students.length === 0" class="empty-state"><text>暂无学员</text></view>
          <view v-if="students.length > 0">
            <view class="student-section" v-for="s in students" :key="s.studentId">
              <text class="student-label">{{ s.studentName || '学员' + s.studentId }}</text>
              <view class="input-row">
                <input v-model="comments[s.studentId]" placeholder="输入评语..." class="wx-input" />
              </view>
              <view class="input-row">
                <input v-model="tags[s.studentId]" placeholder="成长标签..." class="wx-input" />
              </view>
            </view>
          </view>
          <view class="panel-actions">
            <button class="btn-primary" :loading="savingRecords" :disabled="savingRecords" @click="submitRecords">批量保存评语</button>
          </view>
        </scroll-view>
      </view>
    </view>
  </view>
</template>

<script setup>
import { ref, onMounted } from 'vue'
import { api, downloadProtectedFile, uploadFile } from '@/utils/request'
import { getErrorMessage } from '@/utils/error'
import { todayLocalDate } from '@/utils/date'

const lessons = ref([])
const currentLesson = ref(null)
const tab = ref(0)
const homeworks = ref([])
const hwContent = ref('')
const attachmentUrl = ref('')
const deadlineDate = ref('')
const deadlineTime = ref('23:59')
const deadlineError = ref('')
const publishing = ref(false)
const savingRecords = ref(false)
const students = ref([])
const comments = ref({})
const tags = ref({})

/** 关闭弹窗：发布/保存进行中禁止关闭，否则 await 之后读取 currentLesson 会抛 TypeError */
function closePanel() {
  if (publishing.value || savingRecords.value) return
  currentLesson.value = null
}

async function openLesson(lesson) {
  currentLesson.value = lesson
  comments.value = {}
  tags.value = {}
  students.value = []
  homeworks.value = []
  hwContent.value = ''
  attachmentUrl.value = ''
  deadlineDate.value = ''
  deadlineTime.value = '23:59'
  deadlineError.value = ''
  tab.value = 0
  const lessonId = lesson.id
  try {
    const [hR, sR, rR] = await Promise.all([
      api({ url: `/api/teacher/homeworks/${lessonId}` }),
      api({ url: `/api/teacher/lessons/${lessonId}/students` }),
      api({ url: `/api/teacher/lessons/${lessonId}/learning-records` })
    ])
    if (currentLesson.value?.id !== lessonId) return
    const prefills = {}
    const preTags = {}
    ;(rR.data || []).forEach(r => {
      if (r.studentId == null) return
      prefills[r.studentId] = r.teacherComment || ''
      preTags[r.studentId] = r.growthTag || ''
    })
    comments.value = prefills
    tags.value = preTags
    homeworks.value = await attachProtectedUrls(hR.data || [])
    if (currentLesson.value?.id !== lessonId) return
    students.value = sR.data || []
    // 每份作业拉取批改进度（全部在班学员数 + 已交/已批数），失败静默降级为 '-'
    loadHomeworkProgress(homeworks.value)
  } catch (e) {
    if (currentLesson.value?.id !== lessonId) return
    if (!e || !e._handled) uni.showToast({ title: getErrorMessage(e, '加载失败'), icon: 'none' })
  }
}

/** 拉取每份作业的全班提交概况（listSubmissionsForTeacher），只保留计数 */
async function loadHomeworkProgress(items) {
  const lessonStudents = students.value || []
  const total = lessonStudents.length
  await Promise.all(items.map(async h => {
    try {
      const r = await api({ url: `/api/teacher/homeworks/${h.id}/submissions` })
      if (currentLesson.value?.id !== lessonIdOf(h)) return
      const rows = r.data || []
      h.rosterCount = rows.length || total
      h.submittedCount = rows.filter(row => Number(row.status) > 0).length
      h.reviewedCount = rows.filter(row => Number(row.status) === 2).length
    } catch (e) {
      h.rosterCount = null
      h.submittedCount = null
    }
  }))
}

function lessonIdOf(homework) {
  // homework 对象不带 lessonId 时用当前课次兜底（面板内列表必然属于当前课次）
  return homework.lessonId || currentLesson.value?.id
}

function goHomeworkReview(homework) {
  uni.navigateTo({
    url: `/pages/teacher/homework-review?homeworkId=${homework.id}&lessonId=${lessonIdOf(homework)}`
  })
}

async function attachProtectedUrls(items) {
  return Promise.all(items.map(async item => ({
    ...item,
    attachmentDisplayUrl: item.attachmentUrl
      ? await downloadProtectedFile(item.attachmentUrl).catch(() => '')
      : ''
  })))
}

function fmtDeadline(t) {
  if (!t) return ''
  return String(t).replace('T', ' ').slice(0, 16)
}

function onDeadlineDateChange(e) {
  deadlineDate.value = e.detail.value
  deadlineError.value = ''
}

function onDeadlineTimeChange(e) {
  deadlineTime.value = e.detail.value
  deadlineError.value = ''
}

async function publishHomework() {
  if (publishing.value) return
  // 先取快照：请求期间弹窗可能被关闭，await 之后 currentLesson 可能已是 null
  const lessonId = currentLesson.value?.id
  if (!lessonId) return
  if (!hwContent.value && !attachmentUrl.value) return uni.showToast({ title: '请输入作业内容或上传附件', icon: 'none' })
  deadlineError.value = ''
  if (!deadlineDate.value || !deadlineTime.value) {
    deadlineError.value = '请选择作业截止时间'
    return
  }
  const deadline = `${deadlineDate.value}T${deadlineTime.value}:00`
  if (new Date(deadline).getTime() <= Date.now()) {
    deadlineError.value = '截止时间不能早于当前时间'
    return
  }
  publishing.value = true
  try {
    await api({
      url: `/api/teacher/lessons/${lessonId}/homeworks`,
      method: 'POST',
      data: { content: hwContent.value, attachmentUrl: attachmentUrl.value || null, deadline }
    })
    uni.showToast({ title: '发布成功' })
    hwContent.value = ''
    attachmentUrl.value = ''
    deadlineDate.value = ''
    deadlineTime.value = '23:59'
    deadlineError.value = ''
    const r = await api({ url: `/api/teacher/homeworks/${lessonId}` })
    homeworks.value = await attachProtectedUrls(r.data || [])
    // 发布后重新拉取全班提交进度，避免新作业行显示为 -/-
    await loadHomeworkProgress(homeworks.value)
  } catch (e) {
    if (!e || !e._handled) {
      const msg = getErrorMessage(e, '发布失败')
      if (msg.includes('截止时间')) deadlineError.value = msg
      uni.showToast({ title: msg, icon: 'none' })
    }
  } finally {
    publishing.value = false
  }
}

function chooseAttachment() {
  uni.chooseImage({
    count: 1,
    success: async (result) => {
      try {
        attachmentUrl.value = await uploadFile(result.tempFilePaths[0])
        uni.showToast({ title: '附件上传成功', icon: 'success' })
      } catch (e) {
        if (!e || !e._handled) uni.showToast({ title: e.message || '附件上传失败', icon: 'none' })
      }
    }
  })
}

async function submitRecords() {
  if (savingRecords.value) return
  // 同 publishHomework：先取课次快照，避免请求期间关闭弹窗后 await 读到 null
  const lessonId = currentLesson.value?.id
  if (!lessonId) return
  const list = (students.value || []).map(s => ({
    studentId: s.studentId,
    teacherComment: comments.value[s.studentId] || '',
    growthTag: tags.value[s.studentId] || ''
  })).filter(r => r.teacherComment || r.growthTag)
  if (!list.length) return uni.showToast({ title: '请输入评语或标签', icon: 'none' })
  savingRecords.value = true
  try {
    const res = await api({ url: `/api/teacher/lessons/${lessonId}/learning-records`, method: 'POST', data: list })
    const created = (res.data || []).length
    const skipped = list.length - created
    if (created > 0 && skipped > 0) {
      uni.showToast({ title: `新增${created}条评语；${skipped}条已存在，未覆盖`, icon: 'none' })
    } else if (created === 0) {
      uni.showToast({ title: '评语均已存在，未保存新内容（暂不支持修改）', icon: 'none' })
    } else {
      uni.showToast({ title: '保存成功' })
    }
  } catch (e) {
    if (!e || !e._handled) uni.showToast({ title: getErrorMessage(e, '保存失败'), icon: 'none' })
  } finally {
    savingRecords.value = false
  }
}

onMounted(async () => {
  try {
    // 只取「今天及以前」的最近课次，避免未来课次挤占 pageSize 造成历史课次不可选
    const today = todayLocalDate()
    const r = await api({ url: `/api/teacher/lessons?pageNum=1&pageSize=50&dateTo=${today}` })
    const all = r.data?.records || []
    // 今日待上课 + 历史已完成
    lessons.value = all
      .filter(l => l.lessonDate <= today)
      .filter(l => Number(l.status) === 1 || Number(l.status) === 2)
  } catch (e) {
    if (!e || !e._handled) uni.showToast({ title: getErrorMessage(e, '加载课表失败'), icon: 'none' })
  }
})
</script>

<style scoped>
@import '@/styles/content.css';

.lesson-cell {
  min-height: auto;
  padding: 24rpx 32rpx;
  cursor: pointer;
}
.lesson-cell:active { background: #F0F8FA; }

.overlay {
  position: fixed;
  inset: 0;
  background: rgba(0,0,0,.4);
  display: flex;
  align-items: flex-end;
  justify-content: center;
  z-index: 999;
}
.mgmt-panel {
  width: 100%;
  max-height: 85vh;
  background: #FFF;
  border-radius: 24rpx 24rpx 0 0;
  overflow: hidden;
  display: flex;
  flex-direction: column;
}
.mgmt-header {
  display: flex;
  justify-content: space-between;
  align-items: center;
  padding: 32rpx 32rpx 4rpx;
}
.mgmt-title {
  font-size: 32rpx;
  font-weight: 700;
  color: #2D2A26;
}
.mgmt-close {
  font-size: 36rpx;
  color: #C4B8AE;
  padding: 8rpx;
}
.mgmt-class {
  font-size: 24rpx;
  color: #0E7490;
  padding: 0 32rpx 8rpx;
}

.panel-body { padding: 0 32rpx; }

.hw-item {
  background: #F7F7F7;
  padding: 24rpx;
  border-radius: 8rpx;
  margin-bottom: 16rpx;
}
.hw-review-entry {
  display: flex; justify-content: space-between; align-items: center;
  margin-top: 16rpx; padding: 14rpx 20rpx;
  background: #FFF; border: 1rpx solid #E8E0DA; border-radius: 8rpx;
}
.hw-review-progress { font-size: 24rpx; color: #8C7E74; }
.hw-review-go { font-size: 26rpx; color: #0E7490; font-weight: 600; }
.hw-content { font-size: 28rpx; color: #333; display: block; line-height: 1.5; }
.hw-time { font-size: 24rpx; color: #888; margin-top: 12rpx; display: block; }
.hw-attachment { width: 100%; height: 300rpx; margin-top: 16rpx; border-radius: 8rpx; }
.attachment-btn { margin-top: 16rpx; }
.input-section { margin-top: 24rpx; }
.deadline-row { margin-top: 20rpx; }
.deadline-label { display: block; font-size: 24rpx; color: #4D4139; margin-bottom: 10rpx; }
.required { color: #E54848; }
.deadline-fields { display: flex; gap: 16rpx; }
.deadline-field {
  min-width: 180rpx;
  padding: 16rpx 20rpx;
  background: #F5F0ED;
  border: 2rpx solid transparent;
  border-radius: 12rpx;
  font-size: 25rpx;
  color: #2D2A26;
  text-align: center;
}
.deadline-field.error { border-color: #E54848; background: #FFF5F5; }
.field-error { display: block; margin-top: 8rpx; font-size: 22rpx; color: #E54848; }
.panel-actions { margin-top: 32rpx; padding-bottom: 48rpx; }

.student-section { padding: 20rpx 0; border-bottom: 1rpx solid #F5F0ED; }
.student-label { font-size: 28rpx; font-weight: 600; color: #2D2A26; display: block; margin-bottom: 12rpx; }
.input-row { margin-bottom: 12rpx; }
.input-row:last-child { margin-bottom: 0; }
</style>
