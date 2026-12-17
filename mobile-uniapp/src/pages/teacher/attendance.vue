<template>
  <view class="page-wrap">
    <text class="page-title">课堂考勤</text>
    <text class="page-sub">选择课次进行考勤（选过去日期可补录历史考勤）</text>

    <!-- INC-62：支持选历史日期补录考勤，之前写死只能看今天，漏点名无法补 -->
    <view class="date-bar">
      <text class="date-bar-label">课次日期</text>
      <picker mode="date" :value="selectedDate" :end="pickerEnd" @change="onDateChange">
        <view class="date-bar-value">{{ selectedDate === today ? `今天（${selectedDate}）` : selectedDate }}</view>
      </picker>
      <text v-if="selectedDate !== today" class="date-bar-back" @click="resetToday">回到今天</text>
    </view>

    <!-- Lesson list -->
    <view v-if="lessons.length > 0" class="cell-group">
      <view
        class="cell lesson-cell"
        v-for="lesson in lessons"
        :key="lesson.id"
        @click="openAttendance(lesson)"
      >
        <view class="cell-body">
          <text class="cell-title">{{ lesson.lessonDate }}  {{ lesson.startTime?.slice(0,5) }}-{{ lesson.endTime?.slice(0,5) }}</text>
          <text class="cell-desc">{{ lesson.courseName || '' }}{{ lesson.courseName && lesson.className ? ' · ' : '' }}{{ lesson.className || '' }}{{ Number(lesson.status) === 2 ? ' · 已结课（可补录）' : '' }}</text>
        </view>
        <view class="cell-footer">
          <view class="cell-arrow"></view>
        </view>
      </view>
    </view>
    <view v-if="lessons.length === 0" class="empty-state"><text>暂无课次</text></view>

    <!-- 考勤弹窗 -->
    <view v-if="currentLesson" class="overlay" @click="currentLesson = null">
      <view class="att-panel" @click.stop>
        <view class="att-panel-header">
          <text class="att-panel-title">{{ currentLesson.lessonDate }} {{ currentLesson.startTime?.slice(0,5) }}-{{ currentLesson.endTime?.slice(0,5) }}</text>
          <view class="ic ic-sm ic-close att-panel-close" @click="currentLesson = null"></view>
        </view>
        <text class="att-panel-class">{{ currentLesson.courseName || '' }}{{ currentLesson.courseName && currentLesson.className ? ' · ' : '' }}{{ currentLesson.className || '' }}</text>

        <!-- 一键全部到课：15 人点名从 15 次点击降为 1 次，再按需单人微调 -->
        <view class="att-bulk">
          <button class="btn-secondary bulk-btn" @click="markAllPresent">一键全部到课</button>
        </view>

        <view v-if="!studentsLoaded" class="att-loading">学员加载中...</view>
        <view v-else-if="students.length === 0" class="att-loading">当前课次暂无学员，无需点名</view>
        <scroll-view v-else scroll-y class="att-list" :style="{ maxHeight: '50vh' }">
          <view class="cell student-cell" v-for="s in students" :key="s.studentId">
            <view class="cell-body">
              <text class="cell-title">{{ s.studentName || '学员' + s.studentId }}
                <text v-if="s.rosterTag === 'left'" class="roster-tag">当日在班·现已离班</text>
                <text v-else-if="s.rosterTag === 'makeup'" class="roster-tag">补课插班·不扣课时</text>
              </text>
              <text class="stu-account" :class="{ 'stu-account-warn': isAccountWarn(s) }">{{ accountText(s) }}</text>
            </view>
            <view class="cell-footer">
              <text class="contact-link" @click.stop="showParentContact(s.studentId, s.studentName)">联系家长</text>
              <picker :range="statusOpts" @change="e => setStatus(s.studentId, e.detail.value)">
                <view class="picker-label" :class="statusClass(statusMap[s.studentId] - 1)">
                  {{ statusMap[s.studentId] !== undefined ? statusOpts[statusMap[s.studentId] - 1] : '点击选择' }}
                </view>
              </picker>
            </view>
          </view>
        </scroll-view>

        <!-- 独立插班补课区块：不并入 students / submitAttendance，完成补课不扣课时 -->
        <view v-if="makeupStudents.length > 0" class="makeup-section">
          <text class="makeup-title">本节插班补课学员</text>
          <view class="makeup-row" v-for="m in makeupStudents" :key="'makeup-' + m.id">
            <view class="makeup-info">
              <text class="makeup-name">{{ m.studentName || ('学员' + m.studentId) }}</text>
              <text class="makeup-desc">原请假 {{ m.originalLessonDate || '-' }} · {{ m.status === 1 ? '已完成' : '待补课' }}</text>
            </view>
            <button
              v-if="m.status === 0"
              class="btn-secondary makeup-btn"
              :disabled="makeupSubmitting"
              @click="completeMakeup(m)"
            >签到完成补课</button>
          </view>
        </view>

        <view class="att-actions">
          <button class="btn-primary" :disabled="submitting || !studentsLoaded || students.length === 0" @click="submitAttendance">批量提交考勤</button>
        </view>
      </view>
    </view>

    <!-- 联系家长：按任教关系单条查看，后端 60 次/分限流并留审计 -->
    <view v-if="contactVisible" class="overlay" @click="closeParentContact">
      <view class="contact-panel" @click.stop>
        <view class="contact-header">
          <text class="contact-title">联系家长</text>
          <view class="ic ic-sm ic-close contact-close" @click="closeParentContact"></view>
        </view>
        <text class="contact-student">{{ contactStudent?.studentName || ('学员' + contactStudent?.studentId) }}</text>
        <view v-if="contactLoading" class="contact-loading"><text>加载中...</text></view>
        <view v-else-if="parents.length === 0" class="contact-empty">
          <text>该学员暂未绑定家长联系方式</text>
        </view>
        <view v-else class="contact-list">
          <view v-for="p in parents" :key="p.parentUserId" class="contact-item">
            <view class="contact-info">
              <text class="contact-name">{{ p.parentName || '家长' }}</text>
              <text class="contact-phone">{{ p.phone || '未留电话' }}</text>
            </view>
            <button v-if="p.phone" class="btn-secondary contact-call" @click="callPhone(p.phone)">拨打</button>
          </view>
        </view>
      </view>
    </view>
  </view>
