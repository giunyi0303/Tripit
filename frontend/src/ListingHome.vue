<script setup>
import {computed, onMounted, onUnmounted, ref, watch} from 'vue';
import { discountPercent } from './productPrice.js';
import { isTourPhoto } from './photoCredit.js';
import CourseArt from './CourseArt.vue';
import ShortcutArt from './ShortcutArt.vue';
import CourseIcon from './CourseIcon.vue';
import './Market.css';
// 메인의 유형 바로가기 카드에 쓰는 그림과 설명
const shortcutInfo = {
  STAY: { scene: 'city', note: '호텔, 펜션, 스테이' },
  EXPERIENCE: { scene: 'surf', note: '액티비티, 투어, 강습' },
  TICKET: { scene: 'gallery', note: '입장권, 관람권' },
};

const typeLabels = {STAY: '숙박권', EXPERIENCE: '체험권', TICKET: '이용권'};
const won = new Intl.NumberFormat('ko-KR');

const travelDate = new Intl.DateTimeFormat('ko-KR', {
  month: 'long', day: 'numeric', timeZone: 'Asia/Seoul',
});
const SLIDE_INTERVAL_MS = 4000;
const slides = [
  { image: 'https://tong.visitkorea.or.kr/cms/resource/39/4145139_image2_1.jpg', label: '강릉 안목 주변 풍경', courseLabel: '강릉 바다 여행' },
  { image: 'https://tong.visitkorea.or.kr/cms/resource_photo/46/4140046_image2_1.JPG', label: '부산 광안리 주변 풍경', courseLabel: '부산 해안 산책' },
  { image: 'https://tong.visitkorea.or.kr/cms/resource/82/3495882_image2_1.jpg', label: '부산 송도 주변 풍경' },
  { image: 'https://tong.visitkorea.or.kr/cms/resource/23/4145723_image2_1.jpg', label: '제주 애월 주변 풍경', courseLabel: '제주 힐링 여행' },
  { image: 'https://tong.visitkorea.or.kr/cms/resource_photo/26/3052926_image2_1.jpg', label: '제주 성산 주변 풍경' },
];
const coursePreviews = slides.filter(slide => slide.courseLabel);
const activeSlide = ref(0);
const reducedMotion = window.matchMedia('(prefers-reduced-motion: reduce)');
const autoplay = ref(!reducedMotion.matches);
const hovering = ref(false);
const heroFocused = ref(false);

function moveSlide(step) {
  activeSlide.value = (activeSlide.value + step + slides.length) % slides.length;
}

function updateMotionPreference() {
  autoplay.value = !reducedMotion.matches;
}

function leaveHero(event) {
  if (!event.currentTarget.contains(event.relatedTarget)) heroFocused.value = false;
}

watch([autoplay, hovering, heroFocused, activeSlide], (_values, _previous, onCleanup) => {
  if (!autoplay.value || hovering.value || heroFocused.value) return;
  const timer = window.setTimeout(() => moveSlide(1), SLIDE_INTERVAL_MS);
  onCleanup(() => window.clearTimeout(timer));
}, { immediate: true });

const listings = ref([]);
const failedListingPhotos = ref(new Set());
const status = ref('loading');
const view = defineModel('view', { required: true });
const query = ref(view.value.query);
const searchTerm = computed(() => view.value.query.toLowerCase());
const typeFilter = computed(() => view.value.type);
const page = computed(() => view.value.page);
const totalPages = ref(0);
function applyView(nextView) {
  view.value = nextView;
  void loadListings(nextView);
}

function search() {
  const keyword = query.value.trim();
  if (keyword === view.value.query && status.value !== 'error') return;

  applyView({ ...view.value, page: 0, query: keyword });
}

function filterType(type) {
  const nextType = typeFilter.value === type ? '' : type;
  applyView({ ...view.value, page: 0, type: nextType });
}

function changePage(nextPage) {
  if (status.value !== 'ready' || nextPage < 0 || nextPage >= totalPages.value) return;

  applyView({ ...view.value, page: nextPage });
}

function discount(listing) {
  return discountPercent(listing.originalPrice, listing.price);
}
let request;

