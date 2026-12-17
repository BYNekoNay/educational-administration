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

    <!-- 今日待办 / 未读聚合 -->
    <view class="quick-card">
      <view class="quick-card-head">
        <text class="quick-card-title">待办与消息</text>
        <text class="quick-card-badge" :class="{ 'is-zero': unreadCount === 0 }">{{ unreadText }}</text>
      </view>
      <view class="quick-card-actions">
        <view class="quick-action" @click="navTo('/pages/messages/index')">消息中心</view>
        <view v-if="isParent" class="quick-action" @click="navTo('/pages/parent/lesson-account')">课时账户</view>
        <view v-if="isParent" class="quick-action" @click="navTo('/pages/parent/schedule')">孩子课表</view>
        <view v-if="!isParent" class="quick-action" @click="navTo('/pages/teacher/attendance')">课堂考勤</view>
        <view v-if="!isParent" class="quick-action" @click="navTo('/pages/teacher/leave-audit')">请假审批</view>
      </view>
    </view>

    <!-- 教师：今日课程直达考勤（无今日课程时不展示，保留原快捷入口） -->
    <template v-if="!isParent && todayLessons.length > 0">
      <text class="section-header">今日课程</text>
      <view class="cell-group">
        <view
          v-for="l in todayLessons"
          :key="l.id"
          class="cell today-cell"
          @click="goLessonAttendance(l)"
        >
          <view class="cell-body">
            <text class="cell-title">{{ l.courseName || '课程' }}{{ l.className ? ' · ' + l.className : '' }}</text>
            <text class="cell-desc">{{ (l.startTime || '').slice(0, 5) }}-{{ (l.endTime || '').slice(0, 5) }} · {{ l.classroomName || '教室待定' }}</text>
          </view>
          <view class="cell-footer">
            <text class="today-go">去考勤 ›</text>
          </view>
        </view>
      </view>
    </template>

    <!-- 分类宫格快捷入口 -->
    <template v-for="group in menuGroups" :key="group.title">
      <text class="section-header">{{ group.title }}</text>
      <view class="quick-grid">
        <view
          v-for="item in group.items"
          :key="item.path"
          class="grid-item"
          @click="navTo(item.path)"
        >
          <view class="grid-icon" :style="{ background: item.bg }">
            <view :class="['ic', 'ic-lg', item.icon]"></view>
          </view>
          <text class="grid-label">{{ item.label }}</text>
        </view>
      </view>
    </template>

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
import { api, getMyStudents, getCurrentStudentId, refreshMyStudents, clearSession } from '@/utils/request'
import { todayLocalDate } from '@/utils/date'
import { formatBadge, shouldShowBadge } from '@/utils/unread-count'

const userInfo = ref(null)
const isParent = ref(true)
// 学员列表刷新后递增至 key，强制 StudentSwitcher 重新读取
const switcherKey = ref(0)
const sigOfStudents = (list) => list.map(s => `${s.id || s.studentId}`).join(',')
  + '|' + (getCurrentStudentId() || '')
// 记录 <StudentSwitcher> 上次渲染时的缓存签名；绑定页/其他 Tab 提前改了缓存时，
// 回到首页要用它和当前缓存比对，不能只和 onShow 当下的缓存比（那样永远相等）。
let lastSwitcherSig = sigOfStudents(getMyStudents())
// 绑定状态：为 0 时展示"去绑定孩子"引导卡
const studentsCount = ref(getMyStudents().length)
// 首页未读聚合卡片（与 tabBar 角标同源，复用 unread-count 的 formatBadge 规则）
const unreadCount = ref(0)
/** 教师今日待上课次：点击卡片带 lessonId 直达考勤 */
const todayLessons = ref([])
const unreadText = computed(() => unreadCount.value > 0 ? `${formatBadge(unreadCount.value)} 条未读` : '暂无未读')

