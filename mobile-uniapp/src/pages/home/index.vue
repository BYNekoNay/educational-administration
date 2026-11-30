<template>
  <view class="page-wrap">
    <!-- Warm gradient header -->
    <view class="header-gradient">
      <view class="greeting-area">
        <view class="avatar">
          <text class="avatar-text">{{ avatarLetter }}</text>
        </view>
        <view class="greeting-info">
          <text class="greeting-text">{{ greetingText }}</text>
          <text class="greeting-name">{{ displayName }}</text>
        </view>
      </view>
    </view>

    <!-- Student switcher (parent only) -->
    <view v-if="isParent" class="switcher-section">
      <text class="section-header">我的孩子</text>
      <StudentSwitcher :key="switcherKey" @change="onStudentChange" />
      <view v-if="studentsCount === 0" class="bind-guide" @click="goBind">
        <text class="bind-guide-title">还没有绑定孩子</text>
        <text class="bind-guide-desc">绑定后可查看课时账户、课表、缴费与学情记录</text>
        <text class="bind-guide-action">立即绑定 ›</text>
      </view>
    </view>

    <!-- Menu list -->
    <text class="section-header">{{ isParent ? '常用功能' : '教学工具' }}</text>
    <view class="cell-group">
      <view
        class="cell"
        v-for="item in menus"
        :key="item.path"
        @click="navTo(item.path)"
      >
        <view class="cell-icon" :style="{ background: item.bg }">
          <view :class="['ic', 'ic-lg', item.icon]"></view>
        </view>
        <view class="cell-body">
          <text class="cell-title">{{ item.label }}</text>
          <text class="cell-desc">{{ item.desc }}</text>
        </view>
        <view class="cell-footer">
          <view class="cell-arrow"></view>
        </view>
      </view>
    </view>

    <!-- 退出登录 -->
    <view class="cell-group" style="margin-top: 24rpx">
      <view class="cell" @click="handleLogout">
        <view class="cell-icon" style="background: #FFEBEE">
          <view class="ic ic-lg ic-logout"></view>
        </view>
        <view class="cell-body">
          <text class="cell-title" style="color: #E53935">退出登录</text>
          <text class="cell-desc">返回登录页面</text>
        </view>
        <view class="cell-footer">
          <view class="cell-arrow"></view>
        </view>
      </view>
    </view>
  </view>
</template>

<script setup>
import { ref, computed, onMounted } from 'vue'
import { onShow } from '@dcloudio/uni-app'
import StudentSwitcher from '@/components/StudentSwitcher.vue'
import { api, getMyStudents, refreshMyStudents } from '@/utils/request'
import { formatBadge, shouldShowBadge } from '@/utils/unread-count'

const userInfo = ref(null)
const isParent = ref(true)
// 学员列表刷新后递增至 key，强制 StudentSwitcher 重新读取
const switcherKey = ref(0)
// 绑定状态：为 0 时展示"去绑定孩子"引导卡
const studentsCount = ref(getMyStudents().length)

const parentMenus = [
  { path: '/pages/parent/enrollment',         icon: 'ic-clipboard', label: '课程报名', desc: '浏览课程并报名', bg: '#E0F7FA' },
  { path: '/pages/parent/trials',             icon: 'ic-check', label: '我的试听', desc: '试听预约进度与安排', bg: '#E8F5E9' },
  { path: '/pages/parent/enrollment-history',  icon: 'ic-file', label: '报名记录', desc: '报名状态与审核进度', bg: '#FFF8E1' },
  { path: '/pages/parent/payments',            icon: 'ic-wallet', label: '缴费记录', desc: '查看缴费历史', bg: '#E8F5E9' },
  { path: '/pages/parent/learning',            icon: 'ic-book', label: '学情查看', desc: '考勤、作业与老师评语', bg: '#E0F2FE' },
  { path: '/pages/parent/exam-certificates',   icon: 'ic-file', label: '考级与证书', desc: '考级成绩与电子证书', bg: '#EDE7F6' },
  { path: '/pages/parent/lesson-account',      icon: 'ic-chart', label: '课时账户', desc: '余额与消费明细', bg: '#FCE4EC' },
  { path: '/pages/parent/leave-request',       icon: 'ic-hand', label: '请假申请', desc: '提交请假并查看记录', bg: '#F3E5F5' },
  { path: '/pages/parent/refund',               icon: 'ic-receipt', label: '退费申请', desc: '申请退费并查看记录', bg: '#FFEBEE' },
  { path: '/pages/parent/notices',             icon: 'ic-bell', label: '消息中心', desc: '调课与公告提醒', bg: '#FFF3E0' },
  { path: '/pages/parent/bind-student',         icon: 'ic-hand', label: '绑定学员', desc: '姓名+电话验证后关联孩子', bg: '#E0F2FE' },
]

