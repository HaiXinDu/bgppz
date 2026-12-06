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

test('三人共桌：准备、叫地主、出牌一轮跨端同步', async ({ browser, request }) => {
  const first = await createUser(request, 'A')
  const second = await createUser(request, 'B')
  const third = await createUser(request, 'C')

  const createResponse = await request.post(`${API}/api/tables`, {
    headers: { Authorization: `Bearer ${first.token}` }
  })
  const tableId = (await createResponse.json()).data.tableId

  // 顺序入座，保证第一个页面是座位 0（叫地主由座位 0 开始）
  const page1 = await openTable(browser, first, tableId)
  const page2 = await openTable(browser, second, tableId)
  const page3 = await openTable(browser, third, tableId)

  for (const page of [page1, page2, page3]) {
    await page.getByRole('button', { name: '准备' }).click()
  }

  // 三家都能看到自己的 17 张手牌
  for (const page of [page2, page3]) {
    await expect(page.locator('.hand .card')).toHaveCount(17, { timeout: 20_000 })
  }

  // 座位 0 叫 3 分成为地主，手牌变成 20 张
  await expect(page1.getByRole('button', { name: '3 分' })).toBeVisible({ timeout: 20_000 })
  await page1.getByRole('button', { name: '3 分' }).click()
  await expect(page1.locator('.hand .card')).toHaveCount(20, { timeout: 20_000 })

  // 地主出一张单牌
  await page1.locator('.hand .card').first().click({ force: true })
  await page1.getByRole('button', { name: '出牌' }).click()

  // 另外两家看到这张牌，且轮到下家行动
  await expect(page2.locator('.last-play .card')).toHaveCount(1, { timeout: 20_000 })
  await expect(page3.locator('.last-play .card')).toHaveCount(1, { timeout: 20_000 })
  await expect(page2.locator('.hand .card')).toHaveCount(17)
  await expect(page1.locator('.hand .card')).toHaveCount(19, { timeout: 20_000 })

  await page1.context().close()
  await page2.context().close()
  await page3.context().close()
})