</template>

<script setup>
import { ref, computed, onMounted } from 'vue'
import { onLoad } from '@dcloudio/uni-app'
import { api } from '@/utils/request'
import { getErrorMessage } from '@/utils/error'
import { todayLocalDate } from '@/utils/date'

const lessons = ref([])
// INC-62：当前查看的课次日期，默认今天；可选过去日期补录
const today = todayLocalDate()
const selectedDate = ref(today)
const loadingLessons = ref(false)
const currentLesson = ref(null)
const students = ref([])
const studentsLoaded = ref(false)
const statusMap = ref({})
const statusOpts = ['到课', '迟到', '请假', '缺勤']
const makeupStudents = ref([])
const makeupSubmitting = ref(false)
// 提交防重锁：涉课时扣减，提交进行中禁止重复触发
const submitting = ref(false)
/** 首页「今日课程」/课表页直达时携带的 lessonId，课次列表加载后自动打开 */
const pendingLessonId = ref(null)

onLoad((options) => {
  const id = Number(options?.lessonId)
  if (id) pendingLessonId.value = id
  // 课表页点的是周/月视图里的课次，可能不是今天：按携带的 lessonDate 定位日期，
  // 否则只拉 today 的课次会找不到目标课次、点击静默失效
  const date = String(options?.lessonDate || '').slice(0, 10)
  if (/^\d{4}-\d{2}-\d{2}$/.test(date)) {
    selectedDate.value = date
  }
})

// 选择器上限：默认今天；从课表跳到未来课次时放开到该日期，避免选中值超出 end 被清空
const pickerEnd = computed(() => (selectedDate.value > today ? selectedDate.value : today))

// 联系家长弹层：只展示姓名与电话，不提供批量导出
const contactVisible = ref(false)
const contactLoading = ref(false)
const contactStudent = ref(null)
const parents = ref([])

function closeParentContact() {
  contactVisible.value = false
  contactLoading.value = false
  contactStudent.value = null
  parents.value = []
}

