<template>
  <view class="river-app river-box scan-page-shell" :style="brandStyle(riverTheme)">
    <!-- #ifdef MP-WEIXIN -->
    <uv-status-bar :bg-color="riverTheme.colors.ink" />
    <!-- #endif -->
    <BarScanFlow :entry="entry" :logged-in="loggedIn" :wallet="data.wallet" :loading="loading"
      :error="message" :busy="busy" :pending="pending" :table-label="entry?.tableCode || '店内牌桌'"
      @navigate="navigate" @camera="camera" @read-code="readCode" @reset="reset" @refresh="refresh" @admit="admit">
      <template #notice>
    <view v-if="pending && entry && String(entry.shopId) !== String(selectedShop?.id)" class="admission-recovery river-box">
      <text class="river-box">原入座请求属于{{ recoveryShop?.name || `门店 ${entry.shopId}` }}，请先切回原门店核对结果。</text>
      <button v-if="recoveryShop" class="admission-recovery-button river-box river-button" :disabled="busy" :class="{ 'river-button--disabled': busy }" @click="restoreShop">切回原门店</button>
      <text class="river-box" v-else>原门店暂不可用，请联系店员核对；原请求仍已保留。</text>
    </view>
      </template>
    </BarScanFlow>
  </view>
</template>
<script setup>
import { useBrandNavigation } from '@/composables/useBrandNavigation.js'
useBrandNavigation()
import { computed, ref } from 'vue'
import { riverTheme, brandStyle } from '../../config/brand-theme.js'
import { onHide, onLoad, onShow } from '@dcloudio/uni-app'
import BarScanFlow from '../../components/bar/BarScanFlow.vue'
import { useBarData } from '../../composables/useBarData.js'
import { useMainStore } from '@/store/store'
import { parseScanEntry, parseWxacodeScene } from '../utils/scan-entry.js'
import { rememberLoginRedirect } from '../../utils/index.js'
import { checkoutIdentity } from '../../utils/bar-checkout.js'
import { readAdmissionAttempt, submitAdmission } from '../utils/admission-attempt.js'
import { claimSeatWithTicket, getAdmissionToken } from '../../api/bar.js'
import { BAR_API_URL } from '../../config/index.js'
const main=useMainStore()
const entry=ref(null),message=ref(''),busy=ref(false),pending=ref(false),visible=ref(true)
const {data,error,loading,isLoggedIn,selectedShop,shops,selectShop,refresh}=useBarData('scan')
const loggedIn=computed(()=>isLoggedIn.value && !data.value.authRequired && error.value?.kind !== 'auth')
const recoveryShop=computed(()=>shops?.value?.find(shop=>String(shop.id)===String(entry.value?.shopId)))
const identity=()=>checkoutIdentity({apiScope:BAR_API_URL || ''})
const sameIdentity=(a,b)=>a.uid===b.uid && a.tenantId===b.tenantId && a.apiScope===b.apiScope
const contextKey=`river_scan_context_v1:${encodeURIComponent(BAR_API_URL || '')}`
const dealerScanKey=`river_dealer_scan_v1:${encodeURIComponent(BAR_API_URL || '')}`
// 座位码批次 2：微信「扫一扫」小程序码的 scene（s{shopId}c{tableCode}n{seatNo}），登录后自动换签 R1 token 入座
const wxacodeSceneKey=`river_wxacode_scene_v1:${encodeURIComponent(BAR_API_URL || '')}`
// #018 落点统一：换签成功后的座位上下文（菜单页横幅读取）
const seatContextKey=`river_seat_context_v1:${encodeURIComponent(BAR_API_URL || '')}`
function navigate(key){
  if(key==='login'){rememberLoginRedirect();uni.navigateTo({url:'/pages-user/login/login'})}
  else{
    // #017 B 级：tab 合并进 shell 单页；分包页经 reLaunch 回 shell
    try{main.SET_SHELL_TAB(key==='menu'?'menu':'home')}catch{}
    uni.reLaunch({url:'/pages/shell/shell'})
  }
}
function readCode(raw){
  if(busy.value || pending.value){message.value='请先核对原入座请求，再扫描其他桌码';return}
  try{
    entry.value=parseScanEntry(raw,{shopId:selectedShop.value?.id})
    uni.setStorageSync(contextKey,raw)
    message.value=''
    if(entry.value.kind==='dealer'){
      // R2 工作人员桌码：移交工作台页处理（上岗/开局都在工作台完成）
      try{uni.setStorageSync(dealerScanKey,raw)}catch{}
      uni.navigateTo({url:'/pages-bar/dealer/index'})
      return
    }
    if(entry.value.kind==='menu' && loggedIn.value)navigate('menu')
  }catch(e){message.value=e.message}
}
function reset(){
  if(busy.value || pending.value)return
  entry.value=null
  try{uni.removeStorageSync(contextKey)}catch{message.value='无法清除扫码上下文，请稍后重试'}
}
function camera(){
  if(busy.value || pending.value)return
  uni.scanCode({onlyFromCamera:true,success:res=>readCode(res.result),fail:()=>{message.value='扫码未完成，也可粘贴二维码内容'}})
}
async function restoreShop(){
  if(busy.value || !pending.value || !recoveryShop.value)return
  await selectShop(recoveryShop.value)
  message.value='已切回原门店，请核对原入座请求'
}
async function admit(){
  if(busy.value)return
  if(!loggedIn.value){navigate('login');return}
  const owner=identity(),shop=Number(selectedShop.value?.id),token=entry.value?.qr
  if(!owner.uid || !Number.isSafeInteger(shop) || shop<=0 || entry.value?.kind!=='battle' || entry.value.shopId!==shop){
    message.value='登录、门店或桌码尚未确认';return
  }
  busy.value=true
  try{
    const previous=readAdmissionAttempt(uni,owner)
    let payload
    if(previous){
      payload={...previous.payload};delete payload.requestId
      if(payload.shopId!==shop || payload.token!==token)throw new Error('请恢复原桌码对应的入座请求')
    }else{
      const table=data.value.battles?.tables?.find(row=>String(row.id)===String(entry.value.tableId))
      // Occupancy is 0 (idle) or 1 (in use); the server chooses and locks a free seat.
      if(!table || ![0,1].includes(table.status))throw new Error('桌台信息待核对，请刷新后重试')
      const ticket=data.value.wallet?.tickets?.find(row=>Number.isSafeInteger(Number(row.itemId)) && Number(row.itemId)>0 && Number(row.qty)>0)
      if(!ticket)throw new Error('暂无可用入场券：请到菜单页购买水卡/套餐获取入场券，或联系店员后重试')
      payload={shopId:shop,tableCode:table.tableCode,seatNo:entry.value.seatNo || 0,ticketItemId:Number(ticket.itemId),token}
    }
    const result=await submitAdmission({storage:uni,identity:owner,payload,send:claimSeatWithTicket,
      isCurrent:()=>visible.value && sameIdentity(owner,identity()) && String(selectedShop.value?.id)===String(shop) && entry.value?.qr===token})
    message.value=result.active ? `已核验入场券，${result.tableCode} ${result.seatNo}号座入座成功` : '原入座请求已核销完成，目前已离座；本次未再次扣券或占座'
    pending.value=false
    if(result.active){try{uni.removeStorageSync(seatContextKey)}catch{}}
    await refresh()
  }catch(e){message.value=e?.message || '入座结果待确认，请用原请求重试，不会重复扣券'}
  finally{
    busy.value=false
    if(sameIdentity(owner,identity())){
      try{pending.value=!!readAdmissionAttempt(uni,owner)}catch(e){pending.value=true;message.value=e.message}
    }
  }
}
onLoad(options=>{
  const raw=options?.q || options?.code
  if(raw)try{uni.setStorageSync(contextKey,decodeURIComponent(raw))}catch{message.value='桌码内容无法读取'}
  // 微信「扫一扫」进入：scene 由微信放进 query（座位码批次 2）
  const scene=options?.scene ? decodeURIComponent(options.scene) : ''
  if(scene)try{uni.setStorageSync(wxacodeSceneKey,scene)}catch{message.value='座位码内容无法读取'}
})
onShow(async()=>{
  visible.value=true
  entry.value=null;pending.value=false
  await refresh()
  if(!visible.value)return
  try{
    const owner=identity()
    const old=owner.uid ? readAdmissionAttempt(uni,owner) : null
    if(old){
      // Keep the original locator visible even when another shop was selected.
      // admit() still requires an exact current-shop match before any write.
      entry.value=parseScanEntry(old.payload.token,{shopId:old.payload.shopId});pending.value=true
      message.value='有原入座请求待核对，可使用原请求查询恢复'
    }else{
      const raw=uni.getStorageSync(contextKey)
      if(typeof raw==='string' && raw)readCode(raw)
      else await admitFromWxacodeScene()
    }
  }catch(e){pending.value=true;message.value=e.message}
})
// 座位码批次 2：scene → 换签 R1 token → 走既有入座核对流；未登录时保留 scene，登录回来自动续
async function admitFromWxacodeScene(){
  const scene=uni.getStorageSync(wxacodeSceneKey)
  if(typeof scene!=='string' || !scene)return
  const parsed=parseWxacodeScene(scene)
  if(!parsed){try{uni.removeStorageSync(wxacodeSceneKey)}catch{};message.value='座位码内容无法识别，请到店联系店员';return}
  if(!loggedIn.value){message.value='扫码入座需先登录，登录后自动继续';return}
  busy.value=true
  try{
    const res=await getAdmissionToken({shopId:parsed.shopId,tableCode:parsed.tableCode,seatNo:parsed.seatNo})
    try{uni.removeStorageSync(wxacodeSceneKey)}catch{}
    if(res && res.token){
      // #018 落点统一（#001 已确认口径）：换签成功 → 座位上下文写入 → 菜单页带出「X号桌·N号位」；
      // 核对/入座闭环仍在 scan 页（菜单页横幅「确认入座」跳回本页，onShow 自动恢复 entry）。
      try{uni.setStorageSync(seatContextKey,{tableCode:res.tableCode || parsed.tableCode, seatNo:res.seatNo ?? parsed.seatNo, shopId:parsed.shopId, savedAt:Date.now()})}catch{}
      readCode(res.token)
      main.SET_SHELL_TAB('menu')
      uni.reLaunch({url:'/pages/shell/shell'})
    }
    else message.value='座位码换签失败，请重新扫码或联系店员'
  }catch(e){
    message.value=(e && e.message) || '座位码已失效，请到店联系店员重新扫码'
  }finally{busy.value=false}
}
onHide(()=>{visible.value=false})
</script>
<style scoped>
.scan-page-shell{box-sizing:border-box;min-height:100vh;background:var(--ink,#19090d)}
.admission-recovery{margin:0 0 24rpx;padding:24rpx;font-size:13px;line-height:1.6;border:1px solid var(--line,#8c6641);border-radius:var(--brand-card-radius,16rpx);color:var(--gold,#f2d99e);display:flex;flex-direction:column;gap:16rpx}
.admission-recovery .admission-recovery-button{margin:0;background:var(--selected,#422328);color:var(--gold,#f2d99e)}
/* #ifdef MP-WEIXIN */
.scan-page-shell .river-box{box-sizing:border-box}
.scan-page-shell .admission-recovery-button{border:0;border-radius:var(--brand-button-radius,10px);padding:10px 12px;min-height:44px;line-height:1.5;font:inherit;text-align:left}
.scan-page-shell .admission-recovery-button::after{border:0}
.scan-page-shell .admission-recovery-button:focus-visible{outline:2px solid var(--highlight,#d8883e);outline-offset:3px}
.scan-page-shell .admission-recovery-button.river-button--disabled{opacity:.4;cursor:default}
/* #endif */
</style>
