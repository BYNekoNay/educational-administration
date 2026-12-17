<template>
  <view class="page-wrap">
    <StudentSwitcher ref="switcherRef" @change="onStudentChange" />
    <text class="page-title">在线报名</text>
    <text class="page-sub">浏览课程并选择合适的开班</text>

    <!-- 预约免费试听入口（V19） -->
    <view class="trial-banner" @click="openTrialDialog">
      <view class="trial-banner-body">
        <text class="trial-banner-title">预约免费试听</text>
        <text class="trial-banner-desc">先试听再报名，不满意随时取消</text>
      </view>
      <text class="trial-banner-go">立即预约 ›</text>
    </view>

    <text class="section-header">可报名课程</text>

    <view v-if="snapshotLoading" class="empty-state"><text>课程加载中...</text></view>
    <view v-else-if="snapshotLoadFailed" class="empty-state">
      <text>课程加载失败</text>
      <button class="retry-button" size="mini" @click="fetchEnrollmentSnapshot">重新加载</button>
    </view>
    <view v-else-if="!studentId" class="empty-state"><text>暂无关联学员</text></view>
    <view v-else-if="courses.length === 0" class="empty-state"><text>暂无可用课程</text></view>

    <view v-else class="cell-group">
      <view
        v-for="course in courses"
        :key="course.id"
        class="course-card"
        :class="{ 'course-card-active': expandedCourseId === course.id, 'course-card-enrolled': enrolledCourseIds.has(course.id) }"
      >
        <view class="cell" @click="toggleCourse(course)">
          <view class="cell-body">
            <view class="course-top">
              <view class="course-name-wrap">
                <view class="course-name-row">
                  <text class="course-name">{{ course.name }}</text>
                  <text v-if="enrolledCourseIds.has(course.id)" class="badge-enrolled">已报名</text>
                </view>
                <text v-if="expandedCourseId === course.id" class="expand-tip">点击收起</text>
              </view>
              <text class="course-price">¥{{ course.price }}</text>
            </view>
            <view class="course-meta">
              <text class="tag tag-info">{{ course.category }}</text>
              <text class="course-info">{{ course.totalLessons }}课时 · {{ course.lessonDuration }}分钟/节</text>
            </view>
            <view class="course-extra">
              <view class="ic ic-sm ic-target" style="margin-right:6rpx"></view><text class="extra-item">{{ getCategoryDesc(course.category) }}</text>
              <text class="extra-item" v-if="classCountMap[course.id] !== undefined">
                <view class="ic ic-sm ic-book" style="margin-right:6rpx"></view>{{ classCountMap[course.id] }} 个开班可选
              </text>
            </view>
          </view>
          <view class="cell-footer">
            <view class="cell-arrow" :class="{ 'cell-arrow-up': expandedCourseId === course.id }"></view>
          </view>
        </view>

        <!-- 展开：班级列表 -->
        <view v-if="expandedCourseId === course.id" class="class-list">
          <view v-if="!classList.length" class="class-loading"><text>暂无可报名班级</text></view>
          <view
            v-for="cls in classList"
            :key="cls.id"
            class="class-item"
            :class="{ 'class-item-full': isClassFull(cls), 'class-item-conflict': isClassConflict(cls) }"
            @click="selectClass(cls)"
          >
            <view class="class-row1">
              <text class="class-name">{{ cls.className }}</text>
              <text class="class-spots" :class="{ 'class-spots-full': isClassFull(cls), 'class-spots-conflict': isClassConflict(cls) }">
                {{ isClassConflict(cls) ? '时间冲突' : spotsText(cls) }}
              </text>
            </view>
            <view class="class-row2">
              <text class="class-meta"><view class="ic ic-sm ic-teacher"></view> {{ cls.teacherName }}</text>
              <text class="class-meta"><view class="ic ic-sm ic-clock"></view> {{ cls.scheduleSummary }}</text>
            </view>
            <!-- 教师卡片：仅在职且开启对外展示的教师 -->
            <view v-if="cls.teacherPublic" class="class-teacher" @click.stop="openTeacher(cls)">
              <image
                v-if="teacherAvatarMap[cls.teacherId]"
                :src="teacherAvatarMap[cls.teacherId]"
                class="class-teacher-avatar"
                mode="aspectFill"
              />
              <view v-else class="class-teacher-avatar class-teacher-avatar-empty">
                <text>{{ (cls.teacherName || '师').slice(0, 1) }}</text>
              </view>
              <view class="class-teacher-info">
                <text class="class-teacher-name">
                  {{ cls.teacherName }}<text v-if="cls.teacherYears != null" class="class-teacher-years"> · 教龄{{ cls.teacherYears }}年</text>
                </text>
                <text class="class-teacher-specialty">{{ cls.teacherSpecialties || '专业教师团队' }}</text>
              </view>
              <text class="class-teacher-link">介绍 ›</text>
            </view>
            <view class="class-row3">
              <text v-if="cls.startDate" class="class-start"><view class="ic ic-sm ic-calendar"></view> {{ formatDate(cls.startDate) }} 开课</text>
              <text v-if="isClassFull(cls)" class="class-full-tip">已满</text>
              <text v-else-if="isClassConflict(cls)" class="class-conflict-desc">{{ getConflictText(cls) }}</text>
              <!-- maxStudentCount=0 表示不限名额（后端 null→0），直接相减会显示负数 -->
              <text v-else class="class-remaining">{{ cls.maxStudentCount > 0 ? '剩 ' + (cls.maxStudentCount - cls.currentStudentCount) + ' 个名额' : '名额不限' }}</text>
            </view>
          </view>
        </view>
      </view>
    </view>

    <!-- 报名确认弹层 -->
    <view v-if="showSheet" class="action-sheet-mask" @click="closePopup"></view>
    <view v-if="showSheet" class="action-sheet">
      <view class="action-sheet-header">确认报名</view>
      <view class="sheet-body">
        <view class="sheet-info">
          <text class="sheet-label">学员</text>
          <text class="sheet-value">{{ studentName }}</text>
        </view>
        <view class="sheet-info">
          <text class="sheet-label">课程</text>
          <text class="sheet-value">{{ selectedCourse?.name }}</text>
        </view>
        <view class="sheet-info" v-if="selectedClass">
          <text class="sheet-label">班级</text>
          <text class="sheet-value">{{ selectedClass.className }}</text>
        </view>
        <view class="sheet-info" v-if="selectedClass">
          <text class="sheet-label">教师</text>
          <text class="sheet-value">{{ selectedClass.teacherName }}</text>
        </view>
        <!-- 教师公开档案卡片 -->
        <view v-if="selectedClass && selectedClass.teacherPublic" class="sheet-teacher" @click="openTeacher(selectedClass)">
          <image
            v-if="teacherAvatarMap[selectedClass.teacherId]"
            :src="teacherAvatarMap[selectedClass.teacherId]"
            class="sheet-teacher-avatar"
            mode="aspectFill"
          />
          <view v-else class="sheet-teacher-avatar sheet-teacher-avatar-empty">
            <text>{{ (selectedClass.teacherName || '师').slice(0, 1) }}</text>
          </view>
          <view class="sheet-teacher-info">
            <text class="sheet-teacher-name">
              {{ selectedClass.teacherName }}<text v-if="selectedClass.teacherYears != null" class="sheet-teacher-years"> · 教龄{{ selectedClass.teacherYears }}年</text>
            </text>
            <text class="sheet-teacher-specialty">{{ selectedClass.teacherSpecialties || '专业教师团队' }}</text>
            <text class="sheet-teacher-bio">{{ selectedClass.teacherBio || '暂无简介' }}</text>
          </view>
          <text class="sheet-teacher-link">完整介绍 ›</text>
        </view>
        <view class="sheet-info" v-if="selectedClass">
          <text class="sheet-label">课次</text>
          <text class="sheet-value">{{ selectedClass.scheduleSummary }}</text>
        </view>
        <view v-if="selectedClass && isClassConflict(selectedClass)" class="sheet-warning">
          <text class="sheet-warning-text"><view class="ic ic-sm ic-warning"></view> {{ getConflictText(selectedClass) }}，报名将被拦截</text>
        </view>
        <view class="sheet-info">
          <text class="sheet-label">课时/价格</text>
          <text class="sheet-value">{{ selectedCourse?.totalLessons }}节 · ¥{{ selectedCourse?.price }}</text>
        </view>
        <button class="btn-primary" @click="handleSubmit" :disabled="submitting">
          {{ submitting ? '提交中...' : '确认报名' }}
        </button>
      </view>
      <view class="action-sheet-cancel" @click="closePopup">取消</view>
    </view>
  </view>
    <!-- 试听预约弹窗（V19） -->
    <view v-if="trialDialogVisible" class="trial-overlay" @click="trialDialogVisible = false">
      <view class="trial-panel" @click.stop>
        <view class="trial-header">
          <text class="trial-title">预约免费试听</text>
          <text class="trial-close" @click="trialDialogVisible = false">×</text>
        </view>
        <scroll-view scroll-y class="trial-body">
          <text class="trial-label">试听课程</text>
          <picker :range="trialCourseNames" @change="onTrialCourseChange">
            <view class="trial-picker">
              <text :class="trialForm.courseId ? 'trial-picker-text' : 'trial-placeholder'">
                {{ trialCourseNames[trialForm.courseIndex] || '请选择课程' }}
              </text>
              <view class="picker-arrow"></view>
            </view>
          </picker>
          <text class="trial-label">学员姓名</text>
          <input v-model="trialForm.studentName" placeholder="请填写学员姓名" class="trial-input" maxlength="50" />
          <text class="trial-label">联系电话</text>
          <input v-model="trialForm.parentPhone" placeholder="留空则使用注册手机号" class="trial-input" type="number" maxlength="11" />
          <text class="trial-label">期望试听日期</text>
          <picker mode="date" :start="today" :value="trialForm.preferredDate" @change="onTrialDateChange">
            <view class="trial-picker">
              <text :class="trialForm.preferredDate ? 'trial-picker-text' : 'trial-placeholder'">
                {{ trialForm.preferredDate || '选择期望日期（可选）' }}
              </text>
              <view class="picker-arrow"></view>
            </view>
          </picker>
          <text class="trial-label">备注</text>
          <textarea v-model="trialForm.remark" placeholder="孩子年龄、意向时间等（选填）" class="trial-textarea" maxlength="255" />
          <text class="trial-tip">提交后教务将电话与您确认具体时间</text>
        </scroll-view>
        <view class="trial-actions">
          <button class="btn-primary" :disabled="trialSubmitting" @click="submitTrial">
            {{ trialSubmitting ? '提交中...' : '提交预约' }}
          </button>
        </view>
      </view>
    </view>
    <!-- 教师完整介绍 -->
    <view v-if="teacherDialogVisible" class="teacher-overlay" @click="closeTeacher">
      <view class="teacher-panel" @click.stop>
        <view class="teacher-panel-head">
          <image
            v-if="teacherPanelAvatar"
            :src="teacherPanelAvatar"
            class="teacher-panel-avatar"
            mode="aspectFill"
          />
          <view v-else class="teacher-panel-avatar teacher-panel-avatar-empty">
            <text>{{ (teacherPanel?.teacherName || '师').slice(0, 1) }}</text>
          </view>
          <view class="teacher-panel-title">
            <text class="teacher-panel-name">{{ teacherPanel?.teacherName }}</text>
            <text class="teacher-panel-sub">
              {{ teacherPanelYearsText }}
            </text>
          </view>
          <text class="teacher-panel-close" @click="closeTeacher">×</text>
        </view>
        <scroll-view scroll-y class="teacher-panel-body">
          <view class="tp-block">
            <text class="tp-label">擅长课程</text>
            <text class="tp-value">{{ teacherPanel?.teacherSpecialties || '暂未填写' }}</text>
          </view>
          <view class="tp-block">
            <text class="tp-label">学历</text>
            <text class="tp-value">{{ teacherPanel?.teacherEducation || '暂未填写' }}</text>
          </view>
          <view class="tp-block">
            <text class="tp-label">资质 / 证书</text>
            <text class="tp-value">{{ teacherPanel?.teacherQualification || '暂未填写' }}</text>
          </view>
          <view class="tp-block" v-if="teacherPanel?.teacherStyle">
            <text class="tp-label">教学风格</text>
            <text class="tp-value">{{ teacherPanel.teacherStyle }}</text>
          </view>
          <view class="tp-block" v-if="teacherPanel?.teacherHonors">
            <text class="tp-label">荣誉</text>
            <text class="tp-value">{{ teacherPanel.teacherHonors }}</text>
          </view>
          <view class="tp-block">
            <text class="tp-label">教师简介</text>
            <text class="tp-value tp-bio">{{ teacherPanel?.teacherBio || '暂未填写' }}</text>
          </view>
        </scroll-view>
      </view>
    </view>
