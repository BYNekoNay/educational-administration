import { vi } from 'vitest'

export function makeResolve(data: any) {
  return vi.fn().mockResolvedValue({ data })
}

const emptyPage = { records: [], total: 0, pageNum: 1, pageSize: 10 }

export function createAuthApiMocks() {
  return {
    authApi: {
      login: makeResolve({ token: 'fake-token', userId: 1, username: 'admin', realName: '管理员', roleCode: 'SUPER_ADMIN' }),
      logout: makeResolve({}),
    },
    userApi: {
      list: makeResolve(emptyPage),
      create: makeResolve({}),
      update: makeResolve({}),
      updateStatus: makeResolve({}),
    },
    roleApi: {
      list: makeResolve([{ id: 1, roleCode: 'SUPER_ADMIN', roleName: '超级管理员' }]),
      permissions: makeResolve({ roleId: 1, roleCode: 'SUPER_ADMIN', permissionCodes: [] }),
      updatePermissions: makeResolve({}),
      create: makeResolve({}),
      update: makeResolve({}),
      delete: makeResolve({}),
    },
    permissionApi: {
      list: makeResolve([{ permissionCode: 'menu:dashboard' }]),
      getById: makeResolve({}),
      create: makeResolve({}),
      update: makeResolve({}),
      delete: makeResolve({}),
    },
    menuApi: {
      tree: makeResolve([]),
      getById: makeResolve({}),
      create: makeResolve({}),
      update: makeResolve({}),
      delete: makeResolve({}),
    },
    organizationApi: {
      get: makeResolve({ name: '测试机构', address: '' }),
      update: makeResolve({}),
    },
    dashboardApi: {
      get: makeResolve({ cards: { activeStudents: 100, monthlyLessons: 50, monthlyRevenue: 50000, attendanceRate: 95 }, charts: { lessonTrend: [], revenueTrend: [], attendanceTrend: [] } }),
      todos: makeResolve({ categories: [], items: [] }),
      leadFunnel: makeResolve({ totalLeads: 20, bookedTrials: 12, visitedTrials: 8, converted: 5, bookingRate: 60, visitRate: 40, conversionRate: 25, sourceDistribution: { onlineH5: 10, referral: 5, walkIn: 3, other: 2 } }),
    },
    statisticsApi: {
      teacherWorkload: makeResolve([]),
      studentLoss: makeResolve([]),
      classActivity: makeResolve([]),
      courseProfit: makeResolve([]),
      paymentRate: makeResolve([]),
      riskWarnings: makeResolve({ records: [], total: 0, pageNum: 1, pageSize: 10 }),
      riskSummary: makeResolve({ total: 0, high: 0, medium: 0, low: 0, byLevel: [] }),
      riskFollowUp: makeResolve({}),
      riskNotify: makeResolve({ parentCount: 0, notifiedParentCount: 0 }),
      riskFollowupLogs: makeResolve([]),
    },
    noticeApi: {
      list: makeResolve(emptyPage),
      create: makeResolve({}),
      update: makeResolve({}),
      delete: makeResolve({}),
    },
    operationLogApi: {
      list: makeResolve(emptyPage),
    },
    sysConfigApi: {
      list: makeResolve([
        { configKey: 'enrollment.hold_hours', configValue: '24', valueType: 'INT', groupCode: 'BUSINESS', description: '报名留位小时', editable: 1 },
      ]),
      update: makeResolve({}),
    },
  }
}

