import { expect, test } from '@playwright/test'
import { API, PORTAL, fillCaptchaOnPage, solveCaptcha } from './helpers'

test.describe('认证页面', () => {
  test('登录页为独立页面，校验与跳转齐全', async ({ page }) => {
    await page.goto(`${PORTAL}/#/login`)

    await expect(page.getByRole('heading', { name: '登录' })).toBeVisible()
    await expect(page.locator('.captcha-question')).not.toHaveText('加载中…')

    await page.getByRole('button', { name: '登录', exact: true }).click()
    await expect(page.getByText('请输入用户名或邮箱')).toBeVisible()
    await expect(page.getByText('请输入密码')).toBeVisible()

    await page.getByRole('link', { name: '忘记密码？' }).click()
    await expect(page.getByRole('heading', { name: '找回密码' })).toBeVisible()
    await page.getByRole('link', { name: '返回登录' }).click()
    await expect(page.getByRole('heading', { name: '登录' })).toBeVisible()

    await page.getByRole('link', { name: '前往注册' }).click()
    await expect(page.getByRole('heading', { name: '注册' })).toBeVisible()
    await page.getByRole('link', { name: '前往登录' }).click()
    await expect(page.getByRole('heading', { name: '登录' })).toBeVisible()
  })

  test('注册页校验用户名、邮箱与密码', async ({ page }) => {
    await page.goto(`${PORTAL}/#/register`)

    await page.locator('#username').fill('ab')
    await page.locator('#email').fill('not-an-email')
    await page.locator('#password').fill('short')
    await page.locator('#confirm').fill('different')
    await page.getByRole('button', { name: '注册并登录' }).click()

    await expect(page.getByText('用户名需为 3~32 位字母、数字或下划线')).toBeVisible()
    await expect(page.getByText('邮箱格式不正确')).toBeVisible()
    await expect(page.getByText('密码至少 8 位')).toBeVisible()
  })

  test('验证码错误时提示，且换取新题', async ({ page }) => {
    await page.goto(`${PORTAL}/#/login`)
    await page.locator('#account').fill('nobody')
    await page.locator('#password').fill('secret123')
    await page.locator('#captcha').fill('99999')
    await page.getByRole('button', { name: '登录', exact: true }).click()

    await expect(page.locator('.form-alert')).toContainText('验证码错误')
    // 失败后会换一题并清空已填答案
    await expect(page.locator('#captcha')).toHaveValue('')
    await expect(page.locator('.captcha-question')).not.toHaveText('')
  })

  test('注册成功后进入大厅并显示账号', async ({ page }) => {
    const username = `ui${Date.now()}`
    await page.goto(`${PORTAL}/#/register`)

    await page.locator('#username').fill(username)
    await page.locator('#email').fill(`${username}@example.com`)
    await page.locator('#nickname').fill('界面测试')
    await page.locator('#password').fill('secret123')
    await page.locator('#confirm').fill('secret123')
    await fillCaptchaOnPage(page)
    await page.getByRole('button', { name: '注册并登录' }).click()

    await expect(page).toHaveURL(/#\/$/)
    await expect(page.locator('.user-name')).toHaveText('界面测试')
    await expect(page.locator('.cta')).toBeVisible()
  })

  test('已登录访问登录页会被送回大厅', async ({ page, request }) => {
    const captcha = await solveCaptcha(request)
    const username = `rd${Date.now()}`
    const registered = await request.post(`${API}/api/auth/register`, {
      data: {
        username,
        email: `${username}@example.com`,
        nickname: '回跳用户',
        password: 'secret123',
        ...captcha
      }
    })
    const session = (await registered.json()).data

    await page.addInitScript((values: [string, number, string]) => {
      localStorage.setItem('wz_token', values[0])
      localStorage.setItem('wz_uid', String(values[1]))
      localStorage.setItem('wz_nickname', values[2])
    }, [session.token, session.userId, session.nickname] as [string, number, string])

    await page.goto(`${PORTAL}/#/login`)
    await expect(page).toHaveURL(/#\/$/)
    await expect(page.locator('.user-name')).toHaveText('回跳用户')
  })

  test('找回密码页校验账号且不泄露账号是否存在', async ({ page }) => {
    await page.goto(`${PORTAL}/#/forgot`)

    await page.getByRole('button', { name: '发送验证码' }).click()
    await expect(page.getByText('请输入用户名或邮箱')).toBeVisible()

    await page.locator('#account').fill(`nobody${Date.now()}`)
    await fillCaptchaOnPage(page)
    await page.getByRole('button', { name: '发送验证码' }).click()

    // 账号不存在也返回相同提示，避免枚举
    await expect(page.locator('.form-ok')).toContainText('验证码已发送')
  })

  test('从大厅进入牌桌时通过一次性交接码登录', async ({ page, request }) => {
    const captcha = await solveCaptcha(request)
    const username = `hf${Date.now()}`
    const registered = await request.post(`${API}/api/auth/register`, {
      data: {
        username,
        email: `${username}@example.com`,
        nickname: '交接用户',
        password: 'secret123',
        ...captcha
      }
    })
    const session = (await registered.json()).data

    // 只在门户 origin 写入登录态，牌桌 origin 靠一次性 handoff 完成交接
    await page.addInitScript((values: [string, number, string]) => {
      if (location.port === '5173') {
        localStorage.setItem('wz_token', values[0])
        localStorage.setItem('wz_uid', String(values[1]))
        localStorage.setItem('wz_nickname', values[2])
      }
    }, [session.token, session.userId, session.nickname] as [string, number, string])

    await page.goto(`${PORTAL}/`)
    await page.locator('.cta').click()

    await expect(page).toHaveURL(/127\.0\.0\.1(?::\d+)?\/table/)
    await expect(page.locator('.code')).toHaveText(/\d{6}/, { timeout: 30_000 })
    await expect(page.locator('.conn')).toContainText('已连接')
    // 交接码和令牌都不会留在地址栏
    await expect(page).not.toHaveURL(/token=|handoff=/)
  })
})
