<template>
  <div>
    <div class="page-header"><h3>考级管理</h3></div>
    <el-tabs v-model="activeTab">
      <el-tab-pane label="考级项目" name="levels">
        <div style="margin-bottom: 12px;display:flex;gap:8px;align-items:center">
          <el-input v-model="levelKeyword" placeholder="搜索考级名称/级别" clearable style="width:220px" @keyup.enter="handleLevelSearch" />
          <el-button type="primary" @click="handleLevelSearch">搜索</el-button>
          <el-button @click="resetLevelSearch">重置</el-button>
          <el-button type="primary" @click="showLevelDialog(null)" style="margin-left:auto">新增项目</el-button>
        </div>
        <el-table :data="levels" v-loading="levelsLoading" border stripe @sort-change="handleLevelSortChange">
          <el-table-column prop="id" label="ID" width="60" sortable="custom" />
          <el-table-column prop="name" label="考级名称" sortable="custom" />
          <el-table-column prop="levelName" label="级别" width="100" />
          <el-table-column prop="examDate" label="考试日期" width="120" sortable="custom" />
          <!-- 本期考级不收费：费用字段仅保留兼容历史数据，不在界面展示/编辑 -->
          <el-table-column label="操作" width="130">
            <template #default="{ row }">
              <div style="display: flex; gap: 4px; white-space: nowrap; align-items: center">
                <el-button size="small" @click="showLevelDialog(row)">编辑</el-button>
                <el-button size="small" type="danger" @click="deleteLevel(row.id)">删除</el-button>
              </div>
            </template>
          </el-table-column>
          <template #empty>
            <EmptyState description="暂无考级项目" action-text="新增项目" @action="showLevelDialog(null)" />
          </template>
        </el-table>
        <el-pagination style="margin-top: 12px; justify-content: flex-end" size="small"
          v-model:current-page="levelsPage" v-model:page-size="levelsPageSize"
          :total="levelsTotal" layout="sizes, total, prev, pager, next" :page-sizes="[10, 20, 50, 100]" @change="loadLevels" />

        <el-dialog :title="editingLevel?.id ? '编辑项目' : '新增项目'" v-model="levelVisible" width="400px">
          <el-form :model="levelForm" :rules="levelRules" ref="levelFormRef" label-width="80px">
            <el-form-item label="考级名称" prop="name"><el-input v-model="levelForm.name" /></el-form-item>
            <el-form-item label="级别" prop="levelName"><el-input v-model="levelForm.levelName" /></el-form-item>
            <el-form-item label="考试日期"><el-date-picker v-model="levelForm.examDate" type="date" value-format="YYYY-MM-DD" style="width:100%" /></el-form-item>
            <!-- INC-142：本期考级不收费，费用字段不在界面展示/编辑。
                 注意 exam_level.fee 是「仅登记参考」字段：系统不会据它生成应收、不进财务报表，
                 也不参与欠费计算。将来若要真收费，必须另接财务模块（应收/缴费/退费），
                 不能只把这个输入框放出来，否则会出现「收了钱但系统账上没有」的漏单。 -->
          </el-form>
          <template #footer>
            <el-button @click="levelVisible = false">取消</el-button>
            <el-button type="primary" @click="saveLevel" :loading="levelSaving">保存</el-button>
          </template>
        </el-dialog>
      </el-tab-pane>

      <el-tab-pane label="报名管理" name="signups">
        <div style="margin-bottom: 12px; display: flex; gap: 8px; align-items: center; flex-wrap: wrap">
          <el-select v-model="filterExamId" placeholder="考级项目" clearable @change="handleSignupFilterChange" style="width: 200px">
            <el-option v-for="l in levelOptions" :key="l.id" :label="l.name" :value="l.id" />
          </el-select>
          <el-button type="primary" @click="showSignupDialog(null)">新增报名</el-button>
          <el-button type="success" :disabled="!selectedSignups.length" @click="openBatchScore">
            批量录成绩（{{ selectedSignups.length }}）
          </el-button>
          <el-button type="warning" :disabled="!selectedSignups.length"
                     :loading="batchCertIssuing" @click="handleBatchCertificate">
            批量发证（{{ selectedSignups.length }}）
          </el-button>
          <ExportButton url="/export/exams" :params="exportParams" label="导出考级" style="margin-left: auto" />
        </div>
        <el-table ref="signupTableRef" :data="signups" v-loading="signupsLoading" border stripe
                  @sort-change="handleSignupSortChange" @selection-change="onSignupSelectionChange">
          <el-table-column type="selection" width="45" />
          <el-table-column prop="id" label="ID" width="60" sortable="custom" />
          <el-table-column prop="examName" label="考级项目" width="160" />
          <el-table-column prop="studentName" label="学员" width="120" />
          <el-table-column prop="score" label="成绩" width="80" sortable="custom" />
          <el-table-column prop="certificateNo" label="证书编号" width="150">
            <template #default="{ row }">
              <span>{{ row.certificateNo || '-' }}</span>
              <el-tag v-if="row.certificateStatus === 2" type="danger" size="small" style="margin-left:4px">已撤销</el-tag>
            </template>
          </el-table-column>
          <el-table-column label="证书文件" width="100">
            <template #default="{ row }">
              <el-link v-if="row.certificateFileUrl" type="primary" @click="viewCertificate(row.certificateFileUrl)">查看</el-link>
              <span v-else>-</span>
            </template>
          </el-table-column>
          <el-table-column prop="status" label="状态" width="90" sortable="custom">
            <template #default="{ row }">
              <el-tag :type="row.status === 1 ? 'info' : row.status === 2 ? 'warning' : 'success'" size="small">
                {{ examStatusText(row.status) }}
              </el-tag>
            </template>
          </el-table-column>
          <el-table-column label="操作" width="300">
            <template #default="{ row }">
              <div style="display: flex; gap: 4px; white-space: nowrap; align-items: center">
                <el-button v-if="row.status !== 3 && row.certificateStatus !== 1" size="small" @click="showSignupDialog(row)">编辑</el-button>
                <el-button size="small" type="success" @click="showCertDialog(row)">证书</el-button>
                <el-button v-if="row.status === 3" size="small" type="warning" @click="revokeCertificate(row)">撤销发证</el-button>
                <el-tooltip :content="signupCancelReason(row)" :disabled="!signupCancelReason(row)">
                  <span>
                    <el-button size="small" type="danger" :disabled="!!signupCancelReason(row)"
                               @click="cancelSignup(row)">撤销</el-button>
                  </span>
                </el-tooltip>
              </div>
            </template>
          </el-table-column>
          <template #empty>
            <EmptyState description="暂无考级报名记录" action-text="新增报名" @action="showSignupDialog(null)" />
          </template>
        </el-table>
        <el-pagination style="margin-top: 12px; justify-content: flex-end" size="small"
          v-model:current-page="signupsPage" v-model:page-size="signupsPageSize"
          :total="signupsTotal" layout="sizes, total, prev, pager, next" :page-sizes="[10, 20, 50, 100]" @change="loadSignups" />

        <el-dialog :title="editingSignup?.id ? '编辑报名' : '新增报名'" v-model="signupVisible" width="400px">
          <el-form :model="signupForm" :rules="signupRules" ref="signupFormRef" label-width="80px">
            <el-form-item label="考级项目" prop="examId">
              <!-- 后端 updateExamSignup 剥离 examId/studentId（创建后不可变更），编辑态禁用避免"改了不生效" -->
              <el-select v-model="signupForm.examId" style="width:100%" :disabled="!!editingSignup?.id">
                <el-option v-for="l in levelOptions" :key="l.id" :label="l.name + (l.levelName ? ' - ' + l.levelName : '')" :value="l.id" />
              </el-select>
            </el-form-item>
            <el-form-item label="学员" prop="studentId">
              <el-select v-model="signupForm.studentId" filterable style="width:100%" placeholder="搜索选择学员" :disabled="!!editingSignup?.id">
                <el-option v-for="s in studentList" :key="s.id" :label="s.name" :value="s.id" />
              </el-select>
            </el-form-item>
            <!-- 后端 createExamSignup 强制 status=1 并清空成绩/证书字段：
                 新增态展示这些控件只会静默丢弃用户输入（上传的证书还会变成孤儿文件），仅编辑态可见 -->
            <template v-if="editingSignup?.id">
              <el-form-item label="成绩" prop="score"><el-input-number v-model="signupForm.score" :min="0" :max="100" /></el-form-item>
              <!-- V56：证书编号/证书文件由「证书」弹窗统一收口，普通编辑保存会被后端剥离 -->
              <el-form-item label="状态">
                <!-- 状态机仅允许 1→2，已有结论的记录锁定状态；3=已发证 走「证书」按钮颁发更规范 -->
                <el-select v-model="signupForm.status" :disabled="editingSignup?.status !== 1">
                  <el-option :value="1" label="已报名" /><el-option :value="2" label="已考试" />
                </el-select>
              </el-form-item>
            </template>
          </el-form>
          <template #footer>
            <el-button @click="signupVisible = false">取消</el-button>
            <el-button type="primary" @click="saveSignup" :loading="signupSaving">保存</el-button>
          </template>
        </el-dialog>

        <!-- 颁发/查看证书弹窗（V16）：录证书编号 + 上传证书文件 → 发证（置状态3 + 通知家长） -->
        <el-dialog title="颁发/查看证书" v-model="certVisible" width="440px">
          <el-descriptions :column="1" border size="small" style="margin-bottom: 12px">
            <el-descriptions-item label="考级项目">{{ certTarget?.examName || '-' }}</el-descriptions-item>
            <el-descriptions-item label="学员">{{ certTarget?.studentName || '-' }}</el-descriptions-item>
            <el-descriptions-item label="成绩">{{ certTarget?.score ?? '未录入' }}</el-descriptions-item>
            <el-descriptions-item label="当前状态">{{ examStatusText(certTarget?.status) }}</el-descriptions-item>
            <el-descriptions-item v-if="certTarget?.certificateIssuedAt" label="发证时间">
              {{ String(certTarget.certificateIssuedAt).replace('T', ' ').slice(0, 16) }}
            </el-descriptions-item>
          </el-descriptions>
          <el-form label-width="80px">
            <el-form-item label="证书编号"><el-input v-model="certForm.certificateNo" placeholder="如 MZ2026-YJ-001" maxlength="60" /></el-form-item>
            <el-form-item label="证书文件">
              <UploadFile v-model="certFiles" action="/files/upload" accept=".jpg,.jpeg,.png,.pdf" :limit="1" tip="支持图片或 PDF，最大 10MB" />
            </el-form-item>
          </el-form>
          <div v-if="certTarget?.certificateFileUrl" style="margin-bottom: 8px">
            <el-link type="primary" @click="viewCertificate(certTarget.certificateFileUrl)">预览当前证书文件</el-link>
          </div>
          <template #footer>
            <el-button @click="certVisible = false">取消</el-button>
            <el-button
              type="primary" :loading="certIssuing"
              :disabled="certTarget?.status === 1 || certTarget?.score == null || Number(certTarget?.score) < 60"
              @click="issueCertificate"
            >{{ certTarget?.status === 3 ? '更新证书' : '颁发证书' }}</el-button>
          </template>
        </el-dialog>

        <!-- 批量录成绩：逐行输入分数，留空的行不提交 -->
        <el-dialog title="批量录成绩" v-model="scoreDialogVisible" width="560px">
          <el-alert type="info" :closable="false" show-icon
                    title="仅为勾选的报名逐行录入成绩（0-100），成绩留空的行不会提交。" />
          <el-table :data="scoreRows" size="small" border style="margin-top: 12px">
            <el-table-column prop="studentName" label="学员" width="120" />
            <el-table-column prop="examName" label="考级项目" min-width="180" show-overflow-tooltip />
            <el-table-column label="成绩" width="150">
              <template #default="{ row }">
                <el-input-number v-model="row.score" :min="0" :max="100" :precision="1"
                                 size="small" style="width: 120px" placeholder="未录入" />
              </template>
            </el-table-column>
          </el-table>
          <template #footer>
            <el-button @click="scoreDialogVisible = false">取消</el-button>
            <el-button type="primary" :loading="batchScoring" @click="submitBatchScore">提交成绩</el-button>
          </template>
        </el-dialog>

        <!-- INC-143：批量发证可选传入统一的证书电子文件。
             不传文件时后端只生成编号，家长通知会写明「电子文件待上传」，不再承诺可下载 -->
        <el-dialog v-model="batchCertVisible" title="批量发证" width="480px">
          <el-alert type="info" :closable="false" show-icon style="margin-bottom: 12px"
                    :title="`已选中 ${batchCertIds.length} 条「已考试」的报名记录，证书编号将自动生成`" />
          <el-form label-width="90px">
            <el-form-item label="证书文件">
              <UploadFile v-model="batchCertFiles" action="/files/upload"
                          accept=".jpg,.jpeg,.png,.pdf" :limit="1"
                          tip="可选。填写后所有证书共用同一个电子文件；留空则稍后逐条补传" />
            </el-form-item>
          </el-form>
          <template #footer>
            <el-button @click="batchCertVisible = false">取消</el-button>
            <el-button type="warning" :loading="batchCertIssuing" @click="submitBatchCertificate">确认发证</el-button>
          </template>
        </el-dialog>

        <!-- 批量发证 / 批量录成绩结果 -->
        <BatchResultDialog v-model="batchResultVisible" :title="batchResultTitle" :result="batchResult" />
      </el-tab-pane>
    </el-tabs>
  </div>
