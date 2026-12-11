<template>
  <el-dialog
    :model-value="modelValue"
    :title="title"
    width="520px"
    @update:model-value="(v: boolean) => emit('update:modelValue', v)"
  >
    <div class="batch-stats">
      <div class="stat-block success">
        <div class="stat-num">{{ successCount }}</div>
        <div class="stat-name">成功</div>
      </div>
      <div class="stat-block danger">
        <div class="stat-num">{{ failCount }}</div>
        <div class="stat-name">失败</div>
      </div>
    </div>
    <template v-if="failureRows.length">
      <div class="failure-title">失败明细</div>
      <el-table :data="failureRows" size="small" border max-height="260">
        <el-table-column prop="id" label="ID" width="100" />
        <el-table-column prop="message" label="失败原因" min-width="220" show-overflow-tooltip />
      </el-table>
    </template>
    <el-alert v-else type="success" :closable="false" show-icon title="全部处理成功" />
    <template #footer>
      <el-button type="primary" @click="emit('update:modelValue', false)">关闭</el-button>
    </template>
  </el-dialog>
</template>

<script setup lang="ts">
import { computed } from 'vue'
import type { BatchOperationResult } from '@/types'

const props = withDefaults(
  defineProps<{
    modelValue: boolean
    title?: string
    /** 后端批量接口返回统计；兼容 failures / errors 两种明细命名 */
    result?: BatchOperationResult | null
  }>(),
  { title: '批量操作结果', result: null }
)

const emit = defineEmits<{ 'update:modelValue': [boolean] }>()

const successCount = computed(() => Number(props.result?.successCount ?? 0))
const failCount = computed(() => Number(props.result?.failCount ?? props.result?.failedCount ?? 0))

const failureRows = computed(() => {
  const list = props.result?.failures || props.result?.errors || []
  return list.map((f, idx) => ({
    id: f.id ?? f.teacherId ?? idx + 1,
    message: f.message || f.reason || '处理失败',
  }))
})
</script>

<style scoped>
.batch-stats {
  display: grid;
  grid-template-columns: repeat(2, 1fr);
  gap: 12px;
  margin-bottom: 16px;
}
.stat-block {
  border-radius: var(--radius-md, 6px);
  padding: 14px;
  text-align: center;
  color: #fff;
}
.stat-block.success { background: var(--el-color-success); }
.stat-block.danger { background: var(--el-color-danger); }
.stat-num {
  font-size: 22px;
  font-weight: 700;
  line-height: 1.2;
}
.stat-name {
  font-size: 12px;
  margin-top: 4px;
  opacity: 0.9;
}
.failure-title {
  margin: 4px 0 8px;
  font-weight: 600;
  color: var(--el-color-danger);
}
</style>
