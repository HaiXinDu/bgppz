import '@wz/ui/styles/tokens.css'
import '@wz/ui/styles/base.css'
import '@wz/ui/styles/animations.css'
import './styles/admin.css'

import { createApp } from 'vue'
import { createPinia } from 'pinia'
import App from './App.vue'

createApp(App).use(createPinia()).mount('#app')
