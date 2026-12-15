import '@wz/ui/styles/tokens.css'
import '@wz/ui/styles/base.css'
import '@wz/ui/styles/animations.css'

import { createApp } from 'vue'
import { createPinia } from 'pinia'
import { initI18n } from '@wz/ui'
import App from './App.vue'
import { router } from './router'

createApp(App).use(createPinia()).use(router).mount('#app')
initI18n()
