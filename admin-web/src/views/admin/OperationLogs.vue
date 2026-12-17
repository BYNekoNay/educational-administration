<template>
  <div>
    <div class="page-header"><h3>操作日志</h3></div>
    <div style="margin-bottom:12px;display:flex;gap:8px">
      <el-select v-model="operatorId" placeholder="全部操作人" filterable clearable style="width:180px"
        @change="handleSearch">
        <el-option v-for="u in operatorUsers" :key="u.id" :label="u.realName || u.username" :value="u.id" />
      </el-select>
      <el-input v-model="keyword" placeholder="搜索模块或操作" clearable style="width:240px" @keyup.enter="handleSearch" />
      <el-input v-model="targetType" placeholder="业务对象类型，如 USER" clearable style="width:180px" @keyup.enter="handleSearch" />
      <el-input v-model="targetId" placeholder="对象 ID" clearable style="width:120px" @keyup.enter="handleSearch" />
      <el-button type="primary" @click="handleSearch">搜索</el-button>
      <el-button @click="resetSearch">重置</el-button>
    </div>

    <BatchActionBar :count="selectedCount" @clear="clear">
      <template v-if="canExport">
        <el-button type="primary" size="small" @click="exportSelected">导出选中</el-button>
      </template>
    </BatchActionBar>

    <el-table
      :ref="setTableRef"
      :data="logs"
      row-key="id"
      border
      stripe
      v-loading="loading"
      size="small"
      @sort-change="handleSortChange"
      @selection-change="handleSelectionChange"
    >
      <el-table-column type="selection" width="44" />
      <el-table-column prop="operatorName" label="操作人" width="120" />
      <el-table-column prop="module" label="模块" width="120" sortable="custom" />
      <el-table-column prop="operation" label="操作" min-width="200" show-overflow-tooltip />
      <el-table-column label="业务对象" width="150">
        <template #default="{ row }">
          {{ row.targetType ? `${row.targetType}#${row.targetId ?? ''}` : '-' }}
        </template>
      </el-table-column>
      <el-table-column prop="ip" label="IP" width="140" />
      <el-table-column prop="createTime" label="操作时间" width="180" sortable="custom">
        <template #default="{ row }">
          {{ formatTime(row.createTime) }}
        </template>
      </el-table-column>
    </el-table>

    <div style="margin-top: 16px; display: flex; justify-content: flex-end">
      <el-pagination
        v-model:current-page="currentPage"
        v-model:page-size="pageSize"
        :page-sizes="[10, 20, 50, 100]"
        :total="total"
        layout="total, sizes, prev, pager, next"
        @current-change="loadLogs"
        @size-change="handleSizeChange"
        background
        size="small"
      />
    </div>
  </div>
</template>

<script setup lang="ts">
import { ref, computed, onMounted } from 'vue'
import { ElMessage } from 'element-plus'
import { showError } from '@/utils/error'
import { operationLogApi, userApi } from '@/api/auth'
import { useAuthStore } from '@/stores/auth'
import BatchActionBar from '@/components/BatchActionBar.vue'
import { useTableSelection } from '@/composables/useTableSelection'
import { exportCsv } from '@/utils/csv'
import type { OperationLog, UserInfo } from '@/types'

const logs = ref<OperationLog[]>([])
const loading = ref(false)
const keyword = ref(''), sortField = ref(''), sortOrder = ref('')
const operatorId = ref<number | undefined>(undefined)
const targetType = ref(''), targetId = ref('')
const operatorUsers = ref<UserInfo[]>([])
const currentPage = ref(1)
const pageSize = ref(10)
const total = ref(0)

// ---- 批量选择（日志只读，仅提供选中导出） ----
const canExport = computed(() => {
  try { return useAuthStore().hasPermission('menu:log') } catch { return false }
})
const {
  selectedRows,
  selectedCount,
  handleSelectionChange,
  setTableRef,
  clear,
} = useTableSelection<OperationLog>()

function exportSelected() {
  if (!canExport.value) return
  if (selectedRows.value.length === 0) {
    ElMessage.warning('请先选择要导出的日志')
    return
  }
  exportCsv(`操作日志_${new Date().toISOString().slice(0, 10)}.csv`, selectedRows.value, [
    { label: '操作人', value: (r) => r.operatorName },
    { label: '模块', value: (r) => r.module },
    { label: '操作', value: (r) => r.operation },
    { label: '业务对象', value: (r) => (r.targetType ? `${r.targetType}#${r.targetId ?? ''}` : '') },
    { label: 'IP', value: (r) => r.ip },
    { label: '操作时间', value: (r) => formatTime(r.createTime) },
  ])
  ElMessage.success(`已导出 ${selectedRows.value.length} 条`)
}

async function loadOperators() {
  try {
    const res = await userApi.list({ pageNum: 1, pageSize: 200 })
    operatorUsers.value = res.data?.records || []
  } catch {
    // 下拉数据源失败不阻塞日志列表本身
    operatorUsers.value = []
  }
}

/** 切换每页条数后必须回到第 1 页，否则当前页码可能超出新的总页数，列表直接空白 */
function handleSizeChange() {
  currentPage.value = 1
  loadLogs()
}

async function loadLogs() {
  const rawTargetId = targetId.value == null ? '' : String(targetId.value).trim()
  if (rawTargetId && !/^\d+$/.test(rawTargetId)) {
    ElMessage.warning('对象 ID 必须为纯数字')
    return
  }
  loading.value = true
  try {
    const res = await operationLogApi.list({ pageNum: currentPage.value, pageSize: pageSize.value,
      keyword: keyword.value || undefined, sortField: sortField.value || undefined, sortOrder: sortOrder.value || undefined,
      operatorId: operatorId.value || undefined,
      targetType: targetType.value.trim() || undefined,
      targetId: rawTargetId ? Number(rawTargetId) : undefined })
    const data = res.data
    logs.value = data?.records || []
    total.value = data?.total || 0
    clear()
  } catch (e) {
    showError(e, '加载操作日志失败')
    logs.value = []
    total.value = 0
  } finally {
    loading.value = false
  }
}

function handleSearch() { currentPage.value = 1; loadLogs() }
function resetSearch() { keyword.value = ''; sortField.value = ''; sortOrder.value = ''; operatorId.value = undefined; targetType.value = ''; targetId.value = ''; currentPage.value = 1; loadLogs() }
function handleSortChange({ prop, order }: { prop: string; order: string | null }) {
  sortField.value = order ? prop : ''
  sortOrder.value = order === 'ascending' ? 'asc' : order === 'descending' ? 'desc' : ''
  currentPage.value = 1; loadLogs()
}

function formatTime(dateStr: string): string {
  if (!dateStr) return '-'
  try {
    const d = new Date(dateStr)
    const pad = (n: number) => String(n).padStart(2, '0')
    return `${d.getFullYear()}-${pad(d.getMonth() + 1)}-${pad(d.getDate())} ${pad(d.getHours())}:${pad(d.getMinutes())}:${pad(d.getSeconds())}`
  } catch {
    return dateStr
  }
}

onMounted(() => {
  loadLogs()
  loadOperators()
})
</script>
