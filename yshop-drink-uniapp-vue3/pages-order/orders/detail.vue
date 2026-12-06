<template>
	<view class="brand-page order-detail-shell" :style="brandStyle(riverTheme)">
		<uv-navbar
		  :fixed="false"
		  :title="title"
		  left-arrow
		  bg-color="var(--ink)"
		  left-icon-color="var(--gold)"
		  :title-style="{ color: 'var(--gold)' }"
		  @leftClick="$onClickLeft"
		/>
		<view class="container order-detail-page">
		<view class="order-detail-page__body">
			<view class="order-detail-page__surface">
				<view class="order-detail-section">
					<!-- store info begin -->
					<list-cell :hover="false" bgcolor="var(--panel)" color="var(--gold)">
						<view class="w-100 d-flex align-items-center">
							<view class="d-flex flex-column w-60">
								<view class="w-100 font-size-lg text-color-base text-truncate">{{ order.shop.name }}</view>
							</view>
							<view class="d-flex justify-content-end align-items-center w-40">
								<view class="iconfont-yshop icon-mobile order-detail-page__shop-icon" @click="makePhoneCall(order.shop)"></view>
								<view class="iconfont-yshop icon-location order-detail-page__shop-icon order-detail-page__shop-icon--last" @click="openLocation(order.shop)"></view>
							</view>
						</view>
					</list-cell>
					<!-- store info end -->
					<list-cell :hover="false" padding="50rpx 30rpx" bgcolor="var(--panel)" color="var(--gold)">
						<view class="w-100 d-flex flex-column">
							<view class="order-detail-page__order-summary">
								<view>{{ customerOrderTypeLabel(order.orderType) }}</view>
								<view>{{ customerOrderStatusLabel(order) }}</view>
							</view>
							<!-- goods begin -->
							<view class="w-100 d-flex flex-column position-relative mt-30 order-detail-page__goods-preview">
								<view class="w-100 d-flex align-items-center mb-40" v-for="(good, index) in order.products" :key="good.id || `${good.title}-${index}`">
									<view class="d-flex flex-column w-60 overflow-hidden">
										<view class="font-size-lg text-color-base mb-10 text-truncate">{{ good.title }}</view>
										<view class="font-size-sm text-color-assist text-truncate">{{ good.spec }}</view>
									</view>
									<view class="d-flex w-40 align-items-center justify-content-between pl-30">
										<view class="font-size-base text-color-base">x{{ good.number }}</view>
											<view class="font-size-base text-color-base font-weight-bold order-detail-page__goods-price">￥{{ good.price }}</view>
									</view>
								</view>
							</view>
							<!-- goods end -->
						</view>
					</list-cell>
				</view>
				<view class="order-detail-section">
					<!-- goods begin -->
					<list-cell :hover="false" padding="30rpx 30rpx" bgcolor="var(--panel)" color="var(--gold)">
						<view class="w-100 d-flex flex-column position-relative">
							<view class="w-100 d-flex align-items-center mb-40" v-for="(good, index) in order.cartInfo" :key="good.id || `${good.title}-${index}`">
								<image :src="good.image" mode="aspectFill" class="order-detail-page__thumb" lazy-load></image>
								<view class="d-flex flex-column w-60 overflow-hidden">
									<view class="font-size-lg text-color-base mb-10 text-truncate">{{ good.title }}</view>
									<view class="font-size-sm text-color-assist text-truncate">{{ good.spec }}</view>
								</view>
								<view class="d-flex w-40 align-items-center justify-content-between pl-30">
									<view class="font-size-base text-color-base">x{{ good.number }}</view>
									<view class="font-size-base text-color-base font-weight-bold order-detail-page__goods-price">￥{{ good.price }}</view>
								</view>
							</view>
						</view>
					</list-cell>
					<!-- goods end -->
					<!-- payment and amount begin -->
					<list-cell :hover="false" padding="50rpx 30rpx" bgcolor="var(--panel)" color="var(--gold)">
						<view class="w-100 d-flex flex-column">
							<view class="order-detail-pay-cell">
								<view>支付方式</view>
								<view class="font-weight-bold order-detail-page__value">{{ order.payAsset === 'DRINK_CARD' ? '水卡支付' : order.statusDto.payType }}</view>
							</view>
							<view class="order-detail-pay-cell">
								<view>订单金额</view>
								<view class="font-weight-bold order-detail-page__value">￥{{ order.totalPrice }}</view>
							</view>
							<view class="order-detail-pay-cell">
								<view>优惠金额</view>
								<view class="font-weight-bold order-detail-page__value">￥{{ order.couponPrice }}</view>
							</view>
							<view class="order-detail-pay-cell">
								<view>{{ order.paid === 1 ? '实际支付' : '精确应付' }}</view>
								<view class="font-weight-bold order-detail-page__value">{{ orderPaymentLabel(order) }}</view>
							</view>
						</view>
					</list-cell>
					<!-- payment and amount end -->
				</view>
				<view class="order-detail-section">
					<!-- order info begin -->
					<list-cell :hover="false" padding="50rpx 30rpx" bgcolor="var(--panel)" color="var(--gold)">
						<view class="w-100 d-flex flex-column">
							<view class="order-detail-pay-cell">
								<view>下单时间</view>
								<view class="font-weight-bold order-detail-page__value">{{ formatDateTime(order.createTime )}}</view>
							</view>
							<view class="order-detail-pay-cell">
								<view>下单门店</view>
								<view class="font-weight-bold order-detail-page__value">{{ order.shop.name }}</view>
							</view>
							<view class="order-detail-pay-cell">
								<view>订单号</view>
								<view class="font-weight-bold order-detail-page__value order-detail-page__value--break">{{ order.id }}</view>
							</view>
						</view>
					</list-cell>
					<!-- order info end -->
				</view>
				<!-- order other info begin -->
				<list-cell :hover="false" padding="50rpx 30rpx 20rpx" last bgcolor="var(--panel)" color="var(--gold)">
					<view class="w-100 d-flex flex-column">
						<view class="order-detail-pay-cell">
							<view>备注</view>
							<view class="font-weight-bold order-detail-page__value">{{ order.remark ? order.remark : '无' }}</view>
						</view>
					</view>
				</list-cell>
				<!-- order other info end -->
			</view>
			<view class="fixed-bottom flex justify-end p-2 order-detail-page__actions" v-if="order.paid > 0 && order.refundStatus == 0">
				<view class="mr-1"><uv-button type="success" color="var(--highlight)" :custom-style="{ backgroundColor: 'transparent' }" v-if="order.status < 2" :plain="true" size="small" text="确认收货" @click="receive(order)"></uv-button></view>
				<view v-if="order.payAsset !== 'DRINK_CARD'"><uv-button type="warning" color="var(--highlight)" :custom-style="{ backgroundColor: 'transparent' }" :plain="true" size="small" text="申请退款" @click="refund(order)"></uv-button></view>
				<text v-else class="font-size-sm order-detail-page__aftercare">水卡售后请联系店员核对；线上返卡尚未开通。</text>
			</view>
			<!-- #021 待支付订单的两个出口：去支付 / 取消订单 -->
			<view class="fixed-bottom flex justify-end align-items-center p-2 order-detail-page__actions" v-if="canPayOrder(order)">
				<text class="font-size-sm text-color-assist order-detail-page__pending-note mr-1">15 分钟内未支付将自动取消</text>
				<view class="mr-1"><uv-button type="warning" color="var(--highlight)" :custom-style="{ backgroundColor: 'transparent' }" :plain="true" size="small" text="取消订单" :disabled="detailBusy" @click="cancelPending"></uv-button></view>
				<uv-button type="primary" color="var(--highlight)" size="small" text="去支付" :disabled="detailBusy" @click="payPending"></uv-button>
			</view>
	</view>
	</view>
	</view>
