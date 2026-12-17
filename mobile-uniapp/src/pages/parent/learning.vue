<template>
  <view class="page-wrap">
    <StudentSwitcher ref="switcherRef" @change="onStudentChange" />
    <text class="page-title">学情查看</text>

    <!-- Tab bar -->
    <view class="tab-bar">
      <text class="tab-item" :class="{ active: tab === 0 }" @click="tab = 0">考勤</text>
      <text class="tab-item" :class="{ active: tab === 1 }" @click="tab = 1">作业</text>
      <text class="tab-item" :class="{ active: tab === 2 }" @click="tab = 2">评语</text>
      <text class="tab-item" :class="{ active: tab === 3 }" @click="tab = 3">异动</text>
    </view>

    <!-- 考勤 -->
    <template v-if="tab === 0">
      <!-- 考勤状态筛选（本地作用于已加载记录） -->
      <view class="hw-filter">
        <text
          v-for="opt in attFilterOptions"
          :key="opt.value"
          class="hw-filter-item"
          :class="{ active: attFilter === opt.value }"
          @click="setAttFilter(opt.value)"
        >{{ opt.label }}</text>
      </view>
      <text v-if="attFilter !== -1" class="filter-hint">筛选作用于已加载的考勤记录，可继续上拉加载更多</text>
      <view v-if="filteredAttendances.length === 0 && !attendanceLoaded" class="empty-state"><text>加载中...</text></view>
      <view v-else-if="filteredAttendances.length === 0" class="empty-state">
        <text>暂无考勤记录</text>
        <button v-if="attendanceHasMore" size="mini" style="margin-top:16rpx" @click="loadMoreAttendances">
          {{ attendanceLoading ? '加载中...' : '继续加载' }}
        </button>
      </view>
      <view v-else class="cell-group">
        <view v-for="a in filteredAttendances" :key="a.id" class="cell">
          <view class="cell-body">
            <text class="cell-title">{{ a.lessonInfo || ('课次' + a.lessonId) }} · {{ attStatus(a.status) }}</text>
            <text class="cell-desc">扣课时: {{ a.deductLessons || 0 }} · {{ a.checkTime }}</text>
          </view>
          <view class="cell-footer">
            <text class="tag" :class="attTagClass(a.status)">{{ attStatus(a.status) }}</text>
          </view>
        </view>
      </view>
      <view v-if="attendanceHasMore" class="list-end" @click="loadMoreAttendances">
        <text>{{ attendanceLoading ? '加载中...' : '上拉加载更多' }}</text>
      </view>
      <view v-else-if="filteredAttendances.length > 0" class="list-end">
        <text>没有更多了</text>
      </view>
    </template>

    <!-- 作业 -->
    <template v-if="tab === 1">
      <!-- 提交状态筛选 -->
      <view class="hw-filter">
        <text
          v-for="opt in hwFilterOptions"
          :key="opt.value"
          class="hw-filter-item"
          :class="{ active: hwFilter === opt.value }"
          @click="setHwFilter(opt.value)"
        >{{ opt.label }}</text>
      </view>
      <!-- 课次筛选（走后端 lessonId 参数） -->
      <view class="hw-filter">
        <picker
          v-if="lessonOptions.length > 1"
          mode="selector"
          :range="lessonOptions"
          range-key="label"
          :value="lessonIndex"
          @change="onLessonChange"
        >
          <view class="hw-filter-item lesson-picker">{{ lessonLabel }} ▾</view>
        </picker>
        <text v-if="hwFilter !== -1" class="filter-hint inline">状态筛选作用于已加载记录</text>
      </view>
      <view v-if="homeworks.length === 0 && !homeworkLoaded" class="empty-state"><text>加载中...</text></view>
      <view v-else-if="filteredHomeworks.length === 0" class="empty-state"><text>暂无作业</text></view>
      <view v-else class="cell-group">
        <view v-for="h in filteredHomeworks" :key="h.id" class="cell">
          <view class="cell-body">
            <view class="hw-head">
              <text class="cell-title">{{ h.content }}</text>
              <text class="tag" :class="hwStatusTagClass(h.submissionStatus)">{{ hwStatusText(h.submissionStatus) }}</text>
            </view>
            <image v-if="h.attachmentDisplayUrl" :src="h.attachmentDisplayUrl" mode="aspectFit" class="homework-image" />
            <text class="cell-desc">{{ h.createTime }}</text>
            <!-- INC-64：截止时间必须对家长可见，逾期置灰不可提交（后端同样 409 硬拦截） -->
            <text v-if="h.deadline" class="hw-deadline" :class="{ overdue: isOverdue(h) }">
              {{ isOverdue(h) ? '已过截止时间：' : '截止时间：' }}{{ formatDeadline(h.deadline) }}
            </text>
            <!-- 我的提交内容与附件 -->
            <view v-if="h.submissionStatus > 0" class="hw-submission">
              <text class="hw-submission-label">我的提交</text>
              <text v-if="h.submissionContent" class="hw-submission-text">{{ h.submissionContent }}</text>
              <image
                v-for="(u, i) in (h.submissionDisplayUrls || [])"
                :key="i" :src="u" mode="aspectFit" class="homework-image"
              />
            </view>
            <!-- 已批改：醒目展示得分与评语 -->
            <view v-if="h.submissionStatus === 2" class="hw-review-box">
              <view class="hw-review-score-row">
                <text class="hw-review-score-label">批改得分</text>
                <text class="hw-review-score">{{ h.submissionScore || '—' }}</text>
              </view>
              <text v-if="h.submissionComment" class="hw-review-comment">教师评语：{{ h.submissionComment }}</text>
            </view>
          </view>
          <view class="cell-footer">
            <button
              v-if="h.submissionStatus === 0 || h.submissionStatus === 1"
              class="btn-secondary hw-submit-btn"
              :disabled="isOverdue(h)"
              :class="{ 'btn-disabled': isOverdue(h) }"
              @click="openSubmitDialog(h)"
            >{{ isOverdue(h) ? '已截止' : (h.submissionStatus === 1 ? '修改作业' : '提交作业') }}</button>
          </view>
        </view>
      </view>

      <view v-if="homeworkHasMore" class="list-end" @click="loadMoreHomeworks_">
        <text>{{ homeworkLoading ? '加载中...' : '上拉加载更多' }}</text>
      </view>
      <view v-else-if="filteredHomeworks.length > 0" class="list-end">
        <text>没有更多了</text>
      </view>

      <!-- 提交/修改作业弹窗 -->
      <view v-if="submitTarget" class="overlay" @click="submitTarget = null">
        <view class="submit-panel" @click.stop>
          <view class="submit-header">
            <text class="submit-title">{{ submitTarget.submissionStatus === 1 ? '修改作业' : '提交作业' }}</text>
            <text class="submit-close" @click="submitTarget = null">×</text>
          </view>
          <scroll-view scroll-y class="submit-body">
            <text class="submit-hw-label">作业内容</text>
            <text class="submit-hw-content">{{ submitTarget.content }}</text>
            <image v-if="submitTarget.attachmentDisplayUrl" :src="submitTarget.attachmentDisplayUrl" mode="aspectFit" class="homework-image" />
            <textarea
              v-model="submitContent"
              placeholder="填写完成情况说明（可与附件二选一）"
              class="submit-textarea"
              maxlength="1000"
            />
            <button class="btn-secondary submit-upload-btn" @click="chooseSubmissionImage">
              {{ submitAttachmentUrl ? '已上传附件（点击更换）' : '上传作业图片' }}
            </button>
            <image v-if="submitAttachmentDisplayUrl" :src="submitAttachmentDisplayUrl" mode="aspectFit" class="homework-image" />
          </scroll-view>
          <view class="submit-actions">
            <button class="btn-primary" :disabled="submitting" @click="doSubmitHomework">
              {{ submitting ? '提交中...' : '提交' }}
            </button>
          </view>
        </view>
      </view>
    </template>

    <!-- 评语 -->
    <template v-if="tab === 2">
      <view v-if="records.length === 0" class="empty-state"><text>暂无评语</text></view>
      <view v-else class="cell-group">
        <view v-for="r in records" :key="r.id" class="cell">
          <view class="cell-body">
            <text class="cell-title">老师评语: {{ r.teacherComment || '无' }}</text>
            <view class="comment-meta">
              <text v-if="r.growthTag" class="tag tag-primary">#{{ r.growthTag }}</text>
              <text class="cell-desc">{{ r.createTime }}</text>
            </view>
          </view>
        </view>
      </view>
    </template>
    <!-- 异动（V18） -->
    <template v-if="tab === 3">
      <view v-if="statusLogs.length === 0" class="empty-state"><text>暂无学籍异动记录</text></view>
      <view v-else class="cell-group">
        <view v-for="log in statusLogs" :key="log.id" class="cell">
          <view class="cell-body">
            <view class="log-head">
              <text class="tag" :class="logTagClass(log.changeType)">{{ logText(log.changeType) }}</text>
              <text class="cell-desc">{{ fmtLogTime(log.createdAt) }}</text>
            </view>
            <text v-if="log.changeType === 3" class="log-detail">
              由「{{ log.fromClassName || ('班级' + log.fromClassId) }}」转至「{{ log.toClassName || ('班级' + log.toClassId) }}」
            </text>
            <text v-else-if="log.changeType === 1" class="log-detail">停课开始：{{ log.suspendStartDate || '-' }}</text>
            <text v-else-if="log.changeType === 2" class="log-detail">
              复课{{ log.extendedDays ? `，课时有效期顺延 ${log.extendedDays} 天` : '' }}
            </text>
            <text v-if="log.reason" class="log-reason">原因：{{ log.reason }}</text>
          </view>
        </view>
      </view>
    </template>
  </view>
