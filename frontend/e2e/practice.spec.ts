import { expect, test } from '@playwright/test'
import { registerUser } from './helpers'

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
  await page.getByRole('button', { name: '普通人机' }).click()

  await expect(page).toHaveURL(/127\.0\.0\.1(?::\d+)?\/table/)
  await expect(page.locator('.code')).toHaveText(/\d{6}/, { timeout: 30_000 })
  await expect(page.locator('.seat .name').filter({ hasText: '机器人' })).toHaveCount(2)

  await page.getByRole('button', { name: '准备' }).click()
  await expect(page.locator('.hand .card')).toHaveCount(17, { timeout: 30_000 })
})
