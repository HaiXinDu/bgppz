import { expect, test, type Page } from '@playwright/test'
import { appBaseUrl } from '../packages/ui/src/appBase'

const origin = 'https://game.example.com'

test('app links use the deployed path, including with empty Docker build arguments', () => {
  for (const value of [undefined, '', '  ', origin, origin + '/']) {
    expect(appBaseUrl('table', value, origin, false)).toBe(origin + '/table/')
    expect(appBaseUrl('portal', value, origin, false)).toBe(origin + '/portal/')
  }
  expect(appBaseUrl('table', 'https://play.example.com', origin, false)).toBe('https://play.example.com/table/')
  expect(appBaseUrl('table', '/table', origin, false)).toBe(origin + '/table/')
  expect(appBaseUrl('portal', '/custom/home/', origin, false)).toBe(origin + '/custom/home/')
  expect(appBaseUrl('table', undefined, origin, true)).toBe('http://127.0.0.1:5174/table/')
  expect(appBaseUrl('portal', '', origin, true)).toBe('http://127.0.0.1:5173/portal/')
})

const portal = 'http://127.0.0.1:5173'
const table = 'http://127.0.0.1:5174'
const invite = portal + '/portal/#/join?code=123456'

async function mockInvite(page: Page) {
  const token = `mock.${Buffer.from(JSON.stringify({ exp: Math.floor(Date.now() / 1000) + 600 })).toString('base64url')}.mock`
  await page.addInitScript(({ portal, token }) => {
    if (location.origin === portal) sessionStorage.setItem('wz_token', token)
  }, { portal, token })
  await page.routeWebSocket(/\/ws(?:[/?]|$)/, () => {})
  await page.route('**/api/**', route => {
    const responses: Record<string, unknown> = {
      '/api/tables/join-by-code': { tableId: 123456789, roomCode: '123456', seat: 0 },
      '/api/auth/handoff': { code: 'one+time/code' },
      '/api/auth/handoff/exchange': { token }
    }
    const path = new URL(route.request().url()).pathname
    return route.fulfill({ json: { code: 0, data: responses[path] ?? [] } })
  })
}

test('an invitation opens the requested table and consumes only its one-time code', async ({ page }) => {
  await mockInvite(page)
  const navigation = page.waitForRequest(req => req.isNavigationRequest() && req.url().startsWith(table + '/table/'))
  const exchange = page.waitForRequest(table + '/api/auth/handoff/exchange')
  await page.goto(invite)
  const target = new URL((await navigation).url())
  expect(Object.fromEntries(target.searchParams)).toEqual({ tableId: '123456789', handoff: 'one+time/code' })
  expect((await exchange).postDataJSON()).toEqual({ code: 'one+time/code' })
  await expect(page).toHaveURL(table + '/table/?tableId=123456789')
})

for (const path of ['/api/tables/join-by-code', '/api/auth/handoff']) {
  test(`returning to the lobby cancels the pending ${path} request`, async ({ page }) => {
    await mockInvite(page)
    const delayed = portal + path
    await page.route(delayed, () => {}) // Hold the response until navigation cancels the fetch.
    const pending = page.waitForRequest(delayed)
    await page.goto(invite)
    await pending
    await Promise.all([
      page.waitForEvent('requestfailed', req => req.url() === delayed),
      page.locator('a.join-back').click()
    ])
    await expect(page).toHaveURL(portal + '/portal/#/')
  })
}

test('changing invite codes cancels older attempts even when returning to the first code', async ({ page }) => {
  await mockInvite(page)
  const endpoint = portal + '/api/tables/join-by-code'
  let attempts = 0
  await page.route(endpoint, route => {
    if (++attempts === 3) return route.fallback()
  })
  const first = page.waitForRequest(endpoint)
  await page.goto(invite)
  let pending = await first
  for (const code of ['654321', '123456']) {
    const next = page.waitForRequest(endpoint)
    const cancelled = page.waitForEvent('requestfailed', req => req === pending)
    await page.evaluate(code => { location.hash = '/join?code=' + code }, code)
    await cancelled
    pending = await next
    expect(pending.postDataJSON()).toEqual({ roomCode: code })
  }
  await expect(page).toHaveURL(table + '/table/?tableId=123456789')
})
