<template>
  <div>
    <div class="page-header">
      <h3>班级管理</h3>
      <div style="display:flex;gap:8px">
        <ExportButton url="/export/classes" :params="exportParams" label="导出班级" />
        <el-button type="primary" @click="openDialog(null)">新增班级</el-button>
      </div>
    </div>
    <div style="margin-bottom:12px;display:flex;gap:8px;flex-wrap:wrap;align-items:center">
      <el-input v-model="keyword" placeholder="搜索班级/课程/教师" clearable style="width:240px" @keyup.enter="handleSearch" />
      <el-select v-model="courseFilter" placeholder="全部课程" clearable filterable style="width:160px" @change="handleSearch">
        <el-option v-for="c in courses" :key="c.id" :label="c.name" :value="c.id" />
      </el-select>
      <el-select v-model="teacherFilter" placeholder="全部教师" clearable filterable style="width:150px" @change="handleSearch">
        <el-option v-for="t in teachers" :key="t.id" :label="t.realName || t.username" :value="t.id" />
      </el-select>
      <el-select v-model="statusFilter" placeholder="全部状态" clearable style="width:120px" @change="handleSearch">
        <el-option :value="1" label="启用" />
        <el-option :value="0" label="停用" />
      </el-select>
      <el-button type="primary" @click="handleSearch">搜索</el-button>
      <el-button @click="resetSearch">重置</el-button>
    </div>
    <!-- INC-59：表头排序走后端白名单（className/maxStudentCount/startDate/status） -->
    <el-table :data="tableData" v-loading="loading" border stripe @sort-change="handleSortChange">
      <el-table-column prop="id" label="ID" width="60" />
      <el-table-column prop="className" label="班级名称" sortable="custom" />
      <el-table-column prop="courseName" label="课程" min-width="120" />
      <el-table-column prop="teacherName" label="教师" min-width="100" />
      <el-table-column label="班型" width="90">
        <template #default="{ row }">
          <el-tag size="small" :type="row.classType === 1 ? 'warning' : (row.classType === 3 ? 'info' : 'success')">
            {{ classTypeText(row.classType) }}
          </el-tag>
        </template>
      </el-table-column>
      <el-table-column prop="maxStudentCount" label="最大人数" width="80" sortable="custom" />
      <el-table-column label="当前人数" width="100">
        <template #default="{ row }">
          <span :style="{
            color: (row.currentStudentCount || 0) > (row.maxStudentCount || 0) ? '#f56c6c'
                 : (row.currentStudentCount || 0) >= (row.maxStudentCount || 0) ? '#e6a23c'
                 : '#67c23a',
            fontWeight: 600
          }">
            {{ row.currentStudentCount ?? 0 }} / {{ row.maxStudentCount || '-' }}
          </span>
        </template>
      </el-table-column>
      <el-table-column prop="startDate" label="开课日期" width="110" sortable="custom" />
      <el-table-column prop="status" label="状态" width="80" sortable="custom">
        <template #default="{ row }">
          <el-tag :type="row.status === 1 ? 'success' : 'warning'">{{ row.status === 1 ? '启用' : '停用' }}</el-tag>
        </template>
      </el-table-column>
      <el-table-column label="操作" width="320" fixed="right">
        <template #default="{ row }">
          <div style="display: flex; gap: 4px; white-space: nowrap; align-items: center">
            <el-button size="small" @click="openDialog(row)">编辑</el-button>
            <el-button size="small" @click="openAddStudent(row)">加入学员</el-button>
            <el-button size="small" type="primary" @click="openStudentList(row)">查看学员</el-button>
            <el-button size="small" type="danger" @click="handleDelete(row)">删除</el-button>
          </div>
        </template>
      </el-table-column>
      <template #empty>
        <EmptyState description="暂无符合条件的班级" action-text="重置筛选" @action="resetSearch" />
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

    <!-- 新增/编辑班级弹窗 -->
    <el-dialog :title="isEdit ? '编辑班级' : '新增班级'" v-model="dialogVisible" width="500px">
      <el-form :model="form" label-width="80px">
        <el-form-item label="班级名称"><el-input v-model="form.className" /></el-form-item>
        <el-form-item label="课程">
          <!-- 后端 updateClassGroup 白名单不含 courseId（创建后不可变更），编辑态禁用避免假成功 -->
          <el-select v-model="form.courseId" style="width:100%" :disabled="isEdit">
            <el-option v-for="c in courses" :key="c.id" :label="c.name" :value="c.id" />
          </el-select>
        </el-form-item>
        <el-form-item label="教师">
          <!-- 编辑态禁止直接改教师：必须走“变更任课教师”，否则班级与未来课次会分叉 -->
          <el-select v-model="form.teacherId" style="width:100%" :disabled="isEdit">
            <el-option v-for="t in teachers" :key="t.id" :label="t.realName || t.username" :value="t.id">
              <span>{{ t.realName || t.username }}</span>
              <el-tag v-for="sp in (t.specialties || [])" :key="sp.id"
                      size="small" type="info" style="margin-left:4px;font-size:10px">
                {{ sp.name }}
              </el-tag>
            </el-option>
          </el-select>
          <div v-if="isEdit" style="font-size:12px;color:#909399;line-height:1.5">
            教师变更请用列表“变更教师”，会同步未来课次并校验冲突
          </div>
        </el-form-item>
        <el-form-item label="班型">
          <el-select v-model="form.classType" style="width:100%" @change="onClassTypeChange">
            <el-option :value="1" label="1对1（容量固定 1 人）" />
            <el-option :value="2" label="小班" />
            <el-option :value="3" label="大班" />
          </el-select>
        </el-form-item>
        <el-form-item label="最大人数" v-if="form.classType !== 1">
          <el-input-number v-model="form.maxStudentCount" :min="1" />
        </el-form-item>
        <el-form-item label="最大人数" v-else>
          <span style="color:#909399">1对1班型容量固定为 1 人</span>
        </el-form-item>
        <el-form-item label="开课日期">
          <el-date-picker v-model="form.startDate" type="date" placeholder="选择开课日期" value-format="YYYY-MM-DD" style="width:100%" />
        </el-form-item>
        <el-form-item label="状态">
          <el-select v-model="form.status"><el-option :value="1" label="启用" /><el-option :value="0" label="停用" /></el-select>
        </el-form-item>
      </el-form>
      <template #footer>
        <el-button @click="dialogVisible = false">取消</el-button>
        <el-button type="primary" @click="handleSave" :loading="saving">保存</el-button>
      </template>
    </el-dialog>

    <!-- 加入学员弹窗 -->
    <el-dialog title="加入学员" v-model="addStudentVisible" width="460px" @closed="addForm.studentId = null">
      <el-form :model="addForm" label-width="80px">
        <el-form-item label="班级">{{ currentClass?.className }}</el-form-item>
        <el-form-item label="选择学员">
          <el-select
            v-model="addForm.studentId"
            filterable
            remote
            :remote-method="searchStudents"
            :loading="studentSearchLoading"
            placeholder="输入姓名/电话/家长搜索"
            style="width:100%"
            clearable
          >
            <el-option
              v-for="s in studentOptions"
              :key="s.id"
              :label="`${s.name}（ID:${s.id} · ${s.school || '无学校'}）`"
              :value="s.id"
            >
              <span style="float:left">{{ s.name }}</span>
              <span style="float:right; color:#999; font-size:12px">
                {{ s.contactPhone || s.parentName || `ID:${s.id}` }}
              </span>
            </el-option>
          </el-select>
        </el-form-item>
      </el-form>
      <template #footer>
        <el-button @click="addStudentVisible = false">取消</el-button>
        <el-button type="primary" @click="handleAddStudent" :loading="adding">确认加入</el-button>
      </template>
    </el-dialog>

    <!-- 班级学员管理弹窗 -->
    <el-dialog :title="'班级学员 - ' + (currentClass?.className || '')" v-model="studentListVisible" width="700px">
      <el-table :data="classStudents" border stripe v-loading="studentLoading">
        <el-table-column prop="studentName" label="学员" min-width="100" />
        <el-table-column prop="joinTime" label="加入时间" width="170">
          <template #default="{ row }">{{ formatTime(row.joinTime) }}</template>
        </el-table-column>
        <el-table-column prop="status" label="状态" width="80">
          <template #default>
            <!-- 后端 pageClassStudents 仅返回 status=1 的在班记录，转出/退出不在此列表展示 -->
            <el-tag type="success">在班</el-tag>
          </template>
        </el-table-column>
        <el-table-column label="操作" width="130" fixed="right">
          <template #default="{ row }">
            <div style="display: flex; gap: 4px; white-space: nowrap; align-items: center">
              <el-button v-if="row.status === 1" size="small" type="warning" @click="handleTransferStudent(row)">转班</el-button>
              <el-button v-if="row.status === 1" size="small" type="danger" @click="handleWithdrawStudent(row)">退班</el-button>
            </div>
          </template>
        </el-table-column>
      </el-table>
      <template #footer>
        <el-button @click="studentListVisible = false">关闭</el-button>
      </template>
    </el-dialog>

    <!-- 转班弹窗 -->
    <el-dialog :title="`转班 — 学员：${transferringStudentName || ''}`" v-model="transferVisible" width="420px">
      <el-form label-width="80px">
        <el-form-item label="当前班级">{{ currentClass?.className }}</el-form-item>
        <el-form-item label="目标班级">
          <el-select v-model="targetClassId" placeholder="请选择目标班级" style="width:100%" filterable>
            <el-option v-for="c in allClasses" :key="c.id"
              :label="`${c.className}（${c.courseName || '无课程'} · 教师:${c.teacherName || '未指定'}）`"
              :value="c.id"
              :disabled="c.id === currentClass?.id" />
          </el-select>
        </el-form-item>
      </el-form>
      <template #footer>
        <el-button @click="transferVisible = false">取消</el-button>
        <el-button type="primary" @click="confirmTransfer" :loading="transferring">确认转班</el-button>
      </template>
    </el-dialog>
  </div>
