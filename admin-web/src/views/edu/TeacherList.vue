<template>
  <div class="teacher-page">
    <div class="page-header">
      <h2>教师管理</h2>
      <p class="page-sub">档案 · 当前任教 · 历史任教 · 换师 · 离职</p>
    </div>

    <!-- 搜索 / 筛选 -->
    <div class="toolbar">
      <el-input
        v-model="keyword"
        placeholder="搜索姓名 / 账号 / 手机"
        clearable
        style="width: 240px"
        @keyup.enter="handleSearch"
      />
      <el-select
        v-model="statusFilter"
        placeholder="全部状态"
        clearable
        style="width: 150px"
        @change="handleSearch"
      >
        <el-option label="在职（含待离职）" :value="1" />
        <el-option label="已停用 / 已离职" :value="0" />
      </el-select>
      <el-button type="primary" @click="handleSearch">搜索</el-button>
      <el-button @click="resetSearch">重置</el-button>
    </div>

    <!-- 列表 -->
    <BatchActionBar :count="selectedCount" @clear="clear">
      <template v-if="canExport">
        <el-button type="primary" size="small" @click="exportSelected">批量导出选中</el-button>
      </template>
    </BatchActionBar>

    <el-table
      :ref="setTableRef"
      :data="tableData"
      row-key="id"
      border
      stripe
      v-loading="loading"
      @selection-change="handleSelectionChange"
    >
      <el-table-column type="selection" width="48" />
      <el-table-column prop="realName" label="姓名" width="110" />
      <el-table-column prop="username" label="账号" width="120" />
      <el-table-column label="手机" width="130">
        <template #default="{ row }">{{ row.phone || '-' }}</template>
      </el-table-column>
      <el-table-column label="入职日" width="120">
        <template #default="{ row }">{{ row.hireDate || '未录入' }}</template>
      </el-table-column>
      <el-table-column label="离职日" width="120">
        <template #default="{ row }">{{ row.leaveDate || '—' }}</template>
      </el-table-column>
      <el-table-column label="状态" width="180">
        <template #default="{ row }">
          <el-tag :type="row.statusType || 'info'" size="small">{{ row.statusLabel || '-' }}</el-tag>
        </template>
      </el-table-column>
      <el-table-column label="密码状态" width="92">
        <template #default="{ row }">
          <el-tag v-if="row.mustChangePassword === 1" type="warning" size="small">待改密</el-tag>
          <span v-else class="muted">正常</span>
        </template>
      </el-table-column>
      <el-table-column label="家长端" width="92">
        <template #default="{ row }">
          <el-tag v-if="row.teacherPublic === 1" type="success" size="small">展示中</el-tag>
          <span v-else class="muted">未展示</span>
        </template>
      </el-table-column>
      <el-table-column label="可授课程" min-width="180">
        <template #default="{ row }">
          <template v-if="row.specialties && row.specialties.length">
            <el-tag
              v-for="sp in row.specialties"
              :key="sp.id"
              size="small"
              type="info"
              class="course-tag"
            >{{ sp.name }}</el-tag>
          </template>
          <span v-else class="muted">-</span>
        </template>
      </el-table-column>
      <el-table-column label="操作" width="260" fixed="right">
        <template #default="{ row }">
          <el-button link type="primary" @click="openDetail(row)">详情</el-button>
          <el-button link type="primary" :disabled="row.status !== 1" @click="openTransfer(row)">换师</el-button>
          <el-button v-if="row.status === 1" link type="danger" @click="openResign(row)">离职</el-button>
          <el-button v-else link type="warning" @click="handleRestoreResign(row)">撤销离职</el-button>
        </template>
      </el-table-column>
    </el-table>

    <div class="pager">
      <el-pagination
        v-model:current-page="pageNum"
        v-model:page-size="pageSize"
        :total="total"
        :page-sizes="[10, 20, 50]"
        layout="total, sizes, prev, pager, next"
        @size-change="handleSizeChange"
        @current-change="loadData"
      />
    </div>

    <!-- 详情弹窗：档案 / 当前任教 / 历史任教 -->
    <el-dialog v-model="detailVisible" title="教师详情" width="760px" destroy-on-close>
      <div v-loading="detailLoading">
        <el-tabs v-if="detail" v-model="detailTab">
          <el-tab-pane label="档案" name="profile">
            <el-descriptions :column="2" border size="small">
              <el-descriptions-item label="姓名">{{ detail.realName || '-' }}</el-descriptions-item>
              <el-descriptions-item label="账号">{{ detail.username }}</el-descriptions-item>
              <el-descriptions-item label="手机">{{ detail.phone || '-' }}</el-descriptions-item>
              <el-descriptions-item label="入职日">{{ detail.hireDate || '未录入' }}</el-descriptions-item>
              <el-descriptions-item label="离职日">{{ detail.leaveDate || '—' }}</el-descriptions-item>
              <el-descriptions-item label="状态">
                <el-tag :type="detail.statusType || 'info'" size="small">{{ detail.statusLabel }}</el-tag>
              </el-descriptions-item>
              <el-descriptions-item label="密码状态">
                <el-tag v-if="detail.mustChangePassword === 1" type="warning" size="small">待改密</el-tag>
                <span v-else>正常</span>
              </el-descriptions-item>
              <el-descriptions-item label="可授课程">
                <template v-if="detail.specialties && detail.specialties.length">
                  <el-tag
                    v-for="sp in detail.specialties"
                    :key="sp.id"
                    size="small"
                    type="info"
                    class="course-tag"
                  >{{ sp.name }}</el-tag>
                </template>
                <span v-else class="muted">未设置</span>
              </el-descriptions-item>
            </el-descriptions>
          </el-tab-pane>

          <el-tab-pane label="家长端展示" name="public">
            <div class="public-head">
              <div class="avatar-box">
                <span class="avatar-label">头像</span>
                <el-button
                  v-if="detail.teacherAvatarUrl"
                  link
                  type="primary"
                  @click="previewAvatar(detail.teacherAvatarUrl)"
                >查看头像</el-button>
                <span v-else class="muted">未上传</span>
              </div>
              <el-switch
                v-model="publicEnabled"
                inline-prompt
                active-text="展示"
                inactive-text="隐藏"
                @change="togglePublic"
              />
            </div>
            <el-descriptions :column="2" border size="small">
              <el-descriptions-item label="教龄">
                {{ detail.teacherYears != null ? detail.teacherYears + ' 年' : '未填写' }}
              </el-descriptions-item>
              <el-descriptions-item label="学历">{{ detail.teacherEducation || '未填写' }}</el-descriptions-item>
              <el-descriptions-item label="资质">{{ detail.teacherQualification || '未填写' }}</el-descriptions-item>
              <el-descriptions-item label="擅长课程">
                <template v-if="detail.specialties && detail.specialties.length">
                  {{ detail.specialties.map(sp => sp.name).join('、') }}
                </template>
                <span v-else class="muted">未设置</span>
              </el-descriptions-item>
              <el-descriptions-item label="教学风格" :span="2">{{ detail.teacherStyle || '未填写' }}</el-descriptions-item>
              <el-descriptions-item label="荣誉" :span="2">{{ detail.teacherHonors || '未填写' }}</el-descriptions-item>
              <el-descriptions-item label="简介" :span="2">
                <div class="bio-text">{{ detail.teacherBio || '未填写' }}</div>
              </el-descriptions-item>
            </el-descriptions>
            <p class="hint">家长端仅展示「在职且开启展示」的教师，且只返回以上公开字段。</p>
            <el-button type="primary" style="margin-top: 12px" @click="openProfileEdit">编辑公开档案</el-button>
          </el-tab-pane>

          <el-tab-pane :label="`当前任教（${detail.currentClasses?.length || 0}）`" name="current">
            <el-table :data="detail.currentClasses || []" border size="small">
              <el-table-column prop="className" label="班级" min-width="140" />
              <el-table-column prop="courseName" label="课程" min-width="120" />
              <el-table-column prop="studentCount" label="在班人数" width="100" />
              <el-table-column label="操作" width="110">
                <template #default="{ row }">
                  <el-button link type="primary" @click="transferFromDetail(row.classId)">换师</el-button>
                </template>
              </el-table-column>
            </el-table>
            <el-empty v-if="!detail.currentClasses?.length" description="当前没有任教班级" :image-size="70" />
          </el-tab-pane>

          <el-tab-pane :label="`历史任教（${detail.historyClasses?.length || 0}）`" name="history">
            <el-table :data="detail.historyClasses || []" border size="small">
              <el-table-column prop="className" label="班级" min-width="140" />
              <el-table-column prop="courseName" label="课程" min-width="120" />
              <el-table-column prop="lessonCount" label="已完成课次" width="110" />
              <el-table-column prop="lastLessonDate" label="最后授课日" width="120" />
            </el-table>
            <el-empty v-if="!detail.historyClasses?.length" description="暂无历史任教记录" :image-size="70" />
            <p class="hint">历史任教来自已完成课次（status=2）回溯，换师后仍保留。</p>
          </el-tab-pane>
        </el-tabs>
      </div>
    </el-dialog>

    <!-- 换师弹窗 -->
    <el-dialog v-model="transferVisible" title="变更任课教师" width="520px" destroy-on-close>
      <el-form label-width="90px">
        <el-form-item label="班级">
          <el-select v-model="transferForm.classId" placeholder="请选择班级" style="width: 100%">
            <el-option
              v-for="c in transferCandidates"
              :key="c.classId"
              :label="`${c.className}${c.courseName ? ' · ' + c.courseName : ''}`"
              :value="c.classId"
            />
          </el-select>
        </el-form-item>
        <el-form-item label="新教师">
          <el-select v-model="transferForm.teacherId" placeholder="请选择接任教师" filterable style="width: 100%">
            <el-option
              v-for="t in otherTeachers"
              :key="t.id"
              :label="`${t.realName || t.username}${t.username ? '（' + t.username + '）' : ''}`"
              :value="t.id!"
            />
          </el-select>
        </el-form-item>
      </el-form>
      <p class="hint">
        只改派「未完成且未来」的课次；已完成课次与历史薪资不会被修改。
      </p>
      <template #footer>
        <el-button @click="transferVisible = false">取消</el-button>
        <el-button type="primary" :loading="transferSaving" @click="submitTransfer">确定</el-button>
      </template>
    </el-dialog>

    <!-- 离职弹窗 -->
    <el-dialog v-model="resignVisible" title="办理离职" width="460px" destroy-on-close>
      <el-form label-width="100px">
        <el-form-item label="教师">
          <span>{{ resignTarget?.realName || resignTarget?.username }}</span>
        </el-form-item>
        <el-form-item label="离职生效日" required>
          <el-date-picker
            v-model="resignForm.leaveDate"
            type="date"
            value-format="YYYY-MM-DD"
            placeholder="选择离职日期"
            style="width: 100%"
          />
        </el-form-item>
      </el-form>
      <p class="hint">
        提交后该教师账号立即停用、已登录会话立即失效；离职日可填未来日期，仅作记录。
      </p>
      <template #footer>
        <el-button @click="resignVisible = false">取消</el-button>
        <el-button type="danger" :loading="resignSaving" @click="submitResign">确认离职</el-button>
      </template>
    </el-dialog>
    <!-- 公开档案编辑弹窗 -->
    <el-dialog v-model="profileVisible" title="编辑公开档案" width="640px" destroy-on-close>
      <el-form :model="profileForm" label-width="100px">
        <el-form-item label="头像">
          <UploadFile
            v-model="profileForm.avatarUrls"
            action="/files/upload"
            accept=".jpg,.jpeg,.png,.webp"
            :limit="1"
            tip="建议正方形图片；家长端展示时会做圆形裁剪"
          />
        </el-form-item>
        <el-form-item label="教龄（年）">
          <el-input-number v-model="profileForm.years" :min="0" :max="80" controls-position="right" />
        </el-form-item>
        <el-form-item label="学历">
          <el-input v-model="profileForm.education" maxlength="100" placeholder="如：中央美术学院 本科" />
        </el-form-item>
        <el-form-item label="资质/证书">
          <el-input v-model="profileForm.qualification" maxlength="200" placeholder="如：高级中学教师资格证" />
        </el-form-item>
        <el-form-item label="教学风格">
          <el-input v-model="profileForm.style" type="textarea" :rows="2" maxlength="500" show-word-limit />
        </el-form-item>
        <el-form-item label="荣誉">
          <el-input v-model="profileForm.honors" type="textarea" :rows="2" maxlength="500" show-word-limit />
        </el-form-item>
        <el-form-item label="简介">
          <el-input v-model="profileForm.bio" type="textarea" :rows="4" maxlength="1000" show-word-limit />
        </el-form-item>
        <el-form-item label="对外展示">
          <el-switch v-model="profileForm.publicVisible" active-text="家长端可见" inactive-text="隐藏" />
        </el-form-item>
      </el-form>
      <template #footer>
        <el-button @click="profileVisible = false">取消</el-button>
        <el-button type="primary" :loading="profileSaving" @click="submitProfile">保存</el-button>
      </template>
    </el-dialog>
  </div>
