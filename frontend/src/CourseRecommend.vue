<script setup>
import { computed, nextTick, onUnmounted, ref } from 'vue';
import { changedFields, fieldLabels, preferenceTags, productTypes, regions, relaxedLabels, travelLabel } from './courseOptions.js';
import { discountPercent } from './productPrice.js';
import { sessionPost } from './security.js';
import './Market.css';
import './CourseRecommend.css';

defineProps({ signedInAs: String, checkingSession: Boolean });

const won = new Intl.NumberFormat('ko-KR');
const sentence = ref('');
const emptyForm = () => ({
  startDate: '', endDate: '', people: '', budget: '', region: '',
  productTypes: [], preferences: [], flexibleDays: 0,
});
const form = ref(emptyForm());
// 정한 조건이 하나라도 있으면 다음 문장은 그 조건을 고치는 말로 본다.
const editing = computed(() => changedFields(emptyForm(), form.value).length > 0);
const parsing = ref(false);
const parseFeedback = ref('');
const searching = ref(false);
const feedback = ref('');
const result = ref(null);
const reasons = ref({});
const reasonStatus = ref('idle');
const resultHeading = ref();
// 코스 순위 → 'saving' | 'saved' | 실패 안내 문구
const saveStatus = ref({});
// 바꾸는 중인 매물 번호, 코스 순위 → 실패 안내 문구, 코스 순위 → 이미 보여준 매물
const replacingId = ref(null);
const replaceError = ref({});
let shownIds = {};
// 한국 시간 기준 오늘 날짜 (YYYY-MM-DD)
const today = new Intl.DateTimeFormat('sv-SE', { timeZone: 'Asia/Seoul' }).format(new Date());
const relaxed = computed(() => (result.value?.relaxed ?? []).map(key => relaxedLabels[key] ?? key));
let controller = new AbortController();

function postJson(path, body, signal) {
  return sessionPost(path, {
    headers: { 'Content-Type': 'application/json' },
    body: JSON.stringify(body),
    signal,
  });
}

function failureMessage(status) {
  if (status === 401) return '로그인이 만료됐어요. 다시 로그인해 주세요.';
  if (status === 400) return '여행 조건을 확인해 주세요.';
  return '요청을 처리하지 못했어요. 잠시 후 다시 시도해 주세요.';
}

function previousConditions() {
  const { startDate, endDate, people, budget, region } = form.value;
  return {
    ...form.value,
    startDate: startDate || null,
    endDate: endDate || null,
    people: people || null,
    budget: budget || null,
    region: region || null,
  };
}

function clearConditions() {
  form.value = emptyForm();
  sentence.value = '';
  parseFeedback.value = '';
}

async function parseSentence() {
  if (parsing.value || !sentence.value.trim()) return;
  parsing.value = true;
  parseFeedback.value = '';
  try {
    const before = form.value;
    const wasEditing = editing.value;
    const response = await postJson('/api/courses/parse', {
      sentence: sentence.value.trim(),
      previousConditions: wasEditing ? previousConditions() : null,
    });
    if (!response.ok) {
      parseFeedback.value = failureMessage(response.status);
      return;
    }
    const { conditions, missingFields } = await response.json();
    form.value = {
      startDate: conditions.startDate ?? '',
      endDate: conditions.endDate ?? '',
      people: conditions.people ?? '',
      budget: conditions.budget ?? '',
      region: conditions.region ?? '',
      productTypes: [...conditions.productTypes],
      preferences: [...conditions.preferences],
      flexibleDays: conditions.flexibleDays,
    };
    sentence.value = '';
    const names = fields => fields.map(field => fieldLabels[field] ?? field).join(', ');
    const changed = changedFields(before, form.value);
    const done = !wasEditing ? '여행 조건을 채웠어요.'
      : changed.length ? `바꾼 조건: ${names(changed)}.` : '바뀐 조건이 없어요.';
    parseFeedback.value = missingFields.length
      ? `${done} ${names(missingFields)}도 알려 주세요. 이어서 말하거나 아래에 직접 입력하면 돼요.`
      : `${done} 확인한 뒤 추천받아 주세요.`;
  } catch {
    parseFeedback.value = '서버에 연결하지 못했어요. 잠시 후 다시 시도해 주세요.';
  } finally {
    parsing.value = false;
  }
}

