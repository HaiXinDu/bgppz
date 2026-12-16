import { expect, test, type Page } from '@playwright/test'

// Use the app's real STOMP client. Route just the broker locally so no account or live table is needed.
async function joinTable(page: Page) {
  const sent: unknown[] = []
  let sendEvent: (type: string, payload: unknown) => void
  await page.addInitScript(() => localStorage.setItem('wz_token', 'table-fixture'))
  await page.route('**/api/**', route => route.fulfill({ json: { code: 0, data: { coin: 3800 } } }))
  await page.routeWebSocket(/\/ws$/, socket => {
    const subscriptions = new Map<string, string>()
    let sequence = 0
    sendEvent = (type, payload) => {
      const dest = type === 'JOINED' || type === 'HAND' ? '/user/queue/hand' : '/topic/table/12'
      socket.send(`MESSAGE\ndestination:${dest}\nsubscription:${subscriptions.get(dest)}\nmessage-id:${++sequence}\n\n${JSON.stringify({ type, payload })}\0`)
    }
    socket.onMessage(data => {
      const frame = data.toString()
      const destination = frame.match(/^destination:(.*)$/m)?.[1]
      if (frame.startsWith('CONNECT\n')) socket.send('CONNECTED\nversion:1.2\nheart-beat:0,0\n\n\0')
      if (frame.startsWith('SUBSCRIBE\n')) subscriptions.set(destination!, frame.match(/^id:(.*)$/m)![1])
      if (destination === '/app/table/join') {
        sendEvent('JOINED', { seat: 0 })
        sendEvent('HAND', { seat: 0, cards: ['SA', 'HJ', 'DJ', 'C10', 'S9', 'H7', 'H5', 'H4', 'C3'] })
        sendEvent('TABLE', {
          tableId: 12, roomCode: '123456', status: 'PLAYING', currentSeat: 0,
          landlordSeat: 0, handId: 'demo', lastPlaySeat: 1, lastPlayType: 5,
          lastPlay: ['S3', 'D4', 'C5', 'H6', 'D7', 'S8', 'D9', 'C10'],
          bottomCards: ['SA', 'HJ', 'C3'], baseScore: 1, multiplier: 2, deadline: Date.now() + 30000,
          actions: [{ type: 'PLAY', seat: 1 }, { type: 'PASS', seat: 2 }], deltas: [],
          seats: ['小青', '桃花蛙', '青山先生'].map((nickname, seat) => ({
            seat, nickname, occupied: true, ready: true, online: true, handSize: 9, score: 0, cards: []
          }))
        })
      }
      if (destination === '/app/table/chat') sent.push(JSON.parse(frame.split('\n\n')[1].replace(/\0$/, '')))
    })
  })
  await page.goto((process.env.TABLE_E2E ?? 'http://127.0.0.1:5174') + '/table/?tableId=12')
  await expect(page.locator('.mine .name')).toContainText('小青')
  const sticker = (seat: number, id: string) => sendEvent('STICKER', { seat, id })
  return { sent, sticker }
}

test('奶娃表情按座位播放，需收到广播，冷却期间仍可发快捷语', async ({ page }) => {
  const { sent, sticker } = await joinTable(page)
  const open = page.locator('.chat-trigger')
  await open.click()
  const choices = page.locator('.sticker-grid button')
  await expect(choices).toHaveCount(5)
  await expect(page.locator('.chat-panel .status')).toHaveText('全部免费')
  await page.getByRole('button', { name: '点赞' }).click()
  await expect.poll(() => sent).toEqual([{ tableId: 12, seat: 0, text: 'naiwa_like' }])
  await expect(page.locator('.naiwa-sticker')).toHaveCount(0)
  sticker(0, 'naiwa_like')
  sticker(1, 'naiwa_think')
  sticker(2, 'naiwa_shrug')
  await expect(page.locator('.mine .naiwa-sticker img')).toHaveAttribute('alt', '点赞')
  await expect(page.locator('.left .naiwa-sticker img')).toHaveAttribute('src', /^blob:/)
  await expect(page.locator('.right .naiwa-sticker img')).toHaveAttribute('alt', '摊手')
  await expect(page.locator('.right .bubble')).toHaveText('不出')
  await open.click()
  await expect(choices.first()).toBeDisabled()
  await page.getByRole('button', { name: '快捷语', exact: true }).click()
  await expect(page.locator('.emoji-row button')).toHaveCount(6)
  await page.getByRole('button', { name: '倒茶' }).click()
  await expect.poll(() => sent[1]).toEqual({ tableId: 12, seat: 0, text: '倒茶' })
  await expect(page.locator('.naiwa-sticker')).toHaveCount(0, { timeout: 6500 })
  await open.click()
  await expect(choices.first()).toBeEnabled()
})

