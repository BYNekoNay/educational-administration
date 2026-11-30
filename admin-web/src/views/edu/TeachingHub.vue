<template>
  <div>
    <div class="page-header"><h3>教学成果中心</h3></div>
    <el-tabs v-model="activeTab">
      <el-tab-pane label="作业巡检" name="homeworks">
        <div class="filter-bar">
          <el-select v-model="homeworkFilter.classId" placeholder="全部班级" clearable filterable style="width:160px" @change="searchHomeworks">
            <el-option v-for="c in classOptions" :key="c.id" :label="c.className" :value="c.id" />
          </el-select>
          <el-select v-model="homeworkFilter.teacherId" placeholder="全部教师" clearable filterable style="width:150px" @change="searchHomeworks">
            <el-option v-for="t in teacherOptions" :key="t.id" :label="t.realName || t.username" :value="t.id" />
          </el-select>
          <el-input v-model="homeworkFilter.keyword" placeholder="搜索作业内容" clearable style="width:200px" @keyup.enter="searchHomeworks" />
          <el-button type="primary" @click="searchHomeworks">查询</el-button>
          <el-button @click="resetHomeworkFilter">重置</el-button>
        </div>
        <el-table :data="homeworks" v-loading="homeworkLoading" border stripe>
          <el-table-column prop="className" label="班级" min-width="120" />
          <el-table-column prop="courseName" label="课程" min-width="110" />
          <el-table-column prop="teacherName" label="教师" width="100" />
          <el-table-column prop="content" label="作业内容" min-width="180" show-overflow-tooltip />
          <el-table-column label="应交/已交" width="110" align="center">
            <template #default="{ row }">{{ row.expectedCount }} / {{ row.submittedCount }}</template>
          </el-table-column>
          <el-table-column prop="pendingReviewCount" label="待批改" width="80" align="center" />
          <el-table-column prop="reviewedCount" label="已批改" width="80" align="center" />
          <el-table-column label="提交率" width="90" align="center">
            <template #default="{ row }">{{ row.submitRate }}%</template>
          </el-table-column>
          <el-table-column label="操作" width="110" fixed="right">
            <template #default="{ row }">
              <el-button size="small" type="primary" @click="openSubmissions(row)">提交明细</el-button>
            </template>
          </el-table-column>
        </el-table>
        <el-pagination style="margin-top:16px;justify-content:flex-end" v-model:current-page="homeworkPageNum" v-model:page-size="homeworkPageSize" :total="homeworkTotal" layout="sizes, total, prev, pager, next" :page-sizes="[10,20,50]" @change="loadHomeworks" />
      </el-tab-pane>

      <el-tab-pane label="课堂瞬间监管" name="moments">
        <div class="filter-bar">
          <el-select v-model="momentFilter.status" placeholder="全部状态" clearable style="width:130px" @change="searchMoments">
            <el-option :value="1" label="正常" />
            <el-option :value="2" label="已隐藏" />
          </el-select>
          <el-select v-model="momentFilter.classId" placeholder="全部班级" clearable filterable style="width:160px" @change="searchMoments">
            <el-option v-for="c in classOptions" :key="c.id" :label="c.className" :value="c.id" />
          </el-select>
          <el-select v-model="momentFilter.teacherId" placeholder="全部教师" clearable filterable style="width:150px" @change="searchMoments">
            <el-option v-for="t in teacherOptions" :key="t.id" :label="t.realName || t.username" :value="t.id" />
          </el-select>
          <el-button type="primary" @click="searchMoments">查询</el-button>
        </div>
        <el-table :data="moments" v-loading="momentLoading" border stripe>
          <el-table-column prop="className" label="班级" width="120" />
          <el-table-column prop="teacherName" label="教师" width="100" />
          <el-table-column prop="content" label="内容" min-width="200" show-overflow-tooltip />
          <el-table-column label="图片" min-width="180">
            <template #default="{ row }">
              <div class="moment-images">
                <el-image v-for="(img, idx) in parseImages(row.imageUrls)" :key="idx" :src="img" :preview-src-list="parseImages(row.imageUrls)" fit="cover" class="moment-img" />
              </div>
            </template>
          </el-table-column>
          <el-table-column label="状态" width="90">
            <template #default="{ row }">
              <el-tag :type="row.status === 1 ? 'success' : 'info'">{{ row.status === 1 ? '正常' : '已隐藏' }}</el-tag>
            </template>
          </el-table-column>
          <el-table-column label="操作" width="100" fixed="right">
            <template #default="{ row }">
              <el-button v-if="row.status === 1" size="small" type="danger" @click="hideMoment(row)">下架</el-button>
            </template>
          </el-table-column>
        </el-table>
        <el-pagination style="margin-top:16px;justify-content:flex-end" v-model:current-page="momentPageNum" v-model:page-size="momentPageSize" :total="momentTotal" layout="sizes, total, prev, pager, next" :page-sizes="[10,20,50]" @change="loadMoments" />
      </el-tab-pane>

      <el-tab-pane label="成长报告监管" name="reports">
        <div class="filter-bar">
          <el-select v-model="reportFilter.status" placeholder="全部状态" clearable style="width:130px" @change="searchReports">
            <el-option :value="1" label="草稿" />
            <el-option :value="2" label="已发布" />
          </el-select>
          <el-select v-model="reportFilter.periodType" placeholder="全部周期" clearable style="width:130px" @change="searchReports">
            <el-option :value="1" label="月度" />
            <el-option :value="2" label="学期" />
          </el-select>
          <el-input v-model="reportFilter.keyword" placeholder="搜索学员姓名" clearable style="width:200px" @keyup.enter="searchReports" />
          <el-button type="primary" @click="searchReports">查询</el-button>
        </div>
        <el-table :data="reports" v-loading="reportLoading" border stripe>
          <el-table-column prop="studentName" label="学员" width="110" />
          <el-table-column label="周期" min-width="180">
            <template #default="{ row }">
              {{ row.periodType === 2 ? `${row.periodStart} ~ ${row.periodEnd || ''} 学期` : (row.periodStart || '') }}
            </template>
          </el-table-column>
          <el-table-column label="状态" width="90">
            <template #default="{ row }">
              <el-tag :type="row.status === 2 ? 'success' : 'warning'">{{ row.status === 2 ? '已发布' : '草稿' }}</el-tag>
            </template>
          </el-table-column>
          <el-table-column prop="version" label="版本" width="70" align="center" />
          <el-table-column prop="publishedAt" label="发布时间" width="160" />
          <el-table-column prop="teacherComment" label="教师总评" min-width="220" show-overflow-tooltip />
        </el-table>
        <el-pagination style="margin-top:16px;justify-content:flex-end" v-model:current-page="reportPageNum" v-model:page-size="reportPageSize" :total="reportTotal" layout="sizes, total, prev, pager, next" :page-sizes="[10,20,50]" @change="loadReports" />
      </el-tab-pane>
    </el-tabs>

    <el-dialog title="作业提交明细" v-model="submissionVisible" width="760px">
      <el-table :data="submissions" v-loading="submissionLoading" border stripe size="small">
        <el-table-column prop="studentName" label="学员" width="120" />
        <el-table-column label="状态" width="110">
          <template #default="{ row }">
            <el-tag :type="row.status === 2 ? 'success' : row.status === 1 ? 'warning' : 'info'">
              {{ row.status === 2 ? '已批改' : row.status === 1 ? '待批改' : '未提交' }}
            </el-tag>
          </template>
        </el-table-column>
        <el-table-column prop="score" label="得分/等级" width="100" />
        <el-table-column prop="teacherComment" label="批改评语" min-width="200" show-overflow-tooltip />
        <el-table-column prop="submittedAt" label="提交时间" width="160" />
      </el-table>
    </el-dialog>
  </div>