const parentMenus = [
  { path: '/pages/parent/enrollment',         icon: 'ic-clipboard', label: '课程报名', desc: '浏览课程并报名', bg: '#E0F7FA', group: '报名与缴费' },
  { path: '/pages/parent/trials',             icon: 'ic-check', label: '我的试听', desc: '试听预约进度与安排', bg: '#E8F5E9', group: '报名与缴费' },
  { path: '/pages/parent/enrollment-history',  icon: 'ic-file', label: '报名记录', desc: '报名状态与审核进度', bg: '#FFF8E1', group: '报名与缴费' },
  { path: '/pages/parent/payments',            icon: 'ic-wallet', label: '缴费记录', desc: '查看缴费历史', bg: '#E8F5E9', group: '报名与缴费' },
  { path: '/pages/parent/lesson-account',      icon: 'ic-chart', label: '课时账户', desc: '余额与消费明细', bg: '#FCE4EC', group: '报名与缴费' },
  { path: '/pages/parent/refund',               icon: 'ic-receipt', label: '退费申请', desc: '申请退费并查看记录', bg: '#FFEBEE', group: '报名与缴费' },
  { path: '/pages/parent/learning',            icon: 'ic-book', label: '学情查看', desc: '考勤、作业与老师评语', bg: '#E0F2FE', group: '学习与成长' },
  { path: '/pages/parent/class-moments',       icon: 'ic-book', label: '课堂瞬间', desc: '老师分享的课堂花絮', bg: '#E8F5E9', group: '学习与成长' },
  { path: '/pages/parent/growth-report',       icon: 'ic-target', label: '成长报告', desc: '阶段统计与教师总评', bg: '#EDE7F6', group: '学习与成长' },
  { path: '/pages/parent/exam-certificates',   icon: 'ic-file', label: '考级与证书', desc: '考级成绩与电子证书', bg: '#EDE7F6', group: '学习与成长' },
  { path: '/pages/parent/leave-request',       icon: 'ic-hand', label: '请假申请', desc: '提交请假并查看记录', bg: '#F3E5F5', group: '学习与成长' },
  { path: '/pages/parent/evaluations',         icon: 'ic-target', label: '课程评价', desc: '评价课次与课程/教师', bg: '#FFF7E6', group: '学习与成长' },
  { path: '/pages/parent/notices',             icon: 'ic-bell', label: '消息中心', desc: '调课与公告提醒', bg: '#FFF3E0', group: '学习与成长' },
  { path: '/pages/parent/bind-student',         icon: 'ic-hand', label: '绑定学员', desc: '姓名+电话验证后关联孩子', bg: '#E0F2FE', group: '账号与设置' },
]

const teacherMenus = [
  { path: '/pages/teacher/attendance',    icon: 'ic-check', label: '课堂考勤', desc: '当日学员出勤', bg: '#E8F5E9', group: '教学' },
  { path: '/pages/teacher/attendance-records', icon: 'ic-clipboard', label: '考勤记录', desc: '历史考勤查看', bg: '#F0FDF4', group: '教学' },
  { path: '/pages/teacher/schedule',      icon: 'ic-calendar', label: '我的课表', desc: '周/月视图查看课次', bg: '#E0F2FE', group: '教学' },
  { path: '/pages/teacher/learning',      icon: 'ic-edit', label: '学情管理', desc: '作业与成长点评', bg: '#FFF3E0', group: '教学' },
  { path: '/pages/teacher/class-moment',  icon: 'ic-book', label: '课堂瞬间', desc: '发布课堂花絮给家长', bg: '#E8F5E9', group: '教学' },
  { path: '/pages/teacher/growth-report', icon: 'ic-target', label: '成长报告', desc: '生成统计、写总评并发布', bg: '#EDE7F6', group: '教学' },
  { path: '/pages/teacher/leave-audit',   icon: 'ic-hand', label: '请假审批', desc: '本班学员请假处理', bg: '#F3E5F5', group: '教学' },
  { path: '/pages/teacher/adjust-request',icon: 'ic-refresh', label: '调课申请', desc: '申请调课与查看进度', bg: '#E0F7FA', group: '排课与统计' },
  { path: '/pages/teacher/teacher-leave', icon: 'ic-hand', label: '教师请假', desc: '提交请假与代课安排进度', bg: '#FFF3E0', group: '排课与统计' },
  { path: '/pages/teacher/statistics',    icon: 'ic-chart', label: '课时统计', desc: '本月授课数据', bg: '#F3E5F5', group: '排课与统计' },
  { path: '/pages/teacher/evaluations',   icon: 'ic-target', label: '我的评价', desc: '家长评分与反馈汇总', bg: '#FFF7E6', group: '排课与统计' },
  { path: '/pages/teacher/salary',        icon: 'ic-receipt', label: '我的课酬', desc: '按月查看课酬明细', bg: '#FFF8E1', group: '薪资与账号' },
]

const menus = computed(() => isParent.value ? parentMenus : teacherMenus)

/** 按 group 分组的宫格数据（保留原菜单对象结构，不改变任何接口调用） */
const menuGroups = computed(() => {
  const groups = []
  const index = new Map()
  for (const item of menus.value) {
    const title = item.group || '其他'
    if (!index.has(title)) {
      index.set(title, [])
      groups.push({ title, items: index.get(title) })
    }
    index.get(title).push(item)
  }
  return groups
})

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

function onStudentChange() {
  // 家长在首页切换器内主动切换时，缓存已是新值，同步已渲染签名避免下次 onShow 无谓重挂
  lastSwitcherSig = sigOfStudents(getMyStudents())
}

function navTo(url) {
  // tabBar 页面必须用 switchTab；navigateTo 打开 tabBar 页会静默失败
  if (['/pages/home/index', '/pages/schedule/index', '/pages/messages/index'].includes(url)) {
    uni.switchTab({ url })
    return
  }
  uni.navigateTo({ url })
}

