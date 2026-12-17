<template>
  <div>
    <!-- 页面标题 -->
    <div class="page-header">
      <h3>薪资管理</h3>
      <span class="page-desc">维护教师薪资规则、按月核算并跟踪发放状态</span>
    </div>

    <el-tabs v-model="activeTab" class="salary-tabs">
      <!-- ========== 薪资规则 Tab ========== -->
      <el-tab-pane label="薪资规则" name="rules">
        <el-card shadow="never" class="filter-card">
          <el-form inline :model="{ keyword }" @submit.prevent>
            <el-form-item label="教师姓名">
              <el-input v-model="keyword" placeholder="搜索教师" clearable style="width: 220px" @keyup.enter="handleSearch" />
            </el-form-item>
            <el-form-item>
              <el-button type="primary" :icon="Search" @click="handleSearch">搜索</el-button>
              <el-button :icon="Refresh" @click="resetSearch">重置</el-button>
            </el-form-item>
            <el-form-item style="margin-left: auto">
              <el-button type="primary" :icon="Plus" @click="showRuleDialog(null)">新增规则</el-button>
            </el-form-item>
          </el-form>
        </el-card>

        <el-table :data="rules" v-loading="rulesLoading" border stripe
                  style="margin-top: 12px"
                  @sort-change="handleSortChange($event, 'rules')">
          <el-table-column prop="id" label="ID" width="60" sortable="custom" />
          <el-table-column prop="teacherName" label="教师" min-width="100" />
          <el-table-column prop="courseName" label="课程" min-width="120" />
          <el-table-column prop="lessonUnitPrice" label="课时单价" width="120" align="right">
            <template #default="{ row }">¥ {{ row.lessonUnitPrice || 0 }}</template>
          </el-table-column>
          <el-table-column prop="substituteRate" label="代课系数" width="100" align="right" />
          <el-table-column label="操作" width="80" fixed="right">
            <template #default="{ row }">
              <div style="display: flex; gap: 4px; white-space: nowrap; align-items: center">
                <el-button size="small" link type="primary" @click="showRuleDialog(row)">编辑</el-button>
              </div>
            </template>
          </el-table-column>
          <template #empty>
            <EmptyState description="暂无薪资规则" action-text="新增规则" @action="showRuleDialog(null)" />
          </template>
        </el-table>
        <el-pagination style="margin-top: 12px; justify-content: flex-end" size="small"
          v-model:current-page="rulesPage" v-model:page-size="rulesPageSize"
          :total="rulesTotal" layout="sizes, total, prev, pager, next, jumper" :page-sizes="[10, 20, 50, 100]" @change="loadRules" />

        <el-dialog :title="editingRule?.id ? '编辑规则' : '新增规则'" v-model="ruleVisible" width="420px">
          <el-form :model="ruleForm" label-width="90px">
            <el-form-item label="教师" required>
              <!-- 后端 updateSalaryRule 强制忽略 teacherId/courseId（防止历史薪资重算错用费率），编辑态禁用 -->
              <el-select v-model="ruleForm.teacherId" placeholder="请选择教师" filterable style="width:100%" :disabled="!!editingRule?.id">
                <el-option v-for="t in teacherList" :key="t.id" :label="t.realName || t.username" :value="t.id">
                  <span>{{ t.realName || t.username }}</span>
                  <el-tag v-for="sp in (t.specialties || [])" :key="sp.id"
                          size="small" type="info" style="margin-left:4px;font-size:10px">
                    {{ sp.name }}
                  </el-tag>
                </el-option>
              </el-select>
            </el-form-item>
            <el-form-item label="课程" required>
              <el-select v-model="ruleForm.courseId" placeholder="请选择课程" filterable style="width:100%" :disabled="!!editingRule?.id">
                <el-option v-for="c in courseList" :key="c.id" :label="c.name" :value="c.id" />
              </el-select>
            </el-form-item>
            <el-form-item label="课时单价">
              <el-input-number v-model="ruleForm.lessonUnitPrice" :min="0.01" :precision="2" style="width:100%" />
            </el-form-item>
            <el-form-item label="代课系数">
              <el-input-number v-model="ruleForm.substituteRate" :min="0.01" :precision="2" :step="0.1" style="width:100%" />
            </el-form-item>
          </el-form>
          <template #footer>
            <el-button @click="ruleVisible = false">取消</el-button>
            <el-button type="primary" @click="saveRule" :loading="ruleSaving">保存</el-button>
          </template>
        </el-dialog>
      </el-tab-pane>

      <!-- ========== 薪资列表 Tab ========== -->
      <el-tab-pane label="薪资列表" name="salaries">
        <!-- 1. 核算区 -->
        <el-card shadow="never" class="calc-card">
          <template #header>
            <div class="card-header">
              <span class="card-title">月度薪资核算</span>
              <span class="card-tip">按月统计每位教师的主讲 / 代课课时，并叠加奖金生成应发工资</span>
            </div>
          </template>
          <el-form inline @submit.prevent>
            <el-form-item label="教师" required>
              <el-select v-model="calcTeacherId" placeholder="选择教师" filterable style="width: 180px">
                <el-option v-for="t in teacherList" :key="t.id" :label="t.realName || t.username" :value="t.id">
                  <span>{{ t.realName || t.username }}</span>
                  <el-tag v-for="sp in (t.specialties || [])" :key="sp.id"
                          size="small" type="info" style="margin-left:4px;font-size:10px">
                    {{ sp.name }}
                  </el-tag>
                </el-option>
              </el-select>
            </el-form-item>
            <el-form-item label="月份" required>
              <el-date-picker v-model="calcMonthDate" type="month" placeholder="选择月份" value-format="YYYY-MM"
                              style="width: 140px" />
            </el-form-item>
            <el-form-item label="奖金">
              <el-input-number v-model="calcBonus" :min="0" :precision="2" :step="50" style="width: 160px" placeholder="0.00">
                <template #prefix>¥</template>
              </el-input-number>
            </el-form-item>
            <el-form-item>
              <el-button type="primary" :icon="Coin" :loading="calculating" @click="handleCalculate">核算薪资</el-button>
              <el-button type="success" :icon="MagicStick" :loading="batchCalculating" @click="handleBatchCalculate">一键结算本月</el-button>
            </el-form-item>
          </el-form>
        </el-card>

        <!-- 2. 概览卡片（基于全量数据，不受列表筛选影响） -->
        <div class="stat-row">
          <div class="stat-card" v-for="s in statCards" :key="s.label">
            <div class="stat-label">{{ s.label }}</div>
            <div class="stat-value" :style="{ color: s.color }">{{ s.value }}</div>
            <div class="stat-extra" v-if="s.extra">{{ s.extra }}</div>
          </div>
        </div>

        <!-- 2.5 按月统计 -->
        <el-card v-if="monthlyStats.length" shadow="never" class="monthly-card">
          <template #header>
            <div class="card-header">
              <span class="card-title">按月统计</span>
              <span class="card-tip">点击月份可快速筛选下方列表</span>
            </div>
          </template>
          <div class="monthly-grid">
            <div v-for="m in monthlyStats" :key="m.month"
                 class="monthly-item"
                 :class="{ active: filterMonth === m.month }"
                 @click="filterMonth = filterMonth === m.month ? null : m.month">
              <div class="m-head">
                <span class="m-month">{{ m.month }}</span>
                <span class="m-total">¥ {{ m.totalAmount.toFixed(2) }}</span>
              </div>
              <div class="m-body">
                <div class="m-row">
                  <span class="m-dot dot-primary"></span><span>待确认 {{ m.cntByStatus[1] }}</span>
                </div>
                <div class="m-row">
                  <span class="m-dot dot-success"></span><span>已确认 {{ m.cntByStatus[2] }}</span>
                </div>
                <div class="m-row">
                  <span class="m-dot dot-warning"></span><span>已发放 {{ m.cntByStatus[3] }}</span>
                </div>
                <div v-if="m.cntByStatus[4]" class="m-row">
                  <span class="m-dot dot-info"></span><span>已撤销 {{ m.cntByStatus[4] }}</span>
                </div>
              </div>
            </div>
          </div>
        </el-card>

        <!-- 3. 筛选 + 列表 -->
        <el-card shadow="never" class="list-card">
          <template #header>
            <div class="card-header">
              <span class="card-title">薪资记录</span>
              <div class="list-filters">
                <el-select v-model="filterStatus" placeholder="状态筛选" clearable style="width: 130px" size="default">
                  <el-option v-for="opt in statusOptions" :key="opt.value" :label="opt.label" :value="opt.value" />
                </el-select>
                <el-select v-model="filterMonth" placeholder="月份筛选" clearable style="width: 140px" size="default">
                  <el-option v-for="m in availableMonths" :key="m" :label="m" :value="m" />
                </el-select>
                <el-button :icon="Refresh" @click="resetListFilter" size="default">重置</el-button>
                <template v-if="canSalary">
                  <el-button type="success" size="default" :disabled="!selectedRows.length"
                             :loading="batchConfirming" @click="handleBatchConfirm">
                    批量确认（{{ selectedRows.length }}）
                  </el-button>
                  <el-button type="warning" size="default" :disabled="!selectedRows.length"
                             :loading="batchPaying" @click="handleBatchPay">
                    批量发放（{{ selectedRows.length }}）
                  </el-button>
                </template>
                <ExportButton url="/export/salaries" :params="{ month: filterMonth || '' }"
                              label="导出薪资" type="primary" size="default" />
              </div>
            </div>
          </template>

          <el-table ref="salaryTableRef" :data="salaries" v-loading="salariesLoading" border stripe
                    empty-text="暂无符合条件的薪资记录"
                    @sort-change="handleSortChange($event, 'salaries')"
                    @selection-change="onSelectionChange">
            <el-table-column type="selection" width="45" />
            <el-table-column prop="id" label="ID" width="60" sortable="custom" />
            <el-table-column prop="teacherName" label="教师" min-width="100" />
            <el-table-column prop="salaryMonth" label="月份" width="100" sortable="custom">
              <template #default="{ row }">
                <el-tag effect="plain" round>{{ row.salaryMonth }}</el-tag>
                <el-tooltip
                  v-if="isHistoricalCaliber(row.salaryMonth)"
                  content="历史口径：当时考勤未完整录入，金额按原薪资单保留、未按现行考勤口径重算，待业务确认"
                  placement="top">
                  <el-tag size="small" type="warning" effect="plain" style="margin-left:4px">历史口径</el-tag>
                </el-tooltip>
              </template>
            </el-table-column>
            <el-table-column prop="lessonCount" label="主讲课时" width="90" align="right" />
            <el-table-column prop="substituteCount" label="代课课时" width="90" align="right" />
            <el-table-column prop="baseAmount" label="基础工资" width="110" align="right">
              <template #default="{ row }">¥ {{ row.baseAmount || 0 }}</template>
            </el-table-column>
            <el-table-column prop="bonusAmount" label="奖金" width="100" align="right">
              <template #default="{ row }">¥ {{ row.bonusAmount || 0 }}</template>
            </el-table-column>
            <el-table-column prop="totalAmount" label="应发工资" width="120" sortable="custom" align="right">
              <template #default="{ row }">
                <span class="total-amount">¥ {{ row.totalAmount || 0 }}</span>
              </template>
            </el-table-column>
            <el-table-column prop="status" label="状态" width="100" align="center">
              <template #default="{ row }">
                <el-tag :type="statusTag(row.status)" effect="light" round>{{ statusLabel(row.status) }}</el-tag>
              </template>
            </el-table-column>
            <el-table-column prop="calcSnapshotTime" label="核算时间" width="170" sortable="custom">
              <template #default="{ row }">
                <span class="time-text">{{ formatTime(row.calcSnapshotTime) }}</span>
              </template>
            </el-table-column>
            <el-table-column label="操作" width="220" fixed="right" align="center">
              <template #default="{ row }">
                <div style="display: flex; gap: 4px; white-space: nowrap; align-items: center; justify-content: center">
                  <el-button v-if="row.status === 1 && canSalary" size="small" type="success" link :loading="operatingId === row.id" :disabled="operatingId !== null" @click="handleConfirm(row.id)">确认</el-button>
                  <el-button v-if="(row.status === 1 || row.status === 2) && canSalary" size="small" type="warning" link :loading="operatingId === row.id" :disabled="operatingId !== null" @click="handleVoid(row.id)">作废</el-button>
                  <el-button v-if="(row.status === 2 || row.status === 3) && canSalary" size="small" type="primary" link :disabled="operatingId !== null" @click="showAdjust(row.id)">调整</el-button>
                  <el-button v-if="row.status === 2 && canSalary" size="small" type="success" link :loading="operatingId === row.id" :disabled="operatingId !== null" @click="handlePay(row.id)">发放</el-button>
                  <span v-if="row.status === 3" class="muted-tip">已发放 · 终态</span>
                  <span v-if="row.status === 4" class="muted-tip">已撤销</span>
                </div>
              </template>
            </el-table-column>
            <template #empty>
              <EmptyState description="暂无符合条件的薪资记录" action-text="重置筛选" @action="resetListFilter" />
            </template>
          </el-table>
          <el-pagination style="margin-top: 12px; justify-content: flex-end" size="small"
            v-model:current-page="salariesPage" v-model:page-size="salariesPageSize"
            :total="salariesTotal" layout="sizes, total, prev, pager, next, jumper" :page-sizes="[10, 20, 50, 100]" @change="loadSalaries" />
        </el-card>

        <el-dialog title="薪资调整" v-model="adjustVisible" width="420px">
          <el-form :model="adjustForm" label-width="90px">
            <el-form-item label="薪资ID"><span>ID: {{ adjustForm.salaryId }}</span></el-form-item>
            <el-form-item label="调整金额">
              <el-input-number v-model="adjustForm.adjustAmount" :precision="2" :step="50" style="width:100%" />
              <span class="form-tip">正数补发 / 负数扣回</span>
            </el-form-item>
            <el-form-item label="原因">
              <el-input v-model="adjustForm.reason" type="textarea" :rows="3" placeholder="请填写调整原因（必填）" />
            </el-form-item>
          </el-form>
          <template #footer>
            <el-button @click="adjustVisible = false">取消</el-button>
            <el-button type="primary" @click="saveAdjust" :loading="adjustSaving">保存</el-button>
          </template>
        </el-dialog>

        <!-- 核算前检查：已完成但无有效考勤的课次 -->
        <el-dialog v-model="gapVisible" title="存在未考勤的已完成课次" width="760px">
          <el-alert
            type="warning" :closable="false" show-icon
            title="以下课次已结课但未录入有效考勤（1-4），核算后不会计入课时/薪资。"
            description="补录入口会跳转考勤管理并预选课次。历史月份若已核实课次实际完成、仅缺历史考勤，可使用「强制核算」；系统会在操作日志记录「强制核算」及月份、教师、课时、金额，供审计追溯。"
          />
          <el-table :data="gapList" size="small" border max-height="340" style="margin-top:12px">
            <el-table-column prop="lessonDate" label="日期" width="110" />
            <el-table-column label="时间" width="130">
              <template #default="{ row }">
                {{ hhmm(row.startTime) || '-' }}<template v-if="row.endTime">-{{ hhmm(row.endTime) }}</template>
              </template>
            </el-table-column>
            <el-table-column prop="className" label="班级" min-width="140" show-overflow-tooltip />
            <el-table-column prop="teacherName" label="教师" width="100" />
            <el-table-column label="类型" width="80">
              <template #default="{ row }">{{ row.substitute ? '代课' : '主讲' }}</template>
            </el-table-column>
            <el-table-column label="操作" width="90">
              <template #default="{ row }">
                <el-button link type="primary" size="small" @click="goSupplement(row)">去补录</el-button>
              </template>
            </el-table-column>
          </el-table>
          <template #footer>
            <el-button @click="gapVisible = false">取消</el-button>
            <el-button type="warning" :loading="calculating || batchCalculating" @click="forceCalculate">
              强制核算
            </el-button>
          </template>
        </el-dialog>

        <!-- 一键结算结果 -->
        <el-dialog v-model="batchResultVisible" title="一键结算结果" width="640px">
          <div v-if="batchResult" class="batch-summary">
            <div class="summary-row">
              <span class="summary-label">结算月份</span>
              <el-tag effect="plain">{{ batchResult.salaryMonth }}</el-tag>
            </div>
            <div class="summary-row">
              <span class="summary-label">教师总数</span>
              <span>{{ batchResult.totalTeachers }}</span>
            </div>
            <div class="summary-stats">
              <div class="stat-block success">
                <div class="stat-num">{{ batchResult.successCount }}</div>
                <div class="stat-name">成功</div>
              </div>
              <div class="stat-block danger">
                <div class="stat-num">{{ batchResult.failedCount }}</div>
                <div class="stat-name">失败</div>
              </div>
              <div class="stat-block primary">
                <div class="stat-num">¥ {{ batchResult.totalAmount }}</div>
                <div class="stat-name">合计应发</div>
              </div>
            </div>
            <template v-if="batchResult.errors?.length">
              <div class="error-title">失败明细</div>
              <el-table :data="batchResult.errors" size="small" max-height="240">
                <el-table-column prop="teacherName" label="教师" />
                <el-table-column prop="message" label="失败原因" />
              </el-table>
            </template>
          </div>
          <template #footer>
            <el-button type="primary" @click="batchResultVisible = false; loadSalaries()">关闭</el-button>
          </template>
        </el-dialog>

        <!-- 批量确认/发放结果：部分失败逐条展示原因 -->
        <BatchResultDialog v-model="batchOpVisible" :title="batchOpTitle" :result="batchOpResult" />
      </el-tab-pane>
    </el-tabs>
  </div>
