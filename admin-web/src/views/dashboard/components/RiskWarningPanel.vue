<template>
  <div class="risk-panel">
    <!-- 风险分布总览 chips -->
    <div class="risk-chips">
      <div class="risk-chip total">
        <div class="chip-num">{{ summary.total }}</div>
        <div class="chip-label">风险学员总数</div>
      </div>
      <div class="risk-chip high">
        <div class="chip-num">{{ summary.high }}</div>
        <div class="chip-label">高风险（优先联系）</div>
      </div>
      <div class="risk-chip medium">
        <div class="chip-num">{{ summary.medium }}</div>
        <div class="chip-label">中风险（本周跟进）</div>
      </div>
      <div class="risk-chip low">
        <div class="chip-num">{{ summary.low }}</div>
        <div class="chip-label">低风险（观察）</div>
      </div>
    </div>

    <!-- 筛选栏 -->
    <div class="risk-filter-bar">
      <el-input v-model="filters.keyword" placeholder="搜索学员姓名" clearable style="width: 160px" @change="search" />
      <el-select v-model="filters.level" placeholder="全部风险档" clearable style="width: 130px" @change="search">
        <el-option label="高风险" value="HIGH" />
        <el-option label="中风险" value="MEDIUM" />
        <el-option label="低风险" value="LOW" />
      </el-select>
      <el-select v-if="canOperate" v-model="filters.classId" placeholder="全部班级" clearable style="width: 150px" @change="search">
        <el-option v-for="c in classOptions" :key="c.id" :label="c.className" :value="c.id" />
      </el-select>
      <el-select v-if="canOperate" v-model="filters.courseId" placeholder="全部课程" clearable style="width: 140px" @change="search">
        <el-option v-for="c in courseOptions" :key="c.id" :label="c.name" :value="c.id" />
      </el-select>
      <el-select v-model="filters.followUpStatus" placeholder="全部跟进状态" clearable style="width: 140px" @change="search">
        <el-option label="待跟进" :value="0" />
        <el-option label="已跟进" :value="1" />
        <el-option label="暂不跟进" :value="2" />
      </el-select>
      <el-button type="primary" plain size="small" @click="search">查询</el-button>
    </div>

    <!-- 操作栏 -->
    <div v-if="canOperate" class="risk-actions">
      <el-button type="primary" size="small" :disabled="!selectedRows.length" @click="handleNotify">
        一键站内通知家长（{{ selectedRows.length }}）
      </el-button>
      <el-button type="success" size="small" :disabled="!selectedRows.length" @click="handleMarkFollowed">
        标记为已跟进
      </el-button>
      <el-button type="warning" plain size="small" @click="openBacktest">评分回测</el-button>
    </div>

    <!-- 名单表格 -->
    <el-table v-if="canOperate" v-loading="loading" :data="list" border stripe size="small"
              @selection-change="onSelectionChange" style="width: 100%">
      <el-table-column v-if="canOperate" type="selection" width="45" />
      <el-table-column prop="studentName" label="学员" width="90" />
      <el-table-column prop="className" label="班级" width="110" />
      <el-table-column prop="courseName" label="课程" width="100" />
      <el-table-column label="风险分" width="70" align="center">
        <template #default="{ row }">
          <span :class="riskClass(row.riskLevel)">{{ row.riskScore }}</span>
        </template>
      </el-table-column>
      <el-table-column label="档位" width="75" align="center">
        <template #default="{ row }">
          <el-tag :type="tagType(row.riskLevel)" size="small">{{ levelLabel(row.riskLevel) }}</el-tag>
        </template>
      </el-table-column>
      <el-table-column label="最近到课" width="95">
        <template #default="{ row }">{{ row.lastAttendDate || '从未到课' }}</template>
      </el-table-column>
      <el-table-column label="28天缺勤" width="90" align="center">
        <template #default="{ row }">
          {{ row.absentCount28d ?? 0 }}/{{ row.scheduledCount28d ?? 0 }}
          <span v-if="row.absenceRate28d">({{ row.absenceRate28d }}%)</span>
        </template>
      </el-table-column>
      <el-table-column label="剩余/总课时" width="100" align="center">
        <template #default="{ row }">
          {{ row.remainingLessons ?? 0 }}/{{ row.totalLessons ?? 0 }}
        </template>
      </el-table-column>
      <el-table-column label="到期日" width="95">
        <template #default="{ row }">{{ row.expireDate || '—' }}</template>
      </el-table-column>
      <el-table-column prop="suggestedAction" label="建议动作" min-width="150" />
      <el-table-column label="跟进状态" width="110">
        <template #default="{ row }">
          <span>{{ followLabel(row.followUpStatus) }}</span>
        </template>
      </el-table-column>
      <el-table-column label="操作" width="130" fixed="right">
        <template #default="{ row }">
          <el-button size="small" type="primary" plain @click="openFollowUpDialog(row)">跟进</el-button>
          <el-button size="small" @click="openHistory(row)">历史</el-button>
        </template>
      </el-table-column>
      <template #empty>
        <span>当前条件下暂无流失风险学员</span>
      </template>
    </el-table>

    <div v-if="canOperate" class="risk-pager">
      <el-pagination
        layout="total, prev, pager, next"
        :total="total"
        :page-size="pageSize"
        :current-page="pageNum"
        @current-change="onPageChange"
      />
      <ExportButton url="/export/risk-students" filename="流失预警名单.xlsx" label="导出名单"
                    type="warning" :params="exportParams" />
    </div>
    <div v-else class="risk-readonly-hint">
      财务仅可查看风险统计口径；风险名单明细与导出需超级管理员 / 教务管理员操作。
    </div>

    <el-dialog title="风险跟进" v-model="followUpDialogVisible" width="480px">
      <el-form :model="followUpForm" label-width="100px">
        <el-form-item label="学员">
          <span>{{ followUpTarget?.studentName || '—' }}</span>
        </el-form-item>
        <el-form-item label="跟进状态">
          <el-select v-model="followUpForm.status" style="width:100%">
            <el-option label="待跟进" :value="0" />
            <el-option label="已跟进" :value="1" />
            <el-option label="暂不跟进" :value="2" />
          </el-select>
        </el-form-item>
        <el-form-item label="结果归因">
          <el-select v-model="followUpForm.resultType" placeholder="可选" clearable style="width:100%">
            <el-option v-for="opt in resultTypeOptions" :key="opt.value" :label="opt.label" :value="opt.value" />
          </el-select>
        </el-form-item>
        <el-form-item label="下次回访">
          <el-date-picker v-model="followUpForm.nextFollowUpAt" type="datetime" value-format="YYYY-MM-DDTHH:mm:ss" placeholder="可选" style="width:100%" />
        </el-form-item>
        <el-form-item label="跟进备注">
          <el-input v-model="followUpForm.remark" type="textarea" :rows="3" maxlength="500" placeholder="沟通要点、家长意向…" />
        </el-form-item>
      </el-form>
      <template #footer>
        <el-button @click="followUpDialogVisible = false">取消</el-button>
        <el-button type="primary" :loading="followUpSaving" @click="saveFollowUp">保存跟进</el-button>
      </template>
    </el-dialog>

    <el-dialog title="跟进历史" v-model="historyVisible" width="560px">
      <div v-if="historyLoading" style="padding:20px;text-align:center;color:#909399">加载中…</div>
      <div v-else-if="history.length === 0" style="padding:20px;text-align:center;color:#909399">暂无跟进历史</div>
      <div v-else class="history-list">
        <div v-for="h in history" :key="h.id" class="history-item">
          <div class="history-head">
            <el-tag size="small" :type="h.riskLevel === 'HIGH' ? 'danger' : h.riskLevel === 'MEDIUM' ? 'warning' : 'info'">
              {{ h.riskLevel || '未知' }} {{ h.riskScore != null ? h.riskScore + '分' : '' }}
            </el-tag>
            <span class="history-result">{{ resultLabel(h.resultType) }}</span>
            <span class="history-time">{{ fmtTime(h.createTime) }}</span>
          </div>
          <div class="history-remark">{{ h.remark || '—' }}</div>
          <div class="history-next" v-if="h.nextFollowUpAt">下次回访：{{ h.nextFollowUpAt }}</div>
        </div>
      </div>
    </el-dialog>

    <!-- 流失评分回测：退班前 30 天按现有五因子重算，只读 -->
    <el-dialog title="流失评分回测" v-model="backtestVisible" width="920px">
      <div v-if="backtestLoading" style="padding:20px;text-align:center;color:#909399">计算中…</div>
      <template v-else-if="backtest">
        <el-alert v-if="!backtest.sufficient" :title="backtest.message" type="warning"
                  :closable="false" show-icon style="margin-bottom:12px" />
        <div class="backtest-summary">
          <div class="backtest-metric">
            <span class="metric-value">{{ fmtPercent(backtest.highRiskHitRate) }}</span>
            <span class="metric-label">高风险命中率</span>
          </div>
          <div class="backtest-metric">
            <span class="metric-value">{{ fmtPercent(backtest.top20Recall) }}</span>
            <span class="metric-label">前 20% 召回率</span>
          </div>
          <div class="backtest-metric">
            <span class="metric-value">{{ fmtPercent(backtest.highRiskCoverage) }}</span>
            <span class="metric-label">高风险覆盖率</span>
          </div>
          <div class="backtest-metric">
            <span class="metric-value">{{ backtest.churnSampleSize }}/{{ backtest.activeSampleSize }}</span>
            <span class="metric-label">退班样本 / 在班对照</span>
          </div>
        </div>
        <div class="backtest-scope">
          时间范围：{{ backtest.sampleStartDate || '—' }} 至 {{ backtest.sampleEndDate || '—' }}；
          总样本 {{ backtest.totalSampleSize }}；
          高风险 {{ backtest.highRiskChurnCount }}/{{ backtest.highRiskCount }} 为退班；
          前 20%（{{ backtest.top20Count }} 人）中命中 {{ backtest.top20ChurnCount }} 名退班学员。
        </div>
        <el-table :data="backtest.items" border size="small" max-height="420" style="margin-top:10px">
          <el-table-column prop="rank" label="#" width="50" />
          <el-table-column prop="studentName" label="学员" width="90" />
          <el-table-column prop="className" label="班级" width="110" />
          <el-table-column label="样本" width="80">
            <template #default="{ row }">
              <el-tag :type="row.churned ? 'danger' : 'success'" size="small">
                {{ row.churned ? '退班' : '在班' }}
              </el-tag>
            </template>
          </el-table-column>
          <el-table-column prop="referenceDate" label="基准日" width="105" />
          <el-table-column prop="riskScore" label="风险分" width="70" />
          <el-table-column label="档位" width="70">
            <template #default="{ row }">
              <el-tag :type="tagType(row.riskLevel)" size="small">{{ levelLabel(row.riskLevel) }}</el-tag>
            </template>
          </el-table-column>
          <el-table-column label="五因子" min-width="130">
            <template #default="{ row }">
              F1{{ row.f1 }} F2{{ row.f2 }} F3{{ row.f3 }} F4{{ row.f4 }} F5{{ row.f5 }}
            </template>
          </el-table-column>
          <el-table-column prop="lastAttendDate" label="最近到课" width="105" />
        </el-table>
        <div class="backtest-method">{{ backtest.methodology }}</div>
      </template>
      <template #footer>
        <el-button type="primary" @click="backtestVisible = false">关闭</el-button>
      </template>
    </el-dialog>
  </div>
