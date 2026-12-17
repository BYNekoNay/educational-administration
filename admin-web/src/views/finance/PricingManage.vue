<template>
  <div>
    <div class="page-header">
      <h3>套餐与优惠</h3>
      <el-button type="primary" @click="openCreate">
        {{ activeTab === 'package' ? '新增课时包' : '新增优惠券' }}
      </el-button>
    </div>

    <el-tabs v-model="activeTab">
      <!-- ==================== 阶梯课时包 ==================== -->
      <el-tab-pane label="阶梯课时包" name="package">
        <div class="filter-bar">
          <el-select v-model="packageCourseId" placeholder="全部课程" clearable filterable
                     style="width:220px" @change="loadPackages">
            <el-option v-for="c in courses" :key="c.id" :label="c.name" :value="c.id" />
          </el-select>
          <el-button @click="loadPackages">刷新</el-button>
          <span class="hint">套餐价低于「课程整包价 ÷ 总课时 × 购买课时」的部分即为套餐优惠</span>
        </div>
        <BatchActionBar :count="selectedPackageCount" @clear="clearPackageSelection">
          <template v-if="canBatch">
            <el-button type="primary" size="small" @click="exportSelectedPackages">导出选中</el-button>
            <el-button type="danger" size="small" :loading="batchDeletingPackages" @click="batchDeletePackages">
              批量删除
            </el-button>
          </template>
        </BatchActionBar>
        <el-table
          :ref="setPackageTableRef"
          :data="packages"
          row-key="id"
          v-loading="loadingPackages"
          border
          stripe
          @selection-change="handlePackageSelectionChange"
        >
          <el-table-column type="selection" width="44" />
          <el-table-column prop="id" label="ID" width="60" />
          <el-table-column prop="courseName" label="课程" min-width="150" />
          <el-table-column prop="name" label="套餐名称" min-width="140" />
          <el-table-column prop="lessonCount" label="购买课时" width="100" />
          <el-table-column prop="giftLessons" label="赠送课时" width="100">
            <template #default="{ row }">{{ row.giftLessons || 0 }}</template>
          </el-table-column>
          <el-table-column prop="price" label="套餐价" width="110">
            <template #default="{ row }">¥{{ Number(row.price || 0).toFixed(2) }}</template>
          </el-table-column>
          <el-table-column prop="status" label="状态" width="90">
            <template #default="{ row }">
              <el-tag :type="row.status === 1 ? 'success' : 'info'" size="small">
                {{ row.status === 1 ? '在售' : '停售' }}
              </el-tag>
            </template>
          </el-table-column>
          <el-table-column label="操作" width="140" fixed="right">
            <template #default="{ row }">
              <el-button link type="primary" size="small" @click="openPackageEdit(row)">编辑</el-button>
              <el-button link type="danger" size="small" @click="removePackage(row)">删除</el-button>
            </template>
          </el-table-column>
        </el-table>
      </el-tab-pane>

      <!-- ==================== 优惠券 ==================== -->
      <el-tab-pane label="优惠券管理" name="promotion">
        <div class="filter-bar">
          <el-button @click="loadPromotions">刷新</el-button>
          <span class="hint">满减/折扣可与课时包叠加；活动赠课只加课时不改金额；配额留空表示不限量</span>
        </div>
        <BatchActionBar :count="selectedPromotionCount" @clear="clearPromotionSelection">
          <template v-if="canBatch">
            <el-button type="primary" size="small" @click="exportSelectedPromotions">导出选中</el-button>
            <el-button type="success" size="small" :loading="batchTogglingPromotions" @click="batchTogglePromotions(1)">
              批量启用
            </el-button>
            <el-button type="warning" size="small" :loading="batchTogglingPromotions" @click="batchTogglePromotions(0)">
              批量停用
            </el-button>
          </template>
        </BatchActionBar>
        <el-table
          :ref="setPromotionTableRef"
          :data="promotions"
          row-key="id"
          v-loading="loadingPromotions"
          border
          stripe
          @selection-change="handlePromotionSelectionChange"
        >
          <el-table-column type="selection" width="44" />
          <el-table-column prop="id" label="ID" width="60" />
          <el-table-column prop="code" label="优惠码" width="130">
            <template #default="{ row }"><span style="font-family: monospace">{{ row.code }}</span></template>
          </el-table-column>
          <el-table-column prop="name" label="名称" min-width="140" />
          <el-table-column label="类型" width="100">
            <template #default="{ row }">
              <el-tag size="small" :type="row.type === 1 ? 'warning' : row.type === 2 ? 'success' : 'primary'">
                {{ row.type === 1 ? '满减' : row.type === 2 ? '折扣' : '赠课' }}
              </el-tag>
            </template>
          </el-table-column>
          <el-table-column label="优惠内容" width="130">
            <template #default="{ row }">
              <span v-if="row.type === 1">减 ¥{{ Number(row.discountAmount || 0).toFixed(2) }}</span>
              <span v-else-if="row.type === 2">{{ Number((Number(row.discountRate || 0) * 10).toFixed(1)) }} 折</span>
              <span v-else>赠 {{ row.bonusLessons || 0 }} 课时</span>
            </template>
          </el-table-column>
          <el-table-column label="最低消费" width="110">
            <template #default="{ row }">¥{{ Number(row.minAmount || 0).toFixed(2) }}</template>
          </el-table-column>
          <el-table-column label="有效期" min-width="200">
            <template #default="{ row }">{{ fmt(row.validFrom) }} ~ {{ fmt(row.validTo) }}</template>
          </el-table-column>
          <el-table-column label="配额" width="120">
            <template #default="{ row }">
              {{ row.totalQuota == null ? '不限量' : row.usedCount + ' / ' + row.totalQuota }}
            </template>
          </el-table-column>
          <el-table-column label="每生限领" width="90">
            <template #default="{ row }">{{ row.perStudentLimit }} 次</template>
          </el-table-column>
          <el-table-column label="退费退配额" width="100">
            <template #default="{ row }">{{ row.quotaReturnOnRefund === 1 ? '是' : '否' }}</template>
          </el-table-column>
          <el-table-column prop="status" label="状态" width="90">
            <template #default="{ row }">
              <el-tag :type="row.status === 1 ? 'success' : 'info'" size="small">
                {{ row.status === 1 ? '启用' : '停用' }}
              </el-tag>
            </template>
          </el-table-column>
          <el-table-column label="操作" width="170" fixed="right">
            <template #default="{ row }">
              <el-button link type="primary" size="small" @click="openPromotionEdit(row)">编辑</el-button>
              <el-button link :type="row.status === 1 ? 'warning' : 'success'" size="small"
                         @click="togglePromotion(row)">
                {{ row.status === 1 ? '停用' : '启用' }}
              </el-button>
            </template>
          </el-table-column>
        </el-table>
      </el-tab-pane>
    </el-tabs>

    <!-- 课时包编辑 -->
    <el-dialog :title="pkgForm.id ? '编辑课时包' : '新增课时包'" v-model="pkgVisible" width="460px">
      <el-form :model="pkgForm" label-width="90px">
        <el-form-item label="课程">
          <el-select v-model="pkgForm.courseId" filterable :disabled="!!pkgForm.id" style="width:100%">
            <el-option v-for="c in courses" :key="c.id" :label="c.name" :value="c.id" />
          </el-select>
        </el-form-item>
        <el-form-item label="套餐名称">
          <el-input v-model="pkgForm.name" maxlength="50" placeholder="如：24 课时标准包" />
        </el-form-item>
        <el-form-item label="购买课时">
          <el-input-number v-model="pkgForm.lessonCount" :min="0.01" :precision="2" style="width:100%" />
        </el-form-item>
        <el-form-item label="套餐价">
          <el-input-number v-model="pkgForm.price" :min="0.01" :precision="2" style="width:100%" />
        </el-form-item>
        <el-form-item label="赠送课时">
          <el-input-number v-model="pkgForm.giftLessons" :min="0" :precision="2" style="width:100%" />
        </el-form-item>
        <el-form-item label="状态">
          <el-switch v-model="pkgForm.status" :active-value="1" :inactive-value="0"
                     active-text="在售" inactive-text="停售" />
        </el-form-item>
      </el-form>
      <template #footer>
        <el-button @click="pkgVisible = false">取消</el-button>
        <el-button type="primary" :loading="saving" @click="savePackage">保存</el-button>
      </template>
    </el-dialog>

    <!-- 优惠券编辑 -->
    <el-dialog :title="promoForm.id ? '编辑优惠券' : '新增优惠券'" v-model="promoVisible" width="520px">
      <el-form :model="promoForm" label-width="100px">
        <el-form-item label="优惠码">
          <el-input v-model="promoForm.code" maxlength="32" :disabled="!!promoForm.id"
                    placeholder="如：WELCOME50" />
        </el-form-item>
        <el-form-item label="名称">
          <el-input v-model="promoForm.name" maxlength="50" />
        </el-form-item>
        <el-form-item label="类型">
          <el-radio-group v-model="promoForm.type">
            <el-radio-button :value="1">满减</el-radio-button>
            <el-radio-button :value="2">折扣</el-radio-button>
            <el-radio-button :value="3">赠课</el-radio-button>
          </el-radio-group>
        </el-form-item>
        <el-form-item v-if="promoForm.type === 1" label="满减金额">
          <el-input-number v-model="promoForm.discountAmount" :min="0.01" :precision="2" style="width:100%" />
        </el-form-item>
        <el-form-item v-if="promoForm.type === 2" label="折扣系数">
          <el-input-number v-model="promoForm.discountRate" :min="0.01" :max="0.99" :step="0.05"
                           :precision="2" style="width:100%" />
        </el-form-item>
        <el-form-item v-if="promoForm.type === 3" label="赠送课时">
          <el-input-number v-model="promoForm.bonusLessons" :min="0.01" :precision="2" style="width:100%" />
        </el-form-item>
        <el-form-item label="最低消费">
          <el-input-number v-model="promoForm.minAmount" :min="0" :precision="2" style="width:100%" />
        </el-form-item>
        <el-form-item label="有效期">
          <el-date-picker v-model="promoRange" type="datetimerange" style="width:100%"
                          value-format="YYYY-MM-DDTHH:mm:ss"
                          start-placeholder="生效时间" end-placeholder="失效时间" />
        </el-form-item>
        <el-form-item label="总配额">
          <el-input-number v-model="promoForm.totalQuota" :min="1" :precision="0" style="width:100%"
                           placeholder="留空表示不限量" />
        </el-form-item>
        <el-form-item label="每生限领">
          <el-input-number v-model="promoForm.perStudentLimit" :min="1" :precision="0" style="width:100%" />
        </el-form-item>
        <el-form-item label="退费退配额">
          <el-switch v-model="promoForm.quotaReturnOnRefund" :active-value="1" :inactive-value="0"
                     active-text="是（仅课时未消耗）" inactive-text="否" />
        </el-form-item>
      </el-form>
      <template #footer>
        <el-button @click="promoVisible = false">取消</el-button>
        <el-button type="primary" :loading="saving" @click="savePromotion">保存</el-button>
      </template>
    </el-dialog>
  </div>
