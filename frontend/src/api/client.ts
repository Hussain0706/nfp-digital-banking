import axios, { AxiosError, type InternalAxiosRequestConfig } from 'axios'

export interface ProblemDetail {
  type?: string
  title?: string
  status?: number
  detail?: string
  code?: string
  traceId?: string
  fieldErrors?: Array<{ field: string; message: string }>
}

// Access token stays in JavaScript memory only; never written to localStorage or sessionStorage.
let inMemoryAccessToken: string | null = null
let onSessionInvalidated: (() => void) | null = null
let refreshPromise: Promise<string | null> | null = null

export function setInMemoryAccessToken(token: string | null) {
  inMemoryAccessToken = token
}

export function getInMemoryAccessToken(): string | null {
  return inMemoryAccessToken
}

export function registerSessionInvalidatedHandler(handler: () => void) {
  onSessionInvalidated = handler
}

export const apiClient = axios.create({
  baseURL: '/api/v1',
  withCredentials: true,
  headers: {
    'Content-Type': 'application/json',
  },
})

apiClient.interceptors.request.use((config: InternalAxiosRequestConfig) => {
  if (inMemoryAccessToken && !config.headers.Authorization) {
    config.headers.Authorization = `Bearer ${inMemoryAccessToken}`
  }
  return config
})

interface RetriableConfig extends InternalAxiosRequestConfig {
  _retry?: boolean
}

apiClient.interceptors.response.use(
  (response) => response,
  async (error: AxiosError<ProblemDetail>) => {
    const original = error.config as RetriableConfig | undefined
    const status = error.response?.status

    if (
      status === 401 &&
      original &&
      !original._retry &&
      !original.url?.includes('/auth/login') &&
      !original.url?.includes('/auth/refresh')
    ) {
      original._retry = true
      if (!refreshPromise) {
        refreshPromise = apiClient
          .post<{ accessToken: string }>('/auth/refresh', null, {
            headers: { 'X-Requested-With': 'MeridianBank' },
          })
          .then((res) => {
            setInMemoryAccessToken(res.data.accessToken)
            return res.data.accessToken
          })
          .catch(() => {
            setInMemoryAccessToken(null)
            onSessionInvalidated?.()
            return null
          })
          .finally(() => {
            refreshPromise = null
          })
      }

      const freshToken = await refreshPromise
      if (freshToken) {
        original.headers.Authorization = `Bearer ${freshToken}`
        return apiClient(original)
      }
    }

    return Promise.reject(error)
  },
)

export function extractApiError(error: unknown): {
  message: string
  code?: string
  traceId?: string
  fieldErrors?: Array<{ field: string; message: string }>
} {
  if (axios.isAxiosError<ProblemDetail>(error)) {
    const data = error.response?.data
    if (data && typeof data === 'object' && data.detail) {
      return {
        message: data.detail,
        code: data.code,
        traceId: data.traceId,
        fieldErrors: data.fieldErrors,
      }
    }
    if (!error.response || error.response.status >= 500) {
      return {
        message:
          'Unable to reach the NFP banking server (port 8080). Start the Spring Boot backend and try again.',
      }
    }
    return {
      message: error.message || 'Unable to complete the request.',
    }
  }
  return { message: 'An unexpected client error occurred.' }
}
