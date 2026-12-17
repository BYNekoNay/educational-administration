<template>
  <div>
    <div class="page-header">
      <h3>学员管理</h3>
      <div style="display: flex; gap: 8px">
        <ExportButton url="/export/students" :params="exportParams" label="导出学员" />
        <el-button @click="importVisible = true">批量导入</el-button>
        <el-button type="primary" @click="openDialog(null)">新增学员</el-button>
      </div>
    </div>
    <div style="margin-bottom:12px;display:flex;gap:8px;flex-wrap:wrap">
      <el-input v-model="keyword" placeholder="搜索姓名/电话/学校/家长" clearable style="width:260px" @keyup.enter="handleSearch" />
      <el-select v-model="statusFilter" placeholder="全部状态" clearable style="width:120px">
        <el-option :value="1" label="在读" />
        <el-option :value="2" label="停课" />
        <el-option :value="4" label="退班" />
      </el-select>
      <el-select v-model="classFilter" placeholder="全部班级" clearable filterable style="width:180px">
        <el-option v-for="c in classOptions" :key="c.id" :label="c.className" :value="c.id" />
      </el-select>
      <el-select v-model="teacherFilter" placeholder="全部教师" clearable filterable style="width:160px">
        <el-option v-for="t in teacherOptions" :key="t.id" :label="t.realName || t.username" :value="t.id" />
      </el-select>
      <el-button type="primary" @click="handleSearch">搜索</el-button>
      <el-button @click="resetSearch">重置</el-button>
    </div>
    <el-table :data="tableData" v-loading="loading" border stripe @sort-change="handleSortChange">
      <el-table-column prop="id" label="ID" width="60" sortable="custom" />
      <el-table-column prop="name" label="姓名" sortable="custom" />
      <el-table-column prop="gender" label="性别" width="70">
        <template #default="{ row }">{{ row.gender === 1 ? '男' : row.gender === 2 ? '女' : '-' }}</template>
      </el-table-column>
      <el-table-column prop="birthday" label="出生日期" width="110" sortable="custom" />
      <el-table-column prop="school" label="学校" />
      <el-table-column prop="contactPhone" label="联系电话" width="120" />
      <el-table-column prop="parentName" label="家长" min-width="100">
        <template #default="{ row }">
          <span v-if="row.parentName">{{ row.parentName }}</span>
          <el-tag v-else type="info" size="small">未绑定</el-tag>
        </template>
      </el-table-column>
      <el-table-column prop="status" label="状态" width="80">
        <template #default="{ row }">
          <!-- 后端枚举：1=在读, 2=停课（V18）, 4=已退班 -->
          <el-tag :type="row.status === 1 ? 'success' : row.status === 2 ? 'warning' : row.status === 4 ? 'info' : 'danger'">
            {{ row.status === 1 ? '在读' : row.status === 2 ? '停课' : row.status === 4 ? '退班' : '未知' }}
          </el-tag>
        </template>
      </el-table-column>
      <el-table-column label="剩余课时" width="90" align="right">
        <template #default="{ row }">
          <!-- INC-52：合计为主，hover 展开分课程明细（不同课程单价不同，只看合计无法核账） -->
          <el-popover
            v-if="row.remainingByCourse && row.remainingByCourse.length"
            placement="left"
            trigger="hover"
            :width="240"
          >
            <template #reference>
              <span class="remaining-total">{{ formatLessons(row.remainingLessons) }}</span>
            </template>
            <div class="remaining-detail">
              <div class="remaining-detail-title">剩余课时明细</div>
              <div v-for="c in row.remainingByCourse" :key="c.courseId" class="remaining-detail-row">
                <span class="rd-name">{{ c.courseName || '未知课程' }}</span>
                <span class="rd-amount">{{ formatLessons(c.amount) }} 课时</span>
              </div>
              <div class="remaining-detail-row rd-total">
                <span class="rd-name">合计</span>
                <span class="rd-amount">{{ formatLessons(row.remainingLessons) }} 课时</span>
              </div>
            </div>
          </el-popover>
          <span v-else>{{ row.remainingLessons ?? '—' }}</span>
        </template>
      </el-table-column>
      <el-table-column label="欠课时" width="100" align="right">
        <template #default="{ row }">
          <!-- 后端 arrears 口径是「欠课时合计」（attendance.arrear_lessons 汇总），不是金额，勿加 ¥ -->
          <span v-if="Number(row.arrears || 0) > 0" style="color: var(--el-color-danger); font-weight: 600">
            {{ formatLessons(row.arrears) }} 课时
          </span>
          <span v-else>—</span>
        </template>
      </el-table-column>
      <el-table-column label="最近上课" width="110">
        <template #default="{ row }">{{ row.lastLessonDate || '—' }}</template>
      </el-table-column>
      <el-table-column label="合同状态" width="100">
        <template #default="{ row }">
          <el-tag :type="contractMeta(row.contractStatus).type" size="small">
            {{ contractMeta(row.contractStatus).text }}
          </el-tag>
        </template>
      </el-table-column>
      <el-table-column label="操作" width="220" fixed="right">
        <template #default="{ row }">
          <StudentRowActions
            :row="row"
            @detail="openDetail(row)"
            @edit="openDialog(row)"
            @command="(cmd: string) => handleMore(cmd, row)"
          />
        </template>
      </el-table-column>
      <template #empty>
        <EmptyState description="暂无符合条件的学员" action-text="重置筛选" @action="resetSearch" />
      </template>
    </el-table>
    <el-pagination
      style="margin-top: 16px; justify-content: flex-end"
      v-model:current-page="pageNum"
      v-model:page-size="pageSize"
      :total="total"
      layout="sizes, total, prev, pager, next"
      :page-sizes="[10, 20, 50, 100]"
      @change="loadData"
    />

    <!-- 新增/编辑学员弹窗 -->
    <el-dialog :title="isEdit ? '编辑学员' : '新增学员'" v-model="dialogVisible" width="500px">
      <el-form ref="formRef" :model="form" :rules="rules" label-width="80px">
        <el-form-item label="姓名" prop="name"><el-input v-model="form.name" /></el-form-item>
        <el-form-item label="性别">
          <el-select v-model="form.gender"><el-option :value="1" label="男" /><el-option :value="2" label="女" /></el-select>
        </el-form-item>
        <el-form-item label="出生日期">
          <el-date-picker v-model="form.birthday" type="date" placeholder="选择出生日期" value-format="YYYY-MM-DD" style="width:100%" />
        </el-form-item>
        <el-form-item label="学校"><el-input v-model="form.school" /></el-form-item>
        <el-form-item label="联系电话" prop="contactPhone"><el-input v-model="form.contactPhone" /></el-form-item>
        <!-- 状态由服务端控制（新增置默认、退班流程置 4），后端 create/update 均忽略客户端 status，故不提供编辑 -->
      </el-form>
      <template #footer>
        <el-button @click="dialogVisible = false">取消</el-button>
        <el-button type="primary" @click="handleSave" :loading="saving">保存</el-button>
      </template>
    </el-dialog>

    <!-- 绑定家长弹窗 -->
    <el-dialog title="绑定家长" v-model="bindVisible" width="480px">
      <el-form :model="bindForm" label-width="80px">
        <el-form-item label="学员">{{ currentStudent?.name }}</el-form-item>

        <!-- 已绑定家长列表 -->
        <el-form-item label="已绑定">
          <div v-loading="parentsLoading" style="width:100%">
            <div v-if="boundParents.length === 0" style="color:#909399;font-size:13px">
              暂无绑定家长
            </div>
            <div
              v-for="p in boundParents"
              :key="p.parentUserId"
              style="display:flex;align-items:center;justify-content:space-between;padding:6px 10px;margin-bottom:6px;background:#f5f7fa;border-radius:4px"
            >
              <span>
                {{ p.realName }}
                <el-tag v-if="p.relation" size="small" style="margin-left:6px">{{ p.relation }}</el-tag>
                <span style="color:#909399;font-size:12px;margin-left:6px">{{ p.username }}</span>
              </span>
              <el-button size="small" type="danger" link @click="handleUnbind(p)">删除</el-button>
            </div>
          </div>
        </el-form-item>

        <el-divider style="margin:8px 0" />

        <el-form-item label="新增家长">
          <el-select v-model="bindForm.parentUserId" filterable placeholder="搜索选择家长用户" style="width:100%" @focus="loadUserOptions">
            <el-option v-for="u in userOptions" :key="u.id" :label="u.realName + ' (' + u.username + ')'" :value="u.id" />
          </el-select>
        </el-form-item>
        <el-form-item label="关系"><el-input v-model="bindForm.relation" placeholder="如 父亲/母亲" /></el-form-item>
      </el-form>
      <template #footer>
        <el-button @click="bindVisible = false">关闭</el-button>
        <el-button type="primary" @click="handleBind" :loading="binding">确认绑定</el-button>
      </template>
    </el-dialog>

    <!-- 转班弹窗 -->
    <el-dialog title="学员转班" v-model="transferVisible" width="400px">
      <el-form label-width="80px">
        <el-form-item label="学员">{{ currentStudent?.name }}</el-form-item>
        <el-form-item label="目标班级">
          <el-select v-model="transferTargetClassId" placeholder="请选择目标班级" style="width:100%">
            <el-option v-for="c in transferClassList" :key="c.id"
              :label="`${c.className}（${c.courseName || '无课程'} · 教师:${c.teacherName || '未指定'}）`"
              :value="c.id" />
          </el-select>
        </el-form-item>
        <el-form-item label="转班原因">
          <el-input v-model="transferReason" placeholder="选填，将记录到学籍异动" maxlength="255" />
        </el-form-item>
      </el-form>
      <template #footer>
        <el-button @click="transferVisible = false">取消</el-button>
        <el-button type="primary" @click="handleTransfer" :loading="transferring">确认转班</el-button>
      </template>
    </el-dialog>

    <!-- 停课弹窗（V18） -->
    <el-dialog title="学员停课" v-model="suspendVisible" width="400px">
      <el-form label-width="80px">
        <el-form-item label="学员">{{ currentStudent?.name }}</el-form-item>
        <el-form-item label="停课原因" required>
          <el-input v-model="suspendReason" type="textarea" :rows="2" maxlength="255" placeholder="如：出国旅行、身体原因等" />
        </el-form-item>
        <el-form-item label="开始日期">
          <el-date-picker v-model="suspendDate" type="date" value-format="YYYY-MM-DD" style="width:100%" />
        </el-form-item>
      </el-form>
      <el-alert type="info" :closable="false" show-icon title="停课期间不计课时消耗；复课时课时有效期按停课天数自动顺延" />
      <template #footer>
        <el-button @click="suspendVisible = false">取消</el-button>
        <el-button type="warning" @click="handleSuspend" :loading="suspending">确认停课</el-button>
      </template>
    </el-dialog>

    <!-- 异动记录弹窗（V18） -->
    <el-dialog :title="`学籍异动记录 - ${currentStudent?.name || ''}`" v-model="logsVisible" width="640px">
      <el-table :data="statusLogs" v-loading="logsLoading" size="small" border>
        <el-table-column label="类型" width="70">
          <template #default="{ row }">
            <el-tag :type="row.changeType === 1 ? 'warning' : row.changeType === 2 ? 'success' : 'primary'" size="small">
              {{ row.changeType === 1 ? '停课' : row.changeType === 2 ? '复课' : row.changeType === 3 ? '转班' : '未知' }}
            </el-tag>
          </template>
        </el-table-column>
        <el-table-column label="内容" min-width="220">
          <template #default="{ row }">
            <template v-if="row.changeType === 3">由「{{ row.fromClassName || row.fromClassId }}」转至「{{ row.toClassName || row.toClassId }}」</template>
            <template v-else-if="row.changeType === 1">停课开始：{{ row.suspendStartDate || '-' }}</template>
            <template v-else-if="row.changeType === 2">
              复课{{ row.extendedDays ? `，顺延 ${row.extendedDays} 天` : '' }}
            </template>
            <div v-if="row.reason" style="color: var(--el-text-color-secondary); font-size: 12px">原因：{{ row.reason }}</div>
          </template>
        </el-table-column>
        <el-table-column prop="operatorName" label="操作人" width="90" />
        <el-table-column label="时间" width="160">
          <template #default="{ row }">{{ String(row.createdAt || '').replace('T', ' ').slice(0, 16) }}</template>
        </el-table-column>
      </el-table>
      <template #footer>
        <el-button @click="logsVisible = false">关闭</el-button>
      </template>
    </el-dialog>

    <!-- Excel 批量导入 -->
    <ImportDialog
      v-model="importVisible"
      title="学员导入"
      template-url="/edu/students/import-template"
      import-url="/edu/students/import"
      success-text="学员导入完成"
      @success="loadData"
    />
  </div>
