import { expect, test } from '@playwright/test'

test('大厅在不同屏宽下展示八种封面，轮播和账号页可切换', async ({ page }) => {
  const games = ['ddzz', 'mahjong', 'holdem', 'baccarat', 'blackjack', 'roulette', 'slot', 'lottery']
    .map((gameCode, sortNo) => ({
      gameCode, sortNo, routePath: '/games/' + gameCode,
      name: ['经典斗地主', '欢乐麻将', '德州扑克', '百家乐', '经典 21 点', '幸运轮盘', '幸运老虎机', '幸运双色球'][sortNo],
      category: gameCode === 'ddzz' ? 'CARD' : gameCode.toUpperCase(),
      minBet: 10, maxBet: 500, maxPayout: 5000, enabled: true, comingSoon: false, description: ''
    }))
  const responses: Record<string, unknown> = {
    '/api/games': games,
    '/api/health': { status: 'UP' },
    '/api/auth/captcha': { question: '3 + 5', captchaId: 'preview', expiresIn: 60 }
  }
  await page.route('**/api/**', route => {
    const data = responses[new URL(route.request().url()).pathname]
    return route.fulfill({ json: data ? { code: 0, data } : { code: 50000 } })
  })
  await page.emulateMedia({ reducedMotion: 'reduce' })
  const portal = (process.env.PORTAL_E2E ?? 'http://127.0.0.1:5173') + '/portal/#/'
  await page.goto(portal)
  const covers = page.locator('.game__img')
  await expect(covers).toHaveCount(8)
  await expect(page.locator('.game__online')).toHaveCount(0)
  await expect(page.locator('.slide--ddzz img')).toHaveJSProperty('complete', true)
  expect(await page.locator('.slide--ddzz img').evaluate(img => (img as HTMLImageElement).naturalWidth)).toBeGreaterThan(0)
  const positions = await covers.evaluateAll(items => items.map(item => getComputedStyle(item).backgroundPosition))
  expect(new Set(positions).size).toBe(8)
  await expect(covers.first()).toHaveCSS('background-image', /url\(/)

  for (const width of [1440, 1081, 1024, 720, 390, 320]) {
    await page.setViewportSize({ width, height: 844 })
    expect(await page.evaluate(() => document.documentElement.scrollWidth)).toBe(width)
    await expect(page.getByRole('button', { name: '人机练习' })).toBeInViewport()
  }
  for (const name of ['德州扑克', '幸运轮盘', '幸运双色球', '经典斗地主']) {
    await page.getByRole('tab', { name }).click()
    await expect(page.locator('.slide.is-active h1')).toContainText(name)
  }
  for (const route of ['login', 'register', 'forgot']) {
    await page.goto(portal + route)
    await expect(page.locator('.auth-card')).toBeVisible()
    expect(await page.evaluate(() => document.documentElement.scrollWidth)).toBe(320)
  }
})

test('英文窄屏轮播标签不重叠，选中标签滚入可视区域', async ({ page }) => {
  await page.addInitScript(() => localStorage.setItem('wz_locale', 'en'))
  await page.emulateMedia({ reducedMotion: 'reduce' })
  await page.route('**/api/**', route => route.fulfill({ json: { code: 50000 } }))
  await page.goto((process.env.PORTAL_E2E ?? 'http://127.0.0.1:5173') + '/portal/#/')
  const tabs = page.locator('.hero__tabs .htab')
  await expect(tabs.first()).toContainText('Classic Dou Dizhu')
  for (const width of [375, 320]) {
    await page.setViewportSize({ width, height: 812 })
    expect(await page.evaluate(() => document.documentElement.scrollWidth)).toBe(width)
    await expect(tabs).toHaveCount(4)
    expect(await tabs.evaluateAll(items => items.every(tab => {
      const label = tab.querySelector('strong')!.getBoundingClientRect()
      const rect = tab.getBoundingClientRect()
      return label.left >= rect.left && label.right <= rect.right
    }))).toBe(true)
    await page.locator('.hero').press('ArrowLeft')
    await expect(page.locator('.htab.is-active')).toBeInViewport({ ratio: 0.99 })
  }
})
