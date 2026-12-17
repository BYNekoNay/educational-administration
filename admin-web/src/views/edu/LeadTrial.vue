<template>
  <div>
    <div class="page-header"><h3>潜客与试听</h3></div>
    <el-tabs v-model="activeTab">
      <!-- 潜客线索 Tab -->
      <el-tab-pane label="潜客线索" name="leads">
        <div style="margin-bottom: 12px; display: flex; gap: 8px; align-items: center; flex-wrap: wrap">
          <el-input v-model="leadKeyword" placeholder="搜索学员/家长/电话" clearable style="width: 200px" @keyup.enter="searchLeads" />
          <el-select v-model="leadStatusFilter" placeholder="全部状态" clearable style="width: 130px" @change="searchLeads">
            <el-option v-for="s in leadStatusOptions" :key="s.value" :label="s.label" :value="s.value" />
          </el-select>
          <el-select v-model="leadChannelFilter" placeholder="全部来源" clearable style="width: 130px" @change="searchLeads">
            <el-option :value="1" label="线上H5" />
            <el-option :value="2" label="老生转介绍" />
            <el-option :value="3" label="自然进店" />
            <el-option :value="4" label="其他" />
          </el-select>
          <el-select v-model="leadCourseFilter" placeholder="意向课程" clearable filterable style="width: 150px" @change="searchLeads">
            <el-option v-for="c in courseList" :key="c.id" :label="c.name" :value="c.id" />
          </el-select>
          <el-switch v-model="leadFollowUpDue" active-text="仅看到期需回访" @change="searchLeads" />
          <el-button type="primary" @click="searchLeads">搜索</el-button>
          <el-button @click="resetLeadFilters">重置</el-button>
          <el-button type="primary" style="margin-left: auto" @click="showLeadDialog(null)">新增线索</el-button>
        </div>
        <BatchActionBar :count="selectedLeadCount" @clear="clearLeadSelection">
          <template v-if="canBatch">
            <el-button type="primary" size="small" @click="exportSelectedLeads">导出选中</el-button>
          </template>
        </BatchActionBar>
        <el-table
          :ref="setLeadTableRef"
          :data="leads"
          row-key="id"
          v-loading="leadsLoading"
          border
          stripe
          @selection-change="handleLeadSelectionChange"
        >
          <el-table-column type="selection" width="44" />
          <el-table-column prop="id" label="ID" width="60" />
          <el-table-column prop="studentName" label="学员" width="90" />
          <el-table-column prop="parentName" label="家长" width="90" />
          <el-table-column prop="parentPhone" label="电话" width="120" />
          <el-table-column prop="courseName" label="意向课程" min-width="110" show-overflow-tooltip />
          <el-table-column label="来源" width="100">
            <template #default="{ row }">{{ channelText(row.sourceChannel) }}</template>
          </el-table-column>
          <el-table-column label="状态" width="90">
            <template #default="{ row }">
              <el-tag :type="leadStatusTag(row.status)" size="small">{{ leadStatusText(row.status) }}</el-tag>
            </template>
          </el-table-column>
          <el-table-column prop="advisorName" label="顾问" width="90" />
          <el-table-column label="下次跟进" width="140">
            <template #default="{ row }">{{ fmtTime(row.nextFollowUpAt) || '-' }}</template>
          </el-table-column>
          <el-table-column label="操作" width="240" fixed="right">
            <template #default="{ row }">
              <div style="display: flex; gap: 4px; white-space: nowrap; align-items: center">
                <el-button size="small" @click="showLeadDialog(row)">编辑</el-button>
                <el-button size="small" type="primary" @click="openFollowUpDrawer(row)">跟进</el-button>
                <el-button
                  v-if="row.status !== 4 && row.status !== 5" size="small" type="success"
                  @click="showConvertDialog(row)"
                >转正</el-button>
                <el-button
                  v-if="row.status !== 4 && row.status !== 5" size="small" type="danger"
                  @click="handleCloseLead(row)"
                >关闭</el-button>
              </div>
            </template>
          </el-table-column>
        </el-table>
        <el-pagination
          style="margin-top: 12px; justify-content: flex-end"
          v-model:current-page="leadPageNum" v-model:page-size="leadPageSize"
          :total="leadTotal" layout="sizes, total, prev, pager, next" :page-sizes="[10, 20, 50, 100]"
          @change="loadLeads"
        />
      </el-tab-pane>

      <!-- 试听预约 Tab -->
      <el-tab-pane label="试听预约" name="trial">
        <div style="margin-bottom: 12px; display: flex; gap: 8px; align-items: center">
          <el-input v-model="trialKeyword" placeholder="搜索学员/家长/电话" clearable style="width: 200px" @keyup.enter="searchTrials" />
          <el-select v-model="trialStatusFilter" placeholder="全部状态" clearable style="width: 130px" @change="searchTrials">
            <el-option :value="0" label="待确认" />
            <el-option :value="1" label="已确认" />
            <el-option :value="2" label="已到店试听" />
            <el-option :value="3" label="爽约" />
            <el-option :value="4" label="已取消" />
          </el-select>
          <el-select v-model="trialCourseFilter" placeholder="试听课程" clearable filterable style="width: 150px" @change="searchTrials">
            <el-option v-for="c in courseList" :key="c.id" :label="c.name" :value="c.id" />
          </el-select>
          <el-button type="primary" @click="searchTrials">搜索</el-button>
          <el-button style="margin-left: auto" @click="showTrialDialog">新增预约</el-button>
        </div>
        <BatchActionBar :count="selectedTrialCount" @clear="clearTrialSelection">
          <template v-if="canBatch">
            <el-button type="primary" size="small" @click="exportSelectedTrials">导出选中</el-button>
          </template>
        </BatchActionBar>
        <el-table
          :ref="setTrialTableRef"
          :data="trials"
          row-key="id"
          v-loading="trialsLoading"
          border
          stripe
          @selection-change="handleTrialSelectionChange"
        >
          <el-table-column type="selection" width="44" />
          <el-table-column prop="id" label="ID" width="60" />
          <el-table-column prop="studentName" label="学员" width="90" />
          <el-table-column prop="parentName" label="家长" width="90" />
          <el-table-column prop="parentPhone" label="电话" width="120" />
          <el-table-column label="试听课程" min-width="110" show-overflow-tooltip>
            <template #default="{ row }">{{ courseNameOf(row.courseId) }}</template>
          </el-table-column>
          <el-table-column label="期望日期" width="100">
            <template #default="{ row }">{{ row.preferredDate || '-' }}</template>
          </el-table-column>
          <el-table-column label="状态" width="100">
            <template #default="{ row }">
              <el-tag :type="trialStatusTag(row.status)" size="small">{{ trialStatusText(row.status) }}</el-tag>
            </template>
          </el-table-column>
          <el-table-column prop="feedback" label="试听反馈" min-width="130" show-overflow-tooltip />
          <el-table-column label="操作" width="240" fixed="right">
            <template #default="{ row }">
              <div style="display: flex; gap: 4px; white-space: nowrap; align-items: center">
                <template v-if="row.status === 0">
                  <el-button size="small" type="success" @click="openConfirmDialog(row)">确认</el-button>
                  <el-button size="small" type="danger" @click="handleTrialCancel(row)">取消</el-button>
                </template>
                <template v-else-if="row.status === 1">
                  <el-button size="small" type="success" @click="openCheckInDialog(row)">签到</el-button>
                  <el-button size="small" type="warning" @click="handleTrialNoShow(row)">爽约</el-button>
                  <el-button size="small" type="danger" @click="handleTrialCancel(row)">取消</el-button>
                </template>
                <span v-else style="color: #999; font-size: 13px">-</span>
              </div>
            </template>
          </el-table-column>
        </el-table>
        <el-pagination
          style="margin-top: 12px; justify-content: flex-end"
          v-model:current-page="trialPageNum" v-model:page-size="trialPageSize"
          :total="trialTotal" layout="sizes, total, prev, pager, next" :page-sizes="[10, 20, 50, 100]"
          @change="loadTrials"
        />
      </el-tab-pane>
    </el-tabs>

    <!-- 新增/编辑线索弹窗 -->
    <el-dialog :title="editingLead?.id ? '编辑线索' : '新增线索'" v-model="leadDialogVisible" width="440px">
      <el-form :model="leadForm" label-width="80px">
        <el-form-item label="学员姓名" required><el-input v-model="leadForm.studentName" maxlength="50" /></el-form-item>
        <el-form-item label="家长姓名"><el-input v-model="leadForm.parentName" maxlength="50" /></el-form-item>
        <el-form-item label="联系电话" required><el-input v-model="leadForm.parentPhone" maxlength="20" /></el-form-item>
        <el-form-item label="年龄/年级"><el-input v-model="leadForm.ageOrGrade" maxlength="30" /></el-form-item>
        <el-form-item label="意向课程">
          <el-select v-model="leadForm.interestedCourseId" clearable filterable style="width: 100%">
            <el-option v-for="c in courseList" :key="c.id" :label="c.name" :value="c.id" />
          </el-select>
        </el-form-item>
        <el-form-item label="来源渠道">
          <el-select v-model="leadForm.sourceChannel" style="width: 100%">
            <el-option :value="1" label="线上H5" />
            <el-option :value="2" label="老生转介绍" />
            <el-option :value="3" label="自然进店" />
            <el-option :value="4" label="其他" />
          </el-select>
        </el-form-item>
        <el-form-item label="备注"><el-input v-model="leadForm.remark" type="textarea" :rows="2" maxlength="255" /></el-form-item>
      </el-form>
      <template #footer>
        <el-button @click="leadDialogVisible = false">取消</el-button>
        <el-button type="primary" @click="saveLead" :loading="leadSaving">保存</el-button>
      </template>
    </el-dialog>

    <!-- 跟进抽屉：时间线 + 写跟进 -->
    <el-drawer v-model="followUpDrawerVisible" :title="`跟进记录 - ${currentLead?.studentName || ''}`" size="420px">
      <div style="margin-bottom: 16px">
        <el-form label-width="70px" size="small">
          <el-form-item label="方式">
            <el-select v-model="followUpForm.followMethod" style="width: 100%">
              <el-option :value="1" label="电话" />
              <el-option :value="2" label="微信" />
              <el-option :value="3" label="到店" />
              <el-option :value="4" label="其他" />
            </el-select>
          </el-form-item>
          <el-form-item label="内容" required>
            <el-input v-model="followUpForm.content" type="textarea" :rows="3" maxlength="500" placeholder="沟通要点、家长意向…" />
          </el-form-item>
          <el-form-item label="下次跟进">
            <el-date-picker v-model="followUpForm.nextFollowUpAt" type="datetime" value-format="YYYY-MM-DDTHH:mm:ss" style="width: 100%" />
          </el-form-item>
          <el-form-item>
            <el-button type="primary" @click="saveFollowUp" :loading="followUpSaving">保存跟进</el-button>
          </el-form-item>
        </el-form>
      </div>
      <el-divider>跟进时间线</el-divider>
      <div v-if="followUps.length === 0" style="color: #999; font-size: 13px">暂无跟进记录</div>
      <el-timeline v-else>
        <el-timeline-item
          v-for="f in followUps" :key="f.id"
          :timestamp="fmtTime(f.createdAt)" placement="top"
          :type="followMethodTag(f.followMethod)"
        >
          <div style="font-size: 12px; color: #909399">{{ methodText(f.followMethod) }}</div>
          <div style="font-size: 13px">{{ f.content }}</div>
          <div v-if="f.nextFollowUpAt" style="font-size: 12px; color: #E6A23C">下次跟进：{{ fmtTime(f.nextFollowUpAt) }}</div>
        </el-timeline-item>
      </el-timeline>
    </el-drawer>

    <!-- 一键转正弹窗 -->
    <el-dialog title="转正为正式学员" v-model="convertDialogVisible" width="420px">
      <el-descriptions :column="1" border size="small" style="margin-bottom: 12px">
        <el-descriptions-item label="学员">{{ convertTarget?.studentName }}</el-descriptions-item>
        <el-descriptions-item label="联系电话">{{ convertTarget?.parentPhone }}</el-descriptions-item>
        <el-descriptions-item label="意向课程">{{ convertTarget?.courseName || '未设置' }}</el-descriptions-item>
      </el-descriptions>
      <el-form label-width="90px">
        <el-form-item label="家长账号" v-if="parentCandidates.length > 0">
          <el-select v-model="convertForm.parentUserId" clearable filterable style="width: 100%"
            placeholder="该手机号匹配多个家长账号，请选择转正绑定账号">
            <el-option v-for="p in parentCandidates" :key="p.id"
              :label="`${p.realName || p.username}（ID:${p.id}）`" :value="p.id" />
          </el-select>
        </el-form-item>
        <el-form-item label="同步报名">
          <el-switch v-model="convertForm.createEnrollment" />
          <span style="margin-left: 8px; color: #999; font-size: 12px">创建一条待审核报名（需已设置意向课程）</span>
        </el-form-item>
        <el-form-item v-if="convertForm.createEnrollment" label="意向班级">
          <el-select v-model="convertForm.classId" clearable filterable style="width: 100%" placeholder="可选">
            <el-option v-for="c in classOptions" :key="c.id" :label="c.className" :value="c.id" />
          </el-select>
        </el-form-item>
      </el-form>
      <template #footer>
        <el-button @click="convertDialogVisible = false">取消</el-button>
        <el-button type="primary" @click="handleConvert" :loading="converting">确认转正</el-button>
      </template>
    </el-dialog>

    <!-- 确认试听弹窗：可选排课课次 -->
    <el-dialog title="确认试听" v-model="confirmDialogVisible" width="440px">
      <el-descriptions :column="1" border size="small" style="margin-bottom: 12px">
        <el-descriptions-item label="学员">{{ confirmTarget?.studentName }}（{{ confirmTarget?.parentPhone }}）</el-descriptions-item>
        <el-descriptions-item label="期望日期">{{ confirmTarget?.preferredDate || '-' }}</el-descriptions-item>
      </el-descriptions>
      <el-form label-width="90px">
        <el-form-item label="排课课次" required>
          <el-select v-model="confirmScheduleId" filterable style="width: 100%" placeholder="选择确认后的试听课次（必选，仅显示未来待上课次）">
            <el-option v-for="s in scheduleOptions" :key="s.id" :label="scheduleLabel(s)" :value="s.id" />
          </el-select>
        </el-form-item>
      </el-form>
      <el-alert type="info" :closable="false" show-icon title="确认后线索将推进为「已约试听」，并通知提交预约的家长" />
      <template #footer>
        <el-button @click="confirmDialogVisible = false">取消</el-button>
        <el-button type="primary" @click="handleConfirm" :loading="confirming">确认试听</el-button>
      </template>
    </el-dialog>

    <!-- 签到弹窗：试听反馈 -->
    <el-dialog title="试听签到" v-model="checkInDialogVisible" width="420px">
      <el-form label-width="90px">
        <el-form-item label="试听反馈">
          <el-input v-model="checkInFeedback" type="textarea" :rows="3" maxlength="255" placeholder="学员表现、家长意向…" />
        </el-form-item>
      </el-form>
      <template #footer>
        <el-button @click="checkInDialogVisible = false">取消</el-button>
        <el-button type="primary" @click="handleCheckIn" :loading="checkingIn">确认签到</el-button>
      </template>
    </el-dialog>

    <!-- 新增试听预约弹窗 -->
    <el-dialog title="新增试听预约" v-model="trialDialogVisible" width="440px">
      <el-form :model="trialForm" label-width="90px">
        <el-form-item label="关联线索">
          <el-select v-model="trialForm.leadId" clearable filterable style="width: 100%" placeholder="选择潜客线索（可选）">
            <el-option v-for="l in leadOptions" :key="l.id" :label="`${l.studentName}（${l.parentPhone}）`" :value="l.id" />
          </el-select>
        </el-form-item>
        <el-form-item label="学员姓名" required><el-input v-model="trialForm.studentName" maxlength="50" /></el-form-item>
        <el-form-item label="家长姓名"><el-input v-model="trialForm.parentName" maxlength="50" /></el-form-item>
        <el-form-item label="联系电话" required><el-input v-model="trialForm.parentPhone" maxlength="20" /></el-form-item>
        <el-form-item label="试听课程" required>
          <el-select v-model="trialForm.courseId" filterable style="width: 100%">
            <el-option v-for="c in courseList" :key="c.id" :label="c.name" :value="c.id" />
          </el-select>
        </el-form-item>
        <el-form-item label="期望日期">
          <el-date-picker v-model="trialForm.preferredDate" type="date" value-format="YYYY-MM-DD" style="width: 100%" />
        </el-form-item>
      </el-form>
      <template #footer>
        <el-button @click="trialDialogVisible = false">取消</el-button>
        <el-button type="primary" @click="saveTrial" :loading="trialSaving">保存</el-button>
      </template>
    </el-dialog>
  </div>
