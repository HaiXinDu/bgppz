import { expect, test } from '@playwright/test'

const PORTAL = process.env.PORTAL_E2E ?? 'http://127.0.0.1:5173'
const ADMIN = process.env.ADMIN_E2E ?? 'http://127.0.0.1:5175'

/** Create an unsigned JWT payload with far-future exp so portal isLoggedIn() accepts it in mocked tests. */
function makeMockJwt(userId = 1008): string {
  const encode = (obj: unknown) =>
    Buffer.from(JSON.stringify(obj)).toString('base64').replace(/=/g, '').replace(/\+/g, '-').replace(/\//g, '_')
  const exp = Math.floor(Date.now() / 1000) + 3600
  return `${encode({ alg: 'HS256', typ: 'JWT' })}.${encode({ sub: String(userId), exp })}.mock-sig`
}

test('站内手工充值提交表单校验、协议必选拦截与申请提交流程', async ({ page }) => {
  const errors: string[] = []
  page.on('pageerror', (err) => errors.push(err.message))

  const submittedApps: Array<Record<string, unknown>> = []
  const token = makeMockJwt(1008)

  await page.addInitScript((tk) => {
    localStorage.setItem('wz_token', tk)
    localStorage.setItem('wz_uid', '1008')
    localStorage.setItem('wz_nickname', '测试玩家')
    localStorage.setItem('wz_coin', '1200')
  }, token)

  await page.route('**/api/**', async (route) => {
    const req = route.request()
    const pathname = new URL(req.url()).pathname

    if (pathname === '/api/auth/me') {
      return route.fulfill({
        json: { code: 0, data: { userId: 1008, nickname: '测试玩家', coin: 1200, role: 'PLAYER', admin: false } }
      })
    }
    if (pathname === '/api/recharge/manual/config') {
      return route.fulfill({
        json: {
          code: 0,
          data: {
            enabled: true,
            agreementVersion: 'v2.0',
            agreementTitle: '蛙币充值协议',
            agreementText: '1. 蛙币仅用于站内娱乐。\n2. 提交申请后由管理员人工核对发放。',
            customEnabled: true,
            customMinFen: 1000,
            customMaxFen: 100000,
            packages: [
              { code: 'wz_30', name: '标准档', priceFen: 3000, coin: 3000, bonusCoin: 0, totalCoin: 3000 },
              { code: 'wz_98', name: '尊享档', priceFen: 9800, coin: 9800, bonusCoin: 1100, totalCoin: 10900 }
            ]
          }
        }
      })
    }
    if (pathname === '/api/recharge/applications' && req.method() === 'GET') {
      return route.fulfill({ json: { code: 0, data: submittedApps } })
    }
    if (pathname === '/api/recharge/applications' && req.method() === 'POST') {
      const body = req.postDataJSON() as { customAmountFen?: number; packageCode?: string; remark?: string; agreed?: boolean }
      expect(body.agreed).toBe(true)
      const created = {
        applyNo: 'RC20261216001',
        packageCode: body.packageCode ?? 'custom',
        packageName: body.customAmountFen ? '自定义充值' : '尊享档',
        amountFen: body.customAmountFen ?? 9800,
        coin: body.customAmountFen ?? 10900,
        status: 'PENDING',
        remark: body.remark ?? null,
        reviewRemark: null,
        reviewer: null,
        reviewedAt: null,
        createdAt: '2026-12-16T00:15:00'
      }
      submittedApps.unshift(created)
      return route.fulfill({ json: { code: 0, data: created } })
    }
    return route.fulfill({ json: { code: 0, data: {} } })
  })

  await page.goto(`${PORTAL}/portal/#/recharge`)
  await expect(page.locator('h1')).toContainText('蛙币充值')
  await expect(page.locator('.package-card')).toHaveCount(2)

  // 1. Validate custom amount boundary checks (min 10 yuan, max 1000 yuan, integer only)
  const customInput = page.locator('.custom-input input')
  const customSubmit = page.locator('.custom-card button', { hasText: '申请充值' })

  await customInput.fill('5')
  await expect(customSubmit).toBeDisabled()

  await customInput.fill('1500')
  await expect(customSubmit).toBeDisabled()

  await customInput.fill('12.5')
  await expect(customSubmit).toBeDisabled()

  await customInput.fill('200')
  await expect(customSubmit).toBeEnabled()
  await expect(page.locator('.custom-coin')).toContainText('20000')

  // 2. Open modal, verify agreement checkbox guards submission
  await customSubmit.click()
  const modal = page.locator('.wz-modal')
  await expect(modal).toBeVisible()
  const confirmBtn = modal.getByRole('button', { name: '提交申请' })
  await expect(confirmBtn).toBeDisabled()

  // 3. Agree, fill remark, and submit
  await modal.locator('.agreement-check input[type="checkbox"]').check()
  await expect(confirmBtn).toBeEnabled()
  await modal.locator('.apply-remark input').fill('微信尾号 8842')
  await confirmBtn.click()

  await expect(modal).toHaveCount(0)
  await expect(page.locator('.form-ok')).toContainText('RC20261216001')
  await expect(page.locator('.order-list')).toContainText('RC20261216001')
  await expect(page.locator('.order-list')).toContainText('待审核')
  expect(errors).toEqual([])
})

test('重构后后台：超管与只读运营在机器人规则、策略配置与充值审单的渲染及权限隔离', async ({ browser }) => {
  const mockAdminApi = async (page: Awaited<ReturnType<typeof browser.newPage>>, permissions: string[], roles: string[]) => {
    await page.addInitScript(() => {
      localStorage.setItem('wz_admin_token', 'mock-admin-token')
    })
    await page.route('**/api/**', (route) => {
      const p = new URL(route.request().url()).pathname
      const map: Record<string, unknown> = {
        '/api/auth/me': { userId: 1, nickname: '运营测试', role: roles[0], roles, permissions, admin: true },
        '/api/admin/stats': { hands: 520, sessions: 1560, syntheticSessions: 180, plays: 9800, activePolicies: 1, killSwitchEnabled: true },
        '/api/admin/kill-switch': { killSwitchEnabled: true },
        '/api/admin/trend': [{ date: '2026-12-15', hands: 120, sessions: 360, synthetic: 40, plays: 2100 }],
        '/api/admin/hands': { total: 0, items: [] },
        '/api/admin/audits': { total: 0, actions: [], items: [] },
        '/api/admin/alerts': [],
        '/api/sys/tables': [],
        '/api/sys/roles': [{ code: 'SUPER_ADMIN', name: '超级管理员', builtIn: true }],
        '/api/admin/mahjong/tables': [],
        '/api/admin/games': [
          {
            gameCode: 'mahjong',
            name: '推倒胡麻将',
            category: 'MAHJONG',
            routePath: '/games/mahjong',
            description: '',
            enabled: true,
            comingSoon: false,
            minBet: 5,
            maxBet: 500,
            maxPayout: 50000,
            sortNo: 1,
            rounds: 400,
            uniquePlayers: 95,
            totalBet: 42000,
            totalPayout: 39600,
            houseNet: 2400,
            actualRtp: 94.3
          }
        ],
        '/api/admin/games/mahjong/rules': {
          gameCode: 'mahjong',
          runtimeIntegrated: true,
          draft: { revision: 1, rules: { botDifficulty: 'CURRENT', allowDealPolicy: false } },
          activeRevision: 1,
          active: {
            id: 'v1',
            version: 1,
            rules: { botDifficulty: 'CURRENT', allowDealPolicy: false },
            rulesHash: 'abc123def456',
            createdBy: 'admin#1',
            createdAt: '2026-12-15T10:00:00',
            reason: '默认机器人难度'
          },
          defaults: { botDifficulty: 'CURRENT', allowDealPolicy: false }
        },
        '/api/admin/games/mahjong/rules/versions': [
          {
            id: 'v1',
            version: 1,
            rules: { botDifficulty: 'CURRENT', allowDealPolicy: false },
            rulesHash: 'abc123def456',
            createdBy: 'admin#1',
            createdAt: '2026-12-15T10:00:00',
            reason: '默认机器人难度'
          }
        ],
        '/api/admin/policies': [
          {
            id: 11,
            name: '新手前5局·明显好牌',
            gameCode: 'ddzz',
            gameMode: 'ALL',
            targetType: 'NEWBIE',
            targetValue: '5',
            targetWinrateMin: 0.58,
            targetWinrateMax: 0.68,
            maxSwaps: 4,
            cooldownWindow: 5,
            cooldownMax: 2,
            dailyQuota: 50,
            priority: 100,
            active: true
          }
        ],
        '/api/admin/policies/stats': [
          {
            policyId: 11,
            todayHits: 3,
            sevenDayHits: 18,
            settledHits: 12,
            targetWins: 8,
            actualWinrate: 0.6667
          }
        ],
        '/api/admin/players': [{ id: '1008', username: 'player1', nickname: '玩家一', status: 'ACTIVE', coin: 1200 }],
        '/api/admin/recharge/applications': {
          total: 1,
          summary: { pending: 1, approvedToday: 2, rejectedToday: 0, coinToday: 10000, total: 3 },
          items: [
            {
              id: '901',
              applyNo: 'RC20261216001',
              userId: '1008',
              username: 'player1',
              nickname: '玩家一',
              packageCode: 'custom',
              packageName: '自定义充值',
              amountFen: 20000,
              coin: 20000,
              status: 'PENDING',
              agreementVersion: 'v2.0',
              agreedAt: '2026-12-16T00:10:00',
              remark: '微信尾号 8842',
              reviewRemark: null,
              reviewer: null,
              reviewedAt: null,
              createdAt: '2026-12-16T00:10:00'
            }
          ]
        }
      }
      return route.fulfill({ json: { code: 0, message: 'ok', data: map[p] ?? {} } })
    })
  }

  // Context 1: Super Admin (full write permissions)
  const superCtx = await browser.newContext()
  const superPage = await superCtx.newPage()
  const superErrors: string[] = []
  superPage.on('pageerror', (e) => superErrors.push(e.message))
  await mockAdminApi(
    superPage,
    ['stats:read', 'hand:read', 'policy:read', 'policy:write', 'recharge:read', 'recharge:manage', 'system:config', 'role:manage'],
    ['SUPER_ADMIN']
  )

  await superPage.goto(`${ADMIN}/admin/`)
  await expect(superPage.locator('.layout')).toBeVisible()
  await expect(superPage.getByRole('button', { name: '一键暂停干预' })).toBeVisible()

  // Verify Games + Bot Difficulty Rule Drawer (writable)
  await superPage.locator('aside.sidebar').getByRole('button', { name: '游戏管理' }).click()
  await expect(superPage.getByRole('button', { name: '调整限额' })).toBeVisible()
  await superPage.getByRole('button', { name: '概率与规则' }).click()
  await expect(superPage.locator('.wz-drawer')).toContainText('机器人难度')
  await expect(superPage.locator('.wz-drawer').getByRole('button', { name: '保存草稿', exact: true })).toBeVisible()
  await superPage.keyboard.press('Escape')

  // Verify Policy Editor Drawer (writable)
  await superPage.locator('aside.sidebar').getByRole('button', { name: '策略配置' }).click()
  await expect(superPage.getByRole('button', { name: '新建策略' })).toBeVisible()
  await expect(superPage.getByRole('columnheader', { name: '今日命中 / 日配额' })).toBeVisible()
  await expect(superPage.locator('tbody').getByText('全部模式')).toBeVisible()
  await expect(superPage.locator('tbody')).toContainText('3 / 50')
  await expect(superPage.locator('tbody')).toContainText('66.7%')

  // Verify Recharge Review Drawer (writable)
  await superPage.locator('aside.sidebar').getByRole('button', { name: '充值管理' }).click()
  await superPage.getByRole('button', { name: '拒绝', exact: true }).click()
  await expect(superPage.locator('.wz-drawer')).toContainText('拒绝充值申请')
  await expect(superPage.locator('.wz-drawer')).toContainText('微信尾号 8842')
  expect(superErrors).toEqual([])
  await superCtx.close()

  // Context 2: Read-Only Operator (stats:read + policy:read + recharge:read ONLY)
  const readCtx = await browser.newContext()
  const readPage = await readCtx.newPage()
  const readErrors: string[] = []
  readPage.on('pageerror', (e) => readErrors.push(e.message))
  await mockAdminApi(readPage, ['stats:read', 'policy:read', 'recharge:read'], ['AUDITOR'])

  await readPage.goto(`${ADMIN}/admin/`)
  await expect(readPage.locator('.layout')).toBeVisible()
  await expect(readPage.locator('aside.sidebar').getByRole('button', { name: '角色权限' })).toHaveCount(0)
  await expect(readPage.locator('aside.sidebar').getByRole('button', { name: '用户管理' })).toHaveCount(0)

  // Games & Bot Rules are read-only
  await readPage.locator('aside.sidebar').getByRole('button', { name: '游戏管理' }).click()
  await expect(readPage.getByRole('button', { name: '调整限额' })).toHaveCount(0)
  await readPage.getByRole('button', { name: '查看规则' }).click()
  await expect(readPage.locator('.wz-drawer')).toContainText('机器人难度')
  await expect(readPage.locator('.wz-drawer').getByRole('button', { name: '保存草稿' })).toHaveCount(0)
  await readPage.keyboard.press('Escape')

  // Policy page hides write controls
  await readPage.locator('aside.sidebar').getByRole('button', { name: '策略配置' }).click()
  await expect(readPage.getByText('已配置的发牌规则')).toBeVisible()
  await expect(readPage.getByText('新建策略')).toHaveCount(0)
  await expect(readPage.locator('tbody').getByText('全部模式')).toBeVisible()
  await readPage.getByRole('button', { name: '详情' }).click()
  await expect(readPage.getByText('北京时间 00:00 重置')).toBeVisible()

  // Recharge page hides approve/reject buttons
  await readPage.locator('aside.sidebar').getByRole('button', { name: '充值管理' }).click()
  await expect(readPage.getByText('RC20261216001')).toBeVisible()
  await expect(readPage.getByRole('button', { name: '通过', exact: true })).toHaveCount(0)
  await expect(readPage.getByRole('button', { name: '拒绝', exact: true })).toHaveCount(0)

  expect(readErrors).toEqual([])
  await readCtx.close()
})
