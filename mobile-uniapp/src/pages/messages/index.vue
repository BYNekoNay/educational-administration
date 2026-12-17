<template>
  <view class="page-wrap">
    <!-- Warm gradient header -->
    <view class="header-gradient">
      <view class="page-title-area">
        <text class="page-title">消息中心</text>
        <text class="page-subtitle">调课通知与机构公告</text>
      </view>
    </view>

    <!-- Quick nav -->
    <view class="quick-actions">
      <view v-if="!isTeacher" class="action-card" @click="goNotices">
        <view class="ic ic-sm ic-bell"></view>
        <text class="action-label">查看全部消息</text>
        <text class="action-desc">调课提醒、机构公告、系统通知</text>
      </view>
      <view v-else class="action-card" @click="markAllRead">
        <view class="ic ic-sm ic-bell"></view>
        <text class="action-label">一键全部已读</text>
        <text class="action-desc">{{ unreadTotal > 0 ? `当前有 ${unreadTotal} 条未读通知` : '暂无未读通知' }}</text>
      </view>
    </view>

    <!-- 全部已读：家长/教师通用 -->
    <view v-if="unreadTotal > 0" class="read-all-row">
      <button class="read-all-btn" @click="markAllRead">一键全部已读（{{ unreadTotal }}）</button>
    </view>

    <!-- Recent notices preview -->
    <view class="section-header">最近消息</view>
    <view class="cell-group">
      <view class="cell" v-if="recentNotices.length === 0">
        <view class="cell-body" style="text-align: center; padding: 40rpx 0;">
          <text class="cell-title" style="color: var(--text-secondary, #8C7E74)">暂无新消息</text>
        </view>
      </view>
      <view class="cell" v-for="item in recentNotices" :key="item.id" @click="openNotification(item)">
        <view class="cell-body">
          <view class="notice-title-row">
            <view v-if="item.isRead === 0" class="unread-dot"></view>
            <text class="cell-title">{{ item.title }}</text>
          </view>
          <text class="cell-desc">{{ item.createTime || item.publishTime }}</text>
        </view>
        <view class="cell-footer"><view class="cell-arrow"></view></view>
      </view>
    </view>
    <view v-if="recentNotices.length > 0" class="list-end">
      <text>{{ hasMore ? (loadingMore ? '加载中...' : '上拉加载更多') : '没有更多消息了' }}</text>
    </view>

    <!-- 教师端机构公告 -->
    <template v-if="isTeacher">
      <view class="section-header">机构公告</view>
      <view class="cell-group">
        <view class="cell" v-if="teacherNotices.length === 0">
          <view class="cell-body" style="text-align: center; padding: 40rpx 0;">
            <text class="cell-title" style="color: var(--text-secondary, #8C7E74)">暂无公告</text>
          </view>
        </view>
        <view class="cell" v-for="n in teacherNotices" :key="'notice-' + n.id" @click="detail = n">
          <view class="cell-body">
            <text class="cell-title">{{ n.title }}</text>
            <text class="cell-desc">{{ n.publishTime || n.createTime }}</text>
          </view>
          <view class="cell-footer"><view class="cell-arrow"></view></view>
        </view>
      </view>
    </template>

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
import { ref } from 'vue'
import { onShow, onReachBottom } from '@dcloudio/uni-app'
import { api } from '@/utils/request'
import { formatBadge, shouldShowBadge } from '@/utils/unread-count'
import { buildNotificationUrl } from '@/utils/notification-link'
import { fetchAllPages } from '@/utils/pagination'

const recentNotices = ref([])
const teacherNotices = ref([])
const detail = ref(null)
const isTeacher = ref(false)
const roleCode = ref('PARENT')
const unreadTotal = ref(0)
/** 最近消息分页（上拉增量加载） */
const PAGE_SIZE = 10
const pageNum = ref(1)
const hasMore = ref(true)
const loadingMore = ref(false)
const markingAll = ref(false)
const openingId = ref(null)

function readRole() {
  try {
    const stored = uni.getStorageSync('userInfo')
    const info = typeof stored === 'string' ? JSON.parse(stored) : stored
    roleCode.value = info?.roleCode || 'PARENT'
    isTeacher.value = roleCode.value === 'TEACHER'
  } catch (e) {
    roleCode.value = 'PARENT'
    isTeacher.value = false
  }
}

function goNotices() {
  uni.navigateTo({ url: '/pages/parent/notices' })
}

async function loadRecent(reset = false) {
  if (loadingMore.value) return
  if (!reset && !hasMore.value) return
  const targetPage = reset ? 1 : pageNum.value
  loadingMore.value = true
  try {
    const res = await api({ url: `/api/notifications?pageNum=${targetPage}&pageSize=${PAGE_SIZE}` })
    const records = res.data?.records || []
    const total = Number(res.data?.total || 0)
    if (reset) {
      recentNotices.value = records
    } else {
      // 去重：分页期间如有新消息插入，避免同一 id 重复展示
      const existing = new Set(recentNotices.value.map(i => i.id))
      recentNotices.value = recentNotices.value.concat(records.filter(i => !existing.has(i.id)))
    }
    pageNum.value = targetPage + 1
    hasMore.value = records.length >= PAGE_SIZE && (total <= 0 || recentNotices.value.length < total)
  } catch (e) {
    // 失败时保留上一次成功加载的数据，避免把"加载失败"展示成"暂无新消息"
    if (!e || !e._handled) console.warn('最近消息加载失败', e)
  } finally {
    loadingMore.value = false
  }
}

