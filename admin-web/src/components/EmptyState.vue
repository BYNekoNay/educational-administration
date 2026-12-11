<template>
  <div class="empty-state">
    <div class="es-illustration" aria-hidden="true">
      <svg viewBox="0 0 120 80" width="120" height="80" fill="none">
        <rect x="14" y="16" width="92" height="56" rx="8" stroke="currentColor" stroke-width="2" opacity="0.25" />
        <path d="M14 34h92" stroke="currentColor" stroke-width="2" opacity="0.2" />
        <rect x="28" y="44" width="30" height="6" rx="3" fill="currentColor" opacity="0.18" />
        <rect x="28" y="56" width="46" height="6" rx="3" fill="currentColor" opacity="0.12" />
        <circle cx="88" cy="50" r="13" stroke="currentColor" stroke-width="2" opacity="0.3" />
        <path d="M97 59l9 9" stroke="currentColor" stroke-width="2" stroke-linecap="round" opacity="0.3" />
      </svg>
    </div>
    <p class="es-desc">{{ description }}</p>
    <div v-if="$slots.default || actionText" class="es-actions">
      <slot />
      <el-button v-if="actionText" :type="actionType" size="small" @click="$emit('action')">
        {{ actionText }}
      </el-button>
    </div>
  </div>
</template>

<script setup lang="ts">
withDefaults(
  defineProps<{
    /** 无数据说明文案 */
    description?: string
    /** 可选主按钮文案；为空时不渲染按钮 */
    actionText?: string
    actionType?: 'primary' | 'success' | 'warning' | 'danger' | 'info' | 'default'
  }>(),
  {
    description: '暂无数据',
    actionText: '',
    actionType: 'primary',
  }
)

defineEmits<{ (e: 'action'): void }>()
</script>

<style scoped>
.empty-state {
  display: flex;
  flex-direction: column;
  align-items: center;
  justify-content: center;
  gap: 8px;
  padding: 28px 12px;
  color: var(--el-text-color-secondary, #909399);
}
.es-illustration {
  color: var(--el-color-primary, #409eff);
  line-height: 0;
}
.es-desc {
  margin: 0;
  font-size: 14px;
}
.es-actions {
  display: flex;
  gap: 8px;
  align-items: center;
}
</style>