</template>

<script setup lang="ts">
import { ref, reactive, computed, onMounted, nextTick } from 'vue'
import { useRouter } from 'vue-router'
import { ElMessage, ElMessageBox } from 'element-plus'
import { showError } from '@/utils/error'
import { todayLocalDate } from '@/utils/date'
import { formatLessons } from '@/utils/lesson'
import { studentApi, classApi, teacherApi } from '@/api/edu'
import ExportButton from '@/components/ExportButton.vue'
import EmptyState from '@/components/EmptyState.vue'
import ImportDialog from './components/ImportDialog.vue'
import StudentRowActions from './components/StudentRowActions.vue'
import type { ClassGroup, ParentBinding, Student, TeacherInfo, UserInfo } from '@/types'

const loading = ref(false)
const router = useRouter()

/** 行内「详情」：跳转学员 360° 页（沿用 menu:student 权限） */
function openDetail(row: Student) {
  router.push(`/edu/students/${row.id}`)
}

/** 「更多」下拉统一分发，保持原有弹窗/确认逻辑不变 */
function handleMore(command: string, row: Student) {
  if (command === 'bind') openBindDialog(row)
  else if (command === 'transfer') openTransferDialog(row)
  else if (command === 'suspend') openSuspendDialog(row)
  else if (command === 'resume') void handleResume(row)
  else if (command === 'logs') openLogsDialog(row)
  else if (command === 'withdraw') void handleWithdraw(row)
  else if (command === 'delete') void handleDelete(row)
}
const saving = ref(false)
const binding = ref(false)
const transferring = ref(false)
const keyword = ref(''), sortField = ref(''), sortOrder = ref('')
const tableData = ref<Student[]>([])
const pageNum = ref(1)
const pageSize = ref(10)
const total = ref(0)
// 状态/班级/教师筛选（后端 /edu/students 已支持 status/classId/teacherId）
const statusFilter = ref<number | undefined>(undefined)
const classFilter = ref<number | undefined>(undefined)
const teacherFilter = ref<number | undefined>(undefined)
const classOptions = ref<ClassGroup[]>([])
const teacherOptions = ref<TeacherInfo[]>([])
const dialogVisible = ref(false)
const bindVisible = ref(false)
const transferVisible = ref(false)
const isEdit = ref(false)
const currentStudent = ref<Student | null>(null)
const form = reactive<Partial<Student>>({ name: '', gender: 1, birthday: '', school: '', contactPhone: '' })
const formRef = ref()
const rules = {
  name: [{ required: true, message: '请输入学员姓名', trigger: 'blur' }],
  // 空值放行，填了就必须是合法手机号
  contactPhone: [{ pattern: /^$|^1[3-9]\d{9}$/, message: '请输入正确的手机号', trigger: 'blur' }],
}
const bindForm = reactive({ parentUserId: null as number | null, relation: '父亲' })
const transferTargetClassId = ref<number | null>(null)
const transferClassList = ref<ClassGroup[]>([])
const userOptions = ref<UserInfo[]>([])
const boundParents = ref<ParentBinding[]>([])
const parentsLoading = ref(false)

