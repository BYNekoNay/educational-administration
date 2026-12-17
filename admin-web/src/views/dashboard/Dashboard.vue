<template>
  <div>
    <div class="page-header">
      <h2 class="page-title">运营数据看板</h2>
      <span class="page-sub">机构核心运营指标一览</span>
    </div>

    <!-- 统计卡片：首屏先给经营概况；窄屏（<1200px）自动 2×2，避免标题竖排与数字被裁 -->
    <el-row :gutter="20" class="stat-row">
      <el-col :xs="12" :sm="12" :md="12" :lg="6">
        <el-card shadow="hover" class="stat-card">
          <div class="card-inner">
            <div class="card-label">在册学员</div>
            <div class="card-value" style="color: var(--brand-primary)">{{ cards.activeStudents ?? '--' }}</div>
          </div>
          <div class="card-accent" style="background: var(--brand-primary)"></div>
        </el-card>
      </el-col>
      <el-col :xs="12" :sm="12" :md="12" :lg="6">
        <el-card shadow="hover" class="stat-card">
          <div class="card-inner">
            <div class="card-label">本月课次</div>
            <div class="card-value" style="color: var(--color-success)">{{ cards.monthlyLessons ?? '--' }}</div>
          </div>
          <div class="card-accent" style="background: var(--color-success)"></div>
        </el-card>
      </el-col>
      <el-col :xs="12" :sm="12" :md="12" :lg="6">
        <el-card shadow="hover" class="stat-card">
          <div class="card-inner">
            <div class="card-label">
              本月营收（净额）
              <el-tooltip content="本月缴费合计 − 本月已通过退费合计；本月无缴费但有退费时为负数" placement="top">
                <el-icon class="label-help"><QuestionFilled /></el-icon>
              </el-tooltip>
            </div>
            <div v-if="canExport" class="card-value" :style="{ color: Number(cards.monthlyRevenue) < 0 ? 'var(--accent-rose)' : 'var(--accent-amber)' }">¥{{ formatMoney(cards.monthlyRevenue) }}</div>
            <div v-else class="card-value" style="font-size:14px;color:var(--text-tertiary)">仅财务可见</div>
          </div>
          <div class="card-accent" style="background: var(--accent-amber)"></div>
        </el-card>
      </el-col>
      <el-col :xs="12" :sm="12" :md="12" :lg="6">
        <el-card shadow="hover" class="stat-card">
          <div class="card-inner">
            <div class="card-label">本月到课率</div>
            <div class="card-value" style="color: var(--accent-rose)">{{ cards.attendanceRate ?? '--' }}%</div>
          </div>
          <div class="card-accent" style="background: var(--accent-rose)"></div>
        </el-card>
      </el-col>
    </el-row>

    <!-- 待办工作台：按角色聚合待办计数与最新摘要，点击直达对应业务页（带筛选状态） -->
    <el-card v-if="todoVisible" shadow="hover" class="todo-card">
      <div class="todo-header">
        <h3 class="todo-title">待办工作台</h3>
        <span class="todo-sub">仅显示您有权处理的待办</span>
      </div>
      <div class="todo-chips">
        <div
          v-for="c in todoCategories"
          :key="c.key"
          class="todo-chip"
          :class="{ 'is-clickable': isTodoClickable(c) }"
          @click="goTodo(c)"
        >
          <span class="todo-chip-label">{{ c.label }}</span>
          <span class="todo-chip-count" :class="{ 'has-count': c.count > 0 }">{{ c.count }}</span>
        </div>
      </div>
      <div v-if="todoItems.length" class="todo-items">
        <div
          v-for="(it, idx) in todoItems"
          :key="`${it.key}-${it.bizId}-${idx}`"
          class="todo-item"
          :class="{ 'is-clickable': isTodoClickable(it) }"
          @click="goTodo(it)"
        >
          <el-tag size="small" :type="todoTagType(it.key)" class="todo-item-tag">{{ todoCategoryLabel(it.key) }}</el-tag>
          <span class="todo-item-title">{{ it.title }}</span>
          <span class="todo-item-detail">{{ it.detail }}</span>
          <span class="todo-item-time">{{ formatTodoTime(it.createTime) }}</span>
        </div>
      </div>
      <div v-else class="todo-empty">暂无待办事项</div>
    </el-card>

    <!-- 招生转化漏斗（V19）：各阶段人数与转化率 + 来源渠道分布 -->
    <el-card v-if="funnelVisible" shadow="hover" class="todo-card">
      <div class="todo-header">
        <h3 class="todo-title">招生转化漏斗</h3>
        <span class="todo-sub">潜客线索 → 试听 → 成交</span>
      </div>
      <div class="funnel-stages">
        <div class="funnel-stage">
          <div class="funnel-stage-label">总线索</div>
          <div class="funnel-stage-value">{{ funnel?.totalLeads ?? 0 }}</div>
        </div>
        <div class="funnel-arrow">→</div>
        <div class="funnel-stage">
          <div class="funnel-stage-label">已约试听</div>
          <div class="funnel-stage-value">{{ funnel?.bookedTrials ?? 0 }}</div>
          <div class="funnel-stage-rate">预约率 {{ percent(funnel?.bookingRate) }}</div>
        </div>
        <div class="funnel-arrow">→</div>
        <div class="funnel-stage">
          <div class="funnel-stage-label">已到店试听</div>
          <div class="funnel-stage-value">{{ funnel?.visitedTrials ?? 0 }}</div>
          <div class="funnel-stage-rate">到店率 {{ percent(funnel?.visitRate) }}</div>
        </div>
        <div class="funnel-arrow">→</div>
        <div class="funnel-stage">
          <div class="funnel-stage-label">已转化成交</div>
          <div class="funnel-stage-value">{{ funnel?.converted ?? 0 }}</div>
          <div class="funnel-stage-rate">总转化率 {{ percent(funnel?.conversionRate) }}</div>
        </div>
      </div>
      <div v-if="funnelSourceText" class="funnel-source">来源分布：{{ funnelSourceText }}</div>
    </el-card>

    <!-- 图表区域 -->
    <el-row :gutter="20" style="margin-top: 20px">
      <el-col :xs="24" :sm="24" :md="12">
        <el-card shadow="hover">
          <div class="chart-header">
            <span class="chart-title">月度课时趋势</span>
            <span class="chart-sub">近 6 月已完成课次数</span>
          </div>
          <div ref="lessonChartRef" style="height: 320px"></div>
        </el-card>
      </el-col>
      <el-col :xs="24" :sm="24" :md="12">
        <el-card shadow="hover">
          <div class="chart-header">
            <span class="chart-title">月度营收趋势</span>
            <span class="chart-sub">近 6 月每月收费金额（元）</span>
          </div>
          <div ref="revenueChartRef" style="height: 320px"></div>
        </el-card>
      </el-col>
    </el-row>
    <el-row :gutter="20" style="margin-top: 20px">
      <el-col :span="24">
        <el-card shadow="hover">
          <div class="chart-header">
            <span class="chart-title">月度到课率趋势</span>
            <span class="chart-sub">近 6 月到课 + 迟到 / 应到课次</span>
          </div>
          <div ref="attendanceChartRef" style="height: 320px"></div>
        </el-card>
      </el-col>
    </el-row>

    <!-- 导出按钮：后端 /export/* 仅放行 SUPER_ADMIN/FINANCE，其余角色隐藏避免必 403 -->
    <el-card v-if="canExport" shadow="hover" style="margin-top: 20px">
      <h4 style="margin: 0 0 12px 0">报表导出</h4>
      <el-space>
        <ExportButton url="/export/payments" filename="收费台账.xlsx" label="导出台账" />
        <ExportButton url="/export/lesson-flows" filename="课时消耗.xlsx" label="导出课时消耗" type="success" />
        <ExportButton url="/export/salaries" filename="薪资结算.xlsx" label="导出薪资" type="warning" />
      </el-space>
    </el-card>

    <el-card shadow="hover" style="margin-top: 20px">
      <h3 style="margin: 0 0 12px">多维运营分析</h3>
      <el-tabs v-model="analysisTab">
        <el-tab-pane v-if="canSeeTeacherTab" label="教师工作量" name="teacher">
          <h4>教师工作量（本月）</h4>
          <el-table :data="teacherWorkload" border stripe>
            <el-table-column prop="teacherName" label="教师" />
            <el-table-column prop="lessonCount" label="完成课次" />
            <el-table-column prop="pendingAttendanceCount" label="已结课未考勤" />
          </el-table>
        </el-tab-pane>
        <el-tab-pane label="学员流失率" name="loss">
          <h4>学员流失率</h4>
          <el-table :data="studentLoss" border stripe>
            <el-table-column prop="month" label="月份" />
            <el-table-column prop="activeCount" label="月初在班" />
            <el-table-column prop="lossCount" label="退班人数" />
            <el-table-column label="流失率"><template #default="{ row }">{{ row.lossRate }}%</template></el-table-column>
          </el-table>
        </el-tab-pane>
        <el-tab-pane label="流失预警（学员级）" name="risk">
          <RiskWarningPanel />
        </el-tab-pane>
        <el-tab-pane label="班级活跃度" name="class">
          <h4>班级活跃度</h4>
          <el-table :data="classActivity" border stripe>
            <el-table-column prop="className" label="班级" />
            <el-table-column prop="studentCount" label="学员数" />
            <el-table-column label="课次进度"><template #default="{ row }">{{ row.completedLessons }}/{{ row.totalLessons }}</template></el-table-column>
            <el-table-column label="到课率"><template #default="{ row }">{{ percent(row.attendanceRate) }}</template></el-table-column>
            <el-table-column prop="lastLessonDate" label="最近上课" />
          </el-table>
        </el-tab-pane>
        <el-tab-pane v-if="canSeeFinanceTabs" label="课程盈利" name="profit">
          <h4>课程盈利</h4>
          <el-table :data="courseProfit" border stripe>
            <el-table-column prop="courseName" label="课程" />
            <el-table-column prop="income" label="收入" />
            <el-table-column prop="refund" label="退费" />
            <el-table-column prop="netProfit" label="净收入" />
          </el-table>
        </el-tab-pane>
        <el-tab-pane v-if="canSeeFinanceTabs" label="收费率" name="payment">
          <h4>收费率</h4>
          <el-table :data="paymentRate" border stripe>
            <el-table-column prop="courseName" label="课程" />
            <el-table-column prop="expected" label="应收报名数" />
            <el-table-column prop="paid" label="已缴费报名数" />
            <el-table-column label="收费率"><template #default="{ row }">{{ percent(row.rate) }}</template></el-table-column>
          </el-table>
        </el-tab-pane>
      </el-tabs>
    </el-card>
  </div>
</template>

<script setup lang="ts">
import { ref, reactive, computed, onMounted, onUnmounted, nextTick } from 'vue'
import { useRouter } from 'vue-router'
import * as echarts from 'echarts/core'
import { LineChart, BarChart } from 'echarts/charts'
import { GridComponent, TooltipComponent } from 'echarts/components'
import { CanvasRenderer } from 'echarts/renderers'
import { dashboardApi, statisticsApi } from '@/api/auth'
import { ElMessage } from 'element-plus'
import { QuestionFilled } from '@element-plus/icons-vue'
import { showError } from '@/utils/error'
import ExportButton from '@/components/ExportButton.vue'
import RiskWarningPanel from './components/RiskWarningPanel.vue'
import { useAuthStore } from '@/stores/auth'
import type { AttendanceTrendPoint, DashboardCards, LeadFunnel, LessonTrendPoint, RevenueTrendPoint, TodoBoard, TodoCategory, TodoItem } from '@/types'

// 按需注册：看板只用到折线图、柱状图与基础坐标系/提示框
echarts.use([LineChart, BarChart, GridComponent, TooltipComponent, CanvasRenderer])

const authStore = useAuthStore()
const router = useRouter()
// 与后端 ExportController 的 @RequireRole({"SUPER_ADMIN","FINANCE"}) 对齐；
// ADMIN 为全站只读角色，后端 JwtInterceptor 对其 GET/下载票据放行，前端不能误拦
const canExport = computed(() => ['SUPER_ADMIN', 'FINANCE', 'ADMIN'].includes(authStore.roleCode))
// 经营数据域：超管/财务/只读管理员可见；角色未解析时一律隐藏，避免先闪现财务页签再消失
const canSeeFinanceTabs = computed(() => ['SUPER_ADMIN', 'FINANCE', 'ADMIN'].includes(authStore.roleCode))
// 教师工作量仅 SUPER_ADMIN/FINANCE（及只读 ADMIN）可看；EDU_ADMIN 调该接口必 403，隐藏页签并默认落到流失率
const canSeeTeacherTab = computed(() => authStore.roleCode !== 'EDU_ADMIN')

// 指标卡显示值：后端返回数值，初始占位为 '--'
const cards = reactive<Record<keyof DashboardCards, number | string>>({ activeStudents: '--', monthlyLessons: '--', monthlyRevenue: '--', attendanceRate: '--' })

const lessonChartRef = ref<HTMLElement>()
const revenueChartRef = ref<HTMLElement>()
const attendanceChartRef = ref<HTMLElement>()
const analysisTab = ref(authStore.roleCode === 'EDU_ADMIN' ? 'loss' : 'teacher')
const teacherWorkload = ref<Array<Record<string, unknown>>>([])
const studentLoss = ref<Array<Record<string, unknown>>>([])
const classActivity = ref<Array<Record<string, unknown>>>([])
const courseProfit = ref<Array<Record<string, unknown>>>([])
const paymentRate = ref<Array<Record<string, unknown>>>([])
let lessonChart: echarts.ECharts | null = null
let revenueChart: echarts.ECharts | null = null
let attendanceChart: echarts.ECharts | null = null

async function loadDashboard() {
  try {
    const res = await dashboardApi.get()
    const d = res.data || {}
    if (d.cards) Object.assign(cards, d.cards)

    await nextTick()
    const charts = d.charts || {}
    initLessonChart(charts.lessonTrend || [])
    initRevenueChart(charts.revenueTrend || [])
    initAttendanceChart(charts.attendanceTrend || [])
  } catch (e) {
    showError(e, '看板数据加载失败')
  }
}

// ==================== 待办工作台 ====================
// 后端 /api/admin/dashboard/todos 按角色裁剪分类；加载失败静默降级隐藏区块（不阻塞看板）
const todoCategories = ref<TodoCategory[]>([])
const todoItems = ref<TodoItem[]>([])
const todoVisible = computed(() => todoCategories.value.length > 0)

const TODO_FALLBACK_LABELS: Record<string, string> = {
  enrollment: '待审核报名', leave: '待审批请假', adjust: '待审核调课',
  refund: '待审核退费', trial: '待确认试听', risk: '高风险待跟进',
  leadFollowUp: '到期需回访潜客',
}

// ==================== 招生转化漏斗（V19） ====================
// 加载失败静默降级隐藏区块（老后端无此接口不阻塞看板）
const funnel = ref<LeadFunnel | null>(null)
const funnelVisible = computed(() => !!funnel.value)
// 后端 /admin/statistics/lead-funnel 允许 SUPER_ADMIN / EDU_ADMIN，只读 ADMIN 通过控制台只读视图放行；
// FINANCE 请求必然 403。按角色门控请求，避免每次进看板都产生一次静默失败。
const canSeeFunnel = computed(() => ['SUPER_ADMIN', 'EDU_ADMIN', 'ADMIN'].includes(authStore.roleCode))

const funnelSourceText = computed(() => {
  const d = funnel.value?.sourceDistribution
  if (!d) return ''
  const parts: string[] = []
  if (d.onlineH5 != null) parts.push(`线上H5 ${d.onlineH5}`)
  if (d.referral != null) parts.push(`转介绍 ${d.referral}`)
  if (d.walkIn != null) parts.push(`自然进店 ${d.walkIn}`)
  if (d.other != null) parts.push(`其他 ${d.other}`)
  return parts.join(' · ')
})

async function loadFunnel() {
  if (!canSeeFunnel.value) return
  try {
    const res = await dashboardApi.leadFunnel()
    funnel.value = res.data || null
  } catch (e) {
    console.warn('招生漏斗加载失败', e)
  }
}

async function loadTodos() {
  try {
    const res = await dashboardApi.todos()
    const board: TodoBoard | undefined = res.data
    todoCategories.value = (board?.categories || []).filter(c => c.visible)
    todoItems.value = board?.items || []
  } catch (e) {
    // 老后端无此接口/网络异常时不弹错误提示，仅隐藏区块
    console.warn('待办工作台加载失败', e)
  }
}

function todoCategoryLabel(key: string): string {
  const hit = todoCategories.value.find(c => c.key === key)
  return hit?.label || TODO_FALLBACK_LABELS[key] || key
}

function todoTagType(key: string): 'primary' | 'warning' | 'danger' {
  if (key === 'enrollment' || key === 'trial') return 'primary'
  if (key === 'leave' || key === 'adjust' || key === 'leadFollowUp') return 'warning'
  return 'danger'
}

function isTodoClickable(target: TodoCategory | TodoItem): boolean {
  // 风险面板内嵌本页，虽无路由但可点击切换页签
  return !!target.route || target.key === 'risk'
}

function goTodo(target: TodoCategory | TodoItem) {
  if (!target.route) {
    if (target.key === 'risk') analysisTab.value = 'risk'
    return
  }
  router.push({ path: target.route, query: (target.query || {}) as Record<string, string> })
}

function formatTodoTime(t: string | null): string {
  if (!t) return ''
  // 后端 LocalDateTime 序列化为 ISO（2026-11-30T09:00:00），归一为 MM-dd HH:mm 展示
  const normalized = t.replace('T', ' ')
  return normalized.length >= 16 ? normalized.slice(5, 16) : normalized
}

function initLessonChart(data: LessonTrendPoint[]) {
  if (!lessonChartRef.value) return
  lessonChart?.dispose()
  lessonChart = echarts.init(lessonChartRef.value)
  lessonChart.setOption({
    tooltip: { trigger: 'axis' },
    xAxis: { type: 'category', data: data.map((d: LessonTrendPoint) => d.month) },
    yAxis: { type: 'value', name: '课时数' },
    series: [{ data: data.map((d: LessonTrendPoint) => d.count), type: 'line', smooth: true, areaStyle: { color: 'rgba(14,116,144,0.12)' }, itemStyle: { color: '#0E7490' } }]
  })
}

function initRevenueChart(data: RevenueTrendPoint[]) {
  if (!revenueChartRef.value) return
  revenueChart?.dispose()
  revenueChart = echarts.init(revenueChartRef.value)
  revenueChart.setOption({
    tooltip: { trigger: 'axis' },
    xAxis: { type: 'category', data: data.map((d: RevenueTrendPoint) => d.month) },
    yAxis: { type: 'value', name: '金额(¥)' },
    series: [{ data: data.map((d: RevenueTrendPoint) => d.amount), type: 'bar', itemStyle: { color: '#10B981', borderRadius: [4, 4, 0, 0] } }]
  })
}

function initAttendanceChart(data: AttendanceTrendPoint[]) {
  if (!attendanceChartRef.value) return
  attendanceChart?.dispose()
  attendanceChart = echarts.init(attendanceChartRef.value)
  attendanceChart.setOption({
    tooltip: { trigger: 'axis', formatter: '{b}: {c}%' },
    xAxis: { type: 'category', data: data.map((d: AttendanceTrendPoint) => d.month) },
    yAxis: { type: 'value', name: '%', max: 100 },
    series: [{ data: data.map((d: AttendanceTrendPoint) => d.rate), type: 'line', smooth: true, areaStyle: { color: 'rgba(225,29,72,0.12)' }, itemStyle: { color: '#E11D48' } }]
  })
}

function percent(value: unknown) {
  return `${Math.round((Number(value) || 0) * 100)}%`
}

/** 金额展示：非数值（含初始 '--'）原样兜底，数值加千分位 + 两位小数 */
function formatMoney(value: unknown): string {
  if (value === '--' || value === null || value === undefined || value === '') return '--'
  const n = Number(value)
  if (Number.isNaN(n)) return '--'
  return n.toLocaleString('zh-CN', { minimumFractionDigits: 2, maximumFractionDigits: 2 })
}

