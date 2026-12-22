<script setup>
import { computed, onUnmounted, reactive, ref, watch } from 'vue';
import { productTypes, travelLabel } from './courseOptions.js';
import { dateRange, dDay, longDay, sceneOf, won } from './courseFormat.js';
import { sessionRequest } from './security.js';
import CourseMap from './CourseMap.vue';
import CourseMenu from './CourseMenu.vue';
import CourseArt from './CourseArt.vue';
import CourseIcon from './CourseIcon.vue';
import { dayColor, stopNo } from './kakaoMap.js';
import { isTourPhoto, tourPhotoCredit } from './photoCredit.js';
import './Market.css';
import './CourseRecommend.css';

const props = defineProps({ signedInAs: String, checkingSession: Boolean });

// 목록 카드에 보이는 원가 대비 할인율 (원가를 모르면 0)
function discountOf(course) {
  return course.originalTotal > course.totalPrice ? Math.round((1 - course.totalPrice / course.originalTotal) * 100) : 0;
}

const courses = ref([]);
// 보는 순서. 고른 순서는 이 브라우저에 기억해 둔다
const sortOptions = [
  { key: 'start', label: '출발 가까운 순', compare: (a, b) => a.startDate.localeCompare(b.startDate) },
  { key: 'saved', label: '최근 저장한 순', compare: (a, b) => String(b.savedAt ?? '').localeCompare(String(a.savedAt ?? '')) },
  { key: 'price', label: '가격 낮은 순', compare: (a, b) => a.totalPrice - b.totalPrice },
  { key: 'discount', label: '할인 많은 순', compare: (a, b) => discountOf(b) - discountOf(a) },
];
const SORT_KEY = 'tripit.savedCourses.sort';
const sortBy = ref(sortOptions.some(option => option.key === localStorage.getItem(SORT_KEY)) ? localStorage.getItem(SORT_KEY) : 'start');
watch(sortBy, key => localStorage.setItem(SORT_KEY, key));
const sortedCourses = computed(() => {
  const { compare } = sortOptions.find(option => option.key === sortBy.value);
  return [...courses.value].sort((a, b) => compare(a, b) || b.id - a.id);
});
// 처음에는 출발이 가까운 3개만 보이고, 나머지는 '더 보기'로 펼친다
const SHOWN = 3;
const showAll = ref(false);
const visibleCourses = computed(() => (showAll.value ? sortedCourses.value : sortedCourses.value.slice(0, SHOWN)));
const status = ref('loading');
const openedId = ref(null);
const detail = ref(null);
const detailFailed = ref(false);
const confirmingId = ref(null);
const deleting = ref(false);
const deleteError = ref('');
const failedPhotos = reactive(new Set());
// 목록 카드에 보일 매물 (코스 번호 → [{ title, type }]). 목록 응답에는 없어서 상세를 따로 불러 채운다
const itemTitles = ref({});
const itemsOf = list => [...list].sort((a, b) => (a.dayNo ?? 0) - (b.dayNo ?? 0) || (a.seq ?? 0) - (b.seq ?? 0)).map(item => ({ title: item.title, type: item.type }));
const typeIcon = { STAY: 'bed', TICKET: 'ticket', EXPERIENCE: 'umbrella' };
const savedOf = course => (course.originalTotal > course.totalPrice ? course.originalTotal - course.totalPrice : 0);
let listRequest;
let detailRequest;
// 판매가 끝난 매물을 다른 매물로 바꾼 대체 코스
const repair = ref(null);
const repairIndex = ref(0);
const repairStatus = ref('');
const repairCourse = computed(() => repair.value?.courses[repairIndex.value] ?? null);
const hasEnded = computed(() => Boolean(detail.value?.items.some(item => item.availability === 'ENDED')));
const endedItems = computed(() => detail.value?.items.filter(item => item.availability === 'ENDED') ?? []);
const keptItems = computed(() => detail.value?.items.filter(item => item.availability !== 'ENDED') ?? []);
// 대체 코스에서 원래 코스에 없던 매물
const addedItems = computed(() => {
  if (!repairCourse.value || !detail.value) return [];
  const before = new Set(detail.value.items.map(item => item.productId));
  return repairCourse.value.items.filter(item => !before.has(item.productId));
});
const priceChange = computed(() => repairCourse.value ? repairCourse.value.totalPrice - repair.value.previousPrice : 0);

