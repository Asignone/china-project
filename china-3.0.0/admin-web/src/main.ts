import { createPinia } from 'pinia'
import { createApp } from 'vue'

import ElementPlus from 'element-plus'
import zhCn from 'element-plus/es/locale/lang/zh-cn'
import 'element-plus/dist/index.css'

import '@/styles/main.css'

import App from '@/App.vue'
import { setupHttpHandlers } from '@/bootstrap/httpHandlers'
import router from '@/router'

const app = createApp(App)

app.use(createPinia())
// 必须在任何请求发出前接线，否则首个 401/40302 会无人处理
setupHttpHandlers()
app.use(router)
app.use(ElementPlus, { locale: zhCn })

app.mount('#app')
