import { clearSession, currentToken } from './auth'

export class ApiError extends Error {
  constructor(
    public readonly code: number,
    message: string
  ) {
    super(message)
  }
}

interface Envelope<T> {
  code?: number
  message?: string
  data: T
}

export async function http<T>(
  path: string,
  options: { method?: string; body?: unknown; signal?: AbortSignal } = {}
): Promise<T> {
  const token = currentToken()
  const response = await fetch(path, {
    signal: options.signal,
    method: options.method ?? (options.body === undefined ? 'GET' : 'POST'),
    headers: {
      'Content-Type': 'application/json',
      ...(token ? { Authorization: `Bearer ${token}` } : {})
    },
    body: options.body === undefined ? undefined : JSON.stringify(options.body)
  })

  if (response.status === 401 && !options.signal?.aborted) {
    clearSession()
  }

  let payload: Envelope<T>
  try {
    payload = (await response.json()) as Envelope<T>
  } catch {
    throw new ApiError(-1, '服务暂时不可用，请稍后重试')
  }
  if (typeof payload.code !== 'number' || payload.code !== 0) {
    if (payload.code === 40100 && !options.signal?.aborted) {
      clearSession()
    }
    throw new ApiError(typeof payload.code === 'number' ? payload.code : -1, payload.message || '请求失败')
  }
  return payload.data
}
