<template>
	<uv-navbar
	  :fixed="false"
	  :title="title"
	  :bg-color="riverTheme.colors.ink"
	  :left-icon-color="riverTheme.colors.gold"
	  :title-style="{ color: riverTheme.colors.gold }"
	  left-arrow
	  @leftClick="$onClickLeft"
	/>
	<view class="pay-page brand-page container position-relative" :style="brandStyle(riverTheme)">
		<view v-if="!orderTypeEnabled" class="pay-page__content pay-page__unsupported">
			<view class="pay-page__recovery text-color-warning">{{ ORDER_TYPE_DISABLED_MESSAGE }}</view>
			<button class="pay-page__unsupported-action" @tap="restartWithStoreOrder">按店内订单重新核对购物车</button>
		</view>
		<view v-else class="pay-page__content">
			<view v-if="checkoutBlocked" class="pay-page__recovery">
				<view class="text-color-danger">{{ checkoutBlocked }}</view>
			</view>
			<view v-if="cartOwnerMismatch" class="pay-page__recovery text-color-warning">
				此购物车属于其他账号，已隐藏。请切回原账号，或在当前账号重新选购。
			</view>
			<!-- #021：未支付旧单不再拦截新单；排障用的恢复红框与按钮已移除（详见交付记录） -->
			<view class="pay-page__section">
				<list-cell :bgcolor="riverTheme.colors.panel" :color="riverTheme.colors.gold" class="pay-page__cell pay-page__cell--location" :hover="false">
					<view class="flex-fill d-flex justify-content-between align-items-center">
						<view class="store-name flex-fill">{{ store.name }}</view>
						<view v-if="seatContext" class="font-size-sm text-color-assist">{{ seatContext.tableCode }} 桌 · {{ seatContext.seatNo }} 号位</view>
					</view>
				</list-cell>

			</view>
			<!-- 购物车列表 begin -->
			<view class="pay-page__section pay-page__section--cart">
				<view class="pay-page__cart d-flex flex-column">
					<list-cell :bgcolor="riverTheme.colors.panel" :color="riverTheme.colors.gold" last v-for="(item, index) in visibleCart" :key="index">
						<view class="w-100 d-flex flex-column">
							<view class="d-flex align-items-center mb-10">
								<view
									class="d-flex flex-fill justify-content-between align-items-center text-color-base font-size-lg">
									<image class="pay-page__cart-thumb" mode="aspectFill" :src="item.image">
									</image>
								</view>
								<view class="pay-page__cart-name overflow-hidden">
									<view class="text-color-base font-size-lg">{{ item.name }}</view>
								</view>
								<view
									class="d-flex flex-fill justify-content-between align-items-center text-color-base font-size-lg">
									<view>x{{ item.number }}</view>
									<view>{{ payType === 'drink_card' ? `参考￥${item.price}` : `￥${item.price}` }}</view>
								</view>
							</view>
							<view v-if="item.valueStr && item.valueStr !== '默认'" class="text-truncate font-size-base text-color-assist">{{ item.valueStr }}</view>
						</view>
					</list-cell>
				</view>
				<list-cell :bgcolor="riverTheme.colors.panel" :color="riverTheme.colors.gold" arrow @click="goToPackages">
					<view class="flex-fill d-flex justify-content-between align-items-center">
						<view class="text-color-base">优惠券</view>
						<view v-if="coupons == 0" class="text-color-base">暂无可用</view>
						<view v-else-if="coupon.title" class="text-color-danger">
							{{ coupon.title }}({{ Number(coupon.discountType) === 1 ? couponDiscountLabel(coupon) || '折扣券' : `满${coupon.least}减${coupon.value}` }}·{{ couponScopeTargetLabel(coupon) }})
						</view>
						<view v-else class="text-color-primary">可用优惠券{{ coupons }}张</view>
					</view>
				</list-cell>
				<list-cell :bgcolor="riverTheme.colors.panel" :color="riverTheme.colors.gold" last>
					<view class="flex-fill d-flex align-items-center justify-content-between">
						<view class="text-color-assist">应付</view>
						<view v-if="payType === 'drink_card'" class="font-size-extra-lg font-weight-bold">
							{{ drinkCardEstimateLabel }}（¥{{ drinkCardEstimateYuan }}）
						</view>
						<view v-else class="font-size-extra-lg font-weight-bold">￥{{ amount }}</view>
					</view>
				</list-cell>
			</view>
			<!-- 购物车列表 end -->
			<view class="pay-page__notice d-flex align-items-center justify-content-start font-size-sm text-color-warning">
			</view>
			<!-- 支付方式 begin -->
			<view class="pay-page__payment">
				<list-cell :bgcolor="riverTheme.colors.panel" :color="riverTheme.colors.gold" last :hover="false"><text>支付方式</text></list-cell>
				<!-- #021：水卡价未配置时整项隐藏、不出任何提示；已配置时必须显示水卡价（需多少水卡/对应金额） -->
				<list-cell :bgcolor="riverTheme.colors.panel" :color="riverTheme.colors.gold" v-if="drinkCardConfigured" last>
					<view class="pay-page__payment-row d-flex align-items-center justify-content-between w-100" @click="setPayType('drink_card')">
						<view class="iconfont iconbalance line-height-100 pay-page__payment-icon"></view>
						<view class="flex-fill d-flex flex-column">
							<view>水卡支付（余额 {{ formatTenths(drinkCardBalance) }}）</view>
							<view class="font-size-sm pay-page__card-price">本单需 {{ formatTenths(drinkCardEstimateTenths) }} 张（¥{{ drinkCardEstimateYuan }}）</view>
						</view>
						<view class="iconfont line-height-100 pay-page__checkbox pay-page__checkbox--checked iconradio-button-on" v-if="payType == 'drink_card'"></view>
						<view class="iconfont line-height-100 pay-page__checkbox iconradio-button-off" v-else></view>
					</view>
				</list-cell>
				<list-cell :bgcolor="riverTheme.colors.panel" :color="riverTheme.colors.gold" v-if="drinkCardConfigured && !drinkCardAvailable && drinkCardAvailabilityMessage" last :hover="false">
					<view class="pay-page__card-note text-color-warning">{{ drinkCardAvailabilityMessage }}</view>
				</list-cell>
				<list-cell :bgcolor="riverTheme.colors.panel" :color="riverTheme.colors.gold">
					<view class="pay-page__payment-row pay-page__payment-row--disabled d-flex align-items-center justify-content-between w-100"
						@click="setPayType('yue')">
						<view class="iconfont iconbalance line-height-100 pay-page__payment-icon"></view>
						<view class="flex-fill">余额支付（余额￥{{ member.nowMoney }}）</view>
						<view class="font-size-sm" v-if="Number(member.nowMoney) <= 0">余额不足，暂不可用</view>
						<view class="iconfont line-height-100 pay-page__checkbox pay-page__checkbox--checked iconradio-button-on" v-if="payType == 'yue'">
						</view>
						<view class="iconfont line-height-100 pay-page__checkbox iconradio-button-off" v-else></view>
					</view>
				</list-cell>
				<list-cell :bgcolor="riverTheme.colors.panel" :color="riverTheme.colors.gold" last>
					<view class="pay-page__payment-row d-flex align-items-center justify-content-between w-100" @click="setPayType('weixin')">
						<view class="iconfont iconwxpay line-height-100 pay-page__payment-icon pay-page__payment-icon--wechat"></view>
						<view class="flex-fill">微信支付</view>
						<view class="iconfont line-height-100 pay-page__checkbox pay-page__checkbox--checked iconradio-button-on" v-if="payType == 'weixin'">
						</view>
						<view class="iconfont line-height-100 pay-page__checkbox iconradio-button-off" v-else></view>
					</view>
				</list-cell>
				<!-- #ifdef H5 -->
				<list-cell :bgcolor="riverTheme.colors.panel" :color="riverTheme.colors.gold">
					<view class="pay-page__payment-row d-flex align-items-center justify-content-between w-100" @click="setPayType('alipay')">
						<view class="iconfont-yshop icon-alipay line-height-100 pay-page__payment-icon pay-page__payment-icon--alipay"></view>
						<view class="flex-fill">支付宝</view>
						<view class="iconfont line-height-100 pay-page__checkbox pay-page__checkbox--checked iconradio-button-on" v-if="payType == 'alipay'" ></view>
						<view class="iconfont line-height-100 pay-page__checkbox iconradio-button-off" v-else ></view>     
					</view>
				</list-cell>
				<!-- #endif -->
			</view>
			<!-- 支付方式 end -->
			<!-- 备注 begin -->
			<list-cell :bgcolor="riverTheme.colors.panel" :color="riverTheme.colors.gold" last @click="goToRemark">
				<view class="pay-page__remark d-flex flex-fill align-items-center justify-content-between overflow-hidden">
					<view class="flex-shrink-0 mr-20">备注</view>
					<view class="text-color-primary flex-fill text-truncate text-right">{{ form.remark || '点击填写备注' }}
					</view>
				</view>
			</list-cell>
			<!-- 备注 end -->
		</view>
		<!-- 付款栏 begin（#027-A：根因=@tap 内联 debounce 只创建未调用 → 点击无反应；改直接绑定，
		     防连点由 pay() 的 paymentBusy 请求级锁保证，失败/成功均复位） -->
		<view v-if="orderTypeEnabled" class="pay-page__footer pay-page__footer--dark w-100 position-fixed fixed-bottom d-flex align-items-center justify-content-between">
			<view class="pay-page__footer-label font-size-sm">应付</view>
			<view class="pay-page__footer-amount font-size-lg flex-fill">￥{{ amount }}</view>
			<view class="pay-page__footer-btn pay-page__footer-btn--primary h-100 d-flex align-items-center just-content-center text-color-white font-size-base"
				@tap="submit">{{ paymentBusy ? '核对中…' : '核对订单' }}</view>
		</view>
		<!-- 付款栏 end -->
	</view>
