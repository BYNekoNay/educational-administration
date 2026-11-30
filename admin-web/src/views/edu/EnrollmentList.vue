<template>
  <div>
    <div class="page-header">
      <h3>报名审核</h3>
    </div>
    <div style="margin-bottom:12px;display:flex;gap:8px">
      <el-input v-model="keyword" placeholder="搜索学员/课程" clearable style="width:240px" @keyup.enter="handleSearch" />
      <el-select v-model="statusFilter" placeholder="全部状态" clearable style="width:140px" @change="handleSearch">
        <el-option :value="1" label="待审核" />
        <el-option :value="2" label="待缴费" />
        <el-option :value="3" label="已完成" />
        <el-option :value="4" label="已拒绝" />
        <el-option :value="5" label="已失效" />
        <el-option :value="6" label="已退费" />
      </el-select>
      <el-button type="primary" @click="handleSearch">搜索</el-button>
      <el-button @click="resetSearch">重置</el-button>
    </div>
    <el-table :data="tableData" v-loading="loading" border stripe @sort-change="handleSortChange">
      <el-table-column prop="id" label="ID" width="60" sortable="custom" />
      <el-table-column prop="studentName" label="学员" min-width="80" />
      <el-table-column prop="parentName" label="家长" min-width="80" />
      <el-table-column prop="courseName" label="课程" min-width="100" />
      <el-table-column prop="className" label="意向班级" min-width="120" />
      <el-table-column prop="status" label="状态" width="100" sortable="custom">
        <template #default="{ row }">
          <el-tag v-if="row.status === 1" type="warning">待审核</el-tag>
          <el-tag v-else-if="row.status === 2" type="primary">待缴费</el-tag>
          <el-tag v-else-if="row.status === 3" type="success">已完成</el-tag>
          <el-tag v-else-if="row.status === 4" type="danger">已拒绝</el-tag>
          <el-tag v-else-if="row.status === 5" type="info">已失效</el-tag>
          <el-tag v-else-if="row.status === 6" type="info">已退费</el-tag>
          <el-tag v-else type="info">未知</el-tag>
        </template>
      </el-table-column>
      <el-table-column prop="auditorName" label="审核人" min-width="80" />
      <el-table-column prop="auditRemark" label="审核备注" min-width="120" />
      <el-table-column prop="createTime" label="申请时间" width="170" sortable="custom" />
      <el-table-column label="留位" width="120">
        <template #default="{ row }">
          <span v-if="row.status === 2" :class="{ 'hold-expired': holdExpired(row) }">{{ holdText(row) }}</span>
          <span v-else style="color: #999">--</span>
        </template>
      </el-table-column>
      <el-table-column label="操作" width="250" fixed="right">
        <template #default="{ row }">
          <div style="display: flex; gap: 4px; white-space: nowrap; align-items: center">
            <template v-if="row.status === 1 && canAuditEnrollment">
              <el-button size="small" type="success" @click="quickApprove(row)" :loading="auditing">通过</el-button>
              <el-button size="small" type="primary" @click="openPay(row)">通过并收款</el-button>
              <el-button size="small" type="danger" @click="showReject(row)">拒绝</el-button>
            </template>
            <span v-else style="color: #999">--</span>
          </div>
        </template>
      </el-table-column>
    </el-table>
    <el-pagination
      style="margin-top: 16px; justify-content: flex-end"
      v-model:current-page="pageNum" v-model:page-size="pageSize"
      :total="total" layout="sizes, total, prev, pager, next" :page-sizes="[10, 20, 50, 100]"
      @change="loadData"
    />

    <!-- 通过并收款弹窗：单事务完成「审核通过 + 缴费入账」 -->
    <el-dialog title="通过并收款" v-model="payVisible" width="460px">
      <el-form :model="payForm" label-width="90px">
        <el-form-item label="学员 / 课程">{{ payRow?.studentName || '-' }} · {{ payRow?.courseName || '-' }}</el-form-item>
        <el-form-item label="课时数">
          <el-input-number v-model="payForm.lessonCount" :min="0.01" :precision="2" style="width: 100%" />
        </el-form-item>
        <el-form-item label="实收金额">
          <el-input-number v-model="payForm.amount" :min="0.01" :precision="2" style="width: 100%" />
        </el-form-item>
        <el-form-item label="支付方式">
          <el-select v-model="payForm.payType" style="width: 100%">
            <el-option :value="2" label="模拟支付" />
            <el-option :value="1" label="现金" />
            <el-option :value="3" label="其他" />
          </el-select>
        </el-form-item>
        <el-form-item label="备注"><el-input v-model="payForm.remark" placeholder="选填" /></el-form-item>
      </el-form>
      <template #footer>
        <el-button @click="payVisible = false">取消</el-button>
        <el-button type="primary" :loading="paying" @click="submitPay">确认收款并完成报名</el-button>
      </template>
    </el-dialog>

    <!-- 拒绝原因弹窗 -->
    <el-dialog title="拒绝原因" v-model="rejectVisible" width="400px">
      <el-input v-model="rejectRemark" placeholder="请输入拒绝原因" type="textarea" :rows="3" />
      <template #footer>
        <el-button @click="rejectVisible = false">取消</el-button>
        <el-button type="danger" @click="handleAudit(rejectRow, 4)" :loading="auditing">确认拒绝</el-button>
      </template>
    </el-dialog>
  </div>