</template>

<script setup lang="ts">
import { reactive, ref, computed, onMounted } from 'vue'
import { ElMessage } from 'element-plus'
import { statisticsApi } from '@/api/auth'
import { classApi, courseApi } from '@/api/edu'
import ExportButton from '@/components/ExportButton.vue'
import { useAuthStore } from '@/stores/auth'
import { showError } from '@/utils/error'
import type { ClassGroup, Course, PageParams, RiskBacktest, RiskFollowupLogItem, RiskStudentRow } from '@/types'

const authStore = useAuthStore()
// 跟进/通知动作仅教务管理员、超级管理员可操作（财务管理员仅查看统计口径）
const canOperate = computed(() => ['SUPER_ADMIN', 'EDU_ADMIN'].includes(authStore.roleCode))

const list = ref<RiskStudentRow[]>([])
const total = ref(0)
const loading = ref(false)
const pageNum = ref(1)
const pageSize = ref(10)
const summary = reactive({ total: 0, high: 0, medium: 0, low: 0 })
const filters = reactive({
  keyword: '',
  level: '' as string,
  classId: null as number | null,
  courseId: null as number | null,
  followUpStatus: null as number | null,
})
const classOptions = ref<ClassGroup[]>([])
const courseOptions = ref<Course[]>([])
const selectedRows = ref<RiskStudentRow[]>([])

