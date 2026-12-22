<script setup>
import { onMounted, onUnmounted, ref, watch } from 'vue';
const props = defineProps({ version: Number });
const counts = ref(null);
const error = ref('');
const loading = ref(false);
const lifetime = new AbortController();
let requestVersion = 0;
let timer;
async function load() {
  const version = ++requestVersion;
  loading.value = true;
  try {
    const response = await fetch('/api/admin/overview', { cache: 'no-store', signal: lifetime.signal });
    if (!response.ok) throw new Error();
    const data = await response.json();
    if (version !== requestVersion || lifetime.signal.aborted) return;
    counts.value = data;
    error.value = '';
  } catch {
    if (version === requestVersion && !lifetime.signal.aborted) error.value = '처리 대기 건수를 불러오지 못했어요.';
  } finally {
    if (version === requestVersion) loading.value = false;
  }
}
function refreshVisible() {
  if (!document.hidden) load();
}
watch(() => props.version, load, { immediate: true });
onMounted(() => {
  timer = setInterval(refreshVisible, 30000);
  document.addEventListener('visibilitychange', refreshVisible);
});
onUnmounted(() => {
  clearInterval(timer);
  document.removeEventListener('visibilitychange', refreshVisible);
  lifetime.abort();
});
</script>
<template>
  <section class="container pending-counts" aria-label="신고 처리 대기" :aria-busy="loading">
    <template v-if="counts">
      <a href="#/admin/purchase-issues?filter=SUBMITTED">접수됨 <strong>{{ counts.submitted }}</strong></a>
      <a href="#/admin/purchase-issues?filter=IN_REVIEW">검토 중 <strong>{{ counts.inReview }}</strong></a>
      <a href="#/admin/purchase-issues?filter=REFUND_APPROVED">환불 확인 필요 <strong>{{ counts.refundPending }}</strong></a>
    </template>
    <p v-if="error" role="status">{{ error }}</p>
    <button v-if="error" type="button" :disabled="loading" @click="load">다시 조회</button>
  </section>
</template>
<style scoped>
.pending-counts { display: flex; flex-wrap: wrap; gap: 12px; padding-block: 18px; border-bottom: 1px solid #ecdfd5; }
a { display: flex; align-items: center; gap: 18px; padding: 12px 18px; border: 1px solid #ecdfd5;
  border-radius: 12px; text-decoration: none; color: #253448; background: #fff; }
strong { margin: 0; color: #ad431e; font-size: 20px; }
button { margin: 0; }
</style>
