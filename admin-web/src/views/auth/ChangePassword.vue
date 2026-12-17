<template>
  <div class="cp-page">
    <el-card class="cp-card">
      <h3 class="cp-title">修改密码</h3>
      <p class="cp-tip">
        为保障账号安全，请先设置新密码后再继续使用系统。
        修改成功后其他设备将退出登录。
      </p>

      <el-form label-width="96px">
        <el-form-item label="原密码">
          <el-input v-model="form.oldPassword" type="password" show-password placeholder="请输入当前密码" />
        </el-form-item>
        <el-form-item label="新密码">
          <el-input v-model="form.newPassword" type="password" show-password placeholder="至少 6 位，需含字母和数字" />
        </el-form-item>
        <el-form-item label="确认新密码">
          <el-input v-model="form.confirm" type="password" show-password placeholder="再次输入新密码" />
        </el-form-item>
      </el-form>

      <el-button type="primary" :loading="saving" data-readonly-allow style="width: 100%" @click="submit">
        确认修改
      </el-button>
    </el-card>
  </div>
</template>

<script setup lang="ts">
import { reactive, ref } from 'vue'
import { useRouter } from 'vue-router'
import { ElMessage } from 'element-plus'
import request from '@/api/request'
import { useAuthStore } from '@/stores/auth'
import { useNotificationStore } from '@/stores/notification'
import { showError } from '@/utils/error'

const router = useRouter()
const authStore = useAuthStore()
const notificationStore = useNotificationStore()
const saving = ref(false)
const form = reactive({ oldPassword: '', newPassword: '', confirm: '' })

async function submit() {
  if (!form.oldPassword) {
    ElMessage.warning('请输入原密码')
    return
  }
  if (!form.newPassword || form.newPassword.length < 6 || !/[a-zA-Z]/.test(form.newPassword) || !/[0-9]/.test(form.newPassword)) {
    ElMessage.warning('新密码需至少 6 位且同时包含字母和数字')
    return
  }
  if (form.newPassword !== form.confirm) {
    ElMessage.warning('两次输入的新密码不一致')
    return
  }

  saving.value = true
  try {
    await request.put('/auth/password', {
      oldPassword: form.oldPassword,
      newPassword: form.newPassword,
    })
    // 改密后旧 token 已因 version 递增失效：先断开 SSE 连接（否则 onerror 会拿着
    // 旧 token 无限退避重连，把页面拖死在改密页），清未读角标并完整登出再回登录页
    ElMessage.success('密码已更新，请重新登录')
    notificationStore.disconnect()
    notificationStore.reset()
    authStore.logout()
    router.replace('/login')
  } catch (e: any) {
    showError(e, '修改失败')
  } finally {
    saving.value = false
  }
}
</script>

<style scoped>
.cp-page {
  min-height: 100vh;
  display: flex;
  align-items: center;
  justify-content: center;
  background: #f5f7fa;
}

.cp-card {
  width: 440px;
  padding: 8px 12px;
}

.cp-title {
  margin: 0 0 8px;
  font-size: 18px;
  font-weight: 600;
}

.cp-tip {
  margin: 0 0 20px;
  color: #909399;
  font-size: 13px;
  line-height: 1.6;
}
</style>
