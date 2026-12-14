import { expect, test } from '@playwright/test'

test('大厅只展示接口数据，按目录路径进入游戏，服务异常时不伪造榜单或开奖', async ({ page }) => {
  const errors: string[] = []
  page.on('pageerror', error => errors.push(error.message))
  const responses: Record<string, unknown> = {
    '/api/health': { status: 'UP' },
    '/api/games': [{
      gameCode: 'slot', name: '测试目录条目', routePath: '/games/reels', category: 'SLOT',
      enabled: true, comingSoon: false, minBet: 25, maxBet: 100, maxPayout: 3000, sortNo: 1
    }],
    '/api/lobby/online': { slot: 7 },
    '/api/lobby/payouts': [{ gameCode: 'slot', amount: 321 }],
    '/api/slot/config': { enabled: true, minBet: 25, maxBet: 100, betPresets: [25], paylines: [], paytable: [] }
  }
  await page.route('**/api/**', route => {
    const data = responses[new URL(route.request().url()).pathname]
    return route.fulfill({ json: data ? { code: 0, data } : { code: 50000, message: 'unavailable' } })
  })
  await page.goto((process.env.PORTAL_E2E ?? 'http://127.0.0.1:5173') + '/portal/#/')
  await expect(page.locator('.games .game')).toHaveCount(1)
  await expect(page.locator('.game__title')).toContainText('测试目录条目')
  await expect(page.locator('.game__online b')).toHaveText('7')
  await expect(page.locator('.ticker')).toContainText('321')
  await expect(page.locator('#rank')).toContainText('榜单暂时不可用')
  await expect(page.locator('#live .ball')).toHaveCount(0)
  await expect(page.locator('.bead i')).toHaveCount(0)
  await page.locator('.game__foot button').click()
  await expect(page).toHaveURL(/#\/games\/reels$/)
  await expect(page.locator('.cb-title h1')).toContainText('幸运老虎机')
  expect(errors).toEqual([])
})
