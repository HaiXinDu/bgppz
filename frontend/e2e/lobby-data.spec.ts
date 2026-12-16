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

test('手机大厅可搜索、清除筛选、切换好友房玩法并粘贴房号', async ({ page }) => {
  await page.setViewportSize({ width: 390, height: 844 })
  await page.emulateMedia({ reducedMotion: 'reduce' })
  const games = [
    { gameCode: 'ddzz', name: '经典斗地主', category: 'CARD' },
    { gameCode: 'mahjong', name: '欢乐麻将', category: 'MAHJONG' }
  ].map(game => ({ ...game, routePath: '/games/' + game.gameCode, enabled: true, minBet: 1, maxBet: 100 }))
  await page.route('**/api/**', route => {
    const path = new URL(route.request().url()).pathname
    const data = path === '/api/games' ? games : path === '/api/lobby/online' ? { ddzz: 0 } : null
    return route.fulfill({ json: data ? { code: 0, data } : { code: 50000 } })
  })
  await page.goto((process.env.PORTAL_E2E ?? 'http://127.0.0.1:5173') + '/portal/#/')
  const cards = page.locator('.games .game')
  await expect(cards).toHaveCount(2)
  await expect(page.locator('.game__online')).toHaveCount(0)
  await page.locator('.hero-mode').getByText('不洗牌模式').click()
  await expect(page.locator('.quick__create')).toContainText('不洗牌模式')

  const search = page.getByRole('searchbox', { name: '搜索游戏 / 编码' })
  await search.fill('MAHJONG')
  await expect(cards).toHaveCount(1)
  await expect(cards).toContainText('欢乐麻将')
  await search.fill('无匹配')
  await page.getByRole('button', { name: '清除筛选' }).click()
  await expect(search).toHaveValue('')
  await expect(cards).toHaveCount(2)

  const firstDigit = page.getByLabel('房号第 1 位')
  await firstDigit.fill('0')
  await page.getByRole('button', { name: '进房' }).click()
  await expect(page.getByLabel('房号第 2 位')).toBeFocused()
  await firstDigit.evaluate(input => {
    const clipboardData = new DataTransfer()
    clipboardData.setData('text/plain', '012 345')
    input.dispatchEvent(new ClipboardEvent('paste', { clipboardData, bubbles: true }))
  })
  await expect(page.getByLabel('房号第 6 位')).toHaveValue('5')
  await page.getByRole('button', { name: '进房' }).click()
  await expect(page).toHaveURL(/#\/login\?redirect=/)
})