</template>

<script setup lang="ts">
import { computed, onMounted, reactive, ref } from 'vue'
import { ElMessage, ElMessageBox } from 'element-plus'
import { teacherApi } from '@/api/edu'
import UploadFile from '@/components/UploadFile.vue'
import BatchActionBar from '@/components/BatchActionBar.vue'
import { useTableSelection } from '@/composables/useTableSelection'
import { useAuthStore } from '@/stores/auth'
import { exportCsv } from '@/utils/csv'
import { openProtectedFile } from '@/utils/protectedFile'
import { showError } from '@/utils/error'
import { todayLocalDate } from '@/utils/date'
import type { TeacherDetail, TeacherInfo, TeacherListItem, TeachingClassVO } from '@/types'

const loading = ref(false)
const tableData = ref<TeacherListItem[]>([])
const total = ref(0)
const pageNum = ref(1)
const pageSize = ref(10)

const keyword = ref('')
const statusFilter = ref<number | undefined>(undefined)

// ---- 批量选择（无批量写接口，仅提供选中导出） ----
const canExport = computed(() => {
  try { return useAuthStore().canWrite('menu:teacher') } catch { return false }
})
const {
  selectedRows,
  selectedCount,
  handleSelectionChange,
  setTableRef,
  clear,
} = useTableSelection<TeacherListItem>()