export function createEduApiMocks() {
  return {
    studentApi: {
      list: makeResolve(emptyPage),
      getById: makeResolve({}),
      create: makeResolve({}),
      update: makeResolve({}),
      delete: makeResolve({}),
      bindParent: makeResolve({}),
      transfer: makeResolve({}),
      withdraw: makeResolve({}),
    },
    courseApi: {
      list: makeResolve(emptyPage),
      getById: makeResolve({}),
      create: makeResolve({}),
      update: makeResolve({}),
      delete: makeResolve({}),
    },
    classApi: {
      list: makeResolve(emptyPage),
      getById: makeResolve({}),
      create: makeResolve({}),
      update: makeResolve({}),
      delete: makeResolve({}),
      students: makeResolve(emptyPage),
      addStudent: makeResolve({}),
      removeStudent: makeResolve({}),
    },
    scheduleApi: {
      list: makeResolve(emptyPage),
      getById: makeResolve({}),
      create: makeResolve({}),
      update: makeResolve({}),
      delete: makeResolve({}),
      checkConflict: makeResolve({}),
      batchCreate: makeResolve({}),
      autoSchedule: makeResolve([]),
      quickAdjust: makeResolve({}),
      notifyScope: makeResolve({ teacherId: 0, teacherName: '', parentCount: 0 }),
    },
    teacherApi: {
      list: makeResolve([]),
    },
    periodApi: {
      list: makeResolve([]),
      create: makeResolve({}),
      update: makeResolve({}),
      delete: makeResolve({}),
    },
    attendanceApi: {
      list: makeResolve(emptyPage),
      getById: makeResolve({}),
      create: makeResolve({}),
      delete: makeResolve({}),
    },
    classroomApi: {
      list: makeResolve(emptyPage),
      getById: makeResolve({}),
      create: makeResolve({}),
      update: makeResolve({}),
      delete: makeResolve({}),
      roomBookings: makeResolve(emptyPage),
      createRoomBooking: makeResolve({}),
      cancelRoomBooking: makeResolve({}),
    },
    teachingHubApi: {
      homeworks: makeResolve(emptyPage),
      submissions: makeResolve([]),
      moments: makeResolve(emptyPage),
      hideMoment: makeResolve({}),
      growthReports: makeResolve(emptyPage),
    },
    enrollmentApi: {
      list: makeResolve(emptyPage),
      getById: makeResolve({}),
      create: makeResolve({}),
      update: makeResolve({}),
      delete: makeResolve({}),
      audit: makeResolve({}),
    },
    adjustApi: {
      list: makeResolve(emptyPage),
      create: makeResolve({}),
      audit: makeResolve({}),
    },
    leaveRequestApi: {
      list: makeResolve(emptyPage),
      audit: makeResolve({}),
    },
    examApi: {
      levels: makeResolve(emptyPage),
      createLevel: makeResolve({}),
      updateLevel: makeResolve({}),
      deleteLevel: makeResolve({}),
      signups: makeResolve(emptyPage),
      signup: makeResolve({}),
      score: makeResolve({}),
    },
  }
}

export function createFinanceApiMocks() {
  return {
    // 财务域只读下拉（财务角色对 /edu/* 403 后，SalaryList/PaymentList/RefundList 首屏改调的专用接口）
    financeOptionApi: {
      teachers: makeResolve([]),
      courses: makeResolve([]),
      students: makeResolve([]),
      enrollments: makeResolve([]),
    },
    paymentApi: {
      list: makeResolve(emptyPage),
      create: makeResolve({}),
    },
    refundApi: {
      list: makeResolve(emptyPage),
      create: makeResolve({}),
      audit: makeResolve({}),
      stats: makeResolve({ pending: 0, approved: 0, rejected: 0, approvedAmount: 0 }),
    },
    lessonAccountApi: {
      list: makeResolve(emptyPage),
      get: makeResolve({}),
      adjust: makeResolve({}),
      lookup: makeResolve({}),
    },
    lessonFlowApi: {
      list: makeResolve(emptyPage),
    },
    salaryApi: {
      list: makeResolve(emptyPage),
      calculate: makeResolve({ lessonCount: 0, substituteCount: 0, totalAmount: 0 }),
      calculateBatch: makeResolve({ totalTeachers: 0, successCount: 0, failedCount: 0, totalAmount: 0, successes: [], errors: [] }),
      confirm: makeResolve({}),
      pay: makeResolve({}),
      void: makeResolve({}),
      rules: makeResolve(emptyPage),
      createRule: makeResolve({}),
      updateRule: makeResolve({}),
      adjustments: makeResolve({}),
    },
  }
}
