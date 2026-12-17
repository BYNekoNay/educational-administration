<template>
  <view class="page-wrap">
    <text class="page-title">成长报告</text>
    <text class="page-sub">生成阶段统计、填写总评并发布给家长</text>

    <!-- 选择学员与周期 -->
    <view class="form-card">
      <text class="form-label">学员</text>
      <picker mode="selector" :range="studentLabels" :value="studentIndex" @change="onStudentChange">
        <view class="picker-field">{{ studentLabels[studentIndex] || '请选择学员' }}</view>
      </picker>

      <text class="form-label">周期类型</text>
      <view class="type-tabs">
        <text :class="['type-tab', { active: periodType === 1 }]" @click="setPeriodType(1)">月度</text>
        <text :class="['type-tab', { active: periodType === 2 }]" @click="setPeriodType(2)">学期</text>
      </view>

      <view class="date-row">
        <picker mode="date" :value="periodStart" @change="e => periodStart = e.detail.value">
          <view class="picker-field date-field">{{ periodStart || '开始日期' }}</view>
        </picker>
        <text class="date-sep">至</text>
        <picker mode="date" :value="periodEnd" @change="e => periodEnd = e.detail.value">
          <view class="picker-field date-field">{{ periodEnd || '结束日期' }}</view>
        </picker>
      </view>

      <button class="btn-primary generate-btn" :disabled="busy" @click="generate">
        {{ busy ? '处理中...' : '生成 / 重算报告' }}
      </button>
      <button class="btn-secondary batch-btn" :disabled="busy" @click="openBatch">批量生成报告</button>
    </view>

    <!-- 当前报告 -->
    <view v-if="report" class="form-card">
      <view class="report-head">
        <text class="report-title">{{ periodText(report) }}</text>
        <text class="tag" :class="report.status === 2 ? 'tag-success' : 'tag-warning'">
          {{ report.status === 2 ? '已发布' : '草稿' }}
        </text>
      </view>
      <text class="report-meta">统计版本 v{{ report.version }} · {{ report.className || '' }}</text>

      <view class="stat-grid">
        <view class="stat-item">
          <text class="stat-value">{{ attRate() }}%</text>
          <text class="stat-label">出勤率</text>
        </view>
        <view class="stat-item">
          <text class="stat-value">{{ stat('lessonConsumed', 0) }}</text>
          <text class="stat-label">实消课时</text>
        </view>
        <view class="stat-item">
          <text class="stat-value">{{ stat('certificateCount', 0) }}</text>
          <text class="stat-label">考级证书</text>
        </view>
        <view class="stat-item">
          <text class="stat-value">{{ homework().submitted || 0 }}</text>
          <text class="stat-label">作业提交</text>
        </view>
      </view>

      <view class="score-box">
        <view class="score-row">
          <text class="score-label">数字评分</text>
          <text class="score-value">{{ homework().numericAvg || 0 }} 分（{{ homework().numericCount || 0 }} 次）</text>
        </view>
        <view class="score-row">
          <text class="score-label">等级折算</text>
          <text class="score-value">{{ homework().gradeAvg || 0 }} 分（{{ homework().gradeCount || 0 }} 次）</text>
        </view>
        <text class="score-note">{{ homework().gradeNote || '等级折算，仅供参考' }}</text>
        <view class="score-row">
          <text class="score-label">分类计数</text>
          <text class="score-value">
            数字 {{ homework().numericCount || 0 }} / 等级 {{ homework().gradeCount || 0 }}
            / 文字 {{ homework().otherCount || 0 }} / 未评分 {{ homework().ungradedCount || 0 }}
          </text>
        </view>
        <view v-if="distributionText()" class="score-row">
          <text class="score-label">等级分布</text>
          <text class="score-value">{{ distributionText() }}</text>
        </view>
      </view>

      <view v-if="tags().length" class="tag-row">
        <text v-for="t in tags()" :key="t" class="tag tag-primary">#{{ t }}</text>
      </view>

      <text class="form-label">教师总评</text>
      <view class="template-row">
        <text class="template-label">评语模板</text>
        <view class="template-chips">
          <text
            v-for="t in commentTemplates"
            :key="t.label"
            class="template-chip"
            @click="applyCommentTemplate(t)"
          >{{ t.label }}</text>
        </view>
      </view>
      <button class="btn-secondary draft-btn" :disabled="busy" @click="generateDraft">
        按统计生成初稿
      </button>
      <view v-if="draftRules.length" class="draft-rules">
        <text class="draft-rules-title">命中规则</text>
        <text v-for="(r, i) in draftRules" :key="i" class="draft-rule">{{ r.sentence }}</text>
      </view>
      <textarea
        v-model="comment"
        class="comment-textarea"
        maxlength="1000"
        placeholder="写下本阶段的整体评价与下阶段建议..."
      />
      <button class="btn-secondary save-btn" :disabled="busy" @click="saveComment">保存总评</button>

      <view class="action-row">
        <button class="btn-secondary" :disabled="busy || report.status === 2" @click="regenerate">重新生成统计</button>
        <button v-if="report.status === 2" class="btn-secondary" :disabled="busy" @click="openRevoke">撤回发布</button>
        <button v-else class="btn-primary" :disabled="busy" @click="publish">发布给家长</button>
      </view>
      <text v-if="report.status === 2" class="publish-hint">
        报告已发布；如需重新统计，请先「撤回发布」并填写原因。撤回后家长端将不可见，重新生成或确认后需再次发布。
      </text>
    </view>

    <!-- 该学员的历史报告 -->
    <text class="section-title">历史报告</text>
    <view v-if="reports.length === 0" class="empty-state"><text>暂无报告</text></view>
    <view v-else>
      <view v-for="r in reports" :key="r.id" class="history-item" @click="selectReport(r)">
        <view class="history-main">
          <text class="history-title">{{ periodText(r) }}</text>
          <text class="history-meta">v{{ r.version }} · {{ fmtTime(r.publishedAt) || '未发布' }}</text>
        </view>
        <text class="tag" :class="r.status === 2 ? 'tag-success' : 'tag-warning'">
          {{ r.status === 2 ? '已发布' : '草稿' }}
        </text>
      </view>
    </view>

    <!-- 批量生成弹层：复用后端 POST /api/teacher/growth-reports/batch-generate -->
    <view v-if="batchVisible" class="overlay" @click="closeBatch">
      <view class="batch-panel" @click.stop>
        <view class="batch-header">
          <text class="batch-title">批量生成成长报告</text>
          <text class="batch-close" @click="closeBatch">×</text>
        </view>
        <scroll-view scroll-y class="batch-body">
          <view class="batch-period">
            <text>{{ periodType === 2 ? '学期' : '月度' }}：{{ periodStart }} ~ {{ periodEnd }}</text>
            <text class="batch-period-tip">周期沿用上方设置，可关闭弹层调整</text>
          </view>

          <view class="batch-select-head">
            <text class="form-label">选择学员（已选 {{ selectedIds.length }}/{{ students.length }}）</text>
            <view class="select-actions">
              <text class="select-link" @click="selectAll">全选</text>
              <text class="select-link" @click="clearSelected">清空</text>
            </view>
          </view>
          <view
            v-for="(s, i) in students"
            :key="s.studentId"
            class="batch-student"
            @click="toggleStudent(s.studentId)"
          >
            <view class="check-box" :class="{ checked: selectedIds.includes(s.studentId) }">
              <text v-if="selectedIds.includes(s.studentId)">✓</text>
            </view>
            <text class="batch-student-name">{{ studentLabels[i] }}</text>
          </view>

          <text class="form-label">评语模板（可选，写入总评）</text>
          <view class="template-chips">
            <text
              v-for="t in commentTemplates"
              :key="'b' + t.label"
              class="template-chip"
              :class="{ active: batchTemplate === t.text }"
              @click="batchTemplate = t.text"
            >{{ t.label }}</text>
          </view>
          <textarea
            v-model="batchTemplate"
            class="comment-textarea"
            maxlength="1000"
            placeholder="可选：批量写入的统一评语..."
          />

          <view v-if="batchResult" class="batch-result">
            <text class="batch-result-text">成功 {{ batchResult.successCount }} 条，失败 {{ batchResult.failCount }} 条</text>
            <text
              v-for="(f, i) in (batchResult.failures || [])"
              :key="i"
              class="batch-fail"
            >学员 {{ f.id }}：{{ f.message }}</text>
          </view>
        </scroll-view>
        <view class="batch-actions">
          <button class="btn-secondary" :disabled="batchSubmitting" @click="closeBatch">取消</button>
          <button class="btn-primary" :disabled="batchSubmitting" @click="submitBatch">
            {{ batchSubmitting ? '生成中...' : '开始批量生成' }}
          </button>
        </view>
      </view>
    </view>

    <!-- 撤回发布弹层：后端强制必填原因并写审计日志 -->
    <view v-if="revokeVisible" class="overlay" @click="closeRevoke">
      <view class="batch-panel" @click.stop>
        <view class="batch-header">
          <text class="batch-title">撤回发布</text>
          <text class="batch-close" @click="closeRevoke">×</text>
        </view>
        <view class="batch-body">
          <text class="batch-period-tip">撤回后家长端将立即不可见该报告，请填写撤回原因（必填）。</text>
          <textarea
            v-model="revokeReason"
            class="comment-textarea"
            maxlength="200"
            placeholder="请填写撤回发布原因..."
          />
        </view>
        <view class="batch-actions">
          <button class="btn-secondary" :disabled="busy" @click="closeRevoke">取消</button>
          <button class="btn-primary" :disabled="busy" @click="confirmRevoke">
            {{ busy ? '处理中...' : '确认撤回' }}
          </button>
        </view>
      </view>
    </view>
  </view>