</template>

<script setup lang="ts">
import { ref, reactive, computed, onMounted, onBeforeUnmount } from 'vue'
import { ElMessage, ElMessageBox } from 'element-plus'
import { showError } from '@/utils/error'
import { classApi, studentApi, courseApi, teacherApi } from '@/api/edu'
import ExportButton from '@/components/ExportButton.vue'
import EmptyState from '@/components/EmptyState.vue'
import type { ClassGroup, ClassStudent, Course, Student, TeacherInfo } from '@/types'

const keyword = ref('')
const courseFilter = ref<number | undefined>(undefined)
const teacherFilter = ref<number | undefined>(undefined)
const statusFilter = ref<number | undefined>(undefined)
const loading = ref(false)
const saving = ref(false)
const adding = ref(false)
const studentLoading = ref(false)
const transferring = ref(false)
const tableData = ref<ClassGroup[]>([])
const pageNum = ref(1)
const pageSize = ref(10)
const total = ref(0)
const dialogVisible = ref(false)
const addStudentVisible = ref(false)
const studentListVisible = ref(false)
const transferVisible = ref(false)
const isEdit = ref(false)
const currentClass = ref<ClassGroup | null>(null)
const classStudents = ref<ClassStudent[]>([])
const allClasses = ref<ClassGroup[]>([])
const courses = ref<Course[]>([])
const teachers = ref<TeacherInfo[]>([])
const targetClassId = ref<number | null>(null)
const transferringStudentId = ref<number | null>(null)
const transferringStudentName = ref<string>('')
const form = reactive<Partial<ClassGroup>>({ className: '', courseId: null, teacherId: null, classType: 2, maxStudentCount: 15, startDate: '', status: 1 })
const addForm = reactive({ studentId: null as number | null })
const studentOptions = ref<Student[]>([])
const studentSearchLoading = ref(false)
let studentSearchTimer: number | null = null