</template>

<script setup>
import {
  ref
} from 'vue'
import { onLoad} from '@dcloudio/uni-app'
import { formatDateTime } from '@/utils/util'
import { orderPaymentLabel } from '@/utils/order-status'
import { canPayOrder, customerOrderStatusLabel, customerOrderTypeLabel } from '@/utils/customer-order-display'
import { cancelPendingOrderWithConfirm, payPendingOrder } from '@/utils/order-actions'
import { riverTheme, brandStyle } from '@/config/brand-theme.js'
import { useBrandNavigation } from '@/composables/useBrandNavigation.js'
import {
  orderDetail,
  orderReceive,
} from '@/api/order'
useBrandNavigation()
const title = ref('订单详情')
const detailBusy = ref(false)
const order = ref({
	shop:{name:''},
	statusDto:{payType:''}
})

onLoad((option) => {
	detail(option.id);
})

const detail =  async(id) => {
	let data = await orderDetail(id);
	if (data) {
		order.value = data;
	}
}

// #021 待支付订单：去支付（服务端金额确认 → 拉起微信支付 → 以服务端状态为准）
const payPending = async () => {
	if (detailBusy.value) return
	detailBusy.value = true
	try {
		const result = await payPendingOrder(order.value.orderId)
		if (result.status === 'PAID') {
			uni.showToast({ title: '支付成功', icon: 'success' })
		} else if (result.status === 'DECLINED') {
			uni.showToast({ title: '水卡余额不足，订单已保留', icon: 'none' })
		} else {
			uni.showToast({ title: '支付尚未完成，订单已保留', icon: 'none' })
		}
	} catch (error) {
		uni.showToast({ title: error?.message || '支付未完成，订单已保留', icon: 'none' })
	} finally {
		detailBusy.value = false
		await detail(order.value.orderId)
	}
}

