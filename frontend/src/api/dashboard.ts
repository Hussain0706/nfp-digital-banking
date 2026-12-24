import { apiClient } from './client'
import type { AccountItem } from './accounts'

export interface TransactionSummary {
  publicId: string
  reference: string
  transactionType: 'INTERNAL_TRANSFER' | 'DEPOSIT' | 'WITHDRAWAL' | 'REVERSAL'
  status: 'PENDING' | 'SCHEDULED' | 'COMPLETED' | 'FAILED' | 'REVERSED'
  direction: 'DEBIT' | 'CREDIT'
  amount: string
  balanceAfter: string
  description: string
  category: string | null
  counterpartyMasked: string
  completedAt: string | null
  createdAt: string
}

export interface NotificationItem {
  publicId: string
  eventType: string
  title: string
  message: string
  read: boolean
  createdAt: string
}

export interface DashboardData {
  primaryAccount: AccountItem | null
  totalDeposits: string
  totalWithdrawals: string
  netThisMonth: string
  recentTransactions: TransactionSummary[]
  latestNotifications: NotificationItem[]
  unreadNotificationCount: number
  monthlyIncomeVsExpense: Array<{ month: string; income: number; expense: number }>
  spendingByCategory: Array<{ category: string; amount: number }>
  demoCashDeskEnabled: boolean
}

export async function fetchDashboard(): Promise<DashboardData> {
  const { data } = await apiClient.get<DashboardData>('/dashboard')
  return data
}

export async function postCashDeskDeposit(payload: {
  accountPublicId: string
  amount: string
  description?: string
  category?: string
  idempotencyKey: string
}): Promise<TransactionSummary> {
  const { idempotencyKey, ...body } = payload
  const { data } = await apiClient.post<TransactionSummary>('/transactions/deposit', body, {
    headers: { 'Idempotency-Key': idempotencyKey },
  })
  return data
}

export async function postCashDeskWithdraw(payload: {
  accountPublicId: string
  amount: string
  description?: string
  category?: string
  idempotencyKey: string
}): Promise<TransactionSummary> {
  const { idempotencyKey, ...body } = payload
  const { data } = await apiClient.post<TransactionSummary>('/transactions/withdraw', body, {
    headers: { 'Idempotency-Key': idempotencyKey },
  })
  return data
}
