<template>
  <div>
    <div class="page-header">
      <h3>财务对账</h3>
      <ExportButton url="/export/reconciliation" :params="{ month: exportMonth }"
                    label="导出月度对账单" type="success" />
    </div>

    <div class="filter-bar">
      <el-radio-group v-model="mode" @change="onModeChange">
        <el-radio-button value="daily">日结</el-radio-button>
        <el-radio-button value="monthly">月结</el-radio-button>
      </el-radio-group>
      <el-date-picker v-if="mode === 'daily'" v-model="dateValue" type="date"
                      value-format="YYYY-MM-DD" placeholder="选择日期" style="width:160px"
                      @change="loadReport" />
      <el-date-picker v-else v-model="dateValue" type="month"
                      value-format="YYYY-MM" placeholder="选择月份" style="width:160px"
                      @change="loadReport" />
      <el-button @click="loadReport">刷新</el-button>
      <span class="hint">对账口径：实收按缴费时间、实退按退费审核时间（收付实现制），单次跨度 ≤ 31 天</span>
    </div>

    <!-- 核心指标 -->
    <div class="metric-grid" v-loading="loading">
      <el-card shadow="hover" class="metric-card">
        <div class="metric-label">实收</div>
        <div class="metric-value income">¥{{ fmt(report?.grossPayment) }}</div>
        <div class="metric-sub">{{ report?.paymentCount ?? 0 }} 笔缴费</div>
      </el-card>
      <el-card shadow="hover" class="metric-card">
        <div class="metric-label">实退</div>
        <div class="metric-value refund">¥{{ fmt(report?.totalRefund) }}</div>
        <div class="metric-sub">{{ report?.refundCount ?? 0 }} 笔退费</div>
      </el-card>
      <el-card shadow="hover" class="metric-card">
        <div class="metric-label">净收</div>
        <div class="metric-value net">¥{{ fmt(report?.netRevenue) }}</div>
        <div class="metric-sub">实收 − 实退</div>
      </el-card>
      <el-card shadow="hover" class="metric-card">
        <div class="metric-label">优惠合计</div>
        <div class="metric-value">¥{{ fmt(report?.totalDiscount) }}</div>
        <div class="metric-sub">套餐 + 优惠券</div>
      </el-card>
      <el-card shadow="hover" class="metric-card">
        <div class="metric-label">有效核销券</div>
        <div class="metric-value">{{ report?.redemptionCount ?? 0 }}</div>
        <div class="metric-sub">退费撤销 {{ report?.revokedRedemptionCount ?? 0 }} 张</div>
      </el-card>
    </div>

    <div class="two-col">
      <el-card shadow="never" class="panel">
        <template #header><b>支付方式汇总</b></template>
        <el-table :data="report?.payMethodBreakdown || []" size="small" border>
          <el-table-column prop="payMethod" label="支付方式" width="110" />
          <el-table-column prop="count" label="笔数" width="80" />
          <el-table-column label="实收">
            <template #default="{ row }">¥{{ fmt(row.amount) }}</template>
          </el-table-column>
          <el-table-column label="占比" width="90">
            <template #default="{ row }">{{ row.ratio }}%</template>
          </el-table-column>
        </el-table>
      </el-card>

      <el-card shadow="never" class="panel">
        <template #header><b>按日收支明细</b></template>
        <el-table :data="report?.dailyItems || []" size="small" border max-height="320">
          <el-table-column prop="date" label="日期" width="110" />
          <el-table-column label="实收">
            <template #default="{ row }">¥{{ fmt(row.income) }}</template>
          </el-table-column>
          <el-table-column label="实退">
            <template #default="{ row }">¥{{ fmt(row.refund) }}</template>
          </el-table-column>
          <el-table-column label="净收">
            <template #default="{ row }">¥{{ fmt(row.net) }}</template>
          </el-table-column>
        </el-table>
      </el-card>
    </div>

    <el-tabs v-model="activeTab" class="report-tabs">
      <el-tab-pane label="待缴费应收账龄" name="aging">
        <div v-loading="loadingAging">
          <div class="aging-total">
            待收 <b>{{ aging?.totalCount ?? 0 }}</b> 人，预估应收
            <b class="income">¥{{ fmt(aging?.totalAmount) }}</b>
            <span class="hint">（仅统计审核通过待缴费 status=2 的报名，不含已完成/已退费）</span>
          </div>
          <el-table :data="aging?.buckets || []" size="small" border style="max-width:720px">
            <el-table-column prop="bucket" label="已等待时长" width="140" />
            <el-table-column prop="count" label="待收人数" width="120" />
            <el-table-column label="预估应收">
              <template #default="{ row }">¥{{ fmt(row.amount) }}</template>
            </el-table-column>
          </el-table>
        </div>
      </el-tab-pane>

      <el-tab-pane label="低课时提醒 → 续费转化" name="conversion">
        <div class="filter-bar">
          <el-radio-group v-model="days" @change="loadConversion">
            <el-radio-button :value="7">7 天</el-radio-button>
            <el-radio-button :value="14">14 天</el-radio-button>
            <el-radio-button :value="30">30 天</el-radio-button>
          </el-radio-group>
          <span class="hint">口径：课时到期提醒后 N 天内同课程续费缴费视为转化</span>
        </div>
        <div v-loading="loadingConversion" class="conversion-grid">
          <div class="conv-item"><span>提醒次数</span><b>{{ conversion?.reminderCount ?? 0 }}</b></div>
          <div class="conv-item"><span>提醒人数</span><b>{{ conversion?.remindedStudents ?? 0 }}</b></div>
          <div class="conv-item"><span>已读人数</span><b>{{ conversion?.readStudents ?? 0 }}</b></div>
          <div class="conv-item"><span>转化续费人数</span><b>{{ conversion?.convertedStudents ?? 0 }}</b></div>
          <div class="conv-item"><span>续费转化率</span><b class="income">{{ conversion?.conversionRate ?? 0 }}%</b></div>
          <div class="conv-item"><span>续费实收</span><b class="income">¥{{ fmt(conversion?.convertedAmount) }}</b></div>
        </div>
      </el-tab-pane>
    </el-tabs>
  </div>
