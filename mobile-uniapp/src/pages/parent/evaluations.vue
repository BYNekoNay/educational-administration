<template>
  <view class="page-wrap">
    <StudentSwitcher ref="switcherRef" @change="onStudentChange" />
    <text class="page-title">课程评价</text>
    <text class="page-sub">对已结课课次或课程/教师进行评分</text>

    <view class="tab-bar">
      <view v-for="(tab, idx) in tabs" :key="idx" class="tab-item"
        :class="{ active: activeTab === idx }" @click="switchTab(idx)">{{ tab }}</view>
    </view>

    <view v-if="loading" class="empty-state"><text>加载中...</text></view>

    <!-- 待评价课次 -->
    <view v-else-if="activeTab === 0">
      <view v-if="pending.length === 0" class="empty-state">
        <text>暂无可评价课次</text>
        <text class="empty-tip">已结课且未评价的课次会出现在这里</text>
      </view>
      <view v-for="l in pending" :key="l.lessonId" class="eval-card">
        <view class="eval-card-top">
          <text class="eval-title">{{ l.courseName || l.className }}</text>
          <text class="eval-date">{{ l.lessonDate }} {{ (l.startTime || '').slice(0, 5) }}</text>
        </view>
        <view class="eval-meta">
          <text>{{ l.className }}</text>
          <text>教师：{{ l.teacherName || '-' }}</text>
        </view>
        <button class="btn-eval" @click="openEval({ type: 1, lessonId: l.lessonId, title: l.courseName || l.className })">去评价</button>
      </view>
    </view>

    <!-- 课程/教师评价 -->
    <view v-else-if="activeTab === 1">
      <view v-if="options.length === 0" class="empty-state">
        <text>暂无可评价课程</text>
        <text class="empty-tip">在班课程会出现在这里</text>
      </view>
      <view v-for="o in options" :key="`${o.courseId}-${o.teacherId}`" class="eval-card">
        <view class="eval-card-top">
          <text class="eval-title">{{ o.courseName }}</text>
          <text class="eval-date">{{ o.className }}</text>
        </view>
        <view class="eval-meta"><text>教师：{{ o.teacherName || '-' }}</text></view>
        <button class="btn-eval"
          @click="openEval({ type: 2, courseId: o.courseId, teacherId: o.teacherId, title: o.courseName })">评价课程/教师</button>
      </view>
    </view>

    <!-- 我的评价 -->
    <view v-else>
      <view v-if="mine.length === 0" class="empty-state"><text>暂无评价记录</text></view>
      <view v-for="e in mine" :key="e.id" class="eval-card">
        <view class="eval-card-top">
          <text class="eval-title">{{ e.courseName || '-' }}<text v-if="e.teacherName"> · {{ e.teacherName }}</text></text>
          <text class="eval-stars">{{ starText(e.rating) }}</text>
        </view>
        <text class="eval-content">{{ e.content || '（未填写文字评价）' }}</text>
        <view v-if="e.reply" class="eval-reply">
          <text class="eval-reply-label">机构回复</text>
          <text class="eval-reply-text">{{ e.reply }}</text>
        </view>
        <!-- INC-58：机构未回复前可修改自己的评价 -->
        <button v-if="!e.reply" class="btn-eval" @click="openEdit(e)">修改评价</button>
      </view>
    </view>

    <!-- 评价弹窗 -->
    <view v-if="evalVisible" class="dialog-mask" @click="evalVisible = false">
      <view class="dialog" @click.stop>
        <text class="dialog-title">{{ evalTarget?.title }}</text>
        <text class="dialog-sub">请选择评分（1-5 星）</text>
        <view class="stars">
          <text v-for="i in 5" :key="i" class="star" :class="{ active: i <= rating }" @click="rating = i">★</text>
        </view>
        <textarea v-model="content" class="eval-input" maxlength="500" placeholder="说说你的上课感受（选填）" />
        <view class="dialog-actions">
          <button class="btn-cancel" @click="evalVisible = false">取消</button>
          <button class="btn-confirm" :loading="submitting" :disabled="submitting" @click="submitEval">{{ editId ? '保存修改' : '提交评价' }}</button>
        </view>
      </view>
    </view>
  </view>
