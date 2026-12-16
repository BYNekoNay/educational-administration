/**
 * 管理后台领域类型定义。
 *
 * 与后端实体 / VO 字段保持一致（后端实体见各 modules 下的 entity 目录），
 * 供 API 层与页面组件复用以替代 any。
 */

/** 后端统一响应体 { code, message, data }（响应拦截器已解包 response.data） */
export interface ApiResponse<T = unknown> {
  code: number
  message: string
  data: T
}

/** 分页结构（后端 PageResult） */
export interface PageData<T> {
  records: T[]
  total: number
  pageNum?: number
  pageSize?: number
}

/** 通用分页 / 筛选查询参数 */
export interface PageParams {
  pageNum?: number
  pageSize?: number
  keyword?: string
  sortField?: string
  sortOrder?: string
  [key: string]: string | number | boolean | undefined
}

// ==================== 学员 / 课程 / 班级 ====================

export interface Student {
  id?: number
  name: string
  gender?: number | null
  birthday?: string | null
  school?: string | null
  contactPhone?: string | null
  /** 1=正常，4=已退班 */
  status?: number
  parentName?: string | null
  createTime?: string
  /** 剩余课时合计（列表聚合） */
  remainingLessons?: number | null
  /** 欠课时合计（attendance.arrear_lessons 汇总，非金额） */
  arrears?: number | null
  /** 最近上课日期（yyyy-MM-dd） */
  lastLessonDate?: string | null
  /** 合同状态：SIGNED / PENDING / TERMINATED / NONE */
  contractStatus?: 'SIGNED' | 'PENDING' | 'TERMINATED' | 'NONE' | string | null
}

export interface Course {
  id?: number
  name: string
  category?: string | null
  totalLessons: number
  lessonDuration?: number | null
  price: number
  status?: number
  createTime?: string
}

export interface ClassGroup {
  id?: number
  courseId: number | null
  className: string
  teacherId: number | null
  /** 1=1对1，2=小班，3=大班 */
  classType?: number
  maxStudentCount?: number | null
  startDate?: string | null
  status?: number
  courseName?: string
  teacherName?: string
  currentStudentCount?: number
  /** INC-81：停用班级时同时取消其未上课程（仅请求参数） */
  cancelFutureLessons?: boolean
}

export interface ClassStudent {
  id?: number
  classId?: number
  studentId?: number
  joinTime?: string
  /** 1=在班，2=已转出，3=已退出 */
  status?: number
  studentName?: string
}

// ==================== 报名 / 财务 ====================

export interface Enrollment {
  id?: number
  studentId: number | null
  parentUserId?: number | null
  courseId: number | null
  classId?: number | null
  /** 1=待审核，2=待缴费，3=已完成，4=已拒绝，5=已失效，6=已退费，7=已撤回(家长主动撤回) */
  status?: number
  /** 合同状态（非持久化，列表查询填充）：SIGNED/PENDING/TERMINATED/NONE，未知值前端兜底 */
  contractStatus?: string | null
  auditorId?: number | null
  auditRemark?: string | null
  holdExpireTime?: string | null
  studentName?: string
  courseName?: string
  className?: string
  parentName?: string
  auditorName?: string
  createTime?: string
}

export interface PaymentRecord {
  id?: number
  enrollmentId: number | null
  studentId?: number | null
  courseId?: number | null
  lessonCount: number | null
  amount: number | null
  /** 优惠前原价（V23） */
  originalAmount?: number | null
  /** 优惠合计（套餐 + 优惠券，V23） */
  discountAmount?: number | null
  /** 赠送课时（V23） */
  bonusLessons?: number | null
  packageId?: number | null
  promotionId?: number | null
  unitPrice?: number | null
  bizNo?: string | null
  /** 优惠码（下单入参，V23） */
  promotionCode?: string | null
  payType?: number
  /** 电子收据编号（RCPT-8位流水，V17） */
  receiptNo?: string | null
  /** 缴费类别：1-新报，2-续费（V17） */
  payCategory?: number
  payTime?: string | null
  operatorId?: number | null
  operatorRole?: string | null
  remark?: string | null
  /** 1-正常，2-已作废（V38） */
  status?: number | null
  voidReason?: string | null
  voidTime?: string | null
  voidOperatorId?: number | null
  studentName?: string
  courseName?: string
  createTime?: string
}