</template>

<script setup lang="ts">
import { ref, reactive, computed, onMounted } from 'vue'
import { ElMessage, ElMessageBox } from 'element-plus'
import { pricingApi, financeOptionApi } from '@/api/finance'
import { showError } from '@/utils/error'
import { useAuthStore } from '@/stores/auth'
import BatchActionBar from '@/components/BatchActionBar.vue'
import { useTableSelection } from '@/composables/useTableSelection'
import { exportCsv } from '@/utils/csv'
import type { CoursePackageItem, PromotionItem } from '@/types'

const activeTab = ref<'package' | 'promotion'>('package')

// ---- 批量选择 ----
const canBatch = computed(() => {
  try { return useAuthStore().hasPermission('menu:pricing') } catch { return false }
})
const {
  selectedRows: selectedPackages,
  selectedCount: selectedPackageCount,
  handleSelectionChange: handlePackageSelectionChange,
  setTableRef: setPackageTableRef,
  clear: clearPackageSelection,
} = useTableSelection<CoursePackageItem>()
const {
  selectedRows: selectedPromotions,
  selectedCount: selectedPromotionCount,
  handleSelectionChange: handlePromotionSelectionChange,
  setTableRef: setPromotionTableRef,
  clear: clearPromotionSelection,
} = useTableSelection<PromotionItem>()
const batchDeletingPackages = ref(false)
const batchTogglingPromotions = ref(false)

