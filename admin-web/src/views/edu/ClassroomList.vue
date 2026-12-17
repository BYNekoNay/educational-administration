<template>
  <div>
    <div class="page-header">
      <h3>教室管理</h3>
    </div>

    <el-tabs v-model="activeTab">
      <el-tab-pane label="教室管理" name="rooms">
        <div style="margin-bottom:12px;display:flex;gap:8px;align-items:center">
          <el-input v-model="keyword" placeholder="搜索教室名称/校区" clearable style="width:240px" @keyup.enter="handleSearch" />
          <el-button type="primary" @click="handleSearch">搜索</el-button>
          <el-button @click="resetSearch">重置</el-button>
          <el-button type="primary" style="margin-left:auto" @click="openDialog(null)">新增教室</el-button>
        </div>
        <el-table :data="tableData" v-loading="loading" border stripe @sort-change="handleSortChange">
          <el-table-column prop="id" label="ID" width="60" sortable="custom" />
          <el-table-column prop="name" label="教室名称" sortable="custom" />
          <el-table-column prop="capacity" label="容量" width="80" />
          <el-table-column prop="campus" label="校区" />
          <el-table-column prop="status" label="状态" width="80">
            <template #default="{row}"><el-tag :type="row.status===1?'success':'warning'">{{row.status===1?'启用':'停用'}}</el-tag></template>
          </el-table-column>
          <el-table-column label="操作" width="130">
            <template #default="{row}">
              <div style="display: flex; gap: 4px; white-space: nowrap; align-items: center">
                <el-button size="small" @click="openDialog(row)">编辑</el-button>
                <el-button size="small" type="danger" @click="handleDelete(row)">删除</el-button>
              </div>
            </template>
          </el-table-column>
        </el-table>
        <el-pagination style="margin-top:16px;justify-content:flex-end" v-model:current-page="pageNum" v-model:page-size="pageSize" :total="total" layout="sizes, total, prev, pager, next" :page-sizes="[10, 20, 50, 100]" @change="loadData" />
      </el-tab-pane>

      <el-tab-pane label="教室预约" name="bookings">
        <div style="margin-bottom:12px;display:flex;gap:8px;align-items:center;flex-wrap:wrap">
          <el-select v-model="bookingClassroomFilter" placeholder="全部教室" clearable filterable style="width:180px" @change="handleBookingFilterChange">
            <el-option v-for="r in roomOptions" :key="r.id" :label="r.name" :value="r.id" />
          </el-select>
          <el-input v-model="bookingKeyword" placeholder="搜索预约用途" clearable style="width:200px" @keyup.enter="handleBookingFilterChange" />
          <el-button type="primary" @click="handleBookingFilterChange">搜索</el-button>
          <el-button @click="resetBookingSearch">重置</el-button>
          <el-button type="primary" style="margin-left:auto" @click="openBookingDialog">新增预约</el-button>
        </div>
        <el-table :data="bookings" v-loading="bookingLoading" border stripe>
          <el-table-column prop="id" label="ID" width="60" />
          <el-table-column label="教室" min-width="120">
            <template #default="{row}">{{ roomName(row.classroomId) }}</template>
          </el-table-column>
          <el-table-column prop="startTime" label="开始时间" min-width="160" />
          <el-table-column prop="endTime" label="结束时间" min-width="160" />
          <el-table-column prop="purpose" label="用途" min-width="140" show-overflow-tooltip />
          <el-table-column prop="applicantId" label="申请人ID" width="90" />
          <el-table-column label="操作" width="90">
            <template #default="{row}">
              <el-button size="small" type="danger" @click="handleCancelBooking(row)">取消</el-button>
            </template>
          </el-table-column>
        </el-table>
        <el-pagination style="margin-top:16px;justify-content:flex-end" v-model:current-page="bookingPageNum" v-model:page-size="bookingPageSize" :total="bookingTotal" layout="sizes, total, prev, pager, next" :page-sizes="[10, 20, 50]" @change="loadBookings" />
      </el-tab-pane>
    </el-tabs>

    <el-dialog :title="isEdit?'编辑教室':'新增教室'" v-model="dialogVisible" width="400px">
      <el-form :model="form" label-width="80px">
        <el-form-item label="名称"><el-input v-model="form.name" /></el-form-item>
        <el-form-item label="容量"><el-input-number v-model="form.capacity" :min="1" /></el-form-item>
        <el-form-item label="校区"><el-input v-model="form.campus" /></el-form-item>
        <el-form-item label="状态"><el-select v-model="form.status"><el-option :value="1" label="启用"/><el-option :value="0" label="停用"/></el-select></el-form-item>
      </el-form>
      <template #footer>
        <el-button @click="dialogVisible=false">取消</el-button>
        <el-button type="primary" @click="handleSave" :loading="saving">保存</el-button>
      </template>
    </el-dialog>

    <el-dialog title="新增教室预约" v-model="bookingDialogVisible" width="460px">
      <el-form :model="bookingForm" label-width="90px">
        <el-form-item label="教室">
          <el-select v-model="bookingForm.classroomId" placeholder="请选择教室" filterable style="width:100%">
            <el-option v-for="r in roomOptions.filter(r => r.status === 1)" :key="r.id" :label="r.name" :value="r.id" />
          </el-select>
        </el-form-item>
        <el-form-item label="开始时间">
          <el-date-picker v-model="bookingForm.startTime" type="datetime" value-format="YYYY-MM-DDTHH:mm:ss" placeholder="选择开始时间" style="width:100%" />
        </el-form-item>
        <el-form-item label="结束时间">
          <el-date-picker v-model="bookingForm.endTime" type="datetime" value-format="YYYY-MM-DDTHH:mm:ss" placeholder="选择结束时间" style="width:100%" />
        </el-form-item>
        <el-form-item label="用途">
          <el-input v-model="bookingForm.purpose" maxlength="100" placeholder="如：教研/家长会/临时排练" />
        </el-form-item>
      </el-form>
      <template #footer>
        <el-button @click="bookingDialogVisible=false">取消</el-button>
        <el-button type="primary" :loading="bookingSaving" @click="handleSaveBooking">保存</el-button>
      </template>
    </el-dialog>
  </div>
