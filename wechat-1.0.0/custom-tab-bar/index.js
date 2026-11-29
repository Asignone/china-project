Component({
  data: {
    selected: 0,
    safeAreaBottom: 0,
    list: [
      { pagePath: '/pages/index/index', text: '首页', icon: '⌂' },
      { pagePath: '/pages/category/category', text: '市集', icon: '⌕' },
      { pagePath: '/pages/cart/cart', text: '购物车', icon: '⚲' },
      { pagePath: '/pages/profile/profile', text: '我的', icon: '☺' }
    ]
  },

  attached() {
    const sys = wx.getSystemInfoSync();
    this.setData({ safeAreaBottom: sys.safeAreaInsets ? sys.safeAreaInsets.bottom : 0 });
  },

  methods: {
    switchTab(e) {
      const { path, index } = e.currentTarget.dataset;
      if (this.data.selected === index) return;
      wx.switchTab({ url: path });
      this.setData({ selected: index });
    }
  }
});
