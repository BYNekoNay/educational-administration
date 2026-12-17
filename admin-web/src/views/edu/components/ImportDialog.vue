<template>
  <el-dialog
    :model-value="modelValue"
    :title="title"
    width="640px"
    :close-on-click-modal="false"
    @update:model-value="(v: boolean) => emit('update:modelValue', v)"
    @closed="resetState"
  >
    <!-- 第一步：选择文件 -->
    <template v-if="!result">
      <el-alert type="info" :closable="false" style="margin-bottom: 12px">
        <template #title>
          仅支持 .xlsx 格式，单文件 ≤ 5MB、单次最多 500 行。建议先下载模板，按模板列顺序填写。
        </template>
      </el-alert>
      <div class="import-actions">
        <el-button :loading="templateLoading" @click="downloadTemplate">
          <el-icon style="margin-right: 4px"><Download /></el-icon>下载 Excel 模板
        </el-button>
        <input ref="fileInput" type="file" accept=".xlsx" style="display: none" @change="onFilePicked" />
        <el-button type="primary" :loading="uploading" @click="pickFile">
          {{ file ? `已选择：${file.name}` : '选择 .xlsx 文件并导入' }}
        </el-button>
      </div>
      <div v-if="file" class="file-meta">
        <span>{{ file.name }}（{{ (file.size / 1024).toFixed(1) }} KB）</span>
        <el-button link type="danger" size="small" @click="file = null">移除</el-button>
      </div>
    </template>

    <!-- 第二步：导入结果 -->
    <template v-else>
      <el-row :gutter="12" class="result-stats">
        <el-col :span="8"><div class="stat-card"><div class="stat-num">{{ result.totalRows }}</div><div class="stat-label">总行数</div></div></el-col>
        <el-col :span="8"><div class="stat-card stat-success"><div class="stat-num">{{ result.successCount }}</div><div class="stat-label">成功</div></div></el-col>
        <el-col :span="8"><div class="stat-card stat-fail"><div class="stat-num">{{ result.failCount }}</div><div class="stat-label">失败跳过</div></div></el-col>
      </el-row>
      <template v-if="result.errors.length > 0">
        <div class="error-title">失败明细（行号为 Excel 实际行号）</div>
        <el-table :data="result.errors" border size="small" max-height="280">
          <el-table-column prop="rowNum" label="行号" width="90" />
          <el-table-column prop="reason" label="失败原因" min-width="360" show-overflow-tooltip />
        </el-table>
      </template>
      <el-alert v-else type="success" :closable="false" title="全部导入成功" />
    </template>

    <template #footer>
      <el-button v-if="!result" @click="emit('update:modelValue', false)">取消</el-button>
      <el-button v-if="!result" type="primary" :loading="uploading" :disabled="!file" @click="doImport">开始导入</el-button>
      <el-button v-else type="primary" data-readonly-allow @click="emit('update:modelValue', false)">完成</el-button>
    </template>
  </el-dialog>
</template>

<script setup lang="ts">
import { ref } from 'vue'
import axios from 'axios'
import { ElMessage } from 'element-plus'
import { Download } from '@element-plus/icons-vue'
import { useAuthStore } from '@/stores/auth'
import { showError } from '@/utils/error'
import { extractBlobErrorMessage, parseBlobMessage } from '@/utils/blobError'

export interface ImportRowError {
  rowNum: number
  reason: string
}

export interface ImportReport {
  totalRows: number
  successCount: number
  failCount: number
  errors: ImportRowError[]
}

const props = defineProps<{
  modelValue: boolean
  title: string
  /** 模板下载端点（/api 之后的路径，如 /edu/students/import-template） */
  templateUrl: string
  /** 导入端点（/api 之后的路径，如 /edu/students/import） */
  importUrl: string
  /** 导入成功后的提示文案 */
  successText?: string
}>()

const emit = defineEmits<{
  (e: 'update:modelValue', v: boolean): void
  (e: 'success', report: ImportReport): void
}>()