async function loadUserOptions() {
  if (userOptions.value.length > 0) return
  try {
    const res = await studentApi.parentOptions()
    userOptions.value = res.data || []
  } catch (e) { showError(e, '加载家长列表失败') }
}

async function loadData() {
  loading.value = true
  try {
    const res = await studentApi.list({
      pageNum: pageNum.value,
      pageSize: pageSize.value,
      keyword: keyword.value || undefined,
      status: statusFilter.value,
      classId: classFilter.value,
      teacherId: teacherFilter.value,
      sortField: sortField.value || undefined,
      sortOrder: sortOrder.value || undefined,
    })
    tableData.value = res.data.records
    total.value = res.data.total
  } catch (e) { showError(e, '加载学员列表失败') }
  finally { loading.value = false }
}

/** 班级/教师筛选下拉：用现有分页接口拉取，单路失败不影响另一路 */
async function loadFilterOptions() {
  const [cRes, tRes] = await Promise.allSettled([
    classApi.list({ pageNum: 1, pageSize: 200 }),
    teacherApi.list(),
  ])
  if (cRes.status === 'fulfilled') classOptions.value = cRes.value.data?.records || []
  if (tRes.status === 'fulfilled') teacherOptions.value = tRes.value.data || []
  if (cRes.status === 'rejected' || tRes.status === 'rejected') {
    ElMessage.warning('部分筛选下拉数据加载失败')
  }
}