function resetRepair() {
  repair.value = null;
  repairIndex.value = 0;
  repairStatus.value = '';
}

async function findRepair(id) {
  if (repairStatus.value === 'finding') return;
  resetRepair();
  repairStatus.value = 'finding';
  try {
    const response = await sessionRequest(`/api/courses/${id}/repair`);
    if (!response.ok) throw new Error('Repair request failed');
    const data = await response.json();
    if (openedId.value !== id) return;
    repair.value = data;
    repairStatus.value = '';
  } catch {
    if (openedId.value === id) repairStatus.value = '대체 코스를 찾지 못했어요. 다시 시도해 주세요.';
  }
}

async function applyRepair(id) {
  if (!repairCourse.value || repairStatus.value === 'applying') return;
  repairStatus.value = 'applying';
  try {
    const response = await sessionRequest(`/api/courses/${id}/repair/apply`, {
      headers: { 'Content-Type': 'application/json' },
      body: JSON.stringify({ requestId: repair.value.requestId, rank: repairCourse.value.rank }),
    });
    if (!response.ok) throw new Error('Repair apply failed');
    const { totalPrice, items } = repairCourse.value;
    resetRepair();
    courses.value = courses.value.map(course => course.id === id
      ? { ...course, totalPrice, changedItemCount: 0, endedItemCount: 0, itemCount: items.length } : course);
    itemTitles.value = { ...itemTitles.value, [id]: itemsOf(items) };
    repairStatus.value = 'applying';
    await loadDetail(id);
    repairStatus.value = 'applied';
  } catch {
    repairStatus.value = '대체 코스를 적용하지 못했어요. 다시 찾아 주세요.';
  }
}

async function loadCourses() {
  listRequest?.abort();
  const controller = new AbortController();
  listRequest = controller;
  status.value = 'loading';
  try {
    const response = await fetch('/api/courses/me', { cache: 'no-store', signal: controller.signal });
    if (!response.ok) throw new Error('Saved course list request failed');
    const data = await response.json();
    if (controller.signal.aborted) return;
    courses.value = data;
    status.value = 'ready';
    void loadTitles(data.slice(0, 30), controller.signal);
  } catch {
    if (!controller.signal.aborted) status.value = 'error';
  }
}

// 목록 카드의 매물 이름. 못 불러오면 매물 수만 보인다
async function loadTitles(list, signal) {
  await Promise.all(list.map(async course => {
    try {
      const response = await fetch(`/api/courses/${course.id}`, { cache: 'no-store', signal });
      if (!response.ok) return;
      const data = await response.json();
      if (!signal.aborted) itemTitles.value = { ...itemTitles.value, [course.id]: itemsOf(data.items) };
    } catch {
      // 이름 없이 둔다
    }
  }));
}

async function loadDetail(id) {
  detailRequest?.abort();
  const controller = new AbortController();
  detailRequest = controller;
  detail.value = null;
  detailFailed.value = false;
  if (repairStatus.value !== 'applying') resetRepair();
  try {
    const response = await fetch(`/api/courses/${id}`, { cache: 'no-store', signal: controller.signal });
    if (!response.ok) throw new Error('Saved course request failed');
    const data = await response.json();
    if (controller.signal.aborted) return;
    detail.value = data;
    // 판매가 끝난 매물이 있으면 빈 자리에 넣을 매물을 바로 찾아 보여 준다
    if (repairStatus.value !== 'applying' && data.items.some(item => item.availability === 'ENDED')) void findRepair(id);
  } catch {
    if (!controller.signal.aborted) detailFailed.value = true;
  }
}

