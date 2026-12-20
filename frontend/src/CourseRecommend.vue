<script setup>
import { computed, nextTick, onMounted, onUnmounted, reactive, ref, watch } from 'vue';
import SearchProcess from './SearchProcess.vue';
import CourseTradeOffs from './CourseTradeOffs.vue';
import { activities, travelStyles, budgets, changedFields, fieldLabels, fixableFields, mainRegions, paces, preferenceTags, productTypes, regions, relaxedLabels, travelLabel, tripLength, tripLengths } from './courseOptions.js';
import { discountPercent } from './productPrice.js';
import { isTourPhoto, tourPhotoCredit } from './photoCredit.js';
import { dayColor, stopNo } from './kakaoMap.js';
import { sessionPost } from './security.js';
import CourseMap from './CourseMap.vue';
import CourseMenu from './CourseMenu.vue';
import './Market.css';
import './CourseRecommend.css';

const props = defineProps({ signedInAs: String, checkingSession: Boolean });
// 코스 저장은 로그인한 회원만 할 수 있다. 추천은 누구나 받는다.
const canSave = computed(() => Boolean(props.signedInAs));
// 개발자 아이디(TRIPIT_DEV_IDS)로 로그인했으면 추천 결과 아래에 탐색 과정을 볼 수 있다
const isDev = ref(false);
watch(() => props.signedInAs, async loginId => {
  isDev.value = false;
  if (!loginId) return;
  const response = await fetch('/api/dev/access', { cache: 'no-store' }).catch(() => null);
  isDev.value = Boolean(response?.ok && (await response.json()).dev);
}, { immediate: true });

const won = new Intl.NumberFormat('ko-KR');
const sentence = ref('');
const emptyForm = () => ({
  startDate: '', endDate: '', nights: '', people: '', budget: '', region: '',
  productTypes: [], preferences: [], flexibleDays: 0, avoid: [], pace: '', fixedFields: [],
  requiredActivities: [], stayPolicy: '', travelStyle: '',
});
const form = ref(emptyForm());
// 정한 조건이 하나라도 있으면 다음 문장은 그 조건을 고치는 말로 본다.
const editing = computed(() => changedFields(emptyForm(), form.value).length > 0);
// 날짜를 직접 고르는 중인지. 아니면 언제든 좋다는 뜻이다.
const picksDates = ref(false);
const showsAllRegions = ref(false);
const visibleRegions = computed(() => Object.keys(regions)
  .filter(code => showsAllRegions.value || mainRegions.includes(code) || code === form.value.region));
const lengthOptions = computed(() => {
  const nights = form.value.nights;
  return [...Object.keys(tripLengths).map(Number), ...(nights === '' || nights in tripLengths ? [] : [nights])];
});
// 고른 조건만 모은 한 줄. 아무것도 고르지 않았으면 빈 문자열
const summary = computed(() => {
  const { startDate, endDate, nights, people, budget, region, flexibleDays } = form.value;
  const range = !endDate ? `${startDate} 출발` : !startDate ? `${endDate} 도착`
    : startDate === endDate ? startDate : `${startDate} ~ ${endDate}`;
  const dates = startDate || endDate ? `${range}${flexibleDays ? ` (앞뒤 ${flexibleDays}일)` : ''}`
    : nights === '' ? '' : tripLength(nights);
  return [
    regions[region], dates, people && `${people}명`, budget && `${won.format(budget)}원 이하`,
    ...form.value.productTypes.map(type => productTypes[type]), ...form.value.preferences,
    ...form.value.avoid.map(tag => `${tag} 빼고`), paces[form.value.pace],
    ...form.value.requiredActivities.map(activity => `${activity} 꼭`), form.value.stayPolicy ? '매일 밤 숙소' : '',
    travelStyles[form.value.travelStyle] ? `${travelStyles[form.value.travelStyle]} 여행` : '',
    form.value.fixedFields.length ? `${form.value.fixedFields.map(field => fixableFields[field]).join('·')} 고정` : '',
  ].filter(Boolean).join(' · ');
});
const examples = ['강릉 바다 1박 2일', '둘이서 20만 원', '부산 당일치기'];
// 문장에서 찾지 못해 다시 물어볼 조건과 질문
const questions = { region: '어디로 갈까요?', dates: '언제 떠나세요?', people: '몇 명이서 가세요?', budget: '예산은 얼마예요?' };
const asked = ref([]);
const parsing = ref(false);
const parseFeedback = ref('');
// 문장에서 알아들었지만 추천에 반영하지 못한 희망사항 ("아이 동반" 등)
const unsupported = ref([]);
// 코스가 적게 나왔을 때 조건 하나를 바꾸면 더 나오는 대안
const tradeOffs = ref(null);
// 매물 상세에서 "이 매물로 여행 코스 만들기"로 들어오면 그 매물을 모든 코스에 넣는다
const anchor = ref(null);
const anchorError = ref('');
// 말로 코스 고치기 ("2번 코스에서 숙소만 더 싼 걸로")
const courseEdit = reactive({ sentence: '', busy: false, message: '', error: '' });
function wishesOf(conditions) {
  return {
    avoid: [...(conditions.avoid ?? [])], pace: conditions.pace ?? '', fixedFields: [...(conditions.fixedFields ?? [])],
    requiredActivities: [...(conditions.requiredActivities ?? [])], stayPolicy: conditions.stayPolicy ?? '',
    travelStyle: conditions.travelStyle ?? '',
  };
}
// 빼고 싶은 것: 취향 태그와, 문장에서 싫다고 한 활동 ("서핑은 싫어")
const avoidOptions = computed(() => [...preferenceTags, ...form.value.avoid.filter(name => !preferenceTags.includes(name))]);
const searching = ref(false);
const feedback = ref('');
const result = ref(null);
const reasons = ref({});
const reasonStatus = ref('idle');
const resultHeading = ref();
// 불러오지 못한 사진 주소
const failedPhotos = reactive(new Set());
// 조건 없이 무작위로 추천한 결과인지
const randomResult = ref(false);
// 코스 순위 → 'saving' | 'saved' | 실패 안내 문구
const saveStatus = ref({});
// 바꾸는 중인 매물 번호, 코스 순위 → 실패 안내 문구, 코스 순위 → 이미 보여준 매물
const replacingId = ref(null);
const replaceError = ref({});
let shownIds = {};
// 한국 시간 기준 오늘 날짜 (YYYY-MM-DD)
const today = new Intl.DateTimeFormat('sv-SE', { timeZone: 'Asia/Seoul' }).format(new Date());
// 결과를 하나씩 넘겨 보는지('one'), 나란히 비교하는지('compare')와 지금 보는 코스 순번
// 이 결과를 얻은 조건(코스 알림을 만들 때 그대로 쓴다)과 코스 알림 상태: '' | 'saving' | 'saved' | 실패 안내 문구
let lastRequest = null;
const alertStatus = ref('');
// 알림을 눌러 들어왔을 때 보여줄 안내
const alertNotice = ref('');
const view = ref('one');
// 좁은 화면에서는 추천을 받으면 조건 입력을 한 줄 요약으로 접어 결과가 먼저 보이게 한다 (넓은 화면은 CSS로 무시)
const panelFolded = ref(false);
// 말로 고치기 예시. 누르면 입력칸에 채운다 (보내기는 사용자가 한다)
const editExamples = computed(() => [
  `${(result.value?.courses.length ?? 0) > 1 ? '2번 코스 ' : ''}더 싼 숙소로 바꿔줘`,
  '이동 좀 줄여줘',
  '남은 예산으로 체험 하나 더',
]);
const current = ref(0);
const visibleCourses = computed(() => {
  const courses = result.value?.courses ?? [];
  return view.value === 'one' && courses.length ? [courses[Math.min(current.value, courses.length - 1)]] : [];
});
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

