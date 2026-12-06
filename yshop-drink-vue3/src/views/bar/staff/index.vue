<template>
  <el-alert
    v-if="listDenied"
    class="mt-16px"
    title="当前账号没有用户管理读取权限（system:user:list）。请用店主（超级管理员）账号操作，或在系统管理-角色管理里为该角色配置用户管理权限。"
    type="warning"
    :closable="false"
    show-icon
  />
  <el-alert v-if="notice" class="mt-16px" :title="notice" :type="noticeType" :closable="false" show-icon />
  <el-alert
    v-if="roleListFailed"
    class="mt-16px"
    title="角色信息读取失败（读取用户角色需要 system:permission:assign-user-role 权限）；角色列与角色筛选暂不可用，停用/启用不受影响。"
    type="warning"
    :closable="false"
    show-icon
  />
  <el-alert
    v-if="overflow"
    class="mt-16px"
    title="账号数量超过 100 个，本页只显示前 100 个；如需完整列表请用系统管理-用户管理。"
    type="info"
    :closable="false"
    show-icon
  />
  <el-card class="mt-16px" shadow="never">
    <div class="flex items-center justify-between mb-12px">
      <div>
        <h2 class="m-0 text-16px">店员账号管理</h2>
        <p class="m-0 text-12px text-[var(--el-text-color-secondary)]">
          这里是管理后台全部登录账号，可用角色筛选店员。停用后该账号立即无法登录管理后台，随时可再启用。
        </p>
      </div>
      <el-button v-hasPermi="['system:user:create']" type="primary" :disabled="busy" @click="openCreate">新建店员</el-button>
    </div>
    <div class="mb-12px flex items-center gap-8px">
      <el-select v-model="roleFilter" placeholder="全部角色" clearable class="!w-200px" aria-label="按角色筛选">
        <el-option v-for="role in roles" :key="role.id" :label="role.name" :value="role.id" />
      </el-select>
      <el-select v-model="statusFilter" placeholder="全部状态" clearable class="!w-160px" aria-label="按状态筛选">
        <el-option label="启用" :value="CommonStatusEnum.ENABLE" />
        <el-option label="停用" :value="CommonStatusEnum.DISABLE" />
      </el-select>
      <span class="text-12px text-[var(--el-text-color-secondary)]">
        共 {{ users.length }} 个账号{{ filteredUsers.length !== users.length ? `，筛选出 ${filteredUsers.length} 个` : '' }}
      </span>
    </div>
    <el-table v-if="loaded" :data="filteredUsers" empty-text="没有符合条件的账号">
      <el-table-column label="登录账号" prop="username" min-width="120" show-overflow-tooltip />
      <el-table-column label="昵称" prop="nickname" min-width="110" show-overflow-tooltip />
      <el-table-column label="手机号" min-width="120">
        <template #default="{ row }">{{ row.mobile || '—' }}</template>
      </el-table-column>
      <el-table-column label="角色" min-width="150">
        <template #default="{ row }">
          <span v-if="userRoleIds[row.id] === null" class="text-12px text-[var(--el-text-color-secondary)]">读取失败</span>
          <span v-else-if="!userRoleIds[row.id]?.length" class="text-12px text-[var(--el-text-color-secondary)]">未分配角色</span>
          <template v-else>
            <el-tag v-for="id in userRoleIds[row.id]" :key="id" size="small" class="mr-4px">{{ roleName(id) }}</el-tag>
          </template>
        </template>
      </el-table-column>
      <el-table-column label="状态" width="100">
        <template #default="{ row }">
          <el-tooltip content="不能停用当前登录的账号" :disabled="row.id !== currentUserId">
            <el-switch
              v-model="row.status"
              :active-value="CommonStatusEnum.ENABLE"
              :inactive-value="CommonStatusEnum.DISABLE"
              :disabled="busy || row.id === currentUserId"
              @change="handleStatusChange(row)"
            />
          </el-tooltip>
        </template>
      </el-table-column>
      <el-table-column label="创建时间" prop="createTime" :formatter="dateFormatter" width="170" />
    </el-table>
    <div v-else class="text-12px text-[var(--el-text-color-secondary)] py-8px">{{ loadingText }}</div>
  </el-card>

  <el-dialog v-model="formOpen" title="新建店员" width="520px" :close-on-click-modal="false">
    <el-form ref="formRef" :model="form" :rules="formRules" label-width="96px">
      <el-form-item label="登录账号" prop="username">
        <el-input v-model="form.username" maxlength="30" placeholder="4-30 位字母或数字，如 xiaowang" />
      </el-form-item>
      <el-form-item label="店员昵称" prop="nickname">
        <el-input v-model="form.nickname" maxlength="30" placeholder="如 小王" />
      </el-form-item>
      <el-form-item label="手机号码" prop="mobile">
        <el-input v-model="form.mobile" maxlength="11" placeholder="选填" />
      </el-form-item>
      <el-form-item label="初始密码" prop="password">
        <el-input
          v-model="form.password"
          type="password"
          show-password
          autocomplete="new-password"
          placeholder="4-16 位；创建后当面交给店员"
        />
      </el-form-item>
      <el-form-item label="权限角色" prop="roleId">
        <el-select v-model="form.roleId" placeholder="选择角色" class="!w-100%">
          <el-option v-for="role in roles" :key="role.id" :label="role.name" :value="role.id" />
        </el-select>
        <p class="m-0 mt-4px text-12px text-[var(--el-text-color-secondary)]">
          店员拥有所选角色的全部权限；需要全权限就选「超级管理员」。创建后请提醒店员尽快修改密码。
        </p>
      </el-form-item>
    </el-form>
    <template #footer>
      <el-button @click="formOpen = false">取消</el-button>
      <el-button type="primary" :loading="busy" @click="submit">确认创建</el-button>
    </template>
  </el-dialog>
