import { createApp } from 'vue'
import { createPinia } from 'pinia'
import PrimeVue from 'primevue/config'
import ConfirmationService from 'primevue/confirmationservice'
import ToastService from 'primevue/toastservice'
import Aura from '@primeuix/themes/aura'
import { zh_TW } from 'primelocale/js/zh_TW.js'
import 'primeicons/primeicons.css'

import App from './App.vue'
import './main.css'
import { createAppRouter } from './router'
import { connectSession } from './session'
import { useAuthStore } from './stores/auth'

const app = createApp(App)

app.use(createPinia())
const auth = useAuthStore()
const router = createAppRouter(auth)
connectSession(router, auth)

app.use(PrimeVue, {
  locale: zh_TW,
  theme: { preset: Aura, options: { darkModeSelector: false } },
})
app.use(ConfirmationService)
app.use(ToastService)
app.use(router)

app.mount('#app')