export interface RefundRecord {
  id?: number
  studentId: number | null
  paymentRecordId?: number | null
  enrollmentId: number | null
  applicantId?: number | null
  applicantRole?: string
  auditorId?: number | null
  amount?: number | null
  lessonCount?: number | null
  /** 1=待审核，2=已通过，3=已拒绝 */
  status?: number
  studentName?: string
  applicantName?: string
  createTime?: string
}

export interface LessonAccount {
  id?: number
  studentId: number | null
  courseId: number | null
  totalLessons?: number
  remainingLessons?: number
  expireDate?: string | null
  version?: number
  studentName?: string
  courseName?: string
}

export interface LessonFlow {
  id?: number
  accountId?: number
  studentId?: number
  lessonId?: number | null
  /** 1-充值，2-考勤消费，3-回冲，4-退费，5-人工调整 */
  sourceType?: number
  sourceId?: number | null
  changeAmount?: number
  /** 1-增加，2-减少，4-人工调整 */
  changeType?: number
  beforeBalance?: number
  afterBalance?: number
  remark?: string | null
  /** 人工调整幂等键，仅 sourceType=5 时有值 */
  bizNo?: string | null
  studentName?: string
  courseName?: string
  createTime?: string
}

/** 课时人工调整请求体 */
export interface LessonAdjustPayload {
  /** 1-增加课时，2-扣减课时 */
  direction: 1 | 2
  /** 恒为正数，方向由 direction 决定 */
  amount: number
  remark: string
  /** 幂等键：每次打开弹窗生成一次，失败重试复用同一值 */
  bizNo: string
}

export interface SalaryRule {
  id?: number
  teacherId: number | null
  courseId: number | null
  lessonUnitPrice: number | null
  substituteRate?: number
  teacherName?: string
  courseName?: string
}

export interface TeacherSalary {
  id?: number
  teacherId: number | null
  salaryMonth: string
  lessonCount?: number
  substituteCount?: number
  baseAmount?: number
  substituteAmount?: number
  bonusAmount?: number
  totalAmount?: number
  /** 1=待确认，2=已确认，3=已发放，4=已撤销 */
  status?: number
  calcSnapshotTime?: string
  teacherName?: string
  createTime?: string
}

// ==================== 排课 / 考勤 / 学情 ====================

export interface ScheduleLesson {
  id?: number
  classId: number | null
  teacherId: number | null
  classroomId: number | null
  lessonDate: string
  startTime: string
  endTime: string
  /** 1=待上课，2=已完成，3=已取消，4=已调课 */
  status?: number
  /** 结课考勤待补录：0-否 1-是 */
  attendancePending?: number
  sourceLessonId?: number | null
  periodId?: number | null
  periodCount?: number
  className?: string
  teacherName?: string
  classroomName?: string
  courseName?: string
  courseId?: number
  leaveStatus?: number | null
  periodName?: string
}

export interface Classroom {
  id?: number
  name: string
  capacity: number
  campus?: string | null
  status?: number
}

export interface Period {
  id?: number
  name: string
  slotOrder: number
  startTime: string
  endTime: string
}

export interface Attendance {
  id?: number
  lessonId: number | null
  studentId: number | null
  /** 1=到课，2=迟到，3=请假，4=缺勤，5=已作废 */
  status?: number
  deductLessons?: number | null
  checkTime?: string | null
  remark?: string | null
  studentName?: string
  lessonInfo?: string
}

export interface Homework {
  id?: number
  lessonId: number | null
  teacherId?: number | null
  content?: string | null
  attachmentUrl?: string | null
  /** 作业截止时间（V37，yyyy-MM-dd HH:mm:ss） */
  deadline?: string | null
  createTime?: string
}

export interface LearningRecord {
  id?: number
  lessonId: number | null
  studentId: number | null
  teacherComment?: string | null
  growthTag?: string | null
  studentName?: string
}

export interface LeaveRequest {
  id?: number
  studentId: number | null
  parentUserId?: number | null
  lessonDate?: string
  scheduleId?: number | null
  reason?: string | null
  /** 1=待审核，2=已通过，3=已拒绝 */
  status?: number
  auditUserId?: number | null
  auditRemark?: string | null
  studentName?: string
  courseName?: string
}

// ==================== 系统 / 权限 / 运营 ====================