function exportSelectedPackages() {
  if (!canBatch.value) return
  if (selectedPackages.value.length === 0) {
    ElMessage.warning('请先选择要导出的课时包')
    return
  }
  exportCsv(`课时包_${new Date().toISOString().slice(0, 10)}.csv`, selectedPackages.value, [
    { label: 'ID', value: (r) => r.id },
    { label: '课程', value: (r) => r.courseName },
    { label: '套餐名称', value: (r) => r.name },
    { label: '购买课时', value: (r) => r.lessonCount },
    { label: '赠送课时', value: (r) => r.giftLessons || 0 },
    { label: '套餐价', value: (r) => Number(r.price || 0).toFixed(2) },
    { label: '状态', value: (r) => (r.status === 1 ? '在售' : '停售') },
  ])
  ElMessage.success(`已导出 ${selectedPackages.value.length} 条`)
}

function exportSelectedPromotions() {
  if (!canBatch.value) return
  if (selectedPromotions.value.length === 0) {
    ElMessage.warning('请先选择要导出的优惠券')
    return
  }
  exportCsv(`优惠券_${new Date().toISOString().slice(0, 10)}.csv`, selectedPromotions.value, [
    { label: 'ID', value: (r) => r.id },
    { label: '优惠码', value: (r) => r.code },
    { label: '名称', value: (r) => r.name },
    { label: '类型', value: (r) => (r.type === 1 ? '满减' : r.type === 2 ? '折扣' : '赠课') },
    {
      label: '优惠内容',
      value: (r) => r.type === 1
        ? `减 ${Number(r.discountAmount || 0).toFixed(2)}`
        : r.type === 2 ? `${Number((Number(r.discountRate || 0) * 10).toFixed(1))} 折` : `赠 ${r.bonusLessons || 0} 课时`,
    },
    { label: '最低消费', value: (r) => Number(r.minAmount || 0).toFixed(2) },
    { label: '有效期', value: (r) => `${fmt(r.validFrom)} ~ ${fmt(r.validTo)}` },
    { label: '状态', value: (r) => (r.status === 1 ? '启用' : '停用') },
  ])
  ElMessage.success(`已导出 ${selectedPromotions.value.length} 条`)
}

