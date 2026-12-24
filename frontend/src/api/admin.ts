import { apiClient } from './client'
import type { PageResponse } from './accounts'

export type FraudAlertStatus = 'OPEN' | 'UNDER_REVIEW' | 'CONFIRMED_FRAUD' | 'DISMISSED'
export type RoleName = 'CUSTOMER' | 'EMPLOYEE' | 'ADMIN'
export type UserStatus = 'PENDING_VERIFICATION' | 'ACTIVE' | 'DISABLED'
export type AuditOutcome = 'SUCCESS' | 'FAILURE'

export interface DailyVolumePoint {
  date: string
  deposits: number
  withdrawals: number
  transfers: number
  transactionCount: number
}

export interface FraudAlertItem {
  publicId: string
  accountPublicId: string
  accountNumberMasked: string
  customerEmailMasked: string
  transactionReference: string | null
  transactionAmount: string | null
  ruleTriggered: string
  riskScore: number
  status: FraudAlertStatus
  reviewedByEmailMasked: string | null
  reviewNote: string | null
  reviewedAt: string | null
  createdAt: string
}

export interface AdminDashboardResponse {
  totalUsers: number
  activeUsers: number
  disabledUsers: number
  totalSavingsAccounts: number
  activeSavingsAccounts: number
  frozenSavingsAccounts: number
  pendingKycCount: number
  pendingUnfreezeCount: number
  openTicketsCount: number
  openFraudAlertsCount: number
  totalCustomerDeposits: string
  completedVolumeLast24h: string
  completedCountLast24h: number
  totalCompletedVolume: string
  dailyVolumeSeries: DailyVolumePoint[]
  recentOpenFraudAlerts: FraudAlertItem[]
}

export interface AdminCustomerItem {
  userPublicId: string
  firstName: string
  lastName: string
  emailMasked: string
  phoneMasked: string
  kycStatus: 'NOT_SUBMITTED' | 'PENDING' | 'APPROVED' | 'REJECTED'
  userStatus: UserStatus
  accountCount: number
  totalBalance: string
  createdAt: string
}

export interface AdminTransactionItem {
  publicId: string
  reference: string
  transactionType: 'INTERNAL_TRANSFER' | 'DEPOSIT' | 'WITHDRAWAL' | 'REVERSAL'
  status: 'PENDING' | 'SCHEDULED' | 'COMPLETED' | 'FAILED' | 'REVERSED'
  amount: string
  fromAccountNumberMasked: string
  toAccountNumberMasked: string
  fromOwnerEmailMasked: string
  toOwnerEmailMasked: string
  description: string | null
  category: string | null
  failureCode: string | null
  createdAt: string
  completedAt: string | null
}

export interface AdminUserItem {
  publicId: string
  email: string
  status: UserStatus
  roles: RoleName[]
  lastLoginAt: string | null
  createdAt: string
}

export interface AuditLogItem {
  id: number
  actorEmail: string
  action: string
  entityType: string
  entityId: string | null
  ipAddress: string | null
  correlationId: string | null
  outcome: AuditOutcome
  reason: string | null
  details: string | null
  createdAt: string
}

export interface SystemSettingItem {
  settingKey: string
  settingValue: string
  description: string | null
  updatedByEmail: string
  updatedAt: string
}

export interface TypeBreakdownItem {
  transactionType: 'INTERNAL_TRANSFER' | 'DEPOSIT' | 'WITHDRAWAL' | 'REVERSAL'
  completedCount: number
  completedAmount: string
}

export interface FinancialSummaryResponse {
  fromDate: string
  toDate: string
  totalCompletedTransactions: number
  totalFailedTransactions: number
  totalCompletedVolume: string
  totalDeposits: string
  totalWithdrawals: string
  totalInternalTransfers: string
  totalReversals: string
  netCashFlow: string
  totalCustomerDepositsBalance: string
  breakdownByType: TypeBreakdownItem[]
}

export interface AccountBalanceMismatch {
  accountPublicId: string
  accountNumberMasked: string
  accountType: 'SAVINGS' | 'SYSTEM'
  status: string
  storedBalance: string
  ledgerNetBalance: string
  difference: string
}

export interface CustomerLimitsResponse {
  userPublicId: string
  customerEmail: string
  perTransferLimit: string
  dailyLimit: string
  monthlyLimit: string
  customOverride: boolean
  updatedAt: string | null
}

export interface ReconciliationResponse {
  balanced: boolean
  checkedAccountCount: number
  mismatchedAccountCount: number
  unbalancedTransactionCount: number
  completedDebitsTotal: string
  completedCreditsTotal: string
  debitCreditDifference: string
  totalAllAccountBalances: string
  accountMismatches: AccountBalanceMismatch[]
  unbalancedTransactionIds: number[]
  checkedAt: string
}

