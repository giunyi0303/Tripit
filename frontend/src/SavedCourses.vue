<script setup>
import { onUnmounted, ref, watch } from 'vue';
import { productTypes, travelLabel } from './courseOptions.js';
import { sessionRequest } from './security.js';
import CourseMap from './CourseMap.vue';
import { dayColor, stopNo } from './kakaoMap.js';
import './Market.css';
import './CourseRecommend.css';

const props = defineProps({ signedInAs: String, checkingSession: Boolean });

const won = new Intl.NumberFormat('ko-KR');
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
    <h1>저장한 코스</h1>
    <nav class="account-tabs" aria-label="코스 메뉴">
      <a href="#/courses">코스 추천</a>
      <a href="#/courses/saved" aria-current="page">저장한 코스</a>
      <a href="#/courses/alerts">코스 알림</a>
    </nav>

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
      <p><a href="#/courses">코스 추천</a>에서 마음에 드는 코스를 저장해 보세요.</p>
    </section>

    <div v-else class="course-results">
      <article v-for="course in courses" :key="course.id" class="market-panel course-card">
        <header class="market-page-heading">
          <div>
            <h2>{{ course.title }}</h2>
            <p>{{ course.startDate }}{{ course.endDate === course.startDate ? '' : ` ~ ${course.endDate}` }}{{ course.people ? ` · ${course.people}명` : '' }} · 매물 {{ course.itemCount }}개</p>
          </div>
          <div class="market-price"><strong>{{ won.format(course.totalPrice) }}원</strong></div>
        </header>
        <p v-if="course.changedItemCount" class="course-notice">저장한 뒤 바뀐 매물이 {{ course.changedItemCount }}개 있어요.</p>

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
            <p v-if="detail.reason" class="course-reason">{{ detail.reason }}</p>
            <CourseMap :days="schedule(detail)" />
            <section v-for="(day, dayIndex) in schedule(detail)" :key="day.dayNo">
              <h4>{{ day.dayNo }}일차 <small>{{ day.date }}</small></h4>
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