</template>

<script setup lang="ts">
import { ref, reactive, computed, onMounted, onUnmounted } from 'vue'
import { useRoute } from 'vue-router'
import { ElMessage, ElMessageBox } from 'element-plus'
import { enrollmentApi, courseApi } from '@/api/edu'
import { showError } from '@/utils/error'
import { useAuthStore } from '@/stores/auth'
import type { Enrollment } from '@/types'

// 按钮级权限：仅持有报名审核菜单权限的角色可见行内审核按钮（防御性隐藏，避免点击后 403）
const canAuditEnrollment = computed(() => useAuthStore().hasPermission('menu:enrollment'))

const loading = ref(false), auditing = ref(false)
const keyword = ref(''), sortField = ref(''), sortOrder = ref('')
const tableData = ref<Enrollment[]>([])
const pageNum = ref(1), pageSize = ref(10), total = ref(0)
// 状态筛选（后端 page() 已支持该参数；此前后端不接收，前端也没有控件）
const statusFilter = ref<number | undefined>(undefined)
const rejectVisible = ref(false), rejectRow = ref<Enrollment | null>(null), rejectRemark = ref('')

async function loadData() {
  loading.value = true
  try {
    const res = await enrollmentApi.list({ pageNum: pageNum.value, pageSize: pageSize.value, keyword: keyword.value || undefined, status: statusFilter.value, sortField: sortField.value || undefined, sortOrder: sortOrder.value || undefined } as any)
    tableData.value = res.data.records; total.value = res.data.total
  } catch (e) { showError(e, '加载报名列表失败') }
  finally { loading.value = false }
}

function handleSearch() { pageNum.value = 1; loadData() }
function resetSearch() { keyword.value = ''; statusFilter.value = undefined; sortField.value = ''; sortOrder.value = ''; pageNum.value = 1; loadData() }
function handleSortChange({ prop, order }: { prop: string; order: string | null }) {
  sortField.value = order ? prop : ''
  sortOrder.value = order === 'ascending' ? 'asc' : order === 'descending' ? 'desc' : ''
  pageNum.value = 1; loadData()
}

function showReject(row: Enrollment) { rejectRow.value = row; rejectRemark.value = ''; rejectVisible.value = true }

/** 通过：支持填写备注（选填，落库到审核备注列）。原先直接通过无输入入口 */
async function quickApprove(row: Enrollment) {
  let remark = ''
  try {
    const { value } = await ElMessageBox.prompt(
      `${row.studentName || ''}（${row.courseName || ''}）通过后进入待缴费并锁定 24 小时，确认通过？`,
      '通过报名申请',
      {
        confirmButtonText: '确认通过',
        cancelButtonText: '取消',
        inputPlaceholder: '通过备注（选填，家长端可见）',
        type: 'success',
      }
    )
    remark = value || ''
  } catch { return /* 用户取消 */ }
  await handleAudit(row, 2, remark)
}

