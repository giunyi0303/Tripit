<script setup>
import {onMounted, onUnmounted, ref} from 'vue';

const typeLabels = {STAY: '숙박권', EXPERIENCE: '체험권', TICKET: '이용권'};
const won = new Intl.NumberFormat('ko-KR', {
  style: 'currency',
  currency: 'KRW',
  currencyDisplay: 'name',
});

const listings = ref([]);
const status = ref('loading');
let request;

async function loadListings() {
  request?.abort();
  const controller = new AbortController();
  request = controller;
  status.value = 'loading';

  try {
    const response = await fetch('/api/listings?page=0&size=5', {signal: controller.signal});
    if (!response.ok) throw new Error('Listing request failed');

    const data = await response.json();
    if (!Array.isArray(data.items)) throw new Error('Expected a listing array in items');

    if (!controller.signal.aborted) {
      listings.value = data.items;
      status.value = 'ready';
    }
  } catch {
    if (!controller.signal.aborted) status.value = 'error';
  }
}

onMounted(loadListings);
onUnmounted(() => request?.abort());
</script>

<template>
  <main class="container">
    <section class="intro">
      <h1>양도 상품 둘러보기</h1>
      <p>쓰지 못한 여행권을 다른 여행객에게 이어주세요.</p>
    </section>
    <section aria-labelledby="latest-title">
      <h2 id="latest-title">최근 등록된 매물</h2>
      <p v-if="status === 'loading'" role="status">매물을 불러오는 중이에요.</p>
      <div v-else-if="status === 'error'" class="message" role="alert">
        <p>매물 목록을 불러오지 못했어요. Spring 서버가 실행 중인지 확인해 주세요.</p>
        <button type="button" @click="loadListings">다시 시도</button>
      </div>
      <p v-else-if="listings.length === 0" class="message">아직 판매 중인 매물이 없어요.</p>
      <ul v-else class="listings">
        <li v-for="listing in listings" :key="listing.id">
          <img v-if="listing.thumbnailUrl" class="thumbnail" :src="listing.thumbnailUrl" alt=""/>
          <div class="listing-body">
            <span class="type">{{ typeLabels[listing.type] ?? listing.type }}</span>
            <h3>{{ listing.title }}</h3>
            <p v-if="listing.regionName">{{ listing.regionName }}</p>
            <strong>{{ won.format(listing.price) }}</strong>
          </div>
        </li>
      </ul>
    </section>
  </main>
</template>
