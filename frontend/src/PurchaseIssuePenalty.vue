<script setup>
import { onUnmounted, ref, watch } from 'vue';
import { sessionRequest } from './security.js';
const props = defineProps({ requestId: String });
const emit = defineEmits(['changed', 'busy']);
const penalty = ref(null);
const loaded = ref(false);
const reason = ref('');
const busy = ref(false);
const error = ref('');
watch(busy, value => emit('busy', value), { flush: 'sync' });
onUnmounted(() => emit('busy', false));
async function load() {
  busy.value = true;
  error.value = '';
  try {
    const response = await fetch(`/api/admin/purchase-issues/${props.requestId}/penalty`, { cache: 'no-store' });
    if (!response.ok) throw new Error();
    const text = await response.text();
    penalty.value = text ? JSON.parse(text) : null;
    loaded.value = true;
  } catch { error.value = '감점 기록을 불러오지 못했어요.'; }
  finally { busy.value = false; }
}
async function reverse() {
  if (!reason.value.trim()) return;
  busy.value = true;
  error.value = '';
  try {
    const response = await sessionRequest(`/api/admin/purchase-issues/${props.requestId}/penalty-reversal`, {
      body: JSON.stringify({ reason: reason.value.trim() }), headers: { 'Content-Type': 'application/json' },
    });
    if (!response.ok) throw new Error();
    await load();
    emit('changed');
  } catch { error.value = '감점 취소에 실패했어요. 현재 기록을 다시 확인해 주세요.'; }
  finally { busy.value = false; }
}
</script>
<template>
  <section class="penalty-panel" aria-label="거래 신뢰도 감점">
    <button type="button" :disabled="busy" @click="load">감점 기록 확인</button>
    <p v-if="error" role="alert">{{ error }}</p>
    <template v-if="loaded">
      <p v-if="!penalty">추가 감점이 없어요.</p>
      <template v-else>
        <p>판매자 {{ penalty.points }}점 감점</p>
        <p v-if="penalty.reversedReason">감점 취소됨 · {{ penalty.reversedReason }}</p>
        <form v-else @submit.prevent="reverse">
          <label :for="`penalty-reason-${requestId}`">감점 취소 사유</label>
          <textarea :id="`penalty-reason-${requestId}`" v-model="reason" maxlength="500" required :disabled="busy" />
          <button :disabled="busy || !reason.trim()">감점 취소</button>
        </form>
      </template>
    </template>
  </section>
</template>
<style scoped>
.penalty-panel { margin-top: 16px; padding-top: 16px; border-top: 1px solid #eee0d3; }
form { display: grid; gap: 8px; }
textarea { font: inherit; resize: vertical; }
</style>