function exportSelected() {
  if (!canExport.value) return
  if (selectedRows.value.length === 0) {
    ElMessage.warning('请先选择要导出的教师')
    return
  }
  exportCsv(
    `教师_${todayLocalDate()}.csv`,
    selectedRows.value,
    [
      { label: '姓名', value: (r) => r.realName },
      { label: '账号', value: (r) => r.username },
      { label: '手机', value: (r) => r.phone },
      { label: '入职日', value: (r) => r.hireDate },
      { label: '离职日', value: (r) => r.leaveDate },
      { label: '状态', value: (r) => r.statusLabel },
      { label: '可授课程', value: (r) => (r.specialties || []).map((sp) => sp.name).join('、') },
    ]
  )
  ElMessage.success(`已导出 ${selectedRows.value.length} 条`)
}

// ---- 详情 ----
const detailVisible = ref(false)
const detailLoading = ref(false)
const detailTab = ref('profile')
const detail = ref<TeacherDetail | null>(null)
const publicEnabled = ref(false)

// ---- 公开档案编辑 ----
const profileVisible = ref(false)
const profileSaving = ref(false)
const profileForm = reactive<{
  avatarUrls: string[]
  years?: number
  education: string
  qualification: string
  style: string
  honors: string
  bio: string
  publicVisible: boolean
}>({
  avatarUrls: [],
  years: undefined,
  education: '',
  qualification: '',
  style: '',
  honors: '',
  bio: '',
  publicVisible: false,
})

