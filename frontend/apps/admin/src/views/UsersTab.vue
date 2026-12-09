<script setup lang="ts">
import { onMounted, reactive, ref } from 'vue'
import { api, type RoleOption, type SysUser, type UserDetail, type UserPage } from '../api'
import { can, roleLabel } from '../composables/useAdminSession'
import { notify } from '../composables/useToast'
import { formatTime } from '../utils/format'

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

async function loadUsers(offset = 0) {
  const params = new URLSearchParams({ limit: String(USER_PAGE), offset: String(offset) })
  if (query.keyword.trim()) params.set('keyword', query.keyword.trim())
  if (query.role) params.set('role', query.role)
  if (query.status) params.set('status', query.status)
  try {
    const page = await api<UserPage>(`/api/sys/users?${params.toString()}`)
    users.value = page.items
    userTotal.value = page.total
    userOffset.value = offset
  } catch (e) {
    notify(e instanceof Error ? e.message : String(e), 'error')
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
      <h3>用户列表</h3>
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
            <td>{{ u.coin }}</td>
            <td>
              <span class="tag" :class="u.status === 'BANNED' ? 'danger' : ''">{{ u.status }}</span>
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
    <p v-else class="empty">没有匹配的用户</p>

    <div class="pager tabular">
      <button type="button" class="btn mini" :disabled="userOffset <= 0" @click="loadUsers(Math.max(0, userOffset - USER_PAGE))">
        上一页
      </button>
      <span>{{ userOffset + 1 }}–{{ Math.min(userTotal, userOffset + USER_PAGE) }} / {{ userTotal }}</span>
      <button type="button" class="btn mini" :disabled="userOffset + USER_PAGE >= userTotal" @click="loadUsers(userOffset + USER_PAGE)">
        下一页
      </button>
    </div>
  </section>
</template>
