import { createApp } from 'vue'
import App from './App.vue'
import router from './router'
import '@/styles/index.css'
import '@/styles/chat-layout.less'
import * as ElementPlusIconsVue from '@element-plus/icons-vue'
import ElementPlus from 'element-plus'
import 'element-plus/dist/index.css'
import { createPinia } from 'pinia'

const app = createApp(App)
for (const [key, component] of Object.entries(ElementPlusIconsVue)) {//使用element图标
    app.component(key, component)
}
const pinia = createPinia()
app.use(pinia)
app.use(ElementPlus)
app.use(router)
app.mount('#app')