async function batchDeletePackages() {
  if (!canBatch.value) return
  const targets = selectedPackages.value.filter((row) => row.id != null)
  if (targets.length === 0) {
    ElMessage.warning('请先选择要删除的课时包')
    return
  }
  try {
    await ElMessageBox.confirm(`确认删除所选 ${targets.length} 个课时包？`, '批量删除确认', { type: 'warning' })
  } catch {
    return
  }
  batchDeletingPackages.value = true
  let success = 0
  let failed = 0
  for (const row of targets) {
    try {
      await pricingApi.deletePackage(row.id!)
      success++
    } catch {
      failed++
    }
  }
  batchDeletingPackages.value = false
  if (success > 0) ElMessage.success(`已删除 ${success} 个课时包`)
  if (failed > 0) ElMessage.warning(`${failed} 个课时包删除失败`)
  loadPackages()
}

async function batchTogglePromotions(status: number) {
  if (!canBatch.value) return
  const targets = selectedPromotions.value.filter((row) => row.id != null && row.status !== status)
  if (targets.length === 0) {
    ElMessage.warning(status === 1 ? '所选优惠券均已是启用状态' : '所选优惠券均已是停用状态')
    return
  }
  try {
    await ElMessageBox.confirm(
      `确认${status === 1 ? '启用' : '停用'}所选 ${targets.length} 张优惠券？`,
      '批量操作确认',
      { type: 'warning' }
    )
  } catch {
    return
  }
  batchTogglingPromotions.value = true
  let success = 0
  let failed = 0
  for (const row of targets) {
    try {
      await pricingApi.togglePromotion(row.id!, status)
      success++
    } catch {
      failed++
    }
  }
  batchTogglingPromotions.value = false
  if (success > 0) ElMessage.success(`已${status === 1 ? '启用' : '停用'} ${success} 张优惠券`)
  if (failed > 0) ElMessage.warning(`${failed} 张优惠券操作失败`)
  loadPromotions()
}
const courses = ref<Array<{ id: number; name: string; price: number; totalLessons: number }>>([])
const packages = ref<CoursePackageItem[]>([])
const promotions = ref<PromotionItem[]>([])
const loadingPackages = ref(false)
const loadingPromotions = ref(false)
const saving = ref(false)
const packageCourseId = ref<number | null>(null)

