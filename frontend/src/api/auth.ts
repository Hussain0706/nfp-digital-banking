import { apiClient } from './client'

export type RoleName = 'CUSTOMER' | 'EMPLOYEE' | 'ADMIN'

export interface UserSummary {
  publicId: string
  emailMasked: string
  firstName: string
  lastName: string
  roles: RoleName[]
  lastLoginAt: string | null
}

export interface AuthTokenResponse {
  accessToken: string
  tokenType: string
  expiresInSeconds: number
  user: UserSummary
}

export interface MessageResponse {
  message: string
}

export interface RegisterPayload {
  firstName: string
  lastName: string
  email: string
  phone: string
  password: string
}

export async function registerCustomer(payload: RegisterPayload): Promise<MessageResponse> {
  const { data } = await apiClient.post<MessageResponse>('/auth/register', payload)
  return data
}

export async function verifyEmailOtp(payload: { email: string; otp: string }): Promise<MessageResponse> {
  const { data } = await apiClient.post<MessageResponse>('/auth/verify-otp', payload)
  return data
}

export async function resendEmailOtp(payload: { email: string }): Promise<MessageResponse> {
  const { data } = await apiClient.post<MessageResponse>('/auth/resend-otp', payload)
  return data
}

export async function loginWithPassword(payload: {
  email: string
  password: string
}): Promise<AuthTokenResponse> {
  const { data } = await apiClient.post<AuthTokenResponse>('/auth/login', payload)
  return data
}

export async function refreshSession(): Promise<AuthTokenResponse> {
  const { data } = await apiClient.post<AuthTokenResponse>('/auth/refresh', null, {
    headers: { 'X-Requested-With': 'MeridianBank' },
  })
  return data
}

export async function logoutSession(): Promise<void> {
  await apiClient.post('/auth/logout')
}

export async function setTransactionPin(payload: {
  pin: string
  currentPin?: string
}): Promise<MessageResponse> {
  const { data } = await apiClient.post<MessageResponse>('/security/pin', payload)
  return data
}
