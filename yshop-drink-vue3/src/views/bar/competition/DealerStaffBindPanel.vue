<template>
  <section aria-label="工作人员绑定管理">
    <el-alert v-if="!hasPermission('bar:staffbind:write')" title="员工绑定的读取和写入需要店主授予「员工绑定」权限，请配置后再操作。" type="info" :closable="false" show-icon />
    <template v-else>
      <el-alert title="绑定用于校验工作人员/店员身份：工作人员提交名次、在岗判断均按启用中的绑定实时校验。录入前请确认会员与员工账号真实存在。" type="info" :closable="false" show-icon />
      <el-alert v-if="!canPickMember" title="选择会员需要酒馆资产查询权限，请店主配置后操作。" type="warning" :closable="false" show-icon />
      <el-button class="mt-12px" :loading="loading" :disabled="busy || !shopId" @click="loadAll">刷新绑定列表</el-button>
      <p v-if="loadError" role="alert">{{ loadError }}</p>

      <el-table v-if="ready" class="mt-12px" :data="bindings" empty-text="暂无员工绑定">
        <el-table-column label="会员ID"><template #default="{ row }">{{ row.userId }}</template></el-table-column>
        <el-table-column label="员工账号ID"><template #default="{ row }">{{ row.adminUserId }}</template></el-table-column>
        <el-table-column label="角色"><template #default="{ row }">{{ roleLabels[row.roleType] || row.roleType }}</template></el-table-column>
        <el-table-column label="状态"><template #default="{ row }">{{ row.status === 0 ? '启用' : '停用' }}</template></el-table-column>
        <el-table-column label="创建时间"><template #default="{ row }">{{ formatBarDateTime(row.createTime) }}</template></el-table-column>
        <el-table-column label="操作">
          <template #default="{ row }">
            <el-button type="warning" link :disabled="busy || !hasPermission('bar:staffbind:write')" @click="removeBind(row)">删除</el-button>
          </template>
        </el-table-column>
      </el-table>

      <h3>录入/换绑</h3>
      <p>同一会员同一角色已有绑定时会覆盖换绑（更新员工账号与状态）。删除后实时失效。</p>
      <el-form label-width="110px" class="bind-form" @submit.prevent="saveBind">
        <el-form-item label="会员">
          <MemberPicker v-model="member" :shop-id="shopId" :disabled="busy || !canPickMember" />
        </el-form-item>
        <el-form-item label="员工账号ID">
          <el-input-number v-model="bindForm.adminUserId" :min="1" :max="999999999" :precision="0" :disabled="busy" />
          <small>系统「用户管理」里的账号编号，须存在且启用。</small>
        </el-form-item>
        <el-form-item label="角色">
          <el-select v-model="bindForm.roleType" :disabled="busy">
            <el-option label="工作人员" value="DEALER" />
            <el-option label="店员" value="STAFF" />
          </el-select>
        </el-form-item>
        <el-form-item label="状态">
          <el-select v-model="bindForm.status" :disabled="busy">
            <el-option label="启用" :value="0" />
            <el-option label="停用" :value="1" />
          </el-select>
        </el-form-item>
        <el-form-item>
          <el-button type="primary" native-type="submit" :disabled="busy || !shopId || !canPickMember || !hasPermission('bar:staffbind:write')">确认保存绑定</el-button>
        </el-form-item>
      </el-form>
    </template>
  </section>
</template>

<script setup lang="ts">
import { computed, onMounted, reactive, ref, watch } from 'vue'
import { ElMessage, ElMessageBox } from 'element-plus'
import MemberPicker from '../members/MemberPicker.vue'
import { useBarContext } from '../useBarContext'
import { formatBarDateTime } from '../format'
import * as membersApi from '@/api/bar/members'
import * as api from '@/api/bar/dealer'

const { shopId, hasPermission, loadContext } = useBarContext()

const roleLabels: Record<string, string> = { DEALER: '工作人员', STAFF: '店员' }