</template>

<script setup>
import {
  ref,
  computed,
  watch
} from 'vue'
import { useMainStore } from '@/store/store'
import { storeToRefs } from 'pinia'
import { onLoad,onShow ,onPullDownRefresh,onHide} from '@dcloudio/uni-app'
import { isWeixin } from '@/utils/util'

import {
  orderSubmit,
  orderCreateStatus,
  orderDetail,
  orderWechatV3Status,
  payUnify
} from '@/api/order'
import { buildWechatV3PaymentRequest, confirmDrinkCardPayment, confirmOrderPayment, exactDrinkCardAmount, exactOrderAmount, verifiedWechatV3PaymentStatus } from '@/utils/order-payment'
import { BAR_API_URL, VUE_APP_API_URL } from '@/config'
import { getWallet } from '@/api/bar'
import { formatTenths } from '@/utils/bar-format'
import { isCustomerOrderTypeEnabled, ORDER_TYPE_DISABLED_MESSAGE } from '@/pages-checkout/utils/order-capabilities'
import {
  checkoutAttemptStorageKey,
  checkoutCartOwnerStorageKey,
  clearCheckoutAttemptIfMatches,
  createCheckoutRequestId,
  makeCheckoutAttempt,
  persistCheckoutAttempt,
  readCheckoutAttempt,
} from '@/utils/checkout-attempt'
import {
  couponCount
} from '@/pages-checkout/api/coupon'
import { getWechatMiniLoginSession } from '@/utils/mini-login'
import { riverTheme, brandStyle } from '@/config/brand-theme.js'
import { useBrandNavigation } from '@/composables/useBrandNavigation.js'
useBrandNavigation()
const main = useMainStore()
const { orderType,address, store,member } = storeToRefs(main)
const title = ref('支付')
const cart = ref([])
const cartOwner = ref(null)
const cartOwnerMismatch = ref(false)
const drinkCardBalance = ref(null)
// #027-B：扫码入座定位随订单一起展示（读 #001 的座位上下文）
const seatContext = ref(null)
try { const sc = uni.getStorageSync('river_seat_context_v1:' + (BAR_API_URL || '')); if (sc && sc.tableCode) seatContext.value = sc } catch (_error) {}
const drinkCardWalletLoading = ref(false)
const drinkCardWalletError = ref('')
let drinkCardWalletRequest = 0
const normalizedApiScope = scope => String(scope || '').replace(/\/+$/, '')
const form = ref({
	remark: ''
})
const takeinRange = ref([{
		name: '立即用餐',
		value: 0
	},
	{
		name: '10分钟后',
		value: 10
	},
	{
		name: '20分钟后',
		value: 20
	},
	{
		name: '30分钟后',
		value: 30
	},
	{
		name: '40分钟后',
		value: 40
	},
	{
		name: '50分钟后',
		value: 50
	}
])
const defaultSelector = ref([0])
const payType = ref('weixin') // 付款方式
const coupons = ref(0) // 可用优惠券数量
const coupon = ref(main.mycoupon) // 选中的
const subscribeMss = ref({
	'takein': '',
	'takeout': '',
	'takein_made': '',
	'takeout_made': ''
})// 微信订阅信息
const attemptState = ref(null)
const attemptStorageKeyLoaded = ref('')
const attemptReadError = ref('')
const attemptNotice = ref('')
const replayAllowed = ref(false)
const checkoutBlocked = computed(() => attemptReadError.value)
const orderTypeEnabled = computed(() => isCustomerOrderTypeEnabled(orderType.value))
const rejectUnsupportedOrderType = () => {
	if (orderTypeEnabled.value) return false
	uni.showToast({ title: ORDER_TYPE_DISABLED_MESSAGE, icon: 'none' })
	return true
}
const restartWithStoreOrder = () => {
	if (orderTypeEnabled.value) return
	main.SET_ORDER_TYPE('takein')
	uni.showToast({ title: '已切换为店内订单，请重新核对购物车', icon: 'none' })
	// #017 B 级：tabBar 已移除，switchTab 会失败；切到 shell 的菜单 tab
	main.SET_SHELL_TAB('menu')
	uni.reLaunch({ url: '/pages/shell/shell' })
}
const accountIdentity = () => ({
	uid: member.value?.id === undefined || member.value?.id === null ? '' : String(member.value.id),
	tenantId: member.value?.tenantId ?? member.value?.tenant_id ?? '',
	apiScope: VUE_APP_API_URL || '',
})
const attemptKeyFor = identity => checkoutAttemptStorageKey(identity.uid, identity.tenantId, identity.apiScope)
const currentAttemptKey = () => attemptKeyFor(accountIdentity())
const recoveryAttempt = computed(() => {
	return attemptStorageKeyLoaded.value && attemptStorageKeyLoaded.value === currentAttemptKey()
		? attemptState.value : null
})
const recoveryAttemptOrderTypeEnabled = computed(() =>
	Boolean(recoveryAttempt.value && isCustomerOrderTypeEnabled(recoveryAttempt.value.payload?.orderType)))
const visibleCart = computed(() => {
	const identity = accountIdentity()
	return cartOwner.value && identity.uid && cartOwner.value.uid === identity.uid &&
		String(cartOwner.value.tenantId || '') === String(identity.tenantId || '') &&
		cartOwner.value.apiScope === identity.apiScope ? cart.value : []
})
const hasBarCheckoutCart = computed(() => visibleCart.value.some(item => item &&
	(Object.prototype.hasOwnProperty.call(item, 'barShopId') ||
	 Object.prototype.hasOwnProperty.call(item, 'drinkCardPriceTenths') ||
	 Object.prototype.hasOwnProperty.call(item, 'barApiScope'))))