async function loadData() {
  loading.value = true
  try {
    const res = await classApi.list({
      pageNum: pageNum.value,
      pageSize: pageSize.value,
      keyword: keyword.value || undefined,
      courseId: courseFilter.value,
      teacherId: teacherFilter.value,
      status: statusFilter.value,
      sortField: sortField.value || undefined,
      sortOrder: sortOrder.value || undefined,
    })
    tableData.value = res.data.records
    total.value = res.data.total
  } catch (e) { showError(e, '加载班级列表失败') }
  finally { loading.value = false }
}

// INC-59：表头排序（后端白名单，未知字段回落 id 倒序）
const sortField = ref('')
const sortOrder = ref('')
function handleSortChange({ prop, order }: { prop: string; order: 'ascending' | 'descending' | null }) {
  sortField.value = order ? prop : ''
  sortOrder.value = order === 'ascending' ? 'asc' : order === 'descending' ? 'desc' : ''
  pageNum.value = 1
  loadData()
}

/** 导出参数：与当前筛选保持一致 */
const exportParams = computed(() => ({
  keyword: keyword.value || '',
  courseId: courseFilter.value ?? '',
  teacherId: teacherFilter.value ?? '',
  status: statusFilter.value ?? '',
}))

function handleSearch() { pageNum.value = 1; loadData() }
function resetSearch() {
  keyword.value = ''
  courseFilter.value = undefined
  teacherFilter.value = undefined
  statusFilter.value = undefined
  sortField.value = ''
  sortOrder.value = ''
  pageNum.value = 1
  loadData()
}