</template>

<script setup lang="ts">
import { ref, reactive, computed, onMounted, watch } from 'vue'
import { useRoute } from 'vue-router'
import { ElMessage, ElMessageBox } from 'element-plus'
import { leadApi, trialApi, courseApi, scheduleApi, classApi } from '@/api/edu'
import { showError } from '@/utils/error'
import { useAuthStore } from '@/stores/auth'
import BatchActionBar from '@/components/BatchActionBar.vue'
import { useTableSelection } from '@/composables/useTableSelection'
import { exportCsv } from '@/utils/csv'
import type { ClassGroup, Course, LeadFollowUpItem, LeadInfoItem, ScheduleLesson, ScheduleQueryParams, TrialBookingItem } from '@/types'

const activeTab = ref('leads')

// ---- 批量选择（无批量写接口，仅提供选中导出） ----
const canBatch = computed(() => {
  try { return useAuthStore().canWrite('menu:lead-trial') } catch { return false }
})
const {
  selectedRows: selectedLeads,
  selectedCount: selectedLeadCount,
  handleSelectionChange: handleLeadSelectionChange,
  setTableRef: setLeadTableRef,
  clear: clearLeadSelection,
} = useTableSelection<LeadInfoItem>()
const {
  selectedRows: selectedTrials,
  selectedCount: selectedTrialCount,
  handleSelectionChange: handleTrialSelectionChange,
  setTableRef: setTrialTableRef,
  clear: clearTrialSelection,
} = useTableSelection<TrialBookingItem>()