const pkgVisible = ref(false)
const pkgForm = reactive<Partial<CoursePackageItem>>({
  courseId: undefined, name: '', lessonCount: 10, price: 900, giftLessons: 0, status: 1,
})
const promoVisible = ref(false)
const promoRange = ref<string[]>([])
const promoForm = reactive<Partial<PromotionItem>>({
  code: '', name: '', type: 1, discountAmount: 50, discountRate: 0.85, bonusLessons: 2,
  minAmount: 0, totalQuota: null, perStudentLimit: 1, quotaReturnOnRefund: 0,
})

function fmt(t?: string | null) {
  return t ? String(t).replace('T', ' ').slice(0, 16) : '-'
}

async function loadCourses() {
  try {
    const res = await financeOptionApi.courses()
    courses.value = res.data || []
  } catch { /* 下拉失败不阻塞列表 */ }
}

async function loadPackages() {
  loadingPackages.value = true
  try {
    const res = await pricingApi.packages(packageCourseId.value ?? undefined)
    packages.value = res.data || []
    clearPackageSelection()
  } catch (e) { showError(e, '加载课时包失败') }
  finally { loadingPackages.value = false }
}

async function loadPromotions() {
  loadingPromotions.value = true
  try {
    const res = await pricingApi.promotions()
    promotions.value = res.data || []
    clearPromotionSelection()
  } catch (e) { showError(e, '加载优惠券失败') }
  finally { loadingPromotions.value = false }
}

function openCreate() {
  if (activeTab.value === 'package') openPackageEdit(null)
  else openPromotionEdit(null)
}

function openPackageEdit(row: CoursePackageItem | null) {
  pkgForm.id = row?.id
  pkgForm.courseId = row?.courseId ?? (packageCourseId.value ?? undefined)
  pkgForm.name = row?.name || ''
  pkgForm.lessonCount = row?.lessonCount ?? 10
  pkgForm.price = row?.price ?? 900
  pkgForm.giftLessons = row?.giftLessons ?? 0
  pkgForm.status = row?.status ?? 1
  pkgVisible.value = true
}

async function savePackage() {
  if (!pkgForm.courseId) return ElMessage.warning('请选择课程')
  if (!pkgForm.lessonCount || !pkgForm.price) return ElMessage.warning('购买课时与套餐价必须大于0')
  saving.value = true
  try {
    const payload = {
      courseId: pkgForm.courseId,
      name: pkgForm.name,
      lessonCount: pkgForm.lessonCount,
      price: pkgForm.price,
      giftLessons: pkgForm.giftLessons ?? 0,
      status: pkgForm.status ?? 1,
    }
    if (pkgForm.id) await pricingApi.updatePackage(pkgForm.id, payload)
    else await pricingApi.createPackage(payload)
    ElMessage.success('已保存')
    pkgVisible.value = false
    loadPackages()
  } catch (e) { showError(e, '保存课时包失败') }
  finally { saving.value = false }
}