function formatTime(t: string | undefined | null) {
  if (!t) return '-'
  return String(t).replace('T', ' ').substring(0, 16)
}

function classTypeText(classType?: number) {
  return { 1: '1对1', 2: '小班', 3: '大班' }[classType || 2] || '小班'
}

function onClassTypeChange(value: number) {
  if (value === 1) form.maxStudentCount = 1
  else if (!form.maxStudentCount || form.maxStudentCount <= 1) form.maxStudentCount = 15
}

async function loadOptions() {
  if (courses.value.length > 0 && teachers.value.length > 0) return
  try {
    const [cRes, tRes] = await Promise.all([
      courseApi.list({ pageNum: 1, pageSize: 100 }),
      teacherApi.list()
    ])
    courses.value = cRes.data?.records || []
    teachers.value = tRes.data || []
  } catch (e) { showError(e, '加载课程或教师数据失败') }
}

async function openDialog(row: ClassGroup | null) {
  isEdit.value = !!row
  await loadOptions()
  Object.keys(form).forEach(k => delete (form as any)[k])
  if (row) {
    Object.assign(form, {
      id: row.id,
      className: row.className || '',
      courseId: row.courseId ?? null,
      teacherId: row.teacherId ?? null,
      classType: row.classType ?? 2,
      maxStudentCount: row.maxStudentCount ?? 15,
      startDate: row.startDate || '',
      status: row.status ?? 1,
    })
  } else {
    Object.assign(form, { className: '', courseId: null, teacherId: null, classType: 2, maxStudentCount: 15, startDate: '', status: 1 })
  }
  dialogVisible.value = true
}

async function handleSave() {
  if (!form.className || !form.className.trim()) {
    ElMessage.warning('请填写班级名称')
    return
  }
  if (!form.courseId) {
    ElMessage.warning('请选择课程')
    return
  }
  saving.value = true
  try {
    const payload = { ...form, className: form.className.trim() }
    if (!payload.startDate) payload.startDate = null
    // INC-81：停用班级会同时取消该班未上课程，属于不可逆的连带动作，必须让教务显式确认
    if (isEdit.value && payload.status === 0) {
      try {
        await ElMessageBox.confirm(
          '停用后该班级「今天及以后」的未上课程会被一并取消（教师与家长都会收到通知），历史已上课程不受影响。是否继续？',
          '停用班级',
          { type: 'warning', confirmButtonText: '停用并取消未上课次', cancelButtonText: '返回' }
        )
      } catch { saving.value = false; return /* canceled */ }
      payload.cancelFutureLessons = true
    }
    if (isEdit.value) {
      // 编辑态必然有 id
      await classApi.update(form.id!, payload)
      ElMessage.success('班级已更新')
    } else {
      await classApi.create(payload)
      ElMessage.success('班级已创建')
    }
    dialogVisible.value = false
    loadData()
  } catch (e) { showError(e, '保存失败') } finally { saving.value = false }
}

