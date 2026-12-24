import { apiClient } from './client'
import type { PageResponse } from './accounts'
import type { MessageResponse } from './auth'
import type { NotificationItem } from './dashboard'

export interface SecurityEventItem {
  action: string
  outcome: 'SUCCESS' | 'FAILURE'
  ipAddress: string | null
  reason: string | null
  createdAt: string
}

export interface ProfileData {
  publicId: string
  emailMasked: string
  firstName: string
  lastName: string
  phone: string
  phoneMasked: string
  dateOfBirth: string | null
  addressLine: string | null
  city: string | null
  state: string | null
  postalCode: string | null
  kycStatus: 'NOT_SUBMITTED' | 'PENDING' | 'APPROVED' | 'REJECTED'
  pinSet: boolean
  pinLocked: boolean
  pinUpdatedAt: string | null
  lastLoginAt: string | null
  roles: string[]
  recentSecurityEvents: SecurityEventItem[]
}

export interface SessionItem {
  id: number
  deviceInfo: string
  createdAt: string
  expiresAt: string
  currentSession: boolean
}

export async function fetchProfile(): Promise<ProfileData> {
  const { data } = await apiClient.get<ProfileData>('/profile')
  return data
}

export async function updateProfile(payload: {
  firstName: string
  lastName: string
  phone: string
  dateOfBirth?: string | null
  addressLine?: string | null
  city?: string | null
  state?: string | null
  postalCode?: string | null
}): Promise<ProfileData> {
  const { data } = await apiClient.put<ProfileData>('/profile', {
    ...payload,
    dateOfBirth: payload.dateOfBirth || null,
    addressLine: payload.addressLine || null,
    city: payload.city || null,
    state: payload.state || null,
    postalCode: payload.postalCode || null,
  })
  return data
}

export async function changePassword(payload: {
  currentPassword: string
  newPassword: string
}): Promise<MessageResponse> {
  const { data } = await apiClient.post<MessageResponse>('/profile/change-password', payload)
  return data
}

export async function setOrChangePin(payload: {
  pin: string
  currentPin?: string
}): Promise<MessageResponse> {
  const { data } = await apiClient.post<MessageResponse>('/security/pin', payload)
  return data
}

export async function requestPinResetOtp(): Promise<MessageResponse> {
  const { data } = await apiClient.post<MessageResponse>('/security/pin/reset-otp')
  return data
}

export async function resetPinWithOtp(payload: {
  otp: string
  newPin: string
}): Promise<MessageResponse> {
  const { data } = await apiClient.post<MessageResponse>('/security/pin/reset', payload)
  return data
}

export async function fetchActiveSessions(): Promise<SessionItem[]> {
  const { data } = await apiClient.get<SessionItem[]>('/security/sessions')
  return data
}

export async function revokeSession(sessionId: number): Promise<void> {
  await apiClient.delete(`/security/sessions/${sessionId}`)
}

export async function forgotPassword(email: string): Promise<MessageResponse> {
  const { data } = await apiClient.post<MessageResponse>('/auth/forgot-password', { email })
  return data
}

export async function resetPassword(payload: {
  email: string
  otp: string
  newPassword: string
}): Promise<MessageResponse> {
  const { data } = await apiClient.post<MessageResponse>('/auth/reset-password', payload)
  return data
}

export async function fetchNotifications(
  page = 0,
  size = 15,
  unreadOnly = false,
): Promise<PageResponse<NotificationItem>> {
  const { data } = await apiClient.get<PageResponse<NotificationItem>>('/notifications', {
    params: { page, size, unreadOnly },
  })
  return data
}

export async function fetchUnreadNotificationCount(): Promise<number> {
  const { data } = await apiClient.get<{ unreadCount: number }>('/notifications/unread-count')
  return data.unreadCount
}

export async function markNotificationRead(publicId: string): Promise<NotificationItem> {
  const { data } = await apiClient.patch<NotificationItem>(`/notifications/${publicId}/read`)
  return data
}

export async function markAllNotificationsRead(): Promise<MessageResponse> {
  const { data } = await apiClient.patch<MessageResponse>('/notifications/read-all')
  return data
}