/** 独立 axios 实例：blob 响应不能走通用 request 拦截器（其按 JSON code 解包） */
const http = axios.create({ baseURL: '/api', timeout: 120000 })
http.interceptors.request.use((config) => {
  const authStore = useAuthStore()
  if (authStore.token) {
    config.headers.Authorization = `Bearer ${authStore.token}`
  }
  return config
})

const fileInput = ref<HTMLInputElement>()
const file = ref<File | null>(null)
const templateLoading = ref(false)
const uploading = ref(false)
const result = ref<ImportReport | null>(null)

function pickFile() {
  fileInput.value?.click()
}

function onFilePicked(e: Event) {
  const target = e.target as HTMLInputElement
  const picked = target.files?.[0] ?? null
  if (picked && !picked.name.toLowerCase().endsWith('.xlsx')) {
    ElMessage.warning('仅支持 .xlsx 格式文件')
    target.value = ''
    return
  }
  if (picked && picked.size > 5 * 1024 * 1024) {
    ElMessage.warning('文件超过 5MB 上限')
    target.value = ''
    return
  }
  file.value = picked
  target.value = ''
}

async function downloadTemplate() {
  templateLoading.value = true
  try {
    const res = await http.get(props.templateUrl, { responseType: 'blob' })
    const blob = res.data as Blob
    if (blob.type.includes('application/json')) {
      const msg = await parseBlobMessage(blob)
      showError({ message: msg || '模板下载失败' }, '模板下载失败')
      return
    }
    const url = window.URL.createObjectURL(blob)
    const a = document.createElement('a')
    a.href = url
    a.download = props.title + '模板.xlsx'
    document.body.appendChild(a)
    a.click()
    document.body.removeChild(a)
    setTimeout(() => window.URL.revokeObjectURL(url), 30000)
  } catch (e: any) {
    if (e?.response?.status === 401) {
      useAuthStore().logout()
      window.location.href = '/login'
      return
    }
    const message = await extractBlobErrorMessage(e, '模板下载失败')
    showError({ message }, '模板下载失败')
  } finally {
    templateLoading.value = false
  }
}

async function doImport() {
  if (!file.value) return
  uploading.value = true
  try {
    const formData = new FormData()
    formData.append('file', file.value)
    const res = await http.post(props.importUrl, formData, {
      headers: { 'Content-Type': 'multipart/form-data' }
    })
    const body = res.data
    if (body.code !== 0) {
      showError({ message: body.message }, '导入失败')
      return
    }
    result.value = body.data as ImportReport
    ElMessage.success(props.successText || `导入完成：成功 ${result.value.successCount} 条`)
    emit('success', result.value)
  } catch (e: any) {
    // 后端 400（表头不匹配/超行数等）会走 axios error 分支；Blob 响应需先转文本解析 message
    if (e?.response?.status === 401) {
      useAuthStore().logout()
      window.location.href = '/login'
      return
    }
    const message = await extractBlobErrorMessage(e, '导入失败')
    showError({ message }, '导入失败')
  } finally {
    uploading.value = false
  }
}

function resetState() {
  file.value = null
  result.value = null
}
</script>

<style scoped>
.import-actions {
  display: flex;
  gap: 12px;
  margin-bottom: 8px;
}
.file-meta {
  font-size: 13px;
  color: #606266;
  display: flex;
  align-items: center;
  gap: 8px;
}
.result-stats {
  margin-bottom: 12px;
}
.stat-card {
  text-align: center;
  padding: 12px 0;
  border-radius: 6px;
  background: #f4f4f5;
}
.stat-success { background: #f0f9eb; }
.stat-fail { background: #fef0f0; }
.stat-num { font-size: 22px; font-weight: 600; }
.stat-label { font-size: 12px; color: #909399; }
.error-title {
  font-size: 13px;
  color: #606266;
  margin: 8px 0 6px;
}
</style>