// ---- 换师 ----
const transferVisible = ref(false)
const transferSaving = ref(false)
const transferCandidates = ref<TeachingClassVO[]>([])
const teachers = ref<TeacherInfo[]>([])
const transferForm = reactive<{ classId?: number; teacherId?: number }>({})
// V43：记录本次换师操作的源教师（列表行直接点换师时 detail 为空，不能用 detail.value?.id 排除自己）
const transferSourceId = ref<number | undefined>(undefined)

const otherTeachers = computed(() =>
  teachers.value.filter(t => t.id !== transferSourceId.value)
)

// ---- 离职 ----
const resignVisible = ref(false)
const resignSaving = ref(false)
const resignTarget = ref<TeacherListItem | null>(null)
const resignForm = reactive<{ leaveDate: string }>({ leaveDate: '' })

onMounted(loadData)

function handleSizeChange() {
  pageNum.value = 1
  loadData()
}

async function loadData() {
  loading.value = true
  try {
    const res = await teacherApi.page({
      pageNum: pageNum.value,
      pageSize: pageSize.value,
      keyword: keyword.value || undefined,
      status: statusFilter.value,
    })
    tableData.value = res.data?.records || []
    total.value = res.data?.total || 0
    clear()
  } catch (e: any) {
    showError(e, '加载教师列表失败')
  } finally {
    loading.value = false
  }
}

