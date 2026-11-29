<script setup lang="ts">
import { computed, nextTick, ref } from 'vue'
import { useRoute, useRouter } from 'vue-router'
import { authApi } from '../../api/auth'
import ReleaseInfo from '../../components/common/ReleaseInfo.vue'
import FormField from '../../components/common/FormField.vue'
import { useSessionStore } from '../../stores/session'
import { useFormFeedback } from '../../composables/useFormFeedback'
import { useNotice } from '../../composables/useNotice'
import { clearListStates } from '../../composables/useListState'

const route = useRoute()
const router = useRouter()
const session = useSessionStore()
const { notify } = useNotice()
const { pending, failure, fields, submit } = useFormFeedback()
const rememberedAccountKey = 'prdmanage.rememberedAccount'
const rememberedAccount = readRememberedAccount()
const rememberPassword = ref(!!rememberedAccount)
const showPasswordManagerHint = ref(false)
const currentPassword = ref('')
const password = ref('')
const confirmation = ref('')
const mode = computed(() => route.meta.authMode === 'password' ? 'password' : 'login')

function readRememberedAccount() {
  try {
    return localStorage.getItem(rememberedAccountKey) ?? ''
  } catch {
    return ''
  }
}

function saveRememberedAccount(account?: string) {
  try {
    if (account) localStorage.setItem(rememberedAccountKey, account)
    else localStorage.removeItem(rememberedAccountKey)
  } catch {
    // Storage restrictions must not prevent login.
  }
}

function changeRememberPassword(event: Event) {
  rememberPassword.value = (event.target as HTMLInputElement).checked
  showPasswordManagerHint.value = !rememberPassword.value
  if (!rememberPassword.value) saveRememberedAccount()
}

function submitForm(event: SubmitEvent) {
  const form = event.currentTarget as HTMLFormElement
  const values = new FormData(form)
  const account = String(values.get('username') ?? '').trim()
  const loginPassword = form.elements.namedItem('password') as HTMLInputElement
  return submit(async () => {
    const next = typeof route.query.next === 'string' ? route.query.next : '/'
    const remember = rememberPassword.value
    session.establish(await authApi.login(account, String(values.get('password') ?? '')))
    saveRememberedAccount(remember ? account : undefined)
    const target = next.startsWith('/') && !next.startsWith('//') ? router.resolve(next) : router.resolve('/')
    await router.replace(target.meta.public ? '/' : target.fullPath)
    // Leave the submitted form intact until navigation removes it.
    await nextTick()
    loginPassword.value = ''
  })
}

function validatePassword() {
  if (password.value !== confirmation.value) {
    fields.value.confirmation = '两次输入的新密码不一致'
    return false
  }
  if (password.value.length < 8 || new TextEncoder().encode(password.value).length > 72) {
    fields.value.newPassword = '密码至少 8 个字符，UTF-8 编码最长 72 字节'
    return false
  }
  return true
}
function changePassword() {
  return submit(async () => {
    if (!validatePassword()) return
    await authApi.changePassword(currentPassword.value, password.value)
    session.clear()
    clearListStates()
    notify('密码已更新，请重新登录')
    password.value = ''
    currentPassword.value = ''
    confirmation.value = ''
    await router.replace({ name: 'login' })
  })
}
</script>

<template>
  <main v-if="mode !== 'password'" class="auth-shell">
    <section class="auth-card surface">
      <div class="auth-brand"><span class="brand-mark" aria-hidden="true">P</span>项目协作台 <ReleaseInfo /></div>
      <h1>登录</h1>
      <form class="auth-form" method="post" @submit.prevent="submitForm">
        <FormField v-slot="{ id, descriptionId }" label="登录账号" :error="fields.userNo" required>
          <input :id="id" name="username" :defaultValue="rememberedAccount"
            :autocomplete="rememberPassword ? 'username' : 'off'" required maxlength="64" :aria-describedby="descriptionId" />
        </FormField>
        <FormField v-slot="{ id, descriptionId }" label="密码" :error="fields.password" required>
          <input :id="id" name="password" type="password" :autocomplete="rememberPassword ? 'current-password' : 'off'"
            required maxlength="72" :aria-describedby="descriptionId" />
        </FormField>
        <label class="form-check">
          <input type="checkbox" :checked="rememberPassword" :disabled="pending" @change="changeRememberPassword" />
          记住密码
        </label>
        <p v-if="showPasswordManagerHint" class="muted auth-password-hint">已保存的密码可在浏览器密码管理器中移除。</p>
        <p v-if="failure" class="inline-error" role="alert">{{ failure }}</p>
        <button class="button primary auth-submit" type="submit" :disabled="pending">{{ pending ? '正在提交…' : '登录' }}</button>
      </form>
    </section>
  </main>
  <section v-else class="password-view">
    <form class="surface edit-surface password-form" @submit.prevent="changePassword">
      <div class="form-grid">
        <FormField v-slot="{ id, descriptionId }" label="当前密码" :error="fields.currentPassword" required wide>
          <input :id="id" v-model="currentPassword" type="password" autocomplete="current-password" required maxlength="72"
            :aria-describedby="descriptionId" />
        </FormField>
        <FormField v-slot="{ id, descriptionId }" label="新密码" :error="fields.newPassword" required>
          <input :id="id" v-model="password" type="password" autocomplete="new-password" required maxlength="72" :aria-describedby="descriptionId" />
        </FormField>
        <FormField v-slot="{ id, descriptionId }" label="确认新密码" :error="fields.confirmation" required>
          <input :id="id" v-model="confirmation" type="password" autocomplete="new-password" required maxlength="72" :aria-describedby="descriptionId" />
        </FormField>
      </div>
      <p v-if="failure" class="inline-error" role="alert">{{ failure }}</p>
      <footer class="form-actions">
        <RouterLink class="button" to="/">取消</RouterLink>
        <button class="button primary" type="submit" :disabled="pending">保存</button>
      </footer>
    </form>
  </section>
</template>

<style scoped>
.auth-password-hint { margin: 0; font-size: 12px; }
</style>
