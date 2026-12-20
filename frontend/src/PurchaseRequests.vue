<script setup>
import { computed, onMounted, onUnmounted, ref } from 'vue';
import { sessionPost } from './security.js';

const props = defineProps({ sent: Boolean });
const requests = ref([]);
const status = ref('loading');
const deciding = ref(false);
const decisionError = ref('');
const lifetime = new AbortController();

const productGroups = computed(() => {
  const groups = new Map();
  for (const request of requests.value) {
    if (!groups.has(request.productId)) {
      groups.set(request.productId, {
        productId: request.productId,
        productTitle: request.productTitle,
        productStatus: request.productStatus,
        requests: [],
      });
    }
    groups.get(request.productId).requests.push(request);
  }
  return Array.from(groups.values());
});

const statusLabels = {
  REQUESTED: '수락 대기',
  ACCEPTED: '결제 대기',
  PAID: '양도 대기',
  TRANSFERRED: '인수 확인 대기',
  COMPLETED: '거래 완료',
  REJECTED: '거절됨',
  CANCELED: '취소됨',
  EXPIRED: '기한 만료',
};
const won = new Intl.NumberFormat('ko-KR');
const clock = new Intl.DateTimeFormat('ko-KR', {
  timeZone: 'Asia/Seoul', dateStyle: 'medium', timeStyle: 'short',
});

async function loadRequests() {
  status.value = 'loading';
  try {
    const direction = props.sent ? 'sent' : 'received';
    const response = await fetch(`/api/me/purchase-requests/${direction}`, {
      cache: 'no-store',
      signal: lifetime.signal,
    });

    if (response.status === 401) {
      status.value = 'login';
      return;
    }
    if (!response.ok) throw new Error('Purchase request list failed');

    const items = await response.json();
    if (lifetime.signal.aborted) return;
    if (!Array.isArray(items)) throw new Error('Invalid purchase request list');
    requests.value = items;
    status.value = 'ready';
  } catch {
    if (!lifetime.signal.aborted) status.value = 'error';
  }
}

async function decideRequest(request, action) {
  if (props.sent || deciding.value) return;
  const accept = action === 'accept';
  if (!window.confirm(`${request.buyerNickname}님의 구매 요청을 ${accept ? '수락' : '거절'}할까요?`)) return;

  deciding.value = true;
  decisionError.value = '';
  try {
    const response = await sessionPost(`/api/me/purchase-requests/${request.id}/${action}`, {
      signal: lifetime.signal,
    });
    if (lifetime.signal.aborted) return;
    if (response.status === 401) {
      status.value = 'login';
      return;
    }
    if (response.status === 409) {
      decisionError.value = '이미 처리됐거나 예약할 수 없는 요청이에요.';
    } else if (response.status !== 204) {
      throw new Error('Purchase decision failed');
    }
    await loadRequests();
  } catch {
    if (!lifetime.signal.aborted) decisionError.value = '요청을 처리하지 못했어요. 다시 시도해 주세요.';
  } finally {
    deciding.value = false;
  }
}

onMounted(loadRequests);
onUnmounted(() => lifetime.abort());
</script>