</template>

<script setup>
import { ref, computed, onMounted } from 'vue'
import { onReachBottom, onShow } from '@dcloudio/uni-app'
import { api, downloadProtectedFile, uploadFile, getCurrentStudentId } from '@/utils/request'
import { getErrorMessage } from '@/utils/error'
import { useInfiniteList, normalizePage } from '@/utils/pagination'
import StudentSwitcher from '@/components/StudentSwitcher.vue'

const PAGE_SIZE = 20
const attendanceLoaded = ref(false)
const homeworkLoaded = ref(false)
const tab = ref(0)
const records = ref([])
const statusLogs = ref([])
const studentId = ref(getCurrentStudentId())

const {
  list: attendances,
  hasMore: attendanceHasMore,
  loading: attendanceLoading,
  reset: resetAttendances,
  loadMore: loadMoreAttendancesPage,
} = useInfiniteList(async ({ pageNum, pageSize }) => {
  const sid = studentId.value
  if (!sid) return { records: [], total: 0 }
  const res = await api({ url: `/api/parent/students/${sid}/attendance?pageNum=${pageNum}&pageSize=${pageSize}` })
  return normalizePage(res.data)
}, { pageSize: PAGE_SIZE })

// ---- 考勤状态筛选（1 到课 / 2 迟到 / 3 请假 / 4 缺勤）----
const attFilter = ref(-1)
const attFilterOptions = [
  { value: -1, label: '全部' },
  { value: 1, label: '到课' },
  { value: 2, label: '迟到' },
  { value: 3, label: '请假' },
  { value: 4, label: '缺勤' },
]
const filteredAttendances = computed(() =>
  attFilter.value === -1
    ? attendances.value
    : attendances.value.filter(a => Number(a.status) === attFilter.value)
)
function setAttFilter(value) {
  if (attFilter.value === value) return
  attFilter.value = value
  // 筛选变化后回到第 1 页
  resetAttendances().catch(e => {
    if (!e || !e._handled) uni.showToast({ title: getErrorMessage(e, '加载失败'), icon: 'none' })
  })
}