export async function fetchAdminDashboard(): Promise<AdminDashboardResponse> {
  const { data } = await apiClient.get<AdminDashboardResponse>('/admin/dashboard')
  return data
}

export async function fetchAdminCustomers(params: {
  q?: string
  page?: number
  size?: number
}): Promise<PageResponse<AdminCustomerItem>> {
  const { data } = await apiClient.get<PageResponse<AdminCustomerItem>>('/admin/customers', {
    params,
  })
  return data
}

export async function fetchAdminTransactions(params: {
  q?: string
  type?: string
  status?: string
  fromDate?: string
  toDate?: string
  page?: number
  size?: number
}): Promise<PageResponse<AdminTransactionItem>> {
  const { data } = await apiClient.get<PageResponse<AdminTransactionItem>>(
    '/admin/transactions',
    { params },
  )
  return data
}

export async function fetchAdminUsers(params: {
  q?: string
  role?: string
  status?: string
  page?: number
  size?: number
}): Promise<PageResponse<AdminUserItem>> {
  const { data } = await apiClient.get<PageResponse<AdminUserItem>>('/admin/users', {
    params,
  })
  return data
}

export async function createEmployeeAccount(payload: {
  email: string
  password: string
  role: 'EMPLOYEE' | 'ADMIN'
}): Promise<AdminUserItem> {
  const { data } = await apiClient.post<AdminUserItem>('/admin/employees', payload)
  return data
}

export async function updateUserStatus(
  publicId: string,
  payload: { status: 'ACTIVE' | 'DISABLED'; reason: string },
): Promise<AdminUserItem> {
  const { data } = await apiClient.patch<AdminUserItem>(
    `/admin/users/${publicId}/status`,
    payload,
  )
  return data
}

export async function fetchAuditLogs(params: {
  q?: string
  action?: string
  entityType?: string
  outcome?: string
  fromDate?: string
  toDate?: string
  page?: number
  size?: number
}): Promise<PageResponse<AuditLogItem>> {
  const { data } = await apiClient.get<PageResponse<AuditLogItem>>('/admin/audit-logs', {
    params,
  })
  return data
}

export async function fetchFraudAlerts(params: {
  status?: string
  page?: number
  size?: number
}): Promise<PageResponse<FraudAlertItem>> {
  const { data } = await apiClient.get<PageResponse<FraudAlertItem>>('/admin/fraud-alerts', {
    params,
  })
  return data
}

export async function reviewFraudAlert(
  publicId: string,
  payload: { status: 'UNDER_REVIEW' | 'CONFIRMED_FRAUD' | 'DISMISSED'; reviewNote: string },
): Promise<FraudAlertItem> {
  const { data } = await apiClient.patch<FraudAlertItem>(
    `/admin/fraud-alerts/${publicId}`,
    payload,
  )
  return data
}

export async function fetchSystemSettings(): Promise<SystemSettingItem[]> {
  const { data } = await apiClient.get<SystemSettingItem[]>('/admin/settings')
  return data
}

export async function updateSystemSettings(payload: {
  settings: { settingKey: string; settingValue: string }[]
  reason?: string
}): Promise<SystemSettingItem[]> {
  const { data } = await apiClient.put<SystemSettingItem[]>('/admin/settings', payload)
  return data
}

export async function fetchFinancialSummary(params?: {
  fromDate?: string
  toDate?: string
}): Promise<FinancialSummaryResponse> {
  const { data } = await apiClient.get<FinancialSummaryResponse>('/admin/reports/summary', {
    params,
  })
  return data
}

export async function downloadFinancialSummaryCsv(params?: {
  fromDate?: string
  toDate?: string
}): Promise<Blob> {
  const { data } = await apiClient.get<Blob>('/admin/reports/summary/csv', {
    params,
    responseType: 'blob',
  })
  return data
}

export async function fetchReconciliation(): Promise<ReconciliationResponse> {
  const { data } = await apiClient.get<ReconciliationResponse>('/admin/reconciliation')
  return data
}

export async function fetchCustomerLimits(publicId: string): Promise<CustomerLimitsResponse> {
  const { data } = await apiClient.get<CustomerLimitsResponse>(`/admin/users/${publicId}/limits`)
  return data
}

export async function updateCustomerLimits(
  publicId: string,
  payload: {
    perTransferLimit: string
    dailyLimit: string
    monthlyLimit: string
    reason?: string
  },
): Promise<CustomerLimitsResponse> {
  const { data } = await apiClient.put<CustomerLimitsResponse>(
    `/admin/users/${publicId}/limits`,
    payload,
  )
  return data
}

export async function resetCustomerLimits(publicId: string): Promise<CustomerLimitsResponse> {
  const { data } = await apiClient.delete<CustomerLimitsResponse>(`/admin/users/${publicId}/limits`)
  return data
}