/** 导出参数：与当前筛选保持一致 */
const exportParams = computed(() => ({
  keyword: keyword.value || '',
  status: statusFilter.value ?? '',
  classId: classFilter.value ?? '',
  teacherId: teacherFilter.value ?? '',
}))

const CONTRACT_STATUS: Record<string, { text: string; type: 'success' | 'warning' | 'danger' | 'info' }> = {
  SIGNED: { text: '已签署', type: 'success' },
  PENDING: { text: '待签署', type: 'warning' },
  TERMINATED: { text: '已终止', type: 'danger' },
  NONE: { text: '无合同', type: 'info' },
}
function contractMeta(status?: string | null) {
  return CONTRACT_STATUS[status || 'NONE'] || CONTRACT_STATUS.NONE
}

/** 课时数格式化：整数不带小数，历史 0.5 课时仍保留一位 */

function handleSearch() { pageNum.value = 1; loadData() }
function resetSearch() {
  keyword.value = ''
  statusFilter.value = undefined
  classFilter.value = undefined
  teacherFilter.value = undefined
  sortField.value = ''
  sortOrder.value = ''
  pageNum.value = 1
  loadData()
}
function handleSortChange({ prop, order }: { prop: string; order: string | null }) {
  sortField.value = order ? prop : ''
  sortOrder.value = order === 'ascending' ? 'asc' : order === 'descending' ? 'desc' : ''
  pageNum.value = 1; loadData()
}

