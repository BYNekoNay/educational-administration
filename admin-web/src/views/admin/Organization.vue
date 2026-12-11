<template>
  <div>
    <div class="page-header"><h3>机构信息配置</h3></div>
    <el-tabs v-model="activeTab">
      <el-tab-pane label="机构信息" name="organization">
        <el-card>
          <el-form ref="formRef" :model="form" :rules="rules" label-width="100px" v-loading="loading">
            <el-form-item label="机构名称" prop="orgName">
              <el-input v-model="form.orgName" placeholder="请输入机构名称" :disabled="!canSave" />
            </el-form-item>
            <el-form-item label="校区" prop="campus">
              <el-input v-model="form.campus" placeholder="请输入校区" :disabled="!canSave" />
            </el-form-item>
            <el-form-item label="联系电话" prop="contactPhone">
              <el-input v-model="form.contactPhone" placeholder="请输入联系电话" :disabled="!canSave" />
            </el-form-item>
            <el-form-item label="地址" prop="address">
              <el-input v-model="form.address" placeholder="请输入地址" :disabled="!canSave" />
            </el-form-item>
            <el-form-item>
              <!-- 后端 PUT /admin/organization 仅放行 SUPER_ADMIN（GET 放行 SUPER_ADMIN/EDU_ADMIN/FINANCE），
                   非超管只读展示，避免填完表单点保存吃 403 -->
              <el-button v-if="canSave" type="primary" :loading="saving" @click="handleSave">保存</el-button>
              <span v-else style="color:#909399;font-size:13px">仅超级管理员可修改机构配置</span>
            </el-form-item>
          </el-form>
        </el-card>
      </el-tab-pane>

      <el-tab-pane label="系统业务参数" name="configs">
        <el-card>
          <el-table :data="configs" v-loading="configLoading" border stripe size="small">
            <el-table-column prop="configKey" label="参数键" min-width="220" />
            <el-table-column prop="description" label="说明" min-width="220" show-overflow-tooltip />
            <el-table-column prop="valueType" label="类型" width="90" />
            <el-table-column prop="configValue" label="当前值" width="200">
              <template #default="{ row }">
                <span>{{ row.configValue }}</span>
                <!-- 通知外发通道：缺真实凭据时只会走模拟通道，界面明确标注避免误以为已真实发送 -->
                <el-tag v-if="row.configKey === 'notification.outbound_channel'" size="small" type="info"
                        style="margin-left:4px">未配凭据时仅模拟</el-tag>
              </template>
            </el-table-column>
            <el-table-column label="操作" width="100">
              <template #default="{ row }">
                <el-button v-if="canSave && row.editable === 1" size="small" type="primary" @click="openConfig(row)">修改</el-button>
                <span v-else style="color:#909399;font-size:12px">只读</span>
              </template>
            </el-table-column>
          </el-table>
        </el-card>
      </el-tab-pane>
    </el-tabs>

    <el-dialog :title="`修改参数：${editingConfig?.configKey || ''}`" v-model="configDialogVisible" width="420px">
      <el-form label-width="80px">
        <el-form-item label="说明">
          <span>{{ editingConfig?.description }}</span>
        </el-form-item>
        <el-form-item label="参数值">
          <el-input v-model="configValue" :placeholder="editingConfig?.valueType" />
        </el-form-item>
      </el-form>
      <template #footer>
        <el-button @click="configDialogVisible = false">取消</el-button>
        <el-button type="primary" :loading="configSaving" @click="saveConfig">保存</el-button>
      </template>
    </el-dialog>
  </div>
</template>

<script setup lang="ts">
import { ref, reactive, onMounted } from 'vue'
import { ElMessage } from 'element-plus'
import { organizationApi, sysConfigApi } from '@/api/auth'
import { showError } from '@/utils/error'
import type { SysConfigItem } from '@/types'

const activeTab = ref('organization')
const loading = ref(false)
const saving = ref(false)

/** 当前用户是否可保存（后端仅放行 SUPER_ADMIN） */
function checkCanSave(): boolean {
  try {
    const raw = localStorage.getItem('userInfo')
    const info = raw ? JSON.parse(raw) : null
    return info?.roleCode === 'SUPER_ADMIN'
  } catch {
    return false
  }
}
const canSave = checkCanSave()

const form = reactive({
  id: undefined as number | undefined,
  orgName: '',
  campus: '',
  contactPhone: '',
  address: '',
})

const formRef = ref()
const rules = {
  orgName: [
    { required: true, message: '请输入机构名称', trigger: 'blur' },
    { max: 50, message: '机构名称不超过 50 个字符', trigger: 'blur' },
  ],
  campus: [{ max: 50, message: '校区名称不超过 50 个字符', trigger: 'blur' }],
  // 空值放行，填了必须是合法电话格式
  contactPhone: [
    { max: 20, message: '联系电话不超过 20 个字符', trigger: 'blur' },
    { pattern: /^$|^[\d\-+() ]{6,20}$/, message: '请输入正确的联系电话', trigger: 'blur' },
  ],
  address: [{ max: 200, message: '地址不超过 200 个字符', trigger: 'blur' }],
}

const configs = ref<SysConfigItem[]>([])
const configLoading = ref(false), configSaving = ref(false)
const configDialogVisible = ref(false)
const editingConfig = ref<SysConfigItem | null>(null)
const configValue = ref('')

async function loadData() {
  loading.value = true
  try {
    const res = await organizationApi.get()
    const data = res.data
    if (data) {
      form.id = data.id
      form.orgName = data.orgName || ''
      form.campus = data.campus || ''
      form.contactPhone = data.contactPhone || ''
      form.address = data.address || ''
    }
  } catch (e) {
    showError(e, '加载机构信息失败')
  } finally {
    loading.value = false
  }
}

async function handleSave() {
  const valid = await formRef.value?.validate().catch(() => false)
  if (!valid) { ElMessage.warning('请检查机构名称、电话与地址等字段'); return }
  saving.value = true
  try {
    await organizationApi.update({
      id: form.id,
      orgName: form.orgName,
      campus: form.campus,
      contactPhone: form.contactPhone,
      address: form.address,
    })
    ElMessage.success('保存成功')
  } catch (e) {
    showError(e, '保存失败')
  } finally {
    saving.value = false
  }
}

async function loadConfigs() {
  configLoading.value = true
  try {
    const res = await sysConfigApi.list()
    configs.value = res.data || []
  } catch (e) {
    showError(e, '加载系统业务参数失败')
  } finally {
    configLoading.value = false
  }
}

function openConfig(row: SysConfigItem) {
  editingConfig.value = row
  configValue.value = row.configValue
  configDialogVisible.value = true
}

async function saveConfig() {
  if (!editingConfig.value || !configValue.value.trim()) {
    ElMessage.warning('参数值不能为空')
    return
  }
  configSaving.value = true
  try {
    await sysConfigApi.update(editingConfig.value.configKey, configValue.value.trim())
    ElMessage.success('参数已更新')
    configDialogVisible.value = false
    loadConfigs()
  } catch (e) {
    showError(e, '参数更新失败')
  } finally {
    configSaving.value = false
  }
}

onMounted(() => { loadData(); loadConfigs() })
</script>
