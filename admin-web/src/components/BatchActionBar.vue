<template>
  <div v-if="count > 0" class="batch-action-bar">
    <div class="batch-count">
      已选 <b>{{ count }}</b> 项
    </div>
    <div class="batch-actions">
      <slot />
      <el-button link type="primary" @click="emit('clear')">清空</el-button>
    </div>
  </div>
</template>

<script setup lang="ts">
withDefaults(
  defineProps<{
    /** 当前已选数量，为 0 时不渲染 */
    count: number
  }>(),
  { count: 0 }
)

const emit = defineEmits<{ clear: [] }>()
</script>

<style scoped>
.batch-action-bar {
  position: sticky;
  top: 0;
  z-index: 10;
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 12px;
  flex-wrap: wrap;
  margin-bottom: 12px;
  padding: 8px 14px;
  background: var(--el-color-primary-light-9, #ecf5ff);
  border: 1px solid var(--el-color-primary-light-7, #c6e2ff);
  border-radius: 6px;
}

.batch-count {
  font-size: 13px;
  color: var(--el-text-color-regular, #606266);
}

.batch-count b {
  color: var(--el-color-primary, #409eff);
  font-size: 15px;
}

.batch-actions {
  display: flex;
  align-items: center;
  gap: 8px;
  flex-wrap: wrap;
}
</style>