</template>

<script setup>
import { ref, reactive, computed, onMounted } from 'vue'
import { onShow } from '@dcloudio/uni-app'
import { api, getCurrentStudentId, getMyStudents, downloadProtectedFile } from '@/utils/request'
import { getErrorMessage } from '@/utils/error'
import StudentSwitcher from '@/components/StudentSwitcher.vue'
import {
  createSnapshotRequestGuard,
  loadEnrollmentSnapshot,
} from './enrollment-snapshot'

const courses = ref([])
const classCountMap = ref({})      // courseId -> 开班数
const enrolledCourseIds = ref(new Set()) // 已报名的课程 ID 集合
const classesByCourseId = ref({})
const conflictsByCourseId = ref({})
const expandedCourseId = ref(null)
const classList = ref([])
const selectedCourse = ref(null)
const selectedClass = ref(null)
const submitting = ref(false)
const showSheet = ref(false)
const studentId = ref(getCurrentStudentId())
const studentName = ref('')
const snapshotVersionToken = ref('')
const snapshotExpiresAt = ref(null)
const snapshotLoading = ref(false)
const snapshotLoadFailed = ref(false)
const snapshotRequestGuard = createSnapshotRequestGuard()
/** classId → { className, conflictClassName, description } 时间冲突信息 */
const conflictMap = ref({})
/** teacherId → 本地临时头像路径（受保护文件需带 Token 下载） */
const teacherAvatarMap = reactive({})
const teacherDialogVisible = ref(false)
const teacherPanel = ref(null)
const teacherPanelAvatar = ref('')

