/**
 * 通知点击直达：type → 业务页面 + 必要参数。
 *
 * 数据层 related_id 已按业务实体写入；这里只负责把 type 映射到 H5 路由。
 * 页面未解析的参数（如 reportId）仍可携带，后续页面增强时无需再改映射。
 */
const PARENT_TARGETS = {
  ATTENDANCE_NOTICE: () => '/pages/parent/learning',
  LEAVE_AUDIT: () => '/pages/parent/leave-request',
  ENROLLMENT_AUDIT: () => '/pages/parent/enrollment-history',
  ENROLLMENT_PAID: () => '/pages/parent/enrollment-history',
  HOMEWORK_REVIEWED: () => '/pages/parent/learning',
  EXAM_CERT: () => '/pages/parent/exam-certificates',
  EXAM_NOTICE: () => '/pages/parent/exam-certificates',
  RENEWAL_SUCCESS: id => (id ? `/pages/parent/receipt?paymentId=${id}` : '/pages/parent/payments'),
  STUDENT_STATUS: () => '/pages/parent/learning',
  MAKEUP_ARRANGED: () => '/pages/parent/leave-request',
  MAKEUP_CANCELLED: () => '/pages/parent/leave-request',
  MAKEUP_COMPLETED: () => '/pages/parent/leave-request',
  TRIAL_CONFIRMED: () => '/pages/parent/trials',
  TRIAL_CANCELLED: () => '/pages/parent/trials',
  CLASS_MOMENT: () => '/pages/parent/class-moments',
  GROWTH_REPORT: id => (id ? `/pages/parent/growth-report?reportId=${id}` : '/pages/parent/growth-report'),
  LESSON_SUBSTITUTE: () => '/pages/parent/schedule',
  REFUND_AUDIT: () => '/pages/parent/refund',
  SCHEDULE_CHANGE: () => '/pages/parent/schedule',
  CLASS_REMINDER: () => '/pages/parent/schedule',
  LESSON_EXPIRY: () => '/pages/parent/lesson-account',
  ACCOUNT: () => '/pages/auth/change-password',
}

const TEACHER_TARGETS = {
  SCHEDULE_CHANGE: () => '/pages/teacher/schedule',
  CLASS_REMINDER: () => '/pages/teacher/schedule',
  ADJUST_AUDIT: () => '/pages/teacher/adjust-request',
  CLASS_MOMENT: () => '/pages/teacher/class-moment',
  ACCOUNT: () => '/pages/auth/change-password',
}

/**
 * @param {string} type notification.type
 * @param {number|string|null} relatedId 业务实体 ID
 * @param {string} roleCode TEACHER / PARENT
 * @returns {string|null} H5 路由；无映射返回 null（调用方展示详情弹窗）
 */
export function buildNotificationUrl(type, relatedId, roleCode) {
  const targets = roleCode === 'TEACHER' ? TEACHER_TARGETS : PARENT_TARGETS
  const builder = targets[type]
  return builder ? builder(relatedId) : null
}
