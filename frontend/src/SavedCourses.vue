<script setup>
import { computed, onUnmounted, ref, watch } from 'vue';
import { productTypes, travelLabel } from './courseOptions.js';
import { sessionRequest } from './security.js';
import CourseMap from './CourseMap.vue';
import CourseMenu from './CourseMenu.vue';
import { dayColor, stopNo } from './kakaoMap.js';
import { isTourPhoto, tourPhotoCredit } from './photoCredit.js';
import './Market.css';
import './CourseRecommend.css';

const props = defineProps({ signedInAs: String, checkingSession: Boolean });

const won = new Intl.NumberFormat('ko-KR');

// 목록 카드에 보이는 원가 대비 할인율 (원가를 모르면 0)
function discountOf(course) {
  return course.originalTotal > course.totalPrice ? Math.round((1 - course.totalPrice / course.originalTotal) * 100) : 0;
}

function tripLengthOf(course) {
  const nights = Math.round((Date.parse(course.endDate) - Date.parse(course.startDate)) / 86400000);
  return nights > 0 ? `${nights}박 ${nights + 1}일` : '당일';
}
const courses = ref([]);
const status = ref('loading');
const openedId = ref(null);
const detail = ref(null);
const detailFailed = ref(false);
const confirmingId = ref(null);
const deleting = ref(false);
const deleteError = ref('');
let listRequest;
let detailRequest;
// 판매가 끝난 매물을 다른 매물로 바꾼 대체 코스
const repair = ref(null);
const repairIndex = ref(0);
const repairStatus = ref('');
const repairCourse = computed(() => repair.value?.courses[repairIndex.value] ?? null);
const hasEnded = computed(() => Boolean(detail.value?.items.some(item => item.availability === 'ENDED')));
// 대체 코스에서 원래 코스에 없던 매물
const addedItems = computed(() => {
  if (!repairCourse.value || !detail.value) return [];
  const before = new Set(detail.value.items.map(item => item.productId));
  return repairCourse.value.items.filter(item => !before.has(item.productId));
});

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
    repair.value = await response.json();
    repairStatus.value = '';
  } catch {
    repairStatus.value = '대체 코스를 찾지 못했어요. 다시 시도해 주세요.';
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
    const total = repairCourse.value.totalPrice;
    resetRepair();
    courses.value = courses.value.map(course => course.id === id ? { ...course, totalPrice: total, changedItemCount: 0 } : course);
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
  } catch {
    if (!controller.signal.aborted) status.value = 'error';
  }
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
    if (!controller.signal.aborted) detail.value = data;
  } catch {
    if (!controller.signal.aborted) detailFailed.value = true;
  }
}