const teacherPanelYearsText = computed(() => {
  const t = teacherPanel.value
  if (!t) return ''
  const parts = []
  if (t.teacherYears != null) parts.push(`教龄 ${t.teacherYears} 年`)
  if (t.teacherEducation) parts.push(t.teacherEducation)
  return parts.join(' · ') || '教师介绍'
})

const CATEGORY_DESC = {
  '美术': '培养绘画与审美能力，激发艺术创造力',
  '钢琴': '系统学习键盘演奏与乐理，提升音乐素养',
  '舞蹈': '塑造体态与节奏感，培养艺术表现力',
  '书法': '练习毛笔/硬笔书法，传承中华传统文化',
  '声乐': '训练发声技巧与歌曲演唱',
  '乐器': '器乐演奏入门到进阶',
}

function getCategoryDesc(cat) {
  return CATEGORY_DESC[cat] || '系统化教学，循序渐近提升专业能力'
}

function isClassFull(cls) {
  return cls.maxStudentCount > 0 && cls.currentStudentCount >= cls.maxStudentCount
}

/** 名额文案：maxStudentCount=0 为不限名额，不能渲染成 "3/0" */
function spotsText(cls) {
  return cls.maxStudentCount > 0 ? `${cls.currentStudentCount}/${cls.maxStudentCount}` : `${cls.currentStudentCount}人已报`
}