async function loadListings(selection = view.value) {
  request?.abort();
  const controller = new AbortController();
  request = controller;
  status.value = 'loading';

  try {
    const params = new URLSearchParams({ page: selection.page, size: 5 });
    if (selection.type) params.set('type', selection.type);
    if (selection.query) params.set('q', selection.query);
    const response = await fetch(`/api/products?${params}`, {
      cache: 'no-store',
      signal: controller.signal,
    });
    if (!response.ok) throw new Error('Listing request failed');

    const data = await response.json();
    if (!Array.isArray(data.items)) throw new Error('Expected a listing array in items');

    if (!controller.signal.aborted) {
      totalPages.value = data.totalPages;
      const lastPage = Math.max(0, totalPages.value - 1);
      if (selection.page > lastPage) {
        applyView({ ...selection, page: lastPage });
        return;
      }

      listings.value = data.items;
      status.value = 'ready';
    }
  } catch {
    if (!controller.signal.aborted) status.value = 'error';
  }
}

onMounted(() => {
  reducedMotion.addEventListener('change', updateMotionPreference);
  void loadListings();
});
onUnmounted(() => {
  reducedMotion.removeEventListener('change', updateMotionPreference);
  request?.abort();
});
</script>

<template>
  <main class="market-container market-page market-home">
    <section class="market-hero travel-hero" aria-label="여행 배너"
             @mouseenter="hovering = true" @mouseleave="hovering = false"
             @focusin="heroFocused = true" @focusout="leaveHero">
      <div class="travel-hero-images" aria-hidden="true">
        <img v-for="(slide, index) in slides" :key="slide.image" :src="slide.image" alt=""
             :class="{ 'is-active': index === activeSlide }">
      </div>
      <div class="travel-hero-content">
        <span class="market-eyebrow">Traveler's Market</span>
        <h1>아끼는 여행, 더 특별하게 이어가요</h1>
        <p>사용하지 못한 숙박권·체험권을 사고팔고,<br>나에게 맞는 여행을 찾아보세요.</p>
        <form class="market-search" role="search" @submit.prevent="search">
          <input v-model="query" type="search" aria-label="매물 검색" placeholder="지역, 상품명 검색" @search="search">
          <button type="submit">검색</button>
        </form>
      </div>
      <div class="travel-hero-controls" role="group" aria-label="배너 사진 선택">
        <button v-for="(slide, index) in slides" :key="slide.image"
                type="button" class="travel-hero-dot" :aria-label="slide.label"
                :aria-current="index === activeSlide ? 'true' : undefined"
                @click="activeSlide = index"></button>
        <button type="button" class="travel-hero-autoplay"
                :aria-label="autoplay ? '자동 전환 정지' : '자동 전환 시작'"
                @click="autoplay = !autoplay">{{ autoplay ? 'Ⅱ' : '▶' }}</button>
      </div>
    </section>

    <div class="market-shortcuts">
      <button v-for="(label, type) in typeLabels" :key="type" type="button"
              :aria-pressed="typeFilter === type" @click="filterType(type)">
        <span class="market-shortcut-art" aria-hidden="true"><ShortcutArt :kind="type" /></span>
        <span class="market-shortcut-text"><b>{{ label }}</b><small>{{ shortcutInfo[type].note }}</small></span>
        <CourseIcon name="chevronRight" :size="18" class="market-shortcut-go" />
      </button>
      <a href="#/courses" class="market-shortcut-ai">
        <span class="market-shortcut-art" aria-hidden="true"><ShortcutArt kind="AI" /></span>
        <span class="market-shortcut-text"><b>AI 코스 추천</b><small>조건만 고르면 완성</small></span>
        <CourseIcon name="chevronRight" :size="18" class="market-shortcut-go" />
      </a>
    </div>

    <section class="market-listing-section" aria-labelledby="latest-title">
      <h2 id="latest-title">{{ typeLabels[typeFilter] || '최근 등록된 매물' }}</h2>
      <p v-if="status === 'loading'" role="status">매물을 불러오는 중이에요.</p>
      <div v-else-if="status === 'error'" class="market-panel" role="alert">
        <p>매물 목록을 불러오지 못했어요.</p>
        <button type="button" @click="loadListings()">다시 시도</button>
      </div>
      <p v-else-if="listings.length === 0" class="market-panel">
        {{ searchTerm ? '검색 조건에 맞는 매물이 없어요.' : '표시할 판매 중 매물이 없어요.' }}
      </p>
      <ul v-else class="market-listings">
        <li v-for="listing in listings" :key="listing.id" class="market-listing-card">
          <a class="market-listing-link" :href="`#/products/${listing.id}`">
            <div class="listing-photo">
              <img v-if="listing.thumbnailUrl && !failedListingPhotos.has(listing.thumbnailUrl)"
                   class="market-card-image" :src="listing.thumbnailUrl" alt="" loading="lazy"
                   @error="failedListingPhotos.add(listing.thumbnailUrl)">
              <div v-else class="market-card-image market-card-placeholder" aria-hidden="true">
                {{ typeLabels[listing.type] ?? listing.type }}
              </div>
              <span v-if="isTourPhoto(listing.thumbnailUrl) && !failedListingPhotos.has(listing.thumbnailUrl)" class="listing-photo-label">주변 명소</span>
            </div>
            <div class="listing-body travel-card-body">
              <span class="type">{{ [listing.regionName, typeLabels[listing.type] ?? listing.type].filter(Boolean).join(' · ') }}</span>
              <h3>{{ listing.title }}</h3>
              <p v-if="listing.usageStartAt || listing.capacity" class="listing-use">
                <time v-if="listing.usageStartAt" :datetime="listing.usageStartAt">
                  {{ travelDate.format(new Date(listing.usageStartAt)) }}
                  {{ listing.type === 'STAY' ? '체크인' : '이용' }}
                </time>
                <span v-if="listing.usageStartAt && listing.capacity" aria-hidden="true"> · </span>
                <span v-if="listing.capacity">최대 {{ listing.capacity }}인</span>
              </p>
              <div class="market-price">
                <span v-if="discount(listing) !== null">{{ discount(listing) }}%</span>
                <strong>{{ won.format(listing.price) }}원</strong>
                <del v-if="discount(listing) !== null">{{ won.format(listing.originalPrice) }}원</del>
              </div>
            </div>
          </a>
        </li>
      </ul>
      <nav v-if="status === 'ready' && totalPages > 1" class="listing-pagination" aria-label="매물 페이지">
        <button type="button" :disabled="page === 0" @click="changePage(page - 1)">이전</button>
        <span aria-live="polite">{{ page + 1 }} / {{ totalPages }} 페이지</span>
        <button type="button" :disabled="page + 1 >= totalPages" @click="changePage(page + 1)">다음</button>
      </nav>
    </section>
    <section class="home-course-callout" aria-labelledby="home-course-title">
      <header class="home-course-head">
        <div>
          <h2 id="home-course-title">AI 맞춤 여행 코스 추천</h2>
          <p>날짜, 인원, 예산에 맞는 여행 일정을 찾아보세요.</p>
        </div>
        <a class="home-course-button" href="#/courses">코스 추천 보기</a>
      </header>
      <ul class="home-course-previews">
        <li v-for="course in coursePreviews" :key="course.image">
          <a class="home-course-card" href="#/courses">
            <img :src="course.image" alt="" loading="lazy">
            <span class="home-course-label">{{ course.courseLabel }}<i aria-hidden="true"><CourseIcon name="chevronRight" :size="16" /></i></span>
          </a>
        </li>
      </ul>
    </section>
  </main>
