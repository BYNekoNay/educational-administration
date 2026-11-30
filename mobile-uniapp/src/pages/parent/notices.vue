<template>
  <view class="page-wrap">
    <text class="page-title">消息通知</text>
    <text class="page-sub">调课与公告提醒</text>

    <view v-if="unreadCount > 0" class="unread-banner">
      <text class="unread-banner-text">未读 {{ unreadCount }} 条</text>
      <button class="read-all-btn" @click="markAllRead">全部已读</button>
    </view>

    <view v-if="notices.length === 0" class="empty-state"><text>暂无通知</text></view>

    <view v-else class="cell-group">
      <view
        v-for="item in notices"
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
import { api } from '@/utils/request'
import { buildNotificationUrl } from '@/utils/notification-link'

const notices = ref([])
const detail = ref(null)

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
    notices.value.forEach(i => { if (i.source === 'notification') i.isRead = 1 })
    uni.removeTabBarBadge({ index: 2 })
  } catch (e) {
    if (!e || !e._handled) uni.showToast({ title: '操作失败', icon: 'none' })
  }
}

onMounted(async () => {
  try {
    const stored = uni.getStorageSync('userInfo') || {}
    const info = typeof stored === 'string' ? JSON.parse(stored) : stored
    const requests = [api({ url: '/api/notifications?pageNum=1&pageSize=50' })]
    if (info.roleCode === 'PARENT') requests.push(api({ url: '/api/parent/notices' }))
    const settled = await Promise.allSettled(requests)
    const personal = (settled[0].status === 'fulfilled' ? (settled[0].value.data?.records || []) : []).map(item => ({
      ...item, category: item.type, source: 'notification', publishTime: item.createTime
    }))
    const announcements = (settled[1] && settled[1].status === 'fulfilled' ? (settled[1].value.data || []) : []).map(item => ({
      ...item, category: item.noticeType || 'ANNOUNCEMENT', source: 'announcement'
    }))
    notices.value = [...personal, ...announcements].sort((a, b) =>
      String(b.publishTime || b.createTime || '').localeCompare(String(a.publishTime || a.createTime || ''))
    )
  } catch (e) {
    console.warn('通知加载失败', e)
  }
})
</script>

<style scoped>
@import '@/styles/content.css';

.notice-title-row {
  display: flex;
  align-items: center;
  gap: 12rpx;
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
</style>
