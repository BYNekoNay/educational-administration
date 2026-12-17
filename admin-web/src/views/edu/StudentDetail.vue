<template>
  <div v-loading="loading">
    <div class="page-header">
      <div class="header-left">
        <el-button link @click="goBack">← 返回学员列表</el-button>
        <h3 class="title">{{ p?.student?.name || '学员详情' }}</h3>
        <el-tag v-if="p?.student" :type="statusType(p.student.status)" size="small">{{ statusText(p.student.status) }}</el-tag>
      </div>
      <el-button v-if="p" type="primary" size="small" @click="exportArchive">导出档案</el-button>
    </div>

    <template v-if="p">
      <!-- 出勤趋势（近 6 个月） -->
      <el-card shadow="never" class="block">
        <template #header>
          <span class="card-title">出勤趋势（近 6 个月）</span>
        </template>
        <div v-if="!trendLoading && trend.length === 0" class="trend-empty">近 6 个月暂无考勤数据</div>
        <div ref="trendChartRef" class="trend-chart" v-show="trend.length > 0" v-loading="trendLoading"></div>
      </el-card>

      <!-- 基本信息 -->
      <el-card shadow="never" class="block">
        <el-descriptions :column="4" border size="small">
          <el-descriptions-item label="性别">{{ p.student.gender === 1 ? '男' : p.student.gender === 2 ? '女' : '-' }}</el-descriptions-item>
          <el-descriptions-item label="出生日期">{{ p.student.birthday || '-' }}</el-descriptions-item>
          <el-descriptions-item label="学校">{{ p.student.school || '-' }}</el-descriptions-item>
          <el-descriptions-item label="联系电话">{{ p.student.contactPhone || '-' }}</el-descriptions-item>
        </el-descriptions>

        <div class="rel-row">
          <span class="rel-label">绑定家长</span>
          <template v-if="p.parents?.length">
            <el-tag v-for="pa in p.parents" :key="pa.parentUserId" class="rel-tag" size="small">
              {{ pa.realName || pa.username }}<span v-if="pa.relation">（{{ pa.relation }}）</span>
            </el-tag>
          </template>
          <span v-else class="muted">未绑定</span>
        </div>

        <div class="rel-row">
          <span class="rel-label">在读班级</span>
          <template v-if="p.classes?.length">
            <el-tag v-for="c in p.classes" :key="c.classId" type="success" class="rel-tag" size="small">
              {{ c.courseName }} · {{ c.className }}
            </el-tag>
          </template>
          <span v-else class="muted">暂无在读班级</span>
        </div>
      </el-card>

      <!-- 分 Tab 聚合：el-tab-pane lazy，未激活的 Tab 不渲染表格 -->
      <el-tabs v-model="activeTab" class="block">
        <el-tab-pane label="报名记录" name="enrollment" lazy>
          <el-table :data="p.enrollments" border stripe size="small" empty-text="暂无报名记录">
            <el-table-column prop="id" label="ID" width="70" />
            <el-table-column prop="courseName" label="课程" min-width="120" />
            <el-table-column prop="className" label="班级" min-width="120" />
            <el-table-column label="状态" width="100">
              <template #default="{ row }">
                <el-tag size="small" :type="enrollStatusType(row.status)">{{ enrollStatusText(row.status) }}</el-tag>
              </template>
            </el-table-column>
            <el-table-column prop="auditRemark" label="审核备注" min-width="140" show-overflow-tooltip />
            <el-table-column prop="createTime" label="申请时间" width="165" />
          </el-table>
        </el-tab-pane>

        <el-tab-pane label="课时账户" name="account" lazy>
          <el-table :data="p.lessonAccounts" border stripe size="small" empty-text="暂无课时账户">
            <el-table-column prop="courseName" label="课程" min-width="140" />
            <el-table-column prop="totalLessons" label="总课时" width="100" />
            <el-table-column prop="remainingLessons" label="剩余课时" width="110" />
            <el-table-column prop="expireDate" label="有效期至" width="120" />
          </el-table>

          <h4 class="sub-title">最近课时流水</h4>
          <el-table :data="p.lessonFlows" border stripe size="small" empty-text="暂无流水">
            <el-table-column label="类型" width="100">
              <template #default="{ row }">{{ flowTypeText(row.sourceType) }}</template>
            </el-table-column>
            <el-table-column prop="changeAmount" label="变动" width="90" />
            <el-table-column prop="beforeBalance" label="变动前" width="100" />
            <el-table-column prop="afterBalance" label="变动后" width="100" />
            <el-table-column prop="remark" label="备注" min-width="140" show-overflow-tooltip />
            <el-table-column prop="createTime" label="时间" width="165" />
          </el-table>
        </el-tab-pane>

        <el-tab-pane label="考勤 / 请假 / 补课" name="attendance" lazy>
          <h4 class="sub-title">考勤记录</h4>
          <el-table :data="p.attendances" border stripe size="small" empty-text="暂无考勤">
            <el-table-column label="课次" min-width="210">
              <template #default="{ row }">{{ lessonLabel(row.lessonId) }}</template>
            </el-table-column>
            <el-table-column label="状态" width="90">
              <template #default="{ row }">
                <el-tag size="small" :type="attStatusType(row.status)">{{ attStatusText(row.status) }}</el-tag>
              </template>
            </el-table-column>
            <el-table-column prop="deductLessons" label="扣课时" width="90" />
            <el-table-column prop="remark" label="备注" min-width="130" show-overflow-tooltip />
            <el-table-column prop="checkTime" label="登记时间" width="165" />
          </el-table>

          <h4 class="sub-title">请假记录</h4>
          <el-table :data="p.leaves" border stripe size="small" empty-text="暂无请假">
            <el-table-column prop="lessonDate" label="请假日期" width="120" />
            <el-table-column prop="reason" label="原因" min-width="160" show-overflow-tooltip />
            <el-table-column label="状态" width="90">
              <template #default="{ row }">
                <el-tag size="small" :type="leaveStatusType(row.status)">{{ leaveStatusText(row.status) }}</el-tag>
              </template>
            </el-table-column>
            <el-table-column prop="auditRemark" label="审批备注" min-width="130" show-overflow-tooltip />
          </el-table>

          <h4 class="sub-title">补课安排</h4>
          <el-table :data="p.makeups" border stripe size="small" empty-text="暂无补课">
            <el-table-column prop="id" label="ID" width="70" />
            <el-table-column prop="leaveRequestId" label="关联请假" width="100" />
            <el-table-column prop="targetScheduleId" label="补课课次" width="100" />
            <el-table-column label="状态" width="100">
              <template #default="{ row }">
                <el-tag size="small" :type="row.status === 1 ? 'success' : row.status === 2 ? 'info' : 'warning'">
                  {{ row.status === 1 ? '已完成' : row.status === 2 ? '已取消' : '待补课' }}
                </el-tag>
              </template>
            </el-table-column>
            <el-table-column prop="remark" label="备注" min-width="140" show-overflow-tooltip />
          </el-table>
        </el-tab-pane>

        <el-tab-pane label="作业 / 证书" name="learning" lazy>
          <h4 class="sub-title">作业</h4>
          <el-table :data="p.homeworks" border stripe size="small" empty-text="暂无作业">
            <el-table-column prop="id" label="ID" width="70" />
            <el-table-column prop="content" label="内容" min-width="240" show-overflow-tooltip />
            <el-table-column prop="createTime" label="布置时间" width="165" />
          </el-table>

          <h4 class="sub-title">考级与证书</h4>
          <el-table :data="p.exams" border stripe size="small" empty-text="暂无考级记录">
            <el-table-column prop="examName" label="考级" min-width="150" />
            <el-table-column prop="score" label="成绩" width="90" />
            <el-table-column prop="certificateNo" label="证书编号" min-width="140" />
            <el-table-column label="状态" width="100">
              <template #default="{ row }">
                <el-tag v-if="row.certificateStatus === 2" size="small" type="danger">已撤销</el-tag>
                <el-tag v-else size="small" :type="row.status === 3 ? 'success' : row.status === 2 ? 'warning' : 'info'">
                  {{ row.status === 3 ? '已发证' : row.status === 2 ? '已考试' : '已报名' }}
                </el-tag>
              </template>
            </el-table-column>
            <el-table-column prop="certificateIssuedAt" label="发证时间" width="165" />
          </el-table>
        </el-tab-pane>

        <el-tab-pane label="成长报告" name="growth" lazy>
          <el-table :data="p.growthReports" border stripe size="small" empty-text="暂无成长报告">
            <el-table-column label="周期" min-width="180">
              <template #default="{ row }">{{ reportPeriod(row) }}</template>
            </el-table-column>
            <el-table-column label="状态" width="90">
              <template #default="{ row }">
                <el-tag size="small" :type="row.status === 2 ? 'success' : 'warning'">
                  {{ row.status === 2 ? '已发布' : '草稿' }}
                </el-tag>
              </template>
            </el-table-column>
            <el-table-column prop="version" label="版本" width="70" />
            <el-table-column label="出勤率" width="90">
              <template #default="{ row }">{{ reportAttendance(row) }}</template>
            </el-table-column>
            <el-table-column label="实消课时" width="90">
              <template #default="{ row }">{{ reportStat(row, 'lessonConsumed') }}</template>
            </el-table-column>
            <el-table-column label="作业均分" width="160">
              <template #default="{ row }">{{ reportHomeworkScore(row) }}</template>
            </el-table-column>
            <el-table-column prop="teacherComment" label="教师总评" min-width="220" show-overflow-tooltip />
            <el-table-column prop="publishedAt" label="发布时间" width="165" />
          </el-table>
        </el-tab-pane>

        <el-tab-pane label="异动日志" name="logs" lazy>
          <el-table :data="p.statusLogs" border stripe size="small" empty-text="暂无学籍异动">
            <el-table-column label="类型" width="90">
              <template #default="{ row }">{{ changeTypeText(row.changeType) }}</template>
            </el-table-column>
            <el-table-column prop="fromClassName" label="原班级" min-width="120" />
            <el-table-column prop="toClassName" label="目标班级" min-width="120" />
            <el-table-column prop="reason" label="原因" min-width="160" show-overflow-tooltip />
            <el-table-column prop="operatorName" label="操作人" width="100" />
            <el-table-column prop="createdAt" label="时间" width="165" />
          </el-table>
        </el-tab-pane>
      </el-tabs>
    </template>

    <el-empty v-else-if="!loading" description="学员不存在或已被删除" />
  </div>
