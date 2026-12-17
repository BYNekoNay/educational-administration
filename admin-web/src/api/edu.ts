import request from './request'
import type {
  AdjustRequestVO,
  AffectedLesson,
  Attendance,
  AutoScheduleRequest,
  AutoScheduleResult,
  BatchOperationResult,
  ClassGroup,
  ClassStudent,
  Classroom,
  ConflictCheckResult,
  Course,
  Enrollment,
  ExamLevel,
  ExamSignup,
  Homework,
  LeadFollowUpItem,
  LeadInfoItem,
  LeaveDispatchResult,
  LeaveRequest,
  MakeupItem,
  NotifyScope,
  PageData,
  PageParams,
  ParentBinding,
  Period,
  QuickAdjustPayload,
  RoomBooking,
  ScheduleLesson,
  ScheduleQueryParams,
  Student,
  TeacherDetail,
  TeacherInfo,
  TeacherLeaveItem,
  TeacherListItem,
  TeachingGrowthReportRow,
  TeachingHomeworkRow,
  TeachingMomentRow,
  TrialBookingItem,
  UserInfo,
} from '@/types'

/** 学员 360° 画像（管理端详情页一次性聚合，字段与后端 Map 输出一致） */
export interface StudentPortrait {
  student: Student
  parents: ParentBinding[]
  classes: Array<{ classId: number; className: string; courseName: string; joinTime?: string }>
  enrollments: Array<Record<string, any>>
  lessonAccounts: Array<Record<string, any>>
  lessonFlows: Array<Record<string, any>>
  attendances: Array<Record<string, any>>
  lessonInfo: Record<string, any>
  leaves: Array<Record<string, any>>
  makeups: Array<Record<string, any>>
  exams: Array<Record<string, any>>
  homeworks: Array<Record<string, any>>
  learningRecords: Array<Record<string, any>>
  /** 阶段成长报告（V21，含草稿与已发布） */
  growthReports: Array<Record<string, any>>
  statusLogs: Array<Record<string, any>>
}

/** 学员管理 */
export const studentApi = {
  /** 列表筛选：keyword / status / classId / teacherId */
  list: (params?: PageParams & { status?: number; classId?: number; teacherId?: number }) =>
    request.get<PageData<Student>>('/edu/students', { params }),
  getById: (id: number) => request.get<Student>(`/edu/students/${id}`),
  /** 360° 画像：基本信息 + 家长 + 班级 + 报名/课时/考勤/请假/补课/考级/异动 */
  portrait: (id: number) => request.get<StudentPortrait>(`/edu/students/${id}/portrait`),
  /** 近 N 个月出勤趋势（默认 6 个月，返回 [{ month, rate }]，rate 为百分比） */
  attendanceTrend: (id: number, months = 6) =>
    request.get<Array<Record<string, unknown>>>(`/edu/students/${id}/attendance-trend`, { params: { months } }),
  create: (data: Partial<Student>) => request.post<Student>('/edu/students', data),
  update: (id: number, data: Partial<Student>) => request.put<Student>(`/edu/students/${id}`, data),
  delete: (id: number) => request.delete<void>(`/edu/students/${id}`),
  parentOptions: () => request.get<UserInfo[]>('/edu/students/parent-options'),
  bindParent: (data: { studentId: number; parentUserId: number; relation?: string }) =>
    request.post<void>('/edu/students/bind-parent', data),
  listParents: (id: number) => request.get<ParentBinding[]>(`/edu/students/${id}/parents`),
  unbindParent: (id: number, parentUserId: number) =>
    request.delete<void>(`/edu/students/${id}/parents/${parentUserId}`),
  transfer: (id: number, targetClassId: number, fromClassId?: number) =>
    request.post<void>(`/edu/students/${id}/transfer`, null, {
      params: fromClassId != null ? { targetClassId, fromClassId } : { targetClassId },
    }),
  /** 停课（V18）：仅在读学员 */
  suspend: (id: number, data: { reason: string; suspendDate?: string }) =>
    request.post<unknown>(`/edu/students/${id}/suspend`, data),
  /** 复课（V18）：仅停课学员；extendDays 缺省按停课天数自动顺延 */
  resume: (id: number, data: { reason?: string; extendDays?: number }) =>
    request.post<unknown>(`/edu/students/${id}/resume`, data),
  /** 同课程转班（V18）：fromClassId 可省略（唯一在班自动选定） */
  transferClass: (id: number, data: { fromClassId?: number; toClassId: number; reason?: string }) =>
    request.post<unknown>(`/edu/students/${id}/transfer-class`, data),
  /** 学籍异动记录（停课/复课/转班） */
  statusLogs: (id: number) => request.get<unknown[]>(`/edu/students/${id}/status-logs`),
  withdraw: (id: number) => request.post<void>(`/edu/students/${id}/withdraw`),
}