test('屏蔽只作用于其他玩家，静音、替换和重新入桌清理旧表情', async ({ page }) => {
  const { sticker } = await joinTable(page)
  await page.locator('.chat-trigger').click()
  await page.getByLabel('表情声音').uncheck()
  sticker(0, 'naiwa_laugh')
  sticker(1, 'naiwa_idle')
  sticker(2, 'naiwa_unknown')
  await expect(page.locator('.naiwa-sticker')).toHaveCount(2)
  await expect(page.locator('audio')).toHaveJSProperty('muted', true)
  await page.getByLabel('屏蔽他人表情').check()
  await expect(page.locator('.opponent .naiwa-sticker')).toHaveCount(0)
  sticker(1, 'naiwa_laugh')
  sticker(0, 'naiwa_idle')
  await expect(page.locator('.mine [data-sticker="naiwa_idle"]')).toBeVisible()
  await expect(page.locator('audio')).toHaveCount(0)
  await page.reload()
  await expect(page.locator('.mine .name')).toContainText('小青')
  await expect(page.locator('.naiwa-sticker')).toHaveCount(0)
  await page.locator('.chat-trigger').click()
  await expect(page.getByLabel('屏蔽他人表情')).toBeChecked()
  await expect(page.getByLabel('表情声音')).not.toBeChecked()
  await page.keyboard.press('Escape')
  await expect(page.locator('.chat-panel')).toHaveCount(0)
})

test('长顺子和三个表情同时显示时，不遮挡剩余牌数、倒计时或手牌', async ({ page }) => {
  await page.emulateMedia({ reducedMotion: 'reduce' })
  const { sticker } = await joinTable(page)
  await page.clock.install()
  await page.clock.pauseAt(new Date(Date.now() + 1000))
  for (const seat of [0, 1, 2]) sticker(seat, 'naiwa_laugh')
  await expect(page.locator('.naiwa-sticker')).toHaveCount(3)
  for (const [width, height] of [[1440, 900], [1280, 720], [900, 768], [768, 1024],
    [390, 844], [360, 740], [320, 668], [667, 375], [844, 390], [915, 412]]) {
    await page.setViewportSize({ width, height })
    await expect.poll(() => page.evaluate(() => {
      const reactions = Array.from(document.querySelectorAll('.naiwa-sticker'))
      const protectedAreas = document.querySelectorAll('.played-cards, .hand, .turn-tip, .p-count, .controls')
      const hits: string[] = []
      if (reactions.length !== 3) return ['missing stickers']
      for (const el of reactions) {
        const a = el.getBoundingClientRect()
        for (const target of protectedAreas) {
          const b = target.getBoundingClientRect()
          if (Math.min(a.right, b.right) > Math.max(a.left, b.left) + 1 &&
              Math.min(a.bottom, b.bottom) > Math.max(a.top, b.top) + 1) {
            hits.push(el.closest('.player, .self-seat')!.className + ' / ' + target.className)
          }
        }
      }
      return hits
    }), { message: width + ' × ' + height, timeout: 2000 }).toEqual([])
    if (process.env.TABLE_SHOTS) await page.screenshot({ path: process.env.TABLE_SHOTS + '/reactions-' + width + '.jpg' })
  }
})
