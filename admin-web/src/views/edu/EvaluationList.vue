<template>
  <div>
    <div class="page-header">
      <h3>家长评价</h3>
    </div>

    <div style="margin-bottom:12px;display:flex;gap:8px;flex-wrap:wrap;align-items:center">
      <el-select v-model="filters.evaluationType" placeholder="评价类型" clearable style="width:130px" @change="handleSearch">
        <el-option :value="1" label="课次评价" />
        <el-option :value="2" label="课程/教师评价" />
      </el-select>
      <el-select v-model="filters.rating" placeholder="评分" clearable style="width:110px" @change="handleSearch">
        <el-option v-for="i in 5" :key="i" :value="i" :label="`${i} 星`" />
      </el-select>
      <el-select v-model="filters.teacherId" placeholder="教师" clearable filterable style="width:150px" @change="handleSearch">
        <el-option v-for="t in teachers" :key="t.id" :label="t.realName || t.username" :value="t.id" />
      </el-select>
      <el-select v-model="filters.replied" placeholder="回复状态" clearable style="width:130px" @change="handleSearch">
        <el-option :value="true" label="已回复" />
        <el-option :value="false" label="未回复" />
      </el-select>
      <el-input v-model="filters.keyword" placeholder="搜索评价内容" clearable style="width:220px" @keyup.enter="handleSearch" />
      <el-button type="primary" @click="handleSearch">搜索</el-button>
      <el-button @click="resetSearch">重置</el-button>
    </div>

    <BatchActionBar :count="selectedCount" @clear="clear">
      <template v-if="canBatch">
        <el-button type="primary" size="small" @click="exportSelected">导出选中</el-button>
        <el-button type="success" size="small" :loading="batchStatusSaving" @click="batchSetStatus(1)">批量显示</el-button>
        <el-button type="warning" size="small" :loading="batchStatusSaving" @click="batchSetStatus(0)">批量隐藏</el-button>
      </template>
    </BatchActionBar>

    <el-table
      :ref="setTableRef"
      :data="tableData"
      row-key="id"
      v-loading="loading"
      border
      stripe
      @selection-change="handleSelectionChange"
    >
      <el-table-column type="selection" width="44" />
      <el-table-column prop="studentName" label="学员" width="90" />
      <el-table-column label="类型" width="110">
        <template #default="{ row }">
          <el-tag size="small" :type="row.evaluationType === 1 ? 'success' : 'warning'">
            {{ row.evaluationType === 1 ? '课次评价' : '课程/教师' }}
          </el-tag>
        </template>
      </el-table-column>
      <el-table-column label="对象" min-width="190">
        <template #default="{ row }">
          <div>{{ row.courseName || '-' }}</div>
          <div style="font-size:12px;color:#909399">
            {{ row.teacherName || '-' }}
            <span v-if="row.lessonDate"> · {{ row.lessonDate }} {{ row.className }}</span>
          </div>
        </template>
      </el-table-column>
      <el-table-column label="评分" width="150">
        <template #default="{ row }">
          <el-rate :model-value="row.rating" disabled show-score score-template="{value}" />
        </template>
      </el-table-column>
      <el-table-column prop="content" label="评价内容" min-width="200" show-overflow-tooltip />
      <el-table-column label="回复" min-width="180">
        <template #default="{ row }">
          <span v-if="row.reply">{{ row.reply }}</span>
          <span v-else style="color:#909399">未回复</span>
        </template>
      </el-table-column>
      <el-table-column prop="createTime" label="评价时间" width="165">
        <template #default="{ row }">{{ formatTime(row.createTime) }}</template>
      </el-table-column>
      <el-table-column label="状态" width="80">
        <template #default="{ row }">
          <el-tag :type="row.status === 1 ? 'success' : 'info'">{{ row.status === 1 ? '显示' : '隐藏' }}</el-tag>
        </template>
      </el-table-column>
      <el-table-column label="操作" width="160" fixed="right">
        <template #default="{ row }">
          <el-button size="small" type="primary" @click="openReply(row)">回复</el-button>
          <el-button size="small" :type="row.status === 1 ? 'warning' : 'success'" @click="toggleStatus(row)">
            {{ row.status === 1 ? '隐藏' : '显示' }}
          </el-button>
        </template>
      </el-table-column>
    </el-table>

    <el-pagination
      style="margin-top:16px;justify-content:flex-end"
      v-model:current-page="pageNum"
      v-model:page-size="pageSize"
      :total="total"
      layout="sizes, total, prev, pager, next"
      :page-sizes="[10, 20, 50]"
      @change="loadData"
    />

    <el-dialog title="回复评价" v-model="replyVisible" width="560px">
      <div v-if="replyRow" style="margin-bottom:12px;color:#606266">
        {{ replyRow.studentName }} · {{ replyRow.courseName }} · {{ replyRow.rating }} 星
      </div>
      <div v-if="replyRow?.content" style="background:#f5f7fa;padding:10px;border-radius:4px;margin-bottom:12px">
        {{ replyRow.content }}
      </div>
      <el-input v-model="replyText" type="textarea" :rows="4" maxlength="500" show-word-limit placeholder="请输入回复内容" />
      <template #footer>
        <el-button @click="replyVisible = false">取消</el-button>
        <el-button type="primary" :loading="replying" @click="submitReply">提交回复</el-button>
      </template>
    </el-dialog>
  </div>
</template>

