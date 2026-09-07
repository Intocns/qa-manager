<script setup lang="ts">
import { Check, Copy, Edit3, KeyRound, Send, ShieldCheck, Trash2, UserPlus } from '@lucide/vue'
import AppDialog from '~/components/base/AppDialog.vue'
import DeleteConfirmModal from '~/components/base/DeleteConfirmModal.vue'
import AppSelect from '~/components/base/AppSelect.vue'
import { useSelectOptions } from '~/composables/useSelectOptions'
import MemberModal from '~/components/feature/MemberModal.vue'
import TeamsTestResultModal from '~/components/feature/TeamsTestResultModal.vue'
import type { AccountRole, Member, QaItem, TeamsTestResult } from '~/types/api'

/** 팀원 관리 표 (관리자 전용). 예전 관리 페이지의 팀원 탭. */
const membersApi = useMembers()
const qaApi = useQa()
const auth = useAuthStore()
const { t } = useI18n()
const { accountRole: accountRoleOptions } = useSelectOptions()
const { confirmDialog, alertDialog } = useAppDialog()

const members = ref<Member[]>([])
const qas = ref<QaItem[]>([])
const loading = ref(true)

const memberModalOpen = ref(false)
const memberModalMode = ref<'create' | 'edit'>('create')
const editTarget = ref<Member | null>(null)
const deleteOpen = ref(false)
const deleteTarget = ref<Member | null>(null)

const teamsTestOpen = ref(false)
const teamsTestLoading = ref(false)
const teamsTestResult = ref<TeamsTestResult | null>(null)
const teamsTestTarget = ref<Member | null>(null)

// 비밀번호 초기화 결과(임시 비밀번호) — 응답에 한 번만 실리므로 닫기 전까지만 보여 준다.
const tempPasswordOpen = ref(false)
const tempPassword = ref('')
const tempPasswordTarget = ref<Member | null>(null)
const tempPasswordCopied = ref(false)

async function load() {
  loading.value = true
  try {
    const [m, q] = await Promise.all([membersApi.list(), qaApi.list()])
    members.value = m
    qas.value = q
  } finally {
    loading.value = false
  }
}
if (import.meta.client) onMounted(load)

function memberAssignedCount(memberId: number) {
  return qas.value.filter((q) => q.assignee1?.id === memberId || q.assignee2?.id === memberId).length
}

async function runTeamsTest(m: Member) {
  teamsTestTarget.value = m
  teamsTestResult.value = null
  teamsTestLoading.value = true
  teamsTestOpen.value = true
  try {
    teamsTestResult.value = await membersApi.teamsTest(m.id)
  } catch (e: unknown) {
    teamsTestResult.value = {
      success: false,
      errorMessage: e instanceof Error ? e.message : t('admin.teams.requestFailed'),
      configOk: false,
      notifyEnabled: false,
      aadMapped: false,
      chatOk: false,
      sent: false,
    }
  } finally {
    teamsTestLoading.value = false
  }
}