</template>

<script setup lang="ts">
// 店主需求（2026-11-11）：工作台创建店员账号（可给全权限角色）、停用/启用店员。
// 方案 B：精简视图全部复用 system:user / system:permission 既有接口，无后端改动；
// 创建 = createUser + assignUserRole 两步提交，任一步失败都如实提示当前状态。
// 口令只在表单内输入与提交，不做任何日志输出。
import { computed, nextTick, onMounted, ref } from 'vue'
import { ElMessageBox } from 'element-plus'
import type { FormRules } from 'element-plus'
import { dateFormatter } from '@/utils/formatTime'
import { CommonStatusEnum } from '@/utils/constants'
import { useUserStore } from '@/store/modules/user'
import * as UserApi from '@/api/system/user'
import * as RoleApi from '@/api/system/role'
import * as PermissionApi from '@/api/system/permission'

defineOptions({ name: 'BarStaff' })

const user = useUserStore()
const currentUserId = computed(() => user.getUser.id)

const roles = ref<RoleApi.RoleVO[]>([])
const users = ref<UserApi.UserVO[]>([])
const userRoleIds = ref<Record<number, number[] | null>>({})
const loaded = ref(false)
const busy = ref(false)
const notice = ref('')
const noticeType = ref<'success' | 'warning' | 'error' | 'info'>('info')
const listDenied = ref(false)
const roleListFailed = ref(false)
const overflow = ref(false)
const loadingText = ref('正在读取账号…')

const roleFilter = ref<number | '' | undefined>(undefined)
const statusFilter = ref<number | '' | undefined>(undefined)

const roleName = (id: number) => roles.value.find((role) => role.id === id)?.name || `角色${id}`
const hasFilterValue = (value: number | '' | undefined) => value !== undefined && value !== null && value !== ''

const filteredUsers = computed(() =>
  users.value.filter((row) => {
    if (hasFilterValue(statusFilter.value) && row.status !== statusFilter.value) return false
    if (hasFilterValue(roleFilter.value)) {
      const ids = userRoleIds.value[row.id]
      if (!Array.isArray(ids) || !ids.includes(roleFilter.value as number)) return false
    }
    return true
  })
)

const loadData = async () => {
  loadingText.value = '正在读取账号…'
  try {
    const [roleList, pageData] = await Promise.all([
      RoleApi.getSimpleRoleList().catch(() => [] as RoleApi.RoleVO[]),
      UserApi.getUserPage({ pageNo: 1, pageSize: 100 })
    ])
    roles.value = roleList
    users.value = pageData.list
    overflow.value = pageData.total > pageData.list.length
    listDenied.value = false
    await loadRolesForUsers()
  } catch (error) {
    const message = String((error as { message?: string })?.message || '')
    if (message.includes('403') || message.includes('没有该操作权限') || message.includes('权限')) {
      listDenied.value = true
    } else {
      notice.value = '账号列表读取失败，请重新进入页面或核对权限。'
      noticeType.value = 'error'
    }
  } finally {
    loaded.value = true
  }
}

