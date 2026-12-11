<template>
  <view class="page-wrap">
    <StudentSwitcher @change="onStudentChange" />
    <text class="page-title">成长报告</text>
    <text class="page-sub">老师发布的阶段成长报告</text>

    <view class="tool-row">
      <view
        v-for="opt in typeOptions"
        :key="opt.value"
        class="tool-chip"
        :class="{ active: typeFilter === opt.value }"
        @click="setType(opt.value)"
      >{{ opt.label }}</view>
      <picker
        v-if="yearOptions.length > 1"
        class="year-picker"
        mode="selector"
        :range="yearOptions"
        :value="yearIndex"
        @change="onYearChange"
      >
        <view class="tool-chip">{{ yearLabel }} ▾</view>
      </picker>
      <view class="tool-chip tpl-chip" @click="templatesVisible = true">评语模板</view>
    </view>
    <text class="filter-hint">筛选作用于已加载的报告，可上拉加载更多后继续筛选</text>

    <view v-if="!studentId" class="empty-state"><text>请先绑定学员</text></view>
    <template v-else>
      <view v-if="reports.length === 0 && !loaded" class="empty-state"><text>加载中...</text></view>
      <view v-else-if="filteredReports.length === 0" class="empty-state"><text>暂无已发布的成长报告</text></view>
      <view v-else>
        <view v-for="r in filteredReports" :key="r.id" class="report-card">
          <view class="report-head">
            <text class="report-title">{{ periodText(r) }}</text>
            <text class="tag tag-success">已发布</text>
          </view>
          <text class="report-time">发布于 {{ fmtTime(r.publishedAt) }}</text>

          <view class="stat-grid">
            <view class="stat-item">
              <text class="stat-value">{{ attRate(r) }}%</text>
              <text class="stat-label">出勤率</text>
            </view>
            <view class="stat-item">
              <text class="stat-value">{{ consumed(r) }}</text>
              <text class="stat-label">实消课时</text>
            </view>
            <view class="stat-item">
              <text class="stat-value">{{ certCount(r) }}</text>
              <text class="stat-label">考级证书</text>
            </view>
            <view class="stat-item">
              <text class="stat-value">{{ homeworkSubmitted(r) }}</text>
              <text class="stat-label">作业提交</text>
            </view>
          </view>

          <view v-if="homework(r).numericCount > 0 || homework(r).gradeCount > 0" class="score-box">
            <view v-if="homework(r).numericCount > 0" class="score-row">
              <text class="score-label">数字评分</text>
              <text class="score-value">{{ homework(r).numericAvg }} 分（{{ homework(r).numericCount }} 次）</text>
            </view>
            <view v-if="homework(r).gradeCount > 0" class="score-row">
              <text class="score-label">等级折算</text>
              <text class="score-value">{{ homework(r).gradeAvg }} 分（{{ homework(r).gradeCount }} 次）</text>
            </view>
            <text v-if="homework(r).gradeCount > 0" class="score-note">{{ homework(r).gradeNote || '等级折算，仅供参考' }}</text>
            <view v-if="distributionText(r)" class="score-row">
              <text class="score-label">等级分布</text>
              <text class="score-value">{{ distributionText(r) }}</text>
            </view>
          </view>

          <view v-if="tags(r).length" class="tag-row">
            <text v-for="t in tags(r)" :key="t" class="tag tag-primary">#{{ t }}</text>
          </view>

          <view v-if="r.teacherComment" class="comment-box">
            <text class="comment-label">教师总评</text>
            <text class="comment-text">{{ r.teacherComment }}</text>
          </view>
        </view>
      </view>

      <view v-if="hasMore" class="list-end" @click="loadMoreReports_">
        <text>{{ loading ? '加载中...' : '上拉加载更多' }}</text>
      </view>
      <view v-else-if="filteredReports.length > 0" class="list-end">
        <text>没有更多了</text>
      </view>
    </template>

    <!-- 评语模板：家长端无报告生成能力，仅提供参考文案与复制 -->
    <view v-if="templatesVisible" class="dialog-mask" @click="templatesVisible = false">
      <view class="dialog tpl-dialog" @click.stop>
        <text class="dialog-title">评语模板</text>
        <text class="tpl-tip">以下为内置参考文案，可复制后反馈给老师；报告由教师端生成发布。</text>
        <scroll-view scroll-y class="tpl-scroll">
          <view v-for="tpl in templates" :key="tpl.title" class="tpl-item">
            <text class="tpl-item-title">{{ tpl.title }}</text>
            <text class="tpl-item-text">{{ tpl.text }}</text>
            <text class="tpl-copy" @click="copyTemplate(tpl.text)">复制</text>
          </view>
        </scroll-view>
        <view class="dialog-footer">
          <button class="dialog-btn dialog-btn-confirm" @click="templatesVisible = false">关闭</button>
        </view>
      </view>
    </view>
  </view>
</template>