const resultTypeOptions = [
  { value: 'RENEWED', label: '续费' },
  { value: 'OBSERVING', label: '继续观察' },
  { value: 'TRANSFERRED', label: '转班' },
  { value: 'REFUNDED', label: '退费' },
  { value: 'LOST', label: '流失' },
  { value: 'OTHER', label: '其他' },
]

const followUpDialogVisible = ref(false), followUpSaving = ref(false)
const followUpTarget = ref<RiskStudentRow | null>(null)
const followUpForm = reactive<{ status: number; resultType: string; nextFollowUpAt: string; remark: string }>({
  status: 1, resultType: '', nextFollowUpAt: '', remark: '',
})

const historyVisible = ref(false), historyLoading = ref(false)
const history = ref<RiskFollowupLogItem[]>([])

const backtestVisible = ref(false), backtestLoading = ref(false)
const backtest = ref<RiskBacktest | null>(null)

const exportParams = computed(() => ({
  level: filters.level || undefined,
  classId: filters.classId ?? undefined,
  courseId: filters.courseId ?? undefined,
}))

function riskClass(level: string): string {
  if (level === 'HIGH') return 'score-high'
  if (level === 'MEDIUM') return 'score-medium'
  return 'score-low'
}
function levelLabel(level: string): string {
  const map: Record<string, string> = { HIGH: '高', MEDIUM: '中', LOW: '低' }
  return map[level] || level || ''
}
function tagType(level: string): string {
  const map: Record<string, string> = { HIGH: 'danger', MEDIUM: 'warning', LOW: 'info' }
  return map[level] || 'info'
}
function followLabel(status: number | null): string {
  const map: Record<number, string> = { 0: '待跟进', 1: '已跟进', 2: '暂不跟进' }
  return status == null ? '待跟进' : map[status] || '待跟进'
}
function fmtPercent(value?: number | null): string {
  return value == null ? '—' : `${value}%`
}