// 비운 조건은 null로 보내면 서버가 그 조건을 빼고 추천한다.
function conditionsOf({ nights, startDate, endDate, people, budget, region, pace, stayPolicy, travelStyle, ...rest }) {
  return {
    ...rest,
    travelStyle: travelStyle || null,
    pace: pace || null,
    stayPolicy: stayPolicy || null,
    startDate: startDate || null,
    endDate: endDate || null,
    people: people || null,
    budget: budget || null,
    region: region || null,
  };
}

// 문장에서 찾지 못했고 아직 비어 있는 조건만 다시 묻는다.
function asks(field) {
  if (!asked.value.includes(field)) return false;
  const { startDate, endDate, nights } = form.value;
  return field === 'dates' ? !startDate && !endDate && nights === '' : !form.value[field];
}

function changePeople(step) {
  const next = (form.value.people || 0) + step;
  form.value.people = next < 1 ? '' : Math.min(10, next);
}

// 언제든으로 바꾸면 고른 날짜를, 날짜 고르기로 바꾸면 기간을 지운다.
function choosePicksDates(picks) {
  picksDates.value = picks;
  Object.assign(form.value, { startDate: '', endDate: '', nights: '', flexibleDays: 0 });
}

function dropEarlierEnd() {
  if (form.value.endDate && form.value.endDate < form.value.startDate) form.value.endDate = '';
}

function clearConditions() {
  form.value = emptyForm();
  picksDates.value = false;
  sentence.value = '';
  parseFeedback.value = '';
  unsupported.value = [];
  asked.value = [];
}

// 한글을 조합하는 중에 누른 Enter는 보내지 않는다.
function submitOnEnter(event) {
  if (event.isComposing) return;
  event.preventDefault();
  void parseSentence();
}