</template>

<script setup lang="ts">
import { ref, reactive, computed, onMounted, watch } from 'vue'
import { useRouter } from 'vue-router'
import { ElMessage, ElMessageBox } from 'element-plus'
import { Search, Refresh, Plus, Coin, MagicStick } from '@element-plus/icons-vue'
import ExportButton from '@/components/ExportButton.vue'
import EmptyState from '@/components/EmptyState.vue'
import BatchResultDialog from '@/components/BatchResultDialog.vue'
import { salaryApi, financeOptionApi } from '@/api/finance'
import { showError } from '@/utils/error'
import { useAuthStore } from '@/stores/auth'
import { currentYearMonth, hhmm } from '@/utils/date'
import type { BatchOperationResult, Course, SalaryBatchResult, SalaryRule, TeacherInfo, TeacherSalary } from '@/types'

// 按钮级权限：仅持有薪资菜单权限的角色可见行内确认/作废/调整/发放按钮（防御性隐藏，避免点击后 403）
// 单测环境未安装 pinia 时 useAuthStore 不可用，降级为隐藏按钮（后端仍强校验）
const canSalary = computed(() => {
  try { return useAuthStore().canWrite('menu:salary') } catch { return false }
})
const router = useRouter()
const canAttendance = computed(() => useAuthStore().hasPermission('menu:attendance'))
// 2026-06/07 的薪资单产生于历史考勤口径（当时课次考勤不完整），金额不改，页面上标注待业务确认
const HISTORICAL_CALIBER_MONTHS = new Set(['2026-06', '2026-07'])
function isHistoricalCaliber(month?: string) {
  return !!month && HISTORICAL_CALIBER_MONTHS.has(month)
}

