<template>
  <view class="page-wrap">
    <StudentSwitcher ref="switcherRef" @change="onStudentChange" />
    <text class="page-title">请假申请</text>
    <text class="page-sub">提交请假并查看记录</text>

    <!-- ─── 新建请假表单 ─── -->
    <text class="section-header">新建请假</text>
    <view class="form-card">
      <view class="form-row">
        <text class="form-label">请假日期</text>
        <picker mode="date" :value="form.lessonDate" :start="today" @change="onDateChange">
          <view class="date-picker">
            <text :class="form.lessonDate ? 'date-text' : 'date-placeholder'">
              {{ form.lessonDate || '请选择日期' }}
            </text>
            <view class="picker-arrow"></view>
          </view>
        </picker>
      </view>

      <view class="form-row">
        <text class="form-label">请假课次</text>
        <view v-if="!form.lessonDate" class="date-placeholder">请先选择日期</view>
        <view v-else-if="dateLessons.length === 0" class="date-placeholder">当天没有可请假的待上课次</view>
        <view v-else class="lesson-list">
          <view
            v-for="l in dateLessons"
            :key="l.id"
            class="lesson-option"
            :class="{ active: form.scheduleId === l.id }"
            @click="form.scheduleId = l.id"
          >
            <view class="lesson-time">{{ hhmm(l.startTime) }}-{{ hhmm(l.endTime) }}</view>
            <view class="lesson-name">{{ l.courseName || '课程' }}{{ l.className ? ' · ' + l.className : '' }}</view>
            <view v-if="l.teacherName" class="lesson-teacher">教师：{{ l.teacherName }}</view>
          </view>
        </view>
      </view>

      <view class="form-row">
        <text class="form-label">请假原因</text>
        <textarea
          class="wx-textarea"
          v-model="form.reason"
          placeholder="请输入请假原因"
          :maxlength="200"
        />
      </view>

      <button
        class="btn-primary"
        :disabled="submitting"
        @click="handleSubmit"
      >
        {{ submitting ? '提交中...' : '提交申请' }}
      </button>
    </view>

    <!-- ─── 请假记录 ─── -->
    <text class="section-header">请假记录</text>

    <view v-if="records.length === 0" class="empty-state">
      <text>暂无请假记录</text>
    </view>

    <view v-else class="cell-group">
      <view v-for="item in records" :key="item.id" class="cell record-cell">
        <view class="cell-body">
          <view class="record-header">
            <text class="record-date">{{ item.lessonDate }}</text>
            <text class="tag" :class="statusClass(item.status)">{{ statusText(item.status) }}</text>
          </view>
          <text class="record-reason">{{ truncate(item.reason, 40) }}</text>
          <view v-if="Number(item.status) === 1" class="record-actions">
            <text class="revoke-link" @click="withdraw(item)">撤回申请</text>
          </view>
        </view>
      </view>
    </view>

    <!-- ─── 补课安排（V18） ─── -->
    <text class="section-header">补课安排</text>

    <view v-if="makeups.length === 0" class="empty-state">
      <text>暂无补课安排</text>
    </view>

    <view v-else class="cell-group">
      <view v-for="m in makeups" :key="m.id" class="cell record-cell">
        <view class="cell-body">
          <view class="record-header">
            <text class="record-date">{{ m.targetDate || '待定' }} {{ hhmm(m.startTime) }}<template v-if="m.endTime">-{{ hhmm(m.endTime) }}</template></text>
            <text class="tag" :class="makeupClass(m.status)">{{ makeupText(m.status) }}</text>
          </view>
          <text class="record-reason">
            {{ m.courseName || '' }}{{ m.className ? ' · ' + m.className : '' }}{{ m.teacherName ? ' · 教师:' + m.teacherName : '' }}{{ m.classroomName ? ' · ' + m.classroomName : '' }}
          </text>
          <text v-if="m.status === 2" class="record-reason makeup-cancel-hint">该次补课已取消，请联系教务重新安排</text>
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

const studentId = ref(getCurrentStudentId())
const records = ref([])
const makeups = ref([])
const lessons = ref([])
const submitting = ref(false)

