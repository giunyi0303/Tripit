<script setup>
import { computed, onMounted, onUnmounted, ref } from 'vue';
import MyListingEdit from './MyListingEdit.vue';

const props = defineProps({ listingId: { type: String, required: true } });
const listing = ref(null);
const state = ref('loading');
const editing = ref(false);
const saved = ref(false);
const canEdit = computed(() => listing.value?.status === 'ON_SALE');

function finishEdit() {
  editing.value = false;
  saved.value = true;
  void load();
}
const productTypes = { STAY: '숙박권', EXPERIENCE: '체험권', TICKET: '이용권' };
const statusLabels = { ON_SALE: '판매 중', SOLD: '판매 완료', EXPIRED: '마감', STOPPED: '판매 중지' };
const dateFormat = new Intl.DateTimeFormat('ko-KR', {
  timeZone: 'Asia/Seoul',
  dateStyle: 'medium',
  timeStyle: 'short',
});
const priceFormat = new Intl.NumberFormat('ko-KR');
let request;

function date(value) {
  const parsed = new Date(value ?? '');
  return Number.isNaN(parsed.getTime()) ? '—' : dateFormat.format(parsed);
}

function price(value) {
  return value == null ? '—' : `${priceFormat.format(value)}원`;
}

const fields = computed(() => {
  const item = listing.value;
  if (!item) return [];
  return [
    { label: '판매가', value: price(item.price) },
    { label: '원가', value: price(item.originalPrice) },
    { label: '이용 시작', value: date(item.usageStartAt) },
    { label: '이용 종료', value: date(item.usageEndAt) },
    { label: '이용 가능 인원', value: `${item.capacity}명` },
    { label: '판매 마감', value: date(item.saleEndsAt) },
  ];
});

async function load() {
  request?.abort();
  const controller = new AbortController();
  request = controller;
  state.value = 'loading';

  try {
    const response = await fetch(`/api/me/products/${props.listingId}`, {
      signal: controller.signal,
      cache: 'no-store',
    });
    if (controller.signal.aborted) return;
    if (response.status === 404 || response.status === 401) {
      state.value = response.status === 404 ? 'missing' : 'signed-out';
      return;
    }
    if (!response.ok) throw new Error('Listing detail unavailable');
    const item = await response.json();
    if (controller.signal.aborted) return;
    listing.value = item;
    state.value = 'ready';
  } catch {
    if (!controller.signal.aborted) state.value = 'error';
  }
}

onMounted(load);
onUnmounted(() => request?.abort());
</script>

<template>
  <section class="listing-detail" aria-label="내 매물 상세">
    <a class="sales-detail-link detail-back" href="#/my/sales">← 내 판매 내역</a>
    <p v-if="state === 'loading'" class="message" role="status">매물 정보를 불러오는 중이에요.</p>
    <p v-else-if="state === 'missing'" class="message">매물을 찾을 수 없어요.</p>
    <div v-else-if="state === 'signed-out'" class="message">
      <p>매물을 보려면 다시 로그인해 주세요.</p>
      <a href="#/login">로그인</a>
    </div>
    <div v-else-if="state === 'error'" class="message" role="alert">
      <p>매물 정보를 불러오지 못했어요.</p>
      <button type="button" @click="load">다시 시도</button>
    </div>
    <MyListingEdit v-else-if="editing" :listing="listing" :listing-id="listingId"
                   @saved="finishEdit" @cancel="editing = false" />
    <article v-else class="profile-card">
      <p v-if="saved" class="listing-saved" role="status">매물을 수정했어요.</p>
      <div class="listing-detail-meta">
        <span>{{ productTypes[listing.type] ?? listing.type }}</span>
        <span class="sales-status" :class="{ 'sales-active': listing.status === 'ON_SALE' }">
          {{ statusLabels[listing.status] ?? listing.status }}
        </span>
      </div>
      <div class="listing-detail-heading">
        <h2>{{ listing.title }}</h2>
        <button v-if="canEdit" type="button" class="profile-secondary"
                @click="saved = false; editing = true">매물 수정</button>
      </div>
      <dl class="profile-fields">
        <div v-for="field in fields" :key="field.label">
          <dt>{{ field.label }}</dt>
          <dd>{{ field.value }}</dd>
        </div>
      </dl>
    </article>
  </section>
</template>