</template>

<script setup lang="ts">
import { ref, reactive, computed, onMounted } from 'vue'
import { ElMessage, ElMessageBox } from 'element-plus'
import { examApi, studentApi } from '@/api/edu'
import { showError } from '@/utils/error'
import UploadFile from '@/components/UploadFile.vue'
import ExportButton from '@/components/ExportButton.vue'
import BatchResultDialog from '@/components/BatchResultDialog.vue'
import EmptyState from '@/components/EmptyState.vue'
import { openProtectedFile } from '@/utils/protectedFile'
import type { BatchOperationResult, ExamLevel, ExamSignup, ExamSignupForm, PageParams, Student } from '@/types'

const activeTab = ref('levels')

// ---- 考级项目 ----
const levelKeyword = ref(''), levelSortField = ref(''), levelSortOrder = ref('')
const levels = ref<ExamLevel[]>([]), levelsLoading = ref(false), levelsPage = ref(1), levelsPageSize = ref(10), levelsTotal = ref(0)
// V56：下拉选项独立全量加载，避免考级项目超过一页（默认 10 条）时翻页后选不到
const levelOptions = ref<ExamLevel[]>([])
const levelVisible = ref(false), levelSaving = ref(false)
const editingLevel = ref<ExamLevel | null>(null)
const levelForm = reactive<Partial<ExamLevel>>({ name: '', levelName: '', examDate: '', fee: 0 })
const levelFormRef = ref()
const levelRules = {
  name: [
    { required: true, message: '请输入考级名称', trigger: 'blur' },
    { max: 50, message: '考级名称不超过 50 个字符', trigger: 'blur' },
  ],
  levelName: [
    { required: true, message: '请输入级别', trigger: 'blur' },
    { max: 30, message: '级别不超过 30 个字符', trigger: 'blur' },
  ],
}

