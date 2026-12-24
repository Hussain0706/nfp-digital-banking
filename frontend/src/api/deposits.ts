import { apiClient } from './client'
import type { PageResponse } from './accounts'

export type FixedDepositStatus = 'ACTIVE' | 'MATURED' | 'CLOSED_EARLY'

export interface FixedDepositItem {
  publicId: string
  depositNumber: string
  sourceAccountPublicId: string
  sourceAccountNumberMasked: string
  principalAmount: string
  interestRate: string
  tenureMonths: number
  accruedInterest: string
  maturityAmount: string
  maturityDate: string
  lastAccruedDate: string | null
  status: FixedDepositStatus
  bookingTxReference: string
  payoutTxReference: string | null
  closedAt: string | null
  createdAt: string
}

export async function fetchFixedDeposits(
  page = 0,
  size = 20,
): Promise<PageResponse<FixedDepositItem>> {
  const { data } = await apiClient.get<PageResponse<FixedDepositItem>>('/deposits/fixed', {
    params: { page, size },
  })
  return data
}

export async function openFixedDeposit(payload: {
  sourceAccountPublicId: string
  principalAmount: string
  tenureMonths: number
  pin: string
  idempotencyKey: string
}): Promise<FixedDepositItem> {
  const { idempotencyKey, ...body } = payload
  const { data } = await apiClient.post<FixedDepositItem>('/deposits/fixed', body, {
    headers: { 'Idempotency-Key': idempotencyKey },
  })
  return data
}

export async function closeFixedDeposit(publicId: string): Promise<FixedDepositItem> {
  const { data } = await apiClient.post<FixedDepositItem>(`/deposits/fixed/${publicId}/close`)
  return data
}
