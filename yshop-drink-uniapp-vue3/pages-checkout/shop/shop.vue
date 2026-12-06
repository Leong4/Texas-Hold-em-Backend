<template>
	<uv-navbar
	  :fixed="false"
	  :title="title"
	  left-arrow
	  @leftClick="$onClickLeft"
	/>
	<view class="shop-page">
		<view class="shop-page__search">
			<uv-search v-model="keywork" @custom="search(keywork)"></uv-search>
		</view>
		<view v-for="(item,index) in list" :key="index" class="shop-page__item">
			<uni-card @click="choice(item)" :border="item.id == store.id" :title="item.name" :thumbnail="item.image" :thumb-width="80" :sub-title="item.status_text">
				<view class="shop-page__body">
					<view class="shop-page__info">
						<view>距离您 {{kmUnit(item.dis)}}</view>
						<view>{{item.addressMap + ' ' + item.address}}</view>
						<view>营业时间 {{formatDateTime(item.startTime,'hh:mm')}} - {{formatDateTime(item.endTime,'hh:mm')}}</view>
					</view>
					<view class="shop-page__actions">
						<uv-button @click="openLocation(item)">导航</uv-button>
						<uv-button @click="call(item.mobile)">致电</uv-button>
					</view>
				</view>
			</uni-card>
		</view>
	</view>
</template>

<script setup>
import {
  ref
} from 'vue'
import { useMainStore } from '@/store/store'
import { storeToRefs } from 'pinia'
import { onLoad,onShow ,onPullDownRefresh,onHide} from '@dcloudio/uni-app'
import { formatDateTime,kmUnit,prePage } from '@/utils/util'
import {
  shopNearby,
  menuGoods
} from '@/api/goods'
import {
  shopGetList
} from '@/api/market'
const main = useMainStore()
const { store,location } = storeToRefs(main)
const title = ref('店铺')
const list = ref([])
const keywork = ref('')
const page = ref(1)
const pagesize = ref(10)
	
onLoad(() => {
	getShop();
})

const getShop = async(keywork = '') => {
	let data = await shopGetList({
		lat: location.value.latitude ? location.value.latitude : 0,
		lng: location.value.longitude ? location.value.longitude : 0,
		kw: keywork,
		shop_id: 0
	});
	if (data) {
		//console.log(data);
		if (page.value == 1) {
			list.value = data;
		} else {
			for(let i in data) {
				list.value.push(data[i]);
			}
		}
	}
}
//打开定位
const openLocation = (shop) => {
	//console.log(shop);
	uni.openLocation({
		latitude: parseFloat(shop.lat),
		longitude: parseFloat(shop.lng),
		name:shop.name,
		address: shop.addressMap + shop.address,
		fail: (res) => {
			console.log(res);
		}
	})
}
// 打电话
const call = (mobile) => {
	uni.makePhoneCall({
		phoneNumber:mobile
	})
}
// 搜索按钮
const search = (keywork) => {
	page.value = 1;
	getShop(keywork);
}
// 选中店铺
const choice = (shop) => {
	main.SET_STORE(shop);
	uni.$emit('refreshMenu')
	// #017 B 级：tabBar 已移除，switchTab 会失败；切到 shell 的菜单 tab
	main.SET_SHELL_TAB('menu')
	uni.reLaunch({ url: '/pages/shell/shell' });
}

	
</script>

<style lang="scss">
$shop-page-search-margin: $spacing-row-lg;
$shop-page-info-padding-left: 6rpx;
$shop-page-actions-width: 20%;
$shop-page-actions-gap: $spacing-col-sm;

.shop-page {
	--shop-page-search-margin: #{$shop-page-search-margin};
	--shop-page-info-padding-left: #{$shop-page-info-padding-left};
	--shop-page-actions-width: #{$shop-page-actions-width};
	--shop-page-actions-gap: #{$shop-page-actions-gap};

	&__search {
		margin: var(--shop-page-search-margin);
	}

	&__body {
		display: flex;
		align-items: flex-start;
	}

	&__info {
		flex: 1;
		min-width: 0;
		padding-left: var(--shop-page-info-padding-left);
	}

	&__actions {
		flex: 0 0 var(--shop-page-actions-width);
		display: flex;
		flex-direction: column;
		gap: var(--shop-page-actions-gap);
	}
}
</style>
