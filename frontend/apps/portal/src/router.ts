import { createRouter, createWebHashHistory } from 'vue-router'
import { isLoggedIn } from './lib/auth'
import { catalog, gamePage, loadCatalog } from './lib/gameCatalog'

const Lobby = () => import('./views/Lobby.vue')
const Login = () => import('./views/Login.vue')
const Register = () => import('./views/Register.vue')
const Forgot = () => import('./views/Forgot.vue')
const RulesPage = () => import('./views/RulesPage.vue')
const Join = () => import('./views/Join.vue')
const Recharge = () => import('./views/Recharge.vue')
const History = () => import('./views/History.vue')
const ComingSoonGame = () => import('./views/ComingSoonGame.vue')

export const router = createRouter({
  history: createWebHashHistory(),
  routes: [
    { path: '/', name: 'lobby', component: Lobby },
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
router.beforeEach(async (to) => {
  if (to.path.startsWith('/games/')) {
    await loadCatalog()
    const entry = catalog.value.find(game => game.routePath === to.path)
    const component = entry && gamePage(entry.gameCode)
    if (entry && component && !entry.comingSoon && entry.enabled) {
      if (to.name !== entry.gameCode) {
        router.addRoute({ path: entry.routePath, name: entry.gameCode, component })
        return to.fullPath
      }
    } else if (to.name !== 'game-coming-soon') {
      // A stale registered route may have been disabled since the last visit.
      return '/'
    }
  }
  if (to.meta.requiresAuth && !isLoggedIn()) {
    return { path: '/login', query: { redirect: to.fullPath } }
  }
  if (to.meta.guestOnly && isLoggedIn()) {
    return { path: '/' }
  }
  return true
})