function openCreate() {
  editTarget.value = null
  memberModalMode.value = 'create'
  memberModalOpen.value = true
}
function openEdit(m: Member) {
  editTarget.value = m
  memberModalMode.value = 'edit'
  memberModalOpen.value = true
}
function onCreated(m: Member) {
  members.value.push(m)
}
function onUpdated(m: Member) {
  members.value = members.value.map((x) => (x.id === m.id ? m : x))
}
function openDelete(m: Member) {
  if (m.id === auth.user?.id) {
    void alertDialog({ message: t('admin.members.cannotDeleteSelf') })
    return
  }
  deleteTarget.value = m
  deleteOpen.value = true
}
async function confirmDelete() {
  if (!deleteTarget.value) return
  await membersApi.remove(deleteTarget.value.id)
  members.value = members.value.filter((x) => x.id !== deleteTarget.value!.id)
  deleteOpen.value = false
  deleteTarget.value = null
}
async function resetPassword(m: Member) {
  if (!(await confirmDialog({ message: t('admin.members.resetPasswordConfirm', { name: m.name, username: m.username }), danger: true }))) return
  try {
    const res = await membersApi.resetPassword(m.id)
    tempPasswordTarget.value = m
    tempPassword.value = res.temporaryPassword
    tempPasswordCopied.value = false
    tempPasswordOpen.value = true
  } catch (e: any) {
    await alertDialog({ message: e?.data?.message ?? (e instanceof Error ? e.message : t('admin.members.resetPasswordFailed')), danger: true })
  }
}
function closeTempPassword() {
  tempPasswordOpen.value = false
  tempPassword.value = ''
  tempPasswordTarget.value = null
}
async function copyTempPassword() {
  try {
    await navigator.clipboard.writeText(tempPassword.value)
    tempPasswordCopied.value = true
  } catch {
    // 클립보드 API 를 못 쓰는 웹뷰 — 값은 select-all 이라 드래그로 복사할 수 있다.
  }
}
/** 계정 권한(ADMIN/MEMBER) 변경. 실패/취소 시 select 를 원래 값으로 되돌린다. */
/** 셀렉트는 m.accountRole 에 묶여 있어(controlled) 취소/실패 시 따로 되돌릴 것이 없다 */
async function onAccountRoleChange(m: Member, next: AccountRole) {
  const prev = m.accountRole ?? 'MEMBER'
  if (next === prev) return
  const roleLabel = t(`common.accountRole.${next.toLowerCase()}`)
  if (!(await confirmDialog({ message: t('admin.members.accountRole.confirm', { name: m.name, role: roleLabel }) }))) return
  try {
    const updated = await membersApi.updateAccountRole(m.id, next)
    members.value = members.value.map((x) => (x.id === m.id ? updated : x))
  } catch (err: any) {
    await alertDialog({ message: err?.data?.message ?? t('admin.members.accountRole.failed'), danger: true })
  }
}

const actionBtn = 'flex h-8 w-8 items-center justify-center rounded-lg text-slate-500 transition-colors dark:text-slate-400'
</script>

