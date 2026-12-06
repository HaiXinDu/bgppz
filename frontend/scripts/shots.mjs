import { chromium } from '@playwright/test'

const backend = 'http://127.0.0.1:8081'
const suffix = Date.now()

async function captcha() {
  const payload = await (await fetch(`${backend}/api/auth/captcha`)).json()
  const match = /(-?\d+)\s*([+-])\s*(-?\d+)/.exec(payload.data.question)
  const answer = match[2] === '+'
    ? Number(match[1]) + Number(match[3])
    : Number(match[1]) - Number(match[3])
  return { captchaId: payload.data.captchaId, captchaAnswer: answer }
}

async function register(tag) {
  const response = await fetch(`${backend}/api/auth/register`, {
    method: 'POST',
    headers: { 'Content-Type': 'application/json' },
    body: JSON.stringify({
      username: `shot${tag}${suffix}`,
      email: `shot${tag}${suffix}@example.com`,
      nickname: `玩家${tag}`,
      password: 'secret123',
      ...(await captcha())
    })
  })
  return (await response.json()).data
}

async function adminToken() {
  const response = await fetch(`${backend}/api/auth/login`, {
    method: 'POST',
    headers: { 'Content-Type': 'application/json' },
    body: JSON.stringify({ account: 'admin', password: 'admin123456', ...(await captcha()) })
  })
  return (await response.json()).data.token
}

const user = await register('A')
const token = await adminToken()

const browser = await chromium.launch()

const portal = await browser.newPage({ viewport: { width: 1280, height: 900 } })
await portal.goto('http://127.0.0.1:5173/')
await portal.waitForTimeout(1200)
await portal.screenshot({ path: '/tmp/shot-portal.png', fullPage: true })

const login = await browser.newPage({ viewport: { width: 1280, height: 900 } })
await login.goto('http://127.0.0.1:5173/#/login')
await login.waitForTimeout(900)
await login.screenshot({ path: '/tmp/shot-login.png' })

const registerPage = await browser.newPage({ viewport: { width: 1280, height: 1000 } })
await registerPage.goto('http://127.0.0.1:5173/#/register')
await registerPage.waitForTimeout(900)
await registerPage.screenshot({ path: '/tmp/shot-register.png', fullPage: true })

const rules = await browser.newPage({ viewport: { width: 1280, height: 900 } })
await rules.goto('http://127.0.0.1:5173/#/rules')
await rules.waitForTimeout(800)
await rules.screenshot({ path: '/tmp/shot-rules.png', fullPage: false })

const table = await browser.newPage({ viewport: { width: 1280, height: 900 } })
await table.addInitScript((values) => {
  localStorage.setItem('wz_token', values[0])
  localStorage.setItem('wz_uid', String(values[1]))
  localStorage.setItem('wz_nickname', values[2])
}, [user.token, user.userId, user.nickname])
await table.goto('http://127.0.0.1:5174/')
await table.waitForTimeout(2500)
await table.screenshot({ path: '/tmp/shot-table.png' })

const admin = await browser.newPage({ viewport: { width: 1440, height: 1000 } })
await admin.addInitScript((value) => localStorage.setItem('wz_admin_token', value), token)
await admin.goto('http://127.0.0.1:5175/')
await admin.waitForTimeout(2000)
await admin.screenshot({ path: '/tmp/shot-admin.png', fullPage: true })

await browser.close()
console.log('done')