function exportSelectedLeads() {
  if (!canBatch.value) return
  if (selectedLeads.value.length === 0) {
    ElMessage.warning('请先选择要导出的线索')
    return
  }
  exportCsv(`潜客线索_${new Date().toISOString().slice(0, 10)}.csv`, selectedLeads.value, [
    { label: 'ID', value: (r) => r.id },
    { label: '学员', value: (r) => r.studentName },
    { label: '家长', value: (r) => r.parentName },
    { label: '电话', value: (r) => r.parentPhone },
    { label: '意向课程', value: (r) => r.courseName },
    { label: '来源', value: (r) => channelText(r.sourceChannel) },
    { label: '状态', value: (r) => leadStatusText(r.status) },
    { label: '顾问', value: (r) => r.advisorName },
    { label: '下次跟进', value: (r) => fmtTime(r.nextFollowUpAt) },
  ])
  ElMessage.success(`已导出 ${selectedLeads.value.length} 条`)
}

function exportSelectedTrials() {
  if (!canBatch.value) return
  if (selectedTrials.value.length === 0) {
    ElMessage.warning('请先选择要导出的试听预约')
    return
  }
  exportCsv(`试听预约_${new Date().toISOString().slice(0, 10)}.csv`, selectedTrials.value, [
    { label: 'ID', value: (r) => r.id },
    { label: '学员', value: (r) => r.studentName },
    { label: '家长', value: (r) => r.parentName },
    { label: '电话', value: (r) => r.parentPhone },
    { label: '试听课程', value: (r) => courseNameOf(r.courseId) },
    { label: '期望日期', value: (r) => r.preferredDate },
    { label: '状态', value: (r) => trialStatusText(r.status) },
    { label: '试听反馈', value: (r) => r.feedback },
  ])
  ElMessage.success(`已导出 ${selectedTrials.value.length} 条`)
}