function openDialog(row: Student | null) {
  isEdit.value = !!row
  // 先清空上一次编辑/新增残留的所有字段（尤其 suspendedAt 等停课态字段），避免带到新学员
  for (const key of Object.keys(form)) delete (form as any)[key]
  if (row) {
    Object.assign(form, row)
  } else {
    Object.assign(form, { name: '', gender: 1, birthday: '', school: '', contactPhone: '', suspendedAt: null })
  }
  dialogVisible.value = true
  nextTick(() => formRef.value?.clearValidate?.())
}

async function handleSave() {
  const valid = await formRef.value?.validate().catch(() => false)
  if (!valid) { ElMessage.warning('请填写学员姓名并检查手机号格式'); return }
  saving.value = true
  try {
    const payload: Partial<Student> = { ...form }
    // 生日空字符串会导致后端 LocalDate 反序列化失败
    if (!payload.birthday) payload.birthday = null
    if (isEdit.value) {
      // 编辑态必然有 id
      await studentApi.update(form.id!, payload)
      ElMessage.success('学员已更新')
    } else {
      await studentApi.create(payload)
      ElMessage.success('学员已创建')
    }
    dialogVisible.value = false
    loadData()
  } catch (e) { showError(e, '保存失败') } finally { saving.value = false }
}

async function handleDelete(row: Student) {
  try {
    await ElMessageBox.confirm('确定删除该学员？', '提示', { type: 'warning' })
  } catch { return /* canceled */ }
  try {
    await studentApi.delete(row.id!)
    ElMessage.success('已删除')
    // 删掉末页最后一条时回退一页，否则会停在空白的末页
    if (tableData.value.length === 1 && pageNum.value > 1) pageNum.value -= 1
    loadData()
  } catch (e) { showError(e, '删除失败') }
}

function openBindDialog(row: Student) {
  currentStudent.value = row
  bindForm.parentUserId = null
  bindForm.relation = '父亲'
  boundParents.value = []
  bindVisible.value = true
  loadBoundParents()
}

async function loadBoundParents() {
  if (!currentStudent.value) return
  parentsLoading.value = true
  try {
    const res = await studentApi.listParents(currentStudent.value.id!)
    boundParents.value = res.data || []
  } catch (e) { showError(e, '加载已绑定家长失败') }
  finally { parentsLoading.value = false }
}

async function handleBind() {
  if (!bindForm.parentUserId) { ElMessage.warning('请选择家长'); return }
  binding.value = true
  try {
    await studentApi.bindParent({
      parentUserId: bindForm.parentUserId,
      studentId: currentStudent.value!.id!,
      relation: bindForm.relation
    })
    ElMessage.success('家长绑定成功')
    bindForm.parentUserId = null
    bindForm.relation = '父亲'
    await loadBoundParents()
    loadData()
  } catch (e) { showError(e, '绑定失败') } finally { binding.value = false }
}

async function handleUnbind(p: ParentBinding) {
  try {
    await ElMessageBox.confirm(`确定解除与家长"${p.realName}"的绑定？`, '解绑确认', { type: 'warning' })
  } catch { return /* 用户取消 */ }
  try {
    await studentApi.unbindParent(currentStudent.value!.id!, p.parentUserId!)
    ElMessage.success('已解绑')
    await loadBoundParents()
    loadData()
  } catch (e) {
    if (e === 'cancel' || e === 'close') return
    showError(e, '解绑失败')
  }
}

