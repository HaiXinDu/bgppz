import { expect, test, type Page } from '@playwright/test'

const PORTAL = process.env.PORTAL_E2E ?? 'http://127.0.0.1:5173'

const CATALOG = [
  {
    gameCode: 'slot',
    name: '幸运老虎机',
    category: 'SLOT',
    routePath: '/games/slot',
    description: '五线三轴经典转盘',
    enabled: true,
    comingSoon: false,
    minBet: 5,
    maxBet: 1000,
    maxPayout: 50000,
    sortNo: 1
  },
  {
    gameCode: 'blackjack',
    name: '经典 21 点',
    category: 'CARD',
    routePath: '/games/blackjack',
    description: '单副牌要牌停牌双倍',
    enabled: true,
    comingSoon: false,
    minBet: 10,
    maxBet: 1000,
    maxPayout: 50000,
    sortNo: 2
  },
  {
    gameCode: 'baccarat',
    name: '经典百家乐',
    category: 'CARD',
    routePath: '/games/baccarat',
    description: '八副牌庄闲和路单',
    enabled: true,
    comingSoon: false,
    minBet: 10,
    maxBet: 2000,
    maxPayout: 100000,
    sortNo: 3
  },
  {
    gameCode: 'roulette',
    name: '幸运轮盘',
    category: 'TABLE',
    routePath: '/games/roulette',
    description: '欧式单零 37 格轮盘',
    enabled: true,
    comingSoon: false,
    minBet: 10,
    maxBet: 2000,
    maxPayout: 100000,
    sortNo: 4
  },
  {
    gameCode: 'holdem',
    name: '德州扑克',
    category: 'CARD',
    routePath: '/games/holdem',
    description: '单挑德州四街决策',
    enabled: true,
    comingSoon: false,
    minBet: 10,
    maxBet: 1000,
    maxPayout: 100000,
    sortNo: 5
  },
  {
    gameCode: 'lottery',
    name: '幸运双色球',
    category: 'LOTTERY',
    routePath: '/games/lottery',
    description: '红球 6/33 蓝球 1/16',
    enabled: true,
    comingSoon: false,
    minBet: 10,
    maxBet: 500,
    maxPayout: 500000,
    sortNo: 6
  },
  {
    gameCode: 'mahjong',
    name: '推倒胡麻将',
    category: 'MAHJONG',
    routePath: '/games/mahjong',
    description: '四人推倒胡实时麻将',
    enabled: true,
    comingSoon: false,
    minBet: 5,
    maxBet: 500,
    maxPayout: 50000,
    sortNo: 7
  }
]