// ---- 通用 ----
const courseList = ref<Course[]>([])
const scheduleOptions = ref<ScheduleLesson[]>([])
const leadOptions = ref<LeadInfoItem[]>([])

async function loadCourses() {
  try {
    const res = await courseApi.list({ pageNum: 1, pageSize: 100 })
    courseList.value = res.data.records
  } catch (e) { showError(e, '课程列表加载失败') }
}
function courseNameOf(courseId?: number) {
  if (courseId == null) return '-'
  return courseList.value.find(c => c.id === courseId)?.name || '课程#' + courseId
}

// ==================== 潜客线索 ====================
const leads = ref<LeadInfoItem[]>([])
const leadsLoading = ref(false)
const leadPageNum = ref(1), leadPageSize = ref(10), leadTotal = ref(0)
const leadKeyword = ref(''), leadStatusFilter = ref<number | null>(null)
const leadChannelFilter = ref<number | null>(null), leadCourseFilter = ref<number | null>(null)
const leadFollowUpDue = ref(false)

const leadStatusOptions = [
  { value: 0, label: '新线索' }, { value: 1, label: '跟进中' }, { value: 2, label: '已约试听' },
  { value: 3, label: '已试听' }, { value: 4, label: '已转化' }, { value: 5, label: '已关闭' },
]
function leadStatusText(s?: number) {
  return leadStatusOptions.find(o => o.value === s)?.label || '未知'
}
function leadStatusTag(s?: number) {
  return { 0: 'info', 1: 'warning', 2: 'primary', 3: 'primary', 4: 'success', 5: 'danger' }[s ?? -1] || 'info'
}
function channelText(c?: number) {
  return { 1: '线上H5', 2: '老生转介绍', 3: '自然进店', 4: '其他' }[c ?? 4] || '其他'
}
function fmtTime(t?: string | null) {
  return t ? String(t).replace('T', ' ').slice(0, 16) : ''
}

