<script setup>
import { computed, onMounted, onUnmounted, reactive, ref } from 'vue';
import { discountPercent } from './productPrice.js';
import { dateRange } from './courseFormat.js';
import { deadlineText, kstParts, remaining, sceneOfListing, statusLabels, typeLabels } from './myListing.js';
import CourseArt from './CourseArt.vue';
import CourseIcon from './CourseIcon.vue';

const listings = ref([]);
const state = ref('loading');
const priceFormat = new Intl.NumberFormat('ko-KR');
const failedPhotos = reactive(new Set());
let request;

const hasPhoto = listing => Boolean(listing.thumbnailUrl) && !failedPhotos.has(listing.thumbnailUrl);
const typeIcon = { STAY: 'bed', TICKET: 'ticket', EXPERIENCE: 'umbrella' };
// "12월 25일(금)", 여러 날이면 "12월 25일(금) ~ 26일(토)"
function usageText(listing) {
  const start = kstParts(listing.usageStartAt);
  const end = kstParts(listing.usageEndAt);
  if (!start) return '';
  return dateRange(start.ymd, end && end.ymd !== start.ymd ? end.ymd : undefined, true);
}
const items = computed(() => listings.value.map(listing => {
  const percent = discountPercent(listing.originalPrice, listing.price);
  return { listing, left: remaining(listing), percent, saved: percent === null ? 0 : listing.originalPrice - listing.price, usage: usageText(listing) };
}));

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
    <div class="mp-head">
      <h2 id="sales-title">내 판매 내역<em v-if="state === 'ready' && listings.length" class="mp-count">{{ listings.length }}</em></h2>
      <a v-if="state !== 'ready' || listings.length" class="mp-btn mp-btn-primary" href="#/sell"><CourseIcon name="plus" :size="18" />새 매물 등록</a>
    </div>
    <p v-if="state === 'loading'" class="mp-note" role="status">판매 내역을 불러오는 중이에요.</p>
    <div v-else-if="state === 'signed-out'" class="mp-note">
      <p>판매 내역을 보려면 다시 로그인해 주세요.</p>
      <a class="mp-link" href="#/login">로그인</a>
    </div>
    <div v-else-if="state === 'error'" class="mp-note" role="alert">
      <p>판매 내역을 불러오지 못했어요.</p>
      <button type="button" class="mp-btn mp-btn-outline" @click="loadSales">다시 시도</button>
    </div>
    <div v-else-if="!listings.length" class="mp-empty">
      <span class="mp-empty-art" aria-hidden="true"><i></i><b></b><b></b></span>
      <h3>아직 등록한 매물이 없어요</h3>
      <p>못 가게 된 여행이 있다면 필요한 사람에게 넘겨주세요.</p>
      <a class="mp-btn mp-btn-primary" href="#/sell"><CourseIcon name="plus" :size="18" />새 매물 등록</a>
    </div>
    <ul v-else class="mp-sales">
      <li v-for="{ listing, left, percent, saved, usage } in items" :key="listing.id" class="mp-sale">
        <div class="mp-sale-art">
          <img v-if="hasPhoto(listing)" :src="listing.thumbnailUrl" alt="" loading="lazy" @error="failedPhotos.add(listing.thumbnailUrl)">
          <CourseArt v-else :scene="sceneOfListing(listing)" />
          <b v-if="left.text && listing.status === 'ON_SALE'" class="mp-sale-badge" :class="{ 'mp-hot': left.hot }">{{ left.text }}</b>
        </div>
        <div class="mp-sale-body">
          <p v-if="usage || listing.capacity" class="mp-sale-meta">
            <span v-if="usage"><CourseIcon name="calendar" :size="16" />{{ usage }}</span>
            <span v-if="listing.capacity"><CourseIcon name="people" :size="16" />{{ listing.capacity }}명</span>
          </p>
          <h3><a class="mp-sale-link" :href="`#/my/sales/${listing.id}`">{{ listing.title }}</a></h3>
          <ul class="mp-sale-items">
            <li>
              <span class="mp-item-icon"><CourseIcon :name="typeIcon[listing.type] ?? 'pin'" :size="16" /></span>{{ typeLabels[listing.type] ?? '매물' }}
              <span class="mp-status" :class="{ 'mp-status-on': listing.status === 'ON_SALE' }">{{ statusLabels[listing.status] ?? listing.status }}</span>
            </li>
            <li><span class="mp-item-icon"><CourseIcon name="clock" :size="16" /></span><time :datetime="listing.saleEndsAt">{{ deadlineText(listing.saleEndsAt) }}</time></li>
          </ul>
        </div>
        <div class="mp-sale-price">
          <div class="mp-sale-amount">
            <del v-if="percent !== null">{{ priceFormat.format(listing.originalPrice) }}원</del>
            <strong>{{ priceFormat.format(listing.price) }}원</strong>
            <span v-if="percent !== null"><b>{{ percent }}% 할인</b>{{ priceFormat.format(saved) }}원 절약</span>
          </div>
          <a class="mp-sale-go" :href="`#/my/sales/${listing.id}`" :aria-label="`${listing.title} 상세 보기`">상세 보기</a>
        </div>
      </li>
    </ul>
  </section>
</template>