export interface UserInfo {
  id?: number
  username: string
  realName?: string
  phone?: string | null
  roleCode: string
  status?: number
  lastLoginTime?: string | null
  createTime?: string
  /** 教师可授课程 ID（/edu/teachers 回填） */
  specialtyCourseIds?: number[]
  /** 教师可授课程明细（/edu/teachers 回填） */
  specialties?: Course[]
  /** 入职日期（仅教师角色，yyyy-MM-dd） */
  hireDate?: string
}

export interface RoleInfo {
  id: number
  roleCode: string
  roleName: string
}

/** 教师下拉项（GET /edu/teachers，User 实体回填 specialties） */
export type TeacherInfo = UserInfo

/** 教师管理列表行（GET /edu/teachers/page） */
export interface TeacherListItem {
  id: number
  username: string
  realName?: string
  phone?: string | null
  hireDate?: string | null
  leaveDate?: string | null
  status?: number
  mustChangePassword?: number | null
  /** 在职 / 将于 X 离职 / 已过离职日未停用 / 已离职 */
  statusLabel?: string
  /** success / warning / danger / info */
  statusType?: string
  /** 1-对外展示，0-不展示 */
  teacherPublic?: number | null
  teacherBio?: string | null
  teacherAvatarUrl?: string | null
  teacherYears?: number | null
  teacherEducation?: string | null
  teacherQualification?: string | null
  teacherStyle?: string | null
  teacherHonors?: string | null
  specialtyCourseIds?: number[]
  specialties?: Course[]
}

/** 教师详情中的任教班级行 */
export interface TeachingClassVO {
  classId: number
  className?: string
  courseName?: string
  /** 当前任教：在班学员数 */
  studentCount?: number
  /** 历史任教：该班已完成课次数 */
  lessonCount?: number
  /** 历史任教：最后一节课日期 */
  lastLessonDate?: string | null
}

/** 教师详情（GET /edu/teachers/{id}） */
export interface TeacherDetail extends TeacherListItem {
  currentClasses?: TeachingClassVO[]
  historyClasses?: TeachingClassVO[]
}

/** 学员已绑定家长展示对象（后端 ParentBindingVO） */
export interface ParentBinding {
  id?: number
  parentUserId?: number
  realName?: string
  username?: string
  phone?: string | null
  /** 与学员的关系（父亲/母亲等） */
  relation?: string | null
}

/** 薪资调整记录 */
export interface SalaryAdjustment {
  id?: number
  teacherSalaryId: number
  adjustAmount: number
  reason: string
  operatorId?: number
  createTime?: string
}

/** 批量操作失败明细（报名批量通过 / 薪资批量确认/发放等共用） */
export interface BatchFailureItem {
  id?: number
  message?: string
  teacherId?: number
  teacherName?: string
  reason?: string
}

/** 批量操作结果统计（successCount 成功，failCount 失败；兼容 failedCount/errors 旧命名） */
export interface BatchOperationResult {
  successCount?: number
  failCount?: number
  failedCount?: number
  failures?: BatchFailureItem[]
  errors?: BatchFailureItem[]
}

/** 批量结算结果 */
export interface SalaryBatchResult {
  salaryMonth?: string
  totalTeachers?: number
  successCount?: number
  failedCount?: number
  totalAmount?: number
  errors?: Array<{ teacherId?: number; teacherName?: string; reason?: string }>
}

/** 看板指标卡 */
export interface DashboardCards {
  activeStudents?: number
  monthlyLessons?: number
  monthlyRevenue?: number
  attendanceRate?: number
}

/** 看板：月度课时趋势点（后端 Map: month/count） */
export interface LessonTrendPoint {
  month: string
  count: number
}

/** 看板：月度营收趋势点（后端 Map: month/amount） */
export interface RevenueTrendPoint {
  month: string
  amount: number
}

/** 看板：月度到课率趋势点（后端 Map: month/rate） */
export interface AttendanceTrendPoint {
  month: string
  rate: number
}

/** 看板数据（后端 Map：cards 指标卡 + charts 图表数据） */
export interface DashboardStats {
  cards?: DashboardCards
  charts?: {
    lessonTrend?: LessonTrendPoint[]
    revenueTrend?: RevenueTrendPoint[]
    attendanceTrend?: AttendanceTrendPoint[]
  }
  [key: string]: unknown
}