const activeTab = ref('rules')

// ---- 规则 Tab ----
const keyword = ref(''), sortField = ref(''), sortOrder = ref('')
const rules = ref<SalaryRule[]>([]), rulesLoading = ref(false), rulesPage = ref(1), rulesPageSize = ref(10), rulesTotal = ref(0)
const ruleVisible = ref(false), ruleSaving = ref(false)
const editingRule = ref<SalaryRule | null>(null)
const teacherList = ref<TeacherInfo[]>([])
const courseList = ref<Course[]>([])
const ruleForm = reactive<Partial<SalaryRule>>({ teacherId: null, courseId: null, lessonUnitPrice: 100, substituteRate: 1.0 })

async function loadOptions() {
  // 财务对 /edu/* 403，改调财务专用只读下拉；allSettled 避免课程失败连累教师
  const [tRes, cRes] = await Promise.allSettled([
    financeOptionApi.teachers(),
    financeOptionApi.courses(),
  ])
  if (tRes.status === 'fulfilled') teacherList.value = (tRes.value.data || []) as any
  if (cRes.status === 'fulfilled') courseList.value = (cRes.value.data || []) as any
  const failed = [tRes, cRes].filter(r => r.status === 'rejected').length
  if (failed) ElMessage.warning(`教师/课程下拉加载失败（${failed} 项）`)
}

