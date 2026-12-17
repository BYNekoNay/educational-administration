<template>
  <view class="page-wrap">
    <text class="page-title">作业批改</text>
    <text class="page-sub">查看全班提交情况并批改</text>

    <!-- 概览 -->
    <view v-if="rows.length > 0" class="summary-bar">
      <text class="summary-item">全班 {{ rows.length }} 人</text>
      <text class="summary-item">已交 {{ submittedCount }} 人</text>
      <text class="summary-item">待批改 {{ pendingCount }} 人</text>
      <text class="summary-item">已批改 {{ reviewedCount }} 人</text>
    </view>

    <!-- 只看未批改（按现有 status=1 过滤，整份名单本地筛选） -->
    <view class="filter-bar">
      <view class="pending-filter" :class="{ active: pendingOnly }" @click="pendingOnly = !pendingOnly">
        <text>{{ pendingOnly ? '✓ ' : '' }}只看未批改</text>
      </view>
      <text class="filter-hint">{{ pendingOnly ? `仅显示待批改 ${pendingCount} 人` : '未提交学员不在未批改范围' }}</text>
    </view>

    <!-- 名单 -->
    <view v-if="rows.length === 0" class="empty-state"><text>该作业对应班级暂无在班学员</text></view>
    <view v-else-if="filteredRows.length === 0" class="empty-state"><text>当前没有待批改的作业</text></view>
    <view v-else class="cell-group">
      <view v-for="row in filteredRows" :key="row.studentId" class="cell">
        <view class="cell-body">
          <view class="row-head">
            <text class="row-name">{{ row.studentName || ('学员' + row.studentId) }}</text>
            <text class="tag" :class="statusTagClass(row.status)">{{ statusText(row.status) }}</text>
          </view>
          <template v-if="row.status > 0">
            <text v-if="row.content" class="row-content">{{ row.content }}</text>
            <image
              v-for="(u, i) in (row.displayUrls || [])"
              :key="i" :src="u" mode="aspectFit" class="row-image"
            />
            <text v-if="row.submittedAt" class="row-time">提交于 {{ fmtTime(row.submittedAt) }}</text>
            <!-- 已批改展示 -->
            <view v-if="row.status === 2" class="reviewed-box">
              <text class="reviewed-score">得分：{{ row.score || '—' }}</text>
              <text v-if="row.teacherComment" class="reviewed-comment">{{ row.teacherComment }}</text>
            </view>
          </template>
          <text v-else class="row-time">尚未提交</text>
        </view>
        <view class="cell-footer">
          <button
            v-if="row.status === 1"
            class="btn-secondary review-btn"
            @click="openReview(row)"
          >批改</button>
        </view>
      </view>
    </view>

    <!-- 批改弹窗 -->
    <view v-if="reviewTarget" class="overlay" @click="reviewTarget = null">
      <view class="review-panel" @click.stop>
        <view class="review-header">
          <text class="review-title">批改：{{ reviewTarget.studentName }}</text>
          <text class="review-close" @click="reviewTarget = null">×</text>
        </view>
        <view class="review-body">
          <text v-if="reviewTarget.content" class="review-submitted">学员提交：{{ reviewTarget.content }}</text>
          <image
            v-for="(u, i) in (reviewTarget.displayUrls || [])"
            :key="'r' + i" :src="u" mode="aspectFit" class="row-image"
          />
          <view class="score-row">
            <text class="score-label">评分/等级</text>
            <view class="score-chips">
              <text
                v-for="opt in quickScores"
                :key="opt" class="score-chip"
                :class="{ active: score === opt }"
                @click="score = opt"
              >{{ opt }}</text>
            </view>
            <input v-model="score" placeholder="或自定义（95 / A / B+）" class="score-input" />
          </view>
          <textarea v-model="comment" placeholder="填写批改评语..." class="review-textarea" maxlength="500" />
        </view>
        <view class="review-actions">
          <button class="btn-primary" :disabled="reviewing" @click="doReview">
            {{ reviewing ? '提交中...' : '提交批改' }}
          </button>
        </view>
      </view>
    </view>
  </view>
</template>

<script setup>
import { ref, computed, onMounted } from 'vue'
import { onLoad } from '@dcloudio/uni-app'
import { api, downloadProtectedFile } from '@/utils/request'
import { getErrorMessage } from '@/utils/error'

const homeworkId = ref(null)
const rows = ref([])
const pendingOnly = ref(false)

const submittedCount = computed(() => rows.value.filter(r => Number(r.status) > 0).length)
const reviewedCount = computed(() => rows.value.filter(r => Number(r.status) === 2).length)
const pendingCount = computed(() => rows.value.filter(r => Number(r.status) === 1).length)
const filteredRows = computed(() => pendingOnly.value
  ? rows.value.filter(r => Number(r.status) === 1)
  : rows.value)

const quickScores = ['A', 'B', 'C', '优秀', '良好']
const reviewTarget = ref(null)
const score = ref('')
const comment = ref('')
const reviewing = ref(false)

function statusText(s) {
  return { 0: '未提交', 1: '待批改', 2: '已批改' }[Number(s) || 0] || '未提交'
}
function statusTagClass(s) {
  return { 0: 'tag-muted', 1: 'tag-warning', 2: 'tag-success' }[Number(s) || 0] || 'tag-muted'
}
function fmtTime(t) {
  if (!t) return ''
  return String(t).replace('T', ' ').slice(0, 16)
}