</template>

<script setup lang="ts">
import { ref, reactive, onMounted } from 'vue'
import { ElMessage, ElMessageBox } from 'element-plus'
import { teachingHubApi, classApi, teacherApi } from '@/api/edu'
import { showError } from '@/utils/error'
import type { ClassGroup, TeacherInfo, TeachingGrowthReportRow, TeachingHomeworkRow, TeachingMomentRow } from '@/types'

const activeTab = ref('homeworks')

const classOptions = ref<ClassGroup[]>([])
const teacherOptions = ref<TeacherInfo[]>([])

const homeworks = ref<TeachingHomeworkRow[]>([])
const homeworkLoading = ref(false)
const homeworkPageNum = ref(1), homeworkPageSize = ref(10), homeworkTotal = ref(0)
const homeworkFilter = reactive<{ classId: number | null; teacherId: number | null; keyword: string }>({ classId: null, teacherId: null, keyword: '' })

const moments = ref<TeachingMomentRow[]>([])
const momentLoading = ref(false)
const momentPageNum = ref(1), momentPageSize = ref(10), momentTotal = ref(0)
const momentFilter = reactive<{ status: number | null; classId: number | null; teacherId: number | null }>({ status: null, classId: null, teacherId: null })

const reports = ref<TeachingGrowthReportRow[]>([])
const reportLoading = ref(false)
const reportPageNum = ref(1), reportPageSize = ref(10), reportTotal = ref(0)
const reportFilter = reactive<{ status: number | null; periodType: number | null; keyword: string }>({ status: null, periodType: null, keyword: '' })

