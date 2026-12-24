import { apiClient } from './client'
import type { AccountItem, PageResponse } from './accounts'

export type UnfreezeRequestStatus = 'PENDING' | 'APPROVED' | 'REJECTED'
export type TicketStatus = 'OPEN' | 'IN_PROGRESS' | 'RESOLVED' | 'CLOSED'
export type TicketPriority = 'LOW' | 'NORMAL' | 'HIGH' | 'URGENT'

export interface EmployeeCustomerSummary {
  userPublicId: string
  firstName: string
  lastName: string
  emailMasked: string
  phoneMasked: string
  kycStatus: 'NOT_SUBMITTED' | 'PENDING' | 'APPROVED' | 'REJECTED'
  userStatus: 'PENDING_OTP' | 'ACTIVE' | 'LOCKED' | 'DISABLED'
  accountCount: number
  createdAt: string
}

export interface EmployeeCustomerDetail {
  userPublicId: string
  firstName: string
  lastName: string
  emailMasked: string
  phoneMasked: string
  city: string | null
  state: string | null
  kycStatus: 'NOT_SUBMITTED' | 'PENDING' | 'APPROVED' | 'REJECTED'
  userStatus: 'PENDING_OTP' | 'ACTIVE' | 'LOCKED' | 'DISABLED'
  lastLoginAt: string | null
  accounts: AccountItem[]
}

export interface UnfreezeRequestItem {
  publicId: string
  accountPublicId: string
  accountNumberMasked: string
  customerEmailMasked: string
  requestedByEmailMasked: string
  reason: string
  status: UnfreezeRequestStatus
  decidedByEmailMasked: string | null
  decisionNote: string | null
  decidedAt: string | null
  createdAt: string
}

export interface TicketMessageItem {
  publicId: string
  senderName: string
  senderEmailMasked: string
  staffReply: boolean
  message: string
  createdAt: string
}

export interface SupportTicketSummary {
  publicId: string
  subject: string
  description: string
  status: TicketStatus
  priority: TicketPriority
  customerName: string
  customerEmailMasked: string
  assignedEmployeeEmailMasked: string | null
  createdAt: string
  updatedAt: string
}

export interface SupportTicketDetail extends SupportTicketSummary {
  messages: TicketMessageItem[]
}

export async function searchEmployeeCustomers(
  query = '',
  page = 0,
  size = 15,
): Promise<PageResponse<EmployeeCustomerSummary>> {
  const { data } = await apiClient.get<PageResponse<EmployeeCustomerSummary>>('/employee/customers', {
    params: { query: query || undefined, page, size },
  })
  return data
}

export async function fetchEmployeeCustomerDetail(
  userPublicId: string,
): Promise<EmployeeCustomerDetail> {
  const { data } = await apiClient.get<EmployeeCustomerDetail>(`/employee/customers/${userPublicId}`)
  return data
}

export async function freezeCustomerAccount(
  accountPublicId: string,
  reason: string,
): Promise<AccountItem> {
  const { data } = await apiClient.patch<AccountItem>(`/employee/accounts/${accountPublicId}/freeze`, {
    reason,
  })
  return data
}

export async function requestAccountUnfreeze(
  accountPublicId: string,
  reason: string,
): Promise<UnfreezeRequestItem> {
  const { data } = await apiClient.post<UnfreezeRequestItem>(
    `/employee/accounts/${accountPublicId}/unfreeze-requests`,
    { reason },
  )
  return data
}

export async function fetchEmployeeUnfreezeRequests(
  status?: UnfreezeRequestStatus,
): Promise<PageResponse<UnfreezeRequestItem>> {
  const { data } = await apiClient.get<PageResponse<UnfreezeRequestItem>>('/employee/unfreeze-requests', {
    params: { status: status || undefined, size: 30 },
  })
  return data
}

export async function decideAdminUnfreezeRequest(
  publicId: string,
  decision: 'APPROVED' | 'REJECTED',
  reason: string,
): Promise<UnfreezeRequestItem> {
  const { data } = await apiClient.patch<UnfreezeRequestItem>(
    `/admin/unfreeze-requests/${publicId}/decision`,
    { decision, reason },
  )
  return data
}

export async function createSupportTicket(payload: {
  subject: string
  description: string
  priority: TicketPriority
}): Promise<SupportTicketDetail> {
  const { data } = await apiClient.post<SupportTicketDetail>('/support/tickets', payload)
  return data
}

export async function fetchSupportTickets(
  page = 0,
  size = 15,
): Promise<PageResponse<SupportTicketSummary>> {
  const { data } = await apiClient.get<PageResponse<SupportTicketSummary>>('/support/tickets', {
    params: { page, size },
  })
  return data
}

export async function fetchEmployeeTicketInbox(
  status?: TicketStatus,
  page = 0,
  size = 15,
): Promise<PageResponse<SupportTicketSummary>> {
  const { data } = await apiClient.get<PageResponse<SupportTicketSummary>>('/employee/tickets', {
    params: { status: status || undefined, page, size },
  })
  return data
}

export async function fetchSupportTicketDetail(publicId: string): Promise<SupportTicketDetail> {
  const { data } = await apiClient.get<SupportTicketDetail>(`/support/tickets/${publicId}`)
  return data
}

export async function postTicketMessage(
  publicId: string,
  message: string,
): Promise<SupportTicketDetail> {
  const { data } = await apiClient.post<SupportTicketDetail>(`/support/tickets/${publicId}/messages`, {
    message,
  })
  return data
}

export async function updateTicketAsStaff(
  publicId: string,
  payload: {
    status?: TicketStatus
    priority?: TicketPriority
    assignToMe?: boolean
  },
): Promise<SupportTicketSummary> {
  const { data } = await apiClient.patch<SupportTicketSummary>(`/employee/tickets/${publicId}`, payload)
  return data
}