// 日期选择器最早可选今天（历史课次不可请假）
const _now = new Date()
const today = `${_now.getFullYear()}-${String(_now.getMonth() + 1).padStart(2, '0')}-${String(_now.getDate()).padStart(2, '0')}`

const form = reactive({
  lessonDate: '',
  scheduleId: null,
  reason: '',
})

const dateLessons = computed(() => lessons.value.filter((l) =>
  l.lessonDate === form.lessonDate
  && Number(l.status) === 1
  && (!l.startTime || new Date(`${l.lessonDate}T${l.startTime}`) > new Date())
))

function onStudentChange(id) {
  studentId.value = id
  form.scheduleId = null
  // 清空旧列表：任一请求失败时不残留上一个孩子的请假/补课/课次数据
  records.value = []
  makeups.value = []
  lessons.value = []
  fetchRecords()
  fetchMakeups()
  fetchLessons()
}

function makeupText(s) {
  return { 0: '待补课', 1: '已完成', 2: '已取消' }[Number(s)] || '未知'
}

function makeupClass(s) {
  return { 0: 'tag-warning', 1: 'tag-success', 2: 'tag-muted' }[Number(s)] || 'tag-muted'
}

async function fetchMakeups() {
  const sid = studentId.value
  if (!sid) return
  try {
    const res = await api({ url: `/api/parent/students/${sid}/makeups` })
    if (sid !== studentId.value) return
    makeups.value = res.data || []
  } catch (e) {
    if (!e || !e._handled) uni.showToast({ title: '补课安排加载失败', icon: 'none' })
  }
}

function onDateChange(e) {
  form.lessonDate = e.detail.value
  form.scheduleId = null
}

async function fetchLessons() {
  const sid = studentId.value
  if (!sid) return
  try {
    const res = await api({ url: `/api/parent/students/${sid}/schedule` })
    if (sid !== studentId.value) return
    lessons.value = res.data || []
  } catch (e) {
    if (!e || !e._handled) uni.showToast({ title: '课表加载失败', icon: 'none' })
  }
}

function statusText(s) {
  return { 1: '待审核', 2: '已通过', 3: '已拒绝', 4: '已撤回', 5: '已失效' }[s] || '未知'
}

function statusClass(s) {
  return { 1: 'tag-warning', 2: 'tag-success', 3: 'tag-danger', 4: 'tag-muted' }[s] || 'tag-muted'
}

/** 家长撤回待审批请假（仅本人、仅待审核） */
async function withdraw(item) {
  const res = await new Promise((resolve) => {
    uni.showModal({
      title: '撤回请假申请',
      content: '撤回后该申请将关闭，如需请假可重新提交。',
      confirmText: '确认撤回',
      success: resolve,
      fail: () => resolve({ confirm: false }),
    })
  })
  if (!res.confirm) return
  try {
    await api({
      url: `/api/parent/leave-requests/${item.id}/withdraw`,
      method: 'POST',
      data: {},
    })
    uni.showToast({ title: '已撤回', icon: 'success' })
    fetchRecords()
  } catch (e) {
    if (!e || !e._handled) uni.showToast({ title: getErrorMessage(e, '撤回失败'), icon: 'none' })
  }
}

function truncate(str, len) {
  if (!str) return ''
  return str.length > len ? str.slice(0, len) + '...' : str
}

async function fetchRecords() {
  const sid = studentId.value
  // 未绑定学员时不带 studentId 调接口会被后端按越权/参数缺失拒绝（403），直接展示空列表
  if (!sid) {
    records.value = []
    return
  }
  try {
    const res = await api({ url: `/api/parent/leave-requests?studentId=${sid}` })
    if (sid !== studentId.value) return
    records.value = res.data || []
  } catch (e) {
    if (sid !== studentId.value) return
    if (!e || !e._handled) uni.showToast({ title: '加载失败', icon: 'none' })
  }
}

