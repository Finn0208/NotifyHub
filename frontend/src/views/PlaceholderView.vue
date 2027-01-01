<script setup>
import { useRoute } from 'vue-router'

const route = useRoute()
</script>

<template>
  <h1>{{ route.meta.title }}</h1>
  <p>此功能尚未實作。</p>
</template>