async function loadRows() {
  if (!homeworkId.value) return
  try {
    const r = await api({ url: `/api/teacher/homeworks/${homeworkId.value}/submissions` })
    const list = r.data || []
    // 附件取受保护预览地址（最多展示 3 张）
    rows.value = await Promise.all(list.map(async row => ({
      ...row,
      displayUrls: await resolveImages(row.attachmentUrls)
    })))
  } catch (e) {
    if (!e || !e._handled) uni.showToast({ title: getErrorMessage(e, '加载提交情况失败'), icon: 'none' })
  }
}

async function resolveImages(json) {
  if (!json) return []
  try {
    const urls = JSON.parse(json)
    if (!Array.isArray(urls)) return []
    return (await Promise.all(urls.slice(0, 3).map(u => downloadProtectedFile(u).catch(() => '')))).filter(Boolean)
  } catch (e) {
    return []
  }
}

function openReview(row) {
  if (reviewing.value) return
  reviewTarget.value = row
  score.value = ''
  comment.value = ''
}

async function doReview() {
  if (reviewing.value) return
  const row = reviewTarget.value
  if (!row) return
  const scoreVal = String(score.value || '').trim()
  const commentVal = String(comment.value || '').trim()
  if (!scoreVal && !commentVal) {
    return uni.showToast({ title: '评分与评语至少填写一项', icon: 'none' })
  }
  reviewing.value = true
  try {
    await api({
      url: `/api/teacher/homeworks/${homeworkId.value}/submissions/${row.studentId}/review`,
      method: 'POST',
      data: { score: scoreVal || null, teacherComment: commentVal || null }
    })
    uni.showToast({ title: '批改完成', icon: 'success' })
    reviewTarget.value = null
    await loadRows()
  } catch (e) {
    if (!e || !e._handled) uni.showToast({ title: getErrorMessage(e, '批改失败'), icon: 'none' })
  } finally {
    reviewing.value = false
  }
}

onLoad((query) => {
  homeworkId.value = query?.homeworkId ? Number(query.homeworkId) : null
  loadRows()
})
</script>

<style scoped>
@import '@/styles/content.css';

.page-sub { font-size: 24rpx; color: #8C7E74; }

.summary-bar {
  display: flex; flex-wrap: wrap; gap: 16rpx;
  padding: 16rpx 0;
}
.summary-item {
  font-size: 24rpx; color: #0E7490;
  background: #E0F7FA; border-radius: 999rpx; padding: 8rpx 24rpx;
}

.filter-bar {
  display: flex; align-items: center; gap: 16rpx;
  padding: 8rpx 0 16rpx;
}
.pending-filter {
  font-size: 24rpx; color: #8C7E74;
  background: #F5F0ED; border-radius: 999rpx;
  padding: 10rpx 28rpx;
}
.pending-filter.active {
  background: #0E7490; color: #FFF;
}
.filter-hint { font-size: 22rpx; color: #A89C93; }

.row-head { display: flex; justify-content: space-between; align-items: center; }
.row-name { font-size: 30rpx; font-weight: 600; color: #2D2A26; }
.row-content { font-size: 26rpx; color: #333; margin-top: 12rpx; line-height: 1.5; display: block; }
.row-image { width: 100%; height: 300rpx; margin-top: 12rpx; border-radius: 8rpx; }
.row-time { font-size: 22rpx; color: #8C7E74; margin-top: 8rpx; display: block; }
.review-btn { font-size: 26rpx; }

.reviewed-box {
  margin-top: 12rpx; padding: 16rpx; border-radius: 8rpx;
  background: #E8F5E9; border-left: 6rpx solid #10B981;
}
.reviewed-score { font-size: 26rpx; color: #10B981; font-weight: 700; display: block; }
.reviewed-comment { font-size: 24rpx; color: #444; margin-top: 6rpx; display: block; line-height: 1.5; }

/* 批改弹窗 */
.overlay {
  position: fixed; inset: 0; background: rgba(0,0,0,.4);
  display: flex; align-items: flex-end; justify-content: center; z-index: 999;
}
.review-panel {
  width: 100%; max-height: 85vh; background: #FFF;
  border-radius: 24rpx 24rpx 0 0; overflow: hidden;
  display: flex; flex-direction: column;
}
.review-header {
  display: flex; justify-content: space-between; align-items: center;
  padding: 32rpx 32rpx 8rpx;
}
.review-title { font-size: 32rpx; font-weight: 700; color: #2D2A26; }
.review-close { font-size: 40rpx; color: #C4B8AE; padding: 8rpx; }
.review-body { padding: 0 32rpx; }
.review-submitted { font-size: 26rpx; color: #333; line-height: 1.5; display: block; margin: 8rpx 0; }

.score-row { margin-top: 20rpx; }
.score-label { font-size: 24rpx; color: #8C7E74; display: block; margin-bottom: 12rpx; }
.score-chips { display: flex; gap: 16rpx; margin-bottom: 16rpx; }
.score-chip {
  font-size: 28rpx; color: #8C7E74; background: #F5F0ED;
  padding: 10rpx 32rpx; border-radius: 999rpx;
}
.score-chip.active { background: #0E7490; color: #FFF; }
.score-input {
  width: 100%; padding: 16rpx 20rpx; box-sizing: border-box;
  border: 1rpx solid #E8E0DA; border-radius: 8rpx; font-size: 26rpx;
}
.review-textarea {
  width: 100%; min-height: 180rpx; margin-top: 16rpx;
  padding: 20rpx; box-sizing: border-box;
  border: 1rpx solid #E8E0DA; border-radius: 8rpx;
  font-size: 26rpx; color: #333;
}
.review-actions { padding: 24rpx 32rpx 48rpx; }
</style>