async function loadLevels() {
  levelsLoading.value = true
  try {
    const res = await examApi.levels({ pageNum: levelsPage.value, pageSize: levelsPageSize.value, keyword: levelKeyword.value || undefined, sortField: levelSortField.value || undefined, sortOrder: levelSortOrder.value || undefined })
    levels.value = res.data.records; levelsTotal.value = res.data.total
  } catch (e) {
    showError(e, '加载考级项目失败')
  } finally {
    levelsLoading.value = false
  }
}
async function loadLevelOptions() {
  try {
    const res = await examApi.levels({ pageNum: 1, pageSize: 200 })
    levelOptions.value = res.data?.records || []
  } catch (e) { showError(e, '加载考级项目选项失败') }
}
function handleLevelSearch() { levelsPage.value = 1; loadLevels() }
function resetLevelSearch() { levelKeyword.value = ''; levelSortField.value = ''; levelSortOrder.value = ''; levelsPage.value = 1; loadLevels() }
function handleLevelSortChange({ prop, order }: { prop: string; order: string | null }) {
  levelSortField.value = order ? prop : ''
  levelSortOrder.value = order === 'ascending' ? 'asc' : order === 'descending' ? 'desc' : ''
  levelsPage.value = 1; loadLevels()
}
function showLevelDialog(row: ExamLevel | null) {
  editingLevel.value = row
  if (row) { Object.assign(levelForm, { name: row.name, levelName: row.levelName, examDate: row.examDate, fee: row.fee }) }
  else { Object.assign(levelForm, { name: '', levelName: '', examDate: '', fee: 0 }) }
  levelFormRef.value?.clearValidate()
  levelVisible.value = true
}
async function saveLevel() {
  const valid = await levelFormRef.value?.validate().catch(() => false)
  if (!valid) { ElMessage.warning('请填写考级名称与级别'); return }
  levelSaving.value = true
  try {
    const payload = { ...levelForm, examDate: levelForm.examDate || null }
    if (editingLevel.value?.id) {
      await examApi.updateLevel(editingLevel.value.id, payload)
    } else {
      await examApi.createLevel(payload)
    }
    ElMessage.success('保存成功'); levelVisible.value = false; loadLevels(); loadLevelOptions()
  } catch (e) { showError(e, '保存失败') } finally { levelSaving.value = false }
}
async function deleteLevel(id: number) {
  ElMessageBox.confirm('确认删除？', '删除确认', { confirmButtonText: '确认', type: 'warning' }).then(async () => {
    try {
        await examApi.deleteLevel(id)
        ElMessage.success('已删除')
        if (levels.value.length === 1 && levelsPage.value > 1) levelsPage.value--
        loadLevels(); loadLevelOptions()
      } catch (e) {
      showError(e, '删除失败')
    }
  }).catch(() => {})
}

