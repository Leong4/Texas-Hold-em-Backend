<template>
  <el-dialog v-model="visible" title="优惠券定向发放" width="620px" :close-on-click-modal="false">
    <el-alert title="抵扣优惠券与入场券分别记账。同一会员同一券种只发放一次，重复请求读取原领取结果。" type="info" :closable="false" />
    <el-descriptions v-if="coupon" :column="1" border class="issue-summary">
      <el-descriptions-item label="优惠券">{{ coupon.title }} · ID {{ coupon.id }}</el-descriptions-item>
      <el-descriptions-item label="面值 / 门槛">¥{{ coupon.value }} / 满 ¥{{ coupon.least }}</el-descriptions-item>
      <el-descriptions-item label="有效期">{{ formatBarDateTime(coupon.startTime) }} 至 {{ formatBarDateTime(coupon.endTime) }}</el-descriptions-item>
      <el-descriptions-item label="本店">{{ selectedShop?.name || '未取得管理范围' }}</el-descriptions-item>
    </el-descriptions>
    <el-alert v-if="!scopeReady" title="未取得本店唯一的商城映射，暂不能发券。请先读取管理范围；旧后端没有映射字段时需启用新候选后再验收，不能手填或猜门店ID。" type="warning" :closable="false" />
    <el-alert v-if="coupon?.score != null && coupon.score !== 0" title="这张券带有旧积分兑换配置，该能力暂未启用，不能发放。历史数据保留。" type="warning" :closable="false" />
    <el-alert v-if="!canReadMembers" title="当前账号没有会员查询权限，无法选择发放对象。" type="warning" :closable="false" />
    <MemberPicker v-model="member" :shop-id="shopId" :disabled="!canIssue || !scopeReady || !canReadMembers || saving || confirming || Boolean(attempt)" />
    <el-alert v-if="error" :title="error" type="error" :closable="false" />
    <template #footer>
      <el-button :disabled="saving || confirming" @click="visible = false">关闭</el-button>
      <el-button type="primary" :disabled="!canSubmit" :loading="saving || confirming" @click="submit">{{ attempt ? '按原会员和券核对重试' : '确认发放 1 张' }}</el-button>
    </template>
  </el-dialog>
</template>
<script setup lang="ts">
import { computed, ref, watch, onScopeDispose } from 'vue'
import { ElMessage, ElMessageBox } from 'element-plus'
import { checkPermi } from '@/utils/permission'
import { useUserStore } from '@/store/modules/user'
import { useBarContext } from '@/views/bar/useBarContext'
import { hasSingleShop } from '@/layout/console/singleShop'
import { formatBarDateTime } from '@/views/bar/format'
import MemberPicker from '@/views/bar/members/MemberPicker.vue'
import type { BarMember } from '@/api/bar/members'
import type { VO } from '@/api/mall/coupon'
import { issueCoupon, type CouponIssueRequest } from '@/api/mall/coupon/user'
const user = useUserStore()
const { shopId, shops, selectedShop, permissions, loading, error: contextError, hasPermission, loadContext } = useBarContext()
const visible = ref(false), coupon = ref<VO | null>(null), member = ref<BarMember | null>(null)
const saving = ref(false), confirming = ref(false), error = ref(''), attempt = ref<CouponIssueRequest | null>(null)
let generation = 0
onScopeDispose(() => { generation++ })
const canIssue = computed(() => checkPermi(['coupon:user:create']))
const canReadMembers = computed(() => hasPermission('bar:asset:read'))
const scopeReady = computed(() => !loading.value && !contextError.value && hasSingleShop(shops.value,shopId.value) && Number.isSafeInteger(selectedShop.value?.mallShopId) && Number(selectedShop.value?.mallShopId) > 0)
const canSubmit = computed(() => canIssue.value && canReadMembers.value && scopeReady.value && Boolean(coupon.value) && (coupon.value?.score == null || coupon.value.score === 0) && member.value?.status === 0 && !saving.value && !confirming.value)
const emit = defineEmits<{ (event:'success'):void }>()
watch(() => [user.getUser.id, shopId.value, permissions.value, user.getPermissions], () => { generation++; member.value=null; error.value=''; attempt.value=null }, {flush:'sync'})
async function open(row: VO) {
  if (!canIssue.value || saving.value || confirming.value) return
  if (attempt.value && coupon.value?.id !== row.id) { visible.value=true; error.value='上一笔发放结果待核对，请先按原会员和券核对。'; return }
  if (!attempt.value) { generation++; coupon.value={...row}; member.value=null; error.value='' }
  visible.value=true
  await loadContext()
}
async function submit() {
  if (!canSubmit.value || !coupon.value || !member.value) return
  const current = generation
  const payload = attempt.value || {couponId:coupon.value.id,userId:member.value.id,mallShopId:selectedShop.value!.mallShopId!}
  if (![payload.couponId,payload.userId,payload.mallShopId].every(id => Number.isSafeInteger(id) && id > 0)) return
  if (!attempt.value) {
    confirming.value=true
    try { await ElMessageBox.confirm(`向 ${member.value.nickname}（会员 ${payload.userId}）发放「${coupon.value.title}」1张，适用本店。券面值和期限以服务端模板为准；已领取不会重复发放。`, '确认优惠券发放', {type:'warning',confirmButtonText:'确认发放',cancelButtonText:'取消'}) }
    catch { return }
    finally { confirming.value=false }
    if (current!==generation || !canSubmit.value || member.value?.id!==payload.userId || selectedShop.value?.mallShopId!==payload.mallShopId) return
    attempt.value={...payload}
  }
  saving.value=true; error.value=''
  try {
    const result=await issueCoupon(payload)
    if (!Number.isSafeInteger(result?.id) || result.id<=0 || typeof result.alreadyReceived!=='boolean') throw Error('invalid receipt')
    if(current!==generation) return
    attempt.value=null
    ElMessage.success(result.alreadyReceived?'该会员已领取，已核对原记录，未重复发券。':'优惠券已发放，请在领取记录核对。')
    emit('success'); visible.value=false
  } catch {
    if(current===generation) error.value='尚未确认发放结果。请核对领取记录或按原会员和券重试；不会调用旧的直插接口补发。若接口尚未启用，请联系店主完成候选启用验收。'
  } finally { saving.value=false }
}
defineExpose({open})
</script>
<style scoped>
.issue-summary{margin:18px 0}.member-picker{margin-top:18px}
</style>