function handleSearch() {
  pageNum.value = 1
  loadData()
}

function resetSearch() {
  keyword.value = ''
  statusFilter.value = undefined
  pageNum.value = 1
  loadData()
}

async function openDetail(row: TeacherListItem) {
  detailVisible.value = true
  detailTab.value = 'profile'
  detail.value = null
  detailLoading.value = true
  try {
    const res = await teacherApi.getDetail(row.id)
    detail.value = res.data || null
    publicEnabled.value = detail.value?.teacherPublic === 1
  } catch (e: any) {
    showError(e, '加载教师详情失败')
    detailVisible.value = false
  } finally {
    detailLoading.value = false
  }
}

async function previewAvatar(url: string) {
  try {
    await openProtectedFile(url)
  } catch (e: any) {
    showError(e, '头像打开失败')
  }
}

function openProfileEdit() {
  const current = detail.value
  if (!current) return
  profileForm.avatarUrls = current.teacherAvatarUrl ? [current.teacherAvatarUrl] : []
  profileForm.years = current.teacherYears ?? undefined
  profileForm.education = current.teacherEducation || ''
  profileForm.qualification = current.teacherQualification || ''
  profileForm.style = current.teacherStyle || ''
  profileForm.honors = current.teacherHonors || ''
  profileForm.bio = current.teacherBio || ''
  profileForm.publicVisible = current.teacherPublic === 1
  profileVisible.value = true
}

async function submitProfile() {
  const current = detail.value
  if (!current) return
  profileSaving.value = true
  try {
    const res = await teacherApi.updateProfile(current.id, {
      avatarUrl: profileForm.avatarUrls[0] || null,
      years: profileForm.years ?? null,
      education: profileForm.education.trim() || null,
      qualification: profileForm.qualification.trim() || null,
      style: profileForm.style.trim() || null,
      honors: profileForm.honors.trim() || null,
      bio: profileForm.bio.trim() || null,
      publicVisible: profileForm.publicVisible,
    })
    detail.value = res.data || null
    publicEnabled.value = detail.value?.teacherPublic === 1
    profileVisible.value = false
    ElMessage.success('公开档案已保存')
    loadData()
  } catch (e: any) {
    showError(e, '保存失败')
  } finally {
    profileSaving.value = false
  }
}

/** 详情页快速切换展示开关：必须带上现有档案字段，后端整包覆盖 */
async function togglePublic(value: boolean | string | number) {
  const current = detail.value
  if (!current) return
  const visible = Boolean(value)
  try {
    const res = await teacherApi.updateProfile(current.id, {
      avatarUrl: current.teacherAvatarUrl || null,
      years: current.teacherYears ?? null,
      education: current.teacherEducation || null,
      qualification: current.teacherQualification || null,
      style: current.teacherStyle || null,
      honors: current.teacherHonors || null,
      bio: current.teacherBio || null,
      publicVisible: visible,
    })
    detail.value = res.data || null
    publicEnabled.value = detail.value?.teacherPublic === 1
    ElMessage.success(visible ? '已开启家长端展示' : '已关闭家长端展示')
    loadData()
  } catch (e: any) {
    publicEnabled.value = !visible
    showError(e, '操作失败')
  }
}

async function ensureTeachersLoaded() {
  if (teachers.value.length) return
  try {
    const res = await teacherApi.list()
    teachers.value = res.data || []
  } catch {
    teachers.value = []
  }
}

