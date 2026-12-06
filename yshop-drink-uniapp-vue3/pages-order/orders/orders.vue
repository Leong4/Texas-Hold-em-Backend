<template>
	<view class="brand-page orders-list-shell" :style="brandStyle(riverTheme)">
		<uv-navbar
		  :fixed="false"
		  :title="title"
		  left-arrow
		  bg-color="var(--ink)"
		  left-icon-color="var(--gold)"
		  :title-style="{ color: 'var(--gold)' }"
		  @leftClick="$onClickLeft"
		/>
		<view class="container orders-page">
		<view class="orders-page__tabs">
			<uv-tabs :list="tabList" :current="current" @change="change" keyName="name" :scrollable="false" line-color="var(--highlight)" :active-style="{ color: 'var(--gold)' }" :inactive-style="{ color: 'var(--muted)' }"></uv-tabs>
		</view>
		<view class="orders-page__list d-flex flex-column w-100">
			<view class="orders-item" v-for="item in orders" :key="item.orderId" @tap="detail(item.orderId)">
				<list-cell :hover="false" bgcolor="transparent" color="var(--gold)">
					<view class="w-100 d-flex align-items-center">
						<view class="flex-fill d-flex flex-column orders-item__identity">
							<view class="font-size-lg text-color-base orders-item__shop">
								{{ item.shop.name }}
							</view>
							<view class="font-size-sm text-color-assist">{{ customerOrderTypeLabel(item.orderType) }}</view>
							<view class="font-size-sm text-color-assist">订单号：{{ item.id }}</view>
						</view>
						<view class="font-size-lg text-color-primary orders-item__status">
							{{ customerOrderStatusLabel(item) }}
						</view>
					</view>
				</list-cell>
				<list-cell :hover="false" last bgcolor="transparent" color="var(--gold)">
					<view class="w-100 d-flex flex-column">
						<view class="w-100 text-truncate font-size-lg text-color-base orders-item__goods">
							<view class="flex orders-item__goods-row mb-2" v-for="(good, gIndex) in item.cartInfo" :key="good.id || `${good.title}-${gIndex}`">
								<image :src="good.image" mode="aspectFill" class="orders-item__thumb" lazy-load></image>
								<view class="flex flex-column">
									<view class="font-size-medium mt-1 text-color-base">{{ good.title }}</view>
									<view class="font-size-sm mt-1">{{ good.spec }}</view>
									<view class="font-size-sm mt-2">×{{ good.number }}  ¥{{ good.price }}</view>
								</view>
							</view>
						</view>
						<view class="d-flex justify-content-between align-items-center orders-item__meta">
							<view class="font-size-sm text-color-assist">
								{{formatDateTime(item.createTime) }}
							</view>
							<view class="d-flex font-size-sm text-color-base align-items-center">
								<view class="orders-item__summary">共{{ goodsNum(item.cartInfo) }}件商品，实付</view>
								<view class="font-size-lg">{{ orderPaymentLabel(item) }}</view>
							</view>
						</view>
						<view class="d-flex align-items-center justify-content-end orders-item__actions">
							<button
								v-if="canPayOrder(item)"
								class="orders-item__btn orders-item__btn--pay"
								plain
								size="mini"
								:disabled="rowBusy"
								@tap.stop="payOrder(item)"
							>去支付</button>
							<button
								v-if="canPayOrder(item)"
								class="orders-item__btn"
								plain
								size="mini"
								:disabled="rowBusy"
								@tap.stop="cancelOrder(item)"
							>取消订单</button>
							<button
								v-if="canReceiveOrder(item)"
								class="orders-item__btn"
								plain
								size="mini"
								@tap.stop="receive(item)"
				>确认收货</button>
							<button class="orders-item__btn" plain size="mini" @tap.stop="detail(item.orderId)">订单详情</button>
						</view>
					</view>
				</list-cell>
			</view>
		</view>
		<uv-empty v-if="orders.length == 0" mode="order" text-color="var(--muted)" icon-color="var(--caption)"></uv-empty>
		</view>
	</view>
</template>


<script setup>
import {
  ref,
  computed
} from 'vue'
import { useMainStore } from '@/store/store'
import { storeToRefs } from 'pinia'
import { onLoad,onPullDownRefresh,onReachBottom} from '@dcloudio/uni-app'
import { formatDateTime,kmUnit } from '@/utils/util'
import {
  orderGetOrders,
  orderReceive
} from '@/api/order'
import { canReceiveOrder, orderPaymentLabel } from '@/utils/order-status'
import { canPayOrder, customerOrderStatusLabel, customerOrderTypeLabel } from '@/utils/customer-order-display'
import { cancelPendingOrderWithConfirm, payPendingOrder } from '@/utils/order-actions'
import { riverTheme, brandStyle } from '@/config/brand-theme.js'
import { useBrandNavigation } from '@/composables/useBrandNavigation.js'
useBrandNavigation()
const main = useMainStore()
const { isLogin } = storeToRefs(main)
const title = ref('我的订单')

const page = ref(1)
const pageSize = ref(10)
const orders = ref([])
const tabList = ref([{
			type: -1,
			name: '全部',
		}, {
			type: 0,
			name: '待支付',
		}, {
			type: 1,
			name: '进行中'
		}, {
			type: 4,
			name: '已完成'
		}, {
			type: -3,
			name: '退款单'
		}]
)
const current = ref(0)
const type = ref(-1)