async function showParentContact(studentId, studentName) {
  contactStudent.value = { studentId, studentName }
  parents.value = []
  contactVisible.value = true
  contactLoading.value = true
  try {
    const r = await api({ url: `/api/teacher/students/${studentId}/parent-contact` })
    // 竞态守卫：请求期间可能已切换到其他学员
    if (contactStudent.value?.studentId !== studentId) return
    parents.value = r.data || []
  } catch (e) {
    if (contactStudent.value?.studentId !== studentId) return
    if (!e || !e._handled) {
      uni.showToast({ title: getErrorMessage(e, '加载家长联系方式失败'), icon: 'none' })
    }
  } finally {
    if (contactStudent.value?.studentId === studentId) contactLoading.value = false
  }
}

function callPhone(phone) {
  if (!phone) return
  uni.makePhoneCall({ phoneNumber: phone })
}

function statusClass(i) {
  if (i === 0) return 'status-normal'
  if (i === 1) return 'status-late'
  if (i === 2) return 'status-leave'
  if (i === 3) return 'status-absent'
  return ''
}
function setStatus(sid, idx) { statusMap.value = { ...statusMap.value, [sid]: Number(idx) + 1 } }

/** 剩余课时不足 1 或有历史欠费时高亮提示（不影响考勤提交） */
function isAccountWarn(s) {
  return Number(s.remainingLessons || 0) < 1 || Number(s.arrears || 0) > 0
}

function accountText(s) {
  let text = `剩余 ${Number(s.remainingLessons || 0)} 课时`
  if (Number(s.arrears || 0) > 0) text += ` · 欠费 ${Number(s.arrears)} 课时`
  return text
}

/** 一键全部到课：批量写 status=1，仍可对个别学员用 picker 微调后统一提交 */
function markAllPresent() {
  if (!students.value.length) return
  const map = { ...statusMap.value }
  students.value.forEach(s => { map[s.studentId] = 1 })
  statusMap.value = map
  uni.showToast({ title: '已全部标记到课，可单独微调', icon: 'none' })
}

async function openAttendance(lesson) {
  currentLesson.value = lesson
  // 先清空旧数据，避免上一课次的学员/考勤状态残留显示
  students.value = []
  studentsLoaded.value = false
  statusMap.value = {}
  makeupStudents.value = []
  const lid = lesson.id
  try {
    const r = await api({ url: `/api/teacher/lessons/${lid}/students` })
    // 竞态守卫：请求期间用户可能已切换课次，过期响应不得覆盖当前面板
    if (!currentLesson.value || currentLesson.value.id !== lid) return
    students.value = r.data || []
    studentsLoaded.value = true
    const aR = await api({ url: `/api/teacher/lessons/${lid}/attendances` })
    if (!currentLesson.value || currentLesson.value.id !== lid) return
    const map = {}
    if (aR.data) aR.data.forEach(a => map[a.studentId] = a.status)
    statusMap.value = map
    await loadMakeups(lid)
  } catch (e) {
    if (!currentLesson.value || currentLesson.value.id !== lid) return
    studentsLoaded.value = true
    if (!e || !e._handled) uni.showToast({ title: '加载失败', icon: 'none' })
  }
}

async function loadMakeups(lid) {
  try {
    const r = await api({ url: `/api/teacher/lessons/${lid}/makeups` })
    if (!currentLesson.value || currentLesson.value.id !== lid) return
    makeupStudents.value = r.data || []
  } catch (e) {
    if (!currentLesson.value || currentLesson.value.id !== lid) return
    if (!e || !e._handled) uni.showToast({ title: '补课名单加载失败', icon: 'none' })
  }
}

function completeMakeup(m) {
  if (!m || m.status !== 0) return
  uni.showModal({
    title: '完成补课',
    content: `确认「${m.studentName || '该学员'}」已完成本节插班补课？该操作不会扣减课时。`,
    success: async (res) => {
      if (!res.confirm) return
      makeupSubmitting.value = true
      try {
        await api({ url: `/api/teacher/makeups/${m.id}/complete`, method: 'PUT' })
        uni.showToast({ title: '补课已完成', icon: 'success' })
        if (currentLesson.value) await loadMakeups(currentLesson.value.id)
      } catch (e) {
        if (!e || !e._handled) uni.showToast({ title: getErrorMessage(e, '操作失败'), icon: 'none' })
      } finally {
        makeupSubmitting.value = false
      }
    }
  })
}