// #021 待支付订单：取消（二次确认 → 服务端释放库存 → 详情即时刷新为已取消）
const cancelPending = async () => {
	if (detailBusy.value) return
	detailBusy.value = true
	try {
		const done = await cancelPendingOrderWithConfirm(order.value.orderId)
		if (done) {
			uni.showToast({ title: '订单已取消，库存已释放', icon: 'none' })
		}
	} catch (error) {
		uni.showToast({ title: error?.message || '取消未成功，请稍后重试', icon: 'none' })
	} finally {
		detailBusy.value = false
		await detail(order.value.orderId)
	}
}
const openLocation = () => {
	let shop = order.value.shop;
	uni.openLocation({
		address: shop.addressMap + shop.address + " " + shop.name,
		latitude: parseFloat(shop.lat),
		longitude: parseFloat(shop.lng),
		fail(res) {
			console.log(res);
		}
	});
}
const makePhoneCall = () =>{
	let shop = order.value.shop;
	uni.makePhoneCall({
		phoneNumber: shop.mobile,
		fail(res) {
			console.log(res)
		}
	})
}

// 确认收到货
const receive  = async(order) => {
	let data = await orderReceive({uni:order.orderId});
	if (data) {
		await detail(order.orderId)
	}
}
//提交退款
const refund = (order) => {
	uni.navigateTo({
		url: '/pages-order/orders/refund?orderId=' + order.orderId + '&payPrice=' + order.payPrice + '&totalPrice=' + order.totalPrice
	})
}

</script>

<style lang="scss" scoped>
$order-detail-padding: $spacing-row-base;
$order-detail-body-padding-bottom: 160rpx;
$order-detail-thumb-size: 120rpx;
$order-detail-thumb-radius: 8rpx;
$order-detail-pay-cell-gap: 40rpx;
$order-detail-sort-num-size: 64rpx;
$order-detail-section-notch: 30rpx;
$order-detail-section-notch-offset: 15rpx;
$order-detail-steps-icon-size: 60rpx;
$order-detail-steps-img-size: 80rpx;
$order-detail-steps-margin-y: 30rpx;
$order-detail-steps-label-gap: $spacing-col-sm;
$order-detail-shop-icon-size: 45rpx;
$order-detail-shop-icon-gap: 40rpx;
$order-detail-goods-offset: -40rpx;
$order-detail-steps-line-height: 2rpx;

