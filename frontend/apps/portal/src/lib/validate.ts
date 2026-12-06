const USERNAME = /^[A-Za-z0-9_]{3,32}$/
const EMAIL = /^[^@\s]+@[^@\s]+\.[^@\s]+$/

export function validateUsername(value: string): string {
  if (!value.trim()) return '请输入用户名'
  if (!USERNAME.test(value.trim())) return '用户名需为 3~32 位字母、数字或下划线'
  return ''
}

export function validateEmail(value: string): string {
  if (!value.trim()) return '请输入邮箱'
  if (!EMAIL.test(value.trim())) return '邮箱格式不正确'
  return ''
}

export function validatePassword(value: string): string {
  if (!value) return '请输入密码'
  if (value.length < 8) return '密码至少 8 位'
  if (value.length > 64) return '密码不能超过 64 位'
  if (!/[A-Za-z]/.test(value) || !/\d/.test(value)) return '密码需同时包含字母和数字'
  return ''
}

export function validateConfirm(password: string, confirm: string): string {
  if (!confirm) return '请再次输入密码'
  if (password !== confirm) return '两次输入的密码不一致'
  return ''
}

export function validateCaptcha(answer: string): string {
  if (!answer.trim()) return '请输入验证码'
  if (!/^-?\d+$/.test(answer.trim())) return '验证码应为数字'
  return ''
}
