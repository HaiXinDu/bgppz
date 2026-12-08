import { expect, test, type Page } from '@playwright/test'
import { registerUser } from './helpers'

const ADMIN = 'http://127.0.0.1:5175'

async function fillCaptcha(page: Page): Promise<void> {
  const text = await page.locator('.captcha-question').innerText()
  const match = /(-?\d+)\s*([+-])\s*(-?\d+)/.exec(text)
  expect(match, `无法解析验证码: ${text}`).not.toBeNull()
  const left = Number(match![1])
  const right = Number(match![3])
  const answer = match![2] === '+' ? left + right : left - right
  await page.getByPlaceholder('答案').fill(String(answer))
}

async function loginSuperAdmin(page: Page): Promise<string> {
  await page.goto(ADMIN)
  await page.getByPlaceholder('管理员账号').fill('admin')
  await page.getByPlaceholder('密码').fill('admin123456')
  await fillCaptcha(page)
  await page.getByRole('button', { name: '登录' }).click()
  await expect(page.locator('.layout')).toBeVisible({ timeout: 30_000 })
  await expect(page.getByRole('button', { name: '角色权限' })).toBeVisible()
  const token = await page.evaluate(() => localStorage.getItem('wz_admin_token') ?? '')
  expect(token).not.toBe('')
  return token
}

test('超级管理员可分配角色，自定义角色只看到授权菜单', async ({ page, browser, request }) => {
  test.setTimeout(120_000)

  const adminToken = await loginSuperAdmin(page)
  const code = `E2E_READ_${Date.now()}`

  await page.getByRole('button', { name: '角色权限' }).click()
  await page.getByRole('button', { name: '新建角色' }).click()
  const editor = page.locator('.editor')
  await editor.locator('label').filter({ hasText: '角色编码' }).locator('input').fill(code)
  await editor.locator('label').filter({ hasText: '角色名称' }).locator('input').fill('E2E 只读角色')
  await page.locator('.permission').filter({ hasText: '查看策略' }).locator('input').check()
  await page.getByRole('button', { name: '创建角色' }).click()
  await expect(page.getByText('角色已创建')).toBeVisible()

  const user = await registerUser(request, 'RB', ADMIN)
  const assign = await request.put(`${ADMIN}/api/sys/users/${user.userId}/roles`, {
    headers: { Authorization: `Bearer ${adminToken}` },
    data: { roles: [code] }
  })
  const assignBody = await assign.json()
  expect(assignBody.code, assignBody.message).toBe(0)

  const context = await browser.newContext()
  const rolePage = await context.newPage()
  await rolePage.addInitScript((token) => localStorage.setItem('wz_admin_token', token), user.token)
  await rolePage.goto(ADMIN)
  await expect(rolePage.locator('.layout')).toBeVisible({ timeout: 30_000 })

  await expect(rolePage.getByRole('button', { name: '策略配置' })).toBeVisible()
  await expect(rolePage.getByRole('button', { name: '命中预览' })).toBeVisible()
  await expect(rolePage.getByRole('button', { name: '用户管理' })).toHaveCount(0)
  await expect(rolePage.getByRole('button', { name: '角色权限' })).toHaveCount(0)

  await rolePage.getByRole('button', { name: '策略配置' }).click()
  await expect(rolePage.getByText('已配置的发牌规则')).toBeVisible()
  await expect(rolePage.getByText('新建策略')).toHaveCount(0)

  const forbidden = await request.get(`${ADMIN}/api/sys/users`, {
    headers: { Authorization: `Bearer ${user.token}` }
  })
  expect(forbidden.status()).toBe(403)
  await expect(rolePage.locator('.layout')).toBeVisible()

  await context.close()

  // 清理测试角色，避免污染后续运行
  await request.put(`${ADMIN}/api/sys/users/${user.userId}/roles`, {
    headers: { Authorization: `Bearer ${adminToken}` },
    data: { roles: ['PLAYER'] }
  })
  await request.delete(`${ADMIN}/api/sys/rbac/roles/${code}`, {
    headers: { Authorization: `Bearer ${adminToken}` }
  })
})