async function loadAnalytics() {
  // 五个统计接口相互独立：用 allSettled 隔离失败，避免单个接口异常拖空全部表格
  // 仅教务（EDU_ADMIN）跳过经营数据请求——后端已收紧 teacherWorkload/courseProfit/paymentRate，
  // 不跳过会必然 403。用「显式等于 EDU_ADMIN」而不是「非超管财务」，避免 roleCode 尚未
  // 解析出来时误跳过（首次加载/测试环境）
  const isEduOnly = authStore.roleCode === 'EDU_ADMIN'
  const allowed = isEduOnly
    ? [false, true, true, false, false]
    : [true, true, true, true, true]
  const calls = [
    () => statisticsApi.teacherWorkload(),
    () => statisticsApi.studentLoss(),
    () => statisticsApi.classActivity(),
    () => statisticsApi.courseProfit(),
    () => statisticsApi.paymentRate()
  ]
  const results = await Promise.allSettled(
    calls.map((fn, i) => (allowed[i] ? fn() : Promise.resolve({ data: [] })))
  )
  const assign = (idx: number, target: { value: Array<Record<string, unknown>> }) => {
    const r = results[idx]
    if (r.status === 'fulfilled') target.value = (r.value as any)?.data || []
  }
  assign(0, teacherWorkload)
  assign(1, studentLoss)
  assign(2, classActivity)
  assign(3, courseProfit)
  assign(4, paymentRate)
  if (!isEduOnly && results.some(r => r.status === 'rejected')) {
    ElMessage.warning('部分运营统计加载失败')
  }
}