</template>

<script setup>
import { ref, computed, onMounted } from 'vue'
import { api } from '@/utils/request'
import { getErrorMessage } from '@/utils/error'

const students = ref([])
const studentIndex = ref(0)
const periodType = ref(1)
const periodStart = ref('')
const periodEnd = ref('')
const report = ref(null)
const reports = ref([])
const comment = ref('')
const busy = ref(false)
const draftRules = ref([])
const revokeVisible = ref(false)
const revokeReason = ref('')

const commentTemplates = [
  { label: '进步明显', text: '本阶段进步明显，基本功更加扎实，课堂专注度与表现力都有提升。' },
  { label: '基础扎实', text: '基础扎实，动作完成度较高，建议继续保持练习频率。' },
  { label: '需加强练习', text: '课堂表现认真，但基本功还需加强，建议课后增加针对性练习。' },
  { label: '保持热情', text: '学习热情高，参与度好，继续保持对艺术的热爱与坚持。' }
]

// 批量生成
const batchVisible = ref(false)
const batchTemplate = ref('')
const selectedIds = ref([])
const batchSubmitting = ref(false)
const batchResult = ref(null)

const studentLabels = computed(() => students.value.map(s =>
  `${s.studentName || ('学员' + s.studentId)}${s.className ? ' · ' + s.className : ''}`))