/** 补课管理（V18） */
export const makeupApi = {
  page: (params?: PageParams & { studentId?: number; courseId?: number; status?: number }) =>
    request.get<PageData<MakeupItem>>('/edu/makeups', { params }),
  /** 根据已批准请假筛选同课程未来可插班课次 */
  candidates: (leaveRequestId: number) =>
    request.get<MakeupItem[]>(`/edu/makeups/candidates`, { params: { leaveRequestId } }),
  create: (data: { leaveRequestId: number; targetScheduleId: number; remark?: string }) =>
    request.post<MakeupItem>('/edu/makeups', data),
  complete: (id: number) => request.put<MakeupItem>(`/edu/makeups/${id}/complete`),
  // 撤销补课完成：已完成 → 待补课，不影响考勤与课时；原因必填
  uncomplete: (id: number, reason: string) =>
    request.put<MakeupItem>(`/edu/makeups/${id}/uncomplete`, { reason }),
  cancel: (id: number) => request.put<MakeupItem>(`/edu/makeups/${id}/cancel`),
}

/** 潜客线索管理（V19） */
export const leadApi = {
  page: (params?: PageParams & { status?: number; sourceChannel?: number; courseId?: number; followUpDue?: boolean }) =>
    request.get<PageData<LeadInfoItem>>('/edu/leads', { params }),
  create: (data: Partial<LeadInfoItem>) => request.post<LeadInfoItem>('/edu/leads', data),
  update: (id: number, data: Partial<LeadInfoItem>) => request.put<LeadInfoItem>(`/edu/leads/${id}`, data),
  close: (id: number) => request.put<LeadInfoItem>(`/edu/leads/${id}/close`),
  followUps: (id: number) => request.get<LeadFollowUpItem[]>(`/edu/leads/${id}/follow-ups`),
  addFollowUp: (id: number, data: { followMethod: number; content: string; nextFollowUpAt?: string }) =>
    request.post<LeadFollowUpItem>(`/edu/leads/${id}/follow-ups`, data),
  /** 一键转正：创建正式学员（可选同步待审核报名） */
  convert: (id: number, data: { createEnrollment?: boolean; classId?: number; parentUserId?: number }) =>
    request.post<{
      leadId: number;
      studentId: number;
      enrollmentId: number | null;
      parentUserId?: number | null;
      parentInitialPassword?: string | null;
    }>(
      `/edu/leads/${id}/convert`, data),
  /** 转正时按手机号查询已有家长账号候选（多家长共用手机号需指定 parentUserId） */
  parentCandidates: (phone: string) =>
    request.get<Array<{ id: number; username: string; realName?: string; phone?: string }>>(
      '/edu/leads/parent-candidates', { params: { phone } }),
}

/** 试听预约（V19） */
export const trialApi = {
  page: (params?: PageParams & { status?: number; courseId?: number }) =>
    request.get<PageData<TrialBookingItem>>('/edu/trials', { params }),
  create: (data: Partial<TrialBookingItem>) => request.post<TrialBookingItem>('/edu/trials', data),
  confirm: (id: number, scheduleId?: number) =>
    request.put<TrialBookingItem>(`/edu/trials/${id}/confirm`, null, {
      params: scheduleId != null ? { scheduleId } : {},
    }),
  checkIn: (id: number, feedback?: string) =>
    request.put<TrialBookingItem>(`/edu/trials/${id}/check-in`, null, {
      params: feedback ? { feedback } : {},
    }),
  noShow: (id: number) => request.put<TrialBookingItem>(`/edu/trials/${id}/no-show`),
  cancel: (id: number) => request.put<TrialBookingItem>(`/edu/trials/${id}/cancel`),
}