let resizeTimer: ReturnType<typeof setTimeout> | null = null
function handleResize() {
  // 节流：resize 事件高频触发，三个图表连续 resize 会造成卡顿
  if (resizeTimer) return
  resizeTimer = setTimeout(() => {
    resizeTimer = null
    lessonChart?.resize()
    revenueChart?.resize()
    attendanceChart?.resize()
  }, 150)
}

onMounted(() => {
  loadDashboard()
  loadAnalytics()
  loadTodos()
  loadFunnel()
  window.addEventListener('resize', handleResize)
})
onUnmounted(() => {
  window.removeEventListener('resize', handleResize)
  if (resizeTimer) { clearTimeout(resizeTimer); resizeTimer = null }
  lessonChart?.dispose()
  revenueChart?.dispose()
  attendanceChart?.dispose()
})
</script>

<style scoped>
.stat-row { margin-bottom: var(--space-5); }
.stat-card { text-align: center; position: relative; overflow: hidden; }
.card-label { font-size: var(--text-sm); color: var(--neutral-500); margin-bottom: 8px; letter-spacing: 0.02em; display: inline-flex; align-items: center; gap: 4px; }
.label-help { font-size: 13px; color: var(--neutral-300); cursor: help; }
.label-help:hover { color: var(--brand-primary); }
.card-value { font-size: var(--text-3xl); font-weight: var(--font-bold); }
.card-accent {
  position: absolute;
  left: 0;
  right: 0;
  bottom: 0;
  height: 4px;
}
.chart-header {
  display: flex;
  align-items: baseline;
  justify-content: space-between;
  margin-bottom: 4px;
}
.chart-title { font-size: var(--text-lg); font-weight: var(--font-semibold); color: var(--neutral-700); }
.chart-sub { font-size: var(--text-xs); color: var(--neutral-400); }