async function handleAudit(row: Enrollment | null, status: number, remark?: string) {
  auditing.value = true
  try {
    // 拒绝取弹窗 rejectRemark，通过取 prompt 传入的备注。
    // blank 时不传给后端：后端对 blank 不落库，避免覆写已有审核备注（原先硬传空串是覆写隐患）
    const finalRemark = status === 4 ? rejectRemark.value : (remark || '')
    await enrollmentApi.audit(row!.id!, { status, ...(finalRemark ? { remark: finalRemark } : {}) } as any)
    ElMessage.success(status === 2 ? '审核通过，进入待缴费' : '已拒绝')
    rejectVisible.value = false
    loadData()
  } catch (e) { showError(e, '审核失败') } finally { auditing.value = false }
}

// ---- 通过并收款（U2）----
const payVisible = ref(false)
const paying = ref(false)
const payRow = ref<Enrollment | null>(null)
const payForm = reactive({ lessonCount: 0, amount: 0, payType: 2, remark: '' })
const courseOptions = ref<any[]>([])

async function loadCourses() {
  try {
    const res = await courseApi.list({ pageNum: 1, pageSize: 200 })
    courseOptions.value = res.data?.records || []
  } catch { /* 课程下拉失败不阻塞报名列表 */ }
}

function openPay(row: Enrollment) {
  payRow.value = row
  const c = courseOptions.value.find((x: any) => x.id === (row as any).courseId)
  payForm.lessonCount = Number(c?.totalLessons || 0)
  payForm.amount = Number(c?.price || 0)
  payForm.payType = 2
  payForm.remark = ''
  payVisible.value = true
}

async function submitPay() {
  if (!payRow.value?.id) return
  paying.value = true
  try {
    await enrollmentApi.approveAndPay(payRow.value.id, {
      amount: payForm.amount || undefined,
      lessonCount: payForm.lessonCount || undefined,
      payType: payForm.payType,
      remark: payForm.remark || undefined,
    })
    ElMessage.success('已通过并完成收款')
    payVisible.value = false
    loadData()
  } catch (e) { showError(e, '通过并收款失败') } finally { paying.value = false }
}

// ---- 24h 留位倒计时（status=2 展示；超时由后端 60s 定时任务置为已失效）----
const now = ref(Date.now())
let holdTimer: ReturnType<typeof setInterval> | null = null

function holdRemainMs(row: Enrollment) {
  const t = (row as any).holdExpireTime
  if (!t) return null
  return new Date(t).getTime() - now.value
}
function holdExpired(row: Enrollment) {
  const ms = holdRemainMs(row)
  return ms != null && ms <= 0
}
function holdText(row: Enrollment) {
  const ms = holdRemainMs(row)
  if (ms == null) return '--'
  if (ms <= 0) return '已超时'
  const total = Math.floor(ms / 1000)
  return `${Math.floor(total / 3600)}h ${Math.floor((total % 3600) / 60)}m`
}

onMounted(() => {
  // 待办工作台跳转携带 ?status=1：预置状态筛选，直达「待审核」
  // ?. 防御：单测环境无 router 插件时 useRoute() 返回 undefined，不能让挂载崩溃
  const qs = useRoute()?.query?.status
  const n = qs != null ? Number(qs) : NaN
  if (!Number.isNaN(n) && n > 0) statusFilter.value = n
  loadData()
  loadCourses()
  holdTimer = setInterval(() => { now.value = Date.now() }, 30_000)
})

onUnmounted(() => {
  if (holdTimer) { clearInterval(holdTimer); holdTimer = null }
})
</script>

<style scoped>
.hold-expired { color: #f56c6c; font-weight: 600; }
</style>