// ---- 作业分页（后端支持 lessonId 课次筛选）----
const hwLessonId = ref('')
const lessonOptions = ref([{ id: '', label: '全部课次' }])
const lessonIndex = computed(() => {
  const idx = lessonOptions.value.findIndex(o => String(o.id) === String(hwLessonId.value))
  return idx < 0 ? 0 : idx
})
const lessonLabel = computed(() => lessonOptions.value[lessonIndex.value]?.label || '全部课次')

const {
  list: homeworks,
  hasMore: homeworkHasMore,
  loading: homeworkLoading,
  reset: resetHomeworks,
  loadMore: loadMoreHomeworks,
} = useInfiniteList(async ({ pageNum, pageSize }) => {
  const sid = studentId.value
  if (!sid) return { records: [], total: 0 }
  let url = `/api/parent/students/${sid}/homeworks?pageNum=${pageNum}&pageSize=${pageSize}`
  if (hwLessonId.value) url += `&lessonId=${hwLessonId.value}`
  const res = await api({ url })
  const page = normalizePage(res.data)
  const hws = await Promise.all(page.records.map(async item => ({
    ...item,
    attachmentDisplayUrl: item.attachmentUrl
      ? await downloadProtectedFile(item.attachmentUrl).catch(() => '')
      : '',
    submissionDisplayUrls: await resolveSubmissionImages(item.submissionAttachmentUrls, item.submissionId)
  })))
  if (sid !== studentId.value) return { records: [], total: 0 }
  return { records: hws, total: page.total }
}, { pageSize: PAGE_SIZE })

