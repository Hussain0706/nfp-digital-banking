import { apiClient } from './client'
import type { PageResponse } from './accounts'
import type { TransactionSummary } from './dashboard'

export type TransactionTypeFilter = '' | 'INTERNAL_TRANSFER' | 'DEPOSIT' | 'WITHDRAWAL' | 'REVERSAL'
export type TransactionStatusFilter = '' | 'PENDING' | 'SCHEDULED' | 'COMPLETED' | 'FAILED' | 'REVERSED'

export interface TransactionSearchParams {
  query?: string
  accountPublicId?: string
  type?: TransactionTypeFilter
  status?: TransactionStatusFilter
  fromDate?: string
  toDate?: string
  minAmount?: string
  maxAmount?: string
  page?: number
  size?: number
}

export interface TransactionDetail extends TransactionSummary {
  fromAccountMasked: string
  toAccountMasked: string
  failureCode: string | null
  failureReason: string | null
  ledgerEntries: Array<{
    accountMasked: string
    entryType: 'DEBIT' | 'CREDIT'
    amount: string
    balanceAfter: string
  }>
}

export interface StatementLineItem {
  createdAt: string
  reference: string
  transactionType: TransactionSummary['transactionType']
  description: string
  counterpartyMasked: string
  direction: 'DEBIT' | 'CREDIT'
  debitAmount: string
  creditAmount: string
  balanceAfter: string
}

export interface StatementSummary {
  accountPublicId: string
  accountNumberMasked: string
  ifscCode: string
  branchName: string
  accountHolderName: string
  fromDate: string
  toDate: string
  openingBalance: string
  totalCredits: string
  totalDebits: string
  closingBalance: string
  entryCount: number
  lines: StatementLineItem[]
}

export async function searchTransactions(
  params: TransactionSearchParams,
): Promise<PageResponse<TransactionSummary>> {
  const cleanParams: Record<string, string | number> = {
    page: params.page ?? 0,
    size: params.size ?? 10,
  }
  if (params.query?.trim()) cleanParams.query = params.query.trim()
  if (params.accountPublicId) cleanParams.accountPublicId = params.accountPublicId
  if (params.type) cleanParams.type = params.type
  if (params.status) cleanParams.status = params.status
  if (params.fromDate) cleanParams.fromDate = params.fromDate
  if (params.toDate) cleanParams.toDate = params.toDate
  if (params.minAmount?.trim()) cleanParams.minAmount = params.minAmount.trim()
  if (params.maxAmount?.trim()) cleanParams.maxAmount = params.maxAmount.trim()

  const { data } = await apiClient.get<PageResponse<TransactionSummary>>('/transactions', {
    params: cleanParams,
  })
  return data
}

export async function fetchTransactionDetail(reference: string): Promise<TransactionDetail> {
  const { data } = await apiClient.get<TransactionDetail>(
    `/transactions/${encodeURIComponent(reference)}`,
  )
  return data
}

export async function downloadReceiptPdf(reference: string): Promise<void> {
  const { data } = await apiClient.get<Blob>(
    `/transactions/${encodeURIComponent(reference)}/receipt`,
    { responseType: 'blob' },
  )
  triggerBlobDownload(data, `NFP-Receipt-${reference}.pdf`)
}

export async function fetchStatementSummary(params: {
  accountPublicId?: string
  fromDate?: string
  toDate?: string
}): Promise<StatementSummary> {
  const cleanParams: Record<string, string> = {}
  if (params.accountPublicId) cleanParams.accountPublicId = params.accountPublicId
  if (params.fromDate) cleanParams.fromDate = params.fromDate
  if (params.toDate) cleanParams.toDate = params.toDate

  const { data } = await apiClient.get<StatementSummary>('/statements/summary', {
    params: cleanParams,
  })
  return data
}

export async function downloadStatementPdf(params: {
  accountPublicId?: string
  fromDate?: string
  toDate?: string
}): Promise<void> {
  const cleanParams: Record<string, string> = {}
  if (params.accountPublicId) cleanParams.accountPublicId = params.accountPublicId
  if (params.fromDate) cleanParams.fromDate = params.fromDate
  if (params.toDate) cleanParams.toDate = params.toDate

  const { data } = await apiClient.get<Blob>('/statements/download', {
    params: cleanParams,
    responseType: 'blob',
  })
  const fromLabel = params.fromDate ?? 'statement'
  const toLabel = params.toDate ?? 'latest'
  triggerBlobDownload(data, `NFP-Statement-${fromLabel}-to-${toLabel}.pdf`)
}

function triggerBlobDownload(blob: Blob, filename: string): void {
  const url = window.URL.createObjectURL(blob)
  const link = document.createElement('a')
  link.href = url
  link.download = filename
  document.body.appendChild(link)
  link.click()
  link.remove()
  window.URL.revokeObjectURL(url)
}
