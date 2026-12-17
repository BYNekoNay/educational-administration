<template>
  <div>
    <div class="page-header">
      <h3>公告管理</h3>
      <el-button type="primary" @click="showDialog(null)">发布公告</el-button>
    </div>
    <div style="margin-bottom:12px;display:flex;gap:8px">
      <el-input v-model="keyword" placeholder="搜索公告标题" clearable style="width:240px" @keyup.enter="handleSearch" />
      <el-button type="primary" @click="handleSearch">搜索</el-button>
      <el-button @click="resetSearch">重置</el-button>
    </div>
    <BatchActionBar :count="selectedCount" @clear="clear">
      <template v-if="canBatch">
        <el-button type="primary" size="small" @click="exportSelected">导出选中</el-button>
        <el-button type="danger" size="small" :loading="batchDeleting" @click="batchDelete">批量删除</el-button>
      </template>
    </BatchActionBar>
    <el-table
      :ref="setTableRef"
      :data="tableData"
      row-key="id"
      v-loading="loading"
      border
      stripe
      @sort-change="handleSortChange"
      @selection-change="handleSelectionChange"
    >
      <el-table-column type="selection" width="48" />
      <el-table-column prop="id" label="ID" width="60" sortable="custom" />
      <el-table-column prop="title" label="标题" min-width="180" sortable="custom" />
      <el-table-column prop="noticeType" label="类型" width="100">
        <template #default="{ row }">
          <el-tag :type="tagStyle(row.noticeType)" size="small">
            {{ noticeTypeLabel(row.noticeType) }}
          </el-tag>
        </template>
      </el-table-column>
      <el-table-column prop="receiverType" label="接收范围" width="100">
        <template #default="{ row }">
          {{ receiverTypeLabel(row.receiverType) }}
        </template>
      </el-table-column>
      <el-table-column prop="publishTime" label="发布时间" width="170" sortable="custom" />
      <el-table-column label="操作" width="130" fixed="right">
        <template #default="{ row }">
          <div style="display: flex; gap: 4px; white-space: nowrap; align-items: center">
            <el-button size="small" @click="showDialog(row)">编辑</el-button>
            <el-button size="small" type="danger" @click="handleDelete(row.id)">删除</el-button>
          </div>
        </template>
      </el-table-column>
    </el-table>
    <el-pagination style="margin-top: 16px; justify-content: flex-end"
      v-model:current-page="pageNum" v-model:page-size="pageSize"
      :total="total" layout="sizes, total, prev, pager, next" :page-sizes="[10, 20, 50, 100]" @change="loadData" />

    <el-dialog :title="editing?.id ? '编辑公告' : '发布公告'" v-model="dialogVisible" width="500px">
      <el-form :model="form" label-width="80px">
        <el-form-item label="标题"><el-input v-model="form.title" /></el-form-item>
        <el-form-item label="内容"><el-input v-model="form.content" type="textarea" :rows="4" /></el-form-item>
        <el-form-item label="通知类型">
          <el-select v-model="form.noticeType">
            <el-option :value="1" label="公告" />
            <el-option :value="2" label="调课通知" />
            <el-option :value="3" label="上课提醒" />
            <el-option :value="4" label="课时不足提醒" />
            <el-option :value="5" label="报名留位到期" />
            <el-option :value="6" label="考级通知" />
          </el-select>
        </el-form-item>
        <el-form-item label="接收范围">
          <el-select v-model="form.receiverType">
            <el-option value="ALL" label="全体" />
            <el-option value="TEACHER" label="教师" />
            <el-option value="PARENT" label="家长" />
          </el-select>
        </el-form-item>
        <el-form-item label="发布时间">
          <!-- 选未来时间 = 定时发布（家长端 publishTime 晚于当前时不可见）；清空 = 立即发布 -->
          <el-date-picker v-model="form.publishTime" type="datetime" placeholder="默认立即发布"
            value-format="YYYY-MM-DDTHH:mm:ss" style="width: 100%" clearable />
        </el-form-item>
      </el-form>
      <template #footer>
        <el-button @click="dialogVisible = false">取消</el-button>
        <el-button type="primary" @click="handleSave" :loading="saving">发布</el-button>
      </template>
    </el-dialog>
  </div>
</template>

<script setup lang="ts">
import { ref, reactive, computed, onMounted } from 'vue'
import { ElMessage, ElMessageBox } from 'element-plus'
import { noticeApi } from '@/api/auth'
import { showError } from '@/utils/error'
import { useAuthStore } from '@/stores/auth'
import BatchActionBar from '@/components/BatchActionBar.vue'
import { useTableSelection } from '@/composables/useTableSelection'
import { exportCsv } from '@/utils/csv'
import type { Notice } from '@/types'

const loading = ref(false), saving = ref(false)
const tableData = ref<Notice[]>([])
const pageNum = ref(1), pageSize = ref(10), total = ref(0)
const keyword = ref(''), sortField = ref(''), sortOrder = ref('')
const dialogVisible = ref(false)
const editing = ref<Notice | null>(null)
const form = reactive<Partial<Notice>>({ title: '', content: '', noticeType: 1, receiverType: 'ALL', publishTime: undefined })

// ---- 批量选择 ----
const canBatch = computed(() => {
  try { return useAuthStore().canWrite('menu:notice') } catch { return false }
})
const {
  selectedRows,
  selectedCount,
  handleSelectionChange,
  setTableRef,
  clear,
} = useTableSelection<Notice>()
const batchDeleting = ref(false)