/** 待办工作台分类（后端 DashboardTodoService.TodoCategory） */
export interface TodoCategory {
  key: string
  label: string
  count: number
  visible: boolean
  /** null = 不跳路由（如风险面板，前端切换页签） */
  route: string | null
  query: Record<string, unknown>
}

/** 待办工作台摘要条目（后端 DashboardTodoService.TodoItem） */
export interface TodoItem {
  key: string
  bizId: number | null
  title: string
  detail: string
  createTime: string | null
  route: string | null
  query: Record<string, unknown>
}

/** 待办工作台聚合响应 */
export interface TodoBoard {
  categories: TodoCategory[]
  items: TodoItem[]
}

// ==================== 流失预警 ====================

/** 流失预警汇总（后端 RiskSummaryVO） */
export interface RiskSummary {
  total?: number
  high?: number
  medium?: number
  low?: number
  byLevel?: Array<{ level?: string; count?: number }>
}

/** 流失预警名单行（后端 RiskStudentVO） */
export interface RiskStudentRow {
  studentId?: number
  studentName?: string
  classId?: number | null
  className?: string
  courseId?: number | null
  courseName?: string
  riskScore?: number
  /** HIGH / MEDIUM / LOW */
  riskLevel?: string
  f1?: number
  f2?: number
  f3?: number
  f4?: number
  f5?: number
  /** 最近到课/迟到日期（null=从未到课） */
  lastAttendDate?: string | null
  scheduledCount28d?: number
  absentCount28d?: number
  absenceRate28d?: number
  remainingLessons?: number
  totalLessons?: number
  expireDate?: string | null
  daysToExpire?: number
  suggestedAction?: string
  /** 0-待跟进 1-已跟进 2-暂不跟进（null=从未标记） */
  followUpStatus?: number | null
  followUpRemark?: string | null
}

/** 流失评分回测明细（后端 RiskBacktestItemVO） */
export interface RiskBacktestItem {
  rank: number
  studentId?: number
  studentName?: string
  classId?: number | null
  className?: string
  churned: boolean
  referenceDate?: string | null
  riskScore?: number
  riskLevel?: string
  f1?: number
  f2?: number
  f3?: number
  f4?: number
  f5?: number
  lastAttendDate?: string | null
  scheduledCount?: number
  absentCount?: number
  remainingLessons?: number
  expireDate?: string | null
}

/** 流失评分回测结果（后端 RiskBacktestVO） */
export interface RiskBacktest {
  churnSampleSize: number
  activeSampleSize: number
  totalSampleSize: number
  sampleStartDate?: string | null
  sampleEndDate?: string | null
  sufficient: boolean
  minChurnSampleSize: number
  message?: string
  highRiskHitRate?: number | null
  highRiskCoverage?: number | null
  top20Recall?: number | null
  highRiskCount: number
  highRiskChurnCount: number
  top20Count: number
  top20ChurnCount: number
  items: RiskBacktestItem[]
  methodology?: string
}

/** 风险跟进历史流水（V26） */
export interface RiskFollowupLogItem {
  id?: number
  studentId?: number
  riskLevel?: string | null
  riskScore?: number | null
  followUpStatus?: number
  resultType?: string | null
  remark?: string | null
  operatorId?: number
  nextFollowUpAt?: string | null
  createTime?: string
}

/** 教学成果中心：作业巡检行（V26） */
export interface TeachingHomeworkRow {
  id?: number
  lessonId?: number
  classId?: number | null
  className?: string
  courseId?: number | null
  courseName?: string
  teacherId?: number
  teacherName?: string
  content?: string
  attachmentUrl?: string | null
  /** 作业截止时间（V37） */
  deadline?: string | null
  createTime?: string
  expectedCount?: number
  submittedCount?: number
  pendingReviewCount?: number
  reviewedCount?: number
  submitRate?: number
}

/** 教学成果中心：课堂瞬间监管行（V26） */
export interface TeachingMomentRow {
  id?: number
  classId?: number
  className?: string
  lessonId?: number | null
  teacherId?: number
  teacherName?: string
  content?: string
  imageUrls?: string | null
  status?: number
  createTime?: string
}

/** 教学成果中心：成长报告监管行（V26） */
export interface TeachingGrowthReportRow {
  id?: number
  studentId?: number
  studentName?: string
  periodType?: number
  periodStart?: string
  periodEnd?: string
  status?: number
  version?: number
  teacherComment?: string
  publishedAt?: string
  createTime?: string
}