function onLessonChange(e) {
  const opt = lessonOptions.value[Number(e.detail.value)]
  const next = opt ? opt.id : ''
  if (String(next) === String(hwLessonId.value)) return
  hwLessonId.value = next
  resetHomeworks().catch(err => {
    if (!err || !err._handled) uni.showToast({ title: getErrorMessage(err, '作业加载失败'), icon: 'none' })
  })
}

async function loadLessonOptions(sid) {
  try {
    const res = await api({ url: `/api/parent/students/${sid}/schedule` })
    if (sid !== studentId.value) return
    const rows = Array.isArray(res.data) ? res.data : []
    lessonOptions.value = [
      { id: '', label: '全部课次' },
      ...rows.map(l => ({
        id: l.id,
        label: `${l.courseName || '课次'} ${l.lessonDate || ''}${l.startTime ? ' ' + String(l.startTime).slice(0, 5) : ''}`.trim()
      }))
    ]
  } catch (e) {
    // 课次列表失败时仅保留「全部课次」，不阻塞作业加载
    lessonOptions.value = [{ id: '', label: '全部课次' }]
  }
}

// ---- 学籍异动（V18） ----
function logText(t) {
  return { 1: '停课', 2: '复课', 3: '转班' }[t] || '异动'
}
function logTagClass(t) {
  return { 1: 'tag-warning', 2: 'tag-success', 3: 'tag-info' }[t] || 'tag-muted'
}
function fmtLogTime(t) {
  if (!t) return ''
  return String(t).replace('T', ' ').slice(0, 16)
}

async function loadStatusLogs() {
  const sid = studentId.value
  if (!sid) return
  try {
    const res = await api({ url: `/api/parent/students/${sid}/status-logs` })
    if (sid !== studentId.value) return
    statusLogs.value = res.data || []
  } catch (e) {
    // 静默降级：老后端无此接口时不阻塞其他页签
    statusLogs.value = []
  }
}

