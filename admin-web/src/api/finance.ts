import request from './request'
import type {
  BatchOperationResult,
  CoursePackageItem,
  LessonAccount,
  LessonAdjustPayload,
  LessonFlow,
  PageData,
  PageParams,
  PaymentReceipt,
  PaymentRecord,
  PricingQuote,
  PromotionItem,
  ReceivableAgingResult,
  ReconciliationResult,
  RefundRecord,
  RenewalConversionResult,
  SalaryAdjustment,
  SalaryBatchResult,
  SalaryRule,
  TeacherSalary,
} from '@/types'

/**
 * 财务域只读下拉（学员/课程/报名/教师）。
 *
 * 财务角色对 /api/edu/* 一律 403，原实现直接调教务接口导致每个财务页面首屏
 * 弹 3~4 次「无权访问该接口」、且 Promise.all 一拒全丢使下拉全空。
 * 这些接口只投影 id 与名称，不暴露手机号。
 */
export const financeOptionApi = {
  teachers: () => request.get<Array<{ id: number; name: string }>>('/finance/options/teachers'),
  courses: () => request.get<Array<{ id: number; name: string; price: number; totalLessons: number }>>('/finance/options/courses'),
  students: () => request.get<Array<{ id: number; name: string }>>('/finance/options/students'),
  enrollments: () => request.get<Array<{
    id: number; studentId: number; courseId: number; status: number; studentName: string; courseName: string
  }>>('/finance/options/enrollments'),
}

/** 统一计价 + 阶梯课时包 + 优惠券（V23） */
export const pricingApi = {
  /** 计价预览：{ courseId, packageId?, promotionCode?, lessons?, studentId? } */
  preview: (data: { courseId: number; packageId?: number | null; promotionCode?: string; lessons?: number; studentId?: number | null }) =>
    request.post<PricingQuote>('/finance/pricing/preview', data),
  packages: (courseId?: number) =>
    request.get<CoursePackageItem[]>('/finance/packages', { params: courseId != null ? { courseId } : {} }),
  createPackage: (data: Partial<CoursePackageItem>) =>
    request.post<CoursePackageItem>('/finance/packages', data),
  updatePackage: (id: number, data: Partial<CoursePackageItem>) =>
    request.put<CoursePackageItem>(`/finance/packages/${id}`, data),
  deletePackage: (id: number) => request.delete<void>(`/finance/packages/${id}`),
  promotions: () => request.get<PromotionItem[]>('/finance/promotions'),
  createPromotion: (data: Partial<PromotionItem>) =>
    request.post<PromotionItem>('/finance/promotions', data),
  updatePromotion: (id: number, data: Partial<PromotionItem>) =>
    request.put<PromotionItem>(`/finance/promotions/${id}`, data),
  togglePromotion: (id: number, status: number) =>
    request.put<PromotionItem>(`/finance/promotions/${id}/status`, null, { params: { status } }),
}

/** 财务对账与续费转化（V24） */
export const financeReportApi = {
  reconciliation: (params: { mode?: string; date?: string; startDate?: string; endDate?: string }) =>
    request.get<ReconciliationResult>('/finance/reports/reconciliation', { params }),
  receivableAging: () => request.get<ReceivableAgingResult>('/finance/reports/receivable-aging'),
  renewalConversion: (days: number) =>
    request.get<RenewalConversionResult>('/finance/reports/renewal-conversion', { params: { days } }),
}

/** 收费管理 */
export const paymentApi = {
  list: (params?: PageParams) => request.get<PageData<PaymentRecord>>('/finance/payments', { params }),
  create: (data: Partial<PaymentRecord>) => request.post<PaymentRecord>('/finance/payments', data),
  // 收费作废/冲正：回冲课时并释放报名，原因必填；confirmWithdraw 用于确认"连带退班"
  voidPayment: (id: number, reason: string, confirmWithdraw = false) =>
    request.post<PaymentRecord>(`/finance/payments/${id}/void`, { reason, confirmWithdraw }),
  /** 电子缴费收据（V17） */
  receipt: (id: number) => request.get<PaymentReceipt>(`/finance/payments/${id}/receipt`),
}