/* 页头：左强调条 + 标题 + 说明 */
.page-header {
  display: flex;
  align-items: baseline;
  gap: var(--space-3);
  margin-bottom: var(--space-6);
}
.page-title {
  margin: 0;
  font-size: var(--text-2xl);
  font-weight: var(--font-bold);
  color: var(--neutral-800);
  position: relative;
  padding-left: var(--space-3);
}
.page-title::before {
  content: '';
  position: absolute;
  left: 0;
  top: 50%;
  transform: translateY(-50%);
  width: 4px;
  height: 1.1em;
  border-radius: var(--radius-full);
  background: var(--brand-gradient);
}
.page-sub { font-size: var(--text-sm); color: var(--neutral-400); }

/* 待办工作台：计数芯片 + 最新待办列表，暖色系与看板卡片风格一致 */
.todo-card { margin-bottom: var(--space-5); }
.todo-header { display: flex; align-items: baseline; gap: var(--space-3); margin-bottom: var(--space-3); }
.todo-title { margin: 0; font-size: var(--text-lg); font-weight: var(--font-semibold); color: var(--neutral-700); }
.todo-sub { font-size: var(--text-xs); color: var(--neutral-400); }
.todo-chips { display: flex; flex-wrap: wrap; gap: var(--space-3); }
.todo-chip {
  display: flex; align-items: center; gap: var(--space-2);
  padding: var(--space-2) var(--space-4);
  border: 1px solid var(--neutral-200); border-radius: 8px; min-width: 132px;
}
.todo-chip.is-clickable { cursor: pointer; transition: border-color 0.15s, background 0.15s; }
.todo-chip.is-clickable:hover { border-color: var(--brand-primary); background: var(--neutral-50); }
.todo-chip-label { font-size: var(--text-sm); color: var(--neutral-600); }
.todo-chip-count { font-size: var(--text-lg); font-weight: var(--font-bold); color: var(--neutral-300); }
.todo-chip-count.has-count { color: var(--accent-rose); }
.todo-items { margin-top: var(--space-3); border-top: 1px solid var(--neutral-100); }
.todo-item {
  display: flex; align-items: center; gap: var(--space-2);
  padding: var(--space-2) 2px; font-size: var(--text-sm);
  border-bottom: 1px solid var(--neutral-100);
}
.todo-item.is-clickable { cursor: pointer; transition: background 0.15s; }
.todo-item.is-clickable:hover { background: var(--neutral-50); }
.todo-item-tag { flex-shrink: 0; }
.todo-item-title { color: var(--neutral-700); font-weight: var(--font-medium); white-space: nowrap; }
.todo-item-detail { color: var(--neutral-400); flex: 1; overflow: hidden; text-overflow: ellipsis; white-space: nowrap; }
.todo-item-time { color: var(--neutral-300); font-size: var(--text-xs); white-space: nowrap; }
.todo-empty { color: var(--neutral-400); font-size: var(--text-sm); padding: var(--space-2) 0; }

/* 招生转化漏斗（V19）：横向阶段块 + 比率注释，暖色系与看板一致 */
.funnel-stages {
  display: flex;
  align-items: stretch;
  gap: var(--space-2);
  margin: var(--space-2) 0;
}
.funnel-stage {
  flex: 1;
  background: var(--neutral-50, #FAF8F5);
  border: 1px solid var(--neutral-200, #E8E0DA);
  border-radius: 12px;
  padding: 14px 10px;
  text-align: center;
}
.funnel-stage-label { font-size: var(--text-xs); color: var(--neutral-400); }
.funnel-stage-value { font-size: 28px; font-weight: 700; color: var(--brand-primary); margin: 6px 0 2px; }
.funnel-stage-rate { font-size: 11px; color: var(--color-success); }
.funnel-arrow {
  align-self: center;
  color: var(--neutral-300);
  font-size: 20px;
  padding: 0 2px;
}
.funnel-source { font-size: var(--text-xs); color: var(--neutral-400); }
</style>