// ==================== 请求载荷 ====================

/** 新建用户（后端 CreateUserRequest） */
export interface CreateUserPayload {
  username: string
  password: string
  realName: string
  phone?: string
  roleCode: string
  specialtyCourseIds?: number[]
  /** 入职日期（仅 TEACHER 生效） */
  hireDate?: string
}

/** 更新用户（后端 UpdateUserRequest，字段均可选） */
export interface UpdateUserPayload {
  username?: string
  realName?: string
  phone?: string
  roleCode?: string
  specialtyCourseIds?: number[]
  /** 入职日期（仅教师生效；传空不覆盖已有值） */
  hireDate?: string
}

/** 角色权限查询结果 */
export interface RolePermissionResult {
  roleId?: number
  roleCode: string
  permissionCodes: string[]
}

export interface MenuItem {
  id: number
  parentId: number
  menuName: string
  icon: string | null
  path: string | null
  permissionCode: string | null
  sortOrder: number
  visible: number
  children?: MenuItem[]
}

/** 操作日志（后端 OperationLog 实体 + operatorName 回填） */
export interface OperationLog {
  id: number
  operatorId: number
  operatorName?: string
  module: string
  operation: string
  ip?: string | null
  targetType?: string | null
  targetId?: number | null
  createTime: string
}

/** 系统业务参数（V27） */
export interface SysConfigItem {
  configKey: string
  configValue: string
  valueType: string
  groupCode: string
  description: string
  editable: number
  operatorId?: number | null
  updateTime?: string
}

export interface PermissionItem {
  id?: number
  permissionCode: string
  path?: string | null
  /** 1=菜单，2=接口 */
  type: number
}

export interface Organization {
  id?: number
  orgName: string
  campus?: string | null
  contactPhone?: string | null
  address?: string | null
}

export interface Notice {
  id?: number
  title: string
  content?: string | null
  receiverType?: string
  receiverId?: number | null
  noticeType?: number
  publishTime?: string | null
  createTime?: string
}

export interface NotificationItem {
  id?: number
  userId?: number
  type: string
  title: string
  content?: string | null
  relatedId?: number | null
  isRead?: number
  createTime?: string
}

export interface ExamLevel {
  id?: number
  name: string
  levelName: string
  examDate?: string | null
  fee?: number
}

export interface ExamSignup {
  id?: number
  examId: number
  studentId: number
  score?: number | null
  certificateNo?: string | null
  certificateFileUrl?: string | null
  /** 发证时间（V16，ISO 字符串） */
  certificateIssuedAt?: string | null
  /** 1=已报名，2=已考试，3=已发证 */
  status?: number
  /** 证书状态：1-有效，2-已撤销（V38） */
  certificateStatus?: number | null
  studentName?: string
  examName?: string
}

/** 考级报名表单模型（examId/studentId 未选择时为 null，仅用于弹窗表单，非接口返回） */
export interface ExamSignupForm extends Omit<Partial<ExamSignup>, 'examId' | 'studentId'> {
  examId: number | null
  studentId: number | null
}

/** 电子缴费收据（V17，家长端与管理后台共用） */
export interface PaymentReceipt {
  receiptNo?: string
  paymentNo?: number
  orgName?: string
  campus?: string
  contactPhone?: string
  address?: string
  studentName?: string
  courseName?: string
  payCategoryText?: string
  lessonCount?: number
  unitPrice?: number | null
  amount?: number
  /** 优惠前原价（V23） */
  originalAmount?: number | null
  /** 优惠合计（V23） */
  discountAmount?: number | null
  /** 赠送课时（V23） */
  bonusLessons?: number | null
  packageName?: string | null
  promotionName?: string | null
  payTypeText?: string
  payTime?: string
  status?: 'VALID' | 'INVALID'
}

/** 阶梯课时包（V23） */
export interface CoursePackageItem {
  id?: number
  courseId: number
  courseName?: string
  name?: string
  lessonCount: number
  price: number
  giftLessons?: number
  status?: number
}

/** 优惠券（V23） */
export interface PromotionItem {
  id?: number
  code: string
  name: string
  /** 1=满减，2=折扣，3=赠课 */
  type: number
  discountAmount?: number | null
  discountRate?: number | null
  bonusLessons?: number | null
  minAmount?: number
  validFrom: string
  validTo: string
  totalQuota?: number | null
  perStudentLimit?: number
  usedCount?: number
  quotaReturnOnRefund?: number
  status?: number
}

