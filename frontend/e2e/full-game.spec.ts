import { expect, test, type APIRequestContext, type Browser, type Page } from '@playwright/test'
import { registerUser, type TestUser } from './helpers'

const API = 'http://127.0.0.1:5174'

async function createUser(request: APIRequestContext, tag: string): Promise<TestUser> {
  return registerUser(request, tag)
}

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

async function playSmallest(page: Page) {
  await expect(page.getByRole('button', { name: '出牌' })).toBeVisible({ timeout: 30_000 })
  await page.locator('.hand .card').first().click({ force: true })
  await page.getByRole('button', { name: '出牌' }).click()
}

async function passTurn(page: Page) {
  await expect(page.getByRole('button', { name: '不要' })).toBeVisible({ timeout: 30_000 })
  await page.getByRole('button', { name: '不要' }).click()
}

test('打完整局到结算，并可连打第二局', async ({ browser, request }) => {
  test.setTimeout(180_000)

  const first = await createUser(request, 'A')
  const second = await createUser(request, 'B')
  const third = await createUser(request, 'C')

  const createResponse = await request.post(`${API}/api/tables`, {
    headers: { Authorization: `Bearer ${first.token}` }
  })
  const created = await createResponse.json()
  expect(created.code, created.message).toBe(0)
  const tableId = created.data.tableId
  const roomCode = created.data.roomCode
  expect(roomCode).toMatch(/^\d{6}$/)

  for (const user of [first, second, third]) {
    const joinedResponse = await request.post(`${API}/api/tables/join-by-code`, {
      headers: { Authorization: `Bearer ${user.token}` },
      data: { roomCode }
    })
    const joined = await joinedResponse.json()
    expect(joined.code, joined.message).toBe(0)
    expect(joined.data.tableId).toBe(tableId)
  }

  const page1 = await openTable(browser, first, tableId)
  const page2 = await openTable(browser, second, tableId)
  const page3 = await openTable(browser, third, tableId)

  for (const page of [page1, page2, page3]) {
    await page.getByRole('button', { name: '准备' }).click()
  }

  // 座位 0 当地主，拿 20 张牌
  await expect(page1.getByRole('button', { name: '3 分' })).toBeVisible({ timeout: 30_000 })
  await page1.getByRole('button', { name: '3 分' }).click()
  await expect(page1.locator('.hand .card')).toHaveCount(20, { timeout: 20_000 })

  // 地主一张张出，另外两家一律不要；20 手后地主走完
  for (let round = 0; round < 19; round++) {
    await playSmallest(page1)
    await passTurn(page2)
    await passTurn(page3)
  }
  await playSmallest(page1)

  await expect(page1.getByText('你赢了')).toBeVisible({ timeout: 30_000 })
  await expect(page2.getByText('你输了')).toBeVisible({ timeout: 30_000 })
  await expect(page3.getByText('你输了')).toBeVisible({ timeout: 30_000 })
  // 3 分叫地主提供 3 倍系数，农民一手未出触发春天再翻倍
  await expect(page1.locator('.multiplier')).toContainText('×6')
  await expect(page1.locator('.multiplier')).toContainText('春天')

  // 三家点再来一局，进入第二局
  await page1.getByRole('button', { name: '再来一局' }).click()
  await page2.getByRole('button', { name: '再来一局' }).click()
  await page3.getByRole('button', { name: '再来一局' }).click()

  await expect(page2.locator('.hand .card')).toHaveCount(17, { timeout: 25_000 })
  await expect(page1.getByRole('button', { name: '3 分' })).toBeVisible({ timeout: 25_000 })

  await page1.context().close()
  await page2.context().close()
  await page3.context().close()
})