const barShopIdForCart = computed(() => {
	const items = visibleCart.value
	if (!items.length) return null
	const first = items[0]?.barShopId
	if (first === null || first === undefined || String(first).trim() === '') return null
	const id = String(first)
	return items.every(item => item?.barShopId !== null && item?.barShopId !== undefined && String(item.barShopId) === id)
		? first : null
})
const drinkCardEstimateTenths = computed(() => {
	const items = visibleCart.value
	if (!items.length) return null
	let total = 0
	for (const item of items) {
		const price = item?.drinkCardPriceTenths
		const quantity = Number(item?.number)
		if (!Number.isSafeInteger(price) || price < 0 || !Number.isSafeInteger(quantity) || quantity < 1) return null
		const subtotal = price * quantity
		if (!Number.isSafeInteger(subtotal) || !Number.isSafeInteger(total + subtotal)) return null
		total += subtotal
	}
	return total
})
const hasSelectedCoupon = computed(() => Boolean(coupon.value && coupon.value.id !== undefined && coupon.value.id !== null && String(coupon.value.id) !== ''))
// #021 水卡支付可见性拆分：
//   drinkCardConfigured=false（非酒馆清单/门店映射缺失/存在未配置水卡价的 SKU）→ 整项隐藏且不给任何提示；
//   drinkCardConfigured=true 但余额/登录/券等条件不满足 → 显示水卡价与顾客能懂的提示，微信支付不受影响。
const drinkCardEnvironmentReady = computed(() => hasBarCheckoutCart.value && barShopIdForCart.value !== null &&
	(!VUE_APP_API_URL || !BAR_API_URL || normalizedApiScope(BAR_API_URL) === normalizedApiScope(VUE_APP_API_URL)) &&
	!visibleCart.value.some(item => item?.barApiScope !== accountIdentity().apiScope))
const drinkCardConfigured = computed(() => drinkCardEnvironmentReady.value && drinkCardEstimateTenths.value !== null)
const drinkCardPreflight = computed(() => {
	if (!drinkCardConfigured.value) return { allowed: false, reason: '' }
	if (!accountIdentity().uid) return { allowed: false, reason: '请先登录后使用水卡支付' }
	if (hasSelectedCoupon.value) return { allowed: false, reason: '使用优惠券时暂不能用水卡支付，可先取消优惠券' }
	if (!isCustomerOrderTypeEnabled(orderType.value)) return { allowed: false, reason: '水卡支付仅支持店内订单' }
	if (drinkCardWalletLoading.value) return { allowed: false, reason: '正在读取水卡余额…' }
	if (drinkCardWalletError.value) return { allowed: false, reason: drinkCardWalletError.value }
	if (!Number.isSafeInteger(drinkCardBalance.value) || drinkCardBalance.value < 0) {
		return { allowed: false, reason: '水卡余额暂时无法确认，请稍后重试' }
	}
	if (drinkCardBalance.value < drinkCardEstimateTenths.value) {
		return { allowed: false, reason: `水卡余额不足：本单需 ${formatTenths(drinkCardEstimateTenths.value)}，当前 ${formatTenths(drinkCardBalance.value)}` }
	}
	return { allowed: true, reason: '' }
})
const drinkCardAvailable = computed(() => drinkCardPreflight.value.allowed)
const drinkCardAvailabilityMessage = computed(() => drinkCardPreflight.value.reason)
const drinkCardEstimateLabel = computed(() => drinkCardEstimateTenths.value === null
	? '待确认' : formatTenths(drinkCardEstimateTenths.value))
// #021：水卡 1 张 = 10 个最小单位；对应金额（元）让顾客能算成本
const drinkCardEstimateYuan = computed(() => drinkCardEstimateTenths.value === null
	? '' : (drinkCardEstimateTenths.value / 10).toFixed(2).replace(/\.00$/, ''))
const footerEstimateLabel = computed(() => payType.value === 'drink_card'
	? drinkCardEstimateLabel.value : `￥${amount.value}`)
const sameAttemptOwner = attempt => {
	const identity = accountIdentity()
	return !!identity.uid && attempt.uid === identity.uid &&
		String(attempt.tenantId || '') === String(identity.tenantId || '') &&
		attempt.apiScope === identity.apiScope
}
const sameCurrentIdentity = identity => {
	const current = accountIdentity()
	return !!identity.uid && identity.uid === current.uid &&
		String(identity.tenantId || '') === String(current.tenantId || '') && identity.apiScope === current.apiScope
}
const attemptIdentity = attempt => ({ uid: attempt.uid, tenantId: attempt.tenantId, apiScope: attempt.apiScope })
const attemptStorageKey = attempt => attemptKeyFor(attemptIdentity(attempt))
const readCurrentAttempt = () => {
	const identity = accountIdentity()
	const key = attemptKeyFor(identity)
	if (!key || key !== attemptStorageKeyLoaded.value) return null
	try { return readCheckoutAttempt(uni, key, identity).attempt }
	catch (error) {
		attemptReadError.value = error?.message || '订单恢复信息无法读取，已停止操作'
		uni.showToast({ title: attemptReadError.value, icon: 'none' })
		return null
	}
}
const loadCurrentAccountState = () => {
	const identity = accountIdentity()
	const key = attemptKeyFor(identity)
	attemptState.value = null
	attemptStorageKeyLoaded.value = key
	attemptReadError.value = ''
	attemptNotice.value = ''
	replayAllowed.value = false
	cartOwner.value = null
	cartOwnerMismatch.value = false
	cart.value = []
	if (!identity.uid || !key) return
	try {
		const saved = readCheckoutAttempt(uni, key, identity)
		attemptState.value = saved.attempt
		const ownerKey = checkoutCartOwnerStorageKey(identity.apiScope)
		let savedOwner = uni.getStorageSync(ownerKey)
		if (typeof savedOwner === 'string' && savedOwner) savedOwner = JSON.parse(savedOwner)
		if (savedOwner === '' || savedOwner === undefined || savedOwner === null) {
			// Claim the legacy global cart once, then never expose it to another account.
			const initialOwner = { uid: identity.uid, tenantId: String(identity.tenantId || ''), apiScope: identity.apiScope }
			uni.setStorageSync(ownerKey, initialOwner)
			savedOwner = uni.getStorageSync(ownerKey)
			if (typeof savedOwner === 'string' && savedOwner) savedOwner = JSON.parse(savedOwner)
			if (!savedOwner || String(savedOwner.uid) !== identity.uid) throw new Error('cart owner verification failed')
		}
		if (savedOwner && String(savedOwner.uid) === identity.uid &&
			String(savedOwner.tenantId || '') === String(identity.tenantId || '') &&
			savedOwner.apiScope === identity.apiScope) {
			cartOwner.value = savedOwner
			const savedCart = uni.getStorageSync('cart')
			cart.value = Array.isArray(savedCart) ? savedCart : []
		} else if (savedOwner && Array.isArray(uni.getStorageSync('cart')) && uni.getStorageSync('cart').length) {
			cartOwnerMismatch.value = true
		}
	} catch (error) {
		attemptReadError.value = error?.message || '订单恢复信息或购物车归属无法确认，已停止下单'
		cartOwner.value = null
		cartOwnerMismatch.value = false
		cart.value = []
	}
}
const persistAttempt = attempt => {
	const identity = attemptIdentity(attempt)
	const key = attemptStorageKey(attempt)
	const existing = readCheckoutAttempt(uni, key, identity)
	if (existing.found && existing.attempt.requestId !== attempt.requestId) {
		throw new Error('已有另一条未完成订单恢复记录，已停止覆盖')
	}
	const persisted = persistCheckoutAttempt(uni, key, attempt, identity)
	if (attemptStorageKeyLoaded.value === attemptStorageKey(attempt) && sameAttemptOwner(attempt)) {
		attemptState.value = persisted
	}
	return persisted
}
const clearAttemptIfTerminal = (attempt, order) => {
	if (!attempt || !order || String(order.orderId) !== String(attempt.orderId) ||
		String(order.uid) !== String(attempt.uid) || String(order.shopId) !== String(attempt.payload.shopId)) return false
	const paid = order.paid === 1
	if (!paid) return false
	const cleared = clearCheckoutAttemptIfMatches(uni, attemptStorageKey(attempt), attempt.requestId, attemptIdentity(attempt))
	if (cleared && recoveryAttempt.value?.requestId === attempt.requestId) {
		attemptState.value = null
		replayAllowed.value = false
	}
	return cleared
}
const clearAttemptIfVerifiedClosed = (attempt, isCurrent) => {
	if (!attempt || attempt.paymentAttempted !== true || !isCurrent()) return false
	const key = attemptStorageKey(attempt)
	if (attemptStorageKeyLoaded.value !== key || recoveryAttempt.value?.requestId !== attempt.requestId ||
		!sameAttemptOwner(attempt)) return false
	const stored = readCheckoutAttempt(uni, key, attemptIdentity(attempt))
	if (!stored.found || stored.attempt.requestId !== attempt.requestId ||
		String(stored.attempt.orderId) !== String(attempt.orderId) ||
		String(stored.attempt.uid) !== String(attempt.uid) ||
		String(stored.attempt.payload?.shopId) !== String(attempt.payload.shopId) ||
		JSON.stringify(stored.attempt.payload) !== JSON.stringify(attempt.payload) ||
		stored.attempt.paymentAttempted !== true || !isCurrent()) return false
	const cleared = clearCheckoutAttemptIfMatches(uni, key, attempt.requestId, attemptIdentity(attempt))
	if (cleared && recoveryAttempt.value?.requestId === attempt.requestId) {
		attemptState.value = null
		replayAllowed.value = false
	}
	return cleared
}
const loadCartForCurrentAccount = () => loadCurrentAccountState()
const refreshDrinkCardWallet = async () => {
	const request = ++drinkCardWalletRequest
	const identity = accountIdentity()
	const snapshot = JSON.stringify(visibleCart.value)
	drinkCardBalance.value = null
	drinkCardWalletError.value = ''
	if (!pageVisible.value || !hasBarCheckoutCart.value || !identity.uid || !VUE_APP_API_URL || !BAR_API_URL ||
		normalizedApiScope(BAR_API_URL) !== normalizedApiScope(VUE_APP_API_URL) ||
		!barShopIdForCart.value || drinkCardEstimateTenths.value === null || hasSelectedCoupon.value || !isCustomerOrderTypeEnabled(orderType.value) ||
		visibleCart.value.some(item => item?.barApiScope !== identity.apiScope)) {
		drinkCardWalletLoading.value = false
		return false
	}
	drinkCardWalletLoading.value = true
	try {
		const wallet = await getWallet(barShopIdForCart.value)
		if (request !== drinkCardWalletRequest || !pageVisible.value || !sameCurrentIdentity(identity) ||
			JSON.stringify(visibleCart.value) !== snapshot) return false
		const balance = wallet?.drinkCardTenths
		if (!Number.isSafeInteger(balance) || balance < 0) {
			drinkCardWalletError.value = '水卡余额数据无效，水卡支付暂不可用'
			return false
		}
		drinkCardBalance.value = balance
		return true
	} catch (_error) {
		if (request === drinkCardWalletRequest && pageVisible.value && sameCurrentIdentity(identity) &&
			JSON.stringify(visibleCart.value) === snapshot) {
			drinkCardWalletError.value = '水卡余额读取失败，请稍后重试或联系店员'
		}
		return false
	} finally {
		if (request === drinkCardWalletRequest) drinkCardWalletLoading.value = false
	}
}