const teacherMenus = [
  { path: '/pages/teacher/attendance',    icon: 'ic-check', label: '课堂考勤', desc: '当日学员出勤', bg: '#E8F5E9' },
  { path: '/pages/teacher/attendance-records', icon: 'ic-clipboard', label: '考勤记录', desc: '历史考勤查看', bg: '#F0FDF4' },
  { path: '/pages/teacher/learning',      icon: 'ic-edit', label: '学情管理', desc: '作业与成长点评', bg: '#FFF3E0' },
  { path: '/pages/teacher/adjust-request',icon: 'ic-refresh', label: '调课申请', desc: '申请调课与查看进度', bg: '#E0F7FA' },
  { path: '/pages/teacher/statistics',    icon: 'ic-chart', label: '课时统计', desc: '本月授课数据', bg: '#F3E5F5' },
  { path: '/pages/teacher/salary',        icon: 'ic-receipt', label: '我的课酬', desc: '按月查看课酬明细', bg: '#FFF8E1' },
  { path: '/pages/teacher/leave-audit',   icon: 'ic-hand', label: '请假审批', desc: '本班学员请假处理', bg: '#F3E5F5' },
]

const menus = computed(() => isParent.value ? parentMenus : teacherMenus)

const avatarLetter = computed(() => {
  if (!userInfo.value) return isParent.value ? '家' : '师'
  return (userInfo.value.realName || (isParent.value ? '家' : '师'))[0]
})

const displayName = computed(() => {
  if (!userInfo.value) return isParent.value ? '家长' : '老师'
  return userInfo.value.realName || (isParent.value ? '家长' : '老师')
})

const greetingText = computed(() => {
  const hour = new Date().getHours()
  if (hour < 6) return '夜深了'
  if (hour < 9) return '早上好'
  if (hour < 12) return '上午好'
  if (hour < 14) return '中午好'
  if (hour < 18) return '下午好'
  return '晚上好'
})

function onStudentChange() {}

function navTo(url) {
  uni.navigateTo({ url })
}

function handleLogout() {
  uni.showModal({
    title: '退出确认',
    content: '确定要退出登录吗？',
    success: (res) => {
      if (res.confirm) {
        uni.removeStorageSync('token')
        uni.removeStorageSync('userInfo')
        uni.removeStorageSync('students')
        uni.reLaunch({ url: '/pages/login/login' })
      }
    }
  })
}

onMounted(() => {
  try {
    const stored = uni.getStorageSync('userInfo')
    if (stored) {
      userInfo.value = typeof stored === 'string' ? JSON.parse(stored) : stored
    }
  } catch (e) {}
  const roleCode = userInfo.value?.roleCode || ''
  isParent.value = roleCode !== 'TEACHER'
})

// 首页是 tabBar 页面，onMounted 只执行一次；
// 登录时学员列表加载失败会提示"可稍后在首页重试"，这里在每次显示时补偿加载
onShow(() => {
  refreshUnreadBadge()
  let storedUser = null
  try {
    storedUser = uni.getStorageSync('userInfo')
    if (typeof storedUser === 'string') storedUser = JSON.parse(storedUser)
  } catch (e) {}
  if ((storedUser?.roleCode || '') !== 'PARENT') return
  studentsCount.value = getMyStudents().length
  if (getMyStudents().length > 0) return
  refreshMyStudents().then(list => {
    studentsCount.value = list.length
    if (list.length) switcherKey.value++
  }).catch(() => {
    // 静默重试，不打扰用户
  })
})

function goBind() {
  uni.navigateTo({ url: '/pages/parent/bind-student' })
}

// 刷新"消息"Tab 红点（全角色通用端点）。异常时保留上次角标值，不阻断页面。
async function refreshUnreadBadge() {
  try {
    const res = await api({ url: '/api/notifications/unread-count' })
    const n = Number(res.data) || 0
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

.bind-guide {
  margin-top: 16rpx;
  padding: 24rpx;
  background: #FFFFFF;
  border: 2rpx dashed #0E7490;
  border-radius: 16rpx;
  display: flex;
  flex-direction: column;
}
.bind-guide-title {
  font-size: 28rpx;
  font-weight: 600;
  color: #0E7490;
}
.bind-guide-desc {
  margin-top: 8rpx;
  font-size: 24rpx;
  line-height: 1.5;
  color: #8C7E74;
}
.bind-guide-action {
  margin-top: 12rpx;
  font-size: 26rpx;
  color: #0E7490;
}

.header-gradient {
  background: linear-gradient(135deg, #0E7490, #06B6D4);
  border-radius: 0 0 48rpx 48rpx;
  padding: 0 0 32rpx;
  min-height: 280rpx;
}

.greeting-area {
  display: flex;
  align-items: center;
  padding: 48rpx 32rpx 24rpx;
}

.avatar {
  width: 96rpx;
  height: 96rpx;
  border-radius: 48rpx;
  background: #FFFFFF;
  display: flex;
  align-items: center;
  justify-content: center;
  margin-right: 24rpx;
  flex-shrink: 0;
  box-shadow: 0 4rpx 16rpx rgba(0, 0, 0, 0.10);
}

.avatar-text {
  font-size: 40rpx;
  font-weight: 700;
  color: #0E7490;
}

.greeting-info {
  flex: 1;
}

.greeting-text {
  display: block;
  font-size: 24rpx;
  color: rgba(255, 255, 255, 0.78);
}

.greeting-name {
  display: block;
  font-size: 34rpx;
  font-weight: 700;
  color: #FFFFFF;
  margin-top: 4rpx;
}
</style>