</template>

<script setup lang="ts">
import { ref, reactive, onMounted } from 'vue'
import { ElMessage, ElMessageBox } from 'element-plus'
import { classroomApi } from '@/api/edu'
import { showError } from '@/utils/error'
import type { Classroom, RoomBooking } from '@/types'

const activeTab = ref('rooms')

const loading = ref(false), saving = ref(false)
const keyword = ref(''), sortField = ref(''), sortOrder = ref('')
const tableData = ref<Classroom[]>([]), pageNum = ref(1), pageSize = ref(10), total = ref(0)
const dialogVisible = ref(false), isEdit = ref(false)
const form = reactive<Partial<Classroom>>({ name: '', capacity: 10, campus: '', status: 1 })
const roomOptions = ref<Classroom[]>([])

const bookings = ref<RoomBooking[]>([])
const bookingLoading = ref(false), bookingSaving = ref(false)
const bookingPageNum = ref(1), bookingPageSize = ref(10), bookingTotal = ref(0)
const bookingClassroomFilter = ref<number | null>(null), bookingKeyword = ref('')
const bookingDialogVisible = ref(false)
const bookingForm = reactive<Partial<RoomBooking>>({ classroomId: null, startTime: '', endTime: '', purpose: '' })

async function loadData() {
  loading.value = true
  try {
    const r = await classroomApi.list({ pageNum: pageNum.value, pageSize: pageSize.value, keyword: keyword.value || undefined, sortField: sortField.value || undefined, sortOrder: sortOrder.value || undefined })
    tableData.value = r.data?.records || []
    total.value = r.data?.total || 0
  } catch (e) { showError(e, '加载教室失败') } finally { loading.value = false }
}

