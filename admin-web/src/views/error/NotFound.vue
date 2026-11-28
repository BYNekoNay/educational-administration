<template>
  <div style="display:flex;flex-direction:column;align-items:center;justify-content:center;min-height:60vh;gap:12px">
    <div style="font-size:72px;font-weight:700;color:var(--el-color-info)">404</div>
    <p style="color:var(--el-text-color-secondary)">页面不存在或已被移除</p>
    <el-button type="primary" @click="$router.push('/admin/dashboard')">返回首页</el-button>
  </div>
</template>

<script setup lang="ts">
// 路由 catch-all 的落地页：替代原先"未知路径静默 redirect 回看板"的行为，
// 让用户明确知道地址错了，而不是以为操作生效了
</script>