function toggle(id) {
  if (openedId.value === id) {
    detailRequest?.abort();
    openedId.value = null;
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

watch(() => props.signedInAs, loginId => {
  if (loginId) void loadCourses();
}, { immediate: true });
onUnmounted(() => {
  listRequest?.abort();
  detailRequest?.abort();
});
</script>

<template>
  <main class="market-container market-page">
    <CourseMenu current="saved" :signed-in-as="signedInAs" />

    <p v-if="checkingSession" role="status">로그인 상태를 확인 중이에요.</p>
    <section v-else-if="!signedInAs" class="message">
      <p>저장한 코스를 보려면 로그인해 주세요.</p>
      <a href="#/login">로그인</a>
    </section>
    <p v-else-if="status === 'loading'" role="status">저장한 코스를 불러오는 중이에요.</p>
    <section v-else-if="status === 'error'" class="market-panel market-empty" role="alert">
      <h2>저장한 코스를 불러오지 못했어요</h2>
      <button type="button" @click="loadCourses">다시 시도</button>
    </section>
    <section v-else-if="!courses.length" class="market-panel market-empty">
      <h2>아직 저장한 코스가 없어요</h2>
      <p>추천받은 코스에서 '코스 저장'을 누르면 여기에 모여요.</p>
      <a class="course-empty-action" href="#/courses">코스 추천받기</a>
    </section>

    <div v-else class="course-results">
      <article v-for="course in courses" :key="course.id" class="market-panel course-card course-saved-card">
        <header class="course-saved-head">
          <div class="course-saved-thumb">
            <img v-if="course.thumbnailUrl" :src="course.thumbnailUrl" alt="" loading="lazy">
            <span v-else aria-hidden="true">{{ (course.regionName ?? course.title).slice(0, 2) }}</span>
            <small v-if="course.thumbnailUrl && isTourPhoto(course.thumbnailUrl)">{{ tourPhotoCredit }}</small>
          </div>
          <div class="course-saved-body">
            <h2>{{ course.title }}</h2>
            <p>{{ course.startDate }}{{ course.endDate === course.startDate ? '' : ` ~ ${course.endDate}` }}</p>
            <ul class="course-facts" aria-label="코스 요약">
              <li v-if="course.regionName">{{ course.regionName }}</li>
              <li>{{ tripLengthOf(course) }}</li>
              <li v-if="course.people">{{ course.people }}명</li>
              <li>매물 {{ course.itemCount }}개</li>
              <li v-if="course.endedItemCount" class="course-saved-ended">판매 끝난 매물 {{ course.endedItemCount }}개</li>
            </ul>
          </div>
          <div class="market-price course-saved-price">
            <span v-if="discountOf(course)" class="course-saved-discount">{{ discountOf(course) }}%</span>
            <strong>{{ won.format(course.totalPrice) }}원</strong>
            <del v-if="discountOf(course)">{{ won.format(course.originalTotal) }}원</del>
          </div>
        </header>
        <p v-if="course.changedItemCount > course.endedItemCount" class="course-notice">저장한 뒤 가격이나 내용이 바뀐 매물이 {{ course.changedItemCount - course.endedItemCount }}개 있어요.</p>

        <div class="course-actions">
          <button type="button" :aria-expanded="openedId === course.id" :aria-label="`${course.title} ${openedId === course.id ? '일정 닫기' : '일정 보기'}`" @click="toggle(course.id)">{{ openedId === course.id ? '일정 닫기' : '일정 보기' }}</button>
          <template v-if="confirmingId === course.id">
            <span>이 코스를 삭제할까요?</span>
            <button type="button" :disabled="deleting" @click="remove(course.id)">{{ deleting ? '삭제 중…' : '삭제하기' }}</button>
            <button type="button" class="course-secondary" :disabled="deleting" @click="confirmingId = null">취소</button>
          </template>
          <button v-else type="button" class="course-secondary" :disabled="deleting" :aria-label="`${course.title} 삭제`" @click="askDelete(course.id)">삭제</button>
          <small>{{ course.savedAt.slice(0, 10) }} 저장</small>
        </div>
        <p v-if="confirmingId === course.id && deleteError" class="signup-error" role="alert">{{ deleteError }}</p>

        <template v-if="openedId === course.id">
          <p v-if="detailFailed" class="signup-error" role="alert">일정을 불러오지 못했어요.</p>
          <p v-else-if="!detail" role="status">일정을 불러오는 중이에요.</p>
          <template v-else>
            <section v-if="hasEnded || repair || repairStatus === 'applied'" class="course-repair" aria-live="polite">
              <p v-if="repairStatus === 'applied'">대체 코스로 바꿨어요. 금액과 일정을 새 매물 기준으로 고쳤어요.</p>
              <template v-else-if="!repair">
                <p>판매가 끝난 매물이 있어요. 나머지 일정은 그대로 두고 빈 자리만 다른 양도 매물로 채울 수 있어요.</p>
                <button type="button" :disabled="repairStatus === 'finding'" @click="findRepair(course.id)">{{ repairStatus === 'finding' ? '찾는 중…' : '대체 코스 찾기' }}</button>
              </template>
              <template v-else-if="!repairCourse">
                <p>같은 날짜와 지역에서 {{ repair.soldTitles.join(', ') }} 대신 넣을 매물을 찾지 못했어요.</p>
                <a href="#/courses">코스 추천에서 다시 찾기</a>
              </template>
              <template v-else>
                <p><b>{{ repair.soldTitles.join(', ') }}</b> 판매가 끝나 대체 코스를 찾았어요.</p>
                <table class="course-repair-table">
                  <thead><tr><th scope="col">항목</th><th scope="col">기존 코스</th><th scope="col">대체 코스</th></tr></thead>
                  <tbody>
                    <tr v-for="item in detail.items" :key="item.productId">
                      <th scope="row">{{ productTypes[item.type] }}</th>
                      <td>{{ item.title }}</td>
                      <td>{{ item.availability === 'ENDED' ? '판매 종료 → 아래 새 매물로' : '유지' }}</td>
                    </tr>
                    <tr v-for="item in addedItems" :key="`new-${item.productId}`" class="course-repair-new">
                      <th scope="row">{{ productTypes[item.type] }}</th>
                      <td>—</td>
                      <td><a :href="`#/products/${item.productId}`" target="_blank" rel="noopener">{{ item.title }}</a> {{ won.format(item.price) }}원</td>
                    </tr>
                    <tr>
                      <th scope="row">금액</th>
                      <td>{{ won.format(repair.previousPrice) }}원</td>
                      <td><b>{{ won.format(repairCourse.totalPrice) }}원</b></td>
                    </tr>
                  </tbody>
                </table>
                <div class="course-actions">
                  <button type="button" :disabled="repairStatus === 'applying'" @click="applyRepair(course.id)">{{ repairStatus === 'applying' ? '적용하는 중…' : '대체 코스 적용하기' }}</button>
                  <button v-if="repair.courses.length > 1" type="button" class="course-secondary" :disabled="repairStatus === 'applying'"
                          @click="repairIndex = (repairIndex + 1) % repair.courses.length">다른 대안 보기 ({{ repairIndex + 1 }}/{{ repair.courses.length }})</button>
                </div>
              </template>
              <p v-if="repairStatus && !['finding', 'applying', 'applied'].includes(repairStatus)" class="signup-error" role="alert">{{ repairStatus }}</p>
            </section>
            <p v-if="detail.reason" class="course-reason">{{ detail.reason }}</p>
            <CourseMap :days="schedule(detail)" />
            <section v-for="(day, dayIndex) in schedule(detail)" :key="day.dayNo">
              <h4 :style="{ '--pin': dayColor(dayIndex) }"><span>{{ day.dayNo }}일차</span> <small>{{ day.date }}</small></h4>
              <ol class="course-schedule">
                <li v-for="(entry, index) in day.entries" :key="entry.key" :class="{ 'course-ended': entry.availability === 'ENDED' }">
                  <time v-if="!entry.filler" :datetime="entry.startAt">{{ entry.startAt.slice(11, 16) }}</time>
                  <span v-else></span>
                  <div>
                    <b class="course-stop-no" :class="{ 'course-stop-no-place': entry.filler }" :style="{ '--pin': dayColor(dayIndex) }">{{ stopNo(schedule(detail), dayIndex, index) }}</b>
                    <span class="type">{{ entry.filler ? (entry.contentType === 'RESTAURANT' ? '주변 음식점' : '주변 관광지') : productTypes[entry.type] }}</span>
                    <b v-if="entry.filler || entry.availability === 'ENDED'">{{ entry.title }}</b>
                    <a v-else :href="`#/products/${entry.productId}`">{{ entry.title }}</a>
                    <small v-if="entry.travelMinutesFromPrev != null">{{ travelLabel(entry, index === 0) }}</small>
                    <small v-if="entry.availability === 'ENDED'" class="course-changed">판매 종료</small>
                    <small v-else-if="entry.availability === 'CHANGED'" class="course-changed">{{ entry.currentPrice === entry.price ? '매물 내용이 수정됐어요' : `현재 ${won.format(entry.currentPrice)}원으로 변경` }}</small>
                  </div>
                  <span v-if="!entry.filler">{{ won.format(entry.price) }}원</span>
                </li>
              </ol>
            </section>
            <small class="course-estimate">가격은 저장할 때 기준이에요. 이동시간은 자동차 기준이고, '(추정)'은 직선거리로 어림한 시간이에요.</small>
          </template>
        </template>
      </article>
    </div>
  </main>
</template>
