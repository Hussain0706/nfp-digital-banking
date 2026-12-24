import { apiClient } from './client'

export type BeneficiaryStatus = 'PENDING' | 'ACTIVE' | 'BLOCKED'

export interface BeneficiaryItem {
  publicId: string
  beneficiaryName: string
  accountNumberMasked: string
  ifscCode: string
  nickname: string | null
  status: BeneficiaryStatus
  activeAfter: string
  remainingCoolingSeconds: number
  createdAt: string
}

export interface CreateBeneficiaryPayload {
  beneficiaryName: string
  accountNumber: string
  ifscCode: string
  nickname?: string
}

export async function fetchBeneficiaries(): Promise<BeneficiaryItem[]> {
  const { data } = await apiClient.get<BeneficiaryItem[]>('/beneficiaries')
  return data
}

export async function addBeneficiary(payload: CreateBeneficiaryPayload): Promise<BeneficiaryItem> {
  const { data } = await apiClient.post<BeneficiaryItem>('/beneficiaries', payload)
  return data
}

export async function deleteBeneficiary(publicId: string): Promise<void> {
  await apiClient.delete(`/beneficiaries/${publicId}`)
}