function currentStudent() {
  return students.value[studentIndex.value] || null
}

function setPeriodType(type) {
  periodType.value = type
  const now = new Date()
  const y = now.getFullYear()
  if (type === 2) {
    periodStart.value = `${y}-01-01`
    periodEnd.value = `${y}-12-31`
  } else {
    const m = now.getMonth() + 1
    const lastDay = new Date(y, m, 0).getDate()
    periodStart.value = `${y}-${String(m).padStart(2, '0')}-01`
    periodEnd.value = `${y}-${String(m).padStart(2, '0')}-${String(lastDay).padStart(2, '0')}`
  }
}

function applyCommentTemplate(t) {
  if (!comment.value.trim()) {
    comment.value = t.text
    return
  }
  if (comment.value === t.text) return
  comment.value = `${comment.value}\n${t.text}`
}

function openBatch() {
  batchResult.value = null
  batchTemplate.value = ''
  selectedIds.value = []
  batchVisible.value = true
}

function closeBatch() {
  if (batchSubmitting.value) return
  batchVisible.value = false
}

function toggleStudent(studentId) {
  const idx = selectedIds.value.indexOf(studentId)
  if (idx >= 0) {
    selectedIds.value.splice(idx, 1)
  } else {
    selectedIds.value.push(studentId)
  }
}

function selectAll() {
  selectedIds.value = students.value.map(s => s.studentId)
}

function clearSelected() {
  selectedIds.value = []
}

