import { currentToken } from './auth'

export class ApiError extends Error {
  constructor(
    public readonly code: number,
    message: string
  ) {
    super(message)
  }
}

interface Envelope<T> {
  code: number
  message: string
  data: T
}

export async function http<T>(
  path: string,
  options: { method?: string; body?: unknown } = {}
): Promise<T> {
  const token = currentToken()
  const response = await fetch(path, {
    method: options.method ?? (options.body === undefined ? 'GET' : 'POST'),
    headers: {
      'Content-Type': 'application/json',
      ...(token ? { Authorization: `Bearer ${token}` } : {})
    },
    body: options.body === undefined ? undefined : JSON.stringify(options.body)
  })

  let payload: Envelope<T>
  try {
    payload = (await response.json()) as Envelope<T>
  } catch {
    throw new ApiError(-1, '服务暂时不可用，请稍后重试')
  }
  if (payload.code !== 0) {
    throw new ApiError(payload.code, payload.message || '请求失败')
  }
  return payload.data
}