</template>

<script setup lang="ts">
import { ref, onMounted, onUnmounted, nextTick } from 'vue'
import { useRoute, useRouter } from 'vue-router'
import { ElMessage } from 'element-plus'
import * as echarts from 'echarts/core'
import { BarChart } from 'echarts/charts'
import { GridComponent, TooltipComponent } from 'echarts/components'
import { CanvasRenderer } from 'echarts/renderers'
import { studentApi, type StudentPortrait } from '@/api/edu'
import { showError } from '@/utils/error'

// 按需注册：复用看板已引入的 echarts 模块，不新增依赖
echarts.use([BarChart, GridComponent, TooltipComponent, CanvasRenderer])

const route = useRoute()
const router = useRouter()
const loading = ref(false)
const p = ref<StudentPortrait | null>(null)
const activeTab = ref('enrollment')

// ---- 出勤趋势（近 6 个月）----
const trendChartRef = ref<HTMLElement>()
const trendLoading = ref(false)
const trend = ref<Array<{ month: string; rate: number }>>([])
let trendChart: echarts.ECharts | null = null

/** 兼容后端可能返回 rate（0-1 比例或 0-100 百分比）与 attendanceRate 两种字段 */
function normalizeTrend(data: Array<Record<string, unknown>>): Array<{ month: string; rate: number }> {
  const list = (data || []).map((item) => {
    const raw = Number(item.rate ?? item.attendanceRate ?? item.value ?? 0)
    return {
      month: String(item.month ?? item.period ?? ''),
      value: Number.isFinite(raw) ? raw : 0,
    }
  })
  // 全部取值都不超过 1 时按比例处理，否则按百分比处理，避免把 1% 误放大成 100%
  const asRatio = list.length > 0 && list.every(d => d.value <= 1)
  return list.map(d => ({
    month: d.month,
    rate: Math.round((asRatio ? d.value * 100 : d.value) * 10) / 10,
  }))
}

