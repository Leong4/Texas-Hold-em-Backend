import test from 'node:test'
import assert from 'node:assert/strict'
import { readFileSync } from 'node:fs'
import { createRequire } from 'node:module'
import vm from 'node:vm'
import { admissionKey, readAdmissionAttempt, submitAdmission } from '../pages-bar/utils/admission-attempt.js'
import { parseScanEntry } from '../pages-bar/utils/scan-entry.js'
import { orderPaymentLabel } from '../utils/order-status.js'

const identity={uid:'90001',tenantId:'',apiScope:'https://synthetic.invalid/app-api'}
const token='R1.1001.1.T1.0.'+'a'.repeat(64)
const payload={shopId:1001,tableCode:'T1',seatNo:0,ticketItemId:1,token}
const receipt={shopId:1001,tableId:1,tableCode:'T1',seatNo:1,userId:90001,seatTime:[2026,10,18,18,0],active:true}
function fixture(){
  const values=new Map(),events=[]
  const storage={getStorageSync:key=>values.get(key) ?? '',setStorageSync:(key,value)=>{events.push('persist');values.set(key,structuredClone(value))},removeStorageSync:key=>values.delete(key)}
  return {values,events,storage}
}

function scanPageFixture(tableStatus, { tablePresent = true, backendError } = {}) {
  const f = fixture()
  const require = createRequire(import.meta.url), vue = require('vue')
  const hooks = {}, sent = []
  const table = { id: 1, tableCode: 'T1', status: tableStatus,
    seats: [{ seatNo: 1, status: tableStatus === 1 ? 1 : 0 }, { seatNo: 2, status: 0 }] }
  const context = vm.createContext({ useBrandNavigation: () => {}, ...vue,
    parseScanEntry, readAdmissionAttempt, submitAdmission,
    BAR_API_URL: identity.apiScope, checkoutIdentity: () => identity, rememberLoginRedirect: () => {},
    onLoad: fn => hooks.load = fn, onShow: fn => hooks.show = fn, onHide: fn => hooks.hide = fn,
    useBarData: () => ({
      data: vue.ref({ wallet: { tickets: [{ itemId: 1, qty: 1 }] }, battles: { tables: tablePresent ? [table] : [] } }),
      error: vue.ref(null), loading: vue.ref(false), isLoggedIn: vue.ref(true),
      selectedShop: vue.ref({ id: 1001 }), refresh: async () => {},
    }),
    uni: { ...f.storage, switchTab: () => {}, navigateTo: () => {} },
    claimSeatWithTicket: async value => {
      sent.push(value)
      if (backendError) throw backendError
      return { ...receipt, seatNo: tableStatus === 1 ? 2 : 1 }
    },
  })
  const source = readFileSync(new URL('../pages-bar/scan/index.vue', import.meta.url), 'utf8')
    .match(/<script setup>([\s\S]*?)<\/script>/)[1].replace(/^import .*$/gm, '')
  vm.runInContext(source + '\nglobalThis.page={admit,readCode,pending,busy,message}', context)
  return { ...f, hooks, sent, page: context.page }
}

test('native scan admits both idle and in-use tables through the authoritative ticket endpoint', async () => {
  for (const status of [0, 1]) {
    const f = scanPageFixture(status)
    await f.hooks.show()
    f.page.readCode(token)
    await f.page.admit()
    assert.equal(f.sent.length, 1, `table occupancy ${status} must not be treated as disabled`)
    assert.equal(f.sent[0].shopId, 1001)
    assert.equal(f.sent[0].tableCode, 'T1')
    assert.equal(f.sent[0].seatNo, 0, 'the server chooses a currently free seat')
    assert.equal(f.sent[0].ticketItemId, 1)
    assert.equal(f.sent[0].token, token)
    assert.match(f.page.message.value, /入座成功/)
    assert.equal(readAdmissionAttempt(f.storage, identity), null)
  }
})

