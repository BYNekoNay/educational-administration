<template>
  <view class="page-wrap">
    <text class="page-title">消息通知</text>
    <text class="page-sub">调课与公告提醒</text>

    <view v-if="unreadCount > 0" class="unread-banner">
      <text class="unread-banner-text">未读 {{ unreadCount }} 条</text>
      <button class="read-all-btn" @click="markAllRead">全部已读</button>
    </view>

    <!-- 类型 / 关键字筛选：家长公告接口无查询参数，仅本地筛选已加载数据 -->
    <view class="filter-row">
      <picker mode="selector" :range="typeFilterLabels" :value="typeFilterIndex" @change="onTypeFilterChange">
        <view class="filter-item">{{ typeFilterLabel }} ▾</view>
      </picker>
      <input
        v-model="keyword"
        class="filter-input"
        placeholder="搜索标题或内容"
        confirm-type="search"
      />
      <text v-if="filterActive" class="filter-reset" @click="resetFilter">重置</text>
    </view>
    <text v-if="filterActive" class="filter-hint">筛选仅作用于已加载的 {{ notices.length }} 条通知，可上拉加载更多</text>

    <view v-if="filteredNotices.length === 0 && !hasMore && !loadingMore" class="empty-state"><text>暂无通知</text></view>

    <view v-else class="cell-group">
      <view
        v-for="item in filteredNotices"
        :key="item.source + '-' + item.id"
        class="cell"
        @click="showDetail(item)"
      >
        <view class="cell-body">
          <view class="notice-title-row">
            <view v-if="item.source === 'notification' && item.isRead === 0" class="unread-dot"></view>
            <text class="cell-title">{{ item.title }}</text>
            <text class="tag" :class="tagClass(item.category)">{{ typeLabel(item.category) }}</text>
          </view>
          <text class="cell-desc">{{ item.publishTime || item.createTime }}</text>
        </view>
        <view class="cell-footer">
          <view class="cell-arrow"></view>
        </view>
      </view>
    </view>

    <view v-if="hasMore" class="list-end" @click="loadMoreNotices">
      <text>{{ loadingMore ? '加载中...' : '上拉加载更多' }}</text>
    </view>
    <view v-else-if="filteredNotices.length > 0" class="list-end">
      <text>没有更多了</text>
    </view>

    <!-- Detail dialog -->
    <view v-if="detail" class="dialog-mask" @click="detail = null">
      <view class="dialog" @click.stop>
        <text class="dialog-title">{{ detail.title }}</text>
        <view class="dialog-content">
          <text>{{ detail.content }}</text>
          <text class="dialog-time">{{ detail.publishTime || detail.createTime }}</text>
        </view>
        <view class="dialog-footer">
          <button class="dialog-btn dialog-btn-confirm" @click="detail = null">知道了</button>
        </view>
      </view>
    </view>
  </view>
</template>

<script setup>
import { ref, computed, onMounted } from 'vue'
import { onReachBottom } from '@dcloudio/uni-app'
import { api } from '@/utils/request'
import { syncTabBarBadge } from '@/utils/tabbar'
import { buildNotificationUrl } from '@/utils/notification-link'
import { useInfiniteList, fetchAllPages, normalizePage } from '@/utils/pagination'

const PAGE_SIZE = 20
/** 家长端公告接口为 PageResult，逐页取全量后与分页的个人通知合并 */
const announcements = ref([])
const detail = ref(null)

const {
  list: personalNotices,
  hasMore,
  loading: loadingMore,
  reset: resetPersonal,
  loadMore: loadMorePersonal,
} = useInfiniteList(async ({ pageNum, pageSize }) => {
  const res = await api({ url: `/api/notifications?pageNum=${pageNum}&pageSize=${pageSize}` })
  const data = res.data || {}
  const records = (data.records || []).map(item => ({
    ...item, category: item.type, source: 'notification', publishTime: item.createTime
  }))
  return { records, total: Number(data.total || 0) }
}, { pageSize: PAGE_SIZE })

const notices = computed(() => [...personalNotices.value, ...announcements.value].sort((a, b) =>
  String(b.publishTime || b.createTime || '').localeCompare(String(a.publishTime || a.createTime || ''))
))

// ---- 类型 / 关键字筛选（本地，作用于已加载通知）----
const typeFilter = ref('')
const keyword = ref('')
const typeFilterOptions = computed(() => {
  const cats = [...new Set(notices.value.map(i => String(i.category == null ? '' : i.category)).filter(Boolean))]
  return [{ value: '', label: '全部类型' }, ...cats.map(c => ({ value: c, label: typeLabel(c) }))]
})
const typeFilterLabels = computed(() => typeFilterOptions.value.map(o => o.label))
const typeFilterIndex = computed(() => {
  const idx = typeFilterOptions.value.findIndex(o => o.value === typeFilter.value)
  return idx < 0 ? 0 : idx
})
const typeFilterLabel = computed(() => typeFilterOptions.value[typeFilterIndex.value]?.label || '全部类型')
const filterActive = computed(() => !!typeFilter.value || !!keyword.value.trim())

const filteredNotices = computed(() => {
  const kw = keyword.value.trim().toLowerCase()
  return notices.value.filter(item => {
    if (typeFilter.value && String(item.category == null ? '' : item.category) !== typeFilter.value) return false
    if (kw) {
      const text = `${item.title || ''} ${item.content || ''}`.toLowerCase()
      if (!text.includes(kw)) return false
    }
    return true
  })
})

function onTypeFilterChange(e) {
  const opt = typeFilterOptions.value[Number(e.detail.value)]
  typeFilter.value = opt ? opt.value : ''
}