async function submitAttendance() {  if (submitting.value) return
  if (!studentsLoaded.value) return
  if (!students.value || students.value.length === 0) {
    uni.showToast({ title: '当前课次暂无学员，无需提交考勤', icon: 'none' })
    return
  }
  // 校验：必须为每个学员显式选择考勤状态，避免未操作学员被静默记为缺勤
  const unselected = (students.value || []).filter(s => !statusMap.value[s.studentId])
  if (unselected.length > 0) {
    uni.showToast({ title: `请为所有学员选择考勤状态（还有 ${unselected.length} 人未选）`, icon: 'none' })
    return
  }
  const lid = currentLesson.value.id
  const list = (students.value || []).map(s => ({
    studentId: s.studentId,
    status: statusMap.value[s.studentId],
    lessonId: lid
    // 扣减课时不再由客户端指定：服务端按状态硬口径（到课/迟到扣 1，请假/缺勤不扣）
  }))
  submitting.value = true
  try {
    await api({ url: `/api/teacher/lessons/${lid}/attendances`, method: 'POST', data: list })
    // 提交期间教师可能已打开其他课次面板，仅当仍停留在本课次时才清空，避免误清新课次状态
    if (currentLesson.value?.id === lid) {
      uni.showToast({ title: '考勤提交成功' })
      statusMap.value = {}
      currentLesson.value = null
    }
  } catch (e) {
    if (!e || !e._handled) uni.showToast({ title: getErrorMessage(e, '提交失败'), icon: 'none' })
  } finally {
    submitting.value = false
  }
}

async function loadLessons() {
  loadingLessons.value = true
  try {
    const date = selectedDate.value
    // 只查当天课次，避免全量 pageSize 上限截断
    const r = await api({ url: `/api/teacher/lessons?pageNum=1&pageSize=200&dateFrom=${date}&dateTo=${date}` })
    const all = r.data?.records || []
    // 待上课(1)与已完成(2)都可进入：已完成课次支持漏点名补录
    lessons.value = all.filter(l => l.lessonDate === date && [1, 2].includes(Number(l.status)))
  } catch (e) {
    if (!e || !e._handled) uni.showToast({ title: getErrorMessage(e, '加载课表失败'), icon: 'none' })
  } finally {
    loadingLessons.value = false
  }
}

function onDateChange(e) {
  selectedDate.value = e.detail.value
  lessons.value = []
  loadLessons()
}

function resetToday() {
  selectedDate.value = today
  lessons.value = []
  loadLessons()
}