/** 课程管理 */
export const courseApi = {
  list: (params?: PageParams) => request.get<PageData<Course>>('/edu/courses', { params }),
  getById: (id: number) => request.get<Course>(`/edu/courses/${id}`),
  create: (data: Partial<Course>) => request.post<Course>('/edu/courses', data),
  update: (id: number, data: Partial<Course>) => request.put<Course>(`/edu/courses/${id}`, data),
  delete: (id: number) => request.delete<void>(`/edu/courses/${id}`),
}

/** 班级管理 */
export const classApi = {
  list: (params?: PageParams) => request.get<PageData<ClassGroup>>('/edu/classes', { params }),
  getById: (id: number) => request.get<ClassGroup>(`/edu/classes/${id}`),
  create: (data: Partial<ClassGroup>) => request.post<ClassGroup>('/edu/classes', data),
  update: (id: number, data: Partial<ClassGroup>) => request.put<ClassGroup>(`/edu/classes/${id}`, data),
  delete: (id: number) => request.delete<void>(`/edu/classes/${id}`),
  /** 班级学员列表 */
  students: (classId: number, params?: PageParams) =>
    request.get<PageData<ClassStudent>>(`/edu/classes/${classId}/students`, { params }),
  addStudent: (classId: number, data: Partial<ClassStudent>) =>
    request.post<void>(`/edu/classes/${classId}/students`, data),
  removeStudent: (classId: number, studentId: number) =>
    request.delete<void>(`/edu/classes/${classId}/students/${studentId}`),
}

/** 排课管理 */
export const scheduleApi = {
  list: (params?: ScheduleQueryParams) => request.get<PageData<ScheduleLesson>>('/edu/schedules', { params }),
  getById: (id: number) => request.get<ScheduleLesson>(`/edu/schedules/${id}`),
  create: (data: Partial<ScheduleLesson>) => request.post<ScheduleLesson>('/edu/schedules', data),
  update: (id: number, data: Partial<ScheduleLesson>) => request.put<ScheduleLesson>(`/edu/schedules/${id}`, data),
  delete: (id: number) => request.delete<void>(`/edu/schedules/${id}`),
  complete: (id: number) => request.post<ScheduleLesson>(`/edu/schedules/${id}/complete`),
  // 撤销结课：已完成 → 待上课，薪资已确认/发放时后端拒绝；原因必填
  uncomplete: (id: number, reason: string) =>
    request.post<ScheduleLesson>(`/edu/schedules/${id}/uncomplete`, { reason }),
  checkConflict: (data: Partial<ScheduleLesson>) =>
    request.post<ConflictCheckResult>('/edu/schedules/check-conflict', data),
  batchCreate: (data: Array<Partial<ScheduleLesson>>) => request.post<void>('/edu/schedules/batch', data),
  autoSchedule: (data: AutoScheduleRequest) => request.post<AutoScheduleResult>('/edu/schedules/auto', data),
  /** 教务快速调课（拖拽）：{ lessonDate, startTime, endTime, reason } */
  quickAdjust: (id: number, data: QuickAdjustPayload) =>
    request.post<ScheduleLesson>(`/edu/schedules/${id}/quick-adjust`, data),
  /** 拖拽确认前查询影响范围：{ teacherId, teacherName, parentCount } */
  notifyScope: (id: number) => request.get<NotifyScope>(`/edu/schedules/${id}/notify-scope`),
}

/** 排课模板 */
export interface ScheduleTemplateItem {
  id?: number
  weekday: number
  periodId?: number | null
  periodCount?: number
  startTime: string
  endTime: string
  teacherId: number | null
  classroomId?: number | null
  teacherName?: string
  classroomName?: string
  periodName?: string
}

export interface ScheduleTemplate {
  id?: number
  templateName: string
  classId: number | null
  status?: number
  remark?: string
  className?: string
  courseName?: string
  itemCount?: number
  items?: ScheduleTemplateItem[]
  createTime?: string
}

export const scheduleTemplateApi = {
  list: (params?: PageParams & { status?: number }) =>
    request.get<PageData<ScheduleTemplate>>('/edu/schedule-templates', { params }),
  getById: (id: number) => request.get<ScheduleTemplate>(`/edu/schedule-templates/${id}`),
  create: (data: Partial<ScheduleTemplate>) => request.post<ScheduleTemplate>('/edu/schedule-templates', data),
  update: (id: number, data: Partial<ScheduleTemplate>) => request.put<ScheduleTemplate>(`/edu/schedule-templates/${id}`, data),
  setStatus: (id: number, status: number) =>
    request.put<ScheduleTemplate>(`/edu/schedule-templates/${id}/status`, null, { params: { status } }),
  delete: (id: number) => request.delete<void>(`/edu/schedule-templates/${id}`),
  generate: (id: number, data: { startDate: string; endDate: string }) =>
    request.post<{ created: number; skipped: number; conflicts: Array<{ date: string; time: string; reason: string }> }>(
      `/edu/schedule-templates/${id}/generate`, data),
}