// 문장에서 조건을 채운 뒤 바로 추천한다.
async function parseSentence() {
  if (parsing.value || searching.value || !sentence.value.trim()) return;
  parsing.value = true;
  parseFeedback.value = '';
  try {
    const before = form.value;
    const wasEditing = editing.value;
    const response = await postJson('/api/courses/parse', {
      sentence: sentence.value.trim(),
      previousConditions: wasEditing ? conditionsOf(before) : null,
    });
    if (!response.ok) {
      parseFeedback.value = failureMessage(response.status);
      return;
    }
    const { conditions, nights, missingFields, unsupported: notApplied = [] } = await response.json();
    const hasDates = Boolean(conditions.startDate || conditions.endDate);
    form.value = {
      startDate: conditions.startDate ?? '',
      endDate: conditions.endDate ?? '',
      // 날짜를 정하면 기간은 필요 없고, 기간을 다시 말하지 않았으면 그대로 둔다
      nights: nights ?? (hasDates ? '' : before.nights),
      people: conditions.people ?? '',
      budget: conditions.budget ?? '',
      region: conditions.region ?? '',
      productTypes: [...conditions.productTypes],
      preferences: [...conditions.preferences],
      flexibleDays: conditions.flexibleDays,
      ...wishesOf(conditions),
    };
    unsupported.value = notApplied;
    sentence.value = '';
    const names = fields => fields.map(field => fieldLabels[field] ?? field).join(', ');
    const changed = changedFields(before, form.value);
    picksDates.value = hasDates;
    if (!changed.length) {
      parseFeedback.value = wasEditing ? '바뀐 조건이 없어요.' : '문장에서 여행 조건을 찾지 못했어요. 아래에서 골라 주세요.';
      return;
    }
    asked.value = Object.keys(questions).filter(field => field === 'region'
      ? !conditions.region : missingFields.includes(field === 'dates' ? 'startDate' : field));
    parseFeedback.value = `${wasEditing ? '바꾼' : '찾은'} 조건: ${names(changed)}. 다르면 아래에서 고쳐 주세요.`;
    parsing.value = false;
    void recommend();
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
  randomResult.value = !summary.value;
  feedback.value = '';
  result.value = null;
  tradeOffs.value = null;
  Object.assign(courseEdit, { sentence: '', busy: false, message: '', error: '' });
  reasons.value = {};
  reasonStatus.value = 'idle';
  saveStatus.value = {};
  alertStatus.value = '';
  alertNotice.value = '';
  view.value = 'one';
  current.value = 0;
  replacingId.value = null;
  replaceError.value = {};
  shownIds = {};
  lastRequest = { ...conditionsOf(form.value), nights: form.value.nights === '' ? null : form.value.nights };
  const request = { ...lastRequest, anchorProductId: anchor.value?.productId ?? null };
  try {
    const response = await postJson('/api/courses/recommend', request, signal);
    if (!response.ok) {
      // 중심 매물과 맞지 않는 조건이면 서버가 무엇이 안 맞는지 알려 준다
      const error = anchor.value && [400, 404].includes(response.status) ? await response.json().catch(() => ({})) : {};
      feedback.value = error.message ?? failureMessage(response.status);
      return;
    }
    const data = await response.json();
    if (signal.aborted) return;
    result.value = data;
    panelFolded.value = true;
    if (data.courses.length) void loadReasons(data.requestId, signal);
    if (!randomResult.value && !anchor.value && data.courses.length < 3) void loadTradeOffs(lastRequest, signal);
    await nextTick();
    resultHeading.value?.focus();
  } catch {
    if (!signal.aborted) feedback.value = '서버에 연결하지 못했어요. 잠시 후 다시 시도해 주세요.';
  } finally {
    searching.value = false;
  }
}

// 대안은 코스를 먼저 보여준 뒤 찾는다. 실패해도 코스에는 영향이 없어 조용히 넘어간다.
async function loadTradeOffs(request, signal) {
  try {
    const response = await postJson('/api/courses/tradeoffs', request, signal);
    if (!response.ok || signal.aborted) return;
    const data = await response.json();
    if (!signal.aborted && data.suggestions.length) tradeOffs.value = data;
  } catch {
    // 대안 없이 그대로 둔다
  }
}

function applyTradeOff(option) {
  const request = option.request;
  form.value = {
    startDate: request.startDate ?? '', endDate: request.endDate ?? '',
    nights: request.nights ?? '', people: request.people ?? '', budget: request.budget ?? '',
    region: request.region ?? '', productTypes: [...(request.productTypes ?? [])],
    preferences: [...(request.preferences ?? [])], flexibleDays: request.flexibleDays ?? 0,
    ...wishesOf(request),
  };
  picksDates.value = Boolean(request.startDate || request.endDate);
  parseFeedback.value = `‘${option.label}’ 대안으로 다시 찾았어요.`;
  asked.value = [];
  void recommend();
}

// 추천 이유는 오래 걸릴 수 있어 코스를 먼저 보여준 뒤 채운다.
async function loadReasons(requestId, signal) {
  reasonStatus.value = 'loading';
  try {
    const response = await postJson('/api/courses/reasons', { requestId }, signal);
    // 추천 결과는 1시간 뒤 만료된다. 그때는 다시 추천받도록 안내한다
    if (response.status === 404) {
      reasonStatus.value = 'expired';
      return;
    }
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

async function editCourse() {
  const sentenceText = courseEdit.sentence.trim();
  if (courseEdit.busy || !sentenceText || replacingId.value !== null) return;
  const { requestId } = result.value;
  const { signal } = controller;
  const rank = result.value.courses[current.value]?.rank ?? 1;
  courseEdit.busy = true;
  courseEdit.message = '';
  courseEdit.error = '';
  try {
    const response = await postJson('/api/courses/edit', {
      requestId, rank, sentence: sentenceText, excludedProductIds: Object.values(shownIds).flat().slice(-100),
    }, signal);
    const data = await response.json().catch(() => ({}));
    if (signal.aborted) return;
    if (response.ok && data.action === 'STYLE') {
      // 여행 스타일은 코스 하나가 아니라 추천 전체를 바꾼다
      courseEdit.busy = false;
      form.value = { ...form.value, travelStyle: data.travelStyle };
      parseFeedback.value = data.message;
      await recommend();
      return;
    }
    if (response.ok) {
      if (data.replacedProductId) shownIds[data.rank] = [...(shownIds[data.rank] ?? []), data.replacedProductId].slice(-100);
      result.value.courses = result.value.courses.map(course => course.rank === data.rank ? data.course : course);
      reasons.value[data.rank] = data.reason;
      delete saveStatus.value[data.rank];
      current.value = Math.max(0, result.value.courses.findIndex(course => course.rank === data.rank));
      courseEdit.message = data.message;
      courseEdit.sentence = '';
    } else if (response.status === 400 || data.code === 'REPLACEMENT_NOT_FOUND') {
      courseEdit.error = data.message ?? failureMessage(response.status);
    } else if (response.status === 404) {
      courseEdit.error = '추천한 매물이 바뀌었어요. 다시 추천받아 주세요.';
    } else {
      courseEdit.error = failureMessage(response.status);
    }
  } catch {
    if (!signal.aborted) courseEdit.error = '서버에 연결하지 못했어요. 잠시 후 다시 시도해 주세요.';
  } finally {
    if (!signal.aborted) courseEdit.busy = false;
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

// 추천 이유를 받지 못했을 때 화면에서 만드는 문장. 서버의 기본 문장과 같은 모양이다.
function fallbackReason(course) {
  const nights = Math.round((Date.parse(course.endDate) - Date.parse(course.startDate)) / 86400000);
  const percent = discountPercent(course.totalOriginPrice, course.totalPrice);
  const titles = course.items.slice(0, 2).map(item => `「${item.title}」`).join(', ');
  const place = `${regions[course.region] ?? course.region} ${tripLength(nights)} 코스예요.`;
  return `${percent ? `원가 대비 ${percent}% 저렴한 ` : ''}${place} ${titles}${course.items.length > 2 ? ' 등' : ''} 상품 ${course.items.length}개가 모두 ${won.format(course.totalPrice)}원이에요.`;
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

// 코스의 매물을 모두 쓸 수 있는 최대 인원
function capacityOf(course) {
  return Math.min(...course.items.map(item => item.capacity));
}

function hasPhoto(item) {
  return Boolean(item.thumbnailUrl) && !failedPhotos.has(item.thumbnailUrl);
}

// 코스 위에 크게 보여줄 매물 사진. 같은 사진은 한 번만 쓴다.
function photosOf(course) {
  const seen = new Set();
  return course.items.filter(item => hasPhoto(item) && !seen.has(item.thumbnailUrl) && seen.add(item.thumbnailUrl)).slice(0, 3);
}

// 코스 요약: 기간과 유형별 매물 수
function factsOf(course) {
  const nights = Math.round((Date.parse(course.endDate) - Date.parse(course.startDate)) / 86400000);
  const counts = {};
  for (const item of course.items) counts[item.type] = (counts[item.type] ?? 0) + 1;
  return [tripLength(nights), ...Object.entries(counts).map(([type, count]) => `${productTypes[type]} ${count}`), `${capacityOf(course)}명까지`];
}

function showCourse(index) {
  const count = result.value.courses.length;
  current.value = (index + count) % count;
  view.value = 'one';
}

// 휴대폰에서는 코스 카드를 옆으로 밀어 넘긴다. 지도를 움직일 때는 넘기지 않는다.
let touchStartX = null;
function swipeStart(event) {
  touchStartX = event.target.closest('.course-map') ? null : event.changedTouches[0].clientX;
}
function swipeEnd(event) {
  if (touchStartX === null) return;
  const moved = event.changedTouches[0].clientX - touchStartX;
  touchStartX = null;
  if (Math.abs(moved) > 60 && result.value.courses.length > 1) showCourse(current.value + (moved < 0 ? 1 : -1));
}

const nightsOf = course => Math.round((Date.parse(course.endDate) - Date.parse(course.startDate)) / 86400000);
const countOf = (course, type) => course.items.filter(item => item.type === type).length;
const discountOf = course => Math.max(0, course.totalOriginPrice - course.totalPrice);
// 하루 평균 이동시간(분)
const dailyTravelOf = course => Math.round([...course.items, ...course.fillers]
  .reduce((sum, entry) => sum + (entry.travelMinutesFromPrev ?? 0), 0) / (nightsOf(course) + 1));

// 값이 가장 좋은 코스의 순번들. 모두 같으면 비교할 게 없어 빈 목록이다.
function bestIndexes(values, better) {
  const best = better === 'max' ? Math.max(...values) : Math.min(...values);
  return values.every(value => value === best) ? [] : values.flatMap((value, index) => value === best ? [index] : []);
}

// 코스마다 붙이는 배지. 다른 코스보다 나은 점만 보여준다.
// 코스마다 붙은 목적("가성비 코스")을 번호와 함께 보여 준다. "2번 코스 고쳐줘"처럼 번호로 말할 수 있게 번호는 남긴다
function rankLabel(course) {
  return course.purposeLabel ? `${course.rank} · ${course.purposeLabel}` : `추천 ${course.rank}`;
}

// 좁은 탭에는 "코스"를 뺀다 ("2 · 가성비")
function tabLabel(course) {
  return course.purposeLabel ? `${course.rank} · ${course.purposeLabel.replace(/ 코스$/, '')}` : `추천 ${course.rank}`;
}

const badges = computed(() => {
  const courses = result.value?.courses ?? [];
  const byRank = Object.fromEntries(courses.map(course => [course.rank, []]));
  if (courses.length < 2) return byRank;
  const award = (label, valueOf, better) => bestIndexes(courses.map(valueOf), better)
    .forEach(index => byRank[courses[index].rank].push(label));
  award('할인 최고', discountOf, 'max');
  award('가장 저렴', course => course.totalPrice, 'min');
  award('일정 꽉 참', course => course.items.length + course.fillers.length, 'max');
  award('이동 적음', dailyTravelOf, 'min');
  return byRank;
});

// 비교 표의 줄. best는 강조할 칸의 순번이다.
const compareRows = computed(() => {
  const courses = result.value?.courses ?? [];
  const row = (label, valueOf, format, better) => ({
    label, values: courses.map(course => format(valueOf(course), course)),
    best: better ? bestIndexes(courses.map(valueOf), better) : [],
  });
  return [
    row('날짜', course => course.startDate, (start, course) => start === course.endDate ? start : `${start} ~ ${course.endDate.slice(5)}`),
    row('총액', course => course.totalPrice, value => `${won.format(value)}원`, 'min'),
    row('할인액', discountOf, (value, course) => value ? `${won.format(value)}원 (${discountPercent(course.totalOriginPrice, course.totalPrice)}%)` : '없음', 'max'),
    row('숙박', course => countOf(course, 'STAY'), value => value ? `숙박권 ${value}개` : '없음 (당일)'),
    row('체험', course => countOf(course, 'EXPERIENCE'), value => `${value}개`, 'max'),
    row('이용권', course => countOf(course, 'TICKET'), value => `${value}개`),
    row('들러 볼 곳', course => course.fillers.length, value => `${value}곳`, 'max'),
    row('하루 이동', dailyTravelOf, value => `차로 약 ${value}분`, 'min'),
    row('최대 인원', capacityOf, value => `${value}명까지`, 'max'),
  ];
});

// 맞는 코스가 없을 때: 이 조건으로 코스가 생기면 알려 달라고 저장한다.
async function createAlert() {
  if (!lastRequest || ['saving', 'saved'].includes(alertStatus.value)) return;
  alertStatus.value = 'saving';
  try {
    const response = await postJson('/api/course-alerts', lastRequest);
    const data = await response.json().catch(() => ({}));
    alertStatus.value = response.ok ? 'saved'
      : response.status === 400 && data.message ? data.message : failureMessage(response.status);
  } catch {
    alertStatus.value = '알림을 만들지 못했어요. 다시 시도해 주세요.';
  }
}

// 코스 알림을 눌러 #/courses?alert=번호로 들어오면 그 조건을 채우고 바로 다시 찾는다.
async function openAlertFromHash() {
  const id = window.location.hash.match(/^#\/courses\?alert=([1-9][0-9]*)$/)?.[1];
  if (!id || !props.signedInAs) return;
  history.replaceState(null, '', '#/courses');
  try {
    const response = await fetch(`/api/course-alerts/${id}`, { cache: 'no-store' });
    if (!response.ok) throw new Error('alert failed');
    const { summary: alertSummary, conditions } = await response.json();
    const hasDates = Boolean(conditions.startDate || conditions.endDate);
    form.value = {
      startDate: conditions.startDate ?? '', endDate: conditions.endDate ?? '',
      nights: conditions.nights ?? '', people: conditions.people ?? '', budget: conditions.budget ?? '',
      region: conditions.region ?? '', productTypes: [...(conditions.productTypes ?? [])],
      preferences: [...(conditions.preferences ?? [])], flexibleDays: conditions.flexibleDays ?? 0,
      ...wishesOf(conditions),
    };
    unsupported.value = [];
    picksDates.value = hasDates;
    sentence.value = '';
    parseFeedback.value = '';
    asked.value = [];
    await recommend();
    alertNotice.value = `코스 알림 조건으로 다시 찾았어요 · ${alertSummary}`;
  } catch {
    alertNotice.value = '코스 알림을 불러오지 못했어요. 코스 알림 목록에서 다시 열어 주세요.';
  }
}

// #/courses?product=번호로 들어오면 그 매물의 지역과 날짜를 채우고, 문장은 사용자가 이어서 말한다.
async function openAnchorFromHash() {
  const id = window.location.hash.match(/^#\/courses\?product=([1-9][0-9]*)$/)?.[1];
  if (!id) return;
  history.replaceState(null, '', '#/courses');
  anchorError.value = '';
  try {
    const response = await postJson('/api/courses/anchor', { productId: Number(id) });
    const data = await response.json().catch(() => ({}));
    if (!response.ok) {
      anchorError.value = data.message ?? '이 매물을 불러오지 못했어요.';
      return;
    }
    anchor.value = data;
    controller.abort();
    result.value = null;
    tradeOffs.value = null;
    form.value = { ...emptyForm(), region: data.region, startDate: data.startDate, endDate: data.endDate };
    picksDates.value = true;
    unsupported.value = [];
    asked.value = [];
    sentence.value = '';
    parseFeedback.value = '';
  } catch {
    anchorError.value = '서버에 연결하지 못했어요. 잠시 후 다시 시도해 주세요.';
  }
}

function dropAnchor() {
  anchor.value = null;
  result.value = null;
  tradeOffs.value = null;
}

function openFromHash() {
  void openAlertFromHash();
  void openAnchorFromHash();
}

// 넓은 화면에서 조건 입력칸을 화면에 보이는 높이로 맞춰, 아래의 추천받기 버튼이 늘 보이게 한다
const panel = ref();
let fitFrame = 0;
function fitPanel() {
  cancelAnimationFrame(fitFrame);
  fitFrame = requestAnimationFrame(() => {
    const el = panel.value;
    if (!el) return;
    const top = Math.max(16, el.parentElement.getBoundingClientRect().top);
    el.style.setProperty('--course-panel-max', `${Math.max(320, window.innerHeight - top - 16)}px`);
  });
}

onMounted(() => {
  window.addEventListener('hashchange', openFromHash);
  window.addEventListener('scroll', fitPanel, { passive: true });
  window.addEventListener('resize', fitPanel);
  openFromHash();
  fitPanel();
});
watch(() => [Boolean(result.value), searching.value], () => nextTick(fitPanel));
watch(() => props.signedInAs, () => void openAlertFromHash());

onUnmounted(() => {
  controller.abort();
  window.removeEventListener('hashchange', openFromHash);
  window.removeEventListener('scroll', fitPanel);
  window.removeEventListener('resize', fitPanel);
  cancelAnimationFrame(fitFrame);
});
</script>

<template>
  <main class="market-container market-page course-page">
    <CourseMenu current="recommend" :signed-in-as="canSave ? signedInAs : ''" :compact="Boolean(result) || searching" />

    <div class="market-split course-split">
      <section ref="panel" class="market-panel course-panel" :class="{ 'course-panel-folded': panelFolded && result && !searching }">
        <div class="course-folded" aria-live="polite">
          <p><span>찾은 조건</span>{{ summary || '조건 없이 무작위로 찾았어요' }}</p>
          <button type="button" class="course-secondary" @click="panelFolded = false">조건 바꾸기</button>
        </div>
        <h2>어떤 여행을 찾으세요?</h2>
        <div v-if="anchor" class="course-anchor" role="note">
          <p><span>이 매물을 넣은 코스를 만들어요</span>
            <b>{{ anchor.title }}</b>
            {{ productTypes[anchor.type] }} · {{ won.format(anchor.price) }}원 · {{ anchor.startDate }}{{ anchor.endDate !== anchor.startDate ? ` ~ ${anchor.endDate}` : '' }} · {{ anchor.people }}명까지</p>
          <button type="button" class="course-link" :disabled="searching" @click="dropAnchor">빼고 찾기</button>
        </div>
        <p v-if="anchorError" class="signup-error" role="alert">{{ anchorError }}</p>
        <form class="course-sentence" @submit.prevent="parseSentence">
          <label>{{ editing ? '이어서 고치기' : '말로 찾기' }}
            <textarea v-model="sentence" rows="2" maxlength="500" @keydown.enter.exact="submitOnEnter"
                      :placeholder="anchor ? '예: 이 숙소 포함해서 둘이 총 20만 원, 야경도 보고 싶어' : editing ? '예: 예산은 40만 원으로 하고 하루 더 있을래' : '예: 다음 주 금요일부터 1박 2일, 둘이서 30만 원으로 강릉 바다'"></textarea>
          </label>
          <div v-if="!editing" class="course-examples" role="group" aria-label="예시 문장">
            <button v-for="example in examples" :key="example" type="button" :disabled="parsing || searching" @click="sentence = example">{{ example }}</button>
          </div>
          <button type="submit" :disabled="parsing || searching || !sentence.trim()">{{ parsing ? '조건 찾는 중…' : editing ? '고쳐서 추천받기' : '이 문장으로 추천받기' }}</button>
          <p v-if="parseFeedback" role="status">{{ parseFeedback }}</p>
          <p v-if="unsupported.length" class="course-unsupported">
            {{ unsupported.map(wish => `‘${wish}’`).join(', ') }}{{ unsupported.length > 1 ? '는' : '은' }} 아직 매물 정보로 확인할 수 없어서 추천에 반영하지 못했어요.
          </p>
        </form>

        <form @submit.prevent="recommend">
          <fieldset :disabled="searching || parsing" class="market-conditions">
            <div class="course-pick-heading">
              <h3>직접 고르기</h3>
              <button v-if="editing" type="button" class="course-link" @click="clearConditions">모두 지우기</button>
            </div>
            <p class="course-hint">고르지 않은 조건은 빼고 추천해요.</p>

            <div role="radiogroup" aria-labelledby="course-region" :class="{ 'course-ask': asks('region') }">
              <span id="course-region" class="course-group-label">어디로<small v-if="asks('region')">{{ questions.region }}</small></span>
              <label class="course-chip"><input v-model="form.region" type="radio" name="region" value="">어디든</label>
              <label v-for="code in visibleRegions" :key="code" class="course-chip">
                <input v-model="form.region" type="radio" name="region" :value="code">{{ regions[code] }}
              </label>
              <button type="button" class="course-link" :aria-expanded="showsAllRegions" @click="showsAllRegions = !showsAllRegions">{{ showsAllRegions ? '접기' : '지역 더 보기' }}</button>
            </div>

            <div role="radiogroup" aria-labelledby="course-when" :class="{ 'course-ask': asks('dates') }">
              <span id="course-when" class="course-group-label">언제<small v-if="asks('dates')">{{ questions.dates }}</small></span>
              <label class="course-chip"><input type="radio" name="when" :checked="!picksDates" @change="choosePicksDates(false)">언제든</label>
              <label class="course-chip"><input type="radio" name="when" :checked="picksDates" @change="choosePicksDates(true)">날짜 고르기</label>
            </div>
            <div v-if="picksDates" class="course-dates">
              <label>출발<input v-model="form.startDate" type="date" :min="today" @change="dropEarlierEnd"></label>
              <label>도착 (선택)<input v-model="form.endDate" type="date" :min="form.startDate || today"></label>
              <label>날짜 조정
                <select v-model.number="form.flexibleDays">
                  <option v-for="day in 8" :key="day" :value="day - 1">{{ day === 1 ? '조정 안 함' : `앞뒤 ${day - 1}일` }}</option>
                </select>
              </label>
            </div>
            <div v-else role="radiogroup" aria-labelledby="course-length">
              <span id="course-length" class="course-group-label">기간</span>
              <label class="course-chip"><input v-model="form.nights" type="radio" name="nights" value="">상관없음</label>
              <label v-for="nights in lengthOptions" :key="nights" class="course-chip">
                <input v-model="form.nights" type="radio" name="nights" :value="nights">{{ tripLength(nights) }}
              </label>
            </div>

            <div role="group" aria-labelledby="course-people" :class="{ 'course-ask': asks('people') }">
              <span id="course-people" class="course-group-label">몇 명이서<small v-if="asks('people')">{{ questions.people }}</small></span>
              <div class="course-stepper">
                <button type="button" aria-label="한 명 줄이기" :disabled="!form.people" @click="changePeople(-1)">−</button>
                <output aria-live="polite">{{ form.people ? `${form.people}명` : '상관없음' }}</output>
                <button type="button" aria-label="한 명 늘리기" :disabled="form.people >= 10" @click="changePeople(1)">+</button>
              </div>
            </div>

            <div role="group" aria-labelledby="course-budget" :class="{ 'course-ask': asks('budget') }">
              <span id="course-budget" class="course-group-label">총예산<small v-if="asks('budget')">{{ questions.budget }}</small></span>
              <label class="course-chip"><input v-model="form.budget" type="radio" name="budget" value="">상관없음</label>
              <label v-for="amount in budgets" :key="amount" class="course-chip">
                <input v-model="form.budget" type="radio" name="budget" :value="amount">{{ amount / 10000 }}만 원
              </label>
              <label class="course-amount">직접 입력 (원)<input v-model.number="form.budget" type="number" min="1" max="2147483647" placeholder="예: 250000"></label>
            </div>

            <details class="course-more">
              <summary>상품 유형, 취향, 일정 고르기</summary>
              <div role="group" aria-labelledby="course-types">
                <span id="course-types" class="course-group-label">상품 유형</span>
                <label v-for="(name, type) in productTypes" :key="type" class="course-chip">
                  <input v-model="form.productTypes" type="checkbox" :value="type">{{ name }}
                </label>
              </div>
              <div role="group" aria-labelledby="course-preferences">
                <span id="course-preferences" class="course-group-label">취향</span>
                <label v-for="tag in preferenceTags" :key="tag" class="course-chip">
                  <input v-model="form.preferences" type="checkbox" :value="tag" :disabled="form.avoid.includes(tag)">{{ tag }}
                </label>
              </div>
              <div role="group" aria-labelledby="course-avoid">
                <span id="course-avoid" class="course-group-label">빼고 싶은 것</span>
                <label v-for="tag in avoidOptions" :key="tag" class="course-chip course-chip-avoid">
                  <input v-model="form.avoid" type="checkbox" :value="tag"
                    :disabled="form.preferences.includes(tag) || form.requiredActivities.includes(tag)">{{ tag }}
                </label>
              </div>
              <div role="group" aria-labelledby="course-required">
                <span id="course-required" class="course-group-label">꼭 할 것</span>
                <label v-for="activity in activities" :key="activity" class="course-chip">
                  <input v-model="form.requiredActivities" type="checkbox" :value="activity" :disabled="form.avoid.includes(activity)">{{ activity }}
                </label>
              </div>
              <div role="group" aria-labelledby="course-stay">
                <span id="course-stay" class="course-group-label">숙소</span>
                <label class="course-chip">
                  <input v-model="form.stayPolicy" type="checkbox" true-value="ALL_NIGHTS" false-value=""
                    :disabled="form.productTypes.length > 0 && !form.productTypes.includes('STAY')">매일 밤 숙소 필요
                </label>
              </div>
              <div role="radiogroup" aria-labelledby="course-style">
                <span id="course-style" class="course-group-label">여행 스타일</span>
                <label class="course-chip"><input v-model="form.travelStyle" type="radio" value="">보통</label>
                <label v-for="(name, style) in travelStyles" :key="style" class="course-chip">
                  <input v-model="form.travelStyle" type="radio" :value="style">{{ name }}
                </label>
              </div>
              <div role="radiogroup" aria-labelledby="course-pace">
                <span id="course-pace" class="course-group-label">일정</span>
                <label class="course-chip"><input v-model="form.pace" type="radio" value="">보통</label>
                <label v-for="(name, pace) in paces" :key="pace" class="course-chip">
                  <input v-model="form.pace" type="radio" :value="pace">{{ name }}
                </label>
              </div>
              <div role="group" aria-labelledby="course-fixed">
                <span id="course-fixed" class="course-group-label">바꾸면 안 되는 조건</span>
                <label v-for="(name, field) in fixableFields" :key="field" class="course-chip">
                  <input v-model="form.fixedFields" type="checkbox" :value="field">{{ name }}
                </label>
              </div>
            </details>

            <div class="course-submit">
              <p>{{ summary || '고른 조건이 없어요. 코스 3개를 무작위로 보여드려요.' }}</p>
              <button type="submit">{{ searching ? '코스 찾는 중…' : summary ? '코스 추천받기' : result && randomResult ? '다른 코스 보기' : '아무거나 추천받기' }}</button>
            </div>
          </fieldset>
        </form>
      </section>

      <section class="course-results" aria-live="polite">
        <p v-if="feedback" class="market-panel signup-error" role="alert">{{ feedback }}</p>
        <div v-else-if="searching" class="course-loading">
          <p role="status">조건에 맞는 코스를 찾고 있어요.</p>
          <div v-for="n in 2" :key="n" class="market-panel course-skeleton" aria-hidden="true"><div></div><p></p><p></p><p></p></div>
        </div>
        <div v-else-if="!result" class="market-panel course-intro">
          <h2>이렇게 추천해 드려요</h2>
          <ol class="course-steps">
            <li><b>1</b><span><strong>원하는 조건만 고르기</strong>지역, 날짜, 예산 중 정한 것만 골라요. 문장으로 적어도 돼요.</span></li>
            <li><b>2</b><span><strong>코스 3개 받기</strong>판매 중인 양도 매물을 묶고, 빈 시간은 주변 관광지와 음식점으로 채워요.</span></li>
            <li v-if="canSave"><b>3</b><span><strong>바꾸고 저장하기</strong>마음에 들지 않는 매물은 바꾸고, 좋은 코스는 저장해 두세요.</span></li>
            <li v-else><b>3</b><span><strong>마음대로 바꾸기</strong>마음에 들지 않는 매물은 같은 날 쓸 수 있는 다른 매물로 바꿀 수 있어요.</span></li>
          </ol>
        </div>
        <div v-else-if="!result.courses.length" class="market-panel market-empty">
          <h2 ref="resultHeading" tabindex="-1">조건에 맞는 코스가 없어요</h2>
          <CourseTradeOffs v-if="tradeOffs" :trade-offs="tradeOffs" @apply="applyTradeOff" />
          <p v-else>날짜나 지역, 예산을 비우거나 바꿔 다시 찾아보세요.</p>
          <div v-if="!anchor" class="course-alert-offer">
            <template v-if="alertStatus === 'saved'">
              <p>알림을 만들었어요. 이 조건으로 코스를 만들 수 있는 매물이 올라오면 위의 종 아이콘으로 알려 드릴게요.</p>
              <a href="#/courses/alerts">코스 알림 보기</a>
            </template>
            <template v-else-if="canSave">
              <p>기다리면 생길 수도 있어요. 조건에 맞는 매물이 올라오면 먼저 찾아 알려 드릴까요?</p>
              <button type="button" :disabled="alertStatus === 'saving'" @click="createAlert">{{ alertStatus === 'saving' ? '만드는 중…' : '이 조건으로 코스가 생기면 알림 받기' }}</button>
              <span v-if="alertStatus && alertStatus !== 'saving'" class="signup-error" role="alert">{{ alertStatus }}</span>
            </template>
            <p v-else><a href="#/login">로그인</a>하면 이 조건으로 코스가 생길 때 알림을 받을 수 있어요.</p>
          </div>
        </div>
        <template v-else>
          <div class="course-results-heading">
            <h2 ref="resultHeading" tabindex="-1">{{ randomResult ? '무작위 추천' : '추천 코스' }} {{ result.courses.length }}개</h2>
            <div class="course-heading-actions">
              <!-- 코스가 나와도, 새 매물로 추천 3개 안에 드는 코스가 생기면 알림을 받을 수 있다 -->
              <template v-if="canSave && !anchor && !randomResult && !relaxed.length">
                <a v-if="alertStatus === 'saved'" href="#/courses/alerts" class="course-alert-chip course-alert-chip-on"><svg viewBox="0 0 24 24" width="15" height="15" fill="none" stroke="currentColor" stroke-width="1.9" stroke-linecap="round" stroke-linejoin="round" aria-hidden="true"><path d="M18 8a6 6 0 0 0-12 0c0 7-3 7-3 9h18c0-2-3-2-3-9M10 21h4" /></svg>알림 받는 중</a>
                <button v-else type="button" class="course-alert-chip" :disabled="alertStatus === 'saving'" title="새 매물로 추천 3개 안에 드는 코스가 생기면 알려 드려요" @click="createAlert"><svg viewBox="0 0 24 24" width="15" height="15" fill="none" stroke="currentColor" stroke-width="1.9" stroke-linecap="round" stroke-linejoin="round" aria-hidden="true"><path d="M18 8a6 6 0 0 0-12 0c0 7-3 7-3 9h18c0-2-3-2-3-9M10 21h4" /></svg>{{ alertStatus === 'saving' ? '만드는 중…' : '새 코스 알림' }}</button>
              </template>
              <button v-if="result.courses.length > 1" type="button" class="course-compare-toggle" :aria-pressed="view === 'compare'"
                      @click="view = view === 'compare' ? 'one' : 'compare'">{{ view === 'compare' ? '하나씩 보기' : `${result.courses.length}개 비교하기` }}</button>
            </div>
            <p v-if="!relaxed.length && alertStatus && !['saving', 'saved'].includes(alertStatus)" class="signup-error" role="alert">{{ alertStatus }}</p>
            <p v-if="alertNotice" class="course-notice course-alert-notice" :title="alertNotice">{{ alertNotice }}</p>
            <p v-if="relaxed.length" class="course-notice">조건에 딱 맞는 코스가 없어 {{ relaxed.join(', ') }}.
              <template v-if="canSave && !anchor">
                <span v-if="alertStatus === 'saved'"> 딱 맞는 코스가 생기면 알려 드릴게요. <a href="#/courses/alerts">코스 알림 보기</a></span>
                <button v-else type="button" class="course-link" :disabled="alertStatus === 'saving'" @click="createAlert">딱 맞는 코스가 생기면 알림 받기</button>
                <span v-if="alertStatus && !['saving', 'saved'].includes(alertStatus)" class="signup-error">{{ alertStatus }}</span>
              </template>
            </p>
            <CourseTradeOffs v-if="tradeOffs" :trade-offs="tradeOffs" @apply="applyTradeOff" />
          </div>

          <nav v-if="view === 'one' && result.courses.length > 1" class="course-pager" aria-label="추천 코스 넘기기">
            <button type="button" class="course-arrow" aria-label="이전 코스" @click="showCourse(current - 1)">‹</button>
            <div class="course-tabs">
              <button v-for="(course, index) in result.courses" :key="course.rank" type="button"
                      :aria-current="index === current ? 'true' : undefined" @click="showCourse(index)">
                <b class="course-tab-label">{{ tabLabel(course) }}</b><span>{{ won.format(course.totalPrice) }}원</span>
              </button>
            </div>
            <button type="button" class="course-arrow" aria-label="다음 코스" @click="showCourse(current + 1)">›</button>
          </nav>

          <form v-if="!randomResult" class="course-edit" @submit.prevent="editCourse">
            <label for="course-edit-input">말로 코스 고치기</label>
            <div>
              <input id="course-edit-input" v-model="courseEdit.sentence" maxlength="200" autocomplete="off"
                     placeholder="바꾸고 싶은 점을 적어 주세요">
              <button type="submit" :disabled="courseEdit.busy || !courseEdit.sentence.trim()">{{ courseEdit.busy ? '고치는 중…' : '고치기' }}</button>
            </div>
            <div class="course-examples" role="group" aria-label="고치기 예시">
              <button v-for="example in editExamples" :key="example" type="button" :disabled="courseEdit.busy" @click="courseEdit.sentence = example">{{ example }}</button>
            </div>
            <p v-if="courseEdit.message" role="status">{{ courseEdit.message }}</p>
            <p v-if="courseEdit.error" class="signup-error" role="alert">{{ courseEdit.error }}</p>
          </form>

          <section v-if="view === 'compare'" class="market-panel course-compare">
            <div class="course-compare-scroll">
              <table>
                <thead>
                  <tr>
                    <th scope="col">항목</th>
                    <th v-for="course in result.courses" :key="course.rank" scope="col">
                      <img v-if="photosOf(course).length" :src="photosOf(course)[0].thumbnailUrl" alt="" loading="lazy">
                      <b>{{ rankLabel(course) }}</b>
                      <span>{{ regions[course.region] ?? course.region }} · {{ tripLength(nightsOf(course)) }}</span>
                      <ul v-if="badges[course.rank].length" class="course-badges">
                        <li v-for="badge in badges[course.rank]" :key="badge">{{ badge }}</li>
                      </ul>
                    </th>
                  </tr>
                </thead>
                <tbody>
                  <tr v-for="row in compareRows" :key="row.label">
                    <th scope="row">{{ row.label }}</th>
                    <td v-for="(value, index) in row.values" :key="index" :class="{ 'course-best': row.best.includes(index) }">{{ value }}</td>
                  </tr>
                  <tr>
                    <th scope="row"></th>
                    <td v-for="(course, index) in result.courses" :key="course.rank">
                      <button type="button" class="course-compare-open" @click="showCourse(index)">이 코스 보기</button>
                    </td>
                  </tr>
                </tbody>
              </table>
            </div>
            <small class="course-estimate">초록색은 코스 중 가장 나은 값이에요. 하루 이동은 일정 사이 자동차 이동시간의 하루 평균이에요.</small>
          </section>

          <article v-for="course in visibleCourses" :key="course.rank" class="market-panel course-card"
                   @touchstart.passive="swipeStart" @touchend="swipeEnd">
            <div v-if="photosOf(course).length" class="course-photos" :data-count="photosOf(course).length">
              <img v-for="item in photosOf(course)" :key="item.thumbnailUrl" :src="item.thumbnailUrl" alt="" loading="lazy"
                   @error="failedPhotos.add(item.thumbnailUrl)">
              <span class="course-rank">{{ rankLabel(course) }}</span>
              <small v-if="photosOf(course).some(item => isTourPhoto(item.thumbnailUrl))" class="course-photo-credit">{{ tourPhotoCredit }} · 근처 장소</small>
            </div>
            <div class="course-card-body">
              <header class="market-page-heading">
                <div>
                  <span v-if="!photosOf(course).length" class="course-rank">{{ rankLabel(course) }}</span>
                  <h3>{{ regions[course.region] ?? course.region }} · {{ course.startDate }}{{ course.endDate === course.startDate ? '' : ` ~ ${course.endDate}` }}</h3>
                  <ul class="course-facts">
                    <li v-for="fact in factsOf(course)" :key="fact">{{ fact }}</li>
                  </ul>
                  <ul v-if="badges[course.rank].length" class="course-badges">
                    <li v-for="badge in badges[course.rank]" :key="badge">{{ badge }}</li>
                  </ul>
                </div>
                <div class="course-total">
                  <strong>{{ won.format(course.totalPrice) }}원</strong>
                  <span v-if="course.totalOriginPrice > course.totalPrice">
                    <b v-if="discountPercent(course.totalOriginPrice, course.totalPrice) !== null">{{ discountPercent(course.totalOriginPrice, course.totalPrice) }}% 할인</b>
                    <del>{{ won.format(course.totalOriginPrice) }}원</del>
                  </span>
                </div>
              </header>
              <p v-if="reasons[course.rank]" class="course-reason"><span class="course-reason-label">추천 이유</span>{{ reasons[course.rank] }}</p>
              <p v-else-if="reasonStatus === 'loading'" class="course-reason course-reason-loading">추천 이유를 쓰고 있어요.</p>
              <p v-else-if="reasonStatus === 'expired'" class="course-reason course-expired">
                추천받은 지 오래돼서 이 코스의 매물이 바뀌었을 수 있어요.
                <button type="button" :disabled="searching" @click="recommend">다시 추천받기</button>
              </p>
              <p v-else-if="reasonStatus === 'error'" class="course-reason"><span class="course-reason-label">추천 이유</span>{{ fallbackReason(course) }}</p>
              <CourseMap :days="schedule(course)" />
              <section v-for="(day, dayIndex) in schedule(course)" :key="day.dayNo" class="course-day">
                <h4 :style="{ '--pin': dayColor(dayIndex) }"><span>{{ day.dayNo }}일차</span> <small>{{ day.date }}</small></h4>
                <ol class="course-schedule" :style="{ '--pin': dayColor(dayIndex) }">
                  <li v-for="(entry, index) in day.entries" :key="entry.key" :class="entry.filler ? 'course-stop-place' : 'course-stop-product'">
                    <!-- 앞 일정에서 오는 이동시간은 줄과 줄 사이에 적는다 -->
                    <p v-if="entry.travelMinutesFromPrev != null" class="course-leg">{{ travelLabel(entry, index === 0) }}</p>
                    <time :datetime="entry.at">{{ entry.at.slice(11, 16) }}</time>
                    <div class="course-stop">
                      <b class="course-stop-no" :class="{ 'course-stop-no-place': entry.filler }" :style="{ '--pin': dayColor(dayIndex) }">{{ stopNo(schedule(course), dayIndex, index) }}</b>
                      <img v-if="!entry.filler && hasPhoto(entry)" class="course-thumb" :src="entry.thumbnailUrl" alt="" loading="lazy"
                           @error="failedPhotos.add(entry.thumbnailUrl)">
                      <div class="course-stop-text">
                        <span class="type">{{ entry.filler ? (entry.contentType === 'RESTAURANT' ? '주변 음식점' : '주변 관광지') : productTypes[entry.type] }}</span>
                        <b v-if="entry.filler">{{ entry.title }}</b>
                        <a v-else :href="`#/products/${entry.productId}`" target="_blank" rel="noopener" :aria-label="`${entry.title} 상세 보기 (새 창)`">{{ entry.title }}</a>
                        <small v-if="!entry.filler && entry.productId === anchor?.productId" class="course-anchor-tag">중심 매물</small>
                        <small v-if="!entry.filler && entry.tags?.length" class="course-item-tags">{{ entry.tags.map(tag => `#${tag}`).join(' ') }}</small>
                      </div>
                    </div>
                    <div v-if="!entry.filler" class="course-price">
                      <span>{{ won.format(entry.price) }}원</span>
                      <button v-if="entry.productId !== anchor?.productId" type="button" class="course-replace" :aria-label="`${entry.title} 다른 매물로 바꾸기`"
                              :disabled="replacingId !== null || reasonStatus === 'loading' || saveStatus[course.rank] === 'saving'"
                              @click="replaceItem(course.rank, entry.productId)">{{ replacingId === entry.productId ? '찾는 중…' : '바꾸기' }}</button>
                    </div>
                  </li>
                </ol>
              </section>
              <small v-if="[...course.items, ...course.fillers].some(entry => entry.travelMinutesEstimated)" class="course-estimate">이동시간은 자동차 기준이고, '(추정)'은 직선거리로 어림한 시간이에요.</small>
              <p v-if="replaceError[course.rank]" class="signup-error" role="alert">{{ replaceError[course.rank] }}</p>
              <div v-if="canSave" class="course-actions" role="status">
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
            </div>
          </article>
        </template>
        <SearchProcess v-if="isDev && result && !searching && !feedback" :request-id="result.requestId" />
      </section>
    </div>
  </main>
</template>
