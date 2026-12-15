import '@wz/ui/styles/tokens.css'
import '@wz/ui/styles/base.css'
import '@wz/ui/styles/animations.css'
import './styles/table.css'

import { createApp } from 'vue'
import { createPinia } from 'pinia'
import { initI18n } from '@wz/ui'
import App from './App.vue'

createApp(App).use(createPinia()).mount('#app')
initI18n()
