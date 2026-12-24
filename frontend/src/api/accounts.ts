import { apiClient } from './client'

export type AccountStatus = 'PENDING_KYC' | 'ACTIVE' | 'FROZEN' | 'CLOSED'
export type KycDocumentType = 'IDENTITY_CARD' | 'TAX_ID_CARD' | 'UTILITY_BILL' | 'PASSPORT'
export type KycReviewStatus = 'PENDING' | 'APPROVED' | 'REJECTED'

export interface AccountStatusHistoryItem {
  previousStatus: AccountStatus | null
  newStatus: AccountStatus
  reason: string
  changedAt: string
}

export interface AccountItem {
  publicId: string
  accountNumberMasked: string
  ifscCode: string
  branchName: string
  accountType: 'SAVINGS' | 'SYSTEM'
  status: AccountStatus
  balance: string
  minimumBalance: string
  openedAt: string | null
  closedAt: string | null
  createdAt: string
  statusHistory: AccountStatusHistoryItem[]
}

export interface KycDocumentItem {
  publicId: string
  customerPublicId: string
  customerName: string
  customerEmailMasked: string
  documentType: KycDocumentType
  documentNumberMasked: string
  originalFilename: string
  contentType: string
  fileSizeBytes: number
  status: KycReviewStatus
  rejectionReason: string | null
  createdAt: string
  reviewedAt: string | null
}

export interface PageResponse<T> {
  content: T[]
  number: number
  size: number
  totalElements: number
  totalPages: number
}

export async function fetchMyAccounts(): Promise<AccountItem[]> {
  const { data } = await apiClient.get<AccountItem[]>('/accounts')
  return data
}

export async function requestSavingsAccount(): Promise<AccountItem> {
  const { data } = await apiClient.post<AccountItem>('/accounts')
  return data
}

export async function revealAccountNumber(
  publicId: string,
  pin: string,
): Promise<{ publicId: string; accountNumber: string }> {
  const { data } = await apiClient.post<{ publicId: string; accountNumber: string }>(
    `/accounts/${publicId}/reveal`,
    { pin },
  )
  return data
}

export async function fetchMyKycDocuments(): Promise<KycDocumentItem[]> {
  const { data } = await apiClient.get<KycDocumentItem[]>('/kyc/documents')
  return data
}

export async function uploadKycDocument(payload: {
  documentType: KycDocumentType
  documentNumberMasked: string
  file: File
}): Promise<KycDocumentItem> {
  const formData = new FormData()
  formData.append('documentType', payload.documentType)
  formData.append('documentNumberMasked', payload.documentNumberMasked)
  formData.append('file', payload.file)

  const { data } = await apiClient.post<KycDocumentItem>('/kyc/documents', formData, {
    headers: { 'Content-Type': 'multipart/form-data' },
  })
  return data
}

export async function fetchPendingKycQueue(page = 0, size = 20): Promise<PageResponse<KycDocumentItem>> {
  const { data } = await apiClient.get<PageResponse<KycDocumentItem>>('/employee/kyc/pending', {
    params: { page, size },
  })
  return data
}

export async function fetchKycDocumentBlob(publicId: string): Promise<Blob> {
  const { data } = await apiClient.get<Blob>(`/employee/kyc/${publicId}/file`, {
    responseType: 'blob',
  })
  return data
}

export async function decideKyc(payload: {
  publicId: string
  decision: 'APPROVED' | 'REJECTED'
  reason: string
}): Promise<KycDocumentItem> {
  const { data } = await apiClient.patch<KycDocumentItem>(`/employee/kyc/${payload.publicId}/decision`, {
    decision: payload.decision,
    reason: payload.reason,
  })
  return data
}
