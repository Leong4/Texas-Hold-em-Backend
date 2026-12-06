import test from 'node:test'
import assert from 'node:assert/strict'
import { applyBrandNavigation } from '../utils/brand-navigation.js'
import { riverTheme } from '../config/brand-theme.js'

test('native presentation follows brand colors and icons without changing routes or item identity', () => {
  const calls=[]
  const api=Object.fromEntries(['setNavigationBarColor','setBackgroundColor','setTabBarStyle','setTabBarItem'].map(k=>[k,o=>calls.push([k,o])]))
  applyBrandNavigation(api,'pages/order/order',{colors:{ink:'#123456',gold:'#ffffff'},assets:{tabOrders:'/static/client-order.png',tabOrdersSelected:'/static/client-order-selected.png'},navigation:{textStyle:'black',borderStyle:'white'}})
  const nav=calls.find(([k])=>k==='setNavigationBarColor')[1]
  assert.equal(nav.frontColor,'#000000');assert.equal(nav.backgroundColor,'#123456')
  const tab=calls.find(([k])=>k==='setTabBarStyle')[1]
  assert.equal(tab.selectedColor,'#ffffff');assert.equal(tab.borderStyle,'white')
  const items=calls.filter(([k])=>k==='setTabBarItem').map(([,o])=>o)
  assert.deepEqual(items.map(o=>o.index),[0,1,2,3])
  assert.equal(items[2].iconPath,'/static/client-order.png')
  assert.equal(items[2].selectedIconPath,'/static/client-order-selected.png')
  assert.ok(items.every(o=>o.iconPath !== o.selectedIconPath))
  assert.deepEqual(items.map(o=>o.selectedIconPath),[
    '/static/images/tabBar/index-gold.png',
    '/static/images/tabBar/drink-gold.png',
    '/static/client-order-selected.png',
    '/static/images/tabBar/mine-gold.png',
  ])
  assert.ok(items.every(o=>!('pagePath' in o)&&!('visible' in o)&&!('text' in o)))
  assert.equal(riverTheme.colors.ink,'#19090d')
})

test('subpages only adjust their navigation, and optional platform APIs cannot block rendering', () => {
  const calls=[]
  applyBrandNavigation({setTabBarStyle:()=>assert.fail('non-tab route'),setTabBarItem:()=>assert.fail('non-tab route'),setNavigationBarColor:o=>calls.push(o)},'pages-user/login/login')
  assert.equal(calls.length,1)
  assert.doesNotThrow(()=>applyBrandNavigation({},'pages/index/index'))
  const warn=console.warn;console.warn=()=>{}
  try { assert.doesNotThrow(()=>applyBrandNavigation({setNavigationBarColor:()=>{throw Error('not supported')}},'')) } finally {console.warn=warn}
})