function toggle(id) {
  if (openedId.value === id) {
    detailRequest?.abort();
    openedId.value = null;
    resetRepair();
    return;
  }
  openedId.value = id;
  void loadDetail(id);
}

function askDelete(id) {
  confirmingId.value = id;
  deleteError.value = '';
}

async function remove(id) {
  if (deleting.value) return;
  deleting.value = true;
  deleteError.value = '';
  try {
    const response = await sessionRequest(`/api/courses/${id}`, { method: 'DELETE' });
    // 다른 창에서 이미 지운 코스(404)도 목록에서 뺀다.
    if (!response.ok && response.status !== 404) throw new Error('Saved course delete failed');
    courses.value = courses.value.filter(course => course.id !== id);
    confirmingId.value = null;
    if (openedId.value === id) openedId.value = null;
  } catch {
    deleteError.value = '코스를 삭제하지 못했어요. 다시 시도해 주세요.';
  } finally {
    deleting.value = false;
  }
}

function dateOf(startDate, dayNo) {
  const date = new Date(`${startDate}T00:00:00Z`);
  date.setUTCDate(date.getUTCDate() + dayNo - 1);
  return date.toISOString().slice(0, 10);
}

// 양도 매물과 주변 장소는 날짜별로 같은 순번(seq)을 나눠 쓴다.
function schedule(course) {
  const entries = [
    ...course.items.map(item => ({ ...item, key: `item-${item.productId}` })),
    ...course.fillers.map(filler => ({ ...filler, key: `filler-${filler.contentId}`, filler: true })),
  ].sort((a, b) => a.dayNo - b.dayNo || a.seq - b.seq);
  const days = new Map();
  for (const entry of entries) {
    if (!days.has(entry.dayNo)) days.set(entry.dayNo, { dayNo: entry.dayNo, date: dateOf(course.startDate, entry.dayNo), entries: [] });
    days.get(entry.dayNo).entries.push(entry);
  }
  return [...days.values()];
}

const hasPhoto = url => Boolean(url) && !failedPhotos.has(url);
// "12월 25일 16:00"
function whenOf(startAt) {
  return `${dateRange(startAt)} ${startAt.slice(11, 16)}`;
}

watch(() => props.signedInAs, loginId => {
  if (loginId) void loadCourses();
}, { immediate: true });
onUnmounted(() => {
  listRequest?.abort();
  detailRequest?.abort();
});
</script>