async function openTransfer(row: TeacherListItem, classId?: number) {
  transferSourceId.value = row.id
  transferForm.classId = classId
  transferForm.teacherId = undefined
  transferVisible.value = true
  await ensureTeachersLoaded()

  // 若详情已加载则直接复用，否则单独拉一次
  if (detail.value && detail.value.id === row.id) {
    transferCandidates.value = detail.value.currentClasses || []
  } else {
    try {
      const res = await teacherApi.getDetail(row.id)
      transferCandidates.value = res.data?.currentClasses || []
    } catch {
      transferCandidates.value = []
    }
  }

  if (!transferForm.classId && transferCandidates.value.length === 1) {
    transferForm.classId = transferCandidates.value[0].classId
  }
}

async function submitTransfer() {
  if (!transferForm.classId) {
    ElMessage.warning('请选择班级')
    return
  }
  if (!transferForm.teacherId) {
    ElMessage.warning('请选择接任教师')
    return
  }
  transferSaving.value = true
  try {
    const res = await teacherApi.transferTeacher(transferForm.classId, transferForm.teacherId)
    const count = res.data ?? 0
    ElMessage.success(`已变更任课教师，改派未来课次 ${count} 条`)
    transferVisible.value = false
    loadData()
    const current = detail.value
    if (detailVisible.value && current) {
      openDetail(current)
    }
  } catch (e: any) {
    showError(e, '变更失败')
  } finally {
    transferSaving.value = false
  }
}

/** 详情「当前任教」行内换师：避免在模板里写 TS 非空断言 */
function transferFromDetail(classId: number) {
  const current = detail.value
  if (!current) return
  openTransfer(current, classId)
}

function openResign(row: TeacherListItem) {
  resignTarget.value = row
  resignForm.leaveDate = todayLocalDate()
  resignVisible.value = true
}

/** 撤销离职：二次确认 + 必填原因；恢复在职后账号可重新登录 */
async function handleRestoreResign(row: TeacherListItem) {
  try {
    const { value } = await ElMessageBox.prompt(
      `确认撤销 ${row.realName || row.username || ''} 的离职？将清空离职日、恢复在职并让旧登录态失效。请填写原因：`,
      '撤销离职',
      {
        inputPlaceholder: '请输入撤销原因（必填）',
        inputValidator: (v: string) => (v && v.trim() ? true : '撤销原因不能为空'),
        confirmButtonText: '确认撤销',
        cancelButtonText: '取消',
        type: 'warning',
      },
    )
    await teacherApi.restoreResignation(row.id, value.trim())
    ElMessage.success('已撤销离职，教师恢复在职')
    detailVisible.value = false
    loadData()
  } catch (e: any) {
    if (e === 'cancel' || e === 'close') return
    showError(e, '撤销离职失败')
  }
}

async function submitResign() {
  if (!resignTarget.value) return
  if (!resignForm.leaveDate) {
    ElMessage.warning('请选择离职生效日')
    return
  }
  resignSaving.value = true
  try {
    await teacherApi.resign(resignTarget.value.id, resignForm.leaveDate)
    ElMessage.success('已办理离职，该教师账号已停用')
    resignVisible.value = false
    detailVisible.value = false
    loadData()
  } catch (e: any) {
    showError(e, '办理离职失败')
  } finally {
    resignSaving.value = false
  }
}
</script>

<style scoped>
.teacher-page {
  padding: 4px;
}

.page-header h2 {
  margin: 0 0 4px;
  font-size: 18px;
  font-weight: 600;
}

.page-sub {
  margin: 0 0 16px;
  color: #909399;
  font-size: 12px;
}

.toolbar {
  display: flex;
  gap: 8px;
  margin-bottom: 12px;
  flex-wrap: wrap;
}

.pager {
  display: flex;
  justify-content: flex-end;
  margin-top: 12px;
}

.course-tag {
  margin-right: 4px;
  margin-bottom: 2px;
}

.muted {
  color: #909399;
}

.hint {
  margin: 8px 0 0;
  color: #909399;
  font-size: 12px;
  line-height: 1.6;
}

.public-head {
  display: flex;
  justify-content: space-between;
  align-items: center;
  margin-bottom: 12px;
}

.avatar-box {
  display: flex;
  align-items: center;
  gap: 10px;
}

.avatar-label {
  color: #606266;
  font-size: 13px;
}

.bio-text {
  white-space: pre-wrap;
  line-height: 1.7;
}
</style>
