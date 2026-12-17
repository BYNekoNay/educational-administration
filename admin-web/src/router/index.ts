import { createRouter, createWebHistory, type RouteRecordRaw } from 'vue-router'
import { useAuthStore } from '@/stores/auth'

const routes: RouteRecordRaw[] = [
  {
    path: '/login',
    name: 'Login',
    component: () => import('@/views/login/Login.vue'),
    meta: { title: '登录' }
  },
  {
    path: '/',
    component: () => import('@/components/AppLayout.vue'),
    redirect: '/admin/dashboard',
    children: [
      {
        path: 'admin/dashboard',
        name: 'Dashboard',
        component: () => import('@/views/dashboard/Dashboard.vue'),
        meta: { title: '运营看板', permission: 'menu:dashboard' }
      },
      {
        path: 'admin/users',
        name: 'Users',
        component: () => import('@/views/admin/UserList.vue'),
        meta: { title: '用户管理', permission: 'menu:user' }
      },
      {
        path: 'admin/roles',
        name: 'Roles',
        component: () => import('@/views/admin/RoleList.vue'),
        meta: { title: '角色管理', permission: 'menu:role' }
      },
      {
        path: 'admin/menus',
        name: 'Menus',
        component: () => import('@/views/admin/MenuManagement.vue'),
        meta: { title: '菜单管理', permission: 'menu:menu' }
      },
      {
        path: 'admin/organization',
        name: 'Organization',
        component: () => import('@/views/admin/Organization.vue'),
        meta: { title: '机构配置', permission: 'menu:organization' }
      },
      {
        path: 'admin/logs',
        name: 'OperationLogs',
        component: () => import('@/views/admin/OperationLogs.vue'),
        meta: { title: '操作日志', permission: 'menu:log' }
      },
      {
        path: 'admin/notices',
        name: 'Notices',
        component: () => import('@/views/admin/NoticeList.vue'),
        meta: { title: '公告管理', permission: 'menu:notice' }
      },
      {
        path: 'edu/students',
        name: 'Students',
        component: () => import('@/views/edu/StudentList.vue'),
        meta: { title: '学员管理', permission: 'menu:student' }
      },
      {
        // 学员 360° 详情：沿用学员管理权限码，不新增菜单项
        path: 'edu/students/:id',
        name: 'StudentDetail',
        component: () => import('@/views/edu/StudentDetail.vue'),
        meta: { title: '学员详情', permission: 'menu:student', activeMenu: '/edu/students' }
      },
      {
        path: 'edu/courses',
        name: 'Courses',
        component: () => import('@/views/edu/CourseList.vue'),
        meta: { title: '课程管理', permission: 'menu:course' }
      },
      {
        path: 'edu/classes',
        name: 'Classes',
        component: () => import('@/views/edu/ClassList.vue'),
        meta: { title: '班级管理', permission: 'menu:class' }
      },
      {
        path: 'edu/enrollments',
        name: 'Enrollments',
        component: () => import('@/views/edu/EnrollmentList.vue'),
        meta: { title: '报名管理', permission: 'menu:enrollment' }
      },
      {
        path: 'edu/big-schedule',
        name: 'BigSchedule',
        component: () => import('@/views/edu/BigSchedule.vue'),
        meta: { title: '大课表', permission: 'menu:big-schedule' }
      },
      {
        path: 'edu/schedules',
        name: 'Schedules',
        component: () => import('@/views/edu/ScheduleList.vue'),
        meta: { title: '排课管理', permission: 'menu:schedule' }
      },
      {
        path: 'edu/schedule-templates',
        name: 'ScheduleTemplates',
        component: () => import('@/views/edu/ScheduleTemplateList.vue'),
        meta: { title: '排课模板', permission: 'menu:schedule-template' }
      },
      {
        path: 'edu/evaluations',
        name: 'Evaluations',
        component: () => import('@/views/edu/EvaluationList.vue'),
        meta: { title: '家长评价', permission: 'menu:evaluation' }
      },
      {
        path: 'edu/adjust-audit',
        name: 'AdjustAudit',
        component: () => import('@/views/edu/AdjustAudit.vue'),
        meta: { title: '调课审核', permission: 'menu:adjust' }
      },
      {
        path: 'edu/classrooms',
        name: 'Classrooms',
        component: () => import('@/views/edu/ClassroomList.vue'),
        meta: { title: '教室管理', permission: 'menu:classroom' }
      },
      {
        path: 'edu/attendances',
        name: 'Attendances',
        component: () => import('@/views/edu/AttendanceList.vue'),
        meta: { title: '考勤管理', permission: 'menu:attendance' }
      },
      {
        path: 'edu/exams',
        name: 'Exams',
        component: () => import('@/views/edu/ExamList.vue'),
        meta: { title: '考级管理', permission: 'menu:exam' }
      },
      {
        path: 'edu/lead-trial',
        name: 'LeadTrial',
        component: () => import('@/views/edu/LeadTrial.vue'),
        meta: { title: '潜客与试听', permission: 'menu:lead-trial' }
      },
      {
        path: 'edu/teachers',
        name: 'Teachers',
        component: () => import('@/views/edu/TeacherList.vue'),
        meta: { title: '教师管理', permission: 'menu:teacher' }
      },
      {
        path: 'edu/teacher-leaves',
        name: 'TeacherLeaves',
        component: () => import('@/views/edu/TeacherLeaveList.vue'),
        meta: { title: '教师请假', permission: 'menu:teacher-leave' }
      },
      {
        path: 'edu/teaching-hub',
        name: 'TeachingHub',
        component: () => import('@/views/edu/TeachingHub.vue'),
        meta: { title: '教学成果中心', permission: 'menu:teaching-hub' }
      },
      {
        // 强制改密落地页：不设 permission，任何登录用户都可达
        path: 'change-password',
        name: 'ChangePassword',
        component: () => import('@/views/auth/ChangePassword.vue'),
        meta: { title: '修改密码' }
      },
      {
        path: 'finance/payments',
        name: 'Payments',
        component: () => import('@/views/finance/PaymentList.vue'),
        meta: { title: '收费管理', permission: 'menu:payment' }
      },
      {
        path: 'finance/refunds',
        name: 'Refunds',
        component: () => import('@/views/finance/RefundList.vue'),
        meta: { title: '退费管理', permission: 'menu:refund' }
      },
      {
        path: 'finance/lesson-accounts',
        name: 'LessonAccounts',
        component: () => import('@/views/finance/LessonAccountList.vue'),
        meta: { title: '课时账户', permission: 'menu:lesson-account' }
      },
      {
        path: 'finance/lesson-flows',
        name: 'LessonFlows',
        component: () => import('@/views/finance/LessonFlowList.vue'),
        meta: { title: '课时流水', permission: 'menu:lesson-flow' }
      },
      {
        path: 'finance/salaries',
        name: 'Salaries',
        component: () => import('@/views/finance/SalaryList.vue'),
        meta: { title: '薪资管理', permission: 'menu:salary' }
      },
      {
        path: 'finance/pricing',
        name: 'Pricing',
        component: () => import('@/views/finance/PricingManage.vue'),
        meta: { title: '套餐与优惠', permission: 'menu:pricing' }
      },
      {
        path: 'finance/reconciliation',
        name: 'FinanceReconciliation',
        component: () => import('@/views/finance/FinanceReconciliation.vue'),
        meta: { title: '财务对账', permission: 'menu:finance-report' }
      }
    ]
  },
  {
    // catch-all：未知路径显示 404 页（不再静默 redirect 回看板，避免"地址打错却以为操作生效"）
    path: '/:pathMatch(.*)*',
    component: () => import('@/views/error/NotFound.vue'),
    meta: { title: '页面不存在' }
  }
]