</template>

<script setup>
import { ref, onMounted } from 'vue'
import { onShow } from '@dcloudio/uni-app'
import { api, getCurrentStudentId } from '@/utils/request'
import { getErrorMessage } from '@/utils/error'
import StudentSwitcher from '@/components/StudentSwitcher.vue'

const tabs = ['待评价课次', '课程/教师', '我的评价']
const activeTab = ref(0)
const studentId = ref(getCurrentStudentId())
const loading = ref(false)
const pending = ref([])
const options = ref([])
const mine = ref([])
const evalVisible = ref(false)
const evalTarget = ref(null)
const rating = ref(5)
const content = ref('')
const submitting = ref(false)
const editId = ref(null)

function starText(r) {
  const n = Number(r) || 0
  return '★'.repeat(n) + '☆'.repeat(Math.max(0, 5 - n))
}

function onStudentChange(id) {
  studentId.value = id
  pending.value = []
  options.value = []
  mine.value = []
  loadAll()
}

function switchTab(idx) {
  activeTab.value = idx
  if (idx === 0) loadPending()
  else if (idx === 1) loadOptions()
  else loadMine()
}

// 请求序号：快速连切孩子时，慢响应不得覆盖当前孩子的数据
let loadSeq = 0

async function loadAll() {
  if (!studentId.value) {
    uni.showToast({ title: '未找到学员', icon: 'none' })
    return
  }
  loadSeq += 1
  loading.value = true
  try {
    await Promise.all([loadPending(), loadOptions(), loadMine()])
  } finally {
    loading.value = false
  }
}

async function loadPending() {
  const sid = studentId.value
  if (!sid) return
  const seq = loadSeq
  try {
    const res = await api({ url: `/api/parent/evaluations/evaluable-lessons?studentId=${sid}` })
    if (seq !== loadSeq || sid !== studentId.value) return
    pending.value = res.data || []
  } catch { if (seq === loadSeq && sid === studentId.value) pending.value = [] }
}

async function loadOptions() {
  const sid = studentId.value
  if (!sid) return
  const seq = loadSeq
  try {
    const res = await api({ url: `/api/parent/evaluations/course-options?studentId=${sid}` })
    if (seq !== loadSeq || sid !== studentId.value) return
    options.value = res.data || []
  } catch { if (seq === loadSeq && sid === studentId.value) options.value = [] }
}

async function loadMine() {
  const sid = studentId.value
  if (!sid) return
  const seq = loadSeq
  try {
    const res = await api({ url: `/api/parent/evaluations?studentId=${sid}` })
    if (seq !== loadSeq || sid !== studentId.value) return
    mine.value = res.data || []
  } catch { if (seq === loadSeq && sid === studentId.value) mine.value = [] }
}

function openEval(target) {
  evalTarget.value = target
  editId.value = null
  rating.value = 5
  content.value = ''
  evalVisible.value = true
}

// INC-58：修改已有评价，回填原评分/内容
function openEdit(e) {
  evalTarget.value = { title: e.courseName || '评价' }
  editId.value = e.id
  rating.value = Number(e.rating) || 5
  content.value = e.content || ''
  evalVisible.value = true
}

async function submitEval() {
  if (submitting.value) return
  if (!rating.value || rating.value < 1 || rating.value > 5) {
    uni.showToast({ title: '请选择评分', icon: 'none' })
    return
  }
  submitting.value = true
  try {
    if (editId.value) {
      // INC-58：修改既有评价
      await api({
        url: `/api/parent/evaluations/${editId.value}`,
        method: 'PUT',
        data: { rating: rating.value, content: content.value.trim() }
      })
      uni.showToast({ title: '评价已更新', icon: 'success' })
    } else {
      await api({
        url: '/api/parent/evaluations',
        method: 'POST',
        data: {
          evaluationType: evalTarget.value.type,
          studentId: studentId.value,
          lessonId: evalTarget.value.lessonId || null,
          courseId: evalTarget.value.courseId || null,
          teacherId: evalTarget.value.teacherId || null,
          rating: rating.value,
          content: content.value.trim()
        }
      })
      uni.showToast({ title: '评价已提交', icon: 'success' })
    }
    evalVisible.value = false
    editId.value = null
    await loadAll()
  } catch (e) {
    if (!e || !e._handled) uni.showToast({ title: getErrorMessage(e, '提交失败'), icon: 'none' })
  } finally {
    submitting.value = false
  }
}