function searchLeads() {
  leadPageNum.value = 1
  loadLeads()
}

async function loadLeads() {
  leadsLoading.value = true
  try {
    const res = await leadApi.page({
      pageNum: leadPageNum.value, pageSize: leadPageSize.value,
      status: leadStatusFilter.value ?? undefined,
      sourceChannel: leadChannelFilter.value ?? undefined,
      courseId: leadCourseFilter.value ?? undefined,
      keyword: leadKeyword.value || undefined,
      followUpDue: leadFollowUpDue.value || undefined,
    })
    leads.value = res.data.records
    leadTotal.value = res.data.total
    clearLeadSelection()
  } catch (e) { showError(e, '线索加载失败') }
  finally { leadsLoading.value = false }
}
function resetLeadFilters() {
  leadKeyword.value = ''; leadStatusFilter.value = null
  leadChannelFilter.value = null; leadCourseFilter.value = null
  leadFollowUpDue.value = false
  leadPageNum.value = 1; loadLeads()
}

// 新增/编辑线索
const leadDialogVisible = ref(false), leadSaving = ref(false)
const editingLead = ref<LeadInfoItem | null>(null)
const leadForm = reactive<Partial<LeadInfoItem>>({})

function showLeadDialog(row: LeadInfoItem | null) {
  editingLead.value = row
  Object.assign(leadForm, {
    id: row?.id, studentName: row?.studentName || '', parentName: row?.parentName || '',
    parentPhone: row?.parentPhone || '', ageOrGrade: row?.ageOrGrade || '',
    interestedCourseId: row?.interestedCourseId || null,
    sourceChannel: row?.sourceChannel || 3, remark: row?.remark || '',
  })
  leadDialogVisible.value = true
}