const loading = ref(false), busy = ref(false), ready = ref(false), loadError = ref('')
const bindings = ref<api.DealerStaffBinding[]>([])
const member = ref<membersApi.BarMember | null>(null)
const bindForm = reactive({ adminUserId: undefined as number | undefined, roleType: 'DEALER' as 'DEALER' | 'STAFF', status: 0 })
// 会员搜索接口后端要求资产查询权限，缺权限时选择器禁用
const canPickMember = computed(() => hasPermission('bar:asset:read'))

function resetForms() {
  member.value = null
  Object.assign(bindForm, { adminUserId: undefined, roleType: 'DEALER', status: 0 })
}

let loadVersion = 0
async function loadAll() {
  const shop = shopId.value, version = ++loadVersion
  ready.value = false
  bindings.value = []
  loadError.value = ''
  if (!shop) return
  loading.value = true
  try {
    const data = await api.listStaffBinds(shop)
    if (version !== loadVersion || shop !== shopId.value) return
    if (!Array.isArray(data) || !data.every(x => x?.shopId === shop)) throw Error()
    bindings.value = data
    ready.value = true
  } catch {
    if (version === loadVersion && shop === shopId.value) loadError.value = '绑定列表读取失败或无权限，请核对后重试。'
  } finally {
    if (version === loadVersion) loading.value = false
  }
}

async function saveBind() {
  const shop = shopId.value, picked = member.value, adminUserId = bindForm.adminUserId
  if (!shop || !picked) { ElMessage.warning('请先选择真实会员'); return }
  if (!Number.isInteger(adminUserId) || (adminUserId ?? 0) < 1 || !roleLabels[bindForm.roleType]) {
    ElMessage.warning('请填写有效的员工账号编号并选择角色'); return
  }
  if (busy.value) return
  busy.value = true
  const statusText = bindForm.status === 0 ? '启用' : '停用'
  try {
    await ElMessageBox.confirm(
      `确认保存绑定：会员ID ${picked.id}（${picked.nickname}）↔ 员工账号 ${adminUserId}，角色「${roleLabels[bindForm.roleType]}」、${statusText}？同会员同角色已有绑定会覆盖换绑。`,
      '请核对后确认', { type: 'warning' })
    if (shop !== shopId.value) return
    await api.upsertStaffBind({ shopId: shop, userId: picked.id, adminUserId: adminUserId!, roleType: bindForm.roleType, status: bindForm.status })
    ElMessage.success('绑定已保存')
    await loadAll()
  } catch (e) {
    if (e !== 'cancel' && e !== 'close') ElMessage.error('保存失败或无权限，请核对会员与员工账号后重试。')
  } finally {
    busy.value = false
  }
}

async function removeBind(row: api.DealerStaffBinding) {
  const shop = shopId.value
  if (!shop || busy.value || row.shopId !== shop || !bindings.value.some(b => b.id === row.id)) return
  busy.value = true
  try {
    await ElMessageBox.confirm(
      `确认删除会员ID ${row.userId} 的「${roleLabels[row.roleType] || row.roleType}」绑定？删除后实时失效。`,
      '请核对后确认', { type: 'warning' })
    if (shop !== shopId.value) return
    await api.deleteStaffBind({ id: row.id, shopId: shop })
    ElMessage.success('绑定已删除，实时失效')
    await loadAll()
  } catch (e) {
    if (e !== 'cancel' && e !== 'close') ElMessage.error('删除失败或无权限，请核对后重试。')
  } finally {
    busy.value = false
  }
}

watch(shopId, () => {
  loadVersion++
  loading.value = false
  ready.value = false
  bindings.value = []
  loadError.value = ''
  resetForms()
  if (shopId.value) loadAll()
}, { flush: 'sync' })

onMounted(async () => {
  await loadContext()
  if (shopId.value) await loadAll()
})
</script>

<style scoped>
.mt-12px { margin-top: 12px; }
.bind-form { max-width: 620px; }
small { color: var(--el-text-color-secondary); display: block; }
</style>