/** 统一计价结果（V23） */
export interface PricingQuote {
  courseId: number
  purchasedLessons: number
  originalAmount: number
  packageDiscount: number
  promotionDiscount: number
  bonusLessons: number
  totalLessons: number
  payable: number
  unitPrice: number
  packageId?: number | null
  packageName?: string | null
  promotionId?: number | null
  promotionCode?: string | null
  promotionName?: string | null
}

// ==================== 财务对账（V24） ====================

export interface ReconciliationPayMethod {
  payType: number
  payMethod: string
  count: number
  amount: number
  ratio: number
}

export interface ReconciliationDailyItem {
  date: string
  income: number
  refund: number
  net: number
}

export interface ReconciliationResult {
  mode: string
  startDate: string
  endDate: string
  grossPayment: number
  totalDiscount: number
  totalRefund: number
  netRevenue: number
  paymentCount: number
  refundCount: number
  redemptionCount: number
  revokedRedemptionCount: number
  payMethodBreakdown: ReconciliationPayMethod[]
  dailyItems: ReconciliationDailyItem[]
}

export interface AgingBucket {
  bucket: string
  count: number
  amount: number
}

export interface ReceivableAgingResult {
  status: number
  totalCount: number
  totalAmount: number
  buckets: AgingBucket[]
}

export interface RenewalConversionResult {
  windowDays: number
  reminderCount: number
  remindedStudents: number
  readStudents: number
  convertedStudents: number
  conversionRate: number
  convertedAmount: number
}

/** 补课安排（V18，管理端分页/家长端列表/候选课次共用） */
export interface MakeupItem {
  id?: number
  leaveRequestId?: number
  studentId?: number
  studentName?: string
  courseName?: string
  targetScheduleId?: number
  classId?: number
  className?: string
  teacherName?: string
  classroomId?: number
  classroomName?: string
  targetDate?: string
  startTime?: string
  endTime?: string
  /** 0-待补课，1-已完成，2-已取消；候选课次为空 */
  status?: number
  remark?: string
  completedAt?: string
  createdAt?: string
}

/** 学籍异动日志（V18） */
export interface StudentStatusLogItem {
  id?: number
  studentId?: number
  changeType?: 1 | 2 | 3
  fromStatus?: number
  toStatus?: number
  fromClassId?: number
  toClassId?: number
  fromClassName?: string
  toClassName?: string
  suspendStartDate?: string
  suspendEndDate?: string
  extendedDays?: number
  reason?: string
  operatorName?: string
  createdAt?: string
}

/** 潜客线索（V19） */
export interface LeadInfoItem {
  id?: number
  studentName?: string
  parentName?: string
  parentPhone?: string
  ageOrGrade?: string
  interestedCourseId?: number
  courseName?: string
  /** 1-线上H5，2-老生转介绍，3-自然进店，4-其他 */
  sourceChannel?: number
  /** 0-新线索，1-跟进中，2-已约试听，3-已试听，4-已转化，5-已关闭 */
  status?: number
  advisorUserId?: number
  advisorName?: string
  nextFollowUpAt?: string
  convertedStudentId?: number
  convertedEnrollmentId?: number
  remark?: string
  createdAt?: string
}

/** 线索跟进记录（V19） */
export interface LeadFollowUpItem {
  id?: number
  leadId?: number
  operatorId?: number
  /** 1-电话，2-微信，3-到店，4-其他 */
  followMethod?: number
  content?: string
  nextFollowUpAt?: string
  createdAt?: string
}

/** 试听预约（V19） */
export interface TrialBookingItem {
  id?: number
  leadId?: number
  parentUserId?: number
  studentName?: string
  parentName?: string
  parentPhone?: string
  courseId?: number
  scheduleId?: number
  preferredDate?: string
  /** 0-待确认，1-已确认，2-已到店试听，3-爽约，4-已取消 */
  status?: number
  feedback?: string
  operatorId?: number
  checkedInAt?: string
  createdAt?: string
}

/** 招生转化漏斗（V19） */
export interface LeadFunnel {
  totalLeads?: number
  bookedTrials?: number
  visitedTrials?: number
  converted?: number
  bookingRate?: number
  visitRate?: number
  conversionRate?: number
  sourceDistribution?: {
    onlineH5?: number
    referral?: number
    walkIn?: number
    other?: number
  }
}