// ---- 报名管理 ----
const signupSortField = ref(''), signupSortOrder = ref('')
const signups = ref<ExamSignup[]>([]), signupsLoading = ref(false), signupsPage = ref(1), signupsPageSize = ref(10), signupsTotal = ref(0)
const filterExamId = ref<number | null>(null)
const signupVisible = ref(false), signupSaving = ref(false)
const editingSignup = ref<ExamSignup | null>(null)
const studentList = ref<Student[]>([])
const signupForm = reactive<ExamSignupForm>({ examId: null, studentId: null, score: null, certificateNo: '', status: 1 })
const signupFormRef = ref()
function validateScore(_rule: unknown, value: unknown, callback: (e?: Error) => void) {
  if (value == null || value === '') return callback()
  const n = Number(value)
  if (Number.isNaN(n) || n < 0 || n > 100) return callback(new Error('成绩须在 0-100 之间'))
  callback()
}
const signupRules = {
  examId: [{ required: true, message: '请选择考级项目', trigger: 'change' }],
  studentId: [{ required: true, message: '请选择学员', trigger: 'change' }],
  score: [{ validator: validateScore, trigger: 'blur' }],
}

async function loadSignups() {
  signupsLoading.value = true
  try {
    const params: PageParams = { pageNum: signupsPage.value, pageSize: signupsPageSize.value }
    if (filterExamId.value) params.examId = filterExamId.value
    if (signupSortField.value) params.sortField = signupSortField.value
    if (signupSortOrder.value) params.sortOrder = signupSortOrder.value
    const res = await examApi.signups(params)
    signups.value = res.data.records; signupsTotal.value = res.data.total
  } catch (e) {
    showError(e, '加载报名列表失败')
  } finally {
    signupsLoading.value = false
  }
}
function handleSignupFilterChange() {
  signupsPage.value = 1
  loadSignups()
}