async function recommend() {
  if (searching.value) return;
  controller.abort();
  controller = new AbortController();
  const { signal } = controller;
  searching.value = true;
  feedback.value = '';
  result.value = null;
  reasons.value = {};
  reasonStatus.value = 'idle';
  saveStatus.value = {};
  replacingId.value = null;
  replaceError.value = {};
  shownIds = {};
  try {
    const response = await postJson('/api/courses/recommend', {
      ...form.value,
      region: form.value.region || null,
    }, signal);
    if (!response.ok) {
      feedback.value = failureMessage(response.status);
      return;
    }
    const data = await response.json();
    if (signal.aborted) return;
    result.value = data;
    if (data.courses.length) void loadReasons(data.requestId, signal);
    await nextTick();
    resultHeading.value?.focus();
  } catch {
    if (!signal.aborted) feedback.value = '서버에 연결하지 못했어요. 잠시 후 다시 시도해 주세요.';
  } finally {
    searching.value = false;
  }
}

// 추천 이유는 오래 걸릴 수 있어 코스를 먼저 보여준 뒤 채운다.
async function loadReasons(requestId, signal) {
  reasonStatus.value = 'loading';
  try {
    const response = await postJson('/api/courses/reasons', { requestId }, signal);
    if (!response.ok) throw new Error('Reason request failed');
    const data = await response.json();
    if (signal.aborted) return;
    reasons.value = Object.fromEntries(data.reasons.map(reason => [reason.rank, reason.text]));
    reasonStatus.value = 'ready';
  } catch {
    if (!signal.aborted) reasonStatus.value = 'error';
  }
}

// 코스에서 매물 하나만 같은 날 쓸 수 있는 다른 매물로 바꾼다.
async function replaceItem(rank, productId) {
  if (replacingId.value !== null) return;
  const { requestId } = result.value;
  const { signal } = controller;
  const shown = [...(shownIds[rank] ?? []), productId].slice(-100);
  replacingId.value = productId;
  replaceError.value[rank] = '';
  try {
    const response = await postJson('/api/courses/replace', { requestId, rank, productId, excludedProductIds: shown }, signal);
    const data = await response.json().catch(() => ({}));
    if (signal.aborted) return;
    if (response.ok) {
      shownIds[rank] = shown;
      result.value.courses = result.value.courses.map(course => course.rank === rank ? data.course : course);
      reasons.value[rank] = data.reason;
      delete saveStatus.value[rank];
    } else if (data.code === 'REPLACEMENT_NOT_FOUND') {
      replaceError.value[rank] = '같은 날에 바꿀 수 있는 다른 매물이 없어요.';
    } else if (response.status === 404) {
      replaceError.value[rank] = '추천한 매물이 바뀌었어요. 다시 추천받아 주세요.';
    } else {
      replaceError.value[rank] = failureMessage(response.status);
    }
  } catch {
    if (!signal.aborted) replaceError.value[rank] = '서버에 연결하지 못했어요. 잠시 후 다시 시도해 주세요.';
  } finally {
    if (!signal.aborted) replacingId.value = null;
  }
}

async function saveCourse(rank) {
  if (['saving', 'saved'].includes(saveStatus.value[rank])) return;
  const { requestId } = result.value;
  const { signal } = controller;
  saveStatus.value[rank] = 'saving';
  let next;
  try {
    const response = await postJson('/api/courses', { requestId, rank });
    if (response.ok) next = 'saved';
    else if (response.status === 404) next = '추천받은 지 오래됐어요. 다시 추천받은 뒤 저장해 주세요.';
    else next = failureMessage(response.status);
  } catch {
    next = '코스를 저장하지 못했어요. 다시 시도해 주세요.';
  }
  // 저장하는 사이 새로 추천받았으면 이전 결과의 상태를 덮어쓰지 않는다.
  if (!signal.aborted) saveStatus.value[rank] = next;
}

