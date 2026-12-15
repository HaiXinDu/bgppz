<script setup lang="ts">
import { onMounted, reactive, ref, watch } from 'vue'
import { WzIcon, WzModal } from '@wz/ui'
import { api, type SysUser, type UserDetail, type UserPage } from '../api'
import StatusBadge from '../components/ui/StatusBadge.vue'
import { useAuthStore } from '../stores/auth'
import { useDashboardStore } from '../stores/dashboard'
import { useUiStore } from '../stores/ui'
import { formatNumber, formatTime, statusLabel } from '../utils/format'

const auth = useAuthStore()
const dashboard = useDashboardStore()
const ui = useUiStore()

const users = ref<SysUser[]>([])
const userTotal = ref(0)
const userOffset = ref(0)
const USER_PAGE = 14
const query = reactive({ keyword: '', role: '', status: '' })
const busy = ref(false)
const loading = ref(false)

const createOpen = ref(false)
const createBusy = ref(false)
const createError = ref('')
const createForm = reactive({ username: '', nickname: '', email: '', password: '' })

function openCreate() {
  createForm.username = ''
  createForm.nickname = ''
  createForm.email = ''
  createForm.password = ''
  createError.value = ''
  createOpen.value = true
}

async function submitCreate() {
  createError.value = ''
  const username = createForm.username.trim()
  const password = createForm.password
  if (!/^[A-Za-z0-9_]{3,32}$/.test(username)) {
    createError.value = '用户名需为 3~32 位字母、数字或下划线'
    return
  }
  if (password.length < 8 || password.length > 64) {
    createError.value = '密码长度需为 8~64 位'
    return
  }
  if (!/[A-Za-z]/.test(password) || !/\d/.test(password)) {
    createError.value = '密码需同时包含字母和数字'
    return
  }
  createBusy.value = true
  try {
    await api('/api/sys/users', {
      method: 'POST',
      body: JSON.stringify({
        username,
        nickname: createForm.nickname.trim() || username,
        email: createForm.email.trim(),
        password
      })
    })
    createOpen.value = false
    ui.notify(`账号 ${username} 已创建（玩家角色，初始蛙币 1000）`)
    await loadUsers(0)
  } catch (e) {
    createError.value = e instanceof Error ? e.message : String(e)
  } finally {
    createBusy.value = false
  }
}

async function loadUsers(offset = 0) {
  const params = new URLSearchParams({ limit: String(USER_PAGE), offset: String(offset) })
  if (query.keyword.trim()) params.set('keyword', query.keyword.trim())
  if (query.role) params.set('role', query.role)
  if (query.status) params.set('status', query.status)
  loading.value = true
  try {
    const page = await api<UserPage>(`/api/sys/users?${params.toString()}`)
    users.value = page.items
    userTotal.value = page.total
    userOffset.value = offset
  } catch (e) {
    ui.notify(e instanceof Error ? e.message : String(e), 'error')
  } finally {
    loading.value = false
  }
}

async function openUser(user: SysUser) {
  try {
    const detail = await api<UserDetail>(`/api/sys/users/${encodeURIComponent(user.id)}`)
    dashboard.setUserDetail(detail)
  } catch (e) {
    ui.notify(e instanceof Error ? e.message : String(e), 'error')
  }
}

async function toggleBan(user: SysUser) {
  const ban = user.status !== 'BANNED'
  const ok = await ui.confirm({
    title: ban ? `封禁账号「${user.nickname}」？` : `解除账号「${user.nickname}」封禁？`,
    message: ban
      ? `封禁后 @${user.username}（#${user.id}）将无法登录与进入任何牌桌。`
      : `解封后 @${user.username} 将恢复正常登录与游玩权限。`,
    confirmText: ban ? '确认封禁' : '确认解封',
    tone: ban ? 'danger' : 'primary'
  })
  if (!ok) return
  busy.value = true
  try {
    await api(`/api/sys/users/${encodeURIComponent(user.id)}/status?status=${ban ? 'BANNED' : 'ACTIVE'}`, {
      method: 'POST'
    })
    ui.notify(ban ? '已封禁该账号' : '已解封该账号')
    await loadUsers(userOffset.value)
  } catch (e) {
    ui.notify(e instanceof Error ? e.message : String(e), 'error')
  } finally {
    busy.value = false
  }
}

watch(
  () => dashboard.usersReloadToken,
  () => {
    void loadUsers(userOffset.value)
  }
)

onMounted(() => loadUsers(0))

defineExpose({ reload: () => loadUsers(userOffset.value) })
</script>

