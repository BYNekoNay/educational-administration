<template>
  <view class="page-wrap">
    <text class="page-title">请假审批</text>
    <text class="page-sub">本班学员请假处理</text>

    <!-- 筛选：状态 + 请假日期区间（后端未提供类型字段，故不做类型筛选） -->
    <view class="filter-card">
      <view class="filter-row">
        <picker mode="selector" :range="statusOptions" :value="statusIndex" @change="onStatusChange">
          <view class="filter-field">状态：{{ statusOptions[statusIndex] }}</view>
        </picker>
      </view>
      <view class="filter-row">
        <picker mode="date" :value="dateFrom" @change="e => { dateFrom = e.detail.value; resetPage() }">
          <view class="filter-field">{{ dateFrom || '开始日期' }}</view>
        </picker>
        <text class="date-sep">至</text>
        <picker mode="date" :value="dateTo" @change="e => { dateTo = e.detail.value; resetPage() }">
          <view class="filter-field">{{ dateTo || '结束日期' }}</view>
        </picker>
      </view>
      <view class="filter-footer">
        <text class="filter-count">筛选结果 {{ filteredRequests.length }} 条</text>
        <text class="filter-reset" @click="resetFilters">重置</text>
      </view>
    </view>

    <view v-if="loading" class="empty-state"><text>加载中...</text></view>
    <view v-else-if="filteredRequests.length === 0" class="empty-state">
      <text>暂无请假申请</text>
      <text class="empty-tip">本班学员提交请假后会出现在这里</text>
    </view>

    <view v-else class="cell-group">
      <view
        v-for="item in visibleRequests"
        :key="item.id"
        class="cell record-cell"
        :class="{ 'record-done': !canAudit(item.status) }"
      >
        <view class="cell-body">
          <view class="record-header">
            <view class="record-student">
              <text class="record-name">{{ item.studentName || '学员' }}</text>
              <text class="record-date">{{ item.lessonDate }}</text>
            </view>
            <text class="tag" :class="statusClass(item.status)">{{ statusText(item.status) }}</text>
          </view>

          <text class="record-reason">{{ item.reason || '未填写请假原因' }}</text>

          <text v-if="item.auditRemark" class="record-remark">审批备注：{{ item.auditRemark }}</text>

          <view v-if="canAudit(item.status)" class="record-actions">
            <button class="btn-approve" :disabled="auditingId === item.id" @click="handleAudit(item, 2)">通过</button>
            <button class="btn-reject" :disabled="auditingId === item.id" @click="openReject(item)">驳回</button>
          </view>
          <view v-else-if="Number(item.status) === 2" class="record-actions">
            <button class="btn-revoke" :disabled="revokeSubmitting" @click="openRevoke(item)">撤销审批</button>
          </view>
        </view>
      </view>
    </view>

    <view v-if="hasMore" class="list-end" @click="loadMoreRequests">
      <text>上拉加载更多</text>
    </view>
    <view v-else-if="filteredRequests.length > 0" class="list-end">
      <text>没有更多了</text>
    </view>

    <!-- 撤销审批备注弹窗 -->
    <view v-if="revokeTarget" class="dialog-mask" @click="closeRevoke">
      <view class="dialog" @click.stop>
        <text class="dialog-title">撤销请假审批</text>
        <text class="dialog-sub">学员：{{ revokeTarget.studentName }} · {{ revokeTarget.lessonDate }}</text>
        <text class="dialog-sub">撤销后考勤恢复为未录，并扣回审批时回冲的课时。</text>
        <textarea
          class="wx-textarea"
          v-model="revokeReason"
          placeholder="请输入撤销原因（必填，≤200字）"
          :maxlength="200"
        />
        <view class="dialog-footer">
          <button class="dialog-btn" @click="closeRevoke">取消</button>
          <button class="dialog-btn dialog-btn-danger" :disabled="revokeSubmitting" @click="submitRevoke">确认撤销</button>
        </view>
      </view>
    </view>

    <!-- 驳回备注弹窗 -->
    <view v-if="rejectTarget" class="dialog-mask" @click="closeReject">
      <view class="dialog" @click.stop>
        <text class="dialog-title">驳回请假</text>
        <text class="dialog-sub">学员：{{ rejectTarget.studentName }} · {{ rejectTarget.lessonDate }}</text>
        <textarea
          class="wx-textarea"
          v-model="rejectRemark"
          placeholder="请输入驳回原因（≤200字）"
          :maxlength="200"
        />
        <view class="dialog-footer">
          <button class="dialog-btn" @click="closeReject">取消</button>
          <button class="dialog-btn dialog-btn-danger" :disabled="rejectSubmitting" @click="submitReject">确认驳回</button>
        </view>
      </view>
    </view>
  </view>
