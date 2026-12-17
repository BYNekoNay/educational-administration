<template>
  <div>
    <div class="page-header">
      <h3>排课模板</h3>
      <el-button type="primary" @click="openDialog(null)">新增模板</el-button>
    </div>

    <div style="margin-bottom:12px;display:flex;gap:8px">
      <el-input v-model="keyword" placeholder="搜索模板名称" clearable style="width:240px" @keyup.enter="handleSearch" />
      <el-select v-model="statusFilter" placeholder="状态" clearable style="width:120px" @change="handleSearch">
        <el-option :value="1" label="启用" />
        <el-option :value="0" label="停用" />
      </el-select>
      <el-button type="primary" @click="handleSearch">搜索</el-button>
      <el-button @click="resetSearch">重置</el-button>
    </div>

    <el-table :data="tableData" v-loading="loading" border stripe>
      <el-table-column prop="id" label="ID" width="60" />
      <el-table-column prop="templateName" label="模板名称" min-width="140" />
      <el-table-column prop="className" label="班级" min-width="120" />
      <el-table-column prop="courseName" label="课程" min-width="120" />
      <el-table-column prop="itemCount" label="每周节次" width="90" />
      <el-table-column label="状态" width="80">
        <template #default="{ row }">
          <el-tag :type="row.status === 1 ? 'success' : 'info'">{{ row.status === 1 ? '启用' : '停用' }}</el-tag>
        </template>
      </el-table-column>
      <el-table-column prop="createTime" label="创建时间" width="165" />
      <el-table-column label="操作" width="330" fixed="right">
        <template #default="{ row }">
          <el-button size="small" @click="openDialog(row)">编辑</el-button>
          <el-button size="small" type="primary" :disabled="row.status !== 1" @click="openGenerate(row)">生成课次</el-button>
          <el-button size="small" :type="row.status === 1 ? 'warning' : 'success'" @click="toggleStatus(row)">
            {{ row.status === 1 ? '停用' : '启用' }}
          </el-button>
          <el-button size="small" type="danger" @click="handleDelete(row)">删除</el-button>
        </template>
      </el-table-column>
    </el-table>
    <el-pagination
      style="margin-top:16px;justify-content:flex-end"
      v-model:current-page="pageNum"
      v-model:page-size="pageSize"
      :total="total"
      layout="sizes, total, prev, pager, next"
      :page-sizes="[10, 20, 50]"
      @change="loadData"
    />

    <el-dialog :title="isEdit ? '编辑排课模板' : '新增排课模板'" v-model="dialogVisible" width="900px">
      <el-form :model="form" label-width="90px">
        <el-form-item label="模板名称">
          <el-input v-model="form.templateName" maxlength="100" />
        </el-form-item>
        <el-form-item label="班级">
          <el-select v-model="form.classId" filterable placeholder="选择班级" style="width:100%">
            <el-option v-for="c in classes" :key="c.id"
              :label="`${c.className}（${c.courseName || '无课程'}）`" :value="c.id" />
          </el-select>
        </el-form-item>
        <el-form-item label="备注">
          <el-input v-model="form.remark" maxlength="255" />
        </el-form-item>
        <el-form-item label="每周节次">
          <div style="width:100%">
            <el-table :data="form.items" border size="small">
              <el-table-column label="星期" width="100">
                <template #default="{ row }">
                  <el-select v-model="row.weekday" size="small">
                    <el-option v-for="d in weekdays" :key="d.value" :label="d.label" :value="d.value" />
                  </el-select>
                </template>
              </el-table-column>
              <el-table-column label="开始" width="120">
                <template #default="{ row }">
                  <el-time-picker v-model="row.startTime" value-format="HH:mm:ss" format="HH:mm" size="small" style="width:100%" />
                </template>
              </el-table-column>
              <el-table-column label="结束" width="120">
                <template #default="{ row }">
                  <el-time-picker v-model="row.endTime" value-format="HH:mm:ss" format="HH:mm" size="small" style="width:100%" />
                </template>
              </el-table-column>
              <el-table-column label="教师" width="140">
                <template #default="{ row }">
                  <el-select v-model="row.teacherId" filterable size="small" style="width:100%">
                    <el-option v-for="t in teachers" :key="t.id" :label="t.realName || t.username" :value="t.id" />
                  </el-select>
                </template>
              </el-table-column>
              <el-table-column label="教室" width="140">
                <template #default="{ row }">
                  <el-select v-model="row.classroomId" clearable size="small" style="width:100%">
                    <el-option v-for="r in classrooms" :key="r.id" :label="r.name" :value="r.id" />
                  </el-select>
                </template>
              </el-table-column>
              <el-table-column label="节次时段" width="140">
                <template #default="{ row }">
                  <el-select v-model="row.periodId" clearable size="small" style="width:100%">
                    <el-option v-for="p in periods" :key="p.id" :label="p.name" :value="p.id" />
                  </el-select>
                </template>
              </el-table-column>
              <el-table-column label="连堂" width="80">
                <template #default="{ row }">
                  <el-input-number v-model="row.periodCount" :min="1" :max="8" size="small" controls-position="right" style="width:100%" />
                </template>
              </el-table-column>
              <el-table-column label="操作" width="70">
                <template #default="{ $index }">
                  <el-button size="small" link type="danger" @click="removeItem($index)">删除</el-button>
                </template>
              </el-table-column>
            </el-table>
            <el-button style="margin-top:8px" size="small" @click="addItem">+ 添加节次</el-button>
          </div>
        </el-form-item>
      </el-form>
      <template #footer>
        <el-button @click="dialogVisible = false">取消</el-button>
        <el-button type="primary" :loading="saving" @click="handleSave">保存</el-button>
      </template>
    </el-dialog>

    <el-dialog title="按模板批量生成课次" v-model="generateVisible" width="520px">
      <el-form label-width="90px">
        <el-form-item label="模板">{{ generatingRow?.templateName }}</el-form-item>
        <el-form-item label="日期范围">
          <el-date-picker v-model="range" type="daterange" value-format="YYYY-MM-DD"
            start-placeholder="开始日期" end-placeholder="结束日期" style="width:100%" />
        </el-form-item>
        <el-form-item>
          <el-button size="small" @click="quickRange(7)">未来一周</el-button>
          <el-button size="small" @click="quickRange(30)">未来一个月</el-button>
        </el-form-item>
      </el-form>
      <template #footer>
        <el-button @click="generateVisible = false">取消</el-button>
        <el-button type="primary" :loading="generating" @click="handleGenerate">开始生成</el-button>
      </template>
    </el-dialog>

    <el-dialog title="生成结果" v-model="resultVisible" width="680px">
      <div style="margin-bottom:12px">
        成功生成 <b style="color:#67c23a">{{ result.created }}</b> 节课次，
        跳过 <b style="color:#e6a23c">{{ result.skipped }}</b> 节
      </div>
      <el-table v-if="result.conflicts.length" :data="result.conflicts" border size="small" max-height="360">
        <el-table-column prop="date" label="日期" width="120" />
        <el-table-column prop="time" label="时间" width="130" />
        <el-table-column prop="reason" label="冲突原因" min-width="320" />
      </el-table>
      <template #footer>
        <el-button type="primary" @click="resultVisible = false">知道了</el-button>
      </template>
    </el-dialog>
  </div>