<script setup>
import { ref, computed, onMounted } from 'vue'
import { onReachBottom } from '@dcloudio/uni-app'
import { api, getCurrentStudentId } from '@/utils/request'
import { getErrorMessage } from '@/utils/error'
import { useInfiniteList, normalizePage } from '@/utils/pagination'
import StudentSwitcher from '@/components/StudentSwitcher.vue'

const PAGE_SIZE = 10
const studentId = ref(getCurrentStudentId())
const loaded = ref(false)

const {
  list: reports,
  hasMore,
  loading,
  reset: resetReports,
  loadMore: loadMoreReports,
} = useInfiniteList(async ({ pageNum, pageSize }) => {
  const sid = studentId.value
  if (!sid) return { records: [], total: 0 }
  const res = await api({
    url: `/api/parent/students/${sid}/growth-reports?pageNum=${pageNum}&pageSize=${pageSize}`,
  })
  return normalizePage(res.data)
}, { pageSize: PAGE_SIZE })

// ---- 筛选：报告类型（1 月报 / 2 学期报告）+ 年份（按 periodStart）----
const typeOptions = [
  { value: -1, label: '全部' },
  { value: 1, label: '月报' },
  { value: 2, label: '学期报告' },
]
const typeFilter = ref(-1)
const yearFilter = ref('')

const yearOptions = computed(() => {
  const years = [...new Set(
    reports.value
      .map(r => String(r.periodStart || '').slice(0, 4))
      .filter(Boolean)
  )].sort((a, b) => b.localeCompare(a))
  return ['全部年份', ...years]
})
const yearIndex = computed(() => {
  const idx = yearOptions.value.indexOf(yearFilter.value)
  return idx < 0 ? 0 : idx
})
const yearLabel = computed(() => yearFilter.value || '全部年份')

const filteredReports = computed(() => reports.value.filter(r => {
  if (typeFilter.value !== -1 && Number(r.periodType) !== typeFilter.value) return false
  if (yearFilter.value && !String(r.periodStart || '').startsWith(yearFilter.value)) return false
  return true
}))

function setType(value) {
  if (typeFilter.value === value) return
  typeFilter.value = value
  resetToFirstPage()
}

function onYearChange(e) {
  const label = yearOptions.value[Number(e.detail.value)] || ''
  yearFilter.value = label === '全部年份' ? '' : label
  resetToFirstPage()
}

/** 筛选变化后回到第 1 页（报告条目量小，重新拉首屏即可） */
function resetToFirstPage() {
  resetReports().catch(e => {
    if (!e || !e._handled) uni.showToast({ title: getErrorMessage(e, '加载失败'), icon: 'none' })
  })
}

// ---- 评语模板（家长端无生成接口，仅展示/复制）----
const templatesVisible = ref(false)
const templates = [
  {
    title: '稳步进步型',
    text: '孩子本阶段学习态度认真，课堂参与积极，基本功能掌握扎实，出勤稳定。建议在家保持每日练习习惯，下阶段重点提升作品完整度与表现力。'
  },
  {
    title: '基础巩固型',
    text: '孩子学习态度端正，能按时完成作业，但基础技法仍需巩固。建议加强基本功练习，遇到难点及时与老师沟通，下阶段会重点关注动作规范与细节。'
  },
  {
    title: '潜力突破型',
    text: '孩子悟性好、接受能力强，课堂表现活跃，作业完成质量较高。建议增加自主练习与舞台展示机会，下阶段将引导其在作品中融入个人风格。'
  },
]

function copyTemplate(text) {
  uni.setClipboardData({
    data: text,
    success: () => uni.showToast({ title: '已复制模板', icon: 'none' }),
  })
}

function onStudentChange(id) {
  studentId.value = id
  typeFilter.value = -1
  yearFilter.value = ''
  loaded.value = false
  loadData()
}

function parseStats(r) {
  if (!r || !r.statsJson) return {}
  try {
    return JSON.parse(r.statsJson) || {}
  } catch (e) {
    return {}
  }
}

function homework(r) {
  return parseStats(r).homework || {}
}

function attRate(r) {
  const attendance = parseStats(r).attendance || {}
  const rate = Number(attendance.rate)
  return Number.isFinite(rate) ? Math.round(rate * 100) : 0
}

function consumed(r) {
  return parseStats(r).lessonConsumed != null ? parseStats(r).lessonConsumed : 0
}

function certCount(r) {
  return parseStats(r).certificateCount != null ? parseStats(r).certificateCount : 0
}

function homeworkSubmitted(r) {
  return homework(r).submitted != null ? homework(r).submitted : 0
}

function tags(r) {
  const list = parseStats(r).growthTags
  return Array.isArray(list) ? list : []
}