function buildMockResponses(): Record<string, unknown> {
  const now = Date.now()
  return {
    '/api/health': { status: 'UP' },
    '/api/games': CATALOG,
    '/api/lobby/online': { slot: 5, blackjack: 3, baccarat: 4, roulette: 6, holdem: 2, lottery: 9, mahjong: 8 },
    '/api/lobby/payouts': [{ gameCode: 'slot', amount: 880 }],
    '/api/lobby/presence': { ok: true },
    '/api/slot/config': {
      enabled: true,
      minBet: 5,
      maxBet: 1000,
      maxPayout: 50000,
      theoreticalRtp: 96.2,
      betPresets: [5, 10, 50, 100],
      paylines: [],
      paytable: []
    },
    '/api/slot/history': [],
    '/api/blackjack/config': {
      enabled: true,
      comingSoon: false,
      minBet: 10,
      maxBet: 1000,
      maxPayout: 50000,
      chipOptions: [10, 20, 50, 100],
      ruleSummary: '单副 52 张牌 · 支持要牌 / 停牌 / 双倍'
    },
    '/api/blackjack/active': null,
    '/api/blackjack/history': [],
    '/api/baccarat/config': {
      enabled: true,
      comingSoon: false,
      minBet: 10,
      maxBet: 2000,
      maxPayout: 100000,
      chipOptions: [10, 20, 50, 100],
      ruleSummary: '八副牌免佣百家乐',
      rules: {
        playerReturn: 2,
        bankerReturn: 1.95,
        bankerSixReturn: 1.5,
        tieReturn: 9,
        pairReturn: 12,
        pushOnTie: true
      }
    },
    '/api/baccarat/history': [],
    '/api/roulette/state': {
      returnMultipliers: { STRAIGHT: 36, RED: 2, BLACK: 2 },
      gameCode: 'roulette',
      name: '幸运轮盘',
      enabled: true,
      minBet: 10,
      maxBet: 2000,
      maxPayout: 100000,
      chipPresets: [10, 50, 100, 500],
      wheelOrder: [0, 32, 15, 19, 4, 21, 2, 25, 17, 34, 6, 27, 13, 36, 11, 30, 8, 23, 10, 5, 24, 16, 33, 1, 20, 14, 31, 9, 22, 18, 29, 7, 28, 12, 35, 3, 26],
      serverTimeMs: now,
      round: {
        roundId: 'r-1001',
        roundNo: 'R-20261216-01',
        status: 'BETTING',
        betOpenAtMs: now - 5000,
        betCloseAtMs: now + 30000,
        settleAtMs: now + 38000,
        nextRoundAtMs: now + 46000,
        settledAtMs: null,
        settledAt: null,
        seedCommit: 'e3b0c44298fc1c149afbf4c8996fb924',
        serverSeed: null,
        winningNumber: null,
        winningColor: null,
        betCount: 0,
        totalBet: 0,
        totalPayout: 0,
        winnerCount: 0
      },
      areaTotals: {},
      recentHistory: []
    },
    '/api/roulette/bets': [],
    '/api/holdem/config': {
      enabled: true,
      comingSoon: false,
      minBet: 10,
      maxBet: 1000,
      maxPayout: 100000,
      anteOptions: [10, 20, 50, 100],
      ruleSummary: '经典单挑德州扑克 · 四街决策'
    },
    '/api/holdem/active': null,
    '/api/holdem/history': [],
    '/api/lottery/config': {
      gameCode: 'lottery',
      name: '幸运双色球',
      enabled: true,
      unitPrice: 10,
      minBet: 10,
      maxBet: 500,
      maxPayout: 500000,
      issueSeconds: 300,
      closeBeforeSeconds: 15,
      serverTimeMs: now,
      prizeTiers: [{ level: 1, label: '一等奖', rule: '6 红 + 1 蓝', multiplier: 5000 }],
      currentIssue: {
        issueId: 'iss-1',
        issueNo: '20261216001',
        status: 'OPEN',
        openAtMs: now - 10000,
        closeAtMs: now + 200000,
        drawAtMs: now + 215000,
        settledAtMs: null,
        openAt: null,
        closeAt: null,
        drawAt: null,
        settledAt: null,
        seedCommit: '9f86d081884c7d659a2feaa0c55ad015',
        serverSeed: null,
        redBalls: [],
        blueBall: null,
        ticketCount: 0,
        totalBet: 0,
        totalPayout: 0,
        winnerCount: 0
      }
    },
    '/api/lottery/issues': [],
    '/api/lottery/tickets': [],
    '/api/mahjong/config': {
      gameCode: 'mahjong',
      name: '推倒胡麻将',
      enabled: true,
      minBet: 5,
      maxBet: 500,
      maxPayout: 50000,
      basePresets: [5, 10, 20, 50],
      fanGuide: [{ name: '平胡', fan: '1 番', rule: '四组面子 + 一对将' }]
    },
    '/api/mahjong/tables': [],
    '/api/mahjong/tables/active': null
  }
}

async function mountMocks(page: Page, overrides: Record<string, { code: number; data?: unknown; message?: string }> = {}) {
  const defaults = buildMockResponses()
  await page.route('**/ws/**', (route) => route.abort())
  await page.route('**/api/**', (route) => {
    const pathname = new URL(route.request().url()).pathname
    if (pathname in overrides) {
      return route.fulfill({ json: overrides[pathname] })
    }
    if (pathname in defaults) {
      return route.fulfill({ json: { code: 0, message: 'ok', data: defaults[pathname] } })
    }
    return route.fulfill({ json: { code: 50000, message: 'mock unavailable' } })
  })
}

