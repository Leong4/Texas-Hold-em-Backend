// 毛玻璃浮动 Dock tabBar（2026-11-10 店主需求）。仅微信端生效（pages.json tabBar.custom=true）。
// 页面在 onShow 里通过 getTabBar().setData({ selected }) 同步高亮。
Component({
  data: {
    selected: 0,
    list: [
      { pagePath: '/pages/index/index', text: '发现', icon: '/static/images/tabBar/index-warm.png', activeIcon: '/static/images/tabBar/index-gold.png' },
      { pagePath: '/pages/menu/menu', text: '菜单', icon: '/static/images/tabBar/drink-warm.png', activeIcon: '/static/images/tabBar/drink-gold.png' },
      { pagePath: '/pages/ranks/index', text: '排行榜', icon: '/static/images/tabBar/rank-warm.png', activeIcon: '/static/images/tabBar/rank-gold.png' },
      { pagePath: '/pages/mine/mine', text: '我的', icon: '/static/images/tabBar/mine-warm.png', activeIcon: '/static/images/tabBar/mine-gold.png' },
    ],
  },
  methods: {
    switchTab(event) {
      const { path, index } = event.currentTarget.dataset
      if (this.data.selected === index) return
      this.setData({ selected: index })
      wx.switchTab({ url: path })
    },
  },
})