async function saveLead() {
  if (!leadForm.studentName?.trim()) { ElMessage.warning('请填写学员姓名'); return }
  if (!leadForm.parentPhone?.trim()) { ElMessage.warning('请填写联系电话'); return }
  leadSaving.value = true
  try {
    if (editingLead.value?.id) {
      await leadApi.update(editingLead.value.id, leadForm)
    } else {
      await leadApi.create(leadForm)
    }
    ElMessage.success('保存成功')
    leadDialogVisible.value = false
    loadLeads()
  } catch (e) { showError(e, '保存失败') }
  finally { leadSaving.value = false }
}

// 跟进抽屉
const followUpDrawerVisible = ref(false)
const currentLead = ref<LeadInfoItem | null>(null)
const followUps = ref<LeadFollowUpItem[]>([])
const followUpForm = reactive<{ followMethod: number; content: string; nextFollowUpAt: string }>(
  { followMethod: 1, content: '', nextFollowUpAt: '' })
const followUpSaving = ref(false)

function openFollowUpDrawer(row: LeadInfoItem) {
  currentLead.value = row
  followUpForm.followMethod = 1
  followUpForm.content = ''
  followUpForm.nextFollowUpAt = ''
  followUpDrawerVisible.value = true
  loadFollowUps(row.id!)
}

async function loadFollowUps(leadId: number) {
  try {
    const res = await leadApi.followUps(leadId)
    followUps.value = res.data || []
  } catch (e) { showError(e, '跟进记录加载失败') }
}

async function saveFollowUp() {
  if (!followUpForm.content.trim()) { ElMessage.warning('请填写跟进内容'); return }
  followUpSaving.value = true
  try {
    await leadApi.addFollowUp(currentLead.value!.id!, {
      followMethod: followUpForm.followMethod,
      content: followUpForm.content.trim(),
      nextFollowUpAt: followUpForm.nextFollowUpAt || undefined,
    })
    ElMessage.success('跟进已记录')
    followUpForm.content = ''
    followUpForm.nextFollowUpAt = ''
    loadFollowUps(currentLead.value!.id!)
    loadLeads()
  } catch (e) { showError(e, '跟进保存失败') }
  finally { followUpSaving.value = false }
}

function methodText(m?: number) {
  return { 1: '电话', 2: '微信', 3: '到店', 4: '其他' }[m ?? 4] || '其他'
}
function followMethodTag(m?: number) {
  return { 1: 'primary', 2: 'success', 3: 'warning', 4: 'info' }[m ?? 4] || 'info'
}

// 一键转正
const convertDialogVisible = ref(false), converting = ref(false)
const convertTarget = ref<LeadInfoItem | null>(null)
const convertForm = reactive<{ createEnrollment: boolean; classId: number | null; parentUserId: number | null }>(
  { createEnrollment: false, classId: null, parentUserId: null })
const parentCandidates = ref<Array<{ id: number; username: string; realName?: string; phone?: string }>>([])
const classOptions = ref<ClassGroup[]>([])

