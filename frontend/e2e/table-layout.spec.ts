import { expect, test, type Page } from '@playwright/test'

// 在本地 Vite 组件挂载后填入示例牌局，不连接真实牌局服务。
async function showHand(page: Page, difficulty = '困难练习') {
  await page.route('**/api/**', route => route.abort())
  await page.emulateMedia({ reducedMotion: 'reduce' })
  await page.goto((process.env.TABLE_E2E ?? 'http://127.0.0.1:5174') + '/table/')
  await page.locator('.arena').waitFor()
  await expect(page.locator('.syncing')).toBeVisible()
  await expect(page.locator('.mode-chip')).toHaveCount(0)
  // Vite 热更新会为模块加时间戳。沿用页面加载的地址，避免创建第二份游戏状态。
  const gameState = await page.evaluateHandle(async () => {
    const modulePath = performance.getEntriesByType('resource')
      .find(entry => new URL(entry.name).pathname === '/table/src/game.ts')?.name ?? '/table/src/game.ts'
    return (await import(modulePath)).game
  })
  await gameState.evaluate(game => {
    const hand = [
      'JR', 'JB', 'H2', 'S2', 'HA', 'SK', 'DK', 'CQ', 'HJ', 'SJ',
      'D10', 'C10', 'H9', 'S8', 'C7', 'D6', 'H5', 'S4', 'C4', 'H3'
    ]
    const lastPlay = ['S3', 'D4', 'C5', 'H6', 'D7']
    const seats = ['拾光客', '小桃', '青山先生'].map((nickname, seat) => ({
      seat, nickname, occupied: true, ready: true, online: true, robot: seat !== 0, aiBot: seat !== 0,
      score: 0, handSize: [20, 17, 12][seat], cards: []
    }))
    Object.assign(game, {
      authenticated: true, connected: true, coin: 3800, status: 'PLAYING', tableId: 1, seat: 0, hand,
      view: {
        tableId: 1, handId: 'preview', roomCode: '586231', status: 'PLAYING', practice: true, botLevel: 'HARD',
        seats, baseScore: 10, multiplier: 3, currentSeat: 0, landlordSeat: 0, lastPlaySeat: 2,
        deadline: Date.now() + 20000, lastPlay, lastPlayType: 5, bottomCards: ['H2', 'SJ', 'D6'],
        bombCount: 0, deltas: [], actions: [{ type: 'PLAY', seat: 2, cards: lastPlay }], seedCommit: 'e127af3c09'
      }
    })
  })
  await expect(page.locator('.hand .card')).toHaveCount(20)
  await expect(page.locator('.hud .practice')).toContainText(difficulty)
  return gameState
}

test('满手牌的每张牌角与操作栏在不同屏幕上均可见', async ({ page }) => {
  await showHand(page)
  for (const [width, height] of [
    [1440, 900], [1280, 720], [900, 768], [768, 1024], [390, 844],
    [360, 740], [320, 668], [667, 375], [844, 390], [915, 412]
  ]) {
    await page.setViewportSize({ width, height })
    await expect.poll(() => page.evaluate(() => {
      const covered = [...document.querySelectorAll('.hand .card')].filter(card => {
        const corner = card.querySelector('.corner.top')!.getBoundingClientRect()
        const hit = document.elementFromPoint(corner.x + corner.width / 2, corner.y + corner.height / 2)
        return hit?.closest('.card') !== card
      })
      const bottom = document.querySelector('.action-bar')!.getBoundingClientRect().bottom
      const notice = document.querySelector('.wz-compliance')!.getBoundingClientRect().top
      return { covered: covered.length, controlsVisible: bottom <= notice, fits: document.documentElement.scrollWidth <= innerWidth }
    }), { message: `牌桌视口 ${width} × ${height}` }).toEqual({ covered: 0, controlsVisible: true, fits: true })
  }
})

test('跨行选择顺子后可出牌，重选能恢复牌面', async ({ page }) => {
  await page.setViewportSize({ width: 390, height: 844 })
  await showHand(page)
  const play = page.getByRole('button', { name: '出牌', exact: true })
  await expect(play).toBeDisabled()
  for (const code of ['C7', 'S8', 'H9', 'D10', 'HJ']) {
    await page.locator('.hand .card[aria-label="' + code + '"]').click({ position: { x: 9, y: 12 } })
  }
  await expect(page.locator('.hand [aria-pressed="true"]')).toHaveCount(5)
  await expect(page.locator('.combo-preview')).toContainText('顺子')
  await expect(play).toBeEnabled()
  await page.getByRole('button', { name: '重选' }).click()
  await expect(page.locator('.hand .selected')).toHaveCount(0)
  await expect(play).toBeDisabled()
})