watch(() => currentAttemptKey(), (next, previous) => {
	if (next !== previous) {
		loadCartForCurrentAccount()
		void refreshDrinkCardWallet()
	}
})

const total = computed(() =>{
	return visibleCart.value.reduce((acc, cur) => acc + cur.number * cur.price, 0);
})
const amount = computed(() =>{
	let amount = visibleCart.value.reduce((acc, cur) => acc + cur.number * cur.price, 0);
	// 加配送费
	if (store.value.distance > 0 && orderType.value == 'takeout') {
		amount += parseFloat(store.value.deliveryPrice);
	}

	
	// 减去优惠券
	if (main.mycoupon.hasOwnProperty('id')) {
		amount -= parseFloat(main.mycoupon.value);
	}
	if(amount < 0){
		amount = 0
	}
	return amount.toFixed(2);
})

onShow(() => {
	pageVisible.value = true
	pageFlowVersion.value += 1
	loadCurrentAccountState()
	coupon.value = main.mycoupon
	void refreshDrinkCardWallet()
	getCoupons();
	
	let paytype = uni.getStorageSync('paytype');
	payType.value = ['weixin', 'yue'].includes(paytype) ? paytype : 'weixin';
	
})
onHide(() => {
	pageVisible.value = false
	pageFlowVersion.value += 1
	drinkCardWalletRequest += 1
	drinkCardWalletLoading.value = false
	drinkCardBalance.value = null
	subscribeMss.value = [];
	coupons.value = 0;
})
onLoad((option) => {
	loadCurrentAccountState()
	if(option.remark) {
		form.value.remark = option.remark
	}
})

const getSubscribeMss = async() => {
	 let data = []
	if (data) {
		subscribeMss.value = data;
	}
}
// 更改支付方式
const setPayType = (paytype) => {
	if (rejectUnsupportedOrderType()) return
	if (paytype === 'drink_card') {
		if (!drinkCardAvailable.value) {
			uni.showToast({ title: drinkCardAvailabilityMessage.value || '水卡支付暂不可用', icon: 'none' })
			return
		}
		payType.value = 'drink_card'
		return
	}
	if (!['weixin', 'yue'].includes(paytype)) {
		uni.showToast({ title: '当前支付方式尚未接通', icon: 'none' })
		return
	}
	payType.value = 'weixin';
	payType.value= paytype;
	uni.setStorage({
		key: 'paytype',
		data: paytype
	})
}
const getCoupons = async() => {
	if (!orderTypeEnabled.value) {
		coupons.value = 0
		return
	}
	// Keep the existing coupon contract for the supported takein value.
	let type = 1;
	let data = await couponCount({
		shop_id: store.value.id ? store.value.id : 0,
		type: type
	});
	if (data) {
		coupons.value = data;
	}
}
const goToRemark = () => {
	uni.navigateTo({
		url: '/pages-checkout/remark/remark?remark=' + form.value.remark
	});
}
const goToPackages = () => {
	if (rejectUnsupportedOrderType()) return
	if (payType.value === 'drink_card') {
		uni.showToast({ title: '水卡订单不支持优惠券', icon: 'none' })
		return
	}
	let newamount = amount.value;
	let coupon_id = coupon.value.id ? coupon.value.id : 0;
	let type = 1;
	let shop_id = store.value.id;
	uni.navigateTo({
		url: '/pages-checkout/packages/index?amount=' + newamount + '&coupon_id=' + coupon_id +
			'&shop_id=' + shop_id + '&type=' + type
	});
}
// #027-A：tap 入口直接绑 submit——修复「@tap 内联 debounce 只创建未调用」导致点击无反应的根因
const submit = () => {
	console.log('[pay] tap: enter', JSON.stringify({
		payType: payType.value, orderType: orderType.value,
		cartItems: visibleCart.value.length, amount: amount.value,
		loggedIn: Boolean(accountIdentity().uid),
	}))
	if (rejectUnsupportedOrderType()) { console.log('[pay] tap: blocked by order-type guard'); return }
	// 未登录引导（GOAL 修复要求 3：失败必须可见）
	if (!accountIdentity().uid) {
		console.log('[pay] tap: not logged in')
		uni.showToast({ title: '请先登录后再支付', icon: 'none' })
		setTimeout(() => uni.navigateTo({ url: '/pages-user/login/login' }), 800)
		return
	}
	return pay()
}
// Persist the same frozen create request before any create/pay write. A page reload
// restores this record; no recovery action silently creates a replacement request.
const paymentBusy = ref(false)
const pageVisible = ref(true)
const pageFlowVersion = ref(0)
const paymentIntent = () => JSON.stringify({ uid: accountIdentity().uid, shop: store.value.id,
  type: orderType.value, address: address.value.id, coupon: coupon.value.id,
  cart: visibleCart.value, remark: form.value.remark, time: defaultSelector.value[0], payType: payType.value })