async function loadRules() {
  rulesLoading.value = true
  try {
    const res = await salaryApi.rules({
      pageNum: rulesPage.value, pageSize: rulesPageSize.value,
      keyword: keyword.value || undefined,
      sortField: sortField.value || undefined, sortOrder: sortOrder.value || undefined,
    })
    rules.value = res.data.records; rulesTotal.value = res.data.total
  } catch (e) {
    // 原来没有 catch，403 会走全局 unhandledrejection 再弹一次 toast
    showError(e, '加载薪资规则失败')
  } finally { rulesLoading.value = false }
}

function handleSearch() { rulesPage.value = 1; salariesPage.value = 1; loadRules(); loadSalaries() }
function resetSearch() {
  keyword.value = ''; sortField.value = ''; sortOrder.value = ''
  rulesPage.value = 1; salariesPage.value = 1
  filterStatus.value = null; filterMonth.value = null
  activeTab.value === 'rules' ? loadRules() : loadSalaries()
}
function handleSortChange({ prop, order }: { prop: string; order: string | null }, tab: string) {
  sortField.value = order ? prop : ''
  sortOrder.value = order === 'ascending' ? 'asc' : order === 'descending' ? 'desc' : ''
  if (tab === 'rules') { rulesPage.value = 1; loadRules() } else { salariesPage.value = 1; loadSalaries() }
}
function showRuleDialog(row: SalaryRule | null) {
  editingRule.value = row
  if (row) { ruleForm.teacherId = row.teacherId; ruleForm.courseId = row.courseId; ruleForm.lessonUnitPrice = row.lessonUnitPrice; ruleForm.substituteRate = row.substituteRate }
  else { ruleForm.teacherId = null; ruleForm.courseId = null; ruleForm.lessonUnitPrice = 100; ruleForm.substituteRate = 1.0 }
  ruleVisible.value = true
}
async function saveRule() {
  if (!ruleForm.teacherId) { ElMessage.warning('请选择教师'); return }
  if (!ruleForm.courseId) { ElMessage.warning('请选择课程'); return }
  ruleSaving.value = true
  try {
    if (editingRule.value?.id) {
      await salaryApi.updateRule(editingRule.value.id, { ...ruleForm })
    } else {
      await salaryApi.createRule({ ...ruleForm })
    }
    ElMessage.success('保存成功'); ruleVisible.value = false; loadRules()
  } catch (e) { showError(e, '薪资规则保存失败') } finally { ruleSaving.value = false }
}