<template>
  <main class="market-container cr course-page">
    <CourseMenu current="saved" :signed-in-as="signedInAs" />

    <p v-if="checkingSession" class="cr-status" role="status">로그인 상태를 확인 중이에요.</p>
    <section v-else-if="!signedInAs" class="cr-blank">
      <h2>저장한 코스를 보려면 로그인해 주세요</h2>
      <a class="cr-btn cr-btn-primary" href="#/login">로그인</a>
    </section>
    <p v-else-if="status === 'loading'" class="cr-status" role="status">저장한 코스를 불러오는 중이에요.</p>
    <section v-else-if="status === 'error'" class="cr-blank" role="alert">
      <h2>저장한 코스를 불러오지 못했어요</h2>
      <button type="button" class="cr-btn cr-btn-primary" @click="loadCourses">다시 시도</button>
    </section>
    <template v-else-if="!courses.length">
      <header class="cr-page-title"><h1>저장한 코스</h1></header>
      <section class="cr-saved-empty">
        <div class="cr-saved-empty-art"><CourseArt scene="route" /></div>
        <h2>아직 저장한 코스가 없어요</h2>
        <p>마음에 드는 코스를 저장하면 여기에서 다시 볼 수 있어요.</p>
        <a class="cr-btn cr-btn-primary" href="#/courses">코스 추천받기</a>
      </section>
    </template>

    <template v-else>
      <header class="cr-page-title cr-saved-title">
        <h1 class="cr-visually-hidden">저장한 코스 {{ courses.length }}개</h1>
        <div v-if="courses.length > 1" class="cr-sort" role="radiogroup" aria-label="보는 순서">
          <button v-for="option in sortOptions" :key="option.key" type="button" role="radio" :aria-checked="sortBy === option.key"
                  @click="sortBy = option.key">{{ option.label }}</button>
        </div>
      </header>

      <div class="cr-saved-list">
        <article v-for="course in visibleCourses" :key="course.id" class="cr-saved" :class="{ 'cr-saved-open': openedId === course.id }">
          <div class="cr-saved-row">
            <div class="cr-saved-art">
              <img v-if="hasPhoto(course.thumbnailUrl)" :src="course.thumbnailUrl" alt="" loading="lazy" @error="failedPhotos.add(course.thumbnailUrl)">
              <CourseArt v-else :scene="sceneOf(course.regionName)" />
              <b class="cr-dday">{{ dDay(course.startDate) }}</b>
              <small v-if="hasPhoto(course.thumbnailUrl) && isTourPhoto(course.thumbnailUrl)" class="cr-photo-credit">{{ tourPhotoCredit }}</small>
            </div>
            <div class="cr-saved-body">
              <p class="cr-saved-when">
                <span><CourseIcon name="calendar" :size="16" />{{ dateRange(course.startDate, course.endDate, true) }}</span>
                <span v-if="course.people"><CourseIcon name="people" :size="16" />{{ course.people }}명</span>
              </p>
              <h2>{{ course.title }}</h2>
              <ul v-if="itemTitles[course.id]" class="cr-saved-items">
                <li v-for="(item, index) in itemTitles[course.id]" :key="index">
                  <span class="cr-saved-item-icon"><CourseIcon :name="typeIcon[item.type] ?? 'pin'" :size="16" /></span>{{ item.title }}
                </li>
              </ul>
              <p v-else class="cr-saved-count">매물 {{ course.itemCount }}개</p>
              <p v-if="course.endedItemCount" class="cr-pill cr-pill-bad">매물 {{ course.endedItemCount }}개가 판매 종료됐어요</p>
              <p v-if="course.changedItemCount > course.endedItemCount" class="cr-pill cr-pill-warn">저장한 뒤 가격이나 내용이 바뀐 매물이 {{ course.changedItemCount - course.endedItemCount }}개 있어요</p>
            </div>
            <div class="cr-saved-price">
              <!-- 삭제는 오른쪽 위 휴지통. 확인 창은 겹쳐 띄워서 카드 높이가 그대로다 -->
              <div class="cr-saved-tools">
                <button type="button" class="cr-saved-delete" :class="{ 'cr-on': confirmingId === course.id }" :disabled="deleting"
                        :aria-label="`${course.title} 삭제`" :aria-expanded="confirmingId === course.id" title="삭제"
                        @click="confirmingId === course.id ? (confirmingId = null) : askDelete(course.id)"><CourseIcon name="trash" :size="18" /></button>
                <div v-if="confirmingId === course.id" class="cr-confirm" role="group" :aria-label="`${course.title} 삭제 확인`">
                  <span>이 코스를 삭제할까요?</span>
                  <div>
                    <button type="button" class="cr-confirm-no" :disabled="deleting" @click="confirmingId = null">취소</button>
                    <button type="button" class="cr-confirm-yes" :disabled="deleting" @click="remove(course.id)">{{ deleting ? '삭제 중…' : '삭제' }}</button>
                  </div>
                  <p v-if="deleteError" class="cr-error-text" role="alert">{{ deleteError }}</p>
                </div>
              </div>
              <div class="cr-saved-amount">
                <del v-if="discountOf(course)">{{ won.format(course.originalTotal) }}원</del>
                <strong>{{ won.format(course.totalPrice) }}원</strong>
                <span v-if="discountOf(course)"><b>{{ discountOf(course) }}% 할인</b>{{ won.format(savedOf(course)) }}원 절약</span>
              </div>
              <button type="button" class="cr-btn cr-btn-navy cr-btn-block" :aria-expanded="openedId === course.id"
                      :aria-label="`${course.title} ${openedId === course.id ? '일정 닫기' : '일정 보기'}`" @click="toggle(course.id)">{{ openedId === course.id ? '일정 닫기' : '일정 보기' }}</button>
            </div>
          </div>

          <div v-if="openedId === course.id" class="cr-saved-detail">
            <p v-if="detailFailed" class="cr-error" role="alert">일정을 불러오지 못했어요.</p>
            <p v-else-if="!detail" class="cr-status" role="status">일정을 불러오는 중이에요.</p>
            <template v-else>
              <section v-if="hasEnded || repair || repairStatus" class="cr-repair" aria-live="polite">
                <p v-if="repairStatus === 'applied'" class="cr-repair-done"><CourseIcon name="check" :size="18" />대체 코스로 바꿨어요. 금액과 일정을 새 매물 기준으로 고쳤어요.</p>
                <template v-else-if="repairStatus === 'finding'">
                  <h3>빈 자리에 넣을 매물을 찾고 있어요</h3>
                  <p>나머지 일정은 그대로 두고 판매가 끝난 매물만 바꿔요.</p>
                </template>
                <template v-else-if="!repair">
                  <h3>판매가 끝난 매물이 있어요</h3>
                  <p>나머지 일정은 그대로 두고 빈 자리만 다른 양도 매물로 채울 수 있어요.</p>
                  <div class="cr-repair-foot"><span></span><button type="button" class="cr-btn cr-btn-primary" @click="findRepair(course.id)">대체 매물 찾기</button></div>
                </template>
                <template v-else-if="!repairCourse">
                  <h3>빈 자리에 넣을 매물을 찾지 못했어요</h3>
                  <p>같은 날짜와 지역에서 {{ repair.soldTitles.join(', ') }} 대신 넣을 매물이 없어요.</p>
                  <div class="cr-repair-foot"><span></span><a class="cr-btn cr-btn-outline" href="#/courses">코스 추천에서 다시 찾기</a></div>
                </template>
                <template v-else>
                  <h3>빈 자리에 넣을 매물을 찾았어요</h3>
                  <p>나머지 일정은 그대로 두고 판매가 끝난 매물만 바꿔요.</p>
                  <div class="cr-swap">
                    <div class="cr-swap-side">
                      <div v-for="item in endedItems" :key="item.productId" class="cr-swap-item cr-swap-old">
                        <CourseArt :scene="sceneOf(course.regionName)" muted />
                        <div><small>판매 종료</small><del>{{ item.title }}</del><span>{{ won.format(item.price) }}원</span></div>
                      </div>
                    </div>
                    <CourseIcon name="arrow" :size="22" />
                    <div class="cr-swap-side">
                      <a v-for="item in addedItems" :key="item.productId" class="cr-swap-item cr-swap-new" :href="`#/products/${item.productId}`" target="_blank" rel="noopener">
                        <img v-if="hasPhoto(item.thumbnailUrl)" :src="item.thumbnailUrl" alt="" @error="failedPhotos.add(item.thumbnailUrl)">
                        <CourseArt v-else :scene="sceneOf(course.regionName, item.tags)" />
                        <div><small>{{ whenOf(item.startAt) }}</small><b>{{ item.title }}</b><span>{{ won.format(item.price) }}원</span></div>
                      </a>
                    </div>
                  </div>
                  <ul v-if="keptItems.length" class="cr-kept">
                    <li v-for="item in keptItems" :key="item.productId"><CourseIcon name="check" :size="16" />{{ item.title }} 유지</li>
                  </ul>
                  <div class="cr-repair-foot">
                    <p>{{ won.format(repair.previousPrice) }}원에서 <strong>{{ won.format(repairCourse.totalPrice) }}원</strong>
                      <span>{{ priceChange > 0 ? `${won.format(priceChange)}원 늘어요` : priceChange < 0 ? `${won.format(-priceChange)}원 줄어요` : '금액은 그대로예요' }}</span></p>
                    <div class="cr-repair-actions">
                      <button v-if="repair.courses.length > 1" type="button" class="cr-btn cr-btn-outline" :disabled="repairStatus === 'applying'"
                              @click="repairIndex = (repairIndex + 1) % repair.courses.length">다른 대안 보기 {{ repairIndex + 1 }}/{{ repair.courses.length }}</button>
                      <button type="button" class="cr-btn cr-btn-primary" :disabled="repairStatus === 'applying'" @click="applyRepair(course.id)">{{ repairStatus === 'applying' ? '바꾸는 중…' : '이 코스로 바꾸기' }}</button>
                    </div>
                  </div>
                </template>
                <p v-if="repairStatus && !['finding', 'applying', 'applied'].includes(repairStatus)" class="cr-error-text" role="alert">{{ repairStatus }}</p>
              </section>

              <div class="cr-saved-schedule">
                <p v-if="detail.reason" class="cr-reason">{{ detail.reason }}</p>
                <div class="cr-detail">
                  <section class="cr-card cr-schedule-card" aria-label="일정">
                    <section v-for="(day, dayIndex) in schedule(detail)" :key="day.dayNo" class="cr-day">
                      <h4><b>{{ day.dayNo }}일차</b> {{ longDay(day.date) }}</h4>
                      <ol class="cr-stops">
                        <template v-for="(entry, index) in day.entries" :key="entry.key">
                          <li v-if="entry.travelMinutesFromPrev != null" class="cr-leg" aria-hidden="true">
                            <i class="cr-leg-line" :style="{ '--pin': dayColor(dayIndex) }"></i>
                            <span><CourseIcon name="car" :size="16" />{{ travelLabel(entry, index === 0) }}</span>
                          </li>
                          <li class="cr-stop cr-stop-compact" :class="{ 'cr-stop-place': entry.filler, 'cr-stop-ended': entry.availability === 'ENDED' }">
                            <time v-if="!entry.filler" :datetime="entry.startAt">{{ entry.startAt.slice(11, 16) }}</time>
                            <span v-else></span>
                            <b class="cr-stop-no" :class="{ 'cr-stop-no-place': entry.filler }" :style="{ '--pin': dayColor(dayIndex) }">{{ stopNo(schedule(detail), dayIndex, index) }}</b>
                            <div class="cr-stop-text">
                              <span class="cr-stop-type">{{ entry.filler ? (entry.contentType === 'RESTAURANT' ? '주변 음식점' : '주변 관광지') : productTypes[entry.type] }}</span>
                              <b v-if="entry.filler || entry.availability === 'ENDED'">{{ entry.title }}</b>
                              <a v-else :href="`#/products/${entry.productId}`">{{ entry.title }}</a>
                              <small v-if="entry.availability === 'ENDED'" class="cr-stop-flag">판매 종료</small>
                              <small v-else-if="entry.availability === 'CHANGED'" class="cr-stop-flag">{{ entry.currentPrice === entry.price ? '매물 내용이 수정됐어요' : `현재 ${won.format(entry.currentPrice)}원으로 변경` }}</small>
                            </div>
                            <div v-if="!entry.filler" class="cr-stop-price"><b>{{ won.format(entry.price) }}원</b></div>
                          </li>
                        </template>
                      </ol>
                    </section>
                    <small class="cr-footnote">가격은 저장할 때 기준이에요. 이동시간은 자동차 기준이고, '(추정)'은 직선거리로 어림한 시간이에요.</small>
                  </section>
                  <div class="cr-side">
                    <section class="cr-card cr-map-card" aria-label="코스 지도"><CourseMap :days="schedule(detail)" /></section>
                  </div>
                </div>
              </div>
            </template>
          </div>
        </article>
        <button v-if="courses.length > SHOWN" type="button" class="cr-saved-more" :aria-expanded="showAll" @click="showAll = !showAll">
          {{ showAll ? '접기' : `저장한 코스 ${courses.length - SHOWN}개 더 보기` }}<CourseIcon name="chevron" :size="16" />
        </button>
      </div>
    </template>
  </main>
</template>