// ---- 作业提交状态筛选（0 未提交 / 1 待批改 / 2 已批改）----
const hwFilter = ref(-1) // -1 全部
const hwFilterOptions = [
  { value: -1, label: '全部' },
  { value: 0, label: '未提交' },
  { value: 1, label: '待批改' },
  { value: 2, label: '已批改' },
]
const filteredHomeworks = computed(() =>
  hwFilter.value === -1 ? homeworks.value : homeworks.value.filter(h => (h.submissionStatus || 0) === hwFilter.value)
)
function setHwFilter(value) {
  if (hwFilter.value === value) return
  hwFilter.value = value
  // 筛选变化后回到第 1 页
  resetHomeworks().catch(e => {
    if (!e || !e._handled) uni.showToast({ title: getErrorMessage(e, '作业加载失败'), icon: 'none' })
  })
}

function hwStatusText(s) {
  return { 0: '未提交', 1: '待批改', 2: '已批改' }[s || 0] || '未提交'
}
function hwStatusTagClass(s) {
  return { 0: 'tag-muted', 1: 'tag-warning', 2: 'tag-success' }[s || 0] || 'tag-muted'
}

// ---- INC-64 截止时间（后端已做 409 硬拦截，这里让家长看得见并提前置灰） ----
function formatDeadline(d) {
  if (!d) return ''
  // 兼容后端返回 "2026-12-20T20:00:00" 与带空格两种格式，只展示到分钟
  return String(d).replace('T', ' ').slice(0, 16)
}
function isOverdue(h) {
  if (!h || !h.deadline) return false
  const ts = new Date(String(h.deadline).replace(' ', 'T')).getTime()
  if (Number.isNaN(ts)) return false
  return Date.now() > ts
}

// ---- 提交/修改作业 ----
const submitTarget = ref(null)
const submitContent = ref('')
const submitAttachmentUrl = ref('')
const submitAttachmentDisplayUrl = ref('')
const submitting = ref(false)

async function openSubmitDialog(h) {
  submitTarget.value = h
  submitContent.value = h.submissionContent || ''
  submitAttachmentUrl.value = ''
  submitAttachmentDisplayUrl.value = ''
  // 回填已提交附件的预览图（仅第一张）
  if (h.submissionAttachmentUrls) {
    try {
      const urls = JSON.parse(h.submissionAttachmentUrls)
      if (Array.isArray(urls) && urls.length > 0) {
        submitAttachmentUrl.value = urls[0]
        // 历史提交附件走家长专用端点，避免 file_asset 收紧后非上传人被 403 拦截
        const previewUrl = submissionAttachmentEndpoint(h.submissionId, 0) || urls[0]
        submitAttachmentDisplayUrl.value = await downloadProtectedFile(previewUrl).catch(() => '')
      }
    } catch (e) { /* 附件 JSON 损坏按空处理 */ }
  }
}

/** 家长作业提交附件的专用受保护地址（submissionId 缺失时返回空串，回退原始 URL） */
function submissionAttachmentEndpoint(submissionId, index) {
  if (!submissionId || !studentId.value) return ''
  return `/api/parent/students/${studentId.value}/homework-submissions/${submissionId}/attachments/${index}`
}

function chooseSubmissionImage() {
  uni.chooseImage({
    count: 1,
    success: async (result) => {
      try {
        submitAttachmentUrl.value = await uploadFile(result.tempFilePaths[0])
        submitAttachmentDisplayUrl.value = submitAttachmentUrl.value
          ? await downloadProtectedFile(submitAttachmentUrl.value).catch(() => '')
          : ''
        uni.showToast({ title: '附件上传成功', icon: 'success' })
      } catch (e) {
        if (!e || !e._handled) uni.showToast({ title: e.message || '附件上传失败', icon: 'none' })
      }
    }
  })
}