function handleSignupSortChange({ prop, order }: { prop: string; order: string | null }) {
  signupSortField.value = order ? prop : ''
  signupSortOrder.value = order === 'ascending' ? 'asc' : order === 'descending' ? 'desc' : ''
  signupsPage.value = 1; loadSignups()
}

// ---- 勾选批量录成绩 / 批量发证 ----
const signupTableRef = ref()
const selectedSignups = ref<ExamSignup[]>([])
const batchResultVisible = ref(false), batchResultTitle = ref('批量操作结果')
const batchResult = ref<BatchOperationResult | null>(null)
const batchScoring = ref(false), batchCertIssuing = ref(false)

function onSignupSelectionChange(rows: ExamSignup[]) { selectedSignups.value = rows }

/** 导出参数：与当前筛选保持一致 */
const exportParams = computed(() => ({ examId: filterExamId.value ?? '' }))

const scoreDialogVisible = ref(false)
const scoreRows = ref<Array<{
  signupId: number
  studentName?: string
  examName?: string
  score?: number
}>>([])

/** 已发证(3)的记录不再参与批量录成绩 */
function openBatchScore() {
  const rows = selectedSignups.value.filter(r => r.status !== 3 && r.id != null)
  if (!rows.length) { ElMessage.warning('请勾选未发证的报名记录'); return }
  if (rows.length < selectedSignups.value.length) {
    ElMessage.info(`已忽略 ${selectedSignups.value.length - rows.length} 条已发证记录`)
  }
  scoreRows.value = rows.map(r => ({
    signupId: r.id as number,
    studentName: r.studentName,
    examName: r.examName,
    score: r.score ?? undefined,
  }))
  scoreDialogVisible.value = true
}