function renderTrend() {
  if (!trendChartRef.value || !trend.value.length) return
  trendChart?.dispose()
  trendChart = echarts.init(trendChartRef.value)
  trendChart.setOption({
    tooltip: { trigger: 'axis', formatter: '{b}: {c}%' },
    grid: { left: 40, right: 16, top: 24, bottom: 28 },
    xAxis: { type: 'category', data: trend.value.map(d => d.month) },
    yAxis: { type: 'value', name: '%', max: 100, min: 0 },
    series: [{
      type: 'bar',
      data: trend.value.map(d => d.rate),
      barMaxWidth: 36,
      itemStyle: { color: '#0E7490', borderRadius: [4, 4, 0, 0] },
      label: { show: true, position: 'top', formatter: '{c}%' },
    }],
  })
}

async function loadTrend() {
  trendLoading.value = true
  try {
    const res = await studentApi.attendanceTrend(studentId, 6)
    trend.value = normalizeTrend((res.data as Array<Record<string, unknown>>) || [])
    await nextTick()
    renderTrend()
  } catch (e) {
    // 老后端未提供该接口时降级为空趋势，不打断详情主体
    trend.value = []
    console.warn('出勤趋势加载失败', e)
  } finally {
    trendLoading.value = false
  }
}

/** 导出档案：复用当前详情数据生成打印视图（浏览器可直接打印或另存为 PDF） */
function esc(v: unknown): string {
  return String(v ?? '-').replace(/[&<>"]/g, c => ({ '&': '&amp;', '<': '&lt;', '>': '&gt;', '"': '&quot;' }[c] as string))
}
function exportArchive() {
  const data = p.value
  if (!data) return
  const win = window.open('', '_blank', 'width=960,height=1000')
  if (!win) {
    ElMessage.warning('浏览器拦截了打印窗口，请允许弹出窗口后重试')
    return
  }
  const s = data.student
  const parents = (data.parents || []).map(pa => `${esc(pa.realName || pa.username)}${pa.relation ? `（${esc(pa.relation)}）` : ''}`).join('、') || '未绑定'
  const classes = (data.classes || []).map(c => `${esc(c.courseName)} · ${esc(c.className)}`).join('、') || '暂无在读班级'
  const accounts = (data.lessonAccounts || []).map(a => `<tr><td>${esc(a.courseName)}</td><td>${esc(a.totalLessons)}</td><td>${esc(a.remainingLessons)}</td><td>${esc(a.expireDate)}</td></tr>`).join('')
  const enrollments = (data.enrollments || []).slice(0, 20).map(e => `<tr><td>${esc(e.courseName)}</td><td>${esc(e.className)}</td><td>${esc(enrollStatusText(e.status))}</td><td>${esc(e.createTime)}</td></tr>`).join('')
  win.document.write(`<!DOCTYPE html><html><head><title>学员档案 - ${esc(s.name)}</title>
    <style>
      body { font-family: 'Microsoft YaHei', sans-serif; margin: 28px; color: #2D2A26; }
      h1 { font-size: 22px; margin: 0 0 6px; }
      .meta { color: #8C7E74; font-size: 13px; margin-bottom: 18px; }
      h2 { font-size: 15px; margin: 20px 0 8px; border-left: 4px solid #0E7490; padding-left: 8px; }
      table { width: 100%; border-collapse: collapse; }
      th, td { border: 1px solid #E8E0DA; padding: 6px 8px; font-size: 13px; text-align: left; }
      th { background: #F7F3EE; color: #8C7E74; font-weight: 400; }
    </style></head><body>
    <h1>${esc(s.name)} · 学员档案</h1>
    <div class="meta">导出时间：${esc(new Date().toLocaleString('zh-CN'))}</div>
    <h2>基本信息</h2>
    <table>
      <tr><th>姓名</th><td>${esc(s.name)}</td><th>性别</th><td>${s.gender === 1 ? '男' : s.gender === 2 ? '女' : '-'}</td></tr>
      <tr><th>出生日期</th><td>${esc(s.birthday)}</td><th>学校</th><td>${esc(s.school)}</td></tr>
      <tr><th>联系电话</th><td>${esc(s.contactPhone)}</td><th>状态</th><td>${esc(statusText(s.status))}</td></tr>
      <tr><th>绑定家长</th><td colspan="3">${parents}</td></tr>
      <tr><th>在读班级</th><td colspan="3">${classes}</td></tr>
    </table>
    <h2>课时账户</h2>
    <table><tr><th>课程</th><th>总课时</th><th>剩余课时</th><th>有效期至</th></tr>${accounts || '<tr><td colspan="4">暂无课时账户</td></tr>'}</table>
    <h2>报名记录</h2>
    <table><tr><th>课程</th><th>班级</th><th>状态</th><th>申请时间</th></tr>${enrollments || '<tr><td colspan="4">暂无报名记录</td></tr>'}</table>
    </body></html>`)
  win.document.close()
  win.focus()
  win.print()
}

function handleResize() { trendChart?.resize() }

const studentId = Number(route.params.id)

function goBack() { router.push('/edu/students') }

const ENROLL_STATUS: Record<number, string> = { 1: '待审核', 2: '待缴费', 3: '已完成', 4: '已拒绝', 5: '已失效', 6: '已退费', 7: '已撤回' }
const FLOW_TYPE: Record<number, string> = { 1: '充值', 2: '考勤消费', 3: '回冲', 4: '退费', 5: '人工调整', 6: '欠费核销' }
const ATT_STATUS: Record<number, string> = { 1: '到课', 2: '迟到', 3: '请假', 4: '缺勤', 5: '已作废' }
const LEAVE_STATUS: Record<number, string> = { 1: '待审核', 2: '已通过', 3: '已拒绝', 4: '已撤回', 5: '已失效' }
const CHANGE_TYPE: Record<number, string> = { 1: '停课', 2: '复课', 3: '转班' }

function statusText(s?: number) {
  return s === 1 ? '在读' : s === 2 ? '停课' : s === 4 ? '退班' : '未知'
}
function statusType(s?: number): 'success' | 'warning' | 'info' | 'danger' {
  return s === 1 ? 'success' : s === 2 ? 'warning' : s === 4 ? 'info' : 'danger'
}
function enrollStatusText(s?: number) {
  return s != null ? ENROLL_STATUS[s] ?? '未知' : '未知'
}
function enrollStatusType(s?: number): 'warning' | 'primary' | 'success' | 'danger' | 'info' {
  if (s === 1) return 'warning'
  if (s === 2) return 'primary'
  if (s === 3) return 'success'
  if (s === 4) return 'danger'
  return 'info'
}
function flowTypeText(t?: number) {
  return t != null ? FLOW_TYPE[t] ?? '其他' : '其他'
}
function attStatusText(s?: number) {
  return s != null ? ATT_STATUS[s] ?? '未知' : '未知'
}
function attStatusType(s?: number): 'success' | 'warning' | 'info' | 'danger' {
  return s === 1 ? 'success' : s === 2 ? 'warning' : s === 3 ? 'info' : 'danger'
}
function leaveStatusText(s?: number) {
  return s != null ? LEAVE_STATUS[s] ?? '未知' : '未知'
}
function leaveStatusType(s?: number): 'warning' | 'success' | 'danger' | 'info' {
  if (s === 1) return 'warning'
  if (s === 2) return 'success'
  if (s === 4 || s === 5) return 'info'
  return 'danger'
}
function changeTypeText(t?: number) {
  return t != null ? CHANGE_TYPE[t] ?? '异动' : '异动'
}
function lessonLabel(lessonId?: number) {
  if (!lessonId) return '-'
  const info = p.value?.lessonInfo?.[String(lessonId)] || p.value?.lessonInfo?.[lessonId as any]
  if (!info) return `课次 #${lessonId}`
  return `${info.lessonDate || ''} ${String(info.startTime || '').slice(0, 5)}-${String(info.endTime || '').slice(0, 5)} · ${info.courseName || ''} ${info.className || ''}`.trim()
}

// ---- 成长报告（V21）----
function reportStats(row: any): any {
  if (row?.stats && typeof row.stats === 'object') return row.stats
  if (!row?.statsJson) return {}
  try {
    return JSON.parse(row.statsJson) || {}
  } catch {
    return {}
  }
}
function reportPeriod(row: any) {
  const start = row?.periodStart || ''
  if (row?.periodType === 2) return `${start} ~ ${row?.periodEnd || ''} 学期`
  const parts = String(start).split('-')
  return parts.length >= 2 ? `${parts[0]}年${Number(parts[1])}月` : '阶段报告'
}
function reportAttendance(row: any) {
  const rate = Number(reportStats(row)?.attendance?.rate)
  return Number.isFinite(rate) ? `${Math.round(rate * 100)}%` : '-'
}
function reportStat(row: any, key: string) {
  const value = reportStats(row)?.[key]
  return value != null ? value : '-'
}
function reportHomeworkScore(row: any) {
  const homework = reportStats(row)?.homework || {}
  const parts: string[] = []
  if (homework.numericCount > 0) parts.push(`数字 ${homework.numericAvg}（${homework.numericCount}次）`)
  if (homework.gradeCount > 0) parts.push(`等级折算 ${homework.gradeAvg}（${homework.gradeCount}次）`)
  if (homework.otherCount > 0) parts.push(`文字 ${homework.otherCount}`)
  return parts.length ? parts.join(' / ') : '-'
}

async function load() {
  loading.value = true
  try {
    const res = await studentApi.portrait(studentId)
    p.value = res.data
    await loadTrend()
  } catch (e) {
    showError(e, '加载学员详情失败')
  } finally {
    loading.value = false
  }
}

onMounted(() => {
  load()
  window.addEventListener('resize', handleResize)
})

onUnmounted(() => {
  window.removeEventListener('resize', handleResize)
  trendChart?.dispose()
  trendChart = null
})
</script>

<style scoped>
.block { margin-top: 12px; }
.header-left { display: flex; align-items: center; gap: 12px; }
.title { margin: 0; }
.page-header { display: flex; align-items: center; justify-content: space-between; }
.card-title { font-size: 14px; font-weight: 600; }
.trend-chart { width: 100%; height: 240px; }
.trend-empty { padding: 48px 0; text-align: center; color: #909399; font-size: 13px; }
.rel-row { display: flex; align-items: center; gap: 8px; margin-top: 10px; flex-wrap: wrap; }
.rel-label { color: #909399; font-size: 13px; }
.rel-tag { margin-right: 4px; }
.muted { color: #909399; font-size: 13px; }
.sub-title { margin: 16px 0 8px; font-size: 14px; font-weight: 600; }
</style>
