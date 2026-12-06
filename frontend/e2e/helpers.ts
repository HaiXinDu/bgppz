import { expect, type APIRequestContext } from '@playwright/test'

/** 牌桌 dev server（带 /api 代理） */
export const API = 'http://127.0.0.1:5174'
export const PORTAL = 'http://127.0.0.1:5173'

export interface TestUser {
  token: string
  userId: number
  nickname: string
  email: string
}

export async function solveCaptcha(
  request: APIRequestContext,
  base = API
): Promise<{ captchaId: string; captchaAnswer: number }> {
  const response = await request.get(`${base}/api/auth/captcha`)
  const payload = await response.json()
  expect(payload.code).toBe(0)
  const { captchaId, question } = payload.data as { captchaId: string; question: string }
  const match = /(-?\d+)\s*([+-])\s*(-?\d+)/.exec(question)
  expect(match, `无法解析验证码: ${question}`).not.toBeNull()
  const left = Number(match![1])
  const right = Number(match![3])
  const answer = match![2] === '+' ? left + right : left - right
  return { captchaId, captchaAnswer: answer }
}

export async function registerUser(
  request: APIRequestContext,
  tag: string,
  base = API
): Promise<TestUser> {
  const captcha = await solveCaptcha(request, base)
  const suffix = `${Date.now()}${Math.floor(Math.random() * 1000)}`
  const username = `e${tag}${suffix}`.slice(0, 32)
  const response = await request.post(`${base}/api/auth/register`, {
    data: {
      username,
      email: `${username}@example.com`,
      nickname: `玩家${tag}`,
      password: 'secret123',
      ...captcha
    }
  })
  const payload = await response.json()
  expect(payload.code, payload.message).toBe(0)
  return payload.data as TestUser
}

/** 在页面上读取验证码题目并填入答案 */
export async function fillCaptchaOnPage(page: import('@playwright/test').Page): Promise<void> {
  const text = await page.locator('.captcha-question').innerText()
  const match = /(-?\d+)\s*([+-])\s*(-?\d+)/.exec(text)
  expect(match, `无法解析验证码: ${text}`).not.toBeNull()
  const left = Number(match![1])
  const right = Number(match![3])
  const answer = match![2] === '+' ? left + right : left - right
  await page.locator('#captcha').fill(String(answer))
}