function resetFilter() {
  typeFilter.value = ''
  keyword.value = ''
}

// 聚合未读消息数（仅 personal notification 源带 isRead 标记）
const unreadCount = computed(() => notices.value.filter(i => i.source === 'notification' && i.isRead === 0).length)

function typeLabel(t) {
  const map = {
    1: '公告', 2: '调课', 3: '上课提醒', 4: '课时提醒', 5: '报名提醒', 6: '考级',
    SCHEDULE_CHANGE: '调课', ADJUST_AUDIT: '调课审批', CLASS_REMINDER: '上课提醒',
    EXAM_NOTICE: '考级', ANNOUNCEMENT: '公告', LESSON_EXPIRY: '到期提醒',
    MAKEUP_COMPLETED: '补课完成'
  }
  return map[t] || '通知'
}
function tagClass(t) {
  const map = {
    1: 'tag-success', 2: 'tag-warning', 3: 'tag-primary', 4: 'tag-warning', 5: 'tag-info', 6: 'tag-info',
    SCHEDULE_CHANGE: 'tag-warning', ADJUST_AUDIT: 'tag-warning', CLASS_REMINDER: 'tag-primary',
    EXAM_NOTICE: 'tag-info', ANNOUNCEMENT: 'tag-success', LESSON_EXPIRY: 'tag-warning',
    MAKEUP_COMPLETED: 'tag-success'
  }
  return map[t] || 'tag-muted'
}

async function showDetail(item) {
  if (item.source === 'notification' && item.isRead === 0) {
    try {
      await api({ url: `/api/notifications/${item.id}/read`, method: 'PUT' })
      item.isRead = 1
    } catch (e) {}
  }
  if (item.source === 'notification') {
    const url = buildNotificationUrl(item.category || item.type, item.relatedId, 'PARENT')
    if (url) {
      uni.navigateTo({ url, fail: () => { detail.value = item } })
      return
    }
  }
  detail.value = item
}

async function markAllRead() {
  try {
    await api({ url: '/api/notifications/read-all', method: 'PUT' })
    personalNotices.value.forEach(i => { i.isRead = 1 })
    syncTabBarBadge(0, 2)
  } catch (e) {
    if (!e || !e._handled) uni.showToast({ title: '操作失败', icon: 'none' })
  }
}

async function loadAnnouncements() {
  try {
    const stored = uni.getStorageSync('userInfo') || {}
    const info = typeof stored === 'string' ? JSON.parse(stored) : stored
    if (info.roleCode !== 'PARENT') return
    // 后端已改为 PageResult；公告通常少量，逐页取全量后与个人通知合并展示
    const rows = await fetchAllPages(async ({ pageNum, pageSize }) => {
      const res = await api({ url: `/api/parent/notices?pageNum=${pageNum}&pageSize=${pageSize}` })
      return normalizePage(res.data)
    }, { pageSize: 50 })
    announcements.value = rows.map(item => ({
      ...item, category: item.noticeType || 'ANNOUNCEMENT', source: 'announcement'
    }))
  } catch (e) {
    console.warn('公告加载失败', e)
  }
}

async function refreshNotices() {
  try {
    await resetPersonal()
  } catch (e) {
    console.warn('通知加载失败', e)
  }
}

async function loadMoreNotices() {
  if (!hasMore.value || loadingMore.value) return
  try {
    await loadMorePersonal()
  } catch (e) {
    console.warn('通知加载失败', e)
  }
}

onMounted(() => {
  refreshNotices()
  loadAnnouncements()
})
onReachBottom(loadMoreNotices)
</script>

<style scoped>
@import '@/styles/content.css';

.notice-title-row {
  display: flex;
  align-items: center;
  gap: 12rpx;
}

.list-end {
  text-align: center;
  padding: 24rpx 0 40rpx;
  font-size: 22rpx;
  color: #B8ADA4;
}

.unread-dot {
  width: 14rpx;
  height: 14rpx;
  border-radius: 50%;
  background: #FA5151;
  flex-shrink: 0;
}

.dialog-content {
  text-align: left;
}

.dialog-content text {
  display: block;
}

.dialog-time {
  font-size: 24rpx;
  color: #BEBEBE;
  margin-top: 24rpx;
}

.unread-banner {
  margin: 8rpx 24rpx 16rpx;
  padding: 16rpx 24rpx;
  background: #FFF7E6;
  border-radius: 16rpx;
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 16rpx;
}
.unread-banner-text {
  font-size: 26rpx;
  color: #D97706;
  font-weight: 500;
}
.read-all-btn {
  margin: 0;
  padding: 0 20rpx;
  height: 52rpx;
  line-height: 52rpx;
  font-size: 24rpx;
  color: #0E7490;
  background: #FFFFFF;
  border: 1rpx solid #BAE6FD;
  border-radius: 26rpx;
}

/* 类型 / 关键字筛选 */
.filter-row {
  display: flex;
  align-items: center;
  gap: 12rpx;
  padding: 0 24rpx 8rpx;
}
.filter-item {
  font-size: 23rpx;
  color: #8C7E74;
  background: #F5F0ED;
  padding: 10rpx 20rpx;
  border-radius: 12rpx;
  line-height: 1.4;
  flex-shrink: 0;
}
.filter-input {
  flex: 1;
  min-width: 0;
  height: 58rpx;
  padding: 0 18rpx;
  background: #F5F0ED;
  border-radius: 12rpx;
  font-size: 23rpx;
  color: #4D4139;
}
.filter-reset { font-size: 23rpx; color: #0E7490; flex-shrink: 0; }
.filter-hint {
  display: block;
  padding: 0 28rpx 10rpx;
  font-size: 21rpx;
  color: #B8ADA4;
}
</style>
