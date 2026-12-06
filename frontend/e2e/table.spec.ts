import { expect, test } from '@playwright/test'
import { registerUser } from './helpers'

test('注册后进入牌桌并完成准备', async ({ page, request }) => {
  const user = await registerUser(request, 'T')

  await page.addInitScript(
    (values: [string, number, string]) => {
      localStorage.setItem('wz_token', values[0])
      localStorage.setItem('wz_uid', String(values[1]))
      localStorage.setItem('wz_nickname', values[2])
    },
    [user.token, user.userId, user.nickname] as [string, number, string]
  )

  await page.goto('/')

  await expect(page.locator('.code')).toHaveText(/\d{6}/, { timeout: 30_000 })
  await expect(page.locator('.conn')).toContainText('已连接')

  const readyButton = page.getByRole('button', { name: '准备' })
  await expect(readyButton).toBeVisible()
  await readyButton.click()

  await expect(page.getByRole('button', { name: '取消准备' })).toBeVisible()
  await expect(page.locator('.mine .name')).toContainText(user.nickname)
})

test('未登录时提示先登录', async ({ page }) => {
  await page.goto('/')
  await expect(page.getByText('请先登录')).toBeVisible()
})