async function loadRoomOptions() {
  try {
    const r = await classroomApi.list({ pageNum: 1, pageSize: 200 })
    roomOptions.value = r.data?.records || []
  } catch (e) { /* 选项失败不阻塞主表格 */ }
}

function handleSearch() { pageNum.value = 1; loadData() }
function resetSearch() { keyword.value = ''; sortField.value = ''; sortOrder.value = ''; pageNum.value = 1; loadData() }
function handleSortChange({ prop, order }: { prop: string; order: string | null }) {
  sortField.value = order ? prop : ''
  sortOrder.value = order === 'ascending' ? 'asc' : order === 'descending' ? 'desc' : ''
  pageNum.value = 1; loadData()
}

function openDialog(row: Classroom | null) {
  isEdit.value = !!row
  if (row) Object.assign(form, row)
  else Object.assign(form, { id: undefined, name: '', capacity: 10, campus: '', status: 1 })
  dialogVisible.value = true
}
async function handleSave() {
  saving.value = true
  try {
    if (isEdit.value) { await classroomApi.update(form.id!, form); ElMessage.success('已更新') }
    else { await classroomApi.create(form); ElMessage.success('已创建') }
    dialogVisible.value = false
    loadData()
    loadRoomOptions()
  } catch (e) { showError(e, '保存失败') } finally { saving.value = false }
}
async function handleDelete(row: Classroom) {
  try { await ElMessageBox.confirm('确定删除？', '提示', { type: 'warning' }) } catch { return }
  try { await classroomApi.delete(row.id!); ElMessage.success('已删除'); if (tableData.value.length === 1 && pageNum.value > 1) pageNum.value--; loadData(); loadRoomOptions() } catch (e) { showError(e, '删除失败') }
}

function roomName(id?: number | null) {
  if (id == null) return '-'
  return roomOptions.value.find(r => r.id === id)?.name || `教室#${id}`
}

async function loadBookings() {
  bookingLoading.value = true
  try {
    const r = await classroomApi.roomBookings({
      pageNum: bookingPageNum.value,
      pageSize: bookingPageSize.value,
      classroomId: bookingClassroomFilter.value ?? undefined,
      keyword: bookingKeyword.value || undefined,
    })
    bookings.value = r.data?.records || []
    bookingTotal.value = r.data?.total || 0
  } catch (e) { showError(e, '加载教室预约失败') } finally { bookingLoading.value = false }
}

function handleBookingFilterChange() {
  bookingPageNum.value = 1
  loadBookings()
}

function resetBookingSearch() {
  bookingClassroomFilter.value = null
  bookingKeyword.value = ''
  bookingPageNum.value = 1
  loadBookings()
}

function openBookingDialog() {
  Object.assign(bookingForm, { id: undefined, classroomId: null, startTime: '', endTime: '', purpose: '' })
  bookingDialogVisible.value = true
}
async function handleSaveBooking() {
  if (!bookingForm.classroomId) { ElMessage.warning('请选择教室'); return }
  const start = bookingForm.startTime
  const end = bookingForm.endTime
  if (!start || !end) { ElMessage.warning('请选择开始/结束时间'); return }
  if (end <= start) { ElMessage.warning('结束时间必须晚于开始时间'); return }
  bookingSaving.value = true
  try {
    await classroomApi.createRoomBooking(bookingForm)
    ElMessage.success('预约已创建')
    bookingDialogVisible.value = false
    loadBookings()
  } catch (e) { showError(e, '创建预约失败') } finally { bookingSaving.value = false }
}
async function handleCancelBooking(row: RoomBooking) {
  try { await ElMessageBox.confirm(`确定取消「${roomName(row.classroomId)}」的该次预约？`, '提示', { type: 'warning' }) } catch { return }
  try {
    await classroomApi.cancelRoomBooking(row.id!)
    ElMessage.success('已取消预约')
    loadBookings()
  } catch (e) { showError(e, '取消失败') }
}

onMounted(() => { loadData(); loadRoomOptions(); loadBookings() })
</script>