const submissionVisible = ref(false), submissionLoading = ref(false)
const submissions = ref<Array<Record<string, any>>>([])

async function loadOptions() {
  try {
    const [cRes, tRes] = await Promise.all([
      classApi.list({ pageNum: 1, pageSize: 200 }),
      teacherApi.list(),
    ])
    classOptions.value = cRes.data?.records || []
    teacherOptions.value = tRes.data || []
  } catch (e) { /* 选项失败不阻塞主表 */ }
}

async function loadHomeworks() {
  homeworkLoading.value = true
  try {
    const r = await teachingHubApi.homeworks({
      pageNum: homeworkPageNum.value, pageSize: homeworkPageSize.value,
      classId: homeworkFilter.classId ?? undefined,
      teacherId: homeworkFilter.teacherId ?? undefined,
      keyword: homeworkFilter.keyword || undefined,
    })
    homeworks.value = r.data?.records || []
    homeworkTotal.value = r.data?.total || 0
  } catch (e) { showError(e, '作业巡检加载失败') } finally { homeworkLoading.value = false }
}
function searchHomeworks() { homeworkPageNum.value = 1; loadHomeworks() }
function resetHomeworkFilter() { homeworkFilter.classId = null; homeworkFilter.teacherId = null; homeworkFilter.keyword = ''; searchHomeworks() }

async function openSubmissions(row: TeachingHomeworkRow) {
  submissionVisible.value = true
  submissionLoading.value = true
  submissions.value = []
  try {
    const r = await teachingHubApi.submissions(row.id!)
    submissions.value = r.data || []
  } catch (e) { showError(e, '提交明细加载失败') } finally { submissionLoading.value = false }
}

async function loadMoments() {
  momentLoading.value = true
  try {
    const r = await teachingHubApi.moments({
      pageNum: momentPageNum.value, pageSize: momentPageSize.value,
      status: momentFilter.status ?? undefined,
      classId: momentFilter.classId ?? undefined,
      teacherId: momentFilter.teacherId ?? undefined,
    })
    moments.value = r.data?.records || []
    momentTotal.value = r.data?.total || 0
  } catch (e) { showError(e, '课堂瞬间加载失败') } finally { momentLoading.value = false }
}
function searchMoments() { momentPageNum.value = 1; loadMoments() }
function parseImages(raw?: string | null): string[] {
  if (!raw) return []
  try { const arr = JSON.parse(raw); return Array.isArray(arr) ? arr : [] } catch { return [] }
}
async function hideMoment(row: TeachingMomentRow) {
  try { await ElMessageBox.confirm('确定下架该课堂瞬间？家长端将不再可见。', '提示', { type: 'warning' }) } catch { return }
  try {
    await teachingHubApi.hideMoment(row.id!)
    ElMessage.success('已下架')
    loadMoments()
  } catch (e) { showError(e, '下架失败') }
}

async function loadReports() {
  reportLoading.value = true
  try {
    const r = await teachingHubApi.growthReports({
      pageNum: reportPageNum.value, pageSize: reportPageSize.value,
      status: reportFilter.status ?? undefined,
      periodType: reportFilter.periodType ?? undefined,
      keyword: reportFilter.keyword || undefined,
    })
    reports.value = r.data?.records || []
    reportTotal.value = r.data?.total || 0
  } catch (e) { showError(e, '成长报告加载失败') } finally { reportLoading.value = false }
}
function searchReports() { reportPageNum.value = 1; loadReports() }

onMounted(() => { loadOptions(); loadHomeworks(); loadMoments(); loadReports() })
</script>

<style scoped>
.filter-bar { display: flex; gap: 8px; flex-wrap: wrap; margin-bottom: 12px; }
.moment-images { display: flex; gap: 4px; flex-wrap: wrap; }
.moment-img { width: 40px; height: 40px; border-radius: 4px; }
</style>
