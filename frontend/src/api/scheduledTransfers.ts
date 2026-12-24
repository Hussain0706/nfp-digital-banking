import { apiClient } from './client'
import type { PageResponse } from './accounts'

export type ScheduledFrequency = 'ONE_TIME' | 'WEEKLY' | 'MONTHLY'
export type ScheduledTransferStatus = 'ACTIVE' | 'PAUSED' | 'COMPLETED' | 'CANCELLED' | 'FAILED'

export interface ScheduledTransferItem {
  publicId: string
  fromAccountPublicId: string
  fromAccountNumberMasked: string
  beneficiaryPublicId: string
  beneficiaryName: string
  beneficiaryAccountMasked: string
  amount: string
  frequency: ScheduledFrequency
  status: ScheduledTransferStatus
  description: string | null
  category: string | null
  nextRunAt: string
  lastRunAt: string | null
  lastTransactionReference: string | null
  retryCount: number
  lastError: string | null
  endDate: string | null
  createdAt: string
}

export interface CreateScheduledTransferPayload {
  fromAccountPublicId: string
  beneficiaryPublicId: string
  amount: string
  frequency: ScheduledFrequency
  nextRunAt: string
  endDate?: string
  description?: string
  category?: string
  pin: string
}

export async function fetchScheduledTransfers(
  page = 0,
  size = 20,
): Promise<PageResponse<ScheduledTransferItem>> {
  const { data } = await apiClient.get<PageResponse<ScheduledTransferItem>>(
    '/scheduled-transfers',
    { params: { page, size } },
  )
  return data
}

export async function createScheduledTransfer(
  payload: CreateScheduledTransferPayload,
): Promise<ScheduledTransferItem> {
  const { data } = await apiClient.post<ScheduledTransferItem>('/scheduled-transfers', payload)
  return data
}

export async function pauseScheduledTransfer(publicId: string): Promise<ScheduledTransferItem> {
  const { data } = await apiClient.patch<ScheduledTransferItem>(
    `/scheduled-transfers/${publicId}/pause`,
  )
  return data
}

export async function resumeScheduledTransfer(publicId: string): Promise<ScheduledTransferItem> {
  const { data } = await apiClient.patch<ScheduledTransferItem>(
    `/scheduled-transfers/${publicId}/resume`,
  )
  return data
}

export async function cancelScheduledTransfer(publicId: string): Promise<ScheduledTransferItem> {
  const { data } = await apiClient.delete<ScheduledTransferItem>(
    `/scheduled-transfers/${publicId}`,
  )
  return data
}
