import request from './request'
import type {
  CreateUserPayload,
  DashboardStats,
  LeadFunnel,
  LoginResult,
  MenuItem,
  Notice,
  OperationLog,
  Organization,
  PageData,
  PageParams,
  PermissionItem,
  RiskStudentRow,
  RiskBacktest,
  RiskFollowupLogItem,
  RiskSummary,
  RoleInfo,
  RolePermissionResult,
  SysConfigItem,
  TodoBoard,
  UpdateUserPayload,
  UserInfo,
} from '@/types'

/** 认证 */
export const authApi = {
  login: (data: { username: string; password: string }) =>
    request.post<LoginResult>('/auth/login', data),
  logout: () => request.post<void>('/auth/logout'),
  /** 获取当前用户可见菜单树（按权限过滤） */
  myMenus: () => request.get<MenuItem[]>('/auth/menus'),
}

/** 用户管理 */
export const userApi = {
  list: (params?: PageParams) => request.get<PageData<UserInfo>>('/admin/users', { params }),
  create: (data: CreateUserPayload) => request.post<UserInfo>('/admin/users', data),
  update: (id: number, data: UpdateUserPayload) => request.put<UserInfo>(`/admin/users/${id}`, data),
  updateStatus: (id: number, status: number) =>
    request.put<void>(`/admin/users/${id}/status`, null, { params: { status } }),
  /** 解除登录失败锁定（清 Redis 用户维度计数），返回此前是否处于锁定态 */
  unlock: (id: number) => request.put<boolean>(`/admin/users/${id}/unlock`),
  resetPassword: (id: number, newPassword: string) =>
    request.put<void>(`/admin/users/${id}/password`, { newPassword }),
}

/** 角色管理 */
export const roleApi = {
  list: () => request.get<RoleInfo[]>('/admin/roles'),
  /** 返回 { roleId, roleCode, permissionCodes: string[] } */
  permissions: (id: number) => request.get<RolePermissionResult>(`/admin/roles/${id}/permissions`),
  /** 直接发送权限码数组（后端 @RequestBody List<String>） */
  updatePermissions: (id: number, permissionCodes: string[]) =>
    request.put<void>(`/admin/roles/${id}/permissions`, permissionCodes),
  /** 新增角色 { roleCode, roleName } */
  create: (data: { roleCode: string; roleName: string }) =>
    request.post<RoleInfo>('/admin/roles', data),
  /** 更新角色名称 { roleName } */
  update: (id: number, data: { roleName: string }) =>
    request.put<RoleInfo>(`/admin/roles/${id}`, data),
  /** 删除角色 */
  delete: (id: number) => request.delete<void>(`/admin/roles/${id}`),
}

/** 菜单权限定义管理 */
export const permissionApi = {
  list: () => request.get<PermissionItem[]>('/admin/permissions'),
  getById: (id: number) => request.get<PermissionItem>(`/admin/permissions/${id}`),
  create: (data: { permissionCode: string; path: string; type: number }) =>
    request.post<PermissionItem>('/admin/permissions', data),
  update: (id: number, data: { permissionCode: string; path: string; type: number }) =>
    request.put<PermissionItem>(`/admin/permissions/${id}`, data),
  delete: (id: number) => request.delete<void>(`/admin/permissions/${id}`),
}

/** 系统菜单管理 */
export const menuApi = {
  tree: () => request.get<MenuItem[]>('/admin/menus/tree'),
  getById: (id: number) => request.get<MenuItem>(`/admin/menus/${id}`),
  create: (data: Partial<MenuItem>) => request.post<MenuItem>('/admin/menus', data),
  update: (id: number, data: Partial<MenuItem>) => request.put<MenuItem>(`/admin/menus/${id}`, data),
  /** 删除菜单（含子节点），返回回收的孤儿权限码与「删菜单 ≠ 收回接口权限」提示 */
  delete: (id: number) => request.delete<{
    menuName?: string
    revokedPermissionCodes?: string[]
    warning?: string
  }>(`/admin/menus/${id}`),
  /** 同级菜单拖拽排序：{ items: [{ id, sortOrder }] } */
  reorder: (items: Array<{ id: number; sortOrder: number }>) =>
    request.put<void>('/admin/menus/reorder', { items }),
}