async function openTransferDialog(row: Student) {
  currentStudent.value = row
  transferReason.value = ''
  transferTargetClassId.value = null
  transferClassList.value = []
  transferVisible.value = true
  try {
    const res = await classApi.list({ pageSize: 100 })
    transferClassList.value = res.data.records
  } catch (e) { showError(e, '加载班级列表失败') }
}

async function handleTransfer() {
  if (!transferTargetClassId.value) { ElMessage.warning('请选择目标班级'); return }
  transferring.value = true
  try {
    // V18：走 transfer-class 端点（fromClassId 省略时后端自动选定唯一在班），写学籍异动并通知家长
    await studentApi.transferClass(currentStudent.value!.id!, {
      toClassId: transferTargetClassId.value,
      reason: transferReason.value || undefined,
    })
    ElMessage.success('转班成功，已记录异动并通知家长')
    transferVisible.value = false
    loadData()
  } catch (e) { showError(e, '转班失败') }
  finally { transferring.value = false }
}

// ---- 停课/复课/异动（V18）----
const suspendVisible = ref(false), suspending = ref(false)
const suspendReason = ref(''), suspendDate = ref('')
const logsVisible = ref(false), logsLoading = ref(false)
const importVisible = ref(false)
const statusLogs = ref<Record<string, unknown>[]>([])
const transferReason = ref('')

function openSuspendDialog(row: Student) {
  currentStudent.value = row
  suspendReason.value = ''
  suspendDate.value = todayLocalDate()
  suspendVisible.value = true
}

async function handleSuspend() {
  if (!suspendReason.value.trim()) { ElMessage.warning('请填写停课原因'); return }
  suspending.value = true
  try {
    await studentApi.suspend(currentStudent.value!.id!, {
      reason: suspendReason.value.trim(),
      suspendDate: suspendDate.value || undefined,
    })
    ElMessage.success('已停课，已通知家长')
    suspendVisible.value = false
    loadData()
  } catch (e) { showError(e, '停课失败') }
  finally { suspending.value = false }
}

async function handleResume(row: Student) {
  try {
    await ElMessageBox.confirm(`确定为学员「${row.name}」办理复课？课时有效期将按停课天数自动顺延。`, '复课确认', { type: 'success' })
  } catch { return /* canceled */ }
  try {
    await studentApi.resume(row.id!, {})
    ElMessage.success('已复课，课时有效期已顺延并通知家长')
    loadData()
  } catch (e) { showError(e, '复课失败') }
}

async function openLogsDialog(row: Student) {
  currentStudent.value = row
  logsVisible.value = true
  logsLoading.value = true
  try {
    const res = await studentApi.statusLogs(row.id!)
    statusLogs.value = (res.data as Record<string, unknown>[]) || []
  } catch (e) { showError(e, '异动记录加载失败') }
  finally { logsLoading.value = false }
}

async function handleWithdraw(row: Student) {
  try {
    await ElMessageBox.confirm(`确定将学员"${row.name}"退班？退班申请将提交至财务审核。`, '退班确认', { type: 'warning' })
  } catch { return /* canceled */ }
  try {
    await studentApi.withdraw(row.id!)
    ElMessage.success('退班申请已提交，待财务审核')
    loadData()
  } catch (e) { showError(e, '退班操作失败') }
}

onMounted(() => { loadData(); loadFilterOptions() })
</script>

<style scoped>
.row-actions {
  display: flex;
  gap: 4px;
  align-items: center;
  white-space: nowrap;
}

/* INC-52：剩余课时 hover 明细 */
.remaining-total {
  cursor: help;
  border-bottom: 1px dashed var(--el-border-color);
}
.remaining-detail-title {
  font-weight: 600;
  margin-bottom: 6px;
  font-size: 13px;
}
.remaining-detail-row {
  display: flex;
  justify-content: space-between;
  gap: 12px;
  font-size: 12px;
  line-height: 22px;
}
.remaining-detail-row .rd-name {
  color: var(--el-text-color-regular);
  overflow: hidden;
  text-overflow: ellipsis;
  white-space: nowrap;
  max-width: 150px;
}
.remaining-detail-row .rd-amount {
  color: var(--el-text-color-primary);
  white-space: nowrap;
}
.rd-total {
  border-top: 1px solid var(--el-border-color-lighter);
  margin-top: 4px;
  padding-top: 4px;
  font-weight: 600;
}
</style>