</template>

<script setup lang="ts">
import { reactive, ref, onMounted } from 'vue'
import { ElMessage, ElMessageBox } from 'element-plus'
import { showError } from '@/utils/error'
import { classApi, teacherApi, classroomApi, periodApi, scheduleTemplateApi } from '@/api/edu'
import type { ScheduleTemplate, ScheduleTemplateItem } from '@/api/edu'
import type { ClassGroup, TeacherInfo, Classroom, Period } from '@/types'

const keyword = ref('')
const statusFilter = ref<number | undefined>()
const loading = ref(false)
const saving = ref(false)
const generating = ref(false)
const tableData = ref<ScheduleTemplate[]>([])
const pageNum = ref(1)
const pageSize = ref(10)
const total = ref(0)
const dialogVisible = ref(false)
const isEdit = ref(false)
const classes = ref<ClassGroup[]>([])
const teachers = ref<TeacherInfo[]>([])
const classrooms = ref<Classroom[]>([])
const periods = ref<Period[]>([])

const weekdays = [
  { value: 1, label: '周一' }, { value: 2, label: '周二' }, { value: 3, label: '周三' },
  { value: 4, label: '周四' }, { value: 5, label: '周五' }, { value: 6, label: '周六' },
  { value: 7, label: '周日' }
]

function emptyItem(): ScheduleTemplateItem {
  return { weekday: 1, periodId: null, periodCount: 1, startTime: '09:00:00', endTime: '10:00:00', teacherId: null, classroomId: null }
}

const form = reactive<ScheduleTemplate>({
  templateName: '',
  classId: null,
  remark: '',
  items: [emptyItem()]
})

async function loadData() {
  loading.value = true
  try {
    const res = await scheduleTemplateApi.list({
      pageNum: pageNum.value,
      pageSize: pageSize.value,
      keyword: keyword.value || undefined,
      status: statusFilter.value
    })
    tableData.value = res.data.records
    total.value = res.data.total
  } catch (e) { showError(e, '加载排课模板失败') }
  finally { loading.value = false }
}

function handleSearch() { pageNum.value = 1; loadData() }
function resetSearch() { keyword.value = ''; statusFilter.value = undefined; pageNum.value = 1; loadData() }