<template>
  <section class="card">
    <header class="card-head">
      <div>
        <h3>用户列表（{{ formatNumber(userTotal) }}）</h3>
        <p class="card-sub">点击任意用户行打开右侧详情抽屉，可调整蛙币、角色、封禁或查对局</p>
      </div>
      <div class="toolbar">
        <input
          v-model="query.keyword"
          class="input"
          placeholder="搜索昵称 / 用户名 / 邮箱"
          @keyup.enter="loadUsers(0)"
        />
        <select v-model="query.role" class="select" @change="loadUsers(0)">
          <option value="">全部角色</option>
          <option v-for="r in auth.roleOptions" :key="r.code" :value="r.code">{{ r.name }}</option>
        </select>
        <select v-model="query.status" class="select" @change="loadUsers(0)">
          <option value="">全部状态</option>
          <option value="ACTIVE">正常</option>
          <option value="BANNED">已封禁</option>
        </select>
        <button type="button" class="btn" @click="loadUsers(0)">查询</button>
        <button
          v-if="auth.can('user:write')"
          type="button"
          class="btn primary"
          @click="openCreate"
        >
          <WzIcon name="plus" :size="14" />
          <span>新增用户</span>
        </button>
      </div>
    </header>

    <div v-if="users.length" class="table-wrap">
      <table class="tabular">
        <thead>
          <tr>
            <th>用户账号</th>
            <th>角色</th>
            <th class="num">蛙币余额</th>
            <th>状态</th>
            <th>最近登录</th>
            <th>操作</th>
          </tr>
        </thead>
        <tbody>
          <tr v-for="u in users" :key="u.id" class="clickable" @click="openUser(u)">
            <td>
              <div class="user-cell">
                <span class="user-avatar">{{ (u.nickname || u.username).slice(0, 1).toUpperCase() }}</span>
                <div>
                  <strong class="cell-main">{{ u.nickname }}</strong>
                  <span class="cell-sub mono">@{{ u.username }} · #{{ u.id }}</span>
                </div>
              </div>
            </td>
            <td>
              <div class="role-tags">
                <StatusBadge
                  v-for="r in (u.roles.length ? u.roles : [u.role])"
                  :key="r"
                  :tone="r === 'SUPER_ADMIN' ? 'gold' : r === 'PLAYER' ? 'muted' : 'info'"
                >
                  {{ auth.roleLabel(r) }}
                </StatusBadge>
              </div>
            </td>
            <td class="num"><strong class="txt-gold">{{ formatNumber(u.coin) }}</strong></td>
            <td>
              <StatusBadge :tone="u.status === 'BANNED' ? 'danger' : 'win'" dot :title="u.status">
                {{ statusLabel(u.status) }}
              </StatusBadge>
            </td>
            <td>{{ formatTime(u.lastLoginAt) }}</td>
            <td @click.stop>
              <div class="row-actions">
                <button type="button" class="btn mini" @click="openUser(u)">详情</button>
                <button
                  v-if="auth.can('user:write')"
                  type="button"
                  class="btn mini"
                  :class="u.status === 'BANNED' ? 'win' : 'danger'"
                  :disabled="busy"
                  @click="toggleBan(u)"
                >
                  {{ u.status === 'BANNED' ? '解封' : '封禁' }}
                </button>
              </div>
            </td>
          </tr>
        </tbody>
      </table>
    </div>
    <p v-else class="empty">{{ loading ? '正在加载用户列表…' : '没有匹配的用户账号' }}</p>

    <div v-if="userTotal > 0" class="pager tabular">
      <span>显示第 {{ userOffset + 1 }}–{{ Math.min(userTotal, userOffset + USER_PAGE) }} 条，共 {{ userTotal }} 条</span>
      <div class="pager-actions">
        <button type="button" class="btn mini" :disabled="userOffset <= 0" @click="loadUsers(Math.max(0, userOffset - USER_PAGE))">
          上一页
        </button>
        <button type="button" class="btn mini" :disabled="userOffset + USER_PAGE >= userTotal" @click="loadUsers(userOffset + USER_PAGE)">
          下一页
        </button>
      </div>
    </div>

    <WzModal :open="createOpen" title="新增用户账号" max-width="520px" @close="createOpen = false">
      <form class="create-user" @submit.prevent="submitCreate">
        <p class="notice-gold">新账号默认赋予玩家角色并赠送初始蛙币 1,000；如需后台权限请在创建后进入用户详情分配角色。</p>
        <p v-if="createError" class="alert" role="alert">{{ createError }}</p>
        <div class="form-grid">
          <label>
            用户名
            <input v-model="createForm.username" maxlength="32" autocomplete="off" placeholder="3~32 位字母、数字或下划线" />
          </label>
          <label>
            昵称（可选）
            <input v-model="createForm.nickname" maxlength="64" autocomplete="off" placeholder="留空则与用户名相同" />
          </label>
          <label class="wide">
            邮箱（可选，用于密码重置）
            <input v-model="createForm.email" type="email" maxlength="128" autocomplete="off" placeholder="留空则不绑定" />
          </label>
          <label class="wide">
            初始密码
            <input v-model="createForm.password" type="password" maxlength="64" autocomplete="new-password" placeholder="8~64 位，同时包含字母和数字" />
          </label>
        </div>
        <div class="modal-actions">
          <button type="button" class="btn ghost" :disabled="createBusy" @click="createOpen = false">取消</button>
          <button type="submit" class="btn primary" :disabled="createBusy">
            {{ createBusy ? '创建中…' : '创建账号' }}
          </button>
        </div>
      </form>
    </WzModal>
  </section>
</template>

<style scoped>
.toolbar {
  display: flex;
  align-items: center;
  gap: 8px;
  flex-wrap: wrap;
}

.user-cell {
  display: flex;
  align-items: center;
  gap: 10px;
}

.user-avatar {
  width: 30px;
  height: 30px;
  flex: none;
  border-radius: 9px;
  display: grid;
  place-items: center;
  border: 1px solid var(--border-default);
  background: rgba(255, 255, 255, 0.04);
  color: var(--accent-gold-hi);
  font-size: 12px;
  font-weight: 800;
}

.role-tags {
  display: flex;
  flex-wrap: wrap;
  gap: 4px;
}

.create-user {
  display: flex;
  flex-direction: column;
  gap: 14px;
}

.modal-actions {
  display: flex;
  justify-content: flex-end;
  gap: 10px;
  margin-top: 6px;
}
</style>