<template>
  <section class="market-panel received-requests" aria-labelledby="received-requests-title">
    <div class="received-heading">
      <h2 id="received-requests-title">{{ sent ? '보낸 구매 요청' : '받은 구매 요청' }}</h2>
      <button v-if="status === 'ready'" type="button" :disabled="deciding" @click="loadRequests">새로고침</button>
    </div>
    <p v-if="decisionError" class="signup-error" role="alert">{{ decisionError }}</p>
    <p v-if="status === 'loading'" role="status">구매 요청을 불러오는 중이에요.</p>
    <p v-else-if="status === 'login'"><a href="#/login">로그인</a>하면 구매 요청을 볼 수 있어요.</p>
    <div v-else-if="status === 'error'" role="alert">
      <p>구매 요청을 불러오지 못했어요.</p>
      <button type="button" @click="loadRequests">다시 시도</button>
    </div>
    <p v-else-if="requests.length === 0">아직 {{ sent ? '보낸' : '받은' }} 구매 요청이 없어요.</p>
    <div v-else class="received-groups">
      <section v-for="group in productGroups" :key="group.productId"
               class="received-group" :aria-labelledby="`request-product-${group.productId}`">
        <header class="received-group-heading">
          <h3 :id="`request-product-${group.productId}`">
            <a :href="`#/products/${group.productId}`">{{ group.productTitle }}</a>
          </h3>
          <span>{{ group.productStatus === 'RESERVED' ? '예약 중 · ' : '' }}요청 {{ group.requests.length }}건</span>
        </header>
        <ul class="received-list">
          <li v-for="request in group.requests" :key="request.id">
            <span class="buyer-avatar" aria-hidden="true">{{ Array.from((sent ? request.sellerNickname : request.buyerNickname) || '')[0] }}</span>
            <div class="received-buyer">
              <span class="buyer-label">{{ sent ? '판매자' : '구매자' }}</span>
              <strong>{{ sent ? request.sellerNickname : request.buyerNickname }}</strong>
              <time :datetime="request.createdAt">{{ clock.format(new Date(request.createdAt)) }}</time>
            </div>
            <div class="received-summary">
              <span class="received-status">{{ statusLabels[request.status] ?? request.status }}</span>
              <span class="received-price">요청가 <strong>{{ won.format(request.priceSnapshot) }}원</strong></span>
            </div>
            <div v-if="!sent && request.status === 'REQUESTED'" class="received-actions">
              <button type="button" class="received-reject" :disabled="deciding"
                      @click="decideRequest(request, 'reject')">거절</button>
              <button type="button" :disabled="deciding || group.productStatus !== 'ON_SALE'"
                      @click="decideRequest(request, 'accept')">수락</button>
            </div>
          </li>
        </ul>
      </section>
    </div>
  </section>
</template>

<style scoped>
.received-heading, .received-group-heading {
  display: flex;
  justify-content: space-between;
  align-items: center;
  gap: 12px;
}
.received-heading h2, .received-heading button, .received-group-heading h3 { margin: 0; }
.received-groups { display: grid; gap: 16px; margin-top: 20px; }
.received-group { border: 1px solid #eee3da; border-radius: 12px; overflow: hidden; }
.received-group-heading { padding: 13px 16px; background: #faf5f0; }
.received-group-heading h3 { min-width: 0; overflow-wrap: anywhere; }
.received-group-heading a { color: #19283a; font-weight: 700; }
.received-group-heading > span { flex-shrink: 0; color: #526071; font-size: 13px; }
.received-list { margin: 0; padding: 0; list-style: none; }
.received-list li {
  display: grid;
  grid-template-columns: auto minmax(0, 1fr) auto;
  align-items: center;
  gap: 12px;
  border-top: 1px solid #eee3da;
  padding: 14px 16px;
}
.buyer-avatar {
  display: grid;
  width: 38px;
  height: 38px;
  place-items: center;
  border-radius: 50%;
  background: #fae9dc;
  color: #923919;
  font-weight: 700;
}
.received-buyer, .received-summary { display: grid; gap: 4px; }
.received-buyer { min-width: 0; overflow-wrap: anywhere; }
.received-buyer strong { color: #19283a; font-size: 16px; }
.buyer-label, .received-buyer time, .received-price { color: #526071; font-size: 12px; }
.received-summary { justify-items: end; }
.received-price strong { color: #19283a; }
.received-status {
  padding: 3px 8px;
  border-radius: 999px;
  background: #fff0e5;
  color: #923919;
  font-size: 12px;
  font-weight: 700;
}
.received-actions { grid-column: 2 / -1; display: flex; justify-content: flex-end; gap: 8px; }
.received-actions button { margin: 0; padding: 6px 12px; font-size: 13px; }
.received-actions .received-reject { background: white; color: #923919; border: 1px solid #dfc2b4; }
@media (max-width: 440px) {
  .received-list li { gap: 8px; padding-inline: 10px; }
  .buyer-avatar { width: 30px; height: 30px; }
  .received-price { text-align: right; }
}
</style>