async function removePackage(row: CoursePackageItem) {
  try {
    await ElMessageBox.confirm(`确认删除套餐「${row.name || row.lessonCount + ' 课时包'}」？`, '删除确认',
      { type: 'warning' })
    await pricingApi.deletePackage(row.id!)
    ElMessage.success('已删除')
    loadPackages()
  } catch (e: any) {
    if (e === 'cancel' || e === 'close') return
    showError(e, '删除失败')
  }
}

function openPromotionEdit(row: PromotionItem | null) {
  promoForm.id = row?.id
  promoForm.code = row?.code || ''
  promoForm.name = row?.name || ''
  promoForm.type = row?.type ?? 1
  promoForm.discountAmount = row?.discountAmount ?? 50
  promoForm.discountRate = row?.discountRate ?? 0.85
  promoForm.bonusLessons = row?.bonusLessons ?? 2
  promoForm.minAmount = row?.minAmount ?? 0
  promoForm.totalQuota = row?.totalQuota ?? null
  promoForm.perStudentLimit = row?.perStudentLimit ?? 1
  promoForm.quotaReturnOnRefund = row?.quotaReturnOnRefund ?? 0
  promoRange.value = row?.validFrom && row?.validTo ? [row.validFrom, row.validTo] : []
  promoVisible.value = true
}

async function savePromotion() {
  if (!promoForm.code?.trim()) return ElMessage.warning('请填写优惠码')
  if (!promoForm.name?.trim()) return ElMessage.warning('请填写名称')
  if (!promoRange.value || promoRange.value.length !== 2) return ElMessage.warning('请选择有效期')
  if (String(promoRange.value[1]) <= String(promoRange.value[0])) {
    return ElMessage.warning('有效期结束日期必须晚于开始日期')
  }
  if (promoForm.type === 1 && !(Number(promoForm.discountAmount) > 0)) {
    return ElMessage.warning('满减金额必须大于 0')
  }
  if (promoForm.type === 2) {
    const rate = Number(promoForm.discountRate)
    if (!(rate > 0 && rate < 1)) return ElMessage.warning('折扣率必须大于 0 且小于 1')
  }
  if (promoForm.type === 3 && !(Number(promoForm.bonusLessons) > 0)) {
    return ElMessage.warning('赠送课时必须大于 0')
  }
  saving.value = true
  try {
    const payload: Partial<PromotionItem> = {
      code: promoForm.code.trim(),
      name: promoForm.name.trim(),
      type: promoForm.type,
      discountAmount: promoForm.type === 1 ? promoForm.discountAmount : null,
      discountRate: promoForm.type === 2 ? promoForm.discountRate : null,
      bonusLessons: promoForm.type === 3 ? promoForm.bonusLessons : null,
      minAmount: promoForm.minAmount ?? 0,
      validFrom: promoRange.value[0],
      validTo: promoRange.value[1],
      totalQuota: promoForm.totalQuota ?? null,
      perStudentLimit: promoForm.perStudentLimit ?? 1,
      quotaReturnOnRefund: promoForm.quotaReturnOnRefund ?? 0,
    }
    if (promoForm.id) await pricingApi.updatePromotion(promoForm.id, payload)
    else await pricingApi.createPromotion(payload)
    ElMessage.success('已保存')
    promoVisible.value = false
    loadPromotions()
  } catch (e) { showError(e, '保存优惠券失败') }
  finally { saving.value = false }
}

async function togglePromotion(row: PromotionItem) {
  const target = row.status === 1 ? 0 : 1
  try {
    await pricingApi.togglePromotion(row.id!, target)
    ElMessage.success(target === 1 ? '已启用' : '已停用')
    loadPromotions()
  } catch (e) { showError(e, '切换状态失败') }
}

onMounted(() => {
  loadCourses()
  loadPackages()
  loadPromotions()
})
</script>

<style scoped>
.filter-bar { display: flex; align-items: center; gap: 12px; margin-bottom: 12px; flex-wrap: wrap; }
.hint { font-size: 12px; color: var(--neutral-400); }
</style>