const buildOrderPayload = () => {
	if (!orderTypeEnabled.value) throw new Error(ORDER_TYPE_DISABLED_MESSAGE)
	const identity = accountIdentity()
	if (!identity.uid || !store.value.id || !visibleCart.value.length) throw new Error('登录、门店或当前账号购物清单不完整')
	if (payType.value === 'drink_card' && !drinkCardAvailable.value) {
		throw new Error(drinkCardAvailabilityMessage.value || '水卡支付暂不可用')
	}
	const data = {
		orderType: orderType.value,
		addressId: orderType.value === 'takeout' ? address.value.id : 0,
		shopId: store.value.id,
		gettime: takeinRange.value[defaultSelector.value[0]].value,
		payType: payType.value, remark: form.value.remark,
		productId: [], spec: [], number: [], couponId: coupon.value.id || 0,
	}
	if (payType.value === 'drink_card') {
		data.payAsset = 'DRINK_CARD'
		data.payType = 'drink_card'
	}
	for (const item of visibleCart.value) {
		if (!Number.isSafeInteger(Number(item.number)) || Number(item.number) < 1 || !item.id || typeof item.valueStr !== 'string') {
			throw new Error('商品或数量无效，请返回菜单重新选择')
		}
		data.productId.push(String(item.id))
		data.spec.push(item.valueStr.replace(/,/g, '|'))
		data.number.push(String(item.number))
	}
	return data
}
const verifyCreateStatus = async (requestId, payAsset = '') => {
	let status
	try {
		status = await orderCreateStatus(requestId)
	} catch (_error) {
		throw new Error('服务端无法确认下单恢复能力，已停止创建')
	}
	if (status?.creationConfirmationVersion !== 1 || !['NOT_FOUND', 'CREATED'].includes(status.state)) {
		throw new Error('服务端不支持安全下单恢复，已停止创建')
	}
	if (payAsset === 'DRINK_CARD' && status.drinkCardPaymentVersion !== 1) {
		throw new Error('服务端不支持水卡支付确认，已停止创建')
	}
	if (status.state === 'CREATED' && (status.orderId === undefined || status.orderId === null || String(status.orderId) === '')) {
		throw new Error('服务端下单状态缺少订单号，已停止后续操作')
	}
	return status
}
const updateAttempt = (attempt, values) => {
	const current = readCheckoutAttempt(uni, attemptStorageKey(attempt), attemptIdentity(attempt))
	if (!current.found || current.attempt.requestId !== attempt.requestId) {
		throw new Error('原订单恢复记录已结束或变化，未覆盖本地记录')
	}
	if (current.attempt.orderId && values.orderId && current.attempt.orderId !== values.orderId) {
		throw new Error('订单恢复记录中的订单号冲突，已停止操作')
	}
	return persistAttempt({ ...current.attempt, ...values,
		paymentAttempted: current.attempt.paymentAttempted || values.paymentAttempted === true,
		updatedAt: Date.now() })
}
const resetDrinkCardAttemptAfterInsufficientBalance = (attempt, result, flowVersion) => {
	if (result?.status !== 'DECLINED' || result.code !== 1090000001 ||
		attempt?.payload?.payAsset !== 'DRINK_CARD' || attempt.paymentAttempted !== true ||
		result.payAsset !== 'DRINK_CARD' || result.paymentConfirmationVersion !== 1 ||
		result.drinkCardPaymentVersion !== 1 || result.paid !== 0 || result.payPrice !== '0.00' ||
		!Number.isSafeInteger(result.tenths) || result.tenths < 0 ||
		String(result.orderId) !== String(attempt.orderId) || String(result.uid) !== String(attempt.uid) ||
		String(result.shopId) !== String(attempt.payload.shopId) ||
		!pageVisible.value || pageFlowVersion.value !== flowVersion || !sameAttemptOwner(attempt)) return false

	const key = attemptStorageKey(attempt)
	const current = readCheckoutAttempt(uni, key, attemptIdentity(attempt))
	if (!current.found || current.attempt.requestId !== attempt.requestId ||
		current.attempt.orderId !== attempt.orderId || current.attempt.paymentAttempted !== true ||
		current.attempt.intent !== attempt.intent || current.attempt.payload.payAsset !== 'DRINK_CARD' ||
		JSON.stringify(current.attempt.payload) !== JSON.stringify(attempt.payload)) return false

	const reset = persistAttempt({ ...current.attempt, paymentAttempted: false, updatedAt: Date.now() })
	return reset.requestId === attempt.requestId && reset.orderId === attempt.orderId &&
		reset.paymentAttempted === false && JSON.stringify(reset.payload) === JSON.stringify(attempt.payload)
}
const showAttemptMessage = message => {
	attemptNotice.value = message
	uni.showToast({ title: message, icon: 'none' })
}
const goToOrder = orderId => {
	if (orderId) uni.navigateTo({ url: `/pages-order/orders/detail?id=${encodeURIComponent(orderId)}` })
	// #017 B 级：/pages/order/order 已是普通页（无 tabBar），用 navigateTo 而非 switchTab
	else uni.navigateTo({ url: '/pages/order/order' })
}
const viewOrders = () => goToOrder(recoveryAttempt.value?.orderId)
const paymentOrderRead = async (attempt, isCurrent = () => true) => {
	let order
	try {
		order = await orderDetail(attempt.orderId)
	} catch (detailError) {
		const payAsset = attempt.payload.payAsset
		if (attempt.paymentAttempted !== true ||
			(payAsset !== undefined && payAsset !== null && payAsset !== '' && payAsset !== 'CASH')) throw detailError
		if (!isCurrent()) throw new Error('账号、页面或恢复记录已变化，原订单记录已保留')
		let status
		try {
			status = await orderWechatV3Status(attempt.orderId)
		} catch (_statusError) {
			throw new Error('订单状态暂时无法读取，请稍后到「我的订单」查看')
		}
		if (!isCurrent()) throw new Error('账号、页面或恢复记录已变化，原订单记录已保留')
		const state = verifiedWechatV3PaymentStatus(status, {
			orderId: attempt.orderId, uid: attempt.uid, shopId: attempt.payload.shopId,
			payAsset: attempt.payload.payAsset,
		})
		if (!state) throw new Error('微信支付状态暂时无法核对，请稍后到「我的订单」查看')
		if (state === 'CLOSED') {
			if (!clearAttemptIfVerifiedClosed(attempt, isCurrent)) {
				throw new Error('原微信支付订单已关闭；请重新核对下单')
			}
			throw new Error('原微信支付订单已关闭；购物车和优惠券已保留，请重新核对下单')
		}
		if (state === 'PAID') throw new Error('服务端确认原订单已支付，但订单详情暂不可读；恢复记录保留，请查看订单')
		throw new Error('微信支付仍待确认，恢复记录保留；请稍后重新查询')
	}
	if (String(order?.orderId) !== String(attempt.orderId) || String(order?.uid) !== String(attempt.uid) ||
		String(order?.shopId) !== String(attempt.payload.shopId)) {
		throw new Error('订单归属无法确认，请到「我的订单」查看')
	}
	const expected = { orderId: attempt.orderId, uid: attempt.uid, shopId: attempt.payload.shopId,
		payAsset: attempt.payload.payAsset }
	if (attempt.payload.payAsset === 'DRINK_CARD') exactDrinkCardAmount(order, expected)
	else exactOrderAmount(order, expected)
	if (order.refundStatus !== undefined && order.refundStatus !== 0) {
		throw new Error('订单处于售后状态，请到订单页或联系店员核对')
	}
	return order
}
const clearCartForPaidAttempt = attempt => {
	if (!sameAttemptOwner(attempt) || paymentIntent() !== attempt.intent || !visibleCart.value.length) return false
	try {
		uni.removeStorageSync('cart')
		cart.value = []
		main.DEL_COUPON()
		return true
	} catch (_error) {
		return false
	}
}
const processCreatedAttempt = async (attempt, allowPayment, expectedIntent = '') => {
	if (allowPayment && (!orderTypeEnabled.value || !isCustomerOrderTypeEnabled(attempt?.payload?.orderType))) {
		throw new Error(ORDER_TYPE_DISABLED_MESSAGE)
	}
	if (!attempt.orderId) throw new Error('尚未取得订单号，请先查询创建状态')
	if (!sameAttemptOwner(attempt)) throw new Error('当前账号已变化，请切回原账号查询订单')
	const flowVersion = pageFlowVersion.value
	let terminalClearSucceeded = false
	const isDrinkCard = attempt.payload.payAsset === 'DRINK_CARD'
	const confirmPayment = isDrinkCard ? confirmDrinkCardPayment : confirmOrderPayment
	const isPaymentFlowCurrent = () => pageVisible.value && pageFlowVersion.value === flowVersion && sameAttemptOwner(attempt) &&
		(!expectedIntent || paymentIntent() === expectedIntent)
	const result = await confirmPayment({
		orderId: attempt.orderId, uid: attempt.uid, shopId: attempt.payload.shopId,
		payAsset: attempt.payload.payAsset,
		paymentAttempted: attempt.paymentAttempted === true,
	}, {
		readOrder: async () => {
			return paymentOrderRead(attempt, isPaymentFlowCurrent)
		},
		isCurrent: isPaymentFlowCurrent,
		confirm: value => allowPayment ? new Promise(resolve => uni.showModal({
			title: isDrinkCard ? '确认水卡精确用量' : '确认精确应付金额',
			content: isDrinkCard
				? `服务端订单应付水卡：${formatTenths(value)}。确认后才会请求扣卡；本地预估不作为扣账依据。`
				: `服务端订单应付：￥${value}。确认后发起支付；这不会清除其他购物车内容。`,
			confirmText: isDrinkCard ? '确认扣卡' : '确认支付',
			success: result => resolve(result.confirm === true), fail: () => resolve(false),
		})) : Promise.resolve(false),
		invokePayment: async request => {
			if (attempt.paymentAttempted) throw new Error('该订单已有支付请求，只能查询结果')
			const stored = readCheckoutAttempt(uni, attemptStorageKey(attempt), attemptIdentity(attempt))
			if (!stored.found || stored.attempt.requestId !== attempt.requestId || stored.attempt.paymentAttempted) throw new Error('原订单恢复记录已变化或已发起付款，只能查询结果')
			if (!isPaymentFlowCurrent()) throw new Error('账号或订单内容已变化，未发起支付')
			if (attempt.payload.payType === 'weixin' && paymentSource('weixin') === 'routine') {
				let session = null
				try { session = await getWechatMiniLoginSession() } catch (_error) {}
				if (!isPaymentFlowCurrent()) throw new Error('账号或订单内容已变化，未发起支付；原订单记录已保留')
				const openId = session?.openId
				if (!session || String(session.userInfo?.id) !== String(attempt.uid) ||
					typeof openId !== 'string' || !/^[\x21-\x7e]{1,128}$/.test(openId)) {
					const error = new Error('微信登录身份与当前账号不一致，请重新登录后再支付')
					error.code = 'WECHAT_PAYER_SESSION_REQUIRED'
					throw error
				}
			}
			if (!isPaymentFlowCurrent()) throw new Error('账号或订单内容已变化，未发起支付；原订单记录已保留')
			const latest = readCheckoutAttempt(uni, attemptStorageKey(attempt), attemptIdentity(attempt))
			if (!latest.found || latest.attempt.requestId !== attempt.requestId ||
				String(latest.attempt.orderId) !== String(attempt.orderId) || latest.attempt.paymentAttempted) {
				const error = new Error('支付状态已变化，未重复发起支付')
				error.code = 'PAYMENT_ATTEMPT_ALREADY_STARTED'
				throw error
			}
			attempt = updateAttempt(attempt, { paymentAttempted: true })
			return invokeConfirmedPayment(request, attempt.payload.payType, isPaymentFlowCurrent)
		},
	})
	if (result.status === 'PAID') {
		terminalClearSucceeded = clearAttemptIfTerminal(attempt, {
			orderId: attempt.orderId, uid: attempt.uid, shopId: attempt.payload.shopId, paid: 1,
		}) || terminalClearSucceeded
		if (terminalClearSucceeded) {
			clearCartForPaidAttempt(attempt)
			goToOrder(attempt.orderId)
		} else {
			showAttemptMessage('订单已支付，但恢复记录未能安全清除；请重新查询')
		}
	} else if (result.status === 'PENDING') {
		if (['WECHAT_PAYER_SESSION_REQUIRED', 'PAYMENT_ATTEMPT_ALREADY_STARTED'].includes(result.paymentError?.code)) {
			showAttemptMessage(result.paymentError.message)
		} else {
			showAttemptMessage(attempt.paymentAttempted
				? '支付尚未确认，只能查询订单状态，请勿重复付款'
				: '订单仍待支付；可再次核对后确认付款')
		}
	} else if (result.status === 'DECLINED') {
		const retryable = resetDrinkCardAttemptAfterInsufficientBalance(attempt, result, flowVersion)
		showAttemptMessage(retryable
			? '水卡余额不足，订单已保留；补足后可再次支付。'
			: '水卡余额不足，订单已保留；如已扣卡请联系店员核对。')
	} else if (result.status === 'CANCELLED') {
		showAttemptMessage(isDrinkCard ? '你取消了本次水卡支付；订单已保留，可稍后继续支付' : '你取消了本次付款；订单已保留，可到订单列表继续支付')
	}
	return result
}
const checkAttemptStatus = async () => {
	const attempt = readCurrentAttempt()
	if (!attempt || paymentBusy.value) return
	const flowVersion = pageFlowVersion.value
	paymentBusy.value = true
	try {
		const status = await verifyCreateStatus(attempt.requestId, attempt.payload.payAsset)
		if (!pageVisible.value || pageFlowVersion.value !== flowVersion || !sameAttemptOwner(attempt)) throw new Error('账号或页面已切换，原订单记录已保留')
		if (status.state === 'NOT_FOUND') {
			replayAllowed.value = !attempt.orderId && !attempt.paymentAttempted
			showAttemptMessage(attempt.orderId || attempt.paymentAttempted
				? '服务端暂未查到原订单，仍保留原记录；请稍后继续查询，不会重新付款'
				: '暂未查到订单；请求可能仍在处理中，只能在确认后用原请求号恢复')
			return
		}
		if (attempt.orderId && String(attempt.orderId) !== String(status.orderId)) throw new Error('服务端订单号与本地恢复记录冲突，已停止操作')
		const updated = updateAttempt(attempt, { orderId: String(status.orderId) })
		replayAllowed.value = false
		if (updated.paymentAttempted) {
			const result = await processCreatedAttempt(updated, false)
			if (result.status === 'PENDING') showAttemptMessage('订单仍未确认付款，恢复只进行查询')
		} else {
			const order = await paymentOrderRead(updated, () => pageVisible.value && pageFlowVersion.value === flowVersion &&
				sameAttemptOwner(updated) && recoveryAttempt.value?.requestId === updated.requestId)
			if (order.paid === 1) {
				clearAttemptIfTerminal(updated, order)
				showAttemptMessage('服务端确认订单已支付')
			} else {
				showAttemptMessage('服务端已找到原订单；需要你单独确认后才会继续付款')
			}
		}
	} catch (error) {
		showAttemptMessage(error?.message || '订单状态暂时无法确认，恢复记录已保留')
	} finally {
		paymentBusy.value = false
		uni.hideLoading()
	}
}
const replayAttempt = async () => {
	const attempt = readCurrentAttempt()
	if (!attempt || !replayAllowed.value || attempt.orderId || attempt.paymentAttempted || paymentBusy.value) return
	if (!orderTypeEnabled.value || !isCustomerOrderTypeEnabled(attempt.payload?.orderType)) {
		showAttemptMessage(ORDER_TYPE_DISABLED_MESSAGE)
		return
	}
	const flowVersion = pageFlowVersion.value
	paymentBusy.value = true
	try {
		const status = await verifyCreateStatus(attempt.requestId, attempt.payload.payAsset)
		if (!pageVisible.value || pageFlowVersion.value !== flowVersion || !sameAttemptOwner(attempt) || recoveryAttempt.value?.requestId !== attempt.requestId) throw new Error('账号、页面或恢复记录已变化，未重放请求')
		if (status.state === 'CREATED') {
			const updated = updateAttempt(attempt, { orderId: String(status.orderId) })
			replayAllowed.value = false
			showAttemptMessage(`服务端已找到订单 ${updated.orderId}，没有重复创建`)
			return
		}
		const accepted = await new Promise(resolve => uni.showModal({
			title: '按原请求恢复下单',
			content: '服务端暂未查到订单，但原请求可能仍在处理中。确认后只会用原请求号和原始内容重放，不会生成新请求或自动付款。',
			confirmText: '确认恢复', success: value => resolve(value.confirm === true), fail: () => resolve(false),
		}))
		if (!accepted || !pageVisible.value || pageFlowVersion.value !== flowVersion || !sameAttemptOwner(attempt) || recoveryAttempt.value?.requestId !== attempt.requestId) return
		const stored = readCheckoutAttempt(uni, attemptStorageKey(attempt), attemptIdentity(attempt))
		if (!stored.found || stored.attempt.requestId !== attempt.requestId ||
			JSON.stringify(stored.attempt.payload) !== JSON.stringify(attempt.payload)) {
			throw new Error('原请求记录已变化，未重放创建')
		}
		const result = await orderSubmit(attempt.payload)
		if (result?.creationConfirmationVersion !== 1 || !result.orderId) throw new Error('创建结果缺少安全确认信息，原请求已保留')
		if (attempt.orderId && String(attempt.orderId) !== String(result.orderId)) throw new Error('服务端返回的订单号与原记录冲突')
		updateAttempt(attempt, { orderId: String(result.orderId) })
		replayAllowed.value = false
		showAttemptMessage(`原请求已确认创建订单 ${result.orderId}；请单独核对后决定是否付款`)
	} catch (error) {
		showAttemptMessage(error?.message || '原请求恢复结果未确认，记录已保留')
	} finally {
		paymentBusy.value = false
		uni.hideLoading()
	}
}
const continueAttempt = async () => {
	const attempt = readCurrentAttempt()
	if (!attempt || !attempt.orderId || paymentBusy.value) return
	if (!orderTypeEnabled.value || !isCustomerOrderTypeEnabled(attempt.payload?.orderType)) {
		showAttemptMessage(ORDER_TYPE_DISABLED_MESSAGE)
		return
	}
	const flowVersion = pageFlowVersion.value
	paymentBusy.value = true
	try {
		if (!pageVisible.value || pageFlowVersion.value !== flowVersion || !sameAttemptOwner(attempt)) throw new Error('账号或页面已切换，原订单记录已保留')
		await processCreatedAttempt(attempt, true)
	} catch (error) {
		showAttemptMessage(error?.message || '订单状态未确认，恢复记录已保留')
	} finally {
		paymentBusy.value = false
		uni.hideLoading()
	}
}
const pay = async () => {
	if (rejectUnsupportedOrderType()) return
	if (paymentBusy.value) { console.log('[pay] busy, tap ignored'); return }
	if (attemptReadError.value) {
		console.log('[pay] attempt read error:', attemptReadError.value)
		uni.showToast({ title: attemptReadError.value, icon: 'none' })
		return
	}
	uni.showLoading({ title: '正在创建订单…', mask: true })
	console.log('[pay] enter: payType=', payType.value)
	// #021：旧未支付单不再拦截新单——支付流程只处理当前这一单；
	// 同请求号的重试由服务端 requestId 幂等（yshop_order_create_request）返回原订单。
	paymentBusy.value = true
	const flowVersion = pageFlowVersion.value
	try {
		if (payType.value === 'drink_card') {
			if (!drinkCardAvailable.value) throw new Error(drinkCardAvailabilityMessage.value || '水卡支付暂不可用')
		} else {
			paymentSource(payType.value)
		}
		const payload = buildOrderPayload()
		const identity = accountIdentity()
		const intent = paymentIntent()
		const requestId = createCheckoutRequestId()
		payload.requestId = requestId
		const status = await verifyCreateStatus(requestId, payload.payAsset)
		console.log('[pay] create-status:', JSON.stringify(status))
		if (!pageVisible.value || pageFlowVersion.value !== flowVersion || !sameCurrentIdentity(identity) || paymentIntent() !== intent) {
			throw new Error('账号或购物内容已变化，已停止创建')
		}
		if (status.state !== 'NOT_FOUND') throw new Error('新请求号已有服务端订单，已停止创建')
		const attempt = makeCheckoutAttempt({
			...identity,
			requestId,
			intent,
			payload,
		})
		persistAttempt(attempt)
		if (!pageVisible.value || pageFlowVersion.value !== flowVersion || !sameCurrentIdentity(identity) || paymentIntent() !== intent) {
			throw new Error('账号或购物内容已变化，未提交创建；请重新核对')
		}
		const stored = readCheckoutAttempt(uni, attemptStorageKey(attempt), identity)
		if (!stored.found || stored.attempt.requestId !== requestId ||
			JSON.stringify(stored.attempt.payload) !== JSON.stringify(attempt.payload)) {
			throw new Error('订单恢复记录已变化，未提交创建')
		}
		const result = await orderSubmit(attempt.payload)
		console.log('[pay] order/create response:', JSON.stringify({
			httpOk: Boolean(result), creationConfirmationVersion: result?.creationConfirmationVersion,
			orderId: result?.orderId || null,
		}))
		if (result?.creationConfirmationVersion !== 1 || !result.orderId) {
			throw new Error('下单响应缺少安全确认信息；原请求已保留，请查询恢复')
		}
		const created = updateAttempt(attempt, { orderId: String(result.orderId) })
		if (!pageVisible.value || pageFlowVersion.value !== flowVersion || !sameAttemptOwner(created) || paymentIntent() !== created.intent) {
			showAttemptMessage('订单已创建；请切回原账号后在「我的订单」支付')
			return
		}
		await processCreatedAttempt(created, true, intent)
	} catch (error) {
		uni.showToast({ title: error?.message || '处理结果未确认；可到「我的订单」查看最新状态', icon: 'none' })
	} finally {
		paymentBusy.value = false
		uni.hideLoading()
	}
}