</template>

<script setup>
import { computed, ref } from 'vue'
import { onShow, onReachBottom } from '@dcloudio/uni-app'
import { api } from '@/utils/request'
import { getErrorMessage } from '@/utils/error'
import { fetchAllPages } from '@/utils/pagination'
import { canAudit, leaveStatusClass, leaveStatusText } from '@/utils/leave-status'

const PAGE_SIZE = 20
const auditingId = ref(null)

// 后端 /teacher/leave-requests 不支持状态/日期参数，先逐页拉全再本地筛选，
// 展示层仍按 20 条一页增量渲染，避免筛选后结果被分页截断。
const allRequests = ref([])
const loading = ref(false)
const loadedCount = ref(PAGE_SIZE)

const statusOptions = ['全部状态', '待审核', '已通过', '已驳回', '已撤回', '已失效']
const statusValues = [null, 1, 2, 3, 4, 5]
const statusIndex = ref(0)
const dateFrom = ref('')
const dateTo = ref('')

const filteredRequests = computed(() => {
  const status = statusValues[statusIndex.value]
  return allRequests.value.filter(item => {
    if (status != null && Number(item.status) !== status) return false
    const date = item.lessonDate ? String(item.lessonDate).slice(0, 10) : ''
    if (dateFrom.value && (!date || date < dateFrom.value)) return false
    if (dateTo.value && (!date || date > dateTo.value)) return false
    return true
  })
})
const visibleRequests = computed(() => filteredRequests.value.slice(0, loadedCount.value))
const hasMore = computed(() => loadedCount.value < filteredRequests.value.length)

const rejectTarget = ref(null)
const rejectRemark = ref('')
const rejectSubmitting = ref(false)

// 撤销审批
const revokeTarget = ref(null)
const revokeReason = ref('')
const revokeSubmitting = ref(false)

function openRevoke(item) {
  if (Number(item.status) !== 2) return
  revokeTarget.value = item
  revokeReason.value = ''
}

function closeRevoke() {
  if (revokeSubmitting.value) return
  revokeTarget.value = null
  revokeReason.value = ''
}

async function submitRevoke() {
  // 入口防重：按钮 :disabled 要等下一帧才生效，快速双击仍会进两次
  if (revokeSubmitting.value) return
  const target = revokeTarget.value
  if (!target) return
  if (!revokeReason.value.trim()) {
    uni.showToast({ title: '请输入撤销原因', icon: 'none' })
    return
  }
  revokeSubmitting.value = true
  try {
    const res = await api({
      url: `/api/teacher/leave-requests/${target.id}/revoke`,
      method: 'PUT',
      data: { reason: revokeReason.value.trim() },
    })
    const updated = res.data || {}
    target.status = updated.status != null ? updated.status : 1
    target.auditRemark = updated.auditRemark || ''
    uni.showToast({ title: '已撤销审批', icon: 'success' })
    revokeTarget.value = null
    revokeReason.value = ''
  } catch (e) {
    if (!e || !e._handled) uni.showToast({ title: getErrorMessage(e, '撤销失败'), icon: 'none' })
  } finally {
    revokeSubmitting.value = false
  }
}