async function doSubmitHomework() {
  const h = submitTarget.value
  if (!h) return
  if (!submitContent.value && !submitAttachmentUrl.value) {
    return uni.showToast({ title: '请填写内容或上传附件', icon: 'none' })
  }
  submitting.value = true
  try {
    await api({
      url: `/api/parent/homeworks/${h.id}/submit`,
      method: 'POST',
      data: {
        studentId: studentId.value,
        content: submitContent.value || null,
        attachmentUrls: submitAttachmentUrl.value ? [submitAttachmentUrl.value] : null,
      }
    })
    uni.showToast({ title: h.submissionStatus === 1 ? '修改成功' : '提交成功', icon: 'success' })
    submitTarget.value = null
    await loadHomeworks()
  } catch (e) {
    if (!e || !e._handled) uni.showToast({ title: getErrorMessage(e, '提交失败'), icon: 'none' })
  } finally {
    submitting.value = false
  }
}

function onStudentChange(id) {
  studentId.value = id
  attendances.value = []
  homeworks.value = []
  attendanceLoaded.value = false
  homeworkLoaded.value = false
  attFilter.value = -1
  hwFilter.value = -1
  hwLessonId.value = ''
  lessonOptions.value = [{ id: '', label: '全部课次' }]
  loadData()
  loadStatusLogs()
}

function attStatus(s) { return { 1: '到课', 2: '迟到', 3: '请假', 4: '缺勤', 5: '已作废' }[s] || s }
function attTagClass(s) { return { 1: 'tag-success', 2: 'tag-warning', 3: 'tag-info', 4: 'tag-danger' }[s] || 'tag-muted' }

async function loadData() {
  if (!studentId.value) {
    attendanceLoaded.value = true
    homeworkLoaded.value = true
    return
  }
  const sid = studentId.value
  try {
    const [, lR] = await Promise.all([
      resetAttendances(),
      api({ url: `/api/parent/students/${sid}/learning-records` })
    ])
    attendanceLoaded.value = true
    if (sid !== studentId.value) return
    records.value = lR.data || []
    await loadHomeworks()
    await loadLessonOptions(sid)
  } catch (e) {
    // request.js 已对业务/HTTP 错误弹过提示（_handled），此处仅兜底未处理异常
    if (!e || !e._handled) uni.showToast({ title: getErrorMessage(e, '加载失败'), icon: 'none' })
  } finally {
    attendanceLoaded.value = true
  }
}

async function loadMoreAttendances() {
  if (tab.value !== 0 || !attendanceHasMore.value || attendanceLoading.value) return
  try {
    await loadMoreAttendancesPage()
  } catch (e) {
    if (!e || !e._handled) uni.showToast({ title: getErrorMessage(e, '加载失败'), icon: 'none' })
  }
}

async function loadHomeworks() {
  if (!studentId.value) {
    homeworkLoaded.value = true
    return
  }
  try {
    await resetHomeworks()
  } catch (e) {
    if (!e || !e._handled) uni.showToast({ title: getErrorMessage(e, '作业加载失败'), icon: 'none' })
  } finally {
    homeworkLoaded.value = true
  }
}

async function loadMoreHomeworks_() {
  if (tab.value !== 1 || !homeworkHasMore.value || homeworkLoading.value) return
  try {
    await loadMoreHomeworks()
  } catch (e) {
    if (!e || !e._handled) uni.showToast({ title: getErrorMessage(e, '作业加载失败'), icon: 'none' })
  }
}

/** 解析提交附件 JSON 数组并取受保护预览地址（优先走家长专用端点；解析失败/为空返回空数组） */
async function resolveSubmissionImages(json, submissionId) {
  if (!json) return []
  try {
    const urls = JSON.parse(json)
    if (!Array.isArray(urls)) return []
    return await Promise.all(urls.slice(0, 3).map((u, i) => {
      const target = submissionAttachmentEndpoint(submissionId, i) || u
      return downloadProtectedFile(target).catch(() => '')
    }))
  } catch (e) {
    return []
  }
}

onMounted(() => { loadData(); loadStatusLogs() })
onReachBottom(() => {
  if (tab.value === 0) loadMoreAttendances()
  else if (tab.value === 1) loadMoreHomeworks_()
})
const switcherRef = ref(null)
onShow(() => { switcherRef.value?.refresh?.() })
</script>