@mixin order-detail-section-notch {
	content: '';
	position: absolute;
	bottom: calc(-1 * #{$order-detail-section-notch-offset});
	z-index: 10;
	width: $order-detail-section-notch;
	height: $order-detail-section-notch;
	background-color: var(--ink);
	border-radius: $border-radius-circle;
}

/* #ifdef H5 */
page {
	min-height: 100%;
	background-color: var(--ink);
}
/* #endif */

.order-detail-page {
	padding: $order-detail-padding;
	--order-detail-thumb-size: #{$order-detail-thumb-size};
	background-color: var(--ink);

	&__body {
		padding-bottom: calc(#{$order-detail-body-padding-bottom} + env(safe-area-inset-bottom));
	}

	&__surface {
		/* v4 卡片化（2026-11-11）：铜描边圆角面板，与订单列表卡同语言 */
		background-color: var(--ink);
		border: 1rpx solid rgba(185, 133, 80, 0.34);
		border-radius: 28rpx;
		box-shadow: 0 10rpx 26rpx rgba(11, 3, 6, 0.42);
		overflow: hidden;
	}

	&__thumb {
		flex-shrink: 0;
		width: var(--order-detail-thumb-size);
		height: var(--order-detail-thumb-size);
		margin-right: $spacing-row-lg;
		border-radius: $order-detail-thumb-radius;
	}

	&__goods-price {
		min-width: 0;
		max-width: 100%;
		text-align: right;
		overflow-wrap: anywhere;
		word-break: break-word;
	}

	&__value {
		flex: 0 1 auto;
		min-width: 0;
		max-width: 65%;
		text-align: right;
		overflow-wrap: anywhere;
		word-break: break-word;

		&--break {
			word-break: break-all;
		}
	}

	&__actions {
		display: flex;
		flex-wrap: wrap;
		align-items: center;
		padding-bottom: calc(16rpx + env(safe-area-inset-bottom));
		background-color: var(--panel);
		border-top: 1rpx solid var(--line);
	}

	&__aftercare {
		color: var(--muted);
	}

	&__sort-num {
		font-size: $order-detail-sort-num-size;
		font-weight: bold;
		color: $text-color-base;
		line-height: 2;
	}

	&__shop-icon {
		font-size: $order-detail-shop-icon-size;
		color: var(--highlight);

		&--last {
			margin-right: 0;
		}

		&:not(&--last) {
			margin-right: $order-detail-shop-icon-gap;
		}
	}

	&__goods-preview {
		margin-bottom: $order-detail-goods-offset;
	}

	.iconfont-yshop {
		color: var(--highlight);
	}
}

.order-detail-shell {
	min-height: 100vh;
	background-color: var(--ink);
	color: var(--gold);
}

.order-detail-section {
	position: relative;

	&::before {
		@include order-detail-section-notch;
		left: calc(-1 * #{$order-detail-section-notch-offset});
	}

	&::after {
		@include order-detail-section-notch;
		right: calc(-1 * #{$order-detail-section-notch-offset});
	}
}

.order-detail-pay-cell {
	display: flex;
	align-items: center;
	justify-content: space-between;
	width: 100%;
	margin-bottom: $order-detail-pay-cell-gap;
	font-size: $font-size-base;
	color: var(--gold);

	> view:first-child {
		flex: 0 0 auto;
		margin-right: $spacing-row-base;
	}

	&:last-child {
		margin-bottom: 0;
	}
}

.order-detail-steps {
	&__icons {
		display: flex;
		margin: $order-detail-steps-margin-y 0;
	}

	&__icon-item {
		flex: 1;
		display: flex;
		align-items: center;
		justify-content: center;

		image {
			width: $order-detail-steps-img-size;
			height: $order-detail-steps-img-size;
		}
	}

	&__icon--inactive {
		color: $text-color-assist;
	}

	&__labels {
		display: flex;
		margin-bottom: $order-detail-pay-cell-gap;
	}

	&__label {
		flex: 1;
		display: flex;
		align-items: center;
		justify-content: center;
		font-size: $font-size-base;
		color: $text-color-assist;

		&--active {
			font-weight: bold;
			color: $text-color-base;

			.order-detail-steps__line {
				background-color: $text-color-base;
			}
		}
	}

	&__line {
		flex: 1;
		height: $order-detail-steps-line-height;
		background-color: $text-color-assist;
		transform: scaleY(0.5);

		&--transparent {
			background-color: transparent;
		}
	}

	&__text {
		margin: 0 $order-detail-steps-label-gap;
	}

	.icon-lamp,
	.icon-daojishi,
	.icon-takeout,
	.icon-doorbell {
		font-size: $order-detail-steps-icon-size;
	}
}
</style>