</template>

<script setup lang="ts">
import { ref, computed, onMounted } from 'vue'
import ExportButton from '@/components/ExportButton.vue'
import { financeReportApi } from '@/api/finance'
import { showError } from '@/utils/error'
import type { ReceivableAgingResult, ReconciliationResult, RenewalConversionResult } from '@/types'

function todayStr() {
  const d = new Date()
  const p = (n: number) => String(n).padStart(2, '0')
  return `${d.getFullYear()}-${p(d.getMonth() + 1)}-${p(d.getDate())}`
}
function currentMonth() {
  return todayStr().slice(0, 7)
}

const mode = ref<'daily' | 'monthly'>('monthly')
const dateValue = ref(currentMonth())
const activeTab = ref('aging')
const days = ref(30)
const report = ref<ReconciliationResult | null>(null)
const aging = ref<ReceivableAgingResult | null>(null)
const conversion = ref<RenewalConversionResult | null>(null)
const loading = ref(false)
const loadingAging = ref(false)
const loadingConversion = ref(false)

const exportMonth = computed(() =>
  String(
    mode.value === 'monthly'
      ? (dateValue.value || currentMonth())
      : (dateValue.value || todayStr())
  ).slice(0, 7))

function fmt(v?: number | null) {
  return Number(v || 0).toFixed(2)
}

function onModeChange() {
  dateValue.value = mode.value === 'daily' ? todayStr() : currentMonth()
  loadReport()
}

async function loadReport() {
  loading.value = true
  try {
    const params = mode.value === 'daily'
      ? { mode: 'daily', date: dateValue.value }
      : { mode: 'monthly', date: dateValue.value }
    const res = await financeReportApi.reconciliation(params)
    report.value = res.data || null
  } catch (e) { showError(e, '加载对账数据失败') }
  finally { loading.value = false }
}

async function loadAging() {
  loadingAging.value = true
  try {
    const res = await financeReportApi.receivableAging()
    aging.value = res.data || null
  } catch (e) { showError(e, '加载应收账龄失败') }
  finally { loadingAging.value = false }
}

async function loadConversion() {
  loadingConversion.value = true
  try {
    const res = await financeReportApi.renewalConversion(days.value)
    conversion.value = res.data || null
  } catch (e) { showError(e, '加载续费转化失败') }
  finally { loadingConversion.value = false }
}

onMounted(() => {
  loadReport()
  loadAging()
  loadConversion()
})
</script>

<style scoped>
.filter-bar { display: flex; align-items: center; gap: 12px; margin-bottom: 12px; flex-wrap: wrap; }
.hint { font-size: 12px; color: var(--neutral-400); }

.metric-grid {
  display: grid;
  grid-template-columns: repeat(5, minmax(0, 1fr));
  gap: 12px;
  margin-bottom: 12px;
}
.metric-card :deep(.el-card__body) { padding: 14px 16px; }
.metric-label { font-size: 13px; color: var(--neutral-400); }
.metric-value { margin-top: 6px; font-size: 22px; font-weight: 700; line-height: 1.2; }
.metric-value.income { color: #0E7490; }
.metric-value.refund { color: #DC2626; }
.metric-value.net { color: #D97706; }
.metric-sub { margin-top: 4px; font-size: 12px; color: var(--neutral-400); }

.two-col { display: grid; grid-template-columns: 1fr 1fr; gap: 12px; margin-bottom: 12px; }
.panel :deep(.el-card__body) { padding: 0; }

.report-tabs { margin-top: 4px; }
.aging-total { font-size: 14px; color: var(--neutral-500); margin-bottom: 12px; }
.aging-total b { color: var(--neutral-700); }
.aging-total b.income { color: #0E7490; }

.conversion-grid {
  display: grid;
  grid-template-columns: repeat(3, minmax(0, 1fr));
  gap: 12px;
  max-width: 760px;
}
.conv-item {
  display: flex;
  justify-content: space-between;
  align-items: center;
  padding: 14px 16px;
  background: #F9FAFB;
  border: 1px solid var(--neutral-200);
  border-radius: 8px;
  font-size: 13px;
  color: var(--neutral-500);
}
.conv-item b { font-size: 18px; color: var(--neutral-700); }
.conv-item b.income { color: #0E7490; }

@media (max-width: 1280px) {
  .metric-grid { grid-template-columns: repeat(3, minmax(0, 1fr)); }
}
</style>