// ---- 薪资 Tab ----
const salaries = ref<TeacherSalary[]>([]), salariesLoading = ref(false), salariesPage = ref(1), salariesPageSize = ref(10), salariesTotal = ref(0)
const salariesAll = ref<TeacherSalary[]>([])  // 全量数据，供概览卡和按月统计使用，不受分页影响
const calculating = ref(false)
const batchCalculating = ref(false)
const batchResultVisible = ref(false)
const batchResult = ref<SalaryBatchResult | null>(null)
const calcTeacherId = ref<number | null>(null)
// 用本地时区取年月：toISOString() 是 UTC，UTC+8 下每月 1 日 00:00–08:00 会得到
// 「上个月」，一键结算就会算错月份（后端只做非空校验，会照单全收）。
const calcMonthDate = ref<string>(currentYearMonth())
const calcBonus = ref<number>(0)

const filterStatus = ref<number | null>(null)
const filterMonth = ref<string | null>(null)

const adjustVisible = ref(false), adjustSaving = ref(false)
const adjustForm = reactive({ salaryId: 0, adjustAmount: 0, reason: '' })

const statusOptions = [
  { value: 1, label: '待确认' },
  { value: 2, label: '已确认' },
  { value: 3, label: '已发放' },
  { value: 4, label: '已撤销' },
]

function statusLabel(s: number) { const map: Record<number, string> = { 1: '待确认', 2: '已确认', 3: '已发放', 4: '已撤销' }; return map[s] || s }
function statusTag(s: number) { const map: Record<number, string> = { 1: 'primary', 2: 'success', 3: 'success', 4: 'info' }; return map[s] || 'info' }

const availableMonths = computed(() => {
  const set = new Set<string>()
  salariesAll.value.forEach(r => r.salaryMonth && set.add(r.salaryMonth))
  return Array.from(set).sort().reverse()
})

function resetListFilter() {
  filterStatus.value = null
  filterMonth.value = null
  salariesPage.value = 1
  loadSalaries()
}

// 状态/月份筛选变化时重置分页并重新加载（服务端过滤）
watch([filterStatus, filterMonth], () => {
  salariesPage.value = 1
  loadSalaries()
})

// 概览卡片：按全量数据汇总（不受列表筛选影响）
const statCards = computed(() => {
  const data = salariesAll.value
  const total = data.length
  const sumBy = (st: number) => data.filter(r => r.status === st).reduce((s, r) => s + Number(r.totalAmount || 0), 0)
  const cntBy = (st: number) => data.filter(r => r.status === st).length
  return [
    { label: '全部记录', value: total, color: 'var(--neutral-600)', extra: '' },
    { label: '待确认', value: cntBy(1), color: 'var(--brand-primary)', extra: `¥ ${sumBy(1).toFixed(2)}` },
    { label: '已确认', value: cntBy(2), color: 'var(--color-success)', extra: `¥ ${sumBy(2).toFixed(2)}` },
    { label: '已发放', value: cntBy(3), color: 'var(--accent-amber)', extra: `¥ ${sumBy(3).toFixed(2)}` },
    { label: '已撤销', value: cntBy(4), color: 'var(--neutral-400)', extra: `¥ ${sumBy(4).toFixed(2)}` },
  ]
})