async function submitBatch() {
  if (!selectedIds.value.length) return uni.showToast({ title: '请选择学员', icon: 'none' })
  if (!periodStart.value || !periodEnd.value) return uni.showToast({ title: '请先设置统计周期', icon: 'none' })
  if (periodEnd.value < periodStart.value) return uni.showToast({ title: '结束日期不能早于开始日期', icon: 'none' })
  batchSubmitting.value = true
  batchResult.value = null
  try {
    const res = await api({
      url: '/api/teacher/growth-reports/batch-generate',
      method: 'POST',
      data: {
        studentIds: selectedIds.value,
        template: batchTemplate.value.trim() || null,
        periodType: periodType.value,
        periodStart: periodStart.value,
        periodEnd: periodEnd.value
      }
    })
    batchResult.value = res.data || { successCount: 0, failCount: 0, failures: [] }
    uni.showToast({ title: `成功 ${batchResult.value.successCount} 条，失败 ${batchResult.value.failCount} 条`, icon: 'none' })
    if (batchResult.value.successCount > 0) await loadReports()
  } catch (e) {
    if (!e || !e._handled) uni.showToast({ title: getErrorMessage(e, '批量生成失败'), icon: 'none' })
  } finally {
    batchSubmitting.value = false
  }
}

function parseStats() {
  if (!report.value || !report.value.statsJson) return {}
  try {
    return JSON.parse(report.value.statsJson) || {}
  } catch (e) {
    return {}
  }
}

function stat(key, fallback) {
  const value = parseStats()[key]
  return value != null ? value : fallback
}

function homework() {
  return parseStats().homework || {}
}

function attRate() {
  const rate = Number((parseStats().attendance || {}).rate)
  return Number.isFinite(rate) ? Math.round(rate * 100) : 0
}

function tags() {
  const list = parseStats().growthTags
  return Array.isArray(list) ? list : []
}

function distributionText() {
  const dist = homework().gradeDistribution
  if (!dist || typeof dist !== 'object') return ''
  return Object.keys(dist).map(k => `${k}×${dist[k]}`).join('  ')
}

function periodText(r) {
  const start = r.periodStart || ''
  if (Number(r.periodType) === 2) return `${start} ~ ${r.periodEnd || ''} 学期报告`
  const parts = String(start).split('-')
  if (parts.length >= 2) return `${parts[0]}年${Number(parts[1])}月成长报告`
  return '阶段成长报告'
}

function fmtTime(t) {
  if (!t) return ''
  return String(t).replace('T', ' ').slice(0, 16)
}

function onStudentChange(e) {
  studentIndex.value = Number(e.detail.value)
  report.value = null
  comment.value = ''
  draftRules.value = []
  loadReports()
}

function selectReport(r) {
  report.value = r
  comment.value = r.teacherComment || ''
  draftRules.value = []
  periodType.value = Number(r.periodType) || 1
  periodStart.value = r.periodStart || periodStart.value
  periodEnd.value = r.periodEnd || periodEnd.value
}

async function loadStudents() {
  try {
    const res = await api({ url: '/api/teacher/growth-reports/students' })
    students.value = res.data || []
    if (students.value.length) await loadReports()
  } catch (e) {
    if (!e || !e._handled) uni.showToast({ title: getErrorMessage(e, '加载学员失败'), icon: 'none' })
  }
}

// 请求序号：切换学员/生成后刷新会并发触发，慢响应不得覆盖当前学员的报告列表
let reportsSeq = 0

async function loadReports() {
  const student = currentStudent()
  if (!student) return
  const seq = ++reportsSeq
  try {
    const res = await api({ url: `/api/teacher/growth-reports?studentId=${student.studentId}` })
    if (seq !== reportsSeq) return
    reports.value = res.data || []
  } catch (e) {
    if (seq === reportsSeq && (!e || !e._handled)) uni.showToast({ title: getErrorMessage(e, '加载报告失败'), icon: 'none' })
  }
}