async function loadOptions() {
  try {
    const [cRes, tRes, rRes, pRes] = await Promise.all([
      classApi.list({ pageNum: 1, pageSize: 200 }),
      teacherApi.list(),
      classroomApi.list({ pageNum: 1, pageSize: 200 }),
      periodApi.list()
    ])
    classes.value = cRes.data?.records || []
    teachers.value = tRes.data || []
    classrooms.value = rRes.data?.records || []
    periods.value = pRes.data || []
  } catch (e) { showError(e, '加载基础数据失败') }
}

async function openDialog(row: ScheduleTemplate | null) {
  await loadOptions()
  isEdit.value = !!row
  if (row) {
    try {
      const res = await scheduleTemplateApi.getById(row.id!)
      const detail = res.data
      Object.assign(form, {
        id: detail.id,
        templateName: detail.templateName,
        classId: detail.classId,
        remark: detail.remark || '',
        items: (detail.items || []).map(i => ({ ...i }))
      })
      if (!form.items || !form.items.length) form.items = [emptyItem()]
    } catch (e) { showError(e, '加载模板详情失败'); return }
  } else {
    Object.assign(form, { id: undefined, templateName: '', classId: null, remark: '', items: [emptyItem()] })
  }
  dialogVisible.value = true
}

function addItem() { form.items!.push(emptyItem()) }
function removeItem(index: number) {
  if (form.items!.length <= 1) { ElMessage.warning('至少保留一个固定节次'); return }
  form.items!.splice(index, 1)
}

async function handleSave() {
  if (!form.templateName?.trim()) { ElMessage.warning('请填写模板名称'); return }
  if (!form.classId) { ElMessage.warning('请选择班级'); return }
  const items = form.items || []
  if (!items.length) { ElMessage.warning('请配置固定节次'); return }
  for (const item of items) {
    if (!item.teacherId) { ElMessage.warning('每个节次都必须选择教师'); return }
    if (!item.classroomId) { ElMessage.warning('每个节次都必须选择教室'); return }
    if (!item.startTime || !item.endTime || item.endTime <= item.startTime) {
      ElMessage.warning('结束时间必须晚于开始时间'); return
    }
  }
  saving.value = true
  try {
    const payload = { ...form, items: items.map(i => ({ ...i })) }
    if (isEdit.value) {
      await scheduleTemplateApi.update(form.id!, payload)
      ElMessage.success('模板已更新')
    } else {
      await scheduleTemplateApi.create(payload)
      ElMessage.success('模板已创建')
    }
    dialogVisible.value = false
    loadData()
  } catch (e) { showError(e, '保存失败') }
  finally { saving.value = false }
}

async function toggleStatus(row: ScheduleTemplate) {
  const next = row.status === 1 ? 0 : 1
  try {
    await scheduleTemplateApi.setStatus(row.id!, next)
    ElMessage.success(next === 1 ? '已启用' : '已停用')
    loadData()
  } catch (e) { showError(e, '更新状态失败') }
}

async function handleDelete(row: ScheduleTemplate) {
  try {
    await ElMessageBox.confirm(`确定删除模板「${row.templateName}」？`, '提示', { type: 'warning' })
  } catch { return }
  try {
    await scheduleTemplateApi.delete(row.id!)
    ElMessage.success('已删除')
    if (tableData.value.length === 1 && pageNum.value > 1) pageNum.value--
    loadData()
  } catch (e) { showError(e, '删除失败') }
}

// ---- 批量生成 ----
const generateVisible = ref(false)
const resultVisible = ref(false)
const generatingRow = ref<ScheduleTemplate | null>(null)
const range = ref<[string, string] | null>(null)
const result = reactive<{ created: number; skipped: number; conflicts: Array<{ date: string; time: string; reason: string }> }>({
  created: 0, skipped: 0, conflicts: []
})

function openGenerate(row: ScheduleTemplate) {
  generatingRow.value = row
  const today = new Date()
  const end = new Date()
  end.setDate(end.getDate() + 7)
  range.value = [fmt(today), fmt(end)]
  generateVisible.value = true
}

function fmt(d: Date) {
  const y = d.getFullYear()
  const m = String(d.getMonth() + 1).padStart(2, '0')
  const day = String(d.getDate()).padStart(2, '0')
  return `${y}-${m}-${day}`
}

function quickRange(days: number) {
  const today = new Date()
  const end = new Date()
  end.setDate(end.getDate() + days)
  range.value = [fmt(today), fmt(end)]
}

async function handleGenerate() {
  if (!range.value || range.value.length !== 2) { ElMessage.warning('请选择日期范围'); return }
  generating.value = true
  try {
    const res = await scheduleTemplateApi.generate(generatingRow.value!.id!, {
      startDate: range.value[0],
      endDate: range.value[1]
    })
    result.created = res.data.created
    result.skipped = res.data.skipped
    result.conflicts = res.data.conflicts || []
    generateVisible.value = false
    resultVisible.value = true
  } catch (e) { showError(e, '批量生成失败') }
  finally { generating.value = false }
}

onMounted(loadData)
</script>