async function submitBatchScore() {
  const items = scoreRows.value
    .filter(r => r.score != null && r.score !== undefined)
    .map(r => ({ signupId: r.signupId, score: Number(r.score) }))
  if (!items.length) { ElMessage.warning('请至少为一条记录录入成绩'); return }
  batchScoring.value = true
  try {
    const res = await examApi.batchScore(items)
    batchResultTitle.value = '批量录成绩结果'
    batchResult.value = res.data || null
    batchResultVisible.value = true
    scoreDialogVisible.value = false
    signupTableRef.value?.clearSelection()
    loadSignups()
  } catch (e) { showError(e, '批量录成绩失败') } finally { batchScoring.value = false }
}

/** INC-143：批量发证改为弹窗，可附带统一的证书电子文件（留空=只发编号，通知文案自动降级） */
const batchCertVisible = ref(false)
const batchCertIds = ref<number[]>([])
const batchCertFiles = ref<string[]>([])

function handleBatchCertificate() {
  // V56：批量发证后端要求成绩已录入且 >= 60，前端同步过滤避免整批 409
  const rows = selectedSignups.value.filter(r => r.status === 2 && r.id != null
    && r.certificateStatus !== 2 && r.score != null && Number(r.score) >= 60)
  const ids = rows.map(r => r.id as number)
  if (!ids.length) { ElMessage.warning('请勾选状态为「已考试」且成绩已录入并达到 60 分的报名记录'); return }
  if (ids.length < selectedSignups.value.length) {
    ElMessage.info(`已忽略 ${selectedSignups.value.length - ids.length} 条状态不符记录`)
  }
  batchCertIds.value = ids
  batchCertFiles.value = []
  batchCertVisible.value = true
}

async function submitBatchCertificate() {
  const ids = batchCertIds.value
  if (!ids.length) { batchCertVisible.value = false; return }
  batchCertIssuing.value = true
  try {
    const res = await examApi.batchCertificate(ids, batchCertFiles.value[0] || null)
    batchCertVisible.value = false
    batchResultTitle.value = '批量发证结果'
    batchResult.value = res.data || null
    batchResultVisible.value = true
    signupTableRef.value?.clearSelection()
    loadSignups()
  } catch (e) { showError(e, '批量发证失败') } finally { batchCertIssuing.value = false }
}
function showSignupDialog(row: ExamSignup | null) {
  editingSignup.value = row
  if (row) {
    Object.assign(signupForm, { examId: row.examId, studentId: row.studentId, score: row.score, certificateNo: '', status: row.status })
  } else {
    Object.assign(signupForm, { examId: null, studentId: null, score: null, certificateNo: '', status: 1 })
  }
  signupFormRef.value?.clearValidate()
  signupVisible.value = true
}
/** 撤销发证：二次确认 + 必填原因，证书随即在公开校验接口失效 */
async function revokeCertificate(row: ExamSignup) {
  try {
    const { value } = await ElMessageBox.prompt(
      `确认撤销证书「${row.certificateNo || '未编号'}」？撤销后公开校验将返回无效，可重新发证。请填写原因：`,
      '撤销发证',
      {
        inputPlaceholder: '请输入撤销原因（必填）',
        inputValidator: (v: string) => (v && v.trim() ? true : '撤销原因不能为空'),
        confirmButtonText: '确认撤销',
        cancelButtonText: '取消',
        type: 'warning',
      },
    )
    await examApi.revokeCertificate(row.id!, value.trim())
    ElMessage.success('已撤销发证')
    loadSignups()
  } catch (e: any) {
    if (e === 'cancel' || e === 'close') return
    showError(e, '撤销发证失败')
  }
}

