<script setup>
import { computed, onMounted, onUnmounted, reactive, ref } from 'vue';
import { discountPercent } from './productPrice.js';
import { dateTimeText, deadlineText, deliveryLabels, remaining, sceneOfListing, statusLabels, typeLabels } from './myListing.js';
import CourseArt from './CourseArt.vue';
import CourseIcon from './CourseIcon.vue';
import MyListingEdit from './MyListingEdit.vue';

const props = defineProps({ listingId: { type: String, required: true } });
const listing = ref(null);
const state = ref('loading');
const editing = ref(false);
const saved = ref(false);
const failedPhotos = reactive(new Set());
const canEdit = computed(() => listing.value?.status === 'ON_SALE');
const priceFormat = new Intl.NumberFormat('ko-KR');
const won = value => `${priceFormat.format(value)}원`;
let request;

function finishEdit() {
  editing.value = false;
  saved.value = true;
  void load();
}

const hasPhoto = computed(() => Boolean(listing.value?.thumbnailUrl) && !failedPhotos.has(listing.value.thumbnailUrl));
const left = computed(() => (listing.value ? remaining(listing.value) : { text: '', hot: false }));
const discount = computed(() => (listing.value ? discountPercent(listing.value.originalPrice, listing.value.price) : null));
const fields = computed(() => {
  const item = listing.value;
  if (!item) return [];
  return [
    { icon: 'calendar', label: '이용 시작', value: dateTimeText(item.usageStartAt) },
    { icon: 'calendar', label: '이용 종료', value: dateTimeText(item.usageEndAt) },
    { icon: 'people', label: '이용 가능 인원', value: `${item.capacity}명` },
    { icon: 'clock', label: '판매 마감', value: dateTimeText(item.saleEndsAt) },
    { icon: 'ticket', label: '전달 방식', value: deliveryLabels[item.deliveryMethod] ?? item.deliveryMethod ?? '—' },
    ...(item.regionName ? [{ icon: 'pin', label: '지역', value: item.regionName }] : []),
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
  <section class="mp-detail" aria-label="내 매물 상세">
    <a class="mp-back" href="#/my/sales"><CourseIcon name="chevron" :size="18" class="mp-back-icon" />내 판매 내역</a>
    <p v-if="state === 'loading'" class="mp-note" role="status">매물 정보를 불러오는 중이에요.</p>
    <p v-else-if="state === 'missing'" class="mp-note">매물을 찾을 수 없어요.</p>
    <div v-else-if="state === 'signed-out'" class="mp-note">
      <p>매물을 보려면 다시 로그인해 주세요.</p>
      <a class="mp-link" href="#/login">로그인</a>
    </div>
    <div v-else-if="state === 'error'" class="mp-note" role="alert">
      <p>매물 정보를 불러오지 못했어요.</p>
      <button type="button" class="mp-btn mp-btn-outline" @click="load">다시 시도</button>
    </div>
    <MyListingEdit v-else-if="editing" :listing="listing" :listing-id="listingId"
                   @saved="finishEdit" @cancel="editing = false" />
    <template v-else>
      <p v-if="saved" class="mp-saved" role="status"><CourseIcon name="check" :size="18" />매물을 수정했어요.</p>
      <article class="mp-hero">
        <div class="mp-hero-art">
          <img v-if="hasPhoto" :src="listing.thumbnailUrl" alt="" @error="failedPhotos.add(listing.thumbnailUrl)">
          <CourseArt v-else :scene="sceneOfListing(listing)" />
        </div>
        <div class="mp-hero-body">
          <div class="mp-hero-tags">
            <span class="mp-type">{{ typeLabels[listing.type] ?? listing.type }}</span>
            <span class="mp-status" :class="{ 'mp-status-on': listing.status === 'ON_SALE' }">{{ statusLabels[listing.status] ?? listing.status }}</span>
          </div>
          <h2>{{ listing.title }}</h2>
          <p class="mp-hero-deadline"><CourseIcon name="clock" :size="16" /><time :datetime="listing.saleEndsAt">{{ deadlineText(listing.saleEndsAt) }}</time></p>
          <button v-if="canEdit" type="button" class="mp-btn mp-btn-outline mp-hero-edit" @click="saved = false; editing = true">매물 수정</button>
        </div>
        <div class="mp-hero-price">
          <em v-if="left.text" :class="{ 'mp-hot': left.hot }">{{ left.text }}</em>
          <del v-if="discount !== null">{{ won(listing.originalPrice) }}</del>
          <strong>{{ won(listing.price) }}</strong>
          <b v-if="discount !== null">{{ discount }}% 할인</b>
        </div>
      </article>
      <section class="mp-card" aria-labelledby="listing-info-title">
        <h2 id="listing-info-title">매물 정보</h2>
        <dl class="mp-info">
          <div v-for="field in fields" :key="field.label">
            <span class="mp-row-icon"><CourseIcon :name="field.icon" :size="20" /></span>
            <span class="mp-row-text"><dt>{{ field.label }}</dt><dd>{{ field.value }}</dd></span>
          </div>
        </dl>
      </section>
    </template>
  </section>
</template>
