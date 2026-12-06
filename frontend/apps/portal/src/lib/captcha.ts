import { ref } from 'vue'
import { http } from './http'

export interface CaptchaChallenge {
  captchaId: string
  question: string
  expiresIn: number
}

/**
 * 验证码：每次提交或点击刷新都会换取新题，且服务端一次性消费。
 */
export function useCaptcha() {
  const captchaId = ref('')
  const question = ref('')
  const answer = ref('')
  const loading = ref(false)

  async function refresh() {
    loading.value = true
    try {
      const challenge = await http<CaptchaChallenge>('/api/auth/captcha')
      captchaId.value = challenge.captchaId
      question.value = challenge.question
      answer.value = ''
    } catch {
      question.value = '加载失败，请点击刷新'
    } finally {
      loading.value = false
    }
  }

  return { captchaId, question, answer, loading, refresh }
}