/** 退费管理 */
export const refundApi = {
  list: (params?: PageParams) => request.get<PageData<RefundRecord>>('/finance/refunds', { params }),
  create: (data: Partial<RefundRecord>) => request.post<RefundRecord>('/finance/refunds', data),
  audit: (id: number, data: { status: number; refundAmount?: number; remark?: string }) =>
    request.put<RefundRecord>(`/finance/refunds/${id}/audit`, data),
  /** 退费状态分布（待审/通过/驳回 + 通过金额合计） */
  stats: () => request.get<{ pending: number; approved: number; rejected: number; approvedAmount: number }>(
    '/finance/refunds/stats'),
}

/** 课时账户 */
export const lessonAccountApi = {
  list: (params?: PageParams) => request.get<PageData<LessonAccount>>('/finance/lesson-accounts', { params }),
  get: (id: number) => request.get<LessonAccount>(`/finance/lesson-accounts/${id}`),
  /** 人工调整课时（补课/扣课），返回新写入的课时流水 */
  adjust: (id: number, data: LessonAdjustPayload) =>
    request.post<LessonFlow>(`/finance/lesson-accounts/${id}/adjust`, data),
  /** 按 学员+课程 定位课时账户（收费页「调整课时」入口用，列表里只有学员名没有 accountId） */
  lookup: (studentId: number, courseId: number) =>
    request.get<LessonAccount>('/finance/lesson-accounts/lookup', { params: { studentId, courseId } }),
}

/** 课时流水 */
export const lessonFlowApi = {
  list: (params?: PageParams) => request.get<PageData<LessonFlow>>('/finance/lesson-flows', { params }),
}

/** 薪资管理 */
export const salaryApi = {
  list: (params?: PageParams) => request.get<PageData<TeacherSalary>>('/finance/salaries', { params }),
  calculate: (data: { salaryMonth: string; teacherId?: number; bonusAmount?: number; force?: boolean }) =>
    request.post<TeacherSalary>('/finance/salaries', data),
  calculateBatch: (data: { salaryMonth: string; bonusAmount?: number; force?: boolean }) =>
    request.post<SalaryBatchResult>('/finance/salaries/calculate-batch', data),
  /** 核算前检查：已完成但无有效考勤的课次（teacherId 为空返回全部教师） */
  attendanceGaps: (params: { month: string; teacherId?: number }) =>
    request.get<Array<{
      lessonId: number; classId: number; className: string
      teacherId: number; teacherName: string
      lessonDate: string; startTime?: string; endTime?: string; substitute?: boolean
    }>>('/finance/salaries/attendance-gaps', { params }),
  confirm: (id: number) => request.put<TeacherSalary>(`/finance/salaries/${id}/confirm`),
  pay: (id: number) => request.put<TeacherSalary>(`/finance/salaries/${id}/pay`),
  /** 批量确认（仅待确认可确认，逐条返回失败原因） */
  batchConfirm: (ids: number[]) =>
    request.post<BatchOperationResult>('/finance/salaries/batch-confirm', { ids }),
  /** 批量发放（仅已确认可发放） */
  batchPay: (ids: number[]) =>
    request.post<BatchOperationResult>('/finance/salaries/batch-pay', { ids }),
  void: (id: number) => request.put<TeacherSalary>(`/finance/salaries/${id}/void`),
  rules: (params?: PageParams) => request.get<PageData<SalaryRule>>('/finance/salaries/rules', { params }),
  createRule: (data: Partial<SalaryRule>) => request.post<SalaryRule>('/finance/salaries/rules', data),
  updateRule: (id: number, data: Partial<SalaryRule>) =>
    request.put<SalaryRule>(`/finance/salaries/rules/${id}`, data),
  adjustments: (data: { salaryId: number; adjustAmount: number; reason: string }) =>
    request.post<SalaryAdjustment>('/finance/salaries/adjustments', data),
}