async function generate() {
  if (busy.value) return
  const student = currentStudent()
  if (!student) return uni.showToast({ title: '请选择学员', icon: 'none' })
  if (!periodStart.value || !periodEnd.value) {
    return uni.showToast({ title: '请选择统计周期', icon: 'none' })
  }
  if (periodEnd.value < periodStart.value) {
    return uni.showToast({ title: '结束日期不能早于开始日期', icon: 'none' })
  }
  busy.value = true
  try {
    const res = await api({
      url: '/api/teacher/growth-reports',
      method: 'POST',
      data: {
        studentId: student.studentId,
        periodType: periodType.value,
        periodStart: periodStart.value,
        periodEnd: periodEnd.value
      }
    })
    report.value = res.data
    comment.value = res.data.teacherComment || ''
    uni.showToast({ title: '统计已生成', icon: 'success' })
    await loadReports()
  } catch (e) {
    if (!e || !e._handled) uni.showToast({ title: getErrorMessage(e, '生成失败'), icon: 'none' })
  } finally {
    busy.value = false
  }
}

async function regenerate() {
  if (busy.value || !report.value) return
  if (report.value.status === 2) {
    return uni.showToast({ title: '已发布报告请先撤回发布再重新生成', icon: 'none' })
  }
  busy.value = true
  try {
    const res = await api({
      url: `/api/teacher/growth-reports/${report.value.id}/regenerate`,
      method: 'POST',
      data: { version: report.value.version }
    })
    report.value = res.data
    comment.value = res.data.teacherComment || comment.value
    uni.showToast({ title: '统计已重算', icon: 'success' })
    await loadReports()
  } catch (e) {
    if (!e || !e._handled) uni.showToast({ title: getErrorMessage(e, '重算失败'), icon: 'none' })
  } finally {
    busy.value = false
  }
}

function replaceReportInList(saved) {
  if (!saved) return
  const idx = reports.value.findIndex(r => r.id === saved.id)
  if (idx >= 0) reports.value.splice(idx, 1, { ...reports.value[idx], ...saved })
}

function openRevoke() {
  if (busy.value || !report.value || report.value.status !== 2) return
  revokeReason.value = ''
  revokeVisible.value = true
}

function closeRevoke() {
  if (busy.value) return
  revokeVisible.value = false
  revokeReason.value = ''
}

async function confirmRevoke() {
  if (busy.value || !report.value) return
  const reason = revokeReason.value.trim()
  if (!reason) return uni.showToast({ title: '请填写撤回原因', icon: 'none' })
  busy.value = true
  try {
    const res = await api({
      url: `/api/teacher/growth-reports/${report.value.id}/revoke-publish`,
      method: 'PUT',
      data: { reason }
    })
    report.value = res.data || { ...report.value, status: 1 }
    replaceReportInList(report.value)
    revokeVisible.value = false
    revokeReason.value = ''
    uni.showToast({ title: '已撤回发布', icon: 'success' })
  } catch (e) {
    if (!e || !e._handled) uni.showToast({ title: getErrorMessage(e, '撤回失败'), icon: 'none' })
  } finally {
    busy.value = false
  }
}

async function saveComment() {
  if (busy.value || !report.value) return
  busy.value = true
  try {
    const res = await api({
      url: `/api/teacher/growth-reports/${report.value.id}/comment`,
      method: 'PUT',
      data: { comment: comment.value }
    })
    report.value = res.data
    // 历史列表缓存的是列表接口对象，保存后同步替换，避免列表仍显示旧评语/旧更新时间
    const idx = reports.value.findIndex(r => r.id === res.data?.id)
    if (idx >= 0) {
      reports.value.splice(idx, 1, { ...reports.value[idx], ...res.data })
    } else {
      await loadReports()
    }
    uni.showToast({ title: '总评已保存', icon: 'success' })
  } catch (e) {
    if (!e || !e._handled) uni.showToast({ title: getErrorMessage(e, '保存失败'), icon: 'none' })
  } finally {
    busy.value = false
  }
}

/** 按六维统计生成总评初稿（只读接口，不落库；保留上方静态模板） */
async function generateDraft() {
  if (busy.value || !report.value) return
  busy.value = true
  try {
    const res = await api({ url: `/api/teacher/growth-reports/${report.value.id}/comment-draft` })
    const draft = res.data?.draft || ''
    draftRules.value = res.data?.rules || []
    if (!draft) {
      return uni.showToast({ title: '暂无足够统计数据生成初稿', icon: 'none' })
    }
    comment.value = comment.value.trim() ? `${comment.value}\n${draft}` : draft
    uni.showToast({ title: `已生成初稿（命中${draftRules.value.length}条规则）`, icon: 'none' })
  } catch (e) {
    if (!e || !e._handled) uni.showToast({ title: getErrorMessage(e, '生成初稿失败'), icon: 'none' })
  } finally {
    busy.value = false
  }
}