/** 机构配置 */
export const organizationApi = {
  get: () => request.get<Organization>('/admin/organization'),
  update: (data: Partial<Organization>) => request.put<Organization>('/admin/organization', data),
}

/** 看板与统计 */
export const dashboardApi = {
  get: () => request.get<DashboardStats>('/admin/dashboard'),
  /** 统一待办工作台：按角色返回待办分类计数与最新摘要 */
  todos: () => request.get<TodoBoard>('/admin/dashboard/todos'),
  /** 招生转化漏斗（V19）：各阶段人数/比率/渠道分布 */
  leadFunnel: () => request.get<LeadFunnel>('/admin/statistics/lead-funnel'),
}

export const statisticsApi = {
  teacherWorkload: (month = '') =>
    request.get<Array<Record<string, unknown>>>('/admin/statistics/teacher-workload', { params: { month } }),
  studentLoss: () => request.get<Array<Record<string, unknown>>>('/admin/statistics/student-loss'),
  classActivity: () => request.get<Array<Record<string, unknown>>>('/admin/statistics/class-activity'),
  courseProfit: () => request.get<Array<Record<string, unknown>>>('/admin/statistics/course-profit'),
  paymentRate: () => request.get<Array<Record<string, unknown>>>('/admin/statistics/payment-rate'),
  /** 流失预警名单（分页） */
  riskWarnings: (params?: PageParams) =>
    request.get<PageData<RiskStudentRow>>('/admin/risk-warnings', { params }),
  /** 流失预警风险分布汇总 */
  riskSummary: () => request.get<RiskSummary>('/admin/risk-warnings/summary'),
  /** 流失评分回测（只读）：退班前 30 天重算命中率/前 20% 召回率 */
  riskBacktest: () => request.get<RiskBacktest>('/admin/risk-warnings/backtest'),
  /** 标记跟进状态 { status, remark, resultType?, nextFollowUpAt? } */
  riskFollowUp: (studentId: number, data: { status: number; remark?: string; resultType?: string; nextFollowUpAt?: string }) =>
    request.put<void>(`/admin/risk-warnings/${studentId}/follow-up`, data),
  /** 学员风险跟进历史时间线 */
  riskFollowupLogs: (studentId: number) =>
    request.get<RiskFollowupLogItem[]>(`/admin/risk-warnings/${studentId}/followup-logs`),
  /** 一键站内触达家长 { studentIds, message? } → { parentCount, notifiedParentCount } */
  riskNotify: (data: { studentIds: number[]; message?: string }) =>
    request.post<{ parentCount?: number; notifiedParentCount?: number }>('/admin/risk-warnings/notify', data),
}

/** 通知公告 */
export const noticeApi = {
  list: (params?: PageParams) => request.get<PageData<Notice>>('/admin/notices', { params }),
  create: (data: Partial<Notice>) => request.post<Notice>('/admin/notices', data),
  update: (id: number, data: Partial<Notice>) => request.put<Notice>(`/admin/notices/${id}`, data),
  delete: (id: number) => request.delete<void>(`/admin/notices/${id}`),
}

/** 操作日志 */
export const operationLogApi = {
  list: (params?: PageParams & { targetType?: string; targetId?: number }) =>
    request.get<PageData<OperationLog>>('/admin/operation-logs', { params }),
}

/** 系统业务参数（V27，复用机构配置权限） */
export const sysConfigApi = {
  list: () => request.get<SysConfigItem[]>('/admin/configs'),
  update: (key: string, value: string) =>
    request.put<SysConfigItem>(`/admin/configs/${encodeURIComponent(key)}`, { value }),
}