function goLessonAttendance(lesson) {
  if (!lesson?.id) return
  uni.navigateTo({ url: `/pages/teacher/attendance?lessonId=${lesson.id}` })
}

/** 教师今日待上课次；失败时静默隐藏，不影响首页其他入口 */
async function loadTodayLessons() {
  // /api/teacher/lessons 仅教师角色可调（按登录人 id 查课次），
  // 管理员/家长调用只会 403 或空列表，这里直接跳过避免无谓请求。
  if ((userInfo.value?.roleCode || '') !== 'TEACHER') {
    todayLessons.value = []
    return
  }
  try {
    const res = await api({ url: '/api/teacher/lessons?pageNum=1&pageSize=100' })
    const today = todayLocalDate()
    todayLessons.value = (res.data?.records || [])
      .filter(l => l.lessonDate === today && Number(l.status) === 1)
  } catch (e) {
    todayLessons.value = []
    if (!e || !e._handled) console.warn('今日课程加载失败', e)
  }
}

function handleLogout() {
  uni.showModal({
    title: '退出确认',
    content: '确定要退出登录吗？',
    success: async (res) => {
      if (res.confirm) {
        // 先调用后端登出递增 User.version 并吊销旧 JWT，网络失败也继续清理本地会话
        try {
          await api({ url: '/api/auth/logout', method: 'POST' })
        } catch (e) {
          // 忽略登出请求失败（如 token 已过期），本地清理照常执行
        }
        // 清理 token/userInfo/students/currentStudentId，避免切换账号后残留上一个学员选择
        clearSession()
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
  // V53：onShow 先于 onMounted 执行，必须在这里同步写入 userInfo，
  // 否则首次登录教师进首页时 loadTodayLessons 读到 null 直接把今日课程清空。
  userInfo.value = storedUser || null
  isParent.value = (storedUser?.roleCode || '') !== 'TEACHER'
  loadTodayLessons()
  if ((storedUser?.roleCode || '') !== 'PARENT') return

  const prevStudents = getMyStudents()
  studentsCount.value = prevStudents.length
  // V56：先拿当前缓存与上次渲染签名比对，绑定页/其他 Tab 已改缓存时立即刷新切换器
  const cachedSig = sigOfStudents(prevStudents)
  if (cachedSig !== lastSwitcherSig) {
    switcherKey.value++
    lastSwitcherSig = cachedSig
  }
  // V53：不再“已有学员就跳过”，新绑第 2 个孩子返回首页也要刷新列表与切换器 key
  refreshMyStudents().then(list => {
    studentsCount.value = list.length
    const nextSig = sigOfStudents(list)
    if (nextSig !== lastSwitcherSig) {
      switcherKey.value++
      lastSwitcherSig = nextSig
    }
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
    unreadCount.value = n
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

/* 待办与消息聚合卡片 */
.quick-card {
  margin: 16rpx 24rpx 8rpx;
  padding: 24rpx;
  background: #FFFFFF;
  border-radius: 20rpx;
  box-shadow: 0 4rpx 16rpx rgba(14, 116, 144, 0.08);
}
.quick-card-head { display: flex; align-items: center; justify-content: space-between; }
.quick-card-title { font-size: 30rpx; font-weight: 600; color: #2C2A28; }
.quick-card-badge {
  font-size: 24rpx;
  color: #FFFFFF;
  background: #E11D48;
  border-radius: 999rpx;
  padding: 4rpx 16rpx;
}
.quick-card-badge.is-zero { background: #E5E7EB; color: #8C7E74; }
.quick-card-actions { display: flex; gap: 16rpx; margin-top: 20rpx; flex-wrap: wrap; }
.quick-action {
  flex: 1 1 30%;
  min-width: 180rpx;
  text-align: center;
  padding: 18rpx 8rpx;
  font-size: 26rpx;
  color: #0E7490;
  background: #F0F9FF;
  border-radius: 14rpx;
}

/* 教师今日课程 */
.today-cell { padding: 24rpx 32rpx; }
.today-go {
  font-size: 24rpx;
  color: #0E7490;
  font-weight: 600;
}

/* 分类宫格 */
.quick-grid {
  display: flex;
  flex-wrap: wrap;
  margin: 0 16rpx 8rpx;
}
.grid-item {
  width: 25%;
  display: flex;
  flex-direction: column;
  align-items: center;
  padding: 18rpx 0;
}
.grid-icon {
  width: 88rpx;
  height: 88rpx;
  border-radius: 24rpx;
  display: flex;
  align-items: center;
  justify-content: center;
}
.grid-label {
  margin-top: 10rpx;
  font-size: 24rpx;
  color: #2C2A28;
  text-align: center;
  line-height: 1.3;
}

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