function statusText(s) { return leaveStatusText(s) }
function statusClass(s) { return leaveStatusClass(s) }

function resetPage() {
  loadedCount.value = PAGE_SIZE
}

function onStatusChange(e) {
  statusIndex.value = Number(e.detail.value)
  resetPage()
}

function resetFilters() {
  statusIndex.value = 0
  dateFrom.value = ''
  dateTo.value = ''
  resetPage()
}

// 请求序号：onShow 与筛选变更可能并发触发整页拉取，慢响应不得覆盖较新的结果
let fetchSeq = 0

async function fetchRequests() {
  const seq = ++fetchSeq
  loading.value = true
  try {
    const rows = await fetchAllPages(async ({ pageNum, pageSize }) => {
      const res = await api({ url: `/api/teacher/leave-requests?pageNum=${pageNum}&pageSize=${pageSize}` })
      return res.data || { records: [], total: 0 }
    })
    if (seq !== fetchSeq) return
    allRequests.value = rows
    resetPage()
  } catch (e) {
    // 业务/HTTP 错误 api() 已弹 toast（_handled），此处仅兜底未处理异常
    if (!e || !e._handled) uni.showToast({ title: getErrorMessage(e, '加载失败'), icon: 'none' })
  } finally {
    if (seq === fetchSeq) loading.value = false
  }
}

async function loadMoreRequests() {
  if (!hasMore.value) return
  loadedCount.value += PAGE_SIZE
}

function openReject(item) {
  if (!canAudit(item.status)) return
  rejectTarget.value = item
  rejectRemark.value = ''
}

function closeReject() {
  if (rejectSubmitting.value) return
  rejectTarget.value = null
  rejectRemark.value = ''
}

async function submitReject() {
  if (rejectSubmitting.value) return
  const target = rejectTarget.value
  if (!target) return
  if (!rejectRemark.value.trim()) {
    uni.showToast({ title: '请输入驳回原因', icon: 'none' })
    return
  }
  rejectSubmitting.value = true
  try {
    const res = await api({
      url: `/api/teacher/leave-requests/${target.id}/audit`,
      method: 'PUT',
      data: { status: 3, remark: rejectRemark.value.trim() },
    })
    const updated = res.data || {}
    // 局部更新列表项状态，无需整页刷新
    target.status = updated.status != null ? updated.status : 3
    if (updated.auditRemark != null) target.auditRemark = updated.auditRemark
    uni.showToast({ title: '已驳回', icon: 'success' })
    rejectTarget.value = null
    rejectRemark.value = ''
  } catch (e) {
    // 409 已处理等错误 api() 已弹 toast（_handled）
    if (!e || !e._handled) uni.showToast({ title: getErrorMessage(e, '操作失败'), icon: 'none' })
  } finally {
    rejectSubmitting.value = false
  }
}

async function handleAudit(item, status) {
  if (auditingId.value) return
  if (!canAudit(item.status)) return
  auditingId.value = item.id
  try {
    const res = await api({
      url: `/api/teacher/leave-requests/${item.id}/audit`,
      method: 'PUT',
      data: { status, remark: status === 2 ? '同意' : '' },
    })
    const updated = res.data || {}
    item.status = updated.status != null ? updated.status : status
    if (updated.auditRemark != null) item.auditRemark = updated.auditRemark
    uni.showToast({ title: status === 2 ? '已通过' : '已驳回', icon: 'success' })
  } catch (e) {
    if (!e || !e._handled) uni.showToast({ title: getErrorMessage(e, '操作失败'), icon: 'none' })
  } finally {
    auditingId.value = null
  }
}

// tab 外来回导航时刷新最新待办
onShow(() => { fetchRequests() })
onReachBottom(loadMoreRequests)
</script>

<style scoped>
@import '@/styles/content.css';