const GAME_ASSERTIONS: Array<{ code: string; routePath: string; heading: string }> = [
  { code: 'slot', routePath: '/games/slot', heading: '幸运老虎机' },
  { code: 'blackjack', routePath: '/games/blackjack', heading: '经典 21 点' },
  { code: 'baccarat', routePath: '/games/baccarat', heading: '经典百家乐' },
  { code: 'roulette', routePath: '/games/roulette', heading: '幸运轮盘' },
  { code: 'holdem', routePath: '/games/holdem', heading: '德州扑克' },
  { code: 'lottery', routePath: '/games/lottery', heading: '幸运双色球' },
  { code: 'mahjong', routePath: '/games/mahjong', heading: '四人推倒胡选房' }
]

test('大厅可依次进入并正常渲染全部 7 款非斗地主游戏页面', async ({ page }) => {
  test.setTimeout(90_000)
  const errors: string[] = []
  page.on('pageerror', (err) => errors.push(err.message))
  await mountMocks(page)

  await page.goto(`${PORTAL}/portal/#/`)
  await expect(page.locator('.games .game')).toHaveCount(CATALOG.length)

  for (const item of GAME_ASSERTIONS) {
    const card = page.locator('.games .game').filter({ hasText: CATALOG.find((c) => c.gameCode === item.code)!.name }).first()
    await expect(card).toBeVisible()
    await card.locator('.game__foot button').click()
    await expect(page).toHaveURL(new RegExp(`#${item.routePath}$`))
    await expect(page.locator('body')).toContainText(item.heading)
    await page.evaluate(() => {
      window.location.hash = '#/'
    })
    await expect(page.locator('.games .game')).toHaveCount(CATALOG.length)
  }

  expect(errors).toEqual([])
})

test('非斗地主游戏接口异常时安全降级，不产生未捕获异常', async ({ page }) => {
  const errors: string[] = []
  page.on('pageerror', (err) => errors.push(err.message))
  await mountMocks(page, {
    '/api/slot/config': { code: 50000, message: '老虎机维护中' },
    '/api/roulette/state': { code: 50000, message: '轮盘服务暂不可用' }
  })

  await page.goto(`${PORTAL}/portal/#/games/slot`)
  await expect(page.locator('.cb-title h1')).toContainText('幸运老虎机')
  await expect(page.locator('body')).toContainText('老虎机维护中')

  await page.goto(`${PORTAL}/portal/#/games/roulette`)
  await expect(page.locator('.cb-title h1')).toContainText('幸运轮盘')
  await expect(page.locator('body')).toContainText('轮盘服务暂不可用')

  expect(errors).toEqual([])
})

test('多游戏页面支持 简体中文 / English / 繁體中文 实时语言切换', async ({ page }) => {
  const errors: string[] = []
  page.on('pageerror', (err) => errors.push(err.message))
  await mountMocks(page)

  await page.goto(`${PORTAL}/portal/#/games/blackjack`)
  await expect(page.locator('.cb-title h1')).toContainText('经典 21 点')

  // Switch to English
  await page.locator('.wz-lang-btn').first().click()
  await page.getByRole('option', { name: 'English' }).click()
  await expect(page.locator('html')).toHaveAttribute('lang', 'en')
  await expect(page.locator('.cb-title h1')).not.toContainText('经典 21 点')

  // Switch to Traditional Chinese
  await page.locator('.wz-lang-btn').first().click()
  await page.getByRole('option', { name: '繁體中文' }).click()
  await expect(page.locator('html')).toHaveAttribute('lang', 'zh-TW')
  await expect(page.locator('.cb-title h1')).toContainText('經典 21 點')

  // Switch back to Simplified Chinese
  await page.locator('.wz-lang-btn').first().click()
  await page.getByRole('option', { name: '简体中文' }).click()
  await expect(page.locator('html')).toHaveAttribute('lang', 'zh-CN')
  await expect(page.locator('.cb-title h1')).toContainText('经典 21 点')

  expect(errors).toEqual([])
})
