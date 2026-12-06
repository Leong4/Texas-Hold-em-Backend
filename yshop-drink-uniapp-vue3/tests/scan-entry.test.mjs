import test from 'node:test'
import assert from 'node:assert/strict'
import {parseScanEntry,scanDestination} from '../pages-bar/utils/scan-entry.js'
const qr='T1.1924992000.'+'a'.repeat(64) // Format fixture only, not a server-authorized token.
test('table ordering entry keeps table context across login routing',()=>{
 const entry=parseScanEntry('river://order?shopId=1001&tableCode=D1',{shopId:1001})
 assert.deepEqual(entry,{kind:'menu',shopId:1001,tableCode:'D1'})
 assert.equal(scanDestination(entry,false),'login');assert.equal(scanDestination(entry,true),'menu')
})
test('battle QR is an opaque navigation hint and directs logged-in users to admission',()=>{
 const entry=parseScanEntry(qr,{shopId:1001})
 assert.equal(entry.kind,'battle');assert.equal(entry.qr,qr)
 assert.equal(scanDestination(entry,false),'login');assert.equal(scanDestination(entry,true),'admission')
})
test('untrusted return URL, wrong shop and duplicate fields are refused',()=>{
 assert.throws(()=>parseScanEntry('https://outside.example/entry?entry=menu&shopId=1001&tableCode=D1',{shopId:1001,allowedOrigin:'http://127.0.0.1:48124'}),/本店/)
 assert.throws(()=>parseScanEntry('river://order?shopId=7&tableCode=D1',{shopId:1001}),/当前门店/)
 assert.throws(()=>parseScanEntry('river://order?shopId=1001&shopId=7&tableCode=D1',{shopId:1001}),/参数/)
 assert.throws(()=>parseScanEntry('javascript:alert(1)'),/二维码/)
})
test('same-origin entry path accepted, unsigned admission cannot become authorized',()=>{
 const entry=parseScanEntry('http://127.0.0.1:48124/entry?entry=battle&shopId=1001&qr='+qr,{shopId:1001,allowedOrigin:'http://127.0.0.1:48124'})
 assert.equal(entry.tableId,1)
 assert.throws(()=>parseScanEntry('river://battle?shopId=1001&paid=true&tableId=1',{shopId:1001}),/牌桌码/)
 assert.equal(entry.paid,undefined)
})
// ---------------- R2 工作人员桌码 ----------------
const dealerQr='R2.1001.7.'+'b'.repeat(64) // Format fixture only, not a server-signed token.
test('R2 dealer code parses to a dealer destination and never routes like R1',()=>{
 const entry=parseScanEntry(dealerQr,{shopId:1001})
 assert.deepEqual(entry,{kind:'dealer',shopId:1001,tableId:7,qr:dealerQr})
 assert.equal(scanDestination(entry,false),'login');assert.equal(scanDestination(entry,true),'dealer')
})
test('R2 malformed signature, missing fields and bad ids are refused',()=>{
 assert.throws(()=>parseScanEntry('R2.1001.7.'+'b'.repeat(63),{shopId:1001}),/二维码/)
 assert.throws(()=>parseScanEntry('R2.1001.7.'+'B'.repeat(64),{shopId:1001}),/二维码/)
 assert.throws(()=>parseScanEntry('R2.1001.'+'b'.repeat(64),{shopId:1001}),/二维码/)
 assert.throws(()=>parseScanEntry('R2.0.7.'+'b'.repeat(64),{shopId:1001}),/二维码/)
 assert.throws(()=>parseScanEntry('R2.1001.7.'+'b'.repeat(64)+'x',{shopId:1001}),/二维码/)
})
test('R2 cross-shop code is refused with the current-shop message',()=>{
 assert.throws(()=>parseScanEntry(dealerQr,{shopId:1002}),/当前门店/)
 assert.equal(parseScanEntry(dealerQr).kind,'dealer')
})
test('R2 oversized id beyond safe integer is refused and does not confuse R1 or T codes',()=>{
 assert.throws(()=>parseScanEntry('R2.'+'9'.repeat(16)+'.7.'+'b'.repeat(64),{shopId:1001}),/参数/)
 const r1='R1.1001.7.D1.0.'+'b'.repeat(64)
 assert.equal(parseScanEntry(r1,{shopId:1001}).kind,'battle')
 assert.equal(parseScanEntry('T7.1924992000.'+'a'.repeat(64),{shopId:1001}).kind,'battle')
 assert.equal(scanDestination(parseScanEntry(r1,{shopId:1001}),true),'admission')
})