// 按月统计：每个月一行
const monthlyStats = computed(() => {
  const groups = new Map<string, { totalAmount: number; cntByStatus: Record<number, number> }>()
  for (const r of salariesAll.value) {
    if (!r.salaryMonth) continue
    let g = groups.get(r.salaryMonth)
    if (!g) {
      g = { totalAmount: 0, cntByStatus: { 1: 0, 2: 0, 3: 0, 4: 0 } }
      groups.set(r.salaryMonth, g)
    }
    g.totalAmount += Number(r.totalAmount || 0)
    g.cntByStatus[r.status as number] = (g.cntByStatus[r.status as number] || 0) + 1
  }
  return Array.from(groups.entries())
    .map(([month, v]) => ({ month, ...v }))
    .sort((a, b) => b.month.localeCompare(a.month))
})

function formatTime(t: string | undefined) {
  if (!t) return '-'
  return t.replace('T', ' ').substring(0, 19)
}

async function loadSalaries() {
  salariesLoading.value = true
  try {
    const res = await salaryApi.list({
      pageNum: salariesPage.value, pageSize: salariesPageSize.value,
      keyword: keyword.value || undefined,
      status: filterStatus.value ?? undefined,
      month: filterMonth.value || undefined,
      sortField: sortField.value || undefined, sortOrder: sortOrder.value || undefined,
    })
    salaries.value = res.data?.records || []
    salariesTotal.value = Number(res.data?.total || 0)
  } finally { salariesLoading.value = false }
  // 同时拉全量数据给概览卡/按月统计（不做分页限制，但最多 500 条兜底）
  loadAllSalaries()
}

/** 拉全量薪资记录用于统计概览，与列表分页解耦 */
async function loadAllSalaries() {
  try {
    const res = await salaryApi.list({ pageNum: 1, pageSize: 500 })
    salariesAll.value = res.data?.records || []
  } catch { /* 非关键，统计失败不影响列表 */ }
}

// ---- 核算前「已完成但无有效考勤」检查（P1） ----
const gapVisible = ref(false), gapList = ref<Array<{
  lessonId: number; className: string; teacherName: string
  lessonDate: string; startTime?: string; endTime?: string; substitute?: boolean
}>>([])
const pendingCalcMode = ref<'single' | 'batch'>('single')

/**
 * 检查未考勤课次：有缺口时打开清单弹窗并阻断本次核算。
 * 检查接口本身失败时不阻断——后端核算接口仍有同样的强制校验兜底。
 */
async function hasAttendanceGaps(teacherId?: number): Promise<boolean> {
  try {
    const res = await salaryApi.attendanceGaps({ month: calcMonthDate.value, teacherId })
    gapList.value = res.data || []
    if (gapList.value.length > 0) {
      gapVisible.value = true
      return true
    }
  } catch { /* 交给核算接口兜底 */ }
  return false
}

async function doCalculate(force: boolean) {
  calculating.value = true
  try {
    const res = await salaryApi.calculate({
      salaryMonth: calcMonthDate.value, teacherId: calcTeacherId.value!,
      bonusAmount: calcBonus.value || 0, force,
    })
    ElMessage.success(`核算完成：主讲${res.data.lessonCount}课时 代课${res.data.substituteCount}课时 应发¥${res.data.totalAmount}`)
    loadSalaries()
  } catch (e) { showError(e, '核算失败') } finally { calculating.value = false }
}

async function doBatchCalculate(force: boolean) {
  batchCalculating.value = true
  try {
    const res = await salaryApi.calculateBatch({
      salaryMonth: calcMonthDate.value, bonusAmount: calcBonus.value || 0, force,
    })
    batchResult.value = res.data
    batchResultVisible.value = true
    loadSalaries()
  } catch (e) { showError(e, '批量结算失败') } finally { batchCalculating.value = false }
}

async function handleCalculate() {
  if (!calcTeacherId.value) { ElMessage.warning('请先选择教师'); return }
  if (!calcMonthDate.value) { ElMessage.warning('请选择月份'); return }
  pendingCalcMode.value = 'single'
  if (await hasAttendanceGaps(calcTeacherId.value)) return
  await doCalculate(false)
}

async function handleBatchCalculate() {
  if (!calcMonthDate.value) { ElMessage.warning('请选择月份'); return }
  try {
    await ElMessageBox.confirm(
      `将对【${calcMonthDate.value}】所有在职教师执行薪资核算，奖金¥${calcBonus.value || 0}。\n已确认的薪资单不会被覆盖，失败项将汇总显示。`,
      '一键结算本月', { confirmButtonText: '开始结算', cancelButtonText: '取消', type: 'warning' })
  } catch { return /* canceled */ }
  pendingCalcMode.value = 'batch'
  if (await hasAttendanceGaps()) return
  await doBatchCalculate(false)
}