async function handleDelete(row: ClassGroup) {
  try {
    await ElMessageBox.confirm('确定删除该班级？', '提示', { type: 'warning' })
  } catch { return /* canceled */ }
  try {
    await classApi.delete(row.id!)
    ElMessage.success('已删除')
    // 删掉末页最后一条时回退一页，否则会停在空白的末页
    if (tableData.value.length === 1 && pageNum.value > 1) pageNum.value -= 1
    loadData()
  } catch (e) { showError(e, '删除失败') }
}

async function openAddStudent(row: ClassGroup) {
  currentClass.value = row
  addForm.studentId = null
  studentOptions.value = []
  addStudentVisible.value = true
  // 默认加载前 50 名在读学员作为初始下拉选项
  await searchStudents('')
}

function searchStudents(keyword: string) {
  // 远程搜索防抖
  if (studentSearchTimer) window.clearTimeout(studentSearchTimer)
  studentSearchTimer = window.setTimeout(async () => {
    studentSearchLoading.value = true
    try {
      const res = await studentApi.list({ pageNum: 1, pageSize: 50, keyword: keyword || undefined })
      // 仅展示在读学员
      studentOptions.value = (res.data?.records || []).filter((s: Student) => s.status === 1)
    } catch (e) {
      showError(e, '搜索学员失败')
      studentOptions.value = []
    } finally {
      studentSearchLoading.value = false
    }
  }, 300)
}

async function handleAddStudent() {
  if (!addForm.studentId) { ElMessage.warning('请先选择学员'); return }
  adding.value = true
  try {
    await classApi.addStudent(currentClass.value!.id!, {
      studentId: addForm.studentId,
      status: 1
    })
    ElMessage.success('学员已加入班级')
    addStudentVisible.value = false
    loadData()
  } catch (e) { showError(e, '加入学员失败') } finally { adding.value = false }
}

async function openStudentList(row: ClassGroup) {
  currentClass.value = row
  studentListVisible.value = true
  studentLoading.value = true
  try {
    const res = await classApi.students(row.id!, { pageSize: 100 })
    classStudents.value = res.data.records
  } catch (e) { showError(e, '加载学员列表失败') } finally { studentLoading.value = false }
}

async function handleWithdrawStudent(row: ClassStudent) {
  try {
    await ElMessageBox.confirm(`确定将学员"${row.studentName || row.studentId}"退班？`, '退班确认', { type: 'warning' })
  } catch { return /* canceled */ }
  try {
    await classApi.removeStudent(currentClass.value!.id!, row.studentId!)
    ElMessage.success('已将该学员从班级移除')
    openStudentList(currentClass.value!)
    loadData()
  } catch (e) { showError(e, '退班操作失败') }
}

async function handleTransferStudent(row: ClassStudent) {
  transferringStudentId.value = row.studentId ?? null
  transferringStudentName.value = row.studentName || `学员${row.studentId}`
  targetClassId.value = null
  allClasses.value = []
  transferVisible.value = true
  // 加载可选班级列表
  try {
    const res = await classApi.list({ pageSize: 100 })
    allClasses.value = res.data.records
  } catch (e) { showError(e, '加载班级列表失败') }
}

async function confirmTransfer() {
  if (!targetClassId.value || !transferringStudentId.value) {
    ElMessage.warning('请选择目标班级')
    return
  }
  transferring.value = true
  try {
    // 从当前班级学员列表发起转班，明确指定源班级，避免多班级学员转班歧义
    await studentApi.transfer(transferringStudentId.value, targetClassId.value, currentClass.value?.id)
    ElMessage.success('转班成功')
    transferVisible.value = false
    openStudentList(currentClass.value!)
    loadData()
  } catch (e) { showError(e, '转班失败') } finally { transferring.value = false }
}

onMounted(() => { loadData(); loadOptions() })
onBeforeUnmount(() => {
  if (studentSearchTimer) {
    window.clearTimeout(studentSearchTimer)
    studentSearchTimer = null
  }
})
</script>