async function handleSubmit() {
  if (!studentId.value) {
    uni.showToast({ title: '未找到学员', icon: 'none' })
    return
  }
  if (!form.lessonDate) {
    uni.showToast({ title: '请选择请假日期', icon: 'none' })
    return
  }
  if (!form.scheduleId) {
    uni.showToast({ title: '请选择要请假的课次', icon: 'none' })
    return
  }
  if (!form.reason.trim()) {
    uni.showToast({ title: '请输入请假原因', icon: 'none' })
    return
  }

  submitting.value = true
  try {
    await api({
      url: `/api/parent/leave-requests?studentId=${studentId.value}&scheduleId=${form.scheduleId}&lessonDate=${form.lessonDate}&reason=${encodeURIComponent(form.reason.trim())}`,
      method: 'POST',
    })
    uni.showToast({ title: '提交成功', icon: 'success' })
    form.lessonDate = ''
    form.scheduleId = null
    form.reason = ''
    fetchRecords()
  } catch (e) {
    // 业务错误 api() 已弹 toast（_handled），网络错误需此处提示
    if (!e || !e._handled) uni.showToast({ title: getErrorMessage(e, '提交失败'), icon: 'none' })
  } finally {
    submitting.value = false
  }
}

onMounted(() => { fetchRecords(); fetchMakeups(); fetchLessons() })
const switcherRef = ref(null)
onShow(() => { switcherRef.value?.refresh?.() })
</script>

<style scoped>
@import '@/styles/content.css';

/* ─── 表单卡片 ─── */
.form-card {
  background: #FFFFFF;
  border-radius: 28rpx;
  padding: 32rpx;
  margin: 0 24rpx 8rpx;
  box-shadow: 0 4rpx 20rpx rgba(45, 42, 38, 0.06);
}

.form-row {
  margin-bottom: 28rpx;
}

.form-label {
  display: block;
  font-size: 26rpx;
  font-weight: 500;
  color: #4D4139;
  margin-bottom: 14rpx;
}

/* ─── 日期选择器 ─── */
.date-picker {
  display: flex;
  align-items: center;
  justify-content: space-between;
  height: 88rpx;
  background: #F5F0ED;
  border-radius: 18rpx;
  padding: 0 28rpx;
  border: 2rpx solid transparent;
  transition: border-color 0.2s;
}

.date-picker:active {
  border-color: #0E7490;
  background: #FFFFFF;
}

.date-text {
  font-size: 28rpx;
  color: #4D4139;
}

.date-placeholder {
  font-size: 28rpx;
  color: #C4B8AE;
}

.picker-arrow {
  width: 14rpx;
  height: 14rpx;
  border-right: 3rpx solid #8C7E74;
  border-bottom: 3rpx solid #8C7E74;
  transform: rotate(45deg);
  flex-shrink: 0;
}

/* ─── 记录列表 ─── */
.record-cell {
  min-height: auto;
  padding: 24rpx 32rpx;
}

.record-header {
  display: flex;
  justify-content: space-between;
  align-items: center;
  margin-bottom: 10rpx;
}

.record-date {
  font-size: 30rpx;
  font-weight: 600;
  color: #2D2A26;
}

.record-reason {
  font-size: 24rpx;
  color: #8C7E74;
  display: block;
  line-height: 1.5;
}
.record-actions {
  margin-top: 8rpx;
  display: flex;
  justify-content: flex-end;
}
.revoke-link {
  min-height: 88rpx;
  line-height: 88rpx;
  padding: 0 16rpx;
  font-size: 24rpx;
  color: #DC2626;
}
.lesson-list {
  display: flex;
  flex-direction: column;
  gap: 16rpx;
}
.lesson-option {
  border: 2rpx solid #E8E0DA;
  border-radius: 16rpx;
  padding: 18rpx 22rpx;
  background: #FFFFFF;
}
.lesson-option.active {
  border-color: #0E7490;
  background: #EAF6F8;
}
.lesson-time {
  font-size: 28rpx;
  font-weight: 600;
  color: #2D2A26;
}
.lesson-name {
  margin-top: 4rpx;
  font-size: 24rpx;
  color: #4D4139;
}
.lesson-teacher {
  margin-top: 2rpx;
  font-size: 22rpx;
  color: #8C7E74;
}
</style>
