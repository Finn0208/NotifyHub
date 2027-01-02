<script setup>
import { ref } from 'vue'
import { RouterLink } from 'vue-router'
import Column from 'primevue/column'
import DataTable from 'primevue/datatable'
import Tag from 'primevue/tag'
import { listMessages } from '@/api/messages'
import { getQuota } from '@/api/quota'
import { getDailyReport } from '@/api/reports'
import BalanceTiles from '@/components/BalanceTiles.vue'
import DailyChart from '@/components/DailyChart.vue'
import SectionContent from '@/components/SectionContent.vue'
import { useSection } from '@/composables/useSection'
import { MESSAGE_STATUSES } from '@/utils/messages'
import { COUNT_FIELDS, formatRate, hasMessages, recentPeriod } from '@/utils/reports'
import { formatDateTime, taipeiToday } from '@/utils/time'

const RECENT_MESSAGES = 5

/** 「今日」與「最近 7 天」使用同一次算出的日期，重新讀取時才一起更新，跨過午夜也不會對不上。 */
const period = ref(null)

const quota = useSection(getQuota)
const daily = useSection(async () => {
  period.value = recentPeriod(taipeiToday())
  const { to } = period.value
  const { items } = await getDailyReport(period.value)
  return { items, today: items.find(({ date }) => date === to) }
})
const messages = useSection(() => listMessages({ page: 0, size: RECENT_MESSAGES }))

quota.load()
daily.load()
messages.load()
</script>

<template>
  <h1>總覽</h1>
  <div class="columns">
    <section data-section="quota">
      <h2>點數</h2>
      <SectionContent v-slot="{ data }" :section="quota" @retry="quota.load()">
        <BalanceTiles :quota="data" />
        <p v-if="data.available === 0 && data.reserved === 0" class="empty">
          目前沒有點數，加值後才能發送。
        </p>
      </SectionContent>
    </section>
    <section data-section="today">
      <h2>今日（{{ period.to }}）</h2>
      <SectionContent v-slot="{ data }" :section="daily" @retry="daily.load()">
        <dl v-if="data.today?.created > 0" class="counts">
          <div v-for="(label, name) in COUNT_FIELDS" :key="name">
            <dt>{{ label }}</dt>
            <dd>{{ data.today[name].toLocaleString('en-US') }}</dd>
          </div>
          <div>
            <dt>送達率</dt>
            <dd>{{ formatRate(data.today.deliveryRate) }}</dd>
          </div>
        </dl>
        <p v-else class="empty">今天還沒有建立訊息。</p>
      </SectionContent>
    </section>
  </div>

  <section data-section="week">
    <h2>最近 7 天（{{ period.from }} 至 {{ period.to }}）</h2>
    <SectionContent v-slot="{ data }" :section="daily" @retry="daily.load()">
      <DailyChart v-if="hasMessages(data.items)" :items="data.items" />
      <p v-else class="empty">最近 7 天還沒有建立訊息。</p>
    </SectionContent>
  </section>

  <section data-section="messages">
    <h2>最近的訊息</h2>
    <SectionContent v-slot="{ data }" :section="messages" @retry="messages.load()">
      <DataTable v-if="data.items.length > 0" :value="data.items" data-key="id" size="small">
        <Column header="編號">
          <template #body="{ data: message }">
            <RouterLink :to="`/messages/${message.id}`">{{ message.id }}</RouterLink>
          </template>
        </Column>
        <Column header="狀態">
          <template #body="{ data: message }">
            <Tag
              :value="MESSAGE_STATUSES[message.status].label"
              :severity="MESSAGE_STATUSES[message.status].severity"
            />
          </template>
        </Column>
        <Column header="號碼" field="phone" />
        <Column header="建立時間">
          <template #body="{ data: message }">{{ formatDateTime(message.createdAt) }}</template>
        </Column>
      </DataTable>
      <p v-else class="empty">還沒有訊息。</p>
    </SectionContent>
  </section>
</template>

<style scoped>
.columns {
  display: grid;
  grid-template-columns: minmax(16rem, 1fr) 2fr;
  gap: 1.5rem;
}

section {
  min-width: 0;
  margin-bottom: 1.5rem;
  padding: 1.25rem;
  border: 1px solid var(--p-surface-200);
  border-radius: 0.5rem;
  background: var(--p-surface-0);
}

h2 {
  margin: 0 0 1rem;
  font-size: 1.125rem;
}

.counts {
  display: flex;
  flex-wrap: wrap;
  gap: 1rem 2rem;
  margin: 0;
}

dt {
  color: var(--p-text-muted-color);
  font-size: 0.875rem;
}

dd {
  margin: 0.25rem 0 0;
  font-size: 1.5rem;
  font-weight: 600;
}

.empty {
  margin: 0.5rem 0 0;
  color: var(--p-text-muted-color);
}
</style>