async function openBacktest() {
  backtestVisible.value = true
  backtestLoading.value = true
  backtest.value = null
  try {
    const res = await statisticsApi.riskBacktest()
    backtest.value = res.data || null
  } catch (e) {
    showError(e, '评分回测加载失败')
  } finally {
    backtestLoading.value = false
  }
}

async function loadSummary() {
  try {
    const res = await statisticsApi.riskSummary()
    const d = res.data || {}
    Object.assign(summary, { total: d.total || 0, high: d.high || 0, medium: d.medium || 0, low: d.low || 0 })
  } catch (e) {
    showError(e, '风险汇总加载失败')
  }
}

async function loadList() {
  // 财务只能看汇总口径（summary）：后端 list 已只放行超管/教务，
  // 不跳过会必然 403。跳过同时清空列表，避免残留上一次的数据
  if (!canOperate.value) { list.value = []; total.value = 0; return }
  loading.value = true
  try {
    const params: PageParams = { pageNum: pageNum.value, pageSize: pageSize.value }
    if (filters.keyword?.trim()) params.keyword = filters.keyword.trim()
    if (filters.level) params.level = filters.level
    if (filters.classId) params.classId = filters.classId
    if (filters.courseId) params.courseId = filters.courseId
    if (filters.followUpStatus !== null && filters.followUpStatus !== undefined) {
      params.followUpStatus = filters.followUpStatus
    }
    const res = await statisticsApi.riskWarnings(params)
    list.value = res.data?.records || []
    total.value = res.data?.total || 0
  } catch (e) {
    showError(e, '流失预警名单加载失败')
  } finally {
    loading.value = false
  }
}

async function loadOptions() {
  try {
    const [clRes, cuRes] = await Promise.all([
      classApi.list({ pageNum: 1, pageSize: 200 }),
      courseApi.list({ pageNum: 1, pageSize: 200 }),
    ])
    classOptions.value = clRes.data?.records || []
    courseOptions.value = cuRes.data?.records || []
  } catch {
    // 选项加载失败不阻塞主名单
  }
}

function search() {
  pageNum.value = 1
  loadList()
}
function onPageChange(p: number) {
  pageNum.value = p
  loadList()
}
function onSelectionChange(rows: RiskStudentRow[]) {
  selectedRows.value = rows
}

function resultLabel(value?: string | null): string {
  return resultTypeOptions.find(o => o.value === value)?.label || (value || '未归因')
}
function fmtTime(t?: string | null): string {
  return t ? String(t).replace('T', ' ').slice(0, 16) : ''
}

function openFollowUpDialog(row: RiskStudentRow) {
  followUpTarget.value = row
  followUpForm.status = row.followUpStatus ?? 1
  followUpForm.resultType = ''
  followUpForm.nextFollowUpAt = ''
  followUpForm.remark = row.followUpRemark || ''
  followUpDialogVisible.value = true
}

async function saveFollowUp() {
  if (!followUpTarget.value?.studentId) return
  followUpSaving.value = true
  try {
    await statisticsApi.riskFollowUp(followUpTarget.value.studentId, {
      status: followUpForm.status,
      remark: followUpForm.remark || undefined,
      resultType: followUpForm.resultType || undefined,
      nextFollowUpAt: followUpForm.nextFollowUpAt || undefined,
    })
    ElMessage.success('跟进已记录')
    followUpDialogVisible.value = false
    loadSummary()
    loadList()
  } catch (e) {
    showError(e, '跟进保存失败')
  } finally {
    followUpSaving.value = false
  }
}