const paymentSource = (paytype) => {
  let from = 'routine'
  // #ifdef H5
  from = isWeixin() ? 'wechat' : 'h5'
  // #endif
  if (!['weixin', 'yue'].includes(paytype)) throw new Error('当前支付方式尚未接通')
  if (paytype === 'weixin' && from === 'wechat') throw new Error('公众号支付尚未接通')
  return from
}
const invokeConfirmedPayment = async (request, paytype, isCurrent = () => true) => {
  if (paytype === 'drink_card') {
    if (!Number.isSafeInteger(request.confirmedDrinkCardTenths) || request.confirmedDrinkCardTenths < 0) {
      throw new Error('服务端水卡用量无法确认，已停止扣卡')
    }
    const data = await payUnify({
      uni: request.orderId,
      paytype,
      confirmedDrinkCardTenths: request.confirmedDrinkCardTenths,
    })
    if (!data) throw new Error('水卡扣账请求结果未确认')
    return
  }
  const from = paymentSource(paytype)
  const data = await payUnify({ uni: request.orderId, confirmedPayPrice: request.confirmedPayPrice, from, paytype })
  console.log('[pay] order/pay response:', JSON.stringify({
    paymentVersion: data?.payment_version, tradeType: data?.trade_type,
    hasPrepayId: Boolean(data?.prepay_id), signType: data?.signType,
    nonceStrPresent: Boolean(data?.nonceStr), packagePresent: Boolean(data?.package),
  }))
  if (!data) throw new Error('支付请求结果未确认')
  if (paytype === 'yue') return
  if (data.payment_version === 3 && data.trade_type === 'JSAPI') {
    // #ifdef MP-WEIXIN
    if (!isCurrent()) throw new Error('账号或订单内容已变化，未发起微信支付')
    let appId = ''
    try {
      appId = uni.getAccountInfoSync()?.miniProgram?.appId || ''
    } catch (_error) {}
    const paymentRequest = buildWechatV3PaymentRequest(data, appId)
    if (!isCurrent()) throw new Error('账号或订单内容已变化，未发起微信支付')
    // #027-A：wx.requestPayment 逐回调打点（success/fail 均记录 errMsg；终态仍以服务端读取为准）
    return new Promise((resolve, reject) => uni.requestPayment({
      ...paymentRequest,
      success: res => { console.log('[pay] wx.requestPayment success:', JSON.stringify(res)); resolve(res) },
      fail: e => { console.log('[pay] wx.requestPayment fail:', JSON.stringify({ errMsg: e?.errMsg, code: e?.errCode })); reject(e) },
      complete: () => console.log('[pay] wx.requestPayment complete'),
    }))
    // #endif
    throw new Error('当前运行环境不支持微信小程序支付，请查看订单状态')
  }
  // #ifdef H5
  if (data.trade_type === 'MWEB' && typeof data.data === 'string' && /^https:\/\//.test(data.data)) {
    window.location.href = data.data
    return
  }
  if (data.trade_type === 'W-JSAPI') {
    throw new Error('公众号支付尚未接通，请在订单页核对，勿重复下单')
  }
  // #endif
  throw new Error('当前支付方式尚未接通，请在订单页核对')
}





