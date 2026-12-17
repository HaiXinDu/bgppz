import { expect, test, type Page } from '@playwright/test'

const portal = process.env.PORTAL_E2E ?? 'http://127.0.0.1:5173'
const admin = process.env.ADMIN_E2E ?? 'http://127.0.0.1:5175'

async function showLobby(page: Page, language = 'zh-CN') {
  await page.emulateMedia({ reducedMotion: 'reduce' })
  await page.addInitScript(lang => {
    localStorage.setItem('wz_locale', lang)
    localStorage.setItem('wz_token', 'test.' + btoa(JSON.stringify({ exp: Date.now() / 1000 + 3600 })) + '.test')
    localStorage.setItem('wz_uid', '1008')
    localStorage.setItem('wz_nickname', '练习玩家')
  }, language)
  await page.route('**/api/**', route => {
    const path = new URL(route.request().url()).pathname
    const responses: Record<string, unknown> = {
      '/api/games': [{ gameCode: 'ddzz', name: '经典斗地主', category: 'CARD', routePath: '/games/ddzz',
        enabled: true, comingSoon: false, minBet: 5, maxBet: 100, maxPayout: 3000, sortNo: 1 }],
      '/api/auth/me': { userId: 1008, nickname: '练习玩家', coin: 100, role: 'PLAYER', admin: false },
      '/api/lobby/online': { ddzz: 12 },
      '/api/health': { status: 'UP' }
    }
    // 只记录创建练习桌的请求，不跳转到需要后端连接的实际房间。
    return route.fulfill({ json: responses[path] ? { code: 0, data: responses[path] } : { code: 50000, message: 'test' } })
  })
  await page.goto(portal + '/portal/#/')
  await expect(page.locator('.practice-level select')).toBeEnabled()
}

test('大厅默认普通，人机难度与玩法独立提交，刷新后保留选择', async ({ page }) => {
  const errors: string[] = []
  page.on('pageerror', e => errors.push(e.message))
  await showLobby(page)
  const selector = page.getByRole('combobox', { name: '练习难度' })
  await expect(selector).toHaveValue('NORMAL')
  const join = page.getByRole('button', { name: '人机练习' })
  for (const level of ['NORMAL', 'EASY', 'HARD']) {
    if (level === 'HARD') await page.locator('.hero-mode').getByText('不洗牌模式').click()
    await selector.selectOption(level)
    const request = page.waitForRequest('**/api/tables/practice')
    await join.click()
    expect((await request).postDataJSON()).toEqual({
      baseScore: 5, level, gameMode: level === 'HARD' ? 'NO_SHUFFLE' : 'CLASSIC'
    })
    await expect(join).toBeEnabled()
  }
  await page.reload()
  await expect(selector).toHaveValue('HARD')
  await page.evaluate(() => localStorage.setItem('wz_ddzz_practice_level', 'INVALID'))
  await page.reload()
  await expect(selector).toHaveValue('NORMAL')
  expect(errors).toEqual([])
})

for (const [language, label] of [['zh-CN', '练习难度'], ['zh-TW', '練習難度'], ['en', 'Practice difficulty']]) {
  test(`人机入口在桌面和窄屏可操作 · ${language}`, async ({ page }) => {
    await showLobby(page, language)
    const selector = page.getByRole('combobox', { name: label })
    await expect(selector).toBeVisible()
    for (const width of [1440, 1024, 390, 360, 320]) {
      await page.setViewportSize({ width, height: 820 })
      await expect.poll(() => page.locator('.slide--ddzz .slide__cta').evaluate(cta => {
        const bounds = cta.closest('.hero')!.getBoundingClientRect()
        return [...cta.querySelectorAll('button,select')].every(control => {
          const r = control.getBoundingClientRect()
          return r.right <= bounds.right && r.left >= bounds.left && r.height >= 34
            && control.contains(document.elementFromPoint(r.left + r.width / 2, r.top + r.height / 2))
        })
      })).toBe(true)
      if (process.env.AI_SHOTS && [1440, 390, 320].includes(width)) {
        await page.locator('.hero').screenshot({ path: process.env.AI_SHOTS + '/lobby-' + language + '-' + width + '.png' })
      }
    }
    await selector.selectOption('HARD')
    await expect(selector).toHaveValue('HARD')
  })
}

test('后台显示待续局、模拟结果和跳过原因，刷新不覆盖未保存配置', async ({ page }) => {
  const errors: string[] = []
  page.on('pageerror', e => errors.push(e.message))
  await page.addInitScript(() => localStorage.setItem('wz_admin_token', 'test'))
  const data = {
    config: { enabled: true, disguiseTables: false, targetOnline: 12, activityLevel: 'NORMAL',
      enabledGames: ['ddzz', 'blackjack', 'roulette', 'slot'], updatedBy: '测试' },
    totalBots: 32, activeBots: 30, onlineBots: 12, totalSimulatedRounds: 180, pendingHands: 1,
    onlineByGame: { ddzz: 3, blackjack: 3, roulette: 3, slot: 3 }, roundsByGame: { blackjack: 50, slot: 130 },
    bots: [{ userId: '1800', nickname: '青禾', username: 'bot_1', active: true, online: true, currentGame: 'blackjack',
      style: 'NORMAL', pendingGame: 'blackjack', coin: 1000, roundsPlayed: 10, preferredGames: ['blackjack'],
      lastGame: 'slot', lastActionAt: '2026-12-16T13:33:00' }]
  }
  let bursts = 0
  await page.route('**/api/**', route => {
    const path = new URL(route.request().url()).pathname
    const response: Record<string, unknown> = {
      '/api/auth/me': { userId: 1, nickname: '测试', role: 'SUPER_ADMIN', roles: ['SUPER_ADMIN'],
        permissions: ['system:info', 'system:config'], admin: true },
      '/api/admin/bots/status': data,
      '/api/admin/bots/burst': bursts ? { status: 'BUSY', executedActions: 0, byGame: {} }
        : { status: 'DONE', executedActions: 2, byGame: { blackjack: 1, slot: 1 }, skippedByGame: { roulette: 'NOT_READY' } },
      '/api/sys/roles': []
    }
    if (path === '/api/admin/bots/burst') bursts++
    return route.fulfill({ json: { code: 0, data: response[path] ?? {} } })
  })
  await page.goto(admin + '/admin/#bots')
  await expect(page.locator('tbody')).toContainText('21 点 · 待续局')
  await expect(page.locator('tbody')).toContainText('12-16 13:33')
  const activity = page.getByRole('combobox', { name: '模拟活跃度' })
  await activity.selectOption('LOW')
  const burst = page.getByRole('button', { name: '立即模拟一轮' })
  await burst.click()
  const result = page.locator('.burst-result')
  await expect(result).toContainText('本轮已执行 2 次')
  await expect(result).toContainText('幸运轮盘 · 当前未开放下注')
  await expect(activity).toHaveValue('LOW')
  await expect(page.locator('.save-bar')).toContainText('未保存')
  if (process.env.AI_SHOTS) await page.screenshot({ path: process.env.AI_SHOTS + '/admin.png', fullPage: true })
  await burst.click()
  await expect(result).toContainText('已有模拟任务在运行')
  expect(errors).toEqual([])
})