/** 班级是否与已报名班级有时间冲突 */
function isClassConflict(cls) {
  return !!conflictMap.value[cls.id]
}

/** 获取冲突描述文本 */
function getConflictText(cls) {
  const c = conflictMap.value[cls.id]
  return c ? `与[${c.conflictClassName}]时间冲突：${c.description}` : ''
}

function formatDate(d) {
  if (!d) return ''
  // 处理 "YYYY-MM-DD" 或 LocalDate 字符串
  return typeof d === 'string' ? d.substring(0, 10) : d
}

function onStudentChange(id) {
  studentId.value = id
  refreshStudentName()
  clearSnapshotState()
  fetchEnrollmentSnapshot()
}

// ==================== 试听预约（V19） ====================
const trialDialogVisible = ref(false)
const trialSubmitting = ref(false)
const trialForm = reactive({ courseIndex: 0, courseId: null, studentName: '', parentPhone: '', preferredDate: '', remark: '' })
const _trialNow = new Date()
const today = `${_trialNow.getFullYear()}-${String(_trialNow.getMonth() + 1).padStart(2, '0')}-${String(_trialNow.getDate()).padStart(2, '0')}`

const trialCourseNames = computed(() => courses.value.map(c => c.name || ('课程 #' + c.id)))

function syncTrialCourseSelection() {
  const list = courses.value || []
  if (!list.length) {
    trialForm.courseIndex = 0
    trialForm.courseId = null
    return
  }
  const found = list.findIndex(c => c.id === trialForm.courseId)
  const idx = found >= 0 ? found : 0
  trialForm.courseIndex = idx
  trialForm.courseId = list[idx].id
}

/** V53：打开试听弹窗时同步默认课程；未绑定学员/无快照课程时回退拉取公开课程列表 */
async function openTrialDialog() {
  trialDialogVisible.value = true
  if (!courses.value.length) {
    try {
      const r = await api({ url: '/api/parent/courses' })
      const arr = Array.isArray(r.data) ? r.data : []
      courses.value = arr.map(c => ({
        id: c.id,
        name: c.name || ('课程 #' + c.id),
      }))
    } catch (e) {
      if (!e || !e._handled) uni.showToast({ title: getErrorMessage(e, '课程加载失败'), icon: 'none' })
    }
  }
  syncTrialCourseSelection()
}

function onTrialCourseChange(e) {
  trialForm.courseIndex = Number(e.detail.value)
  const course = courses.value[trialForm.courseIndex]
  trialForm.courseId = course ? course.id : null
}

function onTrialDateChange(e) {
  trialForm.preferredDate = e.detail.value
}

async function submitTrial() {
  if (!trialForm.courseId) return uni.showToast({ title: '请选择试听课程', icon: 'none' })
  if (!trialForm.studentName.trim()) return uni.showToast({ title: '请填写学员姓名', icon: 'none' })
  trialSubmitting.value = true
  try {
    await api({
      url: '/api/parent/trials',
      method: 'POST',
      data: {
        courseId: trialForm.courseId,
        studentName: trialForm.studentName.trim(),
        parentPhone: trialForm.parentPhone.trim() || null,
        preferredDate: trialForm.preferredDate || null,
        remark: trialForm.remark.trim() || null,
      }
    })
    uni.showToast({ title: '预约成功，请留意教务来电', icon: 'success' })
    trialDialogVisible.value = false
    // 重置表单
    trialForm.courseIndex = 0
    trialForm.courseId = null
    trialForm.studentName = ''
    trialForm.parentPhone = ''
    trialForm.preferredDate = ''
    trialForm.remark = ''
  } catch (e) {
    if (!e || !e._handled) uni.showToast({ title: getErrorMessage(e, '预约失败'), icon: 'none' })
  } finally {
    trialSubmitting.value = false
  }
}