onMounted(loadAll)
const switcherRef = ref(null)
onShow(() => { switcherRef.value?.refresh?.() })
</script>

<style scoped>
@import '@/styles/content.css';

.tab-bar {
  display: flex;
  gap: 12rpx;
  padding: 0 24rpx 20rpx;
}
.tab-item {
  flex: 1;
  text-align: center;
  font-size: 24rpx;
  color: #8C7E74;
  padding: 14rpx 0;
  background: #FFF;
  border-radius: 30rpx;
}
.tab-item.active {
  background: #0E7490;
  color: #FFF;
  font-weight: 600;
}
.eval-card {
  background: #FFF;
  border-radius: 16rpx;
  margin: 0 24rpx 16rpx;
  padding: 24rpx 28rpx;
  box-shadow: 0 2rpx 12rpx rgba(45, 42, 38, 0.04);
}
.eval-card-top {
  display: flex;
  justify-content: space-between;
  align-items: center;
  gap: 12rpx;
}
.eval-title { font-size: 28rpx; font-weight: 600; color: #2D2A26; flex: 1; }
.eval-date { font-size: 22rpx; color: #8C7E74; flex-shrink: 0; }
.eval-meta {
  display: flex;
  gap: 24rpx;
  font-size: 24rpx;
  color: #8C7E74;
  margin-top: 10rpx;
}
.eval-stars { font-size: 26rpx; color: #F59E0B; letter-spacing: 2rpx; }
.eval-content { display: block; font-size: 25rpx; color: #4D4139; margin-top: 12rpx; line-height: 1.6; }
.eval-reply {
  margin-top: 14rpx;
  background: #FAF8F5;
  border-radius: 12rpx;
  padding: 12rpx 16rpx;
}
.eval-reply-label { font-size: 22rpx; color: #0E7490; margin-right: 10rpx; }
.eval-reply-text { font-size: 24rpx; color: #4D4139; }
.btn-eval {
  margin-top: 16rpx;
  height: 64rpx;
  line-height: 64rpx;
  font-size: 26rpx;
  border-radius: 32rpx;
  background: #ECFEFF;
  color: #0E7490;
}
.empty-state { text-align: center; padding: 80rpx 0; }
.empty-tip { display: block; font-size: 24rpx; color: #8C7E74; margin-top: 12rpx; }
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
.dialog-title { display: block; font-size: 30rpx; font-weight: 700; color: #2D2A26; }
.dialog-sub { display: block; font-size: 24rpx; color: #8C7E74; margin: 8rpx 0 16rpx; }
.stars { display: flex; gap: 18rpx; padding: 10rpx 0 20rpx; }
.star { font-size: 56rpx; color: #E5DDD6; line-height: 1; }
.star.active { color: #F59E0B; }
.eval-input {
  width: 100%;
  height: 180rpx;
  background: #FAF8F5;
  border-radius: 12rpx;
  padding: 16rpx;
  box-sizing: border-box;
  font-size: 26rpx;
}
.dialog-actions { display: flex; gap: 20rpx; margin-top: 24rpx; }
.btn-cancel, .btn-confirm {
  flex: 1;
  height: 76rpx;
  line-height: 76rpx;
  border-radius: 12rpx;
  font-size: 28rpx;
}
.btn-cancel { background: #F3EEE9; color: #4D4139; }
.btn-confirm { background: #0E7490; color: #FFF; }
</style>