</script>

<style lang="scss" scoped>
// 支付页局部 token（与 uni.scss 全局变量配合）
$pay-page-padding: $spacing-row-lg;
$pay-page-section-gap: $spacing-row-lg;
$pay-page-content-offset: 130rpx;
$pay-arrow-size: 50rpx;
$pay-arrow-offset-right: -10rpx;
$pay-cart-name-width: 65%;
$pay-payment-icon-size: 44rpx;
$pay-checkbox-size: 36rpx;
$pay-checkbox-gap: 10rpx;
$pay-payment-gap: 10rpx;
$pay-footer-height: 100rpx;
$pay-footer-shadow: 0 0 20rpx rgba(0, 0, 0, 0.28);
$pay-footer-z-index: 1;
$pay-footer-label-margin: $spacing-row-base;
$pay-footer-btn-padding-x: 60rpx;
$pay-remark-margin-bottom: 110rpx;
$pay-notice-padding-y: $spacing-row-base;
$pay-modal-close-size: 40rpx;
$pay-modal-title-margin-bottom: 40px;
$pay-modal-address-max-width: 60%;
$pay-contact-tip-border-width: 2rpx;
$pay-contact-tip-padding-y: 6rpx;
$pay-contact-tip-padding-x: 10rpx;
$pay-contact-tip-margin-left: 10rpx;
$pay-modal-btn-radius: 50rem;
$pay-modal-btn-line-height: 3;
$pay-modal-change-btn-line-height: 2;
$pay-page-background: var(--ink, #19090d);
$pay-card-background: var(--panel, #291018);
$pay-primary-text: var(--gold, #f1d99a);
$pay-secondary-text: var(--muted, #c3a794);
$pay-accent: var(--accent, #8f3225);
$pay-divider: var(--line, rgba(243, 217, 154, 0.16));

.pay-page {
	padding: $pay-page-padding;
	min-height: 100vh;
	box-sizing: border-box;
	color: $pay-primary-text;
	background-color: $pay-page-background;
	--pay-cart-thumb-size: #{$img-size-lg};

	:deep(.tui-list-cell::after) {
		border-bottom-color: $pay-divider !important;
	}

	.text-color-base,
	.text-color-primary,
	.text-color-white {
		color: $pay-primary-text !important;
	}

	.text-color-assist,
	.text-color-grey,
	.text-color-warning {
		color: $pay-secondary-text !important;
	}

	.text-color-danger {
		color: var(--highlight, #d8883e) !important;
	}

	.bg-white {
		background-color: $pay-card-background !important;
	}

	.bg-primary {
		background-color: $pay-accent !important;
	}

	&__recovery {
		margin-bottom: $pay-page-section-gap;
		padding: 24rpx;
		border: 1rpx solid $pay-divider;
		background: $pay-card-background;
		color: $pay-primary-text;
	}

	&__unsupported-action {
		padding: 18rpx 28rpx;
		color: $pay-primary-text;
		background: $pay-accent;
		border-radius: 10rpx;

		&::after {
			border: 0;
		}
	}

	&__recovery-actions {
		display: flex;
		flex-wrap: wrap;
		gap: 12rpx;
		margin-top: 16rpx;
	}

	&__content {
		margin-bottom: $pay-page-content-offset;
	}

	&__section {
		margin-bottom: $pay-page-section-gap;

		&--cart {
			margin-bottom: 0;
		}
	}

	&__arrow {
		position: relative;
		width: $pay-arrow-size;
		height: $pay-arrow-size;
		margin-right: $pay-arrow-offset-right;
	}

	&__cell--location {
		.store-name {
			font-size: $font-size-lg;
		}

		.iconfont {
			font-size: $pay-arrow-size;
			line-height: 100%;
			color: $pay-primary-text;
		}
	}

	&__contact-tip {
		margin-left: $pay-contact-tip-margin-left;
		padding: $pay-contact-tip-padding-y $pay-contact-tip-padding-x;
		border: $pay-contact-tip-border-width solid $pay-accent;
		color: $pay-primary-text;
	}

	&__cart-name {
		width: $pay-cart-name-width;
	}

	&__cart-thumb {
		flex-shrink: 0;
		width: var(--pay-cart-thumb-size);
		height: var(--pay-cart-thumb-size);
	}

	&__notice {
		padding: $pay-notice-padding-y 0;
	}

	&__payment {
		margin-bottom: $pay-page-section-gap;
	}

	&__payment-row {
		&--disabled {
			color: var(--muted, #c3a794);
		}
	}

	&__payment-icon {
		margin-right: $pay-payment-gap;
		font-size: $pay-payment-icon-size;

		&--wechat {
			color: $pay-secondary-text;
		}

		&--alipay {
			color: $pay-secondary-text;
		}
	}

	&__checkbox {
		margin-left: $pay-checkbox-gap;
		font-size: $pay-checkbox-size;

		&--checked {
			color: $pay-primary-text;
		}
	}

	&__remark {
		margin-bottom: $pay-remark-margin-bottom;
	}

	&__footer {
		z-index: $pay-footer-z-index;
		height: $pay-footer-height;
		box-shadow: $pay-footer-shadow;
		border-top: 1rpx solid $pay-divider;
	}

	&__footer-label {
		margin-left: $pay-footer-label-margin;
	}

	&__footer-btn {
		padding: 0 $pay-footer-btn-padding-x;
	}

	&__modal-close {
		width: $pay-modal-close-size;
		height: $pay-modal-close-size;
	}

	&__modal-title {
		margin-bottom: $pay-modal-title-margin-bottom;
	}

	&__modal-address {
		max-width: $pay-modal-address-max-width;
	}

	&__modal-change-btn {
		line-height: $pay-modal-change-btn-line-height;
		padding: 0 1em;
		white-space: nowrap;
	}

	&__modal-submit {
		width: 100%;
		line-height: $pay-modal-btn-line-height;
		border-radius: $pay-modal-btn-radius !important;
	}

	/* #021：水卡支付行内的价格说明（需多少水卡 / 对应金额） */
	&__card-price {
		color: var(--caption, #a58168);
		line-height: 1.4;
	}
}
</style>