async function publish() {
  if (busy.value || !report.value) return
  if (!comment.value.trim()) {
    return uni.showToast({ title: '请先填写教师总评', icon: 'none' })
  }
  busy.value = true
  try {
    // 发布前先保存最新总评，避免用户改了未保存直接发布
    await api({
      url: `/api/teacher/growth-reports/${report.value.id}/comment`,
      method: 'PUT',
      data: { comment: comment.value }
    })
    const res = await api({
      url: `/api/teacher/growth-reports/${report.value.id}/publish`,
      method: 'PUT'
    })
    report.value = res.data
    uni.showToast({ title: '已发布给家长', icon: 'success' })
    await loadReports()
  } catch (e) {
    if (!e || !e._handled) uni.showToast({ title: getErrorMessage(e, '发布失败'), icon: 'none' })
  } finally {
    busy.value = false
  }
}

onMounted(() => {
  setPeriodType(1)
  loadStudents()
})
</script>

<style scoped>
@import '@/styles/content.css';

.page-sub { font-size: 24rpx; color: #8C7E74; }

.form-card {
  margin: 16rpx 24rpx;
  padding: 24rpx;
  background: #FFFFFF;
  border-radius: 20rpx;
  box-shadow: 0 4rpx 16rpx rgba(14, 116, 144, 0.06);
}
.form-label { display: block; margin-top: 18rpx; font-size: 24rpx; color: #8C7E74; }
.form-label:first-child { margin-top: 0; }
.picker-field {
  margin-top: 8rpx;
  padding: 18rpx 20rpx;
  background: #F7F5F2;
  border-radius: 10rpx;
  font-size: 27rpx;
  color: #2D2A26;
}
.type-tabs { display: flex; gap: 16rpx; margin-top: 10rpx; }
.type-tab {
  padding: 10rpx 36rpx; border-radius: 999rpx;
  background: #F5F0ED; color: #8C7E74; font-size: 26rpx;
}
.type-tab.active { background: #0E7490; color: #FFF; }
.date-row { display: flex; align-items: center; gap: 12rpx; margin-top: 10rpx; }
.date-field { flex: 1; text-align: center; }
.date-sep { font-size: 24rpx; color: #8C7E74; }
.generate-btn { margin-top: 24rpx; }
.batch-btn { margin-top: 16rpx; }

.template-row { margin-top: 10rpx; }
.template-label { display: block; margin-bottom: 8rpx; font-size: 22rpx; color: #A89C93; }
.template-chips { display: flex; flex-wrap: wrap; gap: 12rpx; }
.template-chip {
  padding: 8rpx 22rpx;
  border-radius: 999rpx;
  background: #F5F0ED;
  color: #8C7E74;
  font-size: 24rpx;
}
.template-chip.active { background: #0E7490; color: #FFF; }
.draft-btn { margin-top: 14rpx; }
.draft-rules {
  margin-top: 12rpx; padding: 14rpx 18rpx;
  background: #F7FBFC; border-radius: 10rpx;
}
.draft-rules-title { display: block; font-size: 22rpx; color: #0E7490; font-weight: 600; }
.draft-rule { display: block; margin-top: 4rpx; font-size: 22rpx; color: #8C7E74; line-height: 1.5; }

/* 批量生成弹层 */
.overlay {
  position: fixed; inset: 0;
  background: rgba(0, 0, 0, 0.4);
  display: flex; align-items: flex-end; justify-content: center;
  z-index: 999;
}
.batch-panel {
  width: 100%; max-height: 85vh;
  background: #FFF;
  border-radius: 24rpx 24rpx 0 0;
  display: flex; flex-direction: column;
  overflow: hidden;
}
.batch-header {
  display: flex; justify-content: space-between; align-items: center;
  padding: 30rpx 32rpx 16rpx;
  border-bottom: 1rpx solid #F0ECE8;
}
.batch-title { font-size: 32rpx; font-weight: 700; color: #2D2A26; }
.batch-close { font-size: 40rpx; color: #C4B8AE; padding: 0 8rpx; line-height: 1; }
.batch-body { padding: 20rpx 32rpx; max-height: 62vh; }
.batch-period {
  padding: 16rpx 20rpx;
  background: #F7FBFC;
  border-radius: 12rpx;
  font-size: 24rpx;
  color: #0E7490;
}
.batch-period-tip { display: block; margin-top: 4rpx; font-size: 21rpx; color: #A89C93; }
.batch-select-head {
  display: flex; justify-content: space-between; align-items: center;
  margin-top: 16rpx;
}
.batch-select-head .form-label { margin-top: 0; }
.select-actions { display: flex; gap: 20rpx; }
.select-link { font-size: 24rpx; color: #0E7490; }
.batch-student {
  display: flex; align-items: center; gap: 16rpx;
  padding: 16rpx 0;
  border-bottom: 1rpx solid #F5F0ED;
}
.check-box {
  width: 36rpx; height: 36rpx;
  border: 2rpx solid #D6CCC4;
  border-radius: 8rpx;
  display: flex; align-items: center; justify-content: center;
  font-size: 24rpx; color: #FFF;
}
.check-box.checked { background: #0E7490; border-color: #0E7490; }
.batch-student-name { font-size: 26rpx; color: #2D2A26; }
.batch-result {
  margin-top: 20rpx;
  padding: 16rpx 20rpx;
  background: #F7F5F2;
  border-radius: 12rpx;
}
.batch-result-text { display: block; font-size: 24rpx; color: #0E7490; font-weight: 600; }
.batch-fail { display: block; margin-top: 6rpx; font-size: 22rpx; color: #DC2626; }
.batch-actions {
  display: flex; gap: 16rpx;
  padding: 20rpx 32rpx 48rpx;
  border-top: 1rpx solid #F0ECE8;
}
.batch-actions button { flex: 1; }

.report-head { display: flex; justify-content: space-between; align-items: center; }
.report-title { font-size: 30rpx; font-weight: 700; color: #2D2A26; }
.report-meta { display: block; margin-top: 6rpx; font-size: 22rpx; color: #A89C93; }

.stat-grid {
  display: grid; grid-template-columns: repeat(4, 1fr); gap: 8rpx;
  margin-top: 18rpx; padding: 16rpx 0; background: #F7FBFC; border-radius: 12rpx;
}
.stat-item { display: flex; flex-direction: column; align-items: center; }
.stat-value { font-size: 32rpx; font-weight: 700; color: #0E7490; }
.stat-label { font-size: 22rpx; color: #8C7E74; margin-top: 4rpx; }

.score-box { margin-top: 16rpx; padding: 16rpx; background: #FFF8E1; border-radius: 10rpx; }
.score-row { display: flex; justify-content: space-between; padding: 4rpx 0; gap: 12rpx; }
.score-label { font-size: 24rpx; color: #8C7E74; white-space: nowrap; }
.score-value { font-size: 24rpx; color: #2D2A26; font-weight: 600; text-align: right; }
.score-note { display: block; margin-top: 4rpx; font-size: 21rpx; color: #A89C93; }

.tag-row { display: flex; flex-wrap: wrap; gap: 10rpx; margin-top: 16rpx; }

.comment-textarea {
  width: 100%; min-height: 200rpx; margin-top: 8rpx; padding: 18rpx;
  box-sizing: border-box; background: #F7F5F2; border-radius: 10rpx;
  font-size: 26rpx; color: #2D2A26;
}
.save-btn { margin-top: 16rpx; }
.action-row { display: flex; gap: 16rpx; margin-top: 20rpx; }
.action-row button { flex: 1; }
.publish-hint { display: block; margin-top: 12rpx; font-size: 22rpx; color: #A89C93; line-height: 1.5; }

.section-title { display: block; margin: 28rpx 24rpx 8rpx; font-size: 28rpx; font-weight: 600; color: #2D2A26; }
.history-item {
  display: flex; justify-content: space-between; align-items: center;
  margin: 12rpx 24rpx; padding: 20rpx 24rpx;
  background: #FFFFFF; border-radius: 16rpx;
}
.history-title { font-size: 27rpx; color: #2D2A26; font-weight: 600; }
.history-meta { display: block; margin-top: 4rpx; font-size: 22rpx; color: #A89C93; }
</style>