const router = createRouter({
  history: createWebHistory(),
  routes
})

// 防止无限重定向：记录连续跳转次数
let redirectCount = 0
const MAX_REDIRECTS = 5

router.beforeEach((to, _from, next) => {
  const authStore = useAuthStore()

  // 安全阀：连续跳转过多说明出现了循环，强制清除登录态并展示登录页
  if (redirectCount > MAX_REDIRECTS) {
    redirectCount = 0
    authStore.logout()
    next('/login')
    return
  }

  if (to.path === '/login') {
    redirectCount = 0 // 到达登录页，重置计数
    if (authStore.token) {
      redirectCount++
      next('/admin/dashboard')
    } else {
      next()
    }
    return
  }
  if (!authStore.token) {
    redirectCount = 0
    // 携带原目标路径，登录成功后回到用户实际想访问的页面（Login 侧校验合法性）
    next(`/login?redirect=${encodeURIComponent(to.fullPath)}`)
    return
  }

  // 防御：非管理角色（教师/家长）不允许进入后台；ADMIN 为全站只读管理员，可进入但不允许任何写操作。
  // roleCode 缺失（localStorage 被污染/旧版本残留 token）同样视为非法，先清登录态再跳登录页，
  // 否则空角色会绕过校验进入后台，随后每个接口 403 陷入无法退出的死循环。
  // 与 Login.vue 对齐：只拒绝明确属于移动端的教师/家长，RoleList 自定义的管理角色允许进入，
  // 具体页面权限仍由下方 to.meta.permission 把关。
  const MOBILE_ONLY_ROLES = ['TEACHER', 'PARENT']
  if (!authStore.roleCode || MOBILE_ONLY_ROLES.includes(authStore.roleCode)) {
    authStore.logout()
    redirectCount = 0
    next('/login')
    return
  }

  // 优先使用动态权限码检查
  const requiredPermission = to.meta.permission as string | undefined
  if (requiredPermission) {
    if (!authStore.hasPermission(requiredPermission)) {
      if (to.path === '/admin/dashboard') {
        // 看板页都没有权限 → token/权限已失效（或角色未分配任何菜单），清除登录态并携带原因跳转，
        // 由登录页提示用户，避免"登录即被弹回、无任何提示"的静默死循环
        authStore.logout()
        redirectCount = 0
        next('/login?reason=no_permission')
      } else {
        redirectCount++
        next('/admin/dashboard')
      }
      return
    }
  }
  redirectCount = 0
  document.title = (to.meta.title as string) || '教务管理'
  next()
})

export default router
