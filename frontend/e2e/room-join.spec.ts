import { expect, test, type APIRequestContext, type Browser, type Page } from '@playwright/test'
import { registerUser, type TestUser } from './helpers'

const API = 'http://127.0.0.1:5174'

async function openTable(browser: Browser, user: TestUser, tableId: number): Promise<Page> {
  const context = await browser.newContext()
  const page = await context.newPage()
  await page.addInitScript(
    (values: [string, number, string]) => {
      localStorage.setItem('wz_token', values[0])
      localStorage.setItem('wz_uid', String(values[1]))
      localStorage.setItem('wz_nickname', values[2])
    },
    [user.token, user.userId, user.nickname] as [string, number, string]
  )
  await page.goto(`/?tableId=${tableId}`)
  await expect(page.locator('.code')).toHaveText(/\d{6}/, { timeout: 30_000 })
  return page
}

async function joinByCode(request: APIRequestContext, user: TestUser, roomCode: string): Promise<number> {
  const response = await request.post(`${API}/api/tables/join-by-code`, {
    headers: { Authorization: `Bearer ${user.token}` },
    data: { roomCode }
  })
  const payload = await response.json()
  expect(payload.code, payload.message).toBe(0)
  return payload.data.tableId
}

test('房号加入与刷新回桌', async ({ browser, request }) => {
  test.setTimeout(120_000)

  const first = await registerUser(request, 'RA')
  const second = await registerUser(request, 'RB')
  const third = await registerUser(request, 'RC')

  const createdResponse = await request.post(`${API}/api/tables`, {
    headers: { Authorization: `Bearer ${first.token}` }
  })
  const created = await createdResponse.json()
  expect(created.code, created.message).toBe(0)
  const tableId = created.data.tableId
  const roomCode = created.data.roomCode
  expect(roomCode).toMatch(/^\d{6}$/)

  for (const user of [first, second, third]) {
    expect(await joinByCode(request, user, roomCode)).toBe(tableId)
  }

  const page1 = await openTable(browser, first, tableId)
  const page2 = await openTable(browser, second, tableId)
  const page3 = await openTable(browser, third, tableId)

  for (const page of [page1, page2, page3]) {
    await page.getByRole('button', { name: '准备' }).click()
  }

  for (const page of [page1, page2, page3]) {
    await expect(page.locator('.hand .card')).toHaveCount(17, { timeout: 30_000 })
  }

  await page2.reload()
  await expect(page2.locator('.code')).toHaveText(roomCode, { timeout: 30_000 })
  await expect(page2.locator('.hand .card')).toHaveCount(17, { timeout: 30_000 })

  await page2.goto('/')
  await expect(page2.locator('.code')).toHaveText(roomCode, { timeout: 30_000 })

  await page1.context().close()
  await page2.context().close()
  await page3.context().close()
})