function showConvertDialog(row: LeadInfoItem) {
  convertTarget.value = row
  convertForm.createEnrollment = false
  convertForm.classId = null
  convertForm.parentUserId = null
  parentCandidates.value = []
  if (row.parentPhone) {
    leadApi.parentCandidates(row.parentPhone).then(res => {
      // 多个同名家长账号时显示选择器，避免后端 409 无法从界面完成转正
      parentCandidates.value = res.data || []
    }).catch(() => { parentCandidates.value = [] })
  }
  if (classOptions.value.length === 0) {
    classApi.list({ pageSize: 100 }).then(res => {
      classOptions.value = res.data.records
    }).catch(() => {})
  }
  convertDialogVisible.value = true
}

async function handleConvert() {
  const target = convertTarget.value
  if (!target?.id) return
  if (convertForm.createEnrollment && !target.interestedCourseId) {
    ElMessage.warning('该线索未设置意向课程，无法同步创建报名')
    return
  }
  converting.value = true
  try {
    const res = await leadApi.convert(target.id, {
      createEnrollment: convertForm.createEnrollment,
      classId: convertForm.classId ?? undefined,
      parentUserId: convertForm.parentUserId ?? undefined,
    })
    ElMessage.success({
      message:
        `转正成功：学员ID ${res.data.studentId}` +
        (res.data.enrollmentId ? `，报名ID ${res.data.enrollmentId}（待审核）` : '') +
        (res.data.parentInitialPassword
          ? `；家长初始密码：${res.data.parentInitialPassword}（仅本次展示，请转告家长并提示首次登录修改）`
          : ''),
      duration: res.data.parentInitialPassword ? 10000 : 3000,
    })
    convertDialogVisible.value = false
    loadLeads()
  } catch (e) { showError(e, '转正失败') }
  finally { converting.value = false }
}

async function handleCloseLead(row: LeadInfoItem) {
  try {
    await ElMessageBox.confirm(`确认关闭线索「${row.studentName}」？关闭后不可再转正。`, '关闭线索', { type: 'warning' })
  } catch { return /* canceled */ }
  try {
    await leadApi.close(row.id!)
    ElMessage.success('线索已关闭')
    loadLeads()
  } catch (e) { showError(e, '关闭失败') }
}

// ==================== 试听预约 ====================
const trials = ref<TrialBookingItem[]>([])
const trialsLoading = ref(false)
const trialPageNum = ref(1), trialPageSize = ref(10), trialTotal = ref(0)
const trialKeyword = ref(''), trialStatusFilter = ref<number | null>(null)
const trialCourseFilter = ref<number | null>(null)

// 待办工作台跳转 ?tab=trial&status=0：直达试听页签并预置待确认筛选
const route = useRoute()
if (route?.query?.tab === 'trial') {
  activeTab.value = 'trial'
  trialStatusFilter.value = route.query.status !== undefined && route.query.status !== ''
    ? Number(route.query.status) : 0
}
// 到期回访待办：?tab=leads&followUpDue=1
if (route?.query?.tab === 'leads') {
  activeTab.value = 'leads'
  if (route.query.followUpDue === '1') {
    leadFollowUpDue.value = true
  }
}

function trialStatusText(s?: number) {
  return { 0: '待确认', 1: '已确认', 2: '已到店试听', 3: '爽约', 4: '已取消' }[s ?? -1] || '未知'
}
function trialStatusTag(s?: number) {
  return { 0: 'warning', 1: 'primary', 2: 'success', 3: 'danger', 4: 'info' }[s ?? -1] || 'info'
}

function searchTrials() {
  trialPageNum.value = 1
  loadTrials()
}

async function loadTrials() {
  trialsLoading.value = true
  try {
    const res = await trialApi.page({
      pageNum: trialPageNum.value, pageSize: trialPageSize.value,
      status: trialStatusFilter.value ?? undefined,
      courseId: trialCourseFilter.value ?? undefined,
      keyword: trialKeyword.value || undefined,
    })
    trials.value = res.data.records
    trialTotal.value = res.data.total
    clearTrialSelection()
  } catch (e) { showError(e, '试听预约加载失败') }
  finally { trialsLoading.value = false }
}

// 确认试听
const confirmDialogVisible = ref(false), confirming = ref(false)
const confirmTarget = ref<TrialBookingItem | null>(null)
const confirmScheduleId = ref<number | null>(null)

function scheduleLabel(s: ScheduleLesson) {
  return `${s.lessonDate} ${String(s.startTime).slice(0, 5)}-${String(s.endTime).slice(0, 5)}`
}

function localTodayStr() {
  const d = new Date()
  const m = String(d.getMonth() + 1).padStart(2, '0')
  const day = String(d.getDate()).padStart(2, '0')
  return `${d.getFullYear()}-${m}-${day}`
}