/** 家长评价 */
export interface LessonEvaluationRow {
  id: number
  evaluationType: number
  studentId: number
  studentName?: string
  lessonId?: number
  lessonDate?: string
  className?: string
  courseId?: number
  courseName?: string
  teacherId?: number
  teacherName?: string
  rating: number
  content?: string
  reply?: string
  replyTime?: string
  status: number
  createTime?: string
}

export const evaluationApi = {
  list: (params?: PageParams & {
    evaluationType?: number
    rating?: number
    teacherId?: number
    courseId?: number
    status?: number
    replied?: boolean
  }) => request.get<PageData<LessonEvaluationRow>>('/edu/evaluations', { params }),
  reply: (id: number, reply: string) =>
    request.post<LessonEvaluationRow>(`/edu/evaluations/${id}/reply`, { reply }),
  setStatus: (id: number, status: number) =>
    request.put<LessonEvaluationRow>(`/edu/evaluations/${id}/status`, null, { params: { status } }),
}

/** 课节时段 */
export const periodApi = {  list: () => request.get<Period[]>('/edu/periods'),
  create: (data: Partial<Period>) => request.post<Period>('/edu/periods', data),
  update: (id: number, data: Partial<Period>) => request.put<Period>(`/edu/periods/${id}`, data),
  delete: (id: number) => request.delete<void>(`/edu/periods/${id}`),
}

/** 教师下拉列表（零参，供排课/薪资等下拉使用，勿改签名） */
export const teacherApi = {
  list: () => request.get<TeacherInfo[]>('/edu/teachers'),

  /** 教师管理分页（教务可见）。注意路径是 /page：/edu/teachers 已被下拉占用 */
  page: (params?: PageParams & { status?: number }) =>
    request.get<PageData<TeacherListItem>>('/edu/teachers/page', { params }),

  /** 教师详情：档案 + 当前任教 + 历史任教 */
  getDetail: (id: number) => request.get<TeacherDetail>(`/edu/teachers/${id}`),

  /** 办理离职：写离职日 + 停用账号 + 递增 token 版本号 */
  resign: (id: number, leaveDate: string) =>
    request.put<void>(`/edu/teachers/${id}/resign`, { leaveDate }),

  /** 撤销离职：清离职日、恢复在职与账号可用，version+1 使旧 token 失效；原因必填 */
  restoreResignation: (id: number, reason: string) =>
    request.put<void>(`/edu/teachers/${id}/resign/restore`, { reason }),

  /** 编辑教师公开档案（简介/头像/教龄/学历资质/教学风格/荣誉/是否对外展示） */
  updateProfile: (id: number, data: {
    bio?: string | null
    avatarUrl?: string | null
    years?: number | null
    education?: string | null
    qualification?: string | null
    style?: string | null
    honors?: string | null
    publicVisible?: boolean
  }) => request.put<TeacherDetail>(`/edu/teachers/${id}/profile`, data),

  /** 换任课教师：只改班级与未来课次，返回被改派的课次数 */
  transferTeacher: (classId: number, teacherId: number) =>
    request.put<number>(`/edu/classes/${classId}/teacher`, { teacherId }),
}

/** 考勤管理 */
export const attendanceApi = {
  list: (params?: PageParams) => request.get<PageData<Attendance>>('/edu/attendances', { params }),
  getById: (id: number) => request.get<Attendance>(`/edu/attendances/${id}`),
  create: (data: Partial<Attendance>) => request.post<Attendance>('/edu/attendances', data),
  delete: (id: number) => request.delete<void>(`/edu/attendances/${id}`),
}