async function loadTeacherNotices() {
  if (!isTeacher.value) {
    teacherNotices.value = []
    return
  }
  try {
    // 公告数量有限，逐页拉全，避免固定 pageSize=20 截断
    teacherNotices.value = await fetchAllPages(async ({ pageNum, pageSize }) => {
      const res = await api({ url: `/api/teacher/notices?pageNum=${pageNum}&pageSize=${pageSize}` })
      return res.data || { records: [], total: 0 }
    })
  } catch (e) {
    if (!e || !e._handled) console.warn('教师公告加载失败', e)
  }
}

async function openNotification(item) {
  if (openingId.value) return
  openingId.value = item.id
  try {
    if (item.isRead === 0) {
      try {
        await api({ url: `/api/notifications/${item.id}/read`, method: 'PUT' })
        item.isRead = 1
        unreadTotal.value = Math.max(0, unreadTotal.value - 1)
        // 单条已读后立即同步消息 Tab 角标，不必等离开再切回
        if (shouldShowBadge(unreadTotal.value)) {
          uni.setTabBarBadge({ index: 2, text: formatBadge(unreadTotal.value) })
        } else {
          uni.removeTabBarBadge({ index: 2 })
        }
      } catch (e) {}
    }
    const url = buildNotificationUrl(item.type, item.relatedId, roleCode.value)
    if (url) {
      uni.navigateTo({ url, fail: () => { detail.value = item } })
      return
    }
    detail.value = item
  } finally {
    openingId.value = null
  }
}

async function markAllRead() {
  if (markingAll.value) return
  markingAll.value = true
  try {
    await api({ url: '/api/notifications/read-all', method: 'PUT' })
    recentNotices.value.forEach(i => { i.isRead = 1 })
    unreadTotal.value = 0
    uni.removeTabBarBadge({ index: 2 })
  } catch (e) {
    if (!e || !e._handled) uni.showToast({ title: '操作失败', icon: 'none' })
  } finally {
    markingAll.value = false
  }
}

// tabBar 页切走再切回不会重建，用 onShow 保证每次显示都刷新最近消息与角标
onShow(() => {
  readRole()
  loadRecent(true)
  loadTeacherNotices()
  refreshUnreadBadge()
})

onReachBottom(() => {
  loadRecent(false)
})

// 进入消息中心即视为已读场景，刷新"消息"Tab 红点（全角色通用端点）
async function refreshUnreadBadge() {
  try {
    const res = await api({ url: '/api/notifications/unread-count' })
    const n = Number(res.data) || 0
    unreadTotal.value = n
    if (shouldShowBadge(n)) {
      uni.setTabBarBadge({ index: 2, text: formatBadge(n) })
    } else {
      uni.removeTabBarBadge({ index: 2 })
    }
  } catch (e) {
    // 静默失败：保留上一次的角标值
    if (!e || !e._handled) console.warn('未读消息角标刷新失败', e)
  }
}
</script>

<style scoped>
@import '@/styles/content.css';

.notice-title-row {
  display: flex;
  align-items: center;
  gap: 12rpx;
}
.read-all-row {
  padding: 0 24rpx 16rpx;
  display: flex;
  justify-content: flex-end;
}
.read-all-btn {
  margin: 0;
  padding: 0 24rpx;
  height: 56rpx;
  line-height: 56rpx;
  font-size: 24rpx;
  color: #0E7490;
  background: #ECFEFF;
  border: 1rpx solid #BAE6FD;
  border-radius: 28rpx;
}
.unread-dot {
  width: 14rpx;
  height: 14rpx;
  border-radius: 50%;
  background: #FA5151;
  flex-shrink: 0;
}
.dialog-time {
  display: block;
  font-size: 24rpx;
  color: #BEBEBE;
  margin-top: 24rpx;
}
.list-end {
  text-align: center;
  padding: 24rpx 0 40rpx;
  font-size: 22rpx;
  color: #B8ADA4;
}

.header-gradient {
  background: linear-gradient(135deg, #0E7490, #06B6D4);
  border-radius: 0 0 48rpx 48rpx;
  padding: 0 0 32rpx;
  min-height: 200rpx;
}

.page-title-area {
  padding: 48rpx 32rpx 24rpx;
}

.page-title {
  display: block;
  font-size: 38rpx;
  font-weight: 700;
  color: #FFFFFF;
}

.page-subtitle {
  display: block;
  font-size: 24rpx;
  color: rgba(255, 255, 255, 0.78);
  margin-top: 8rpx;
}

.quick-actions {
  padding: 24rpx 24rpx 0;
}

.action-card {
  background: var(--bg-card, #FFFFFF);
  border-radius: 28rpx;
  padding: 40rpx 32rpx;
  text-align: center;
  box-shadow: var(--shadow-card, 0 4rpx 20rpx rgba(45,42,38,0.06));
  border: 1rpx solid var(--border, #E8E0DA);
}

.action-emoji {
  display: block;
  font-size: 64rpx;
  margin-bottom: 16rpx;
}

.action-label {
  display: block;
  font-size: 32rpx;
  font-weight: 600;
  color: var(--text-primary, #2D2A26);
  margin-bottom: 8rpx;
}

.action-desc {
  display: block;
  font-size: 24rpx;
  color: var(--text-secondary, #8C7E74);
}
</style>
