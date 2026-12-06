const test=require('node:test'),assert=require('node:assert/strict'),fs=require('node:fs'),path=require('node:path'),vm=require('node:vm'),ts=require('typescript'),Vue=require('vue')
const root=path.join(__dirname,'..'),tick=async()=>{await Vue.nextTick();await new Promise(resolve=>setImmediate(resolve))}
const deferred=()=>{let resolve,reject;return {promise:new Promise((a,b)=>{resolve=a;reject=b}),get resolve(){return resolve},get reject(){return reject}}}
const row={id:9,title:'测试抵扣券',isSwitch:1,value:5,least:20,type:0,shopId:'2'}
function harness(opts={}){
 const scope=Vue.effectScope(),permissions=Vue.ref(['bar:asset:read']),shopId=Vue.ref(1001),shops=Vue.ref([{id:1001,name:'测试店',mallShopId:opts.mapping===false?null:2}]),user=Vue.reactive({getUser:{id:11},getPermissions:opts.denied?[]:['coupon:user:create']})
 const calls=[],messages=[],confirms=[],events=[]
 const src=fs.readFileSync(path.join(root,'src/views/mall/coupon/IssueDialog.vue'),'utf8').match(/<script setup lang="ts">([\s\S]*?)<\/script>/)[1].replace(/^import .*$/gm,'')
 const code=ts.transpileModule(src+'\nthis.subject={open,submit,visible,coupon,member,canSubmit,scopeReady,attempt,error,saving}',{compilerOptions:{target:ts.ScriptTarget.ES2020}}).outputText
 const ctx=vm.createContext({...Vue,defineExpose:()=>{},defineEmits:()=>event=>events.push(event),useUserStore:()=>user,checkPermi:ps=>ps.some(p=>user.getPermissions.includes(p)),hasSingleShop:(s,id)=>s.length===1&&s[0].id===id,
 useBarContext:()=>({shopId,shops,selectedShop:Vue.computed(()=>shops.value.find(s=>s.id===shopId.value)),permissions,loading:Vue.ref(false),error:Vue.ref(''),hasPermission:p=>permissions.value.includes(p),loadContext:async()=>{}}),
 ElMessage:{success:m=>messages.push(m)},ElMessageBox:{confirm:async(...a)=>{confirms.push(a);if(opts.confirm)return opts.confirm(...a)}},issueCoupon:async p=>{calls.push({...p});return opts.issue?opts.issue(p):{id:55,alreadyReceived:false}}})
 scope.run(()=>vm.runInContext(code,ctx))
 return {s:ctx.subject,scope,user,permissions,shopId,shops,calls,messages,confirms,events,close:()=>scope.stop()}
}
async function select(h){await h.s.open(row);h.s.member.value={id:22,nickname:'测试会员',status:0};await tick()}
test('coupon issue rejects missing mapping, disabled member and missing write permission before confirmation',async()=>{
 for(const opts of [{mapping:false},{denied:true},{}]){
  const h=harness(opts);try{await select(h);if(!opts.mapping&&!opts.denied)h.s.member.value.status=1;await h.s.submit();assert.equal(h.calls.length,0);assert.equal(h.confirms.length,0)}finally{h.close()}
 }
})
test('issue submits only target IDs after confirmation and validates server receipt',async()=>{
 const h=harness();try{await select(h);await h.s.submit();assert.deepEqual(h.calls,[{couponId:9,userId:22,mallShopId:2}]);assert.equal(h.confirms.length,1);assert.equal(h.s.attempt.value,null);assert.equal(h.s.visible.value,false);assert.deepEqual(h.events,['success'])}finally{h.close()}
})
test('uncertain issue retries the frozen member/coupon tuple without old CRUD fallback',async()=>{
 let n=0;const h=harness({issue:async()=>{if(++n===1)throw Error('timeout');return {id:55,alreadyReceived:true}}});try{await select(h);await h.s.submit();assert.ok(h.s.attempt.value);assert.ok(h.s.error.value);await h.s.submit();assert.deepEqual(h.calls[1],h.calls[0]);assert.equal(h.confirms.length,1);assert.match(h.messages[0],/未重复/)}finally{h.close()}
})
test('cancel or authorization change while confirmation is open never sends an issue request',async()=>{
 const cancelled=harness({confirm:async()=>{throw Error('cancel')}});try{await select(cancelled);await cancelled.s.submit();assert.equal(cancelled.calls.length,0)}finally{cancelled.close()}
 const hold=deferred(),h=harness({confirm:()=>hold.promise});try{await select(h);const pending=h.s.submit();h.user.getPermissions=[];hold.resolve();await pending;assert.equal(h.calls.length,0)}finally{h.close()}
})
test('scope change and unmount discard late issue receipts; malformed receipt stays uncertain',async()=>{
 for(const action of ['scope','unmount']){const hold=deferred(),h=harness({issue:()=>hold.promise});try{await select(h);const pending=h.s.submit();await tick();assert.equal(h.calls.length,1);if(action==='scope')h.shopId.value=1002;else h.close();hold.resolve({id:55,alreadyReceived:false});await pending;assert.equal(h.messages.length,0);assert.equal(h.events.length,0)}finally{h.close()}}
 const h=harness({issue:async()=>({id:null})});try{await select(h);await h.s.submit();assert.ok(h.s.attempt.value);assert.equal(h.events.length,0)}finally{h.close()}
})

