<template>
  <view class="page-wrap">
    <StudentSwitcher ref="switcherRef" @change="onStudentChange" />
    <text class="page-title">课堂瞬间</text>
    <text class="page-sub">老师分享的课堂花絮</text>

    <view v-if="!studentId" class="empty-state"><text>请先绑定学员</text></view>
    <template v-else>
      <view v-if="moments.length === 0 && !loaded" class="empty-state"><text>加载中...</text></view>
      <view v-else-if="moments.length === 0" class="empty-state"><text>暂无课堂瞬间</text></view>
      <view v-else>
        <view v-for="m in moments" :key="m.id" class="moment-card">
          <view class="moment-head">
            <text class="moment-class">{{ m.className || '课堂瞬间' }}</text>
            <text class="moment-time">{{ fmtTime(m.createTime) }}</text>
          </view>
          <text v-if="m.content" class="moment-content">{{ m.content }}</text>
          <view v-if="m.images.length" class="moment-grid">
            <view
              v-for="(img, i) in m.images"
              :key="i"
              class="grid-cell"
              @click="preview(m, i)"
            >
              <image v-if="img" :src="img" mode="aspectFill" class="grid-image" />
              <view v-else class="grid-skeleton"></view>
            </view>
          </view>
        </view>
      </view>

      <view v-if="hasMore" class="list-end" @click="loadMoreMoments_">
        <text>{{ loading ? '加载中...' : '上拉加载更多' }}</text>
      </view>
      <view v-else-if="moments.length > 0" class="list-end">
        <text>没有更多了</text>
      </view>
    </template>
  </view>
</template>

<script setup>
import { ref, onMounted, onUnmounted } from 'vue'
import { onReachBottom, onShow } from '@dcloudio/uni-app'
import { api, downloadProtectedFile, getCurrentStudentId } from '@/utils/request'
import { getErrorMessage } from '@/utils/error'
import { mapWithLimit, revokeObjectUrls } from '@/utils/image-batch'
import { useInfiniteList, normalizePage } from '@/utils/pagination'
import StudentSwitcher from '@/components/StudentSwitcher.vue'

const PAGE_SIZE = 10
const studentId = ref(getCurrentStudentId())
const loaded = ref(false)
// 本页创建的全部 blob: 地址，onUnmounted 统一释放
const objectUrls = []
let momentsUnmounted = false

function parseImages(json) {
  if (!json) return []
  try {
    const list = JSON.parse(json)
    return Array.isArray(list) ? list.filter(Boolean).slice(0, 9) : []
  } catch (e) {
    return []
  }
}

function releaseAll() {
  revokeObjectUrls(objectUrls)
  objectUrls.length = 0
}

function fmtTime(t) {
  if (!t) return ''
  return String(t).replace('T', ' ').slice(0, 16)
}

const {
  list: moments,
  hasMore,
  loading,
  reset: resetMoments,
  loadMore: loadMoreMoments,
} = useInfiniteList(async ({ pageNum, pageSize }) => {
  const sid = studentId.value
  if (!sid) return { records: [], total: 0 }
  const res = await api({
    url: `/api/parent/students/${sid}/moments?pageNum=${pageNum}&pageSize=${pageSize}`,
  })
  const page = normalizePage(res.data)
  const rows = page.records.map(item => {
    const rawImages = parseImages(item.imageUrls)
    return { ...item, images: new Array(rawImages.length).fill(''), rawImages }
  })

  // 本页图片摊平后用 mapWithLimit(..., 3, ...) 限流，避免一次并发 9 张
  const tasks = []
  rows.forEach(row => row.rawImages.forEach((url, index) => tasks.push({ row, index, url })))
  const downloaded = await mapWithLimit(tasks, 3, task => downloadProtectedFile(task.url))
  if (momentsUnmounted || sid !== studentId.value) {
    revokeObjectUrls(downloaded)
    return { records: [], total: 0 }
  }
  downloaded.forEach((url, i) => {
    const task = tasks[i]
    task.row.images[task.index] = url || ''
    if (url) objectUrls.push(url)
  })
  return { records: rows, total: page.total }
}, { pageSize: PAGE_SIZE })

function onStudentChange(id) {
  studentId.value = id
  loaded.value = false
  // 先清空列表再释放 blob：releaseAll() 之后旧记录的 images 全是已失效地址，继续渲染会裂图
  moments.value = []
  releaseAll()
  loadData()
}

async function loadData() {
  if (!studentId.value) {
    loaded.value = true
    return
  }
  try {
    await resetMoments()
  } catch (e) {
    if (!e || !e._handled) uni.showToast({ title: getErrorMessage(e, '加载失败'), icon: 'none' })
  } finally {
    loaded.value = true
  }
}

async function loadMoreMoments_() {
  if (!hasMore.value || loading.value) return
  try {
    await loadMoreMoments()
  } catch (e) {
    if (!e || !e._handled) uni.showToast({ title: getErrorMessage(e, '加载失败'), icon: 'none' })
  }
}

function preview(moment, index) {
  const urls = (moment.images || []).filter(Boolean)
  if (urls.length === 0) return
  const current = moment.images[index]
  if (!current) return
  uni.previewImage({ urls, current })
}

onMounted(loadData)
onUnmounted(() => {
  momentsUnmounted = true
  releaseAll()
})
onReachBottom(loadMoreMoments_)
const switcherRef = ref(null)
onShow(() => { switcherRef.value?.refresh?.() })
</script>

<style scoped>
@import '@/styles/content.css';

.page-sub { font-size: 24rpx; color: #8C7E74; }

.list-end {
  text-align: center;
  padding: 24rpx 0 40rpx;
  font-size: 22rpx;
  color: #B8ADA4;
}

.moment-card {
  /* 375px（750rpx）下：750 - 16*2 外边距 - 16*2 内边距 = 686rpx，恰好容纳 3×220+2×10 的九宫格 */
  margin: 16rpx;
  padding: 16rpx;
  background: #FFFFFF;
  border-radius: 20rpx;
  box-shadow: 0 4rpx 16rpx rgba(14, 116, 144, 0.06);
}
.moment-head { display: flex; justify-content: space-between; align-items: center; }
.moment-class { font-size: 28rpx; font-weight: 600; color: #0E7490; }
.moment-time { font-size: 22rpx; color: #A89C93; }
.moment-content {
  display: block;
  margin-top: 12rpx;
  font-size: 27rpx;
  color: #3A3531;
  line-height: 1.6;
}

/* 375px 窄屏九宫格：三列 220rpx，绝不用 300rpx 全宽大图 */
.moment-grid {
  display: grid;
  grid-template-columns: repeat(3, 220rpx);
  gap: 10rpx;
  margin-top: 16rpx;
}
.grid-cell {
  width: 220rpx;
  height: 220rpx;
  border-radius: 10rpx;
  overflow: hidden;
  background: #F0EEEB;
}
.grid-image { width: 220rpx; height: 220rpx; display: block; }
.grid-skeleton {
  width: 220rpx;
  height: 220rpx;
  background: linear-gradient(90deg, #F0EEEB 25%, #E6E2DE 37%, #F0EEEB 63%);
  background-size: 400% 100%;
  animation: skeleton-loading 1.2s ease infinite;
}
@keyframes skeleton-loading {
  0% { background-position: 100% 50%; }
  100% { background-position: 0 50%; }
}
</style>
