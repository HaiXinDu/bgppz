import { expect, test } from '@playwright/test'
import { API, registerUser } from './helpers'

const PORTAL = 'http://127.0.0.1:5173'

test('人机练习补两个机器人并正常开局', async ({ page, request }) => {
  const user = await registerUser(request, 'P')

  await page.addInitScript(
    (values: [string, number, string]) => {
      localStorage.setItem('wz_token', values[0])
      localStorage.setItem('wz_uid', String(values[1]))
      localStorage.setItem('wz_nickname', values[2])
    },
    [user.token, user.userId, user.nickname] as [string, number, string]
  )

  await page.goto(PORTAL)
  await page.getByRole('button', { name: '人机练习' }).click()

  await expect(page).toHaveURL(/127\.0\.0\.1(?::\d+)?\/table/)
  await expect(page.locator('.code')).toHaveText(/\d{6}/, { timeout: 30_000 })
  await expect(page.locator('.seat .name').filter({ hasText: '机器人' })).toHaveCount(2)
  await expect(page.locator('.hud .practice')).toContainText('普通练习')

  await page.getByRole('button', { name: '准备' }).click()
  await expect(page.locator('.hand .card')).toHaveCount(17, { timeout: 30_000 })
})

test('困难不洗牌练习及时接续叫分，托管打到结算后余额不变', async ({ page, request }) => {
  test.setTimeout(200_000)
  const user = await registerUser(request, 'H')
  const balance = async () => {
    const response = await request.get(API + '/api/auth/me', { headers: { Authorization: 'Bearer ' + user.token } })
    const body = await response.json()
    expect(body.code).toBe(0)
    expect(body.data.coin).toEqual(expect.any(Number))
    return body.data.coin
  }
  const before = await balance()
  await page.addInitScript(player => {
    localStorage.setItem('wz_token', player.token)
    localStorage.setItem('wz_uid', String(player.userId))
    localStorage.setItem('wz_nickname', player.nickname)
  }, user)
  await page.emulateMedia({ reducedMotion: 'reduce' })
  await page.goto(PORTAL + '/portal/#/')
  await page.locator('.hero-mode').getByText('不洗牌模式').click()
  await page.getByRole('combobox', { name: '练习难度' }).selectOption('HARD')
  await page.getByRole('button', { name: '人机练习' }).click()
  await expect(page.locator('.hud .practice')).toContainText('困难练习')
  await expect(page.locator('.mode-chip')).toHaveText('不洗牌模式')
  await page.getByRole('button', { name: '准备' }).click()
  await page.getByRole('button', { name: '1 分', exact: true }).click()
  const auto = page.getByRole('button', { name: '托管', exact: true })
  await expect(auto).toBeVisible({ timeout: 10_000 })
  page.once('dialog', dialog => dialog.accept())
  await auto.click()
  await expect(page.getByRole('button', { name: '结束托管' })).toBeVisible()
  await expect(page.locator('.settle .practice-unit')).toHaveText('分（不计蛙币）', { timeout: 165_000 })
  expect(await balance()).toBe(before)
})