export interface LoginResult {
  token: string
  userId: number
  username: string
  realName: string
  roleCode: string
  permissions: string[]
}

// ==================== 请求载荷 / 列表 VO ====================

export interface RoomBooking {
  id?: number
  classroomId: number | null
  startTime: string
  endTime: string
  purpose?: string | null
  applicantId?: number | null
  classroomName?: string
}

/** 调课申请列表 VO（含课次关联信息） */
export interface AdjustRequestVO {
  id?: number
  lessonId?: number
  expectTime?: string | null
  reason?: string | null
  status?: number
  auditRemark?: string | null
  createTime?: string
  /** 课次所属班级/教师/教室（悬浮小课表按班级+日期查询） */
  classId?: number
  teacherId?: number
  classroomId?: number
  lessonDate?: string
  startTime?: string
  endTime?: string
  className?: string
  courseName?: string
  classroomName?: string
  teacherName?: string
  periodId?: number | null
  periodCount?: number
  periodName?: string
  /** V22：指定代课教师（null=普通调课） */
  targetTeacherId?: number | null
  targetTeacherName?: string
  /** V22：来源教师请假单ID（非空表示教师请假批量代课） */
  leaveId?: number | null
}

/** 教师请假单（V22） */
export interface TeacherLeaveItem {
  id?: number
  teacherId: number
  teacherName?: string
  startDate: string
  endDate: string
  reason: string
  /** 1=待审核，2=全部已安排，3=已驳回，4=部分已安排，5=已关闭 */
  status: number
  snapshotLessonIds?: string | null
  totalLessonCount?: number
  resolvedLessonCount?: number
  auditorId?: number | null
  auditRemark?: string | null
  lastResolvedAt?: string | null
  createTime?: string
}

/** 候选代课教师（三级池） */
export interface CandidateTeacher {
  teacherId: number
  teacherName: string
  /** 1=精确课程，2=同学科，3=兜底 */
  tier: number
  tierLabel: string
  matchedCourseName?: string | null
  conflicted?: boolean
  conflictText?: string | null
}

/** 请假时段内受影响课次 */
export interface AffectedLesson {
  lessonId: number
  classId: number
  className?: string
  courseId?: number
  courseName?: string
  lessonDate: string
  startTime: string
  endTime: string
  periodName?: string
  classroomName?: string
  teacherId: number
  teacherName?: string
  pendingAdjust: boolean
  candidates: CandidateTeacher[]
}

/** 批量代课三段式结果 */
export interface LeaveDispatchResult {
  resolvedCount: number
  skippedCount: number
  failedCount: number
  status: number
  totalLessonCount: number
  resolvedLessonCount: number
  details: Array<{
    lessonId: number
    result: 'RESOLVED' | 'SKIPPED' | 'FAILED'
    message?: string
    substituteLessonId?: number | null
    targetTeacherId?: number | null
  }>
}

/** 自动排课请求（后端 AutoScheduleRequest） */export interface AutoScheduleRequest {
  classId: number
  teacherId: number
  classroomId?: number | null
  startDate: string
  endDate: string
  startTime: string
  endTime: string
  weekdays?: number[]
  lessonCount: number
}

/** 智能排课单条结果：课次 + 排课依据 */
export interface AutoScheduleItem {
  lesson: ScheduleLesson
  /** 容量最省教室 / 避开 N 个冲突 / 教师单日上限顺延 */
  reason: string
}

/** 智能排课结果（后端 AutoScheduleResultVO） */
export interface AutoScheduleResult {
  requestedCount: number
  generatedCount: number
  items: AutoScheduleItem[]
}

/** 拖拽快速调课请求（后端 QuickAdjustRequest） */
export interface QuickAdjustPayload {
  lessonDate: string
  startTime: string
  endTime: string
  reason?: string
}

/** 排课冲突检测结果 */
export interface ConflictCheckResult {
  conflicts: string[]
  hasConflict: boolean
}

/** 快速调课通知影响范围 */
export interface NotifyScope {
  teacherId?: number | null
  teacherName?: string
  parentCount?: number
}

/** 分页 + 筛选的排课查询参数 */
export interface ScheduleQueryParams extends PageParams {
  courseId?: number
  classId?: number
  teacherId?: number
  classroomId?: number
  status?: number
  dateFrom?: string
  dateTo?: string
}