function refreshStudentName() {
  const all = getMyStudents()
  const s = all.find(x => (x.id || x.studentId) === studentId.value)
  studentName.value = s?.name || '未选择'
}

function clearSnapshotState() {
  courses.value = []
  classCountMap.value = {}
  enrolledCourseIds.value = new Set()
  classesByCourseId.value = {}
  conflictsByCourseId.value = {}
  snapshotVersionToken.value = ''
  snapshotExpiresAt.value = null
  expandedCourseId.value = null
  classList.value = []
  conflictMap.value = {}
  closePopup()
}

function applySnapshotState(state) {
  courses.value = state.courses
  classCountMap.value = state.classCountMap
  enrolledCourseIds.value = state.enrolledCourseIds
  classesByCourseId.value = state.classesByCourseId
  conflictsByCourseId.value = state.conflictsByCourseId
  snapshotVersionToken.value = state.versionToken
  snapshotExpiresAt.value = state.snapshotExpiresAt
  if (trialDialogVisible.value) syncTrialCourseSelection()
}

async function fetchEnrollmentSnapshot() {
  const sid = studentId.value
  clearSnapshotState()
  snapshotLoadFailed.value = false
  if (!sid) {
    snapshotRequestGuard.invalidate()
    snapshotLoading.value = false
    return
  }
  snapshotLoading.value = true

  const result = await loadEnrollmentSnapshot({
    studentId: sid,
    guard: snapshotRequestGuard,
    fetchSnapshot: currentStudentId => api({
      url: `/api/parent/enrollments/snapshot?studentId=${currentStudentId}`,
    }),
    getCurrentStudentId: () => studentId.value,
    onSuccess: state => applySnapshotState(state),
    onError: error => {
      snapshotLoadFailed.value = true
      if (!error || !error._handled) {
        uni.showToast({ title: '课程加载失败', icon: 'none' })
      }
    },
  })
  if (result.status !== 'stale') {
    snapshotLoading.value = false
  }
}

function toggleCourse(course) {
  if (enrolledCourseIds.value.has(course.id)) {
    uni.showToast({ title: '已报名该课程，请查看报名记录', icon: 'none' })
    return
  }
  if (expandedCourseId.value === course.id) {
    expandedCourseId.value = null
    classList.value = []
    return
  }
  expandedCourseId.value = course.id
  classList.value = classesByCourseId.value[course.id] || []
  conflictMap.value = conflictsByCourseId.value[course.id] || {}
  loadTeacherAvatars(classList.value)
}

/** 预取教师头像（仅公开教师）；失败时保留文字占位，不阻塞页面 */
function loadTeacherAvatars(list) {
  ;(list || []).forEach(cls => {
    if (!cls || !cls.teacherPublic || !cls.teacherAvatarUrl || cls.teacherId == null) return
    if (teacherAvatarMap[cls.teacherId]) return
    downloadProtectedFile(cls.teacherAvatarUrl)
      .then(path => {
        if (path) teacherAvatarMap[cls.teacherId] = path
      })
      .catch(() => {})
  })
}

async function openTeacher(cls) {
  if (!cls || !cls.teacherPublic) return
  teacherPanel.value = cls
  teacherPanelAvatar.value = teacherAvatarMap[cls.teacherId] || ''
  teacherDialogVisible.value = true
  if (!teacherPanelAvatar.value && cls.teacherAvatarUrl) {
    try {
      const path = await downloadProtectedFile(cls.teacherAvatarUrl)
      if (path) {
        teacherAvatarMap[cls.teacherId] = path
        teacherPanelAvatar.value = path
      }
    } catch {
      // 头像加载失败不影响文字介绍
    }
  }
}

function closeTeacher() {
  teacherDialogVisible.value = false
  teacherPanel.value = null
  teacherPanelAvatar.value = ''
}

function selectClass(cls) {
  if (isClassFull(cls)) {
    uni.showToast({ title: '该班级已满，请选择其他班级', icon: 'none' })
    return
  }
  if (isClassConflict(cls)) {
    uni.showToast({ title: getConflictText(cls), icon: 'none', duration: 3000 })
    return
  }
  selectedCourse.value = courses.value.find(c => c.id === expandedCourseId.value)
  selectedClass.value = cls
  showSheet.value = true
}

function closePopup() {
  selectedCourse.value = null
  selectedClass.value = null
  showSheet.value = false
}

