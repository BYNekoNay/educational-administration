<template>
  <div class="row-actions">
    <el-button size="small" type="primary" link @click="$emit('detail')">详情</el-button>
    <el-button size="small" link @click="$emit('edit')">编辑</el-button>
    <el-dropdown trigger="click" @command="(cmd: string) => $emit('command', cmd)">
      <el-button size="small" link>更多 ▾</el-button>
      <template #dropdown>
        <el-dropdown-menu>
          <el-dropdown-item command="bind">绑定家长</el-dropdown-item>
          <el-dropdown-item v-if="row.status !== 4" command="transfer">转班</el-dropdown-item>
          <el-dropdown-item v-if="row.status === 1" command="suspend">停课</el-dropdown-item>
          <el-dropdown-item v-else-if="row.status === 2" command="resume">复课</el-dropdown-item>
          <el-dropdown-item command="logs">异动记录</el-dropdown-item>
          <el-dropdown-item v-if="row.status !== 4" command="withdraw" divided>退班</el-dropdown-item>
          <el-dropdown-item command="delete">删除</el-dropdown-item>
        </el-dropdown-menu>
      </template>
    </el-dropdown>
  </div>
</template>

<script setup lang="ts">
import type { Student } from '@/types'

defineProps<{ row: Student }>()
defineEmits<{ detail: []; edit: []; command: [command: string] }>()
</script>

<style scoped>
.row-actions {
  display: flex;
  gap: 4px;
  align-items: center;
  white-space: nowrap;
}
</style>
