<script setup lang="ts">
import { onMounted, reactive, ref } from 'vue'
import { WzButton, WzModal } from '@wz/ui'
import { api, type RoleOption, type SysUser, type UserDetail, type UserPage } from '../api'
import { can, roleLabel } from '../composables/useAdminSession'
import { notify } from '../composables/useToast'
import { formatNumber, formatTime, statusLabel } from '../utils/format'

defineProps<{
  roleOptions: RoleOption[]
}>()

const emit = defineEmits<{
  selectUser: [detail: UserDetail]
}>()

const users = ref<SysUser[]>([])
const userTotal = ref(0)
const userOffset = ref(0)
const USER_PAGE = 12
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
    notify(`账号 ${username} 已创建（玩家角色，初始蛙币 1000）`)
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
    notify(e instanceof Error ? e.message : String(e), 'error')
  } finally {
    loading.value = false
  }
}

async function openUser(user: SysUser) {
  try {
    const detail = await api<UserDetail>(`/api/sys/users/${user.id}`)
    emit('selectUser', detail)
  } catch (e) {
    notify(e instanceof Error ? e.message : String(e), 'error')
  }
}

async function toggleBan(user: SysUser) {
  const ban = user.status !== 'BANNED'
  if (ban && !window.confirm(`确认封禁 ${user.nickname}（${user.username}）？封禁后无法登录与进桌。`)) {
    return
  }
  busy.value = true
  try {
    await api(`/api/sys/users/${user.id}/status?status=${ban ? 'BANNED' : 'ACTIVE'}`, { method: 'POST' })
    notify(ban ? '已封禁该账号' : '已解封该账号')
    await loadUsers(userOffset.value)
  } catch (e) {
    notify(e instanceof Error ? e.message : String(e), 'error')
  } finally {
    busy.value = false
  }
}

defineExpose({ reload: () => loadUsers(userOffset.value) })

onMounted(() => loadUsers(0))
</script>

<template>
  <section class="card">
    <header class="card-head">
      <div class="head-title">
        <h3>用户列表</h3>
        <WzButton v-if="can('user:write')" variant="primary" size="sm" @click="openCreate">新增用户</WzButton>
      </div>
      <div class="filters">
        <input v-model="query.keyword" placeholder="搜索昵称 / 用户名 / 邮箱" @keyup.enter="loadUsers(0)" />
        <select v-model="query.role" @change="loadUsers(0)">
          <option value="">全部角色</option>
          <option v-for="r in roleOptions" :key="r.code" :value="r.code">{{ r.name }}</option>
        </select>
        <select v-model="query.status" @change="loadUsers(0)">
          <option value="">全部状态</option>
          <option value="ACTIVE">正常</option>
          <option value="BANNED">已封禁</option>
        </select>
        <button type="button" class="btn primary" @click="loadUsers(0)">查询</button>
      </div>
    </header>

    <div v-if="users.length" class="table-wrap">
      <table class="tabular">
        <thead>
          <tr><th>用户</th><th>角色</th><th>蛙币</th><th>状态</th><th>最近登录</th><th>操作</th></tr>
        </thead>
        <tbody>
          <tr v-for="u in users" :key="u.id" class="clickable" @click="openUser(u)">
            <td>
              <strong>{{ u.nickname }}</strong>
              <small class="tip">@{{ u.username }} · #{{ u.id }}</small>
            </td>
            <td>
              <span v-for="r in (u.roles.length ? u.roles : [u.role])" :key="r" class="tag muted">
                {{ roleLabel(r) }}
              </span>
            </td>
            <td>{{ formatNumber(u.coin) }}</td>
            <td>
              <span class="tag" :class="u.status === 'BANNED' ? 'danger' : ''" :title="u.status">{{ statusLabel(u.status) }}</span>
            </td>
            <td>{{ formatTime(u.lastLoginAt) }}</td>
            <td @click.stop>
              <button
                v-if="can('user:write')"
                type="button"
                class="btn mini"
                :class="u.status === 'BANNED' ? 'primary' : 'danger'"
                :disabled="busy"
                @click="toggleBan(u)"
              >
                {{ u.status === 'BANNED' ? '解封' : '封禁' }}
              </button>
            </td>
          </tr>
        </tbody>
      </table>
    </div>
    <p v-else class="empty">{{ loading ? '正在加载用户…' : '没有匹配的用户' }}</p>

    <div v-if="userTotal > 0" class="pager tabular">
      <button type="button" class="btn mini" :disabled="userOffset <= 0" @click="loadUsers(Math.max(0, userOffset - USER_PAGE))">
        上一页
      </button>
      <span>{{ userOffset + 1 }}–{{ Math.min(userTotal, userOffset + USER_PAGE) }} / {{ userTotal }}</span>
      <button type="button" class="btn mini" :disabled="userOffset + USER_PAGE >= userTotal" @click="loadUsers(userOffset + USER_PAGE)">
        下一页
      </button>
    </div>

    <WzModal :open="createOpen" title="新增用户" max-width="520px" @close="createOpen = false">
      <form class="create-user" @submit.prevent="submitCreate">
        <p class="tip">新账号固定为玩家角色，初始蛙币 1000；角色可在用户详情中另行调整。</p>
        <p v-if="createError" class="alert" role="alert">{{ createError }}</p>
        <div class="form-grid">
          <label>
            <span>用户名</span>
            <input v-model="createForm.username" maxlength="32" autocomplete="off" placeholder="3~32 位字母、数字或下划线" />
          </label>
          <label>
            <span>昵称（可选）</span>
            <input v-model="createForm.nickname" maxlength="64" autocomplete="off" placeholder="留空则与用户名相同" />
          </label>
          <label class="wide">
            <span>邮箱（可选，用于找回密码）</span>
            <input v-model="createForm.email" type="email" maxlength="128" autocomplete="off" placeholder="留空则不绑定" />
          </label>
          <label class="wide">
            <span>初始密码</span>
            <input v-model="createForm.password" type="password" maxlength="64" autocomplete="new-password" placeholder="8~64 位，需同时含字母和数字" />
          </label>
        </div>
        <div class="modal-actions">
          <WzButton variant="ghost" :disabled="createBusy" @click="createOpen = false">取消</WzButton>
          <WzButton variant="primary" type="submit" :loading="createBusy" :disabled="createBusy">创建</WzButton>
        </div>
      </form>
    </WzModal>
  </section>
</template>

<style scoped>
.head-title {
  display: flex;
  align-items: center;
  gap: 12px;
}

.create-user .tip {
  margin-bottom: 14px;
}

.create-user .form-grid label.wide {
  grid-column: 1 / -1;
}

.create-user .modal-actions {
  display: flex;
  justify-content: flex-end;
  gap: 10px;
  margin-top: 18px;
}

.create-user .alert {
  margin: 0 0 12px;
}
</style>