/** 教室管理 */
export const classroomApi = {
  list: (params?: PageParams) => request.get<PageData<Classroom>>('/edu/classrooms', { params }),
  getById: (id: number) => request.get<Classroom>(`/edu/classrooms/${id}`),
  create: (data: Partial<Classroom>) => request.post<Classroom>('/edu/classrooms', data),
  update: (id: number, data: Partial<Classroom>) => request.put<Classroom>(`/edu/classrooms/${id}`, data),
  delete: (id: number) => request.delete<void>(`/edu/classrooms/${id}`),
  roomBookings: (params?: PageParams & { classroomId?: number }) => request.get<PageData<RoomBooking>>('/edu/room-bookings', { params }),
  createRoomBooking: (data: Partial<RoomBooking>) => request.post<RoomBooking>('/edu/room-bookings', data),
  cancelRoomBooking: (id: number) => request.delete<void>(`/edu/room-bookings/${id}`),
}

/** 教学成果中心（V26） */
export const teachingHubApi = {
  homeworks: (params?: PageParams & { classId?: number; courseId?: number; teacherId?: number }) =>
    request.get<PageData<TeachingHomeworkRow>>('/edu/teaching-hub/homeworks', { params }),
  /** 布置作业（截止时间 deadline 为 yyyy-MM-dd HH:mm:ss，不得早于当前时间） */
  createHomework: (data: Partial<Homework>) => request.post<Homework>('/edu/homeworks', data),
  updateHomework: (id: number, data: Partial<Homework>) => request.put<Homework>(`/edu/homeworks/${id}`, data),
  submissions: (homeworkId: number) =>
    request.get<Array<Record<string, any>>>(`/teacher/homeworks/${homeworkId}/submissions`),
  moments: (params?: PageParams & { classId?: number; teacherId?: number; status?: number }) =>
    request.get<PageData<TeachingMomentRow>>('/edu/teaching-hub/moments', { params }),
  hideMoment: (id: number) => request.put<void>(`/edu/teaching-hub/moments/${id}/hide`),
  growthReports: (params?: PageParams & { status?: number; periodType?: number; studentId?: number }) =>
    request.get<PageData<TeachingGrowthReportRow>>('/edu/teaching-hub/growth-reports', { params }),
}

/** 报名管理 */
export const enrollmentApi = {
  list: (params?: PageParams) => request.get<PageData<Enrollment>>('/edu/enrollments', { params }),
  getById: (id: number) => request.get<Enrollment>(`/edu/enrollments/${id}`),
  create: (data: Partial<Enrollment>) => request.post<Enrollment>('/edu/enrollments', data),
  update: (id: number, data: Partial<Enrollment>) => request.put<Enrollment>(`/edu/enrollments/${id}`, data),
  delete: (id: number) => request.delete<void>(`/edu/enrollments/${id}`),
  audit: (id: number, data: { status: number; remark?: string }) =>
    request.put<Enrollment>(`/edu/enrollments/${id}/audit`, null, { params: { status: data.status, remark: data.remark } }),
  /** 批量通过：部分失败由后端逐条返回原因 */
  batchApprove: (ids: number[]) =>
    request.post<BatchOperationResult>('/edu/enrollments/batch-approve', { ids }),
  /** 通过并收款（单事务：审核通过 + 缴费入账，失败整体回滚） */
  approveAndPay: (id: number, data?: { amount?: number; lessonCount?: number; payType?: number; remark?: string }) =>
    request.post<Record<string, any>>(`/edu/enrollments/${id}/approve-and-pay`, data ?? {}),
  contracts: (id: number) => request.get<any[]>(`/edu/enrollments/${id}/contracts`),
  addContract: (id: number, data: { fileUrl: string; fileName?: string; remark?: string; status?: number }) =>
    request.post<any>(`/edu/enrollments/${id}/contracts`, data),
  updateContract: (id: number, contractId: number, data: { status?: number; remark?: string }) =>
    request.put<any>(`/edu/enrollments/${id}/contracts/${contractId}`, data),
  archiveContract: (id: number, contractId: number) =>
    request.post<any>(`/edu/enrollments/${id}/contracts/${contractId}/archive`),
  terminateContract: (id: number, contractId: number, data?: { reason?: string }) =>
    request.post<any>(`/edu/enrollments/${id}/contracts/${contractId}/terminate`, data ?? {}),
  deleteContract: (id: number, contractId: number) =>
    request.delete<void>(`/edu/enrollments/${id}/contracts/${contractId}`),
}