const loadRolesForUsers = async () => {
  const entries = await Promise.all(
    users.value.map(async (row) => {
      try {
        return [row.id, (await PermissionApi.getUserRoleList(row.id)) as number[]] as const
      } catch {
        return [row.id, null] as const
      }
    })
  )
  const map: Record<number, number[] | null> = {}
  for (const [id, ids] of entries) map[id] = Array.isArray(ids) ? ids : null
  userRoleIds.value = map
  roleListFailed.value = entries.length > 0 && entries.every(([, ids]) => ids === null)
}

const handleStatusChange = async (row: UserApi.UserVO) => {
  const enabling = row.status === CommonStatusEnum.ENABLE
  const name = row.nickname || row.username
  try {
    await ElMessageBox.confirm(
      enabling
        ? `确认启用「${name}」？启用后该账号可重新登录管理后台，权限与原来一致。`
        : `确认停用「${name}」？停用后该账号立即无法登录管理后台；之后可随时在此启用。`,
      '请核对后确认',
      { type: 'warning' }
    )
  } catch {
    row.status = enabling ? CommonStatusEnum.DISABLE : CommonStatusEnum.ENABLE
    return
  }
  try {
    await UserApi.updateUserStatus(row.id, row.status)
    notice.value = enabling ? `已启用「${name}」。` : `已停用「${name}」，该账号无法登录管理后台。`
    noticeType.value = 'success'
  } catch {
    row.status = enabling ? CommonStatusEnum.DISABLE : CommonStatusEnum.ENABLE
    notice.value = '状态修改失败，请稍后重试。'
    noticeType.value = 'error'
  }
}

const formOpen = ref(false)
const formRef = ref()
const form = ref<{ username: string; nickname: string; mobile: string; password: string; roleId: number | undefined }>({
  username: '',
  nickname: '',
  mobile: '',
  password: '',
  roleId: undefined
})
const formRules: FormRules = {
  username: [
    { required: true, message: '请输入登录账号', trigger: 'blur' },
    { pattern: /^[a-zA-Z0-9]{4,30}$/, message: '登录账号为 4-30 位字母或数字', trigger: 'blur' }
  ],
  nickname: [{ required: true, message: '请输入店员昵称', trigger: 'blur' }],
  mobile: [
    {
      pattern: /^(?:(?:\+|00)86)?1(?:3[\d]|4[5-79]|5[0-35-9]|6[5-7]|7[0-8]|8[\d]|9[189])\d{8}$/,
      message: '请输入正确的手机号码',
      trigger: 'blur'
    }
  ],
  password: [
    { required: true, message: '请输入初始密码', trigger: 'blur' },
    { min: 4, max: 16, message: '密码长度为 4-16 位', trigger: 'blur' }
  ],
  roleId: [{ required: true, message: '请选择权限角色', trigger: 'change' }]
}

const openCreate = () => {
  form.value = { username: '', nickname: '', mobile: '', password: '', roleId: undefined }
  formOpen.value = true
  nextTick(() => formRef.value?.clearValidate())
}

const submit = async () => {
  const valid = await formRef.value?.validate().catch(() => false)
  if (!valid) return
  busy.value = true
  try {
    const payload = {
      username: form.value.username,
      nickname: form.value.nickname,
      mobile: form.value.mobile,
      password: form.value.password,
      status: CommonStatusEnum.ENABLE
    } as unknown as UserApi.UserVO
    const createdId = await UserApi.createUser(payload)
    if (createdId == null) throw new Error('创建接口未返回账号编号')
    try {
      await PermissionApi.assignUserRole({ userId: Number(createdId), roleIds: [form.value.roleId!] })
      notice.value = `店员「${form.value.nickname}」已创建并授权；请把登录账号和初始密码当面交给店员。`
      noticeType.value = 'success'
    } catch {
      notice.value = `账号「${form.value.username}」已创建，但角色授权失败。请让有权限的账号在系统管理-用户管理里为它分配角色后再使用。`
      noticeType.value = 'warning'
    }
    formOpen.value = false
    await loadData()
  } catch (error) {
    const message = String((error as { message?: string })?.message || '')
    notice.value = message.includes('403') || message.includes('没有该操作权限')
      ? '创建失败：当前账号没有用户创建权限（system:user:create）。请用店主（超级管理员）账号操作。'
      : '创建失败，请核对账号是否已被占用、密码是否为 4-16 位后重试。'
    noticeType.value = 'error'
  } finally {
    busy.value = false
  }
}

onMounted(loadData)
</script>