async function handleSubmit() {
  if (!selectedCourse.value || !selectedClass.value) return
  if (!studentId.value) { uni.showToast({ title: '未找到学员', icon: 'none' }); return }
  const expiresAt = snapshotExpiresAt.value ? Date.parse(snapshotExpiresAt.value) : NaN
  if (!snapshotVersionToken.value || (Number.isFinite(expiresAt) && expiresAt <= Date.now())) {
    uni.showToast({ title: '报名信息已过期，正在刷新', icon: 'none' })
    await fetchEnrollmentSnapshot()
    return
  }
  const sid = studentId.value
  const snapshotVersion = snapshotVersionToken.value
  submitting.value = true
  try {
    await api({
      url: '/api/parent/enrollments',
      method: 'POST',
      header: { 'If-Match': snapshotVersion },
      data: {
        studentId: sid,
        courseId: selectedCourse.value.id,
        classId: selectedClass.value.id,
      },
    })
    uni.showToast({ title: '报名成功，等待审核', icon: 'success' })
    closePopup()
    await fetchEnrollmentSnapshot()
  } catch (e) {
    // api() 已对业务/网络错误弹过具体提示（_handled），此处仅兜底未处理异常
    if (!e || !e._handled) uni.showToast({ title: (e && e.message) || '报名失败', icon: 'none' })
    if (sid === studentId.value && /快照|刷新/.test(e?.message || '')) {
      await fetchEnrollmentSnapshot()
    }
  } finally {
    submitting.value = false
  }
}

onMounted(() => {
  refreshStudentName()
  fetchEnrollmentSnapshot()
})
const switcherRef = ref(null)
onShow(() => { switcherRef.value?.refresh?.() })
</script>

<style scoped>
@import '@/styles/content.css';

.course-card {
  background: #FFF;
  border-radius: 16rpx;
  margin: 0 24rpx 16rpx;
  overflow: hidden;
  box-shadow: 0 2rpx 12rpx rgba(45, 42, 38, 0.04);
  transition: all 0.2s;
}

.retry-button {
  margin-top: 20rpx;
  color: #0E7490;
  border-color: #0E7490;
  background: #FFF;
}
.course-card-enrolled {
  background: #F8FAF8;
  border: 2rpx solid #DFE6DF;
}
.course-card-enrolled .cell {
  opacity: 0.7;
  pointer-events: auto;  /* 允许点击展开但会被 toggleCourse 提示拦截 */
}
.course-card-active {
  box-shadow: 0 4rpx 20rpx rgba(14, 116, 144, 0.12);
}

.cell {
  display: flex;
  align-items: center;
  padding: 24rpx 28rpx;
}

.course-top {
  display: flex;
  justify-content: space-between;
  align-items: flex-start;
  margin-bottom: 12rpx;
}

.course-name-wrap {
  flex: 1;
  min-width: 0;
}

.course-name-row {
  display: flex;
  align-items: center;
  gap: 12rpx;
}

.course-name {
  font-size: 30rpx;
  font-weight: 600;
  color: #2D2A26;
  line-height: 1.4;
}

.badge-enrolled {
  font-size: 22rpx;
  font-weight: 600;
  color: #0E7490;
  background: #ECFEFF;
  padding: 4rpx 14rpx;
  border-radius: 8rpx;
  flex-shrink: 0;
  border: 1rpx solid #A5E2EB;
}

.expand-tip {
  display: block;
  font-size: 22rpx;
  color: #0E7490;
  margin-top: 4rpx;
}

.course-price {
  font-size: 36rpx;
  font-weight: 700;
  color: #FA5151;
  flex-shrink: 0;
  margin-left: 16rpx;
  line-height: 1.2;
}

.course-meta {
  display: flex;
  align-items: center;
  margin-bottom: 8rpx;
}

.course-info {
  font-size: 24rpx;
  color: #8C7E74;
  margin-left: 16rpx;
}

.course-extra {
  display: flex;
  flex-direction: column;
  gap: 4rpx;
  margin-top: 4rpx;
}

.extra-item {
  font-size: 24rpx;
  color: #4D4139;
  line-height: 1.5;
}

.cell-arrow {
  width: 16rpx;
  height: 16rpx;
  border-right: 3rpx solid #B5ADA5;
  border-bottom: 3rpx solid #B5ADA5;
  transform: rotate(45deg);
  margin-left: 16rpx;
  transition: transform 0.25s;
}

.cell-arrow-up {
  transform: rotate(-135deg);
}

.class-list {
  background: #FAF8F5;
  border-top: 1rpx solid #F0ECE8;
  padding: 16rpx 0 20rpx;
}

.class-loading {
  text-align: center;
  padding: 32rpx;
  color: #8C7E74;
  font-size: 26rpx;
}

.class-item {
  margin: 0 20rpx 12rpx;
  padding: 20rpx 24rpx;
  background: #FFF;
  border-radius: 12rpx;
  border: 2rpx solid transparent;
  transition: all 0.2s;
}

.class-item:active:not(.class-item-full) {
  border-color: #0E7490;
  background: #ECFEFF;
}

.class-item-full {
  opacity: 0.5;
  pointer-events: none;
}

.class-row1 {
  display: flex;
  justify-content: space-between;
  align-items: center;
  margin-bottom: 12rpx;
}

.class-name {
  font-size: 28rpx;
  font-weight: 600;
  color: #2D2A26;
  flex: 1;
}