.filter-card {
  margin: 0 24rpx 20rpx;
  padding: 20rpx 24rpx;
  background: #FFF;
  border-radius: 20rpx;
  box-shadow: 0 4rpx 16rpx rgba(14, 116, 144, 0.06);
}
.filter-row {
  display: flex;
  align-items: center;
  gap: 12rpx;
  margin-bottom: 12rpx;
}
.filter-field {
  padding: 14rpx 20rpx;
  background: #F7F5F2;
  border-radius: 10rpx;
  font-size: 24rpx;
  color: #2D2A26;
  min-width: 200rpx;
}
.date-sep { font-size: 24rpx; color: #8C7E74; }
.filter-footer {
  display: flex;
  justify-content: space-between;
  align-items: center;
}
.filter-count { font-size: 24rpx; color: #0E7490; }
.filter-reset { font-size: 24rpx; color: #8C7E74; padding: 4rpx 12rpx; }

.record-cell {
  min-height: auto;
  padding: 24rpx 32rpx;
}
.record-done { opacity: 0.92; }

.list-end {
  text-align: center;
  padding: 24rpx 0 40rpx;
  font-size: 22rpx;
  color: #B8ADA4;
}

.record-header {
  display: flex;
  justify-content: space-between;
  align-items: center;
  margin-bottom: 12rpx;
}
.record-student {
  display: flex;
  align-items: baseline;
  gap: 16rpx;
  flex: 1;
  min-width: 0;
}
.record-name {
  font-size: 30rpx;
  font-weight: 600;
  color: #2D2A26;
}
.record-date {
  font-size: 24rpx;
  color: #8C7E74;
}
.record-reason {
  display: block;
  font-size: 26rpx;
  color: #4D4139;
  line-height: 1.5;
}
.record-remark {
  display: block;
  font-size: 24rpx;
  color: #8C7E74;
  margin-top: 8rpx;
}

.record-actions {
  display: flex;
  gap: 20rpx;
  margin-top: 20rpx;
}
.btn-approve, .btn-reject {
  flex: 1;
  font-size: 28rpx;
  border-radius: 16rpx;
  padding: 16rpx 0;
  line-height: 1.4;
  border: none;
}
.btn-approve {
  background: #10B981;
  color: #FFF;
}
.btn-reject {
  background: #FFF;
  color: #E54848;
  border: 2rpx solid #F3C2C2;
}
.btn-approve[disabled], .btn-reject[disabled], .btn-revoke[disabled] {
  opacity: 0.6;
}
.btn-revoke {
  flex: 1;
  height: 88rpx;
  line-height: 88rpx;
  font-size: 26rpx;
  border-radius: 12rpx;
  background: #FFF7E6;
  color: #B45309;
  border: 2rpx solid #F5D9A8;
}

.dialog-mask {
  position: fixed;
  inset: 0;
  background: rgba(0, 0, 0, 0.4);
  display: flex;
  align-items: center;
  justify-content: center;
  z-index: 100;
}
.dialog {
  width: 560rpx;
  background: #FFF;
  border-radius: 24rpx;
  padding: 36rpx 32rpx;
}
.dialog-title {
  display: block;
  font-size: 32rpx;
  font-weight: 700;
  color: #2D2A26;
}
.dialog-sub {
  display: block;
  font-size: 24rpx;
  color: #8C7E74;
  margin-top: 8rpx;
  margin-bottom: 20rpx;
}
.wx-textarea {
  width: 100%;
  height: 160rpx;
  background: #F5F0ED;
  border-radius: 16rpx;
  padding: 20rpx;
  font-size: 26rpx;
  box-sizing: border-box;
}
.dialog-footer {
  display: flex;
  gap: 20rpx;
  margin-top: 24rpx;
}
.dialog-btn {
  flex: 1;
  font-size: 28rpx;
  border-radius: 16rpx;
  padding: 16rpx 0;
  line-height: 1.4;
  background: #F0ECE8;
  color: #4D4139;
  border: none;
}
.dialog-btn-danger {
  background: #E54848;
  color: #FFF;
}
.dialog-btn[disabled] { opacity: 0.6; }
</style>
