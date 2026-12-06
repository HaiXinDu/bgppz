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
      username: `g${tag}${suffix}`,
      email: `g${tag}${suffix}@example.com`,
      nickname: `玩家${tag}`,
      password: 'secret123',
      ...(await captcha())
    })
  })
  const payload = await response.json()
  if (payload.code !== 0) {
    throw new Error(`注册失败: ${payload.message}`)
  }
  return payload.data
}

const users = [await register('A'), await register('B'), await register('C')]
const tableResponse = await fetch(`${backend}/api/tables`, {
  method: 'POST',
  headers: { Authorization: `Bearer ${users[0].token}` }
})
const tableId = (await tableResponse.json()).data.tableId

const browser = await chromium.launch()
const pages = []
for (const user of users) {
  const page = await browser.newPage({ viewport: { width: 1280, height: 900 } })
  await page.addInitScript((values) => {
    localStorage.setItem('wz_token', values[0])
    localStorage.setItem('wz_uid', String(values[1]))
    localStorage.setItem('wz_nickname', values[2])
  }, [user.token, user.userId, user.nickname])
  await page.goto(`http://127.0.0.1:5174/?tableId=${tableId}`)
  await page.waitForSelector('.code')
  pages.push(page)
}

for (const page of pages) {
  await page.getByRole('button', { name: '准备' }).click()
}

await pages[0].getByRole('button', { name: '3 分' }).click()
await pages[0].waitForTimeout(1200)
await pages[0].locator('.hand .card').first().click()
await pages[0].getByRole('button', { name: '出牌' }).click()
await pages[0].waitForTimeout(1200)

await pages[0].screenshot({ path: '/tmp/shot-game.png' })
await pages[1].screenshot({ path: '/tmp/shot-game-farmer.png' })

await browser.close()
console.log('table=' + tableId)