// 양도 매물과 주변 장소는 날짜별로 같은 순번(seq)을 나눠 쓴다.
function schedule(course) {
  const entries = [
    ...course.items.map(item => ({ ...item, key: `item-${item.productId}`, at: item.startAt })),
    ...course.fillers.map(filler => ({ ...filler, key: `filler-${filler.contentId}`, at: filler.suggestedStartAt, filler: true })),
  ].sort((a, b) => a.dayNo - b.dayNo || a.seq - b.seq);
  const days = new Map();
  for (const entry of entries) {
    if (!days.has(entry.dayNo)) days.set(entry.dayNo, { dayNo: entry.dayNo, date: entry.at.slice(0, 10), entries: [] });
    days.get(entry.dayNo).entries.push(entry);
  }
  return [...days.values()];
}

onUnmounted(() => controller.abort());
</script>

<template>
  <main class="market-container market-page">
    <h1>AI 맞춤 여행 코스 추천</h1>
    <nav class="account-tabs" aria-label="코스 메뉴">
      <a href="#/courses" aria-current="page">코스 추천</a>
      <a href="#/courses/saved">저장한 코스</a>
    </nav>

    <p v-if="checkingSession" role="status">로그인 상태를 확인 중이에요.</p>
    <section v-else-if="!signedInAs" class="message">
      <p>코스를 추천받으려면 로그인해 주세요.</p>
      <a href="#/login">로그인</a>
    </section>

    <div v-else class="market-split course-split">
      <section class="market-panel">
        <h2>여행 조건</h2>
        <form class="course-sentence" @submit.prevent="parseSentence">
          <label>{{ editing ? '이어서 고치기' : '문장으로 입력' }}
            <textarea v-model="sentence" rows="3" maxlength="500"
                      :placeholder="editing ? '예: 예산은 40만 원으로 하고 하루 더 있을래' : '예: 다음 주 금요일부터 1박 2일, 둘이서 30만 원으로 강릉 바다 보러 가고 싶어'"></textarea>
          </label>
          <button type="submit" :disabled="parsing || !sentence.trim()">{{ parsing ? '조건 찾는 중…' : editing ? '조건 고치기' : '조건 채우기' }}</button>
          <button v-if="editing" type="button" class="course-secondary" :disabled="parsing || searching" @click="clearConditions">조건 비우기</button>
          <p v-if="parseFeedback" role="status">{{ parseFeedback }}</p>
        </form>

        <form @submit.prevent="recommend">
          <fieldset :disabled="searching || parsing" class="market-conditions">
            <label>여행 지역
              <select v-model="form.region">
                <option value="">어디든</option>
                <option v-for="(name, code) in regions" :key="code" :value="code">{{ name }}</option>
              </select>
            </label>
            <label>출발 날짜<input v-model="form.startDate" type="date" required :min="today"></label>
            <label>종료 날짜<input v-model="form.endDate" type="date" required :min="form.startDate || today"></label>
            <label>날짜 조정
              <select v-model.number="form.flexibleDays">
                <option v-for="day in 8" :key="day" :value="day - 1">{{ day === 1 ? '조정 안 함' : `앞뒤 ${day - 1}일` }}</option>
              </select>
            </label>
            <label>여행 인원<input v-model.number="form.people" type="number" required min="1" max="10"></label>
            <label>총예산 (원)<input v-model.number="form.budget" type="number" required min="1" max="2147483647"></label>
            <div role="group" aria-labelledby="course-types">
              <span id="course-types" class="course-group-label">상품 유형 (선택 안 하면 전체)</span>
              <label v-for="(name, type) in productTypes" :key="type" class="course-chip">
                <input v-model="form.productTypes" type="checkbox" :value="type">{{ name }}
              </label>
            </div>
            <div role="group" aria-labelledby="course-preferences">
              <span id="course-preferences" class="course-group-label">선호</span>
              <label v-for="tag in preferenceTags" :key="tag" class="course-chip">
                <input v-model="form.preferences" type="checkbox" :value="tag">{{ tag }}
              </label>
            </div>
            <button type="submit">{{ searching ? '코스 찾는 중…' : '코스 추천받기' }}</button>
          </fieldset>
        </form>
      </section>

      <section class="course-results" aria-live="polite">
        <p v-if="feedback" class="market-panel signup-error" role="alert">{{ feedback }}</p>
        <div v-else-if="!result" class="market-panel market-empty">
          <h2>추천 일정</h2>
          <p>{{ searching ? '조건에 맞는 코스를 찾고 있어요.' : '여행 조건을 입력하면 판매 중인 매물로 코스를 만들어 드려요.' }}</p>
        </div>
        <div v-else-if="!result.courses.length" class="market-panel market-empty">
          <h2 ref="resultHeading" tabindex="-1">조건에 맞는 코스가 없어요</h2>
          <p>날짜나 지역, 예산을 바꿔 다시 찾아보세요.</p>
        </div>
        <template v-else>
          <h2 ref="resultHeading" tabindex="-1">추천 코스 {{ result.courses.length }}개</h2>
          <p v-if="relaxed.length" class="course-notice">조건에 딱 맞는 코스가 없어 {{ relaxed.join(', ') }}.</p>
          <article v-for="course in result.courses" :key="course.rank" class="market-panel course-card">
            <header class="market-page-heading">
              <div>
                <span class="type">추천 {{ course.rank }}</span>
                <h3>{{ regions[course.region] ?? course.region }} · {{ course.startDate }}{{ course.endDate === course.startDate ? '' : ` ~ ${course.endDate}` }}</h3>
              </div>
              <div class="market-price">
                <span v-if="discountPercent(course.totalOriginPrice, course.totalPrice) !== null">{{ discountPercent(course.totalOriginPrice, course.totalPrice) }}%</span>
                <strong>{{ won.format(course.totalPrice) }}원</strong>
                <del v-if="course.totalOriginPrice > course.totalPrice">{{ won.format(course.totalOriginPrice) }}원</del>
              </div>
            </header>
            <p v-if="reasons[course.rank]" class="course-reason">{{ reasons[course.rank] }}</p>
            <p v-else-if="reasonStatus === 'loading'" class="course-reason">추천 이유를 쓰고 있어요.</p>
            <section v-for="day in schedule(course)" :key="day.dayNo">
              <h4>{{ day.dayNo }}일차 <small>{{ day.date }}</small></h4>
              <ol class="course-schedule">
                <li v-for="(entry, index) in day.entries" :key="entry.key">
                  <time :datetime="entry.at">{{ entry.at.slice(11, 16) }}</time>
                  <div>
                    <span class="type">{{ entry.filler ? (entry.contentType === 'RESTAURANT' ? '주변 음식점' : '주변 관광지') : productTypes[entry.type] }}</span>
                    <b v-if="entry.filler">{{ entry.title }}</b>
                    <a v-else :href="`#/products/${entry.productId}`" target="_blank" rel="noopener" :aria-label="`${entry.title} 상세 보기 (새 창)`">{{ entry.title }}</a>
                    <small v-if="entry.travelMinutesFromPrev != null">{{ travelLabel(entry, index === 0) }}</small>
                  </div>
                  <div v-if="!entry.filler" class="course-price">
                    <span>{{ won.format(entry.price) }}원</span>
                    <button type="button" class="course-replace" :aria-label="`${entry.title} 다른 매물로 바꾸기`"
                            :disabled="replacingId !== null || reasonStatus === 'loading' || saveStatus[course.rank] === 'saving'"
                            @click="replaceItem(course.rank, entry.productId)">{{ replacingId === entry.productId ? '찾는 중…' : '바꾸기' }}</button>
                  </div>
                </li>
              </ol>
            </section>
            <small v-if="[...course.items, ...course.fillers].some(entry => entry.travelMinutesEstimated)" class="course-estimate">이동시간은 자동차 기준이고, '약'은 직선거리로 추정한 시간이에요.</small>
            <p v-if="replaceError[course.rank]" class="signup-error" role="alert">{{ replaceError[course.rank] }}</p>
            <div class="course-actions" role="status">
              <template v-if="saveStatus[course.rank] === 'saved'">
                <span>코스를 저장했어요.</span>
                <a href="#/courses/saved">저장한 코스 보기</a>
              </template>
              <template v-else>
                <button type="button" :aria-label="`추천 ${course.rank} 코스 저장`"
                        :disabled="saveStatus[course.rank] === 'saving' || reasonStatus === 'loading' || replacingId !== null"
                        @click="saveCourse(course.rank)">{{ saveStatus[course.rank] === 'saving' ? '저장 중…' : '코스 저장' }}</button>
                <span v-if="saveStatus[course.rank] && saveStatus[course.rank] !== 'saving'" class="signup-error">{{ saveStatus[course.rank] }}</span>
              </template>
            </div>
          </article>
        </template>
      </section>
    </div>
  </main>
</template>