async function forceCalculate() {
  gapVisible.value = false
  if (pendingCalcMode.value === 'batch') {
    await doBatchCalculate(true)
  } else {
    await doCalculate(true)
  }
}

/** 去补录：跳转考勤管理并预选该课次；无考勤权限时提示联系教务 */
function goSupplement(row: { lessonId: number }) {
  if (!canAttendance.value) {
    ElMessage.warning('当前角色无考勤录入权限，请联系教务补录')
    return
  }
  gapVisible.value = false
  router.push({ path: '/edu/attendances', query: { lessonId: String(row.lessonId) } })
}

// 行级防重锁：确认/作废/发放都是状态机写操作，双击会发重复请求
const operatingId = ref<number | null>(null)

async function handleConfirm(id: number) {
  if (operatingId.value !== null) return
  operatingId.value = id
  try {
    await salaryApi.confirm(id)
    ElMessage.success('薪资已确认'); loadSalaries()
  } catch (e) { showError(e, '确认失败') } finally { operatingId.value = null }
}
async function handleVoid(id: number) {
  if (operatingId.value !== null) return
  operatingId.value = id
  try {
    await ElMessageBox.confirm('确认作废该薪资单吗？作废后该月可重新核算。', '作废确认',
      { confirmButtonText: '确认作废', cancelButtonText: '取消', type: 'warning' })
  } catch { operatingId.value = null; return /* canceled */ }
  try {
    await salaryApi.void(id)
    ElMessage.success('已作废，可重新核算'); loadSalaries()
  } catch (e) { showError(e, '作废失败') } finally { operatingId.value = null }
}

async function handlePay(id: number) {
  if (operatingId.value !== null) return
  operatingId.value = id
  try {
    await ElMessageBox.confirm('确认将该薪资单标记为"已发放"吗？操作不可撤回。', '发放确认',
      { confirmButtonText: '确认发放', cancelButtonText: '取消', type: 'success' })
  } catch { operatingId.value = null; return /* canceled */ }
  try {
    await salaryApi.pay(id)
    ElMessage.success('薪资已发放，记入终态'); loadSalaries()
  } catch (e) { showError(e, '发放失败') } finally { operatingId.value = null }
}

// ---- 勾选批量确认 / 批量发放 ----
const salaryTableRef = ref()
const selectedRows = ref<TeacherSalary[]>([])
const batchConfirming = ref(false), batchPaying = ref(false)
const batchOpVisible = ref(false), batchOpTitle = ref('批量操作结果')
const batchOpResult = ref<BatchOperationResult | null>(null)

function onSelectionChange(rows: TeacherSalary[]) { selectedRows.value = rows }

/** 批量确认仅处理待确认(1)，批量发放仅处理已确认(2)；状态不符的勾选项忽略并提示 */
async function runBatch(mode: 'confirm' | 'pay') {
  const needStatus = mode === 'confirm' ? 1 : 2
  const ids = selectedRows.value
    .filter(r => r.status === needStatus && r.id != null)
    .map(r => r.id as number)
  if (!ids.length) {
    ElMessage.warning(mode === 'confirm' ? '请勾选状态为「待确认」的薪资单' : '请勾选状态为「已确认」的薪资单')
    return
  }
  if (ids.length < selectedRows.value.length) {
    ElMessage.info(`已忽略 ${selectedRows.value.length - ids.length} 条状态不符的薪资单`)
  }
  try {
    await ElMessageBox.confirm(
      mode === 'confirm'
        ? `确认批量确认 ${ids.length} 条薪资单？确认后即可发放。`
        : `确认批量发放 ${ids.length} 条薪资单？发放后不可撤回。`,
      mode === 'confirm' ? '批量确认' : '批量发放',
      { confirmButtonText: '确认', cancelButtonText: '取消', type: mode === 'confirm' ? 'warning' : 'success' }
    )
  } catch { return /* canceled */ }
  const loadingRef = mode === 'confirm' ? batchConfirming : batchPaying
  loadingRef.value = true
  try {
    const res = mode === 'confirm' ? await salaryApi.batchConfirm(ids) : await salaryApi.batchPay(ids)
    batchOpTitle.value = mode === 'confirm' ? '批量确认结果' : '批量发放结果'
    batchOpResult.value = res.data || null
    batchOpVisible.value = true
    salaryTableRef.value?.clearSelection()
    loadSalaries()
  } catch (e) {
    showError(e, mode === 'confirm' ? '批量确认失败' : '批量发放失败')
  } finally { loadingRef.value = false }
}
function handleBatchConfirm() { void runBatch('confirm') }
function handleBatchPay() { void runBatch('pay') }
function showAdjust(salaryId: number) { adjustForm.salaryId = salaryId; adjustForm.adjustAmount = 0; adjustForm.reason = ''; adjustVisible.value = true }
async function saveAdjust() {
  if (!adjustForm.reason?.trim()) { ElMessage.warning('请填写调整原因'); return }
  if (!adjustForm.adjustAmount) { ElMessage.warning('调整金额不能为 0'); return }
  adjustSaving.value = true
  try {
    await salaryApi.adjustments({ ...adjustForm })
    ElMessage.success('调整已保存'); adjustVisible.value = false
    loadSalaries()
  } catch (e) { showError(e, '调整失败') } finally { adjustSaving.value = false }
}