/** 调课管理 */
export const adjustApi = {
  list: (params?: PageParams) => request.get<PageData<AdjustRequestVO>>('/edu/schedule-adjust-requests', { params }),
  create: (data: Partial<ScheduleLesson>) => request.post<void>('/edu/schedule-adjust-requests', data),
  audit: (id: number, data: { status: number; remark?: string }) =>
    request.put<void>(`/edu/schedule-adjust-requests/${id}/audit`, null, { params: { status: data.status, remark: data.remark } }),
}

/** 考级管理 */
export const examApi = {
  levels: (params?: PageParams) => request.get<PageData<ExamLevel>>('/edu/exams/levels', { params }),
  createLevel: (data: Partial<ExamLevel>) => request.post<ExamLevel>('/edu/exams/levels', data),
  updateLevel: (id: number, data: Partial<ExamLevel>) => request.put<ExamLevel>(`/edu/exams/levels/${id}`, data),
  deleteLevel: (id: number) => request.delete<void>(`/edu/exams/levels/${id}`),
  signups: (params?: PageParams) => request.get<PageData<ExamSignup>>('/edu/exams/signups', { params }),
  signup: (data: Partial<ExamSignup>) => request.post<ExamSignup>('/edu/exams/signups', data),
  score: (id: number, data: Partial<ExamSignup>) => request.put<ExamSignup>(`/edu/exams/signups/${id}`, data),
  /** 撤销报名（软删除）：已录成绩/已发证会被后端 409 拦截 */
  deleteSignup: (id: number) => request.delete<void>(`/edu/exams/signups/${id}`),
  /** 颁发/更换电子证书（V16）：{ certificateNo?, certificateFileUrl? }，状态置为已发证并通知家长 */
  issueCertificate: (id: number, data: { certificateNo?: string; certificateFileUrl?: string }) =>
    request.put<ExamSignup>(`/edu/exams/signups/${id}/certificate`, data),
  /** 撤销发证：证书失效、公开校验同步无效；原因必填 */
  revokeCertificate: (id: number, reason: string) =>
    request.post<ExamSignup>(`/edu/exams/signups/${id}/certificate/revoke`, { reason }),
  /** 批量录成绩：{ items: [{ signupId, score }] } */
  batchScore: (items: Array<{ signupId: number; score: number }>) =>
    request.post<BatchOperationResult>('/edu/exams/batch-score', { items }),
  /** 批量发证：{ signupIds: [], certificateFileUrl? }（INC-143 支持统一传入一个证书电子文件） */
  batchCertificate: (signupIds: number[], certificateFileUrl?: string | null) =>
    request.post<BatchOperationResult>('/edu/exams/batch-certificate',
      { signupIds, certificateFileUrl: certificateFileUrl || null }),
}

/** 教师请假审批（V22） */
export const teacherLeaveApi = {
  page: (params?: PageParams & { status?: number; teacherId?: number }) =>
    request.get<PageData<TeacherLeaveItem>>('/edu/teacher-leaves', { params }),
  /** 审批弹窗数据：实时受影响课次 + 三级候选代课教师池 */
  affectedLessons: (id: number) =>
    request.get<AffectedLesson[]>(`/edu/teacher-leaves/${id}/affected-lessons`),
  /** 审批并批量安排代课 */
  approve: (id: number, data: { assignments: Array<{ lessonId: number; targetTeacherId: number }>; remark?: string }) =>
    request.post<LeaveDispatchResult>(`/edu/teacher-leaves/${id}/approve`, data),
  /** 部分已安排后继续补派 */
  dispatch: (id: number, data: { assignments: Array<{ lessonId: number; targetTeacherId: number }>; remark?: string }) =>
    request.post<LeaveDispatchResult>(`/edu/teacher-leaves/${id}/dispatch`, data),
  reject: (id: number, remark?: string) =>
    request.put<TeacherLeaveItem>(`/edu/teacher-leaves/${id}/reject`, null, { params: { remark } }),
}

/** 请假审核 */
export const leaveRequestApi = {
  list: (params?: PageParams) => request.get<PageData<LeaveRequest>>('/edu/leave-requests', { params }),
  audit: (id: number, data: { status: number; remark?: string }) =>
    request.put<LeaveRequest>(`/edu/leave-requests/${id}/audit`, null, { params: { status: data.status, remark: data.remark } }),
  // 撤销请假审批：恢复考勤为未录并扣回审批时回冲的课时，原因必填
  revoke: (id: number, reason: string) =>
    request.put<LeaveRequest>(`/edu/leave-requests/${id}/revoke`, { reason }),
}