.class-spots {
  font-size: 24rpx;
  font-weight: 600;
  color: #0E7490;
  background: #ECFEFF;
  padding: 4rpx 12rpx;
  border-radius: 8rpx;
}

.class-spots-full {
  color: #999;
  background: #F0F0F0;
}

.class-row2 {
  display: flex;
  gap: 24rpx;
  margin-bottom: 8rpx;
  flex-wrap: wrap;
}

.class-meta {
  font-size: 24rpx;
  color: #4D4139;
}

.class-row3 {
  display: flex;
  justify-content: space-between;
  align-items: center;
  margin-top: 4rpx;
}

.class-start {
  font-size: 22rpx;
  color: #8C7E74;
}

.class-remaining {
  font-size: 22rpx;
  color: #FA5151;
  font-weight: 500;
}

.class-full-tip {
  font-size: 22rpx;
  color: #999;
}

/* ====== 时间冲突标记样式 ====== */
.class-item-conflict {
  opacity: 0.65;
  background: #FFF5F5;
  border: 2rpx solid #FECACA;
}

.class-item-conflict:active {
  border-color: #EF4444;
  background: #FEF2F2;
}

.class-spots-conflict {
  color: #DC2626;
  background: #FEE2E2;
  border: 1rpx solid #FECACA;
}

.class-conflict-desc {
  font-size: 22rpx;
  color: #DC2626;
  line-height: 1.5;
  flex: 1;
  margin-right: 8rpx;
}

.sheet-body {
  background: #FFF;
  padding: 32rpx;
}

.sheet-info {
  display: flex;
  justify-content: space-between;
  align-items: center;
  margin-bottom: 16rpx;
  padding-bottom: 16rpx;
  border-bottom: 1rpx solid #F0ECE8;
}

.sheet-info:last-of-type {
  border-bottom: none;
}

.sheet-warning {
  margin-bottom: 16rpx;
  padding: 16rpx 24rpx;
  background: #FEF2F2;
  border: 2rpx solid #FECACA;
  border-radius: 12rpx;
}

.sheet-warning-text {
  font-size: 24rpx;
  color: #DC2626;
  line-height: 1.6;
}

.sheet-label {
  font-size: 28rpx;
  color: #8C7E74;
  flex-shrink: 0;
}

.sheet-value {
  font-size: 28rpx;
  color: #2D2A26;
  font-weight: 500;
  text-align: right;
  margin-left: 16rpx;
}