</template>


<style scoped>
.travel-hero {
  position: relative;
  isolation: isolate;
  overflow: hidden;
  padding-bottom: clamp(78px, 7vw, 94px);
  background: #fff0e5;
}
.travel-hero-images, .travel-hero-images::after, .travel-hero-images img {
  position: absolute;
  inset: 0;
  width: 100%;
  height: 100%;
}
.travel-hero-images { z-index: -1; }
.travel-hero-images::after {
  content: '';
  background: linear-gradient(90deg, #fff0e5 10%, #fff0e5 30%, #fff0e5e8 43%, transparent 83%);
}
.travel-hero-images img {
  object-fit: cover;
  object-position: right center;
  opacity: 0;
  transition: opacity 650ms ease;
}
.travel-hero-images .is-active { opacity: 1; }
.travel-hero-controls {
  position: absolute;
  left: 50%;
  bottom: 14px;
  transform: translateX(-50%);
  display: flex;
  align-items: center;
  padding: 0 5px;
  border-radius: 999px;
  background: #19283a9e;
}
.travel-hero-controls button {
  display: grid;
  place-items: center;
  width: 26px;
  height: 28px;
  margin: 0;
  padding: 0;
  border-radius: 50%;
  background: transparent;
  color: white;
}
.travel-hero-dot::before {
  content: '';
  width: 7px;
  height: 7px;
  border-radius: 50%;
  background: #ffffff8c;
}
.travel-hero-dot[aria-current="true"]::before { background: white; }
.travel-hero-controls .travel-hero-autoplay {
  position: absolute;
  left: 100%;
  margin-left: 6px;
  background: #19283a9e;
  font-size: 12px;
  opacity: 0;
}
.travel-hero-controls:hover .travel-hero-autoplay,
.travel-hero-controls:focus-within .travel-hero-autoplay { opacity: 1; }
.travel-hero-credit { display: block; margin-top: 4px; text-align: right; color: #526071; }
.market-listings { gap: 16px; align-items: stretch; }
.market-listing-card { border-radius: 12px; }
.listing-photo {
  position: relative;
  aspect-ratio: 16 / 9;
  overflow: hidden;
  background: #faeee4;
}
.listing-photo .market-card-image { height: 100%; }
.listing-photo-label {
  position: absolute;
  right: 8px;
  bottom: 8px;
  padding: 3px 7px;
  border-radius: 999px;
  background: #19283ae6;
  color: white;
  font-size: 11px;
}
.market-listing-link { display: flex; flex-direction: column; }
.travel-card-body { display: flex; flex: 1; min-width: 0; flex-direction: column; gap: 7px; padding: 12px; }
.travel-card-body h3 { font-size: 15px; line-height: 1.45; }
.travel-card-body h3, .travel-card-body p { margin: 0; }
.listing-use { color: #526071; font-size: 13px; }
.travel-card-body .market-price { margin-top: auto; padding-top: 5px; }
.market-listing-section > h2 { margin: 0 0 14px; font-size: 24px; font-weight: 800; letter-spacing: -.03em; line-height: 1.3; }
.home-course-callout { margin-top: 12px; padding-block: 20px 8px; border-top: 1px solid #eee6df; }
.home-course-head { display: flex; flex-wrap: wrap; align-items: flex-end; justify-content: space-between; gap: 12px 20px; margin-bottom: 18px; }
.home-course-head h2 { margin: 0; font-size: 24px; font-weight: 800; letter-spacing: -.03em; line-height: 1.3; }
.home-course-head p { margin: 6px 0 0; color: #526071; font-size: 14px; }
.home-course-button { display: inline-flex; align-items: center; height: 44px; padding: 0 22px; border-radius: 12px; background: #a8431c; color: white; font-size: 15px; font-weight: 400; text-decoration: none; box-shadow: 0 6px 16px rgba(168, 67, 28, .2); transition: background-color .15s; }
.home-course-button:hover { background: #8c3514; }
.home-course-previews { display: grid; grid-template-columns: repeat(3, minmax(0, 1fr)); gap: 16px; margin: 0; padding: 0; list-style: none; }
.home-course-card { position: relative; display: flex; aspect-ratio: 4 / 3; align-items: flex-end; overflow: hidden; padding: 12px; border-radius: 20px; background: #f3ece5; color: #19283a; text-decoration: none; box-shadow: 0 2px 4px rgba(31, 42, 55, .04), 0 10px 24px rgba(31, 42, 55, .06); }
.home-course-card img { position: absolute; inset: 0; width: 100%; height: 100%; object-fit: cover; transition: transform .35s; }
.home-course-card:hover img { transform: scale(1.04); }
.home-course-label { position: relative; display: flex; align-items: center; justify-content: space-between; gap: 8px; width: 100%; padding: 10px 10px 10px 16px; border-radius: 14px; background: #ffffffeb; font-size: 15px; font-weight: 800; letter-spacing: -.02em; box-shadow: 0 4px 12px rgba(31, 42, 55, .08); }
.home-course-label i { display: grid; flex: none; width: 30px; height: 30px; place-items: center; border-radius: 50%; background: #fde3d6; color: #a8431c; }
@media (max-width: 900px) {
  .home-course-previews { gap: 12px; }
}
@media (max-width: 720px) {
  .market-listings { gap: 12px; }
  .travel-hero-images::after {
    background: linear-gradient(90deg, #fff0e5f5 16%, #fff0e5d9 62%, #fff0e592);
  }
}
@media (max-width: 480px) {
  .home-course-previews { grid-template-columns: minmax(0, 1fr); }
  .home-course-card { aspect-ratio: 16 / 9; }
  .home-course-button { width: 100%; justify-content: center; }
}
@media (prefers-reduced-motion: reduce) {
  .travel-hero-images img { transition: none; }
}

.listing-pagination {
  display: flex;
  justify-content: center;
  align-items: center;
  gap: 16px;
  margin-top: 24px;
}
.listing-pagination button { height: 40px; margin: 0; padding: 0 20px; border: 1.5px solid #e3d9cf; border-radius: 999px; background: white; color: #1f2a37; font-size: 14px; font-weight: 700; }
.listing-pagination button:hover:not(:disabled) { border-color: #a8431c; color: #a8431c; }
.listing-pagination button:disabled { border-color: #efe8e1; background: #f7f3ef; color: #b5aca3; cursor: not-allowed; }
.listing-pagination span { color: #526071; font-size: 14px; }
</style>
