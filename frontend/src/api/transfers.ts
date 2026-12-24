import { apiClient } from './client'
import type { PageResponse } from './accounts'

export type TransactionStatus = 'PENDING' | 'COMPLETED' | 'FAILED' | 'REVERSED' | 'SCHEDULED'

export interface CreateTransferPayload {
  fromAccountPublicId: string
  beneficiaryPublicId: string
  amount: string
  description?: string
  category?: string
  pin: string
}

export interface TransferItem {
  publicId: string
  reference: string
  transactionType: 'INTERNAL_TRANSFER'
  status: TransactionStatus
  direction: 'DEBIT' | 'CREDIT'
  amount: string
  fromAccountPublicId: string
  fromAccountMasked: string
  toAccountMasked: string
  recipientName: string
  description: string
  category: string | null
  balanceAfter: string | null
  completedAt: string | null
  createdAt: string
}

export interface TransferLimitsItem {
  perTransferLimit: string
  dailyLimit: string
  dailyUsed: string
  dailyRemaining: string
  monthlyLimit: string
  monthlyUsed: string
  monthlyRemaining: string
}

export async function executeTransfer(
  payload: CreateTransferPayload,
  idempotencyKey: string,
): Promise<TransferItem> {
  const { data } = await apiClient.post<TransferItem>('/transfers', payload, {
    headers: {
      'Idempotency-Key': idempotencyKey,
    },
  })
  return data
}

export async function fetchTransferLimits(): Promise<TransferLimitsItem> {
  const { data } = await apiClient.get<TransferLimitsItem>('/transfers/limits')
  return data
}

export async function fetchTransferHistory(page = 0, size = 10): Promise<PageResponse<TransferItem>> {
  const { data } = await apiClient.get<PageResponse<TransferItem>>('/transfers/history', {
    params: { page, size },
  })
  return data
}
