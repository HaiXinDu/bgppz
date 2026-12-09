import { createRouter, createWebHashHistory } from 'vue-router'
import { isLoggedIn } from './lib/auth'
import Lobby from './views/Lobby.vue'
import Login from './views/Login.vue'
import Register from './views/Register.vue'
import Forgot from './views/Forgot.vue'
import RulesPage from './views/RulesPage.vue'
import Join from './views/Join.vue'
import Recharge from './views/Recharge.vue'
import History from './views/History.vue'
import SlotGame from './views/SlotGame.vue'
import LotteryGame from './views/LotteryGame.vue'
import RouletteGame from './views/RouletteGame.vue'
import MahjongGame from './views/MahjongGame.vue'
import BlackjackGame from './views/BlackjackGame.vue'
import BaccaratGame from './views/BaccaratGame.vue'
import HoldemGame from './views/HoldemGame.vue'
import ComingSoonGame from './views/ComingSoonGame.vue'

export const router = createRouter({
  history: createWebHashHistory(),
  routes: [
    { path: '/', name: 'lobby', component: Lobby },
    { path: '/games/slot', name: 'slot', component: SlotGame },
    { path: '/games/lottery', name: 'lottery', component: LotteryGame },
    { path: '/games/roulette', name: 'roulette', component: RouletteGame },
    { path: '/games/mahjong', name: 'mahjong', component: MahjongGame },
    { path: '/games/blackjack', name: 'blackjack', component: BlackjackGame },
    { path: '/games/baccarat', name: 'baccarat', component: BaccaratGame },
    { path: '/games/holdem', name: 'holdem', component: HoldemGame },
    { path: '/games/:code', name: 'game-coming-soon', component: ComingSoonGame },
    { path: '/login', name: 'login', component: Login, meta: { guestOnly: true } },
    { path: '/register', name: 'register', component: Register, meta: { guestOnly: true } },
    { path: '/forgot', name: 'forgot', component: Forgot },
    { path: '/rules', name: 'rules', component: RulesPage },
    { path: '/join', name: 'join', component: Join },
    { path: '/recharge', name: 'recharge', component: Recharge, meta: { requiresAuth: true } },
    { path: '/history', name: 'history', component: History, meta: { requiresAuth: true } },
    { path: '/:pathMatch(.*)*', redirect: '/' }
  ]
})

/**
 * 已登录用户不应再看到登录/注册页，直接送回大厅。
 */
router.beforeEach((to) => {
  if (to.meta.requiresAuth && !isLoggedIn()) {
    return { path: '/login', query: { redirect: to.fullPath } }
  }
  if (to.meta.guestOnly && isLoggedIn()) {
    return { path: '/' }
  }
  return true
})