test('切换牌桌、理牌、双击取消和结算', async ({ page }) => {
  await page.setViewportSize({ width: 1440, height: 900 })
  const gameState = await showHand(page)
  const capture = async (name: string) => {
    if (!process.env.TABLE_SHOTS) return
    await page.waitForTimeout(360)
    await page.screenshot({ path: process.env.TABLE_SHOTS + '/' + name + '.jpg', quality: 92 })
  }
  const menu = page.getByRole('button', { name: '切换场景和角色语音' })
  for (const [index, name] of ['月下江南', '竹林雅境', '长安夜市', '雪落梅庄', '桃源春色'].entries()) {
    await menu.click()
    if (index === 1) await capture('scenes')
    await page.getByRole('button', { name, exact: true }).click()
    await page.getByRole('button', { name: '关闭', exact: true }).click()
    await expect(page.locator('.scenery')).toHaveAttribute('data-scene', String(index))
    await capture('view-' + index)
  }
  await page.getByRole('button', { name: '理牌' }).click()
  await expect(page.locator('.hand .card').first()).toHaveAttribute('aria-label', 'H2')
  await page.getByRole('button', { name: '还原' }).click()
  await page.locator('.hand .card').first().click({ position: { x: 14, y: 16 } })
  await expect(page.locator('.hand .selected')).toHaveCount(1)
  await page.locator('.center-stage').dblclick({ position: { x: 10, y: 10 } })
  await expect(page.locator('.hand .selected')).toHaveCount(0)
  await page.setViewportSize({ width: 390, height: 844 })
  await capture('phone')
  await gameState.evaluate(game => {
    game.status = 'SETTLE'
    game.view = { ...game.view, status: 'SETTLE', spring: '春天', winnerSeat: 0, deltas: [60, -30, -30] }
  })
  await expect(page.locator('.settle .pts').first()).toHaveText('+60')
  await expect(page.locator('.settle-crest .portrait')).toBeVisible()
  await expect(page.locator('.settle .practice-unit')).toHaveText('分（不计蛙币）')
  await capture('won')
})

test('滑选时会自动取出顺子，出牌事件切换对应字效', async ({ page }) => {
  await page.setViewportSize({ width: 1440, height: 900 })
  const gameState = await showHand(page)
  const corner = (index: number) => page.locator('.hand .corner.top').nth(index).boundingBox()
  const start = (await corner(8))!
  const end = (await corner(14))!
  await page.mouse.move(start.x + 6, start.y + 10)
  await page.mouse.down()
  await page.mouse.move(end.x + 6, end.y + 10, { steps: 16 })
  await expect(page.locator('.hand .preview')).toHaveCount(5)
  await page.mouse.up()
  await expect(page.locator('.hand .selected')).toHaveCount(5)
  await page.emulateMedia({ reducedMotion: 'no-preference' })
  await page.getByRole('button', { name: '重选' }).click()
  for (const [type, kind] of [[6, 'pair-straight'], [7, 'plane'], [12, 'bomb'], [13, 'rocket']] as const) {
    await gameState.evaluate((game, playType) => {
      const cards = playType === 13 ? ['JR', 'JB'] : playType === 12 ? ['S7', 'H7', 'D7', 'C7']
        : playType === 7 ? ['H4', 'C4', 'S4', 'H3', 'C3', 'S3'] : ['H6', 'D6', 'C5', 'D5', 'C4', 'D4']
      game.hand = game.hand.filter((code: string) => !cards.includes(code))
      game.view.lastPlay = cards
      game.view.lastPlayType = playType
      game.view.actions.push({ type: 'PLAY', seat: 2, cards })
    }, type)
    await expect(page.locator('.fx-text .brush[data-kind="' + kind + '"]')).toBeVisible()
  }
  if (process.env.TABLE_SHOTS) {
    await page.waitForTimeout(1050)
    await page.screenshot({ path: process.env.TABLE_SHOTS + '/kings.jpg', quality: 93 })
  }
})

test('英文手机牌桌首屏可直接操作全部工具', async ({ page }) => {
  await page.setViewportSize({ width: 375, height: 812 })
  await page.addInitScript(() => localStorage.setItem('wz_locale', 'en'))
  await showHand(page, 'Hard AI')
  await expect(page.locator('.wz-compliance')).toContainText('console. Please')
  const tools = page.locator('.utilities button')
  await expect(tools).toHaveText(['Sort Hand', 'Card Counter', 'Stickers', 'Auto-play'])
  await expect.poll(() => tools.evaluateAll(buttons => {
    const top = document.querySelector('.wz-compliance')!.getBoundingClientRect().top
    return buttons.filter(button => {
      const rect = button.getBoundingClientRect()
      const hit = document.elementFromPoint(rect.x + rect.width / 2, rect.y + rect.height / 2)
      return rect.bottom > top || !button.contains(hit)
    }).map(button => button.textContent)
  })).toEqual([])
  for (const button of await tools.all()) await button.click({ trial: true })
  expect(await page.evaluate(() => window.scrollY)).toBe(0)
})