test('native scan refuses missing tables and unknown occupancy states before any ticket request', async () => {
  for (const status of [undefined, null, -1, 2, '1']) {
    const f = scanPageFixture(status)
    await f.hooks.show(); f.page.readCode(token); await f.page.admit()
    assert.equal(f.sent.length, 0)
    assert.equal(f.page.busy.value, false)
  }
  const missing = scanPageFixture(0, { tablePresent: false })
  await missing.hooks.show(); missing.page.readCode(token); await missing.page.admit()
  assert.equal(missing.sent.length, 0)
})

test('native scan preserves the server full-table decision for an in-use table without claiming admission', async () => {
  const f = scanPageFixture(1, { backendError: Object.assign(Error('该桌已满'), {
    kind: 'api', statusCode: 200, code: 1090000302,
  }) })
  await f.hooks.show(); f.page.readCode(token); await f.page.admit()
  assert.equal(f.sent.length, 1)
  assert.equal(f.page.message.value, '该桌已满')
  assert.equal(f.page.busy.value, false)
  assert.equal(readAdmissionAttempt(f.storage, identity), null)
})

test('long-lived locators bind visible shop/table/seat but are never authorization',()=>{
  assert.deepEqual(parseScanEntry(token,{shopId:1001}),{kind:'battle',shopId:1001,tableId:1,tableCode:'T1',seatNo:0,qr:token})
  assert.throws(()=>parseScanEntry(token,{shopId:1002}),/当前门店/)
  assert.throws(()=>parseScanEntry(token.replace('1001','999999999999999999999')))
  const wrapped='river://battle?shopId=1001&qr='+encodeURIComponent(token)
  assert.equal(parseScanEntry(wrapped,{shopId:1001}).tableCode,'T1')
  assert.equal(parseScanEntry(token,{shopId:1001}).paid,undefined)
})
test('receipt is persisted before mutation; timeout retries the exact permanent request',async()=>{
  const f=fixture();let frozen
  const args={storage:f.storage,identity,payload,isCurrent:()=>true}
  await assert.rejects(submitAdmission({...args,send:async value=>{f.events.push('send');frozen=value;throw Error('timeout')}}),/timeout/)
  assert.deepEqual(f.events,['persist','send'])
  const result=await submitAdmission({...args,send:async value=>{assert.deepEqual(value,frozen);return receipt}})
  assert.equal(result.active,true);assert.equal(readAdmissionAttempt(f.storage,identity),null)
})
test('clear-table replay is a historical result, not a new successful occupation',async()=>{
  const f=fixture()
  const result=await submitAdmission({storage:f.storage,identity,payload,isCurrent:()=>true,send:async()=>({...receipt,active:false})})
  assert.equal(result.active,false);assert.equal(readAdmissionAttempt(f.storage,identity),null)
})
test('storage failure, stale context and conflicting intent cannot send a new debit',async()=>{
  const f=fixture();let sends=0
  const args={storage:f.storage,identity,payload,isCurrent:()=>true,send:async()=>{sends++;throw Error('unknown')}}
  await assert.rejects(submitAdmission({...args,storage:{...f.storage,setStorageSync:()=>{throw Error('disk')}}}),/disk/)
  await assert.rejects(submitAdmission({...args,isCurrent:()=>false}),/变化/);assert.equal(sends,0)
  await assert.rejects(submitAdmission(args),/unknown/)
  await assert.rejects(submitAdmission({...args,payload:{...payload,ticketItemId:2}}),/原请求/)
  assert.equal(sends,1)
})
test('foreign user receipt and account switch retain original recovery without claiming success',async()=>{
  const f=fixture();let current=true
  const args={storage:f.storage,identity,payload,isCurrent:()=>current}
  await assert.rejects(submitAdmission({...args,send:async()=>({...receipt,userId:90002})}),/核对/)
  assert.ok(readAdmissionAttempt(f.storage,identity))
  await assert.rejects(submitAdmission({...args,send:async()=>{current=false;return receipt}}),/原账号/)
  assert.ok(readAdmissionAttempt(f.storage,identity))
  assert.equal(readAdmissionAttempt(f.storage,{...identity,uid:'90002'}),null)
})
test('late response cannot clear a newer persisted operation',async()=>{
  const f=fixture()
  await assert.rejects(submitAdmission({storage:f.storage,identity,payload,isCurrent:()=>true,send:async()=>{
    const prior=readAdmissionAttempt(f.storage,identity)
    f.values.set(admissionKey(identity),{...prior,payload:{...prior.payload,requestId:'newer_request_00000000000000000001'}})
    return receipt
  }}),/记录已变化/)
  assert.equal(readAdmissionAttempt(f.storage,identity).payload.requestId,'newer_request_00000000000000000001')
})
test('a definitive business rejection releases only its matching request; unknown and auth errors stay recoverable',async()=>{
  for(const error of [
    Object.assign(Error('full'),{kind:'api',statusCode:200,code:1090000302}),
    Object.assign(Error('expired'),{kind:'api',statusCode:200,code:1090000304}),
    Object.assign(Error('no ticket'),{kind:'api',statusCode:200,code:1090000001}),
  ]) {
    const f=fixture()
    await assert.rejects(submitAdmission({storage:f.storage,identity,payload,isCurrent:()=>true,send:async()=>{throw error}}))
    assert.equal(readAdmissionAttempt(f.storage,identity),null)
  }
  for(const error of [Error('timeout'),{kind:'auth',statusCode:200,code:401},{kind:'api',statusCode:200,code:1090000401},
    {kind:'api',statusCode:502,code:1090000302},{kind:'api',statusCode:200,code:1090000409}]) {
    const f=fixture()
    await assert.rejects(submitAdmission({storage:f.storage,identity,payload,isCurrent:()=>true,send:async()=>{throw error}}))
    assert.ok(readAdmissionAttempt(f.storage,identity))
  }
  const f=fixture();let current=true
  await assert.rejects(submitAdmission({storage:f.storage,identity,payload,isCurrent:()=>current,send:async()=>{
    current=false
    throw Object.assign(Error('expired after context switch'),{kind:'api',statusCode:200,code:1090000304})
  }}))
  assert.ok(readAdmissionAttempt(f.storage,identity))
  await assert.rejects(submitAdmission({storage:f.storage,identity,payload,isCurrent:()=>true,send:async()=>{
    const prior=readAdmissionAttempt(f.storage,identity)
    f.values.set(admissionKey(identity),{...prior,payload:{...prior.payload,requestId:'newer_request_00000000000000000001'}})
    throw Object.assign(Error('late full'),{kind:'api',statusCode:200,code:1090000302})
  }}))
  assert.equal(readAdmissionAttempt(f.storage,identity).payload.requestId,'newer_request_00000000000000000001')
})
test('orders display the paid asset rather than a zero-yuan free order',()=>{
  assert.equal(orderPaymentLabel({payAsset:'DRINK_CARD',drinkCardTenthsPayable:15,payPrice:0}),'1.5张水卡')
  assert.equal(orderPaymentLabel({payAsset:'DRINK_CARD',drinkCardTenthsPayable:0}),'0张水卡')
  assert.equal(orderPaymentLabel({payAsset:'DRINK_CARD'}),'水卡用量待确认')
  assert.equal(orderPaymentLabel({payPrice:'12.50'}),'￥12.50')
})
test('native page restores an uncertain request even after the last ticket was consumed',async()=>{
  const f=fixture()
  await assert.rejects(submitAdmission({storage:f.storage,identity,payload,isCurrent:()=>true,send:async()=>{throw Error('lost')}}))
  const require=createRequire(import.meta.url),vue=require('vue')
  const hooks={},sent=[]
  const data=vue.ref({wallet:{tickets:[]},battles:{tables:[{id:1,tableCode:'T1'}]}})
  const context=vm.createContext({ useBrandNavigation: () => {},...vue,parseScanEntry,readAdmissionAttempt,submitAdmission,
    BAR_API_URL:identity.apiScope,checkoutIdentity:()=>identity,
    rememberLoginRedirect:()=>{},onLoad:fn=>hooks.load=fn,onShow:fn=>hooks.show=fn,onHide:fn=>hooks.hide=fn,
    useBarData:()=>({data,error:vue.ref(null),loading:vue.ref(false),isLoggedIn:vue.ref(true),selectedShop:vue.ref({id:1001}),refresh:async()=>{}}),
    uni:{...f.storage,showToast:()=>{},switchTab:()=>{},navigateTo:()=>{}},
    claimSeatWithTicket:async value=>{sent.push(value);return receipt},
  })
  const source=readFileSync(new URL('../pages-bar/scan/index.vue',import.meta.url),'utf8').match(/<script setup>([\s\S]*?)<\/script>/)[1].replace(/^import .*$/gm,'')
  vm.runInContext(source+'\nglobalThis.page={admit,pending,entry,message}',context)
  await hooks.show();assert.equal(context.page.pending.value,true)
  await context.page.admit();assert.equal(sent.length,1);assert.equal(context.page.pending.value,false)
  assert.match(context.page.message.value,/入座成功/)
})
test('native page retains a pending request across a shop switch and recovers only in its original shop',async()=>{
  const f=fixture()
  await assert.rejects(submitAdmission({storage:f.storage,identity,payload,isCurrent:()=>true,send:async()=>{throw Error('lost')}}))
  const require=createRequire(import.meta.url),vue=require('vue')
  const hooks={},sent=[],selectedShop=vue.ref({id:1002}),original={id:1001,name:'原门店'}
  const context=vm.createContext({ useBrandNavigation: () => {},...vue,parseScanEntry,readAdmissionAttempt,submitAdmission,
    BAR_API_URL:identity.apiScope,checkoutIdentity:()=>identity,rememberLoginRedirect:()=>{},
    onLoad:fn=>hooks.load=fn,onShow:fn=>hooks.show=fn,onHide:fn=>hooks.hide=fn,
    useBarData:()=>({data:vue.ref({wallet:{tickets:[]}}),error:vue.ref(null),loading:vue.ref(false),isLoggedIn:vue.ref(true),
      selectedShop,shops:vue.ref([original,{id:1002}]),selectShop:async shop=>{selectedShop.value=shop},refresh:async()=>{}}),
    uni:{...f.storage,switchTab:()=>{},navigateTo:()=>{}},claimSeatWithTicket:async value=>{sent.push(value);return receipt},
  })
  const source=readFileSync(new URL('../pages-bar/scan/index.vue',import.meta.url),'utf8').match(/<script setup>([\s\S]*?)<\/script>/)[1].replace(/^import .*$/gm,'')
  vm.runInContext(source+'\nglobalThis.page={admit,pending,entry,recoveryShop,restoreShop}',context)
  await hooks.show();assert.equal(context.page.pending.value,true);assert.equal(context.page.entry.value.shopId,1001)
  await context.page.admit();assert.equal(sent.length,0);assert.ok(readAdmissionAttempt(f.storage,identity))
  await context.page.restoreShop();assert.equal(selectedShop.value.id,1001)
  await context.page.admit();assert.equal(sent.length,1);assert.equal(context.page.pending.value,false)
})

test('admission recovery and receipts accept seat 9 and reject seats above 9',async()=>{
  const f=fixture()
  const requestId='a'.repeat(32)
  f.storage.setStorageSync(admissionKey(identity),{
    version:1,...identity,
    payload:{...payload,seatNo:9,requestId},
  })
  assert.equal(readAdmissionAttempt(f.storage,identity).payload.seatNo,9)

  const valid=await submitAdmission({storage:fixture().storage,identity,payload,isCurrent:()=>true,
    send:async()=>({...receipt,seatNo:9})})
  assert.equal(valid.seatNo,9)
  await assert.rejects(submitAdmission({storage:fixture().storage,identity,payload,isCurrent:()=>true,
    send:async()=>({...receipt,seatNo:10})}),/结果无法核对/)

  const overLimit=fixture()
  overLimit.storage.setStorageSync(admissionKey(identity),{
    version:1,...identity,
    payload:{...payload,seatNo:10,requestId},
  })
  assert.throws(()=>readAdmissionAttempt(overLimit.storage,identity),/恢复记录不完整/)
})