onMounted(async () => {
  // 用本地时区取日期：toISOString() 得到的是 UTC，UTC+8 下每天 00:00–08:00
  // 会取到「前一天」，与后端 LocalDate 比对不上导致今日课次为空。
  await loadLessons()
  if (pendingLessonId.value) {
    const target = lessons.value.find(l => Number(l.id) === pendingLessonId.value)
    // 无论是否命中都要清空，避免残留 id 影响后续日期切换
    pendingLessonId.value = null
    if (target) {
      await openAttendance(target)
    } else {
      uni.showToast({ title: '未找到该课次，请手动选择日期', icon: 'none' })
    }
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

/* INC-62：课次日期选择条 */
.date-bar {
  display: flex;
  align-items: center;
  gap: 16rpx;
  padding: 20rpx 28rpx;
  margin-bottom: 16rpx;
  background: #FFFFFF;
  border-radius: 16rpx;
}
.date-bar-label {
  font-size: 26rpx;
  color: #6B7280;
}
.date-bar-value {
  font-size: 28rpx;
  color: #1F2937;
  font-weight: 600;
}
.date-bar-back {
  margin-left: auto;
  font-size: 24rpx;
  color: #0EA5A5;
}
.lesson-cell:active {
  background: #F0F8FA;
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
.att-panel {
  width: 100%;
  max-height: 85vh;
  background: #FFF;
  border-radius: 24rpx 24rpx 0 0;
  overflow: hidden;
  display: flex;
  flex-direction: column;
}
.att-panel-header {
  display: flex;
  justify-content: space-between;
  align-items: center;
  padding: 32rpx 32rpx 4rpx;
}
.att-panel-title {
  font-size: 32rpx;
  font-weight: 700;
  color: #2D2A26;
}
.att-panel-close {
  font-size: 36rpx;
  color: #C4B8AE;
  padding: 8rpx;
}
.att-panel-class {
  font-size: 24rpx;
  color: #0E7490;
  padding: 0 32rpx 20rpx;
}
.att-loading {
  padding: 80rpx 0;
  text-align: center;
  color: #8C7E74;
  font-size: 26rpx;
}
.att-list {
  padding: 0 32rpx;
}
.student-cell {
  min-height: 88rpx;
  margin-bottom: 2rpx;
  background: #FFF;
  border-bottom: 1rpx solid #F5F0ED;
}
.stu-account {
  display: block;
  margin-top: 4rpx;
  font-size: 22rpx;
  color: #8C7E74;
}
/* INC-73/89：点名名单来源标注（当日在班现已离班 / 补课插班） */
.roster-tag {
  margin-left: 8rpx;
  padding: 2rpx 10rpx;
  font-size: 20rpx;
  color: #B26A00;
  background: #FFF4E0;
  border-radius: 8rpx;
}
.stu-account-warn {
  color: #D97706;
  font-weight: 600;
}
.picker-label {
  font-size: 28rpx;
  color: #BEBEBE;
  padding: 8rpx 24rpx;
  background: #F7F7F7;
  border-radius: 8rpx;
  min-width: 120rpx;
  text-align: center;
}
.picker-label.status-normal {
  color: #0E7490;
  background: #ECFEFF;
}
.picker-label.status-late {
  color: #FA9D3B;
  background: #FFF8E6;
}
.picker-label.status-leave {
  color: #888;
  background: #F2F2F2;
}
.picker-label.status-absent {
  color: #FA5151;
  background: #FDEDED;
}
.makeup-section {
  margin: 16rpx 32rpx 0;
  padding: 20rpx;
  background: #FFF8E6;
  border-radius: 16rpx;
}
.makeup-title {
  display: block;
  font-size: 26rpx;
  font-weight: 600;
  color: #B45309;
  margin-bottom: 12rpx;
}
.makeup-row {
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 16rpx;
  padding: 12rpx 0;
  border-top: 1rpx solid #FDE68A;
}
.makeup-info { flex: 1; min-width: 0; }
.makeup-name {
  display: block;
  font-size: 28rpx;
  color: #4D4139;
}
.makeup-desc {
  display: block;
  font-size: 22rpx;
  color: #8C7E74;
  margin-top: 4rpx;
}
.makeup-btn {
  margin: 0;
  padding: 0 20rpx;
  height: 56rpx;
  line-height: 56rpx;
  font-size: 24rpx;
  flex-shrink: 0;
}
.att-actions {
  padding: 24rpx 32rpx 48rpx;
}
.att-bulk { padding: 8rpx 24rpx 12rpx; }
.bulk-btn { width: 100%; }

/* ─── 联系家长 ─── */
.contact-link {
  font-size: 24rpx;
  color: #0E7490;
  margin-right: 20rpx;
  padding: 8rpx 0;
}
.contact-panel {
  width: 100%;
  max-height: 70vh;
  background: #FFF;
  border-radius: 24rpx 24rpx 0 0;
  overflow: hidden;
  display: flex;
  flex-direction: column;
  padding-bottom: 40rpx;
}
.contact-header {
  display: flex;
  justify-content: space-between;
  align-items: center;
  padding: 32rpx 32rpx 4rpx;
}
.contact-title {
  font-size: 32rpx;
  font-weight: 700;
  color: #2D2A26;
}
.contact-close {
  font-size: 36rpx;
  color: #C4B8AE;
  padding: 8rpx;
}
.contact-student {
  font-size: 24rpx;
  color: #0E7490;
  padding: 0 32rpx 20rpx;
}
.contact-loading,
.contact-empty {
  padding: 60rpx 32rpx;
  text-align: center;
  color: #8C7E74;
  font-size: 26rpx;
}
.contact-list {
  padding: 0 32rpx;
}
.contact-item {
  display: flex;
  align-items: center;
  justify-content: space-between;
  padding: 24rpx 0;
  border-bottom: 1rpx solid #F5F0ED;
}
.contact-info { flex: 1; min-width: 0; }
.contact-name {
  display: block;
  font-size: 30rpx;
  color: #2D2A26;
}
.contact-phone {
  display: block;
  font-size: 26rpx;
  color: #0E7490;
  margin-top: 6rpx;
}
.contact-call {
  margin: 0;
  padding: 0 24rpx;
  height: 60rpx;
  line-height: 60rpx;
  font-size: 26rpx;
  flex-shrink: 0;
}
</style>