<script setup lang="ts">
import { reactive, ref, computed, onMounted } from 'vue'
import { ElMessage, ElMessageBox } from 'element-plus'
import { showError } from '@/utils/error'
import { evaluationApi, teacherApi } from '@/api/edu'
import { useAuthStore } from '@/stores/auth'
import BatchActionBar from '@/components/BatchActionBar.vue'
import { useTableSelection } from '@/composables/useTableSelection'
import { exportCsv } from '@/utils/csv'
import type { LessonEvaluationRow } from '@/api/edu'
import type { TeacherInfo } from '@/types'

const loading = ref(false)
const tableData = ref<LessonEvaluationRow[]>([])
const pageNum = ref(1)
const pageSize = ref(10)
const total = ref(0)
const teachers = ref<TeacherInfo[]>([])
const filters = reactive<{
  evaluationType?: number
  rating?: number
  teacherId?: number
  replied?: boolean
  keyword?: string
}>({})
const replyVisible = ref(false)
const replyRow = ref<LessonEvaluationRow | null>(null)
const replyText = ref('')
const replying = ref(false)

// ---- 批量选择 ----
const canBatch = computed(() => {
  try { return useAuthStore().hasPermission('menu:evaluation') } catch { return false }
})
const {
  selectedRows,
  selectedCount,
  handleSelectionChange,
  setTableRef,
  clear,
} = useTableSelection<LessonEvaluationRow>()
const batchStatusSaving = ref(false)

function exportSelected() {
  if (!canBatch.value) return
  if (selectedRows.value.length === 0) {
    ElMessage.warning('请先选择要导出的评价')
    return
  }
  exportCsv(`家长评价_${new Date().toISOString().slice(0, 10)}.csv`, selectedRows.value, [
    { label: '学员', value: (r) => r.studentName },
    { label: '类型', value: (r) => (r.evaluationType === 1 ? '课次评价' : '课程/教师') },
    { label: '课程', value: (r) => r.courseName },
    { label: '教师', value: (r) => r.teacherName },
    { label: '课次日期', value: (r) => r.lessonDate },
    { label: '班级', value: (r) => r.className },
    { label: '评分', value: (r) => r.rating },
    { label: '评价内容', value: (r) => r.content },
    { label: '回复', value: (r) => r.reply },
    { label: '评价时间', value: (r) => formatTime(r.createTime) },
    { label: '状态', value: (r) => (r.status === 1 ? '显示' : '隐藏') },
  ])
  ElMessage.success(`已导出 ${selectedRows.value.length} 条`)
}

async function batchSetStatus(status: number) {
  if (!canBatch.value) return
  const targets = selectedRows.value.filter((row) => row.status !== status)
  if (targets.length === 0) {
    ElMessage.warning(status === 1 ? '所选评价均已是显示状态' : '所选评价均已是隐藏状态')
    return
  }
  try {
    await ElMessageBox.confirm(
      `确认${status === 1 ? '显示' : '隐藏'}所选 ${targets.length} 条评价？`,
      '批量操作确认',
      { type: 'warning' }
    )
  } catch {
    return
  }
  batchStatusSaving.value = true
  let success = 0
  let failed = 0
  for (const row of targets) {
    try {
      await evaluationApi.setStatus(row.id, status)
      success++
    } catch {
      failed++
    }
  }
  batchStatusSaving.value = false
  if (success > 0) ElMessage.success(`已${status === 1 ? '显示' : '隐藏'} ${success} 条评价`)
  if (failed > 0) ElMessage.warning(`${failed} 条操作失败`)
  loadData()
}

async function loadData() {
  loading.value = true
  try {
    const res = await evaluationApi.list({
      pageNum: pageNum.value,
      pageSize: pageSize.value,
      evaluationType: filters.evaluationType,
      rating: filters.rating,
      teacherId: filters.teacherId,
      replied: filters.replied,
      keyword: filters.keyword || undefined
    })
    tableData.value = res.data.records
    total.value = res.data.total
    clear()
  } catch (e) { showError(e, '加载评价失败') }
  finally { loading.value = false }
}

function handleSearch() { pageNum.value = 1; loadData() }
function resetSearch() {
  filters.evaluationType = undefined
  filters.rating = undefined
  filters.teacherId = undefined
  filters.replied = undefined
  filters.keyword = ''
  pageNum.value = 1
  loadData()
}

function formatTime(t?: string) {
  if (!t) return '-'
  return String(t).replace('T', ' ').substring(0, 16)
}

function openReply(row: LessonEvaluationRow) {
  replyRow.value = row
  replyText.value = row.reply || ''
  replyVisible.value = true
}

async function submitReply() {
  if (!replyText.value.trim()) { ElMessage.warning('请输入回复内容'); return }
  replying.value = true
  try {
    await evaluationApi.reply(replyRow.value!.id, replyText.value.trim())
    ElMessage.success('已回复')
    replyVisible.value = false
    loadData()
  } catch (e) { showError(e, '回复失败') }
  finally { replying.value = false }
}

async function toggleStatus(row: LessonEvaluationRow) {
  try {
    await evaluationApi.setStatus(row.id, row.status === 1 ? 0 : 1)
    ElMessage.success('状态已更新')
    loadData()
  } catch (e) { showError(e, '更新状态失败') }
}

onMounted(async () => {
  try {
    const res = await teacherApi.list()
    teachers.value = res.data || []
  } catch { teachers.value = [] }
  loadData()
})
</script>
