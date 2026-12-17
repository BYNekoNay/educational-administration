<template>
  <div class="upload-file">
    <el-upload
      :list-type="listType"
      :file-list="fileList"
      :multiple="multiple"
      :limit="limit"
      :accept="accept"
      :auto-upload="true"
      :http-request="customUpload"
      :on-preview="handlePreview"
      :on-remove="handleRemove"
      :on-exceed="handleExceed"
    >
      <el-button type="primary" :loading="uploading">
        <el-icon><Upload /></el-icon> 选择文件
      </el-button>
      <template #tip v-if="tip">
        <div class="el-upload__tip">{{ tip }}</div>
      </template>
    </el-upload>
  </div>
</template>

<script setup lang="ts">
import { ref, watch } from 'vue'
import { ElMessage } from 'element-plus'
import { Upload } from '@element-plus/icons-vue'
import request from '@/api/request'
import { openProtectedFile } from '@/utils/protectedFile'
import { showError } from '@/utils/error'

const props = withDefaults(
  defineProps<{
    /** 已上传文件 URL 列表（v-model） */
    modelValue: string[]
    /** 上传接口，例如 /api/edu/attachments/upload */
    action: string
    accept?: string
    multiple?: boolean
    limit?: number
    listType?: 'text' | 'picture-card'
    tip?: string
    /** 上传字段名，默认 file */
    fieldName?: string
  }>(),
  {
    accept: '',
    multiple: false,
    limit: 5,
    listType: 'text',
    fieldName: 'file'
  }
)

const emit = defineEmits<{
  'update:modelValue': [string[]]
  success: [string]
}>()

const uploading = ref(false)
const uploadingCount = ref(0)
const fileList = ref<any[]>([])
// 本地维护最新 URL 列表：多文件并发上传时各自基于最新值追加，避免互相覆盖丢图
const currentUrls = ref<string[]>([])

watch(
  () => props.modelValue,
  (val) => {
    currentUrls.value = val ? [...val] : []
    if (val && val.length) {
      fileList.value = val.map((url, i) => ({ name: `文件${i + 1}`, url }))
    } else {
      fileList.value = []
    }
  },
  { immediate: true }
)

function extractUrl(res: any): string {
  const data = res?.data ?? res
  return data?.url ?? data?.fileUrl ?? (typeof data === 'string' ? data : '')
}

function pushUrl(url: string) {
  const next = [...currentUrls.value, url]
  currentUrls.value = next
  emit('update:modelValue', next)
  emit('success', url)
}

async function customUpload(options: any) {
  uploadingCount.value++
  uploading.value = true
  try {
    const formData = new FormData()
    formData.append(props.fieldName, options.file)
    const res = await request.post(props.action, formData, {
      headers: { 'Content-Type': 'multipart/form-data' }
    })
    const url = extractUrl(res)
    if (!url) {
      showError({ message: res?.message }, '上传失败')
      options.onError(new Error('upload failed'))
      return
    }
    pushUrl(String(url))
    options.onSuccess(res)
  } catch (e: any) {
    showError(e, '上传失败')
    options.onError(e)
  } finally {
    uploadingCount.value = Math.max(0, uploadingCount.value - 1)
    uploading.value = uploadingCount.value > 0
  }
}

/** 文件列表点击：必须走 axios blob（带 Bearer），原生 <a href> 会被 /api/files 鉴权拒绝 */
async function handlePreview(file: any) {
  const url = file?.url || file?.fileUrl || file?.response?.data?.url || file?.response?.data?.fileUrl
    || file?.response?.url || file?.response?.fileUrl
  if (!url) return
  try {
    await openProtectedFile(String(url))
  } catch (e: any) {
    showError(e, '文件打开失败')
  }
}

function handleRemove(_file: any, list: any[]) {
  const urls = list
    .map((f) => f.url || f.fileUrl || f.response?.data?.url || f.response?.data?.fileUrl
      || f.response?.url || f.response?.fileUrl)
    .filter(Boolean)
    .map(String)
  currentUrls.value = urls
  emit('update:modelValue', urls)
}

function handleExceed() {
  ElMessage.warning(`最多上传 ${props.limit} 个文件`)
}
</script>

<style scoped>
.upload-file {
  width: 100%;
}
</style>
