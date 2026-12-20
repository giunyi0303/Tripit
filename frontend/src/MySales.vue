<script setup>
import { onMounted, onUnmounted, ref } from 'vue';

const listings = ref([]);
const state = ref('loading');
const statusLabels = { ON_SALE: '판매 중', SOLD: '판매 완료', RESERVED: '예약 중', EXPIRED: '마감' };
const priceFormat = new Intl.NumberFormat('ko-KR');
const dateFormat = new Intl.DateTimeFormat('ko-KR', {
  timeZone: 'Asia/Seoul',
  dateStyle: 'medium',
  timeStyle: 'short',
});
let request;

function formatDeadline(value) {
  const date = new Date(value ?? '');
  return Number.isNaN(date.getTime()) ? '—' : dateFormat.format(date);
}

async function loadSales() {
  request?.abort();
  const controller = new AbortController();
  request = controller;
  state.value = 'loading';
  try {
    const response = await fetch('/api/me/products', { signal: controller.signal, cache: 'no-store' });
    if (controller.signal.aborted) return;
    if (response.status === 401) {
      state.value = 'signed-out';
      return;
    }
    if (!response.ok) throw new Error('Sales lookup failed');
    const result = await response.json();
    if (!Array.isArray(result)) throw new Error('Expected a listing array');
    if (!controller.signal.aborted) {
      listings.value = result;
      state.value = 'ready';
    }
  } catch {
    if (!controller.signal.aborted) state.value = 'error';
  }
}

onMounted(loadSales);
onUnmounted(() => request?.abort());
</script>

<template>
  <section aria-labelledby="sales-title">
    <div class="sales-heading">
      <div>
        <h2 id="sales-title">내 판매 내역</h2>
        <p v-if="state === 'ready'">전체 {{ listings.length }}건</p>
      </div>
      <a class="sales-add" href="#/sell">새 매물 등록</a>
    </div>
    <p v-if="state === 'loading'" class="message" role="status">판매 내역을 불러오는 중이에요.</p>
    <div v-else-if="state === 'signed-out'" class="message">
      <p>판매 내역을 보려면 다시 로그인해 주세요.</p>
      <a href="#/login">로그인</a>
    </div>
    <div v-else-if="state === 'error'" class="message" role="alert">
      <p>판매 내역을 불러오지 못했어요.</p>
      <button type="button" @click="loadSales">다시 시도</button>
    </div>
    <p v-else-if="!listings.length" class="message">등록한 매물이 없어요.</p>
    <div v-else class="sales-table">
      <table aria-labelledby="sales-title">
        <thead><tr><th scope="col">상품명</th><th scope="col">판매가</th><th scope="col">상태</th><th scope="col">판매 마감</th></tr></thead>
        <tbody>
          <tr v-for="listing in listings" :key="listing.id">
            <th scope="row"><a class="sales-detail-link" :href="`#/my/sales/${listing.id}`">{{ listing.title }}</a></th>
            <td class="sales-price">{{ priceFormat.format(listing.price) }}원</td>
            <td><span class="sales-status" :class="{ 'sales-active': listing.status === 'ON_SALE' }">{{ statusLabels[listing.status] ?? listing.status }}</span></td>
            <td class="sales-time"><time :datetime="listing.saleEndsAt">{{ formatDeadline(listing.saleEndsAt) }}</time></td>
          </tr>
        </tbody>
      </table>
    </div>
  </section>
</template>