function exportSelected() {
  if (!canBatch.value) return
  if (selectedRows.value.length === 0) {
    ElMessage.warning('请先选择要导出的公告')
    return
  }
  exportCsv(`公告_${new Date().toISOString().slice(0, 10)}.csv`, selectedRows.value, [
    { label: 'ID', value: (r) => r.id },
    { label: '标题', value: (r) => r.title },
    { label: '类型', value: (r) => noticeTypeLabel(r.noticeType) },
    { label: '接收范围', value: (r) => receiverTypeLabel(r.receiverType) },
    { label: '发布时间', value: (r) => r.publishTime },
  ])
  ElMessage.success(`已导出 ${selectedRows.value.length} 条`)
}

async function batchDelete() {
  if (!canBatch.value) return
  const targets = selectedRows.value.filter((row) => row.id != null)
  if (targets.length === 0) {
    ElMessage.warning('请先选择要删除的公告')
    return
  }
  try {
    await ElMessageBox.confirm(
      `确认删除所选 ${targets.length} 条公告？删除后不可恢复。`,
      '批量删除确认',
      { type: 'warning' }
    )
  } catch {
    return
  }
  batchDeleting.value = true
  let success = 0
  let failed = 0
  for (const row of targets) {
    try {
      await noticeApi.delete(row.id!)
      success++
    } catch {
      failed++
    }
  }
  batchDeleting.value = false
  if (success > 0) ElMessage.success(`已删除 ${success} 条公告`)
  if (failed > 0) ElMessage.warning(`${failed} 条删除失败`)
  loadData()
}

// ---- 枚举映射 ----

const noticeTypeLabels: Record<number, string> = { 1: '公告', 2: '调课通知', 3: '上课提醒', 4: '课时不足提醒', 5: '报名留位到期', 6: '考级通知' }

function noticeTypeLabel(v: number | null | undefined): string {
  return noticeTypeLabels[Number(v)] || '公告'
}

function tagStyle(v: number | null | undefined): string {
  const n = Number(v)
  return n === 2 ? 'warning' : n === 3 ? 'primary' : n === 6 ? 'danger' : 'info'
}

function receiverTypeLabel(v: string | number | null | undefined): string {
  if (v === null || v === undefined || v === '') return '全体'
  const map: Record<string, string> = { 'ALL': '全体', 'TEACHER': '教师', 'PARENT': '家长', 'STUDENT': '学员' }
  // 兼容历史存为数字的情况
  const numMap: Record<string, string> = { '1': '全体', '2': '教师', '3': '家长', '4': '学员' }
  return map[String(v)] || numMap[String(v)] || String(v)
}

// ---- 数据加载 ----

async function loadData() {
  loading.value = true
  try {
    const res = await noticeApi.list({ pageNum: pageNum.value, pageSize: pageSize.value, keyword: keyword.value || undefined, sortField: sortField.value || undefined, sortOrder: sortOrder.value || undefined })
    tableData.value = res.data?.records || []; total.value = res.data?.total || 0
    clear()
  } catch (e) { showError(e, '加载公告失败') } finally { loading.value = false }
}

function handleSearch() { pageNum.value = 1; loadData() }
function resetSearch() { keyword.value = ''; sortField.value = ''; sortOrder.value = ''; pageNum.value = 1; loadData() }
function handleSortChange({ prop, order }: { prop: string; order: string | null }) {
  sortField.value = order ? prop : ''
  sortOrder.value = order === 'ascending' ? 'asc' : order === 'descending' ? 'desc' : ''
  pageNum.value = 1; loadData()
}

function showDialog(row: Notice | null) {
  editing.value = row
  if (row) {
    form.title = row.title
    form.content = row.content
    form.noticeType = Number(row.noticeType) || 1
    form.receiverType = row.receiverType || 'ALL'
    form.publishTime = row.publishTime || undefined
  } else {
    form.title = ''
    form.content = ''
    form.noticeType = 1
    form.receiverType = 'ALL'
    form.publishTime = formatLocalTime(new Date()) // 默认立即发布，可选未来时间实现定时发布
  }
  dialogVisible.value = true
}

async function handleSave() {
  if (!form.title || !form.title.trim()) {
    ElMessage.warning('标题不能为空')
    return
  }
  if (!form.content || !form.content.trim()) {
    ElMessage.warning('内容不能为空')
    return
  }
  saving.value = true
  try {
    const payload: Partial<Notice> = { ...form }
    if (editing.value?.id) {
      await noticeApi.update(editing.value.id, payload)
    } else {
      await noticeApi.create(payload)
    }
    ElMessage.success(editing.value?.id ? '已更新' : '已发布')
    dialogVisible.value = false; loadData()
  } catch (e) { showError(e, '操作失败') } finally { saving.value = false }
}

function formatLocalTime(d: Date): string {
  const pad = (n: number) => String(n).padStart(2, '0')
  return `${d.getFullYear()}-${pad(d.getMonth() + 1)}-${pad(d.getDate())}T${pad(d.getHours())}:${pad(d.getMinutes())}:${pad(d.getSeconds())}`
}

async function handleDelete(id: number) {
  try {
    await ElMessageBox.confirm('确认删除？', '提示', { confirmButtonText: '确认', type: 'warning' })
  } catch { return } // 用户取消
  try {
    await noticeApi.delete(id); ElMessage.success('已删除')
    if (tableData.value.length === 1 && pageNum.value > 1) pageNum.value--
    loadData()
  } catch (e) { showError(e, '删除失败') }
}

onMounted(loadData)
</script>