<template>
  <div>
    <div class="mb-3 flex items-center justify-end">
      <button
        type="button"
        class="inline-flex items-center gap-1.5 whitespace-nowrap rounded-lg bg-emerald-600 px-3 py-2 text-sm font-medium text-white hover:bg-emerald-700"
        @click="openCreate"
      >
        <UserPlus class="h-4 w-4" />
        {{ $t('admin.members.addMember') }}
      </button>
    </div>

    <div class="overflow-hidden rounded-xl border border-slate-200 bg-white dark:border-slate-800 dark:bg-slate-900">
      <div class="overflow-x-auto">
        <table v-if="loading" class="w-full">
          <thead class="border-b border-slate-200 bg-slate-50 dark:border-slate-800 dark:bg-slate-800/50">
            <tr>
              <th v-for="i in 5" :key="i" class="px-4 py-3"><div class="h-3 w-16 animate-pulse rounded bg-slate-200 dark:bg-slate-800" /></th>
            </tr>
          </thead>
          <tbody class="divide-y divide-slate-100 dark:divide-slate-800">
            <tr v-for="r in 4" :key="r">
              <td v-for="c in 5" :key="c" class="px-4 py-4"><div class="h-4 animate-pulse rounded bg-slate-100 dark:bg-slate-800/60" :style="{ width: `${40 + ((r * c) % 5) * 15}%` }" /></td>
            </tr>
          </tbody>
        </table>
        <table v-else class="w-full text-left text-sm">
          <thead class="border-b border-slate-200 bg-slate-50 dark:border-slate-800 dark:bg-slate-800/50">
            <tr>
              <th class="w-12 whitespace-nowrap px-4 py-3 text-xs font-semibold text-slate-500 dark:text-slate-400">#</th>
              <th class="whitespace-nowrap px-4 py-3 text-xs font-semibold text-slate-500 dark:text-slate-400">{{ $t('admin.members.fields.name') }}</th>
              <th class="w-32 whitespace-nowrap px-4 py-3 text-xs font-semibold text-slate-500 dark:text-slate-400">{{ $t('admin.members.fields.username') }}</th>
              <th class="w-40 whitespace-nowrap px-4 py-3 text-xs font-semibold text-slate-500 dark:text-slate-400">{{ $t('admin.members.fields.role') }}</th>
              <th class="w-32 whitespace-nowrap px-4 py-3 text-xs font-semibold text-slate-500 dark:text-slate-400">{{ $t('admin.members.accountRole.header') }}</th>
              <th class="w-24 whitespace-nowrap px-4 py-3 text-xs font-semibold text-slate-500 dark:text-slate-400">{{ $t('admin.members.assignedHeader') }}</th>
              <th class="w-40 whitespace-nowrap px-4 py-3 text-xs font-semibold text-slate-500 dark:text-slate-400">{{ $t('admin.table.actions') }}</th>
            </tr>
          </thead>
          <tbody class="divide-y divide-slate-100 dark:divide-slate-800">
            <tr v-for="(m, index) in members" :key="m.id" class="transition-colors hover:bg-slate-50 dark:hover:bg-slate-800/60">
              <td class="px-4 py-3 text-slate-400 dark:text-slate-500">{{ index + 1 }}</td>
              <td class="px-4 py-3">
                <div class="flex items-center gap-3">
                  <img v-if="m.avatarUrl" :src="m.avatarUrl" :alt="m.name" class="h-8 w-8 rounded-full bg-slate-100 object-cover dark:bg-slate-800" />
                  <div v-else class="flex h-8 w-8 items-center justify-center rounded-full bg-emerald-100 text-sm font-medium text-emerald-600 dark:bg-emerald-500/20 dark:text-emerald-400">{{ m.name.charAt(0) }}</div>
                  <span class="whitespace-nowrap font-medium text-slate-800 dark:text-slate-100">{{ m.name }}</span>
                </div>
              </td>
              <td class="whitespace-nowrap px-4 py-3 text-xs text-slate-500 dark:text-slate-400">{{ m.username }}</td>
              <td class="whitespace-nowrap px-4 py-3 text-slate-600 dark:text-slate-300">{{ m.role ?? '-' }}</td>
              <td class="px-4 py-3">
                <!-- 자기 자신의 권한은 변경 불가(잠금 방지) — 배지로만 표시 -->
                <span
                  v-if="m.id === auth.user?.id"
                  :class="[
                    'inline-flex items-center gap-1 rounded-full px-2.5 py-1 text-xs font-medium',
                    (m.accountRole ?? 'MEMBER') === 'ADMIN'
                      ? 'bg-emerald-50 text-emerald-600 dark:bg-emerald-500/10 dark:text-emerald-400'
                      : 'bg-slate-100 text-slate-600 dark:bg-slate-800 dark:text-slate-300',
                  ]"
                  :title="$t('admin.members.accountRole.selfLocked')"
                >
                  <ShieldCheck v-if="(m.accountRole ?? 'MEMBER') === 'ADMIN'" class="h-3 w-3" />
                  {{ $t(`common.accountRole.${(m.accountRole ?? 'MEMBER').toLowerCase()}`) }}
                </span>
                <AppSelect
                  v-else
                  class="inline-block"
                  size="xs"
                  :model-value="m.accountRole ?? 'MEMBER'"
                  :options="accountRoleOptions"
                  @update:model-value="(v) => onAccountRoleChange(m, v)"
                />
              </td>
              <td class="px-4 py-3">
                <span class="whitespace-nowrap rounded-full bg-slate-100 px-2 py-1 text-xs font-medium text-slate-600 dark:bg-slate-800 dark:text-slate-300">
                  {{ $t('admin.members.assignedCount', memberAssignedCount(m.id)) }}
                </span>
              </td>
              <td class="px-4 py-3">
                <div class="flex items-center gap-2">
                  <button type="button" :class="[actionBtn, 'hover:bg-sky-50 hover:text-sky-500 dark:hover:bg-sky-500/10 dark:hover:text-sky-400']" :title="$t('admin.teams.testTitle')" @click="runTeamsTest(m)">
                    <Send class="h-4 w-4" />
                  </button>
                  <button type="button" :class="[actionBtn, 'hover:bg-amber-50 hover:text-amber-500 dark:hover:bg-amber-500/10 dark:hover:text-amber-400']" :title="$t('admin.members.resetPasswordTooltip')" @click="resetPassword(m)">
                    <KeyRound class="h-4 w-4" />
                  </button>
                  <button type="button" :class="[actionBtn, 'hover:bg-emerald-50 hover:text-emerald-500 dark:hover:bg-emerald-500/10 dark:hover:text-emerald-400']" :title="$t('common.actions.edit')" @click="openEdit(m)">
                    <Edit3 class="h-4 w-4" />
                  </button>
                  <button type="button" :class="[actionBtn, 'hover:bg-red-50 hover:text-red-500 dark:hover:bg-red-500/10 dark:hover:text-red-400']" :title="$t('common.actions.delete')" @click="openDelete(m)">
                    <Trash2 class="h-4 w-4" />
                  </button>
                </div>
              </td>
            </tr>
            <tr v-if="members.length === 0">
              <td colspan="7" class="px-4 py-8 text-center text-sm text-slate-400 dark:text-slate-500">{{ $t('admin.members.empty') }}</td>
            </tr>
          </tbody>
        </table>
      </div>
    </div>

    <MemberModal
      :open="memberModalOpen"
      :mode="memberModalMode"
      :member="editTarget"
      @close="memberModalOpen = false"
      @created="onCreated"
      @updated="onUpdated"
    />
    <DeleteConfirmModal
      :open="deleteOpen"
      :title="deleteTarget ? $t('admin.members.deleteTitle', { name: deleteTarget.name }) : undefined"
      :message="$t('admin.members.deleteMessage')"
      @confirm="confirmDelete"
      @cancel="deleteOpen = false; deleteTarget = null"
    />
    <TeamsTestResultModal
      :open="teamsTestOpen"
      :loading="teamsTestLoading"
      :result="teamsTestResult"
      :member-name="teamsTestTarget?.name"
      @close="teamsTestOpen = false"
    />
    <AppDialog :open="tempPasswordOpen" :title="$t('admin.members.tempPassword.title')" max-width="max-w-md" @close="closeTempPassword">
      <p class="text-sm text-slate-700 dark:text-slate-200">{{ $t('admin.members.tempPassword.message', { name: tempPasswordTarget?.name ?? '' }) }}</p>
      <div class="mt-3 flex items-center gap-2">
        <code class="flex-1 select-all rounded-lg border border-slate-200 bg-slate-50 px-3 py-2 font-mono text-base tracking-wider text-slate-800 dark:border-slate-700 dark:bg-slate-800 dark:text-slate-100">{{ tempPassword }}</code>
        <button
          type="button"
          class="inline-flex items-center gap-1 rounded-lg border border-slate-200 bg-white px-3 py-2 text-xs font-medium text-slate-700 hover:bg-slate-50 dark:border-slate-700 dark:bg-slate-900 dark:text-slate-200 dark:hover:bg-slate-800"
          @click="copyTempPassword"
        >
          <Check v-if="tempPasswordCopied" class="h-3.5 w-3.5 text-emerald-500" />
          <Copy v-else class="h-3.5 w-3.5" />
          {{ tempPasswordCopied ? $t('admin.members.tempPassword.copied') : $t('admin.members.tempPassword.copy') }}
        </button>
      </div>
      <p class="mt-2 text-xs text-slate-400 dark:text-slate-500">{{ $t('admin.members.tempPassword.hint') }}</p>
      <template #footer>
        <button
          type="button"
          class="rounded-lg bg-slate-800 px-4 py-2 text-sm font-medium text-white hover:bg-slate-900 dark:bg-slate-700 dark:hover:bg-slate-600"
          @click="closeTempPassword"
        >{{ $t('common.actions.close') }}</button>
      </template>
    </AppDialog>
  </div>
</template>
