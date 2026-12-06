import test from 'node:test'
import assert from 'node:assert/strict'
import { payOrder } from '../utils/payment-port.js'
test('SDK success still requires server confirmation; pending remains pending', async () => {
 const calls=[]
 const result=await payOrder('order-1',{
  createPayment:async input=>{calls.push(input);return {paymentId:'p1',channel:'WECHAT_JSAPI',params:{nonceStr:'fixture'}}},
  invokePayment:async()=>calls.push('sdk'),
  queryPayment:async input=>{calls.push(input);return {status:'PENDING'}}
 })
 assert.equal(result.status,'PENDING');assert.deepEqual(calls,[{orderId:'order-1'},'sdk',{orderId:'order-1',paymentId:'p1'}])
})
test('missing adapter or invalid server status fails closed',async()=>{
 await assert.rejects(payOrder('o'),/尚未配置/)
 await assert.rejects(payOrder('o',{createPayment:async()=>({paymentId:'p',channel:'H5',params:{}}),invokePayment:async()=>{},queryPayment:async()=>({status:'success'})}),/无法确认/)
})