/* 试听预约横幅（V19） */
.trial-banner {
  display: flex;
  justify-content: space-between;
  align-items: center;
  margin: 16rpx 0;
  padding: 24rpx 32rpx;
  background: linear-gradient(135deg, #0E7490, #06B6D4);
  border-radius: 16rpx;
  box-shadow: 0 4rpx 16rpx rgba(14, 116, 144, 0.18);
}
.trial-banner-body { display: flex; flex-direction: column; }
.trial-banner-title { font-size: 30rpx; font-weight: 700; color: #FFF; }
.trial-banner-desc { font-size: 22rpx; color: rgba(255,255,255,.8); margin-top: 4rpx; }
.trial-banner-go { font-size: 26rpx; color: #FFF; font-weight: 600; }

/* 试听预约弹窗 */
.trial-overlay {
  position: fixed; inset: 0; background: rgba(0,0,0,.4);
  display: flex; align-items: flex-end; justify-content: center; z-index: 999;
}
.trial-panel {
  width: 100%; max-height: 85vh; background: #FFF;
  border-radius: 24rpx 24rpx 0 0; overflow: hidden;
  display: flex; flex-direction: column;
}
.trial-header { display: flex; justify-content: space-between; align-items: center; padding: 32rpx 32rpx 8rpx; }
.trial-title { font-size: 32rpx; font-weight: 700; color: #2D2A26; }
.trial-close { font-size: 40rpx; color: #C4B8AE; padding: 8rpx; }
.trial-body { padding: 0 32rpx; }
.trial-label { font-size: 24rpx; color: #8C7E74; display: block; margin: 20rpx 0 8rpx; }
.trial-picker {
  display: flex; justify-content: space-between; align-items: center;
  padding: 16rpx 20rpx; border: 1rpx solid #E8E0DA; border-radius: 8rpx;
}
.trial-picker-text { font-size: 26rpx; color: #333; }
.trial-placeholder { font-size: 26rpx; color: #C4B8AE; }
.trial-input {
  width: 100%; padding: 16rpx 20rpx; box-sizing: border-box;
  border: 1rpx solid #E8E0DA; border-radius: 8rpx; font-size: 26rpx; color: #333;
}
.trial-textarea {
  width: 100%; min-height: 140rpx; padding: 16rpx 20rpx; box-sizing: border-box;
  border: 1rpx solid #E8E0DA; border-radius: 8rpx; font-size: 26rpx; color: #333;
}
.trial-tip { font-size: 22rpx; color: #C4B8AE; display: block; margin-top: 12rpx; }
.trial-actions { padding: 24rpx 32rpx 48rpx; }

/* ====== 教师公开档案 ====== */
.class-teacher {
  display: flex;
  align-items: center;
  margin-top: 12rpx;
  padding: 14rpx 16rpx;
  background: #F7FAFB;
  border: 1rpx solid #E3EEF1;
  border-radius: 12rpx;
}

.class-teacher-avatar {
  width: 64rpx;
  height: 64rpx;
  border-radius: 50%;
  flex-shrink: 0;
  background: #DCEFF3;
}

.class-teacher-avatar-empty,
.sheet-teacher-avatar-empty,
.teacher-panel-avatar-empty {
  display: flex;
  align-items: center;
  justify-content: center;
  color: #0E7490;
  font-size: 26rpx;
  font-weight: 600;
}

.class-teacher-info {
  flex: 1;
  min-width: 0;
  margin-left: 14rpx;
  display: flex;
  flex-direction: column;
}

.class-teacher-name {
  font-size: 26rpx;
  color: #2D2A26;
  font-weight: 600;
}

.class-teacher-years {
  font-size: 22rpx;
  color: #8C7E74;
  font-weight: 400;
}

.class-teacher-specialty {
  font-size: 22rpx;
  color: #8C7E74;
  margin-top: 2rpx;
  overflow: hidden;
  white-space: nowrap;
  text-overflow: ellipsis;
}

.class-teacher-link {
  font-size: 22rpx;
  color: #0E7490;
  flex-shrink: 0;
  margin-left: 8rpx;
}

.sheet-teacher {
  display: flex;
  align-items: flex-start;
  margin: 4rpx 0 16rpx;
  padding: 20rpx;
  background: #F7FAFB;
  border: 1rpx solid #E3EEF1;
  border-radius: 12rpx;
}

.sheet-teacher-avatar {
  width: 88rpx;
  height: 88rpx;
  border-radius: 50%;
  flex-shrink: 0;
  background: #DCEFF3;
}

.sheet-teacher-info {
  flex: 1;
  min-width: 0;
  margin-left: 16rpx;
  display: flex;
  flex-direction: column;
}

.sheet-teacher-name {
  font-size: 28rpx;
  color: #2D2A26;
  font-weight: 600;
}

.sheet-teacher-years {
  font-size: 22rpx;
  color: #8C7E74;
  font-weight: 400;
}

.sheet-teacher-specialty {
  font-size: 22rpx;
  color: #0E7490;
  margin-top: 4rpx;
}

.sheet-teacher-bio {
  font-size: 22rpx;
  color: #8C7E74;
  margin-top: 4rpx;
  overflow: hidden;
  display: -webkit-box;
  -webkit-line-clamp: 2;
  -webkit-box-orient: vertical;
}

.sheet-teacher-link {
  font-size: 22rpx;
  color: #0E7490;
  flex-shrink: 0;
  margin-left: 8rpx;
  align-self: center;
}

.teacher-overlay {
  position: fixed;
  inset: 0;
  background: rgba(0, 0, 0, 0.45);
  display: flex;
  align-items: flex-end;
  justify-content: center;
  z-index: 1000;
}

.teacher-panel {
  width: 100%;
  max-height: 82vh;
  background: #FFF;
  border-radius: 24rpx 24rpx 0 0;
  overflow: hidden;
  display: flex;
  flex-direction: column;
}

.teacher-panel-head {
  display: flex;
  align-items: center;
  padding: 32rpx 32rpx 20rpx;
  border-bottom: 1rpx solid #F0ECE8;
}

.teacher-panel-avatar {
  width: 104rpx;
  height: 104rpx;
  border-radius: 50%;
  flex-shrink: 0;
  background: #DCEFF3;
}

.teacher-panel-title {
  flex: 1;
  min-width: 0;
  margin-left: 20rpx;
  display: flex;
  flex-direction: column;
}

.teacher-panel-name {
  font-size: 34rpx;
  font-weight: 700;
  color: #2D2A26;
}

.teacher-panel-sub {
  font-size: 24rpx;
  color: #8C7E74;
  margin-top: 6rpx;
}

.teacher-panel-close {
  font-size: 44rpx;
  color: #C4B8AE;
  padding: 0 8rpx;
  line-height: 1;
}

.teacher-panel-body {
  padding: 8rpx 32rpx 48rpx;
  box-sizing: border-box;
}

.tp-block {
  padding: 18rpx 0;
  border-bottom: 1rpx solid #F5F1ED;
}

.tp-block:last-child {
  border-bottom: none;
}

.tp-label {
  display: block;
  font-size: 22rpx;
  color: #8C7E74;
  margin-bottom: 6rpx;
}

.tp-value {
  display: block;
  font-size: 27rpx;
  color: #2D2A26;
  line-height: 1.7;
}

.tp-bio {
  white-space: pre-wrap;
}
</style>
