const storage = require('./core/storage');
// app.js — 执瓷陶瓷手工艺品电商小程序
App({
  globalData: {
    // 认证分级：认证 / 优选 / 大师（方案里的匠人信任体系）
    certLevels: ['认证匠人', '优选匠人', '陶瓷大师'],
    cart: [], // { id, count, checked }
    favCount: 0,
    hasAuth: false
  },

  onLaunch() {
    // T0-8：先把旧的平坦 key（zhichi_cart…）迁到作用域 key（zhichi:u{uid}:cart…），
    // 只执行一次（内部有标记，幂等）。必须在读取任何缓存之前完成。
    const migration = storage.migrateLegacyKeys();
    if (migration && !migration.skipped && migration.removed) {
      console.log('[storage] 旧缓存迁移完成', migration);
    }

    // 从本地缓存恢复购物车与登录态（按当前用户作用域读取）
    const cart = storage.get('cart') || [];
    const user = storage.get('user') || null;
    this.globalData.cart = cart;
    this.globalData.user = user;
    this.globalData.hasAuth = !!user;
  },

  // 购物车 = 全局缓存 + 本地持久化，保证多页面同步
  setCart(cart) {
    this.globalData.cart = cart;
    storage.set('cart', cart);
    // 通知各页面刷新角标（购物车 tab 徽标）
    const pages = getCurrentPages();
    pages.forEach((p) => {
      if (typeof p.onCartChanged === 'function') {
        p.onCartChanged && p.onCartChanged(cart);
      }
    });
  },

  getUser() {
    return storage.get('user') || null;
  },

  setUser(user) {
    storage.set('user', user);
    this.globalData.user = user;
    this.globalData.hasAuth = !!user;
  },

  logout() {
    storage.remove('user');
    this.globalData.user = null;
    this.globalData.hasAuth = false;
    // 购物车属于用户私有数据，登出后不能留在内存里给下一个账号看到
    this.globalData.cart = [];
  }
});