<style scoped>
@import '@/styles/content.css';

.comment-meta {
  display: flex;
  align-items: center;
  gap: 16rpx;
  margin-top: 8rpx;
}
.list-end {
  text-align: center;
  padding: 24rpx 0 40rpx;
  font-size: 22rpx;
  color: #B8ADA4;
}
.homework-image { width: 100%; height: 300rpx; margin: 16rpx 0; border-radius: 8rpx; }

/* 作业状态筛选 */
.hw-filter { display: flex; gap: 16rpx; padding: 8rpx 0 16rpx; }
.hw-filter-item {
  font-size: 26rpx; color: #8C7E74; padding: 8rpx 28rpx;
  border-radius: 999rpx; background: #F5F0ED;
}
.hw-filter-item.active { background: #0E7490; color: #FFF; }
.lesson-picker { min-width: 260rpx; text-align: center; }
.filter-hint {
  display: block;
  padding: 0 8rpx 12rpx;
  font-size: 21rpx;
  color: #B8ADA4;
}
.filter-hint.inline { padding: 8rpx 0 16rpx; margin-left: auto; }

/* 作业卡片 */
.hw-head { display: flex; align-items: flex-start; justify-content: space-between; gap: 16rpx; }
.hw-submit-btn { margin-top: 12rpx; font-size: 26rpx; }
.hw-deadline { display: block; margin-top: 8rpx; font-size: 24rpx; color: #8a94a6; }
.hw-deadline.overdue { color: #e04b4b; font-weight: 600; }
.btn-disabled { opacity: 0.55; }

/* 我的提交 */
.hw-submission {
  margin-top: 16rpx; padding: 16rpx; border-radius: 8rpx;
  background: #F7F7F7;
}
.hw-submission-label { font-size: 24rpx; color: #8C7E74; display: block; margin-bottom: 8rpx; }
.hw-submission-text { font-size: 26rpx; color: #333; line-height: 1.5; display: block; }

/* 已批改展示 */
.hw-review-box {
  margin-top: 16rpx; padding: 20rpx; border-radius: 8rpx;
  background: #E8F5E9; border-left: 6rpx solid #10B981;
}
.hw-review-score-row { display: flex; align-items: baseline; gap: 16rpx; }
.hw-review-score-label { font-size: 24rpx; color: #4d6b52; }
.hw-review-score { font-size: 40rpx; font-weight: 700; color: #10B981; }
.hw-review-comment { font-size: 26rpx; color: #444; margin-top: 8rpx; line-height: 1.5; display: block; }

/* 提交弹窗 */
.overlay {
  position: fixed; inset: 0; background: rgba(0,0,0,.4);
  display: flex; align-items: flex-end; justify-content: center; z-index: 999;
}
.submit-panel {
  width: 100%; max-height: 85vh; background: #FFF;
  border-radius: 24rpx 24rpx 0 0; overflow: hidden;
  display: flex; flex-direction: column;
}
.submit-header {
  display: flex; justify-content: space-between; align-items: center;
  padding: 32rpx 32rpx 8rpx;
}
.submit-title { font-size: 32rpx; font-weight: 700; color: #2D2A26; }
.submit-close { font-size: 40rpx; color: #C4B8AE; padding: 8rpx; }
.submit-body { padding: 0 32rpx; }
.submit-hw-label { font-size: 24rpx; color: #8C7E74; display: block; margin-top: 8rpx; }
.submit-hw-content { font-size: 28rpx; color: #333; line-height: 1.5; display: block; margin: 8rpx 0; }
.submit-textarea {
  width: 100%; min-height: 180rpx; margin-top: 16rpx;
  padding: 20rpx; box-sizing: border-box;
  border: 1rpx solid #E8E0DA; border-radius: 8rpx;
  font-size: 26rpx; color: #333;
}
.submit-upload-btn { margin-top: 16rpx; }
.submit-actions { padding: 24rpx 32rpx 48rpx; }
</style>