function openConfirmDialog(row: TrialBookingItem) {
  confirmTarget.value = row
  confirmScheduleId.value = null
  // 拉取该课程未来的待上课次供选择（仅保留今天及以后，避免选到过期课次 409）
  scheduleOptions.value = []
  const today = localTodayStr()
  const params: ScheduleQueryParams = { pageNum: 1, pageSize: 50, status: 1 }
  if (row.courseId) params.courseId = row.courseId
  scheduleApi.list(params)
    .then(res => {
      scheduleOptions.value = res.data.records
        .filter(s => s.status === 1 && !!s.lessonDate && s.lessonDate >= today)
        .sort((a, b) => `${a.lessonDate} ${a.startTime}`.localeCompare(`${b.lessonDate} ${b.startTime}`))
    })
    .catch(() => {})
  confirmDialogVisible.value = true
}

async function handleConfirm() {
  if (!confirmTarget.value?.id) return
  if (!confirmScheduleId.value) { ElMessage.warning('请选择试听课次'); return }
  confirming.value = true
  try {
    await trialApi.confirm(confirmTarget.value.id, confirmScheduleId.value)
    ElMessage.success('已确认试听')
    confirmDialogVisible.value = false
    loadTrials()
  } catch (e) { showError(e, '确认失败') }
  finally { confirming.value = false }
}

// 签到
const checkInDialogVisible = ref(false), checkingIn = ref(false)
const checkInTarget = ref<TrialBookingItem | null>(null)
const checkInFeedback = ref('')

function openCheckInDialog(row: TrialBookingItem) {
  checkInTarget.value = row
  checkInFeedback.value = ''
  checkInDialogVisible.value = true
}

async function handleCheckIn() {
  if (!checkInTarget.value?.id) return
  checkingIn.value = true
  try {
    await trialApi.checkIn(checkInTarget.value.id, checkInFeedback.value || undefined)
    ElMessage.success('已签到，试听完成')
    checkInDialogVisible.value = false
    loadTrials()
  } catch (e) { showError(e, '签到失败') }
  finally { checkingIn.value = false }
}

async function handleTrialNoShow(row: TrialBookingItem) {
  try {
    await ElMessageBox.confirm(`确认将「${row.studentName}」标记为爽约？`, '标记爽约', { type: 'warning' })
  } catch { return /* canceled */ }
  try {
    await trialApi.noShow(row.id!)
    ElMessage.success('已标记爽约')
    loadTrials()
  } catch (e) { showError(e, '操作失败') }
}

async function handleTrialCancel(row: TrialBookingItem) {
  try {
    await ElMessageBox.confirm('确认取消该试听预约？将通知提交预约的家长。', '取消预约', { type: 'warning' })
  } catch { return /* canceled */ }
  try {
    await trialApi.cancel(row.id!)
    ElMessage.success('已取消并通知家长')
    loadTrials()
  } catch (e) { showError(e, '操作失败') }
}

// 新增试听预约
const trialDialogVisible = ref(false), trialSaving = ref(false)
const trialForm = reactive<Partial<TrialBookingItem>>({})

function showTrialDialog() {
  Object.assign(trialForm, { leadId: null, studentName: '', parentName: '', parentPhone: '', courseId: null, preferredDate: '' })
  if (leadOptions.value.length === 0) {
    leadApi.page({ pageNum: 1, pageSize: 100 })
      .then(res => { leadOptions.value = res.data.records }).catch(() => {})
  }
  trialDialogVisible.value = true
}

async function saveTrial() {
  if (!trialForm.studentName?.trim()) { ElMessage.warning('请填写学员姓名'); return }
  if (!trialForm.parentPhone?.trim()) { ElMessage.warning('请填写联系电话'); return }
  if (!trialForm.courseId) { ElMessage.warning('请选择试听课程'); return }
  trialSaving.value = true
  try {
    await trialApi.create(trialForm)
    ElMessage.success('预约已创建（待确认）')
    trialDialogVisible.value = false
    loadTrials()
  } catch (e) { showError(e, '保存失败') }
  finally { trialSaving.value = false }
}

// 首次切到试听页签时加载
watch(activeTab, (tab) => {
  if (tab === 'trial' && trialTotal.value === 0 && trials.value.length === 0) loadTrials()
})

onMounted(() => {
  loadCourses()
  // 首页待办直达 ?tab=trial&status=0 时默认页签即试听，需直接加载试听列表
  if (activeTab.value === 'trial') loadTrials()
  else loadLeads()
})
</script>