onMounted(() => { loadOptions(); loadRules(); loadSalaries() })
</script>

<style scoped>
.page-desc {
  color: var(--neutral-400);
  font-size: var(--text-sm);
}
.salary-tabs {
  background: #fff;
  padding: 0 16px;
  border-radius: 4px;
}

.filter-card,
.calc-card,
.list-card {
  margin-top: 12px;
  border: none;
  box-shadow: 0 1px 4px rgba(0, 0, 0, 0.04);
}
.filter-card :deep(.el-card__body),
.calc-card :deep(.el-card__body),
.list-card :deep(.el-card__body) {
  padding: 16px;
}

.card-header {
  display: flex;
  align-items: center;
  justify-content: space-between;
}
.card-title {
  font-size: 15px;
  font-weight: 600;
  color: #303133;
}
.card-tip {
  margin-left: 12px;
  color: #909399;
  font-size: 12px;
}
.list-filters {
  display: flex;
  align-items: center;
  gap: 8px;
}

.stat-row {
  display: grid;
  grid-template-columns: repeat(5, 1fr);
  gap: 12px;
  margin: 12px 0;
}

.monthly-card {
  margin-top: 12px;
  border: none;
  box-shadow: 0 1px 4px rgba(0, 0, 0, 0.04);
}
.monthly-card :deep(.el-card__body) { padding: 16px; }

.monthly-grid {
  display: grid;
  grid-template-columns: repeat(auto-fill, minmax(220px, 1fr));
  gap: 12px;
}
.monthly-item {
  border: 1px solid var(--neutral-200);
  border-radius: var(--radius-md);
  padding: 12px 14px;
  background: #fafbfc;
  cursor: pointer;
  transition: all 0.2s;
}
.monthly-item:hover {
  border-color: var(--brand-primary);
  background: var(--el-color-primary-light-9);
}
.monthly-item.active {
  border-color: var(--brand-primary);
  background: var(--el-color-primary-light-9);
  box-shadow: 0 0 0 2px rgba(14,116,144,0.15);
}
.m-head {
  display: flex;
  justify-content: space-between;
  align-items: baseline;
  padding-bottom: 8px;
  border-bottom: 1px dashed var(--neutral-200);
  margin-bottom: 8px;
}
.m-month {
  font-size: 15px;
  font-weight: 600;
  color: var(--neutral-700);
}
.m-total {
  font-size: 14px;
  font-weight: 600;
  color: var(--color-error);
}
.m-body { display: flex; flex-direction: column; gap: 4px; }
.m-row {
  display: flex;
  align-items: center;
  gap: 8px;
  font-size: 12px;
  color: var(--neutral-500);
}
.m-dot {
  width: 8px;
  height: 8px;
  border-radius: 50%;
  display: inline-block;
}
.dot-primary { background: var(--brand-primary); }
.dot-success { background: var(--color-success); }
.dot-warning { background: var(--accent-amber); }
.dot-info    { background: var(--neutral-400); }
.stat-card {
  background: #f7f9fc;
  border: 1px solid var(--neutral-200);
  border-radius: var(--radius-md);
  padding: 14px 18px;
  transition: box-shadow 0.2s;
}
.stat-card:hover {
  box-shadow: 0 2px 8px rgba(0, 0, 0, 0.06);
}
.stat-label {
  font-size: 12px;
  color: var(--neutral-400);
  margin-bottom: 6px;
}
.stat-value {
  font-size: 24px;
  font-weight: 600;
  line-height: 1.2;
}
.stat-extra {
  margin-top: 4px;
  font-size: 12px;
  color: var(--neutral-500);
}

.total-amount {
  font-weight: 600;
  color: var(--color-error);
}
.time-text {
  color: var(--neutral-500);
  font-size: 12px;
}
.muted-tip {
  color: var(--neutral-300);
  font-size: 12px;
}
.form-tip {
  font-size: 12px;
  color: var(--neutral-400);
  margin-left: 8px;
}

.batch-summary .summary-row {
  display: flex;
  align-items: center;
  gap: 12px;
  margin-bottom: 10px;
  font-size: 14px;
}
.batch-summary .summary-label {
  color: var(--neutral-400);
  width: 80px;
}
.batch-summary .summary-stats {
  display: grid;
  grid-template-columns: repeat(3, 1fr);
  gap: 12px;
  margin: 16px 0;
}
.batch-summary .stat-block {
  border-radius: var(--radius-md);
  padding: 14px;
  text-align: center;
  color: #fff;
}
.batch-summary .stat-block.success { background: var(--color-success); }
.batch-summary .stat-block.danger { background: var(--color-error); }
.batch-summary .stat-block.primary { background: var(--brand-primary); }
.batch-summary .stat-num {
  font-size: 22px;
  font-weight: 700;
  line-height: 1.2;
}
.batch-summary .stat-name {
  font-size: 12px;
  margin-top: 4px;
  opacity: 0.9;
}
.batch-summary .error-title {
  margin: 12px 0 8px;
  font-weight: 600;
  color: var(--color-error);
}

@media (max-width: 1100px) {
  .stat-row { grid-template-columns: repeat(3, 1fr); }
}
@media (max-width: 700px) {
  .stat-row { grid-template-columns: repeat(2, 1fr); }
}
</style>
