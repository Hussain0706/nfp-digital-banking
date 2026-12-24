import { apiClient } from './client'

export type CardStatus = 'ACTIVE' | 'FROZEN' | 'BLOCKED'
export type SavingsGoalStatus = 'ACTIVE' | 'COMPLETED' | 'CANCELLED'

export interface VirtualCardItem {
  publicId: string
  accountPublicId: string
  accountNumberMasked: string
  cardLabel: string
  cardNumberMasked: string
  lastFour: string
  expiryMonth: number
  expiryYear: number
  network: string
  status: CardStatus
  dailyLimit: string
  onlinePaymentsEnabled: boolean
  contactlessEnabled: boolean
  internationalEnabled: boolean
  createdAt: string
}

export interface SavingsGoalItem {
  publicId: string
  sourceAccountPublicId: string
  sourceAccountNumberMasked: string
  name: string
  targetAmount: string
  currentAmount: string
  progressPercent: number
  targetDate: string | null
  status: SavingsGoalStatus
  completedAt: string | null
  createdAt: string
}

export interface MonthlyFlowPoint {
  month: string
  income: number
  expense: number
}

export interface CategorySpendItem {
  category: string
  totalAmount: string
  amountNumeric: number
  sharePercent: number
  transactionCount: number
}

export interface TopPayeeItem {
  accountNumberMasked: string
  recipientLabel: string
  totalAmount: string
  transferCount: number
}

export interface SpendingAnalyticsResponse {
  monthsCovered: number
  totalIncome: string
  totalExpense: string
  netSavings: string
  savingsRatePercent: number
  monthlyIncomeVsExpense: MonthlyFlowPoint[]
  categories: CategorySpendItem[]
  topPayees: TopPayeeItem[]
}

export interface NotificationPreferenceItem {
  eventType: string
  label: string
  inAppEnabled: boolean
  emailEnabled: boolean
}

export async function fetchMyCards(): Promise<VirtualCardItem[]> {
  const { data } = await apiClient.get<VirtualCardItem[]>('/cards')
  return data
}

export async function issueVirtualCard(payload: {
  accountPublicId: string
  cardLabel: string
  dailyLimit?: string
}): Promise<VirtualCardItem> {
  const { data } = await apiClient.post<VirtualCardItem>('/cards', payload)
  return data
}

export async function updateCardControls(
  publicId: string,
  payload: {
    status?: CardStatus
    dailyLimit?: string
    onlinePaymentsEnabled?: boolean
    contactlessEnabled?: boolean
    internationalEnabled?: boolean
  },
): Promise<VirtualCardItem> {
  const { data } = await apiClient.patch<VirtualCardItem>(`/cards/${publicId}/controls`, payload)
  return data
}

export async function fetchSavingsGoals(): Promise<SavingsGoalItem[]> {
  const { data } = await apiClient.get<SavingsGoalItem[]>('/savings-goals')
  return data
}

export async function createSavingsGoal(payload: {
  sourceAccountPublicId: string
  name: string
  targetAmount: string
  targetDate?: string
}): Promise<SavingsGoalItem> {
  const { data } = await apiClient.post<SavingsGoalItem>('/savings-goals', payload)
  return data
}

export async function contributeToGoal(
  publicId: string,
  payload: { amount: string; pin: string; idempotencyKey: string },
): Promise<SavingsGoalItem> {
  const { idempotencyKey, ...body } = payload
  const { data } = await apiClient.post<SavingsGoalItem>(
    `/savings-goals/${publicId}/contribute`,
    body,
    { headers: { 'Idempotency-Key': idempotencyKey } },
  )
  return data
}

export async function cancelAndReleaseGoal(publicId: string): Promise<SavingsGoalItem> {
  const { data } = await apiClient.delete<SavingsGoalItem>(`/savings-goals/${publicId}`)
  return data
}

export async function fetchSpendingAnalytics(months = 6): Promise<SpendingAnalyticsResponse> {
  const { data } = await apiClient.get<SpendingAnalyticsResponse>('/analytics/spending', {
    params: { months },
  })
  return data
}

export async function fetchNotificationPreferences(): Promise<NotificationPreferenceItem[]> {
  const { data } = await apiClient.get<NotificationPreferenceItem[]>('/notifications/preferences')
  return data
}

export async function updateNotificationPreferences(
  preferences: { eventType: string; inAppEnabled: boolean; emailEnabled: boolean }[],
): Promise<NotificationPreferenceItem[]> {
  const { data } = await apiClient.put<NotificationPreferenceItem[]>(
    '/notifications/preferences',
    { preferences },
  )
  return data
}