const goodsNum = computed(() => { //计算单个饮品添加到购物车的数量
	return (goods) => {
		let num = 0;
		goods.forEach(good => num += parseInt(good.number))
		return num;
	}
})
onLoad(() => {
	if(!isLogin.value) {
		uni.navigateTo({url: '/pages-user/login/login'})
	}
	getOrders(false)
})
onPullDownRefresh(() => {
	 getOrders(false)
})
onReachBottom(() => {
	getOrders(false)
})

// tab栏切换
const change = (e) => {
	type.value = e.type
	getOrders(true)
}

const getOrders = async(isRefresh = false) => {
	uni.showLoading({
		title: '加载中'
	})
	if(isRefresh) {
		orders.value = []
		page.value = 1
	}
	let ordersData = await orderGetOrders({page:page.value, limit:pageSize.value,type:type.value});

	if(ordersData) {
		orders.value = orders.value.concat(ordersData)
		page.value += 1
	}
	uni.stopPullDownRefresh();
	uni.hideLoading()
}
const detail = (id) => {
	uni.navigateTo({
		url: '/pages-order/orders/detail?id=' + id
	})
}
// 确认收到货
const receive  = async(order) => {
	let data = await orderReceive({uni:order.orderId});
	if (data) {
		await getOrders(true)
	}
}

// #021：待支付订单的「去支付」（服务端金额确认 → 拉起微信支付 → 以服务端状态为准）
const rowBusy = ref(false)
const payOrder = async (order) => {
	if (rowBusy.value) return
	rowBusy.value = true
	uni.showLoading({ title: '拉起支付', mask: true })
	try {
		const result = await payPendingOrder(order.orderId)
		if (result.status === 'PAID') {
			uni.showToast({ title: '支付成功', icon: 'success' })
		} else if (result.status === 'DECLINED') {
			uni.showToast({ title: '水卡余额不足，已保留订单', icon: 'none' })
		} else {
			uni.showToast({ title: '支付尚未完成，订单已保留', icon: 'none' })
		}
	} catch (error) {
		uni.showToast({ title: error?.message || '支付未完成，订单已保留', icon: 'none' })
	} finally {
		uni.hideLoading()
		rowBusy.value = false
		await getOrders(true)
	}
}

// #021：取消待支付订单（二次确认 → 服务端释放库存 → 列表即时刷新）
const cancelOrder = async (order) => {
	if (rowBusy.value) return
	rowBusy.value = true
	try {
		const done = await cancelPendingOrderWithConfirm(order.orderId)
		if (done) {
			uni.showToast({ title: '订单已取消，库存已释放', icon: 'none' })
		}
	} catch (error) {
		uni.showToast({ title: error?.message || '取消未成功，请稍后重试', icon: 'none' })
	} finally {
		rowBusy.value = false
		await getOrders(true)
	}
}


</script>

<style lang="scss" scoped>
$orders-list-padding-x: $spacing-row-base;
$orders-list-padding-bottom: 0;
$orders-item-gap: $spacing-row-lg;
$orders-section-gap: $spacing-row-base;
$orders-btn-gap: $spacing-row-base;
$orders-summary-gap: $spacing-row-base;
$orders-thumb-size: 160rpx;
$orders-thumb-radius: 8rpx;

.orders-page {
	--orders-thumb-size: #{$orders-thumb-size};

	&__list {
		padding: $orders-list-padding-x;
		padding-bottom: $orders-list-padding-bottom;
	}

	&__tabs {
		background-color: var(--panel);
	}
}

.orders-list-shell {
	min-height: 100vh;
	background-color: var(--ink);
	color: var(--gold);
}

.orders-item {
	/* v4 卡片化（2026-11-11）：酒卡参考风格——渐变面板+铜描边+投影，与榜单行卡同语言 */
	background: linear-gradient(165deg, #33202a 0%, #2a1720 55%, #251318 100%);
	border: 1rpx solid rgba(185, 133, 80, 0.34);
	border-radius: 28rpx;
	box-shadow: 0 10rpx 26rpx rgba(11, 3, 6, 0.42);
	overflow: hidden;

	&__identity { flex: 1; min-width: 0; overflow-wrap: anywhere; }
	&__status { flex-shrink: 0; white-space: nowrap; margin-left: 16rpx; }
	margin-bottom: $orders-item-gap;

	&__shop {
		margin-bottom: $orders-section-gap;
	}

	&__goods {
		margin-bottom: $orders-section-gap;
	}

	&__thumb {
		flex-shrink: 0;
		width: var(--orders-thumb-size);
		height: var(--orders-thumb-size);
		margin-right: $spacing-row-lg;
		border-radius: $orders-thumb-radius;
	}

	&__meta {
		margin-bottom: $orders-item-gap;
	}

	&__summary {
		margin-right: $orders-summary-gap;
	}

	&__btn + &__btn {
		margin-left: $orders-btn-gap;
	}

	&__btn {
		color: var(--gold);
		background-color: transparent;
		border: 1rpx solid var(--line);
		border-radius: var(--brand-button-radius);

		&::after {
			border: 0;
		}
	}

	/* #021：去支付主按钮（暖金实底，区别于次级描边按钮） */
	&__btn--pay {
		color: #2a1019;
		background: linear-gradient(180deg, #e0b070, #c08a45);
		border-color: transparent;
		font-weight: 600;
	}
}
</style>
