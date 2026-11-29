import axios, { type AxiosError, type AxiosRequestConfig } from 'axios'

declare module 'axios' {
  interface AxiosRequestConfig {
    prdSessionGeneration?: number
  }
}

interface Result<T> {
  code: number
  message: string
  data: T
}

export interface ApiErrorDetails {
  errorCode: string
  requestId?: string
  fieldErrors?: Record<string, string>
  conflicts?: unknown
}

export class ApiError extends Error {
  constructor(
    message: string,
    public readonly status: number,
    public readonly details: ApiErrorDetails,
    public readonly retryAfter?: number,
    public readonly sessionGeneration?: number,
  ) {
    super(message)
    this.name = 'ApiError'
  }
}

export const http = axios.create({ baseURL: '/api', timeout: 30_000 })

http.interceptors.response.use(async (response) => {
  const result = response.data as Partial<Result<unknown>> | undefined
  if (response.config.responseType !== 'blob' && result?.code !== 200) {
    throw new ApiError(result?.message ?? '服务器响应格式有误', response.status, {
      errorCode: 'INVALID_RESPONSE',
      requestId: response.headers['x-request-id'],
    })
  }
  return response
}, async (failure: AxiosError<Result<ApiErrorDetails>>) => {
  const response = failure.response
  const payload = response?.data
  const result = payload instanceof Blob ? await readErrorBlob(payload) : payload
  const retryAfter = Number(response?.headers['retry-after'])
  const invalidCurrentPassword = failure.config?.url === '/auth/password' && result?.data?.errorCode === 'UNAUTHENTICATED'
  throw new ApiError(
    result?.message ?? (response ? '请求失败' : '网络连接失败'),
    response?.status ?? 0,
    {
      ...result?.data,
      requestId: result?.data?.requestId ?? response?.headers['x-request-id'],
      errorCode: result?.data?.errorCode ?? (response ? 'HTTP_ERROR' : 'NETWORK_ERROR'),
    },
    Number.isFinite(retryAfter) ? retryAfter : undefined,
    invalidCurrentPassword ? undefined : failure.config?.prdSessionGeneration,
  )
})

export async function request<T>(config: AxiosRequestConfig): Promise<T> {
  return (await http.request<Result<T>>(config)).data.data
}

async function readErrorBlob(value: Blob): Promise<Result<ApiErrorDetails> | undefined> {
  if (!value.type.includes('json')) return
  try {
    return JSON.parse(await value.text()) as Result<ApiErrorDetails>
  } catch {
    return undefined
  }
}