async function openHistory(row: RiskStudentRow) {
  if (!row.studentId) return
  historyVisible.value = true
  historyLoading.value = true
  history.value = []
  try {
    const res = await statisticsApi.riskFollowupLogs(row.studentId)
    history.value = res.data || []
  } catch (e) {
    showError(e, '跟进历史加载失败')
  } finally {
    historyLoading.value = false
  }
}

async function handleMarkFollowed() {
  const ids = selectedRows.value.map((r) => r.studentId!)
  try {
    for (const id of ids) {
      await statisticsApi.riskFollowUp(id, { status: 1, remark: '批量标记已跟进' })
    }
    ElMessage.success(`已标记 ${ids.length} 名学员为已跟进`)
    loadSummary()
    loadList()
  } catch (e) {
    showError(e, '标记失败')
  }
}

async function handleNotify() {
  const ids = selectedRows.value.map((r) => r.studentId!)
  try {
    const res = await statisticsApi.riskNotify({ studentIds: ids })
    const n = res.data?.notifiedParentCount ?? 0
    ElMessage.success(`已向 ${n} 位家长发送站内提醒`)
  } catch (e) {
    showError(e, '通知发送失败')
  }
}

onMounted(() => {
  // 班级/课程下拉依赖 /edu/classes、/edu/courses（后端仅放行 SUPER_ADMIN/EDU_ADMIN），
  // 财务等只读角色跳过加载，避免首屏闪现"无权访问该接口"
  if (canOperate.value) {
    loadOptions()
  }
  loadSummary()
  loadList()
})
</script>

<style scoped>
.risk-panel { padding: 4px 0; }
.risk-chips { display: flex; gap: 16px; margin-bottom: 14px; flex-wrap: wrap; }
.risk-chip {
  min-width: 140px; padding: 12px 16px; border-radius: 8px; background: #f5f7fa; text-align: center;
}
.risk-chip.total { background: #ecf5ff; }
.risk-chip.high { background: #fef0f0; }
.risk-chip.medium { background: #fdf6ec; }
.risk-chip.low { background: #f4f4f5; }
.chip-num { font-size: 28px; font-weight: 700; color: #303133; }
.risk-chip.high .chip-num { color: #f56c6c; }
.risk-chip.medium .chip-num { color: #e6a23c; }
.risk-chip.low .chip-num { color: #909399; }
.chip-label { font-size: 12px; color: #606266; margin-top: 4px; }
.risk-filter-bar { display: flex; gap: 8px; flex-wrap: wrap; margin-bottom: 10px; }
.risk-actions { margin-bottom: 10px; }
.score-high { color: #f56c6c; font-weight: 700; }
.score-medium { color: #e6a23c; font-weight: 700; }
.score-low { color: #909399; }
.risk-pager { display: flex; justify-content: space-between; align-items: center; margin-top: 12px; }
.risk-readonly-hint { margin-top: 12px; padding: 8px 12px; font-size: 12px; color: #909399; background: #FAF8F5; border-radius: 6px; }
.history-list { max-height: 420px; overflow-y: auto; }
.history-item { padding: 10px 4px; border-bottom: 1px solid #ebeef5; }
.history-head { display: flex; align-items: center; gap: 8px; }
.history-result { font-size: 12px; color: #0E7490; background: #ecfeff; padding: 1px 8px; border-radius: 10px; }
.history-time { margin-left: auto; font-size: 12px; color: #909399; }
.history-remark { margin-top: 6px; font-size: 13px; color: #303133; }
.history-next { margin-top: 4px; font-size: 12px; color: #e6a23c; }
.backtest-summary { display: flex; gap: 12px; flex-wrap: wrap; }
.backtest-metric {
  flex: 1; min-width: 140px; padding: 12px; text-align: center;
  background: #f5f7fa; border-radius: 8px;
}
.metric-value { display: block; font-size: 24px; font-weight: 700; color: #0E7490; }
.metric-label { display: block; margin-top: 4px; font-size: 12px; color: #909399; }
.backtest-scope { margin-top: 10px; font-size: 12px; color: #606266; line-height: 1.6; }
.backtest-method { margin-top: 10px; font-size: 12px; color: #909399; line-height: 1.5; }
</style>