async function saveSignup() {
  const valid = await signupFormRef.value?.validate().catch(() => false)
  if (!valid) { ElMessage.warning('请选择考级项目与学员'); return }
  signupSaving.value = true
  try {
    // examId/studentId 已由上方必选校验保证非空，显式取值为满足接口类型
    const payload: Partial<ExamSignup> = {
      ...signupForm,
      examId: signupForm.examId!,
      studentId: signupForm.studentId!,
    }
    if (editingSignup.value?.id) {
      await examApi.score(editingSignup.value.id, payload)
    } else {
      await examApi.signup(payload)
    }
    ElMessage.success('保存成功'); signupVisible.value = false; loadSignups()
  } catch (e) { showError(e, '保存失败') } finally { signupSaving.value = false }
}

/** 撤销限制说明：已录成绩/已发证的结论性数据必须先走更正流程 */
function signupCancelReason(row: ExamSignup): string {
  if (row.status === 3) return '已发证不可撤销'
  if (row.score != null) return '已录入成绩不可撤销'
  if (row.status !== 1) return '仅「已报名」可撤销'
  return ''
}

async function cancelSignup(row: ExamSignup) {
  try {
    await ElMessageBox.confirm(
      `确认撤销学员「${row.studentName || ''}」的考级报名？撤销后如需参加需重新报名。`,
      '撤销报名', { confirmButtonText: '确认撤销', cancelButtonText: '取消', type: 'warning' })
  } catch { return /* canceled */ }
  try {
    await examApi.deleteSignup(row.id as number)
    ElMessage.success('报名已撤销')
    if (signups.value.length === 1 && signupsPage.value > 1) signupsPage.value--
    loadSignups()
  } catch (e) { showError(e, '撤销失败') }
}

async function viewCertificate(url: string) {
  try {
    await openProtectedFile(url)
  } catch (e) {
    showError(e, '证书文件打开失败')
  }
}

// ---- 颁发/查看证书（V16）----
// 状态口径与 sql/schema.sql 一致：1-已报名，2-已考试，3-已发证
function examStatusText(status?: number) {
  return { 1: '已报名', 2: '已考试', 3: '已发证' }[status ?? 1] || '已报名'
}

const certVisible = ref(false), certIssuing = ref(false)
const certTarget = ref<ExamSignup | null>(null)
const certFiles = ref<string[]>([])
const certForm = reactive<{ certificateNo: string }>({ certificateNo: '' })

function showCertDialog(row: ExamSignup) {
  certTarget.value = row
  const revoked = row.certificateStatus === 2
  // 已撤销证书编号不可复用：重新发证必须填写新编号并上传新文件
  certForm.certificateNo = revoked ? '' : (row.certificateNo || '')
  certFiles.value = revoked ? [] : (row.certificateFileUrl ? [row.certificateFileUrl] : [])
  certVisible.value = true
}

async function issueCertificate() {
  const target = certTarget.value
  if (!target?.id) return
  if (target?.status === 1) {
    ElMessage.warning('请先录入成绩并将状态改为「已考试」后再发证')
    return
  }
  if (target?.score == null || Number(target.score) < 60) {
    ElMessage.warning('成绩未录入或未达到 60 分，不能发证')
    return
  }
  const fileUrl = certFiles.value[0] || null
  if (!certForm.certificateNo.trim() && !fileUrl) {
    ElMessage.warning('证书编号与证书文件至少填写一项')
    return
  }
  certIssuing.value = true
  try {
    await examApi.issueCertificate(target.id, {
      certificateNo: certForm.certificateNo.trim() || undefined,
      certificateFileUrl: fileUrl || undefined,
    })
    ElMessage.success(target.status === 3 ? '证书已更新，已通知家长' : '证书已颁发，已通知家长')
    certVisible.value = false
    loadSignups()
  } catch (e) {
    showError(e, '发证失败')
  } finally {
    certIssuing.value = false
  }
}

async function loadStudents() {
  try {
    const res = await studentApi.list({ pageNum: 1, pageSize: 200 })
    studentList.value = res.data?.records || []
  } catch (e) { showError(e, '加载学员列表失败') }
}

onMounted(() => { loadLevels(); loadLevelOptions(); loadSignups(); loadStudents() })
</script>
