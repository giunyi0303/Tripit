<script setup>
import {computed, onMounted, onUnmounted, ref} from 'vue';
import { discountPercent } from './productPrice.js';
import { isTourPhoto, tourPhotoCredit } from './photoCredit.js';
import './Market.css';
import banner from './assets/coast-banner.png';

const typeLabels = {STAY: '숙박권', EXPERIENCE: '체험권', TICKET: '이용권'};
const won = new Intl.NumberFormat('ko-KR');

const listings = ref([]);
const status = ref('loading');
const query = ref('');
const searchTerm = ref('');
const typeFilter = ref('');
const filteredListings = computed(() => listings.value.filter(listing => {
  const searchable = [listing.title, listing.regionName, typeLabels[listing.type]];
  return searchable.some(value => value?.toLowerCase().includes(searchTerm.value));
}));

function search() {
  searchTerm.value = query.value.trim().toLowerCase();
}

function filterType(type) {
  typeFilter.value = typeFilter.value === type ? '' : type;
  query.value = '';
  searchTerm.value = '';
  void loadListings();
}

function discount(listing) {
  return discountPercent(listing.originalPrice, listing.price);
}
let request;

async function loadListings() {
  request?.abort();
  const controller = new AbortController();
  request = controller;
  status.value = 'loading';

  try {
    const params = new URLSearchParams({ page: 0, size: 5 });
    if (typeFilter.value) params.set('type', typeFilter.value);
    const response = await fetch(`/api/products?${params}`, {signal: controller.signal});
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
  <main class="market-container market-page market-home">
    <section class="market-hero" :style="{ '--banner': `url(${banner})` }">
      <span class="market-eyebrow">Traveler's Market</span>
      <h1>아끼는 여행, 더 특별하게 이어가요</h1>
      <p>사용하지 못한 숙박권·체험권을 사고팔고,<br>나에게 맞는 여행을 찾아보세요.</p>
      <form class="market-search" role="search" @submit.prevent="search">
        <input v-model="query" type="search" aria-label="최근 매물 검색" placeholder="최근 매물에서 지역, 상품명 검색" @search="search">
        <button type="submit">검색</button>
      </form>
    </section>

    <div class="market-shortcuts">
      <button v-for="(label, type) in typeLabels" :key="type" type="button"
              :aria-pressed="typeFilter === type" @click="filterType(type)">
        <span class="market-shortcut-icon" aria-hidden="true">{{ type === 'STAY' ? '▤' : type === 'EXPERIENCE' ? '◇' : '▱' }}</span>
        {{ label }}
      </button>
      <a href="#/courses"><span class="market-shortcut-icon" aria-hidden="true">✧</span>AI 코스 추천</a>
    </div>

    <section class="market-listing-section" aria-labelledby="latest-title">
      <h2 id="latest-title">{{ typeLabels[typeFilter] || '최근 등록된 매물' }}</h2>
      <p v-if="status === 'loading'" role="status">매물을 불러오는 중이에요.</p>
      <div v-else-if="status === 'error'" class="market-panel" role="alert">
        <p>매물 목록을 불러오지 못했어요.</p>
        <button type="button" @click="loadListings">다시 시도</button>
      </div>
      <p v-else-if="filteredListings.length === 0" class="market-panel">
        {{ searchTerm ? '최근 매물에 검색 결과가 없어요.' : '표시할 판매 중 매물이 없어요.' }}
      </p>
      <ul v-else class="market-listings">
        <li v-for="listing in filteredListings" :key="listing.id" class="market-listing-card">
          <a class="market-listing-link" :href="`#/products/${listing.id}`">
            <img v-if="listing.thumbnailUrl" class="market-card-image" :src="listing.thumbnailUrl" alt="">
            <div v-else class="market-card-image market-card-placeholder" aria-hidden="true">{{ typeLabels[listing.type] ?? listing.type }}</div>
            <div class="listing-body">
              <span class="type">{{ typeLabels[listing.type] ?? listing.type }}</span>
              <h3>{{ listing.title }}</h3>
              <p v-if="listing.regionName">{{ listing.regionName }}</p>
              <div class="market-price">
                <span v-if="discount(listing) !== null">{{ discount(listing) }}%</span>
                <strong>{{ won.format(listing.price) }}원</strong>
                <del v-if="discount(listing) !== null">{{ won.format(listing.originalPrice) }}원</del>
              </div>
            </div>
          </a>
        </li>
      </ul>
      <p v-if="filteredListings.some(listing => isTourPhoto(listing.thumbnailUrl))"><small>매물 {{ tourPhotoCredit }} (근처 장소 사진)</small></p>
    </section>
    <section class="market-course-callout">
      <div><h2>AI 맞춤 여행 코스 추천</h2><p>날짜, 인원, 예산에 맞는 여행 일정</p></div>
      <a class="market-button" href="#/courses">코스 추천 보기 →</a>
    </section>
  </main>
</template>