function templateHarness(opts={}){
 const shop=Vue.ref({id:1001,name:'本店',mallShopId:opts.noMapping?null:2}),calls=[]
 const code=fs.readFileSync(path.join(root,'src/views/mall/coupon/Form.vue'),'utf8').match(/<script setup lang="ts">([\s\S]*?)<\/script>/)[1].replace(/^import .*$/gm,'')+'\nthis.subject={open,submitForm,formData,formRef,validMallShop}'
 const ctx=vm.createContext({...Vue,onBeforeUnmount:()=>{},useBarContext:()=>({selectedShop:shop,shops:Vue.computed(()=>[shop.value]),shopId:Vue.ref(1001),loading:Vue.ref(false),error:Vue.ref(''),loadContext:async()=>{}}),hasSingleShop:(s,id)=>s.length===1&&s[0].id===id,useI18n:()=>({t:x=>x}),defineExpose:()=>{},defineEmits:()=>()=>{},useMessage:()=>({warning:()=>{},success:()=>{}}),Api:{getCoupon:async id=>({...row,id,shopId:'2',image:''}),createCoupon:async p=>calls.push(p),updateCoupon:async p=>calls.push(p)}})
 vm.runInContext(ts.transpileModule(code,{compilerOptions:{target:ts.ScriptTarget.ES2020}}).outputText,ctx)
 ctx.subject.formRef.value={validate:async()=>true,resetFields:()=>{}}
 return {s:ctx.subject,calls,shop}
}
test('coupon template creation binds the explicit mapped shop and rejects changing it or enabling legacy range',async()=>{
 const h=templateHarness();await h.s.open('create');assert.equal(h.s.formData.value.shopId,'2');assert.equal(h.s.formData.value.type,0)
 h.s.formData.value.shopId='1';await h.s.submitForm();assert.equal(h.calls.length,0)
 h.s.formData.value.shopId='2';h.s.formData.value.type=2;await h.s.submitForm();assert.equal(h.calls.length,0)
 h.s.formData.value.type=0;await h.s.submitForm();assert.equal(h.calls.length,1);assert.equal(h.calls[0].shopId,'2')
 const missing=templateHarness({noMapping:true});await missing.s.open('create');missing.s.formData.value.shopId='2';await missing.s.submitForm();assert.equal(missing.calls.length,0)
})

test('unenabled points coupons cannot be issued or reconfigured, without clearing old cost',async()=>{
 for(const score of [1,-1]){
  const h=harness();await h.s.open({...row,score});h.s.member.value={id:8,nickname:'测试会员',status:0};await tick();await h.s.submit();assert.equal(h.s.canSubmit.value,false);assert.equal(h.calls.length,0);assert.equal(h.s.coupon.value.score,score);h.scope.stop()
  const form=templateHarness();await form.s.open('create');form.s.formData.value.score=score;await form.s.submitForm();assert.equal(form.calls.length,0);assert.equal(form.s.formData.value.score,score)
 }
 assert.doesNotMatch(fs.readFileSync(path.join(root,'src/views/mall/coupon/Form.vue'),'utf8'),/label="所需积分"/)
})

test('coupon list failures clear old data, allow retry, and ignore out-of-order results',async()=>{
 const source=fs.readFileSync(path.join(root,'src/views/mall/coupon/index.vue'),'utf8').match(/const getList = async \(\) => \{[\s\S]*?\n\}/)[0]
 const first=deferred();let round=0
 const ctx=vm.createContext({listVersion:0,loading:Vue.ref(false),listError:Vue.ref(false),list:Vue.ref([{id:1}]),total:Vue.ref(1),queryParams:{pageNo:1},Api:{getCouponPage:()=>++round===1?first.promise:round===2?Promise.reject(Error('offline')):Promise.resolve({list:[{id:3}],total:1})}})
 vm.runInContext(source+'\nthis.getList=getList',ctx)
 const old=ctx.getList();await ctx.getList();assert.equal(ctx.listError.value,true);assert.equal(ctx.list.value.length,0);assert.equal(ctx.total.value,0)
 await ctx.getList();assert.equal(ctx.listError.value,false);assert.equal(ctx.list.value[0].id,3)
 first.resolve({list:[{id:99}],total:1});await old;assert.equal(ctx.list.value[0].id,3);assert.equal(ctx.loading.value,false)
})