function distributionText(r) {
  const dist = homework(r).gradeDistribution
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

async function loadData() {
  if (!studentId.value) {
    loaded.value = true
    return
  }
  try {
    await resetReports()
  } catch (e) {
    if (!e || !e._handled) uni.showToast({ title: getErrorMessage(e, '加载失败'), icon: 'none' })
  } finally {
    loaded.value = true
  }
}

async function loadMoreReports_() {
  if (!hasMore.value || loading.value) return
  try {
    await loadMoreReports()
  } catch (e) {
    if (!e || !e._handled) uni.showToast({ title: getErrorMessage(e, '加载失败'), icon: 'none' })
  }
}

onMounted(loadData)
onReachBottom(loadMoreReports_)
</script>

<style scoped>
@import '@/styles/content.css';

.page-sub { font-size: 24rpx; color: #8C7E74; }

/* 筛选 / 评语模板入口 */
.tool-row {
  display: flex;
  flex-wrap: wrap;
  align-items: center;
  gap: 16rpx;
  padding: 8rpx 24rpx 0;
}
.tool-chip {
  font-size: 24rpx;
  color: #8C7E74;
  background: #F5F0ED;
  padding: 10rpx 28rpx;
  border-radius: 999rpx;
  line-height: 1.5;
}
.tool-chip.active { background: #0E7490; color: #FFF; }
.tpl-chip { margin-left: auto; background: #E0F5F9; color: #0E7490; }
.filter-hint {
  display: block;
  padding: 10rpx 28rpx 0;
  font-size: 21rpx;
  color: #B8ADA4;
}
.list-end {
  text-align: center;
  padding: 24rpx 0 40rpx;
  font-size: 22rpx;
  color: #B8ADA4;
}

/* 评语模板弹窗 */
.dialog-mask {
  position: fixed; inset: 0; z-index: 1001;
  background: rgba(45, 42, 38, 0.5);
  display: flex; align-items: center; justify-content: center;
}
.tpl-dialog {
  width: 84%;
  max-height: 76vh;
  background: #FFF;
  border-radius: 28rpx;
  padding: 36rpx 32rpx 0;
  box-sizing: border-box;
  display: flex;
  flex-direction: column;
}
.dialog-title {
  font-size: 32rpx; font-weight: 700; color: #2D2A26;
  text-align: center; display: block;
}
.tpl-tip {
  display: block;
  margin: 12rpx 0 20rpx;
  font-size: 22rpx;
  color: #8C7E74;
  line-height: 1.6;
}
.tpl-scroll { flex: 1; max-height: 48vh; }
.tpl-item {
  padding: 20rpx;
  margin-bottom: 16rpx;
  background: #F9F6F3;
  border-radius: 16rpx;
}
.tpl-item-title { display: block; font-size: 26rpx; font-weight: 600; color: #0E7490; }
.tpl-item-text { display: block; margin-top: 8rpx; font-size: 24rpx; color: #4D4139; line-height: 1.6; }
.tpl-copy {
  display: inline-block;
  margin-top: 12rpx;
  font-size: 24rpx;
  color: #0E7490;
  font-weight: 600;
}
.dialog-footer { border-top: 1rpx solid #F0ECE8; margin-top: 12rpx; }
.dialog-btn { width: 100%; height: 92rpx; line-height: 92rpx; font-size: 28rpx; border: none; background: none; }
.dialog-btn-confirm { color: #0E7490; font-weight: 700; }

.report-card {
  margin: 16rpx 24rpx;
  padding: 24rpx;
  background: #FFFFFF;
  border-radius: 20rpx;
  box-shadow: 0 4rpx 16rpx rgba(14, 116, 144, 0.06);
}
.report-head { display: flex; justify-content: space-between; align-items: center; }
.report-title { font-size: 30rpx; font-weight: 700; color: #2D2A26; }
.report-time { display: block; margin-top: 8rpx; font-size: 22rpx; color: #A89C93; }

.stat-grid {
  display: grid;
  grid-template-columns: repeat(4, 1fr);
  gap: 8rpx;
  margin-top: 20rpx;
  padding: 16rpx 0;
  background: #F7FBFC;
  border-radius: 12rpx;
}
.stat-item { display: flex; flex-direction: column; align-items: center; }
.stat-value { font-size: 32rpx; font-weight: 700; color: #0E7490; }
.stat-label { font-size: 22rpx; color: #8C7E74; margin-top: 4rpx; }

.score-box { margin-top: 16rpx; padding: 16rpx; background: #FFF8E1; border-radius: 10rpx; }
.score-row { display: flex; justify-content: space-between; padding: 4rpx 0; }
.score-label { font-size: 24rpx; color: #8C7E74; }
.score-value { font-size: 25rpx; color: #2D2A26; font-weight: 600; }
.score-note { display: block; margin-top: 4rpx; font-size: 21rpx; color: #A89C93; }

.tag-row { display: flex; flex-wrap: wrap; gap: 10rpx; margin-top: 16rpx; }

.comment-box {
  margin-top: 16rpx;
  padding: 18rpx;
  border-radius: 10rpx;
  background: #E8F5E9;
  border-left: 6rpx solid #10B981;
}
.comment-label { font-size: 23rpx; color: #4d6b52; display: block; margin-bottom: 6rpx; }
.comment-text { font-size: 26rpx; color: #333; line-height: 1.6; }
</style>
