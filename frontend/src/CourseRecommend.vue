<script setup>
import { computed, nextTick, onMounted, onUnmounted, reactive, ref, watch } from 'vue';
import SearchProcess from './SearchProcess.vue';
import CourseTradeOffs from './CourseTradeOffs.vue';
import { activities, travelStyles, budgets, changedFields, fieldLabels, fixableFields, mainRegions, paces, preferenceTags, productTypes, regions, relaxedLabels, travelLabel, tripLength, tripLengths } from './courseOptions.js';
import { conditionChips, dateRange, joinAnd, longDay, objJosa, sceneOf } from './courseFormat.js';
import { discountPercent } from './productPrice.js';
import { isTourPhoto, tourPhotoCredit } from './photoCredit.js';
import { dayColor, stopNo } from './kakaoMap.js';
import { sessionPost } from './security.js';
import CourseMap from './CourseMap.vue';
import CourseMenu from './CourseMenu.vue';
import CourseArt from './CourseArt.vue';
import CourseIcon from './CourseIcon.vue';
import logo from './assets/tripit-logo.png';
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
// 날짜를 직접 고르는 중인지. 아니면 기간만 정하거나 언제든 좋다는 뜻이다.
const picksDates = ref(false);
const showsAllRegions = ref(false);
const showsAllActivities = ref(false);
const visibleRegions = computed(() => Object.keys(regions)
  .filter(code => showsAllRegions.value || mainRegions.includes(code) || code === form.value.region));
const visibleActivities = computed(() => showsAllActivities.value ? activities
  : [...activities.slice(0, 7), ...form.value.requiredActivities.filter(name => !activities.slice(0, 7).includes(name))]);
const lengthOptions = computed(() => {
  const nights = form.value.nights;
  return [...Object.keys(tripLengths).map(Number), ...(nights === '' || nights in tripLengths ? [] : [nights])];
});
// 예산을 직접 입력하는 중인지
const customBudget = ref(false);
const budgetIsCustom = computed(() => customBudget.value || (form.value.budget !== '' && !budgets.includes(form.value.budget)));
// 고른 조건만 모은 한 줄. 아무것도 고르지 않았으면 빈 문자열
const summary = computed(() => {
  const { startDate, endDate, nights, people, budget, region, flexibleDays } = form.value;
  const range = !endDate ? `${startDate} 출발` : !startDate ? `${endDate} 도착`
    : startDate === endDate ? startDate : `${startDate} ~ ${endDate}`;
  const dates = startDate || endDate ? `${range}${flexibleDays ? ` (앞뒤 ${flexibleDays}일)` : ''}`
    : nights === '' ? '' : tripLength(nights);
  return [
    regions[region], dates, people && `${people}명`,
    budget && (budget % 10000 === 0 ? `${budget / 10000}만 원 이하` : `${won.format(budget)}원 이하`),
    ...form.value.productTypes.map(type => productTypes[type]), ...form.value.preferences,
    ...form.value.avoid.map(tag => `${tag} 빼고`), paces[form.value.pace],
    ...form.value.requiredActivities.map(activity => `${activity} 꼭`), form.value.stayPolicy ? '매일 밤 숙소' : '',
    travelStyles[form.value.travelStyle] ? `${travelStyles[form.value.travelStyle]} 여행` : '',
    form.value.fixedFields.length ? `${form.value.fixedFields.map(field => fixableFields[field]).join('·')} 고정` : '',
  ].filter(Boolean).join(', ');
});
// 말로 찾기 예시. 누르면 그 문장으로 바로 찾는다. 이미 고른 조건이 있으면 고치는 말을 보여 준다
const examples = computed(() => editing.value
  ? ['예산 10만 원 더 늘려줘', '하루 더 있을래', '바다 말고 야경', '셋이서 갈래', '매일 숙소 있게 해줘']
  : ['강릉 바다 1박 2일', '둘이서 20만 원으로 부산', '제주 2박 3일 힐링', '서울 당일치기 맛집']);
function useExample(text) {
  sentence.value = text;
  void parseSentence();
}
// 문장에서 찾지 못해 다시 물어볼 조건과 질문
const questions = { region: '어디로 갈까요?', dates: '언제 떠나세요?', people: '몇 명이서 가세요?', budget: '예산은 얼마예요?' };
const asked = ref([]);
const parsing = ref(false);
const parseFeedback = ref('');
// 문장에서 알아들었지만 추천에 반영하지 못한 희망사항 ("아이 동반" 등)
const unsupported = ref([]);
// 코스가 적게 나왔을 때 조건 하나를 바꾸면 더 나오는 대안
const tradeOffs = ref(null);
const pickedTradeOff = ref(0);
// 매물 상세에서 "이 매물로 여행 코스 만들기"로 들어오면 그 매물을 모든 코스에 넣는다
const anchor = ref(null);
const anchorError = ref('');
// 말로 코스 고치기 ("숙소만 더 싼 걸로")
const courseEdit = reactive({ sentence: '', busy: false, message: '', error: '' });
function wishesOf(conditions) {
  return {
    avoid: [...(conditions.avoid ?? [])], pace: conditions.pace ?? '', fixedFields: [...(conditions.fixedFields ?? [])],
    requiredActivities: [...(conditions.requiredActivities ?? [])], stayPolicy: conditions.stayPolicy ?? '',
    travelStyle: conditions.travelStyle ?? '',
  };
}
// 문장에서 싫다고 한 것 중 취향 태그가 아닌 것 ("서핑은 싫어"). 취향 칩 옆에 빼는 칩으로 보인다
const extraAvoid = computed(() => form.value.avoid.filter(name => !preferenceTags.includes(name)));
const searching = ref(false);
const feedback = ref('');
const result = ref(null);
// 결과를 얻은 조건. 조건 바꾸기 창에서 고치는 중이어도 결과 위의 요약은 이 조건을 보여 준다
const searched = ref(emptyForm());
const searchedPicksDates = ref(false);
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
// 이 결과를 얻은 조건(코스 알림을 만들 때 그대로 쓴다)과 코스 알림 상태: '' | 'saving' | 'saved' | 실패 안내 문구
let lastRequest = null;
const alertStatus = ref('');
// 알림을 눌러 들어왔을 때 보여줄 안내. { chips: [...] } 또는 { error: true }
const alertNotice = ref(null);
// 결과를 하나씩 보는지('one'), 나란히 비교하는지('compare')와 지금 보는 코스 순번
const view = ref('one');
const current = ref(0);
// 말로 고치기 예시. 누르면 입력칸에 채운다 (보내기는 사용자가 한다)
const editExamples = [
  { label: '더 저렴한 숙소', text: '더 싼 숙소로 바꿔줘', icon: 'bed' },
  { label: '이동 시간 줄이기', text: '이동 좀 줄여줘', icon: 'clock' },
  { label: '체험 추가', text: '체험 하나 더 넣어줘', icon: 'star' },
];
// 자주 쓰는 수정은 누르면 바로 고친다
// 예산을 정했으면 "남은 예산으로"를 붙인다 (무작위 추천처럼 예산이 없으면 빼고 보낸다)
function useEditExample(text) {
  courseEdit.sentence = searched.value.budget && text.startsWith('체험') ? `남은 예산으로 ${text}` : text;
  void editCourse();
}
// 지도에 볼 날짜 (null이면 전체 일정). 코스를 바꾸면 전체 일정으로 돌아간다
const mapDay = ref(null);
const currentCourse = computed(() => {
  const courses = result.value?.courses ?? [];
  return courses.length ? courses[Math.min(current.value, courses.length - 1)] : null;
});
watch(() => currentCourse.value?.rank, () => { mapDay.value = null; });
// 지도 범례에 보일 날짜 (고른 날만)
const mapLegendDays = computed(() => currentCourse.value
  ? schedule(currentCourse.value).map((day, index) => ({ dayNo: day.dayNo, color: dayColor(index) }))
    .filter(day => mapDay.value === null || day.dayNo === mapDay.value) : []);
const relaxed = computed(() => (result.value?.relaxed ?? []).map(key => relaxedLabels[key] ?? key));
const searchedChips = computed(() => conditionChips(searched.value, { picksDates: searchedPicksDates.value }));
let controller = new AbortController();

// 여행 조건 설정 창: 큰 그림 카드로 보여 줄 지역과 나머지 지역
const regionScenes = { GANGNEUNG: 'beach', BUSAN: 'bridge', JEJU: 'mountain', SEOUL: 'city' };
const regionCards = mainRegions.map(code => ({ code, scene: regionScenes[code] ?? 'city' }));
const otherRegions = Object.keys(regions).filter(code => !mainRegions.includes(code));
const otherRegionChosen = computed(() => otherRegions.includes(form.value.region));
// "조건 더 추가하기"로 펼치는 취향·숙소·필수 체험 등
const moreOpen = ref(false);
const moreSummary = computed(() => [
  ...form.value.preferences, ...form.value.avoid.map(tag => `${tag} 빼고`),
  travelStyles[form.value.travelStyle], paces[form.value.pace],
  ...form.value.productTypes.map(type => productTypes[type]), ...form.value.requiredActivities.map(name => `${name} 꼭`),
  form.value.stayPolicy ? '매일 숙소' : '',
  form.value.fixedFields.length ? `${form.value.fixedFields.map(field => fixableFields[field]).join('·')} 고정` : '',
].filter(Boolean).join(' · '));
// 인원 칩. 그 밖의 인원은 직접 입력한다
const peopleOptions = [1, 2, 3, 4];
const customPeople = ref(false);
const peopleIsCustom = computed(() => customPeople.value || (form.value.people !== '' && !peopleOptions.includes(form.value.people)));
function choosePeople(count) {
  customPeople.value = false;
  form.value.people = count;
}
function chooseCustomPeople() {
  customPeople.value = true;
  if (peopleOptions.includes(form.value.people)) form.value.people = '';
}
// 왼쪽 여행 요약 카드
const tripScene = computed(() => regionScenes[form.value.region] ?? (form.value.region ? sceneOf(form.value.region, form.value.preferences) : 'anywhere'));
const tripCard = computed(() => {
  const { region, startDate, endDate, nights, people, budget, preferences } = form.value;
  const length = picksDates.value && (startDate || endDate) ? dateRange(startDate || endDate, endDate || startDate)
    : nights === '' ? '' : tripLength(nights);
  const money = !budget ? '' : budget % 10000 === 0 ? `${budget / 10000}만 원` : `${won.format(budget)}원`;
  return {
    title: regions[region] ? `${regions[region]} 여행` : '어디든 좋은 여행',
    // 고른 조건만 하나씩 채운다
    rows: [
      { icon: 'calendar', value: length },
      { icon: 'people', value: people ? `${people}명` : '' },
      { icon: 'won', value: money },
      { icon: 'tag', value: preferences.join(' · ') },
    ].filter(row => row.value),
  };
});
// 아직 추천을 받지 않은 처음 화면인지
const idle = computed(() => !result.value && !searching.value);
// 조건 요약 줄: 결과가 있으면 그 결과를 얻은 조건, 처음 화면이면 지금 고른 조건
const barChips = computed(() => !idle.value ? searchedChips.value
  : summary.value ? conditionChips(form.value, { picksDates: picksDates.value })
  : [{ icon: 'sparkle', text: '아직 고른 조건이 없어요', key: 'none' }]);
// 조건 고르기는 언제나 창(모달)으로 띄운다
const editorOpen = ref(false);
const editorDialog = ref();
let editorOpener = null;
async function openEditor() {
  editorOpener = document.activeElement;
  editorOpen.value = true;
  document.body.style.overflow = 'hidden';
  await nextTick();
  editorDialog.value?.focus();
}
function closeEditor() {
  if (!editorOpen.value) return;
  editorOpen.value = false;
  document.body.style.overflow = '';
  editorOpener?.focus?.();
}
function closeOnEscape(event) {
  if (event.key === 'Escape' && editorOpen.value) closeEditor();
}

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

// 기간 칩: 상관없음('') · 박 수 · 날짜 지정('dates')
const lengthChoice = computed(() => picksDates.value ? 'dates' : form.value.nights);
function chooseLength(value) {
  if (value === 'dates') {
    picksDates.value = true;
    Object.assign(form.value, { nights: '' });
    return;
  }
  picksDates.value = false;
  Object.assign(form.value, { startDate: '', endDate: '', flexibleDays: 0, nights: value });
}

function chooseBudget(amount) {
  customBudget.value = false;
  form.value.budget = amount;
}
function chooseCustomBudget() {
  customBudget.value = true;
  if (budgets.includes(form.value.budget)) form.value.budget = '';
}

// 취향 칩: 한 번 누르면 선호, 두 번 누르면 빼기, 세 번 누르면 원래대로
function prefState(tag) {
  if (form.value.preferences.includes(tag)) return 'prefer';
  if (form.value.avoid.includes(tag)) return 'avoid';
  return '';
}
function cyclePref(tag) {
  const state = prefState(tag);
  if (state === '') {
    form.value.preferences = [...form.value.preferences, tag];
  } else if (state === 'prefer') {
    form.value.preferences = form.value.preferences.filter(name => name !== tag);
    form.value.avoid = [...form.value.avoid, tag];
    form.value.requiredActivities = form.value.requiredActivities.filter(name => name !== tag);
  } else {
    form.value.avoid = form.value.avoid.filter(name => name !== tag);
  }
}
function dropAvoid(tag) {
  form.value.avoid = form.value.avoid.filter(name => name !== tag);
}
function prefLabel(tag) {
  const state = prefState(tag);
  return `${tag}: ${state === 'prefer' ? '좋아요' : state === 'avoid' ? '빼기' : '상관없음'}`;
}

function dropEarlierEnd() {
  if (form.value.endDate && form.value.endDate < form.value.startDate) form.value.endDate = '';
}

function clearConditions() {
  form.value = emptyForm();
  picksDates.value = false;
  customBudget.value = false;
  customPeople.value = false;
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
    parseFeedback.value = `${wasEditing ? '바꾼' : '찾은'} 조건: ${names(changed)}. 다르면 조건 바꾸기에서 고쳐 주세요.`;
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
  closeEditor();
  controller.abort();
  controller = new AbortController();
  const { signal } = controller;
  searching.value = true;
  randomResult.value = !summary.value;
  feedback.value = '';
  result.value = null;
  tradeOffs.value = null;
  pickedTradeOff.value = 0;
  Object.assign(courseEdit, { sentence: '', busy: false, message: '', error: '' });
  reasons.value = {};
  reasonStatus.value = 'idle';
  saveStatus.value = {};
  alertStatus.value = '';
  alertNotice.value = null;
  view.value = 'one';
  current.value = 0;
  replacingId.value = null;
  replaceError.value = {};
  shownIds = {};
  searched.value = JSON.parse(JSON.stringify(form.value));
  searchedPicksDates.value = picksDates.value;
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

// 대안이 없을 때: 고른 조건을 하나씩 풀어 바로 다시 찾는 버튼 (최대 4개)
const relaxOptions = computed(() => {
  const c = searched.value;
  const list = [];
  if (c.region) list.push({ key: 'region', icon: 'pin', from: regions[c.region], label: '지역은 어디든', patch: { region: '' }, fixed: 'region' });
  if (c.startDate || c.endDate) list.push({ key: 'dates', icon: 'calendar', from: '고른 날짜', label: '날짜는 상관없이', patch: { startDate: '', endDate: '', flexibleDays: 0 }, fixed: 'dates', dropsDates: true });
  else if (c.nights !== '') list.push({ key: 'length', icon: 'calendar', from: tripLength(c.nights), label: '기간은 상관없이', patch: { nights: '' }, fixed: 'dates' });
  if (c.budget) list.push({ key: 'budget', icon: 'won', from: `${won.format(c.budget)}원 이하`, label: '예산은 상관없이', patch: { budget: '' }, fixed: 'budget' });
  if (c.preferences.length || c.avoid.length) list.push({ key: 'taste', icon: 'heart', from: [...c.preferences, ...c.avoid.map(tag => `${tag} 빼고`)].join(', '), label: '취향은 상관없이', patch: { preferences: [], avoid: [] } });
  if (c.people) list.push({ key: 'people', icon: 'people', from: `${c.people}명`, label: '인원은 상관없이', patch: { people: '' } });
  if (c.productTypes.length || c.requiredActivities.length || c.stayPolicy || c.travelStyle || c.pace) {
    list.push({ key: 'extra', icon: 'flag', from: '세부 조건', label: '세부 조건 없이', patch: { productTypes: [], requiredActivities: [], stayPolicy: '', travelStyle: '', pace: '' } });
  }
  return list.slice(0, 4);
});
function relax(option) {
  const base = JSON.parse(JSON.stringify(searched.value));
  form.value = { ...base, ...option.patch, fixedFields: base.fixedFields.filter(field => field !== option.fixed) };
  picksDates.value = option.dropsDates ? false : searchedPicksDates.value;
  parseFeedback.value = `‘${option.label}’ 조건으로 다시 찾았어요.`;
  asked.value = [];
  void recommend();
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
  const rank = currentCourse.value?.rank ?? 1;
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
// 코스 요약 카드의 체크 목록: 담은 취향, 인원, 묶은 매물 수
function heroPointsOf(course) {
  const points = [];
  const wanted = searched.value.preferences.filter(tag => tagsOf(course).includes(tag));
  if (wanted.length) points.push(`${joinAnd(wanted)}${objJosa(wanted.at(-1))} ${wanted.length > 1 ? '함께 ' : ''}즐겨요`);
  const capacity = capacityOf(course);
  if (searched.value.people && capacity >= searched.value.people) points.push(`${searched.value.people}명이 모두 이용할 수 있어요`);
  else if (Number.isFinite(capacity)) points.push(`${capacity}명까지 이용할 수 있어요`);
  points.push(`양도 상품 ${course.items.length}개를 묶었어요`);
  return points;
}
// 하루 이동 시간 합(분)과 "1시간 30분" 같은 표시
const dayTravelOf = day => day.entries.reduce((sum, entry) => sum + (entry.travelMinutesFromPrev ?? 0), 0);
function minutesText(minutes) {
  const hours = Math.floor(minutes / 60);
  const rest = minutes % 60;
  return [hours && `${hours}시간`, rest && `${rest}분`].filter(Boolean).join(' ');
}
function capacityOf(course) {
  return Math.min(...course.items.map(item => item.capacity));
}

function hasPhoto(item) {
  return Boolean(item.thumbnailUrl) && !failedPhotos.has(item.thumbnailUrl);
}

// 코스를 대표하는 매물 사진. 없으면 그림을 쓴다
function photoOf(course) {
  return course.items.find(hasPhoto) ?? null;
}

const nightsOf = course => Math.round((Date.parse(course.endDate) - Date.parse(course.startDate)) / 86400000);
const countOf = (course, type) => course.items.filter(item => item.type === type).length;
const discountOf = course => Math.max(0, course.totalOriginPrice - course.totalPrice);
// 하루 평균 이동시간(분)
const dailyTravelOf = course => Math.round([...course.items, ...course.fillers]
  .reduce((sum, entry) => sum + (entry.travelMinutesFromPrev ?? 0), 0) / (nightsOf(course) + 1));
// 코스 매물에 붙은 취향 태그 (많이 나온 순)
function tagsOf(course) {
  const counts = new Map();
  for (const item of course.items) for (const tag of item.tags ?? []) counts.set(tag, (counts.get(tag) ?? 0) + 1);
  return [...counts.entries()].sort((a, b) => b[1] - a[1]).map(([tag]) => tag);
}
const sceneOfCourse = course => sceneOf(course.region, tagsOf(course));

// 코스 제목. 고른 취향이 담겼으면 그것을, 아니면 많이 나온 취향 태그를 쓴다 ("부산 바다와 야경, 1박 2일")
function courseTitle(course) {
  const tags = tagsOf(course);
  const wanted = searched.value.preferences.filter(tag => tags.includes(tag));
  const shown = (wanted.length ? wanted : tags.filter(tag => preferenceTags.includes(tag))).slice(0, 2);
  const region = regions[course.region] ?? course.region;
  return shown.length ? `${region} ${joinAnd(shown)}, ${tripLength(nightsOf(course))}` : `${region} ${tripLength(nightsOf(course))} 코스`;
}

// 값이 가장 좋은 코스의 순번들. 모두 같으면 비교할 게 없어 빈 목록이다.
function bestIndexes(values, better) {
  const best = better === 'max' ? Math.max(...values) : Math.min(...values);
  return values.every(value => value === best) ? [] : values.flatMap((value, index) => value === best ? [index] : []);
}

// 코스마다 다른 코스보다 나은 점. 코스 이름이 없을 때(무작위 추천) 이름으로 쓴다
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

// 배지로 만든 코스 이름. 배지가 적은 코스부터 골라 이름이 겹치지 않게 하고, 남은 배지가 없으면 지역과 기간을 쓴다
const badgeNames = computed(() => {
  const courses = result.value?.courses ?? [];
  const used = new Set();
  const names = {};
  for (const course of [...courses].sort((a, b) => badges.value[a.rank].length - badges.value[b.rank].length)) {
    const badge = badges.value[course.rank].find(name => !used.has(name));
    if (badge) used.add(badge);
    names[course.rank] = badge ?? `${regions[course.region] ?? course.region} ${tripLength(nightsOf(course))}`;
  }
  return names;
});

// 코스 이름 ("취향 맞춤", "가성비"). 목적이 없으면(무작위 추천) 다른 코스보다 나은 점을 쓴다
function nameOf(course) {
  return (course.purposeLabel || badgeNames.value[course.rank]).replace(/ 코스$/, '');
}

// 비교 카드의 한 줄 설명
function subtitleOf(course) {
  const courses = result.value?.courses ?? [];
  const index = courses.indexOf(course);
  const best = (valueOf, better) => courses.length > 1 && bestIndexes(courses.map(valueOf), better).includes(index);
  if (best(item => item.totalPrice, 'min')) return `${courses.length}개 중 가장 저렴해요`;
  if (best(dailyTravelOf, 'min')) return '하루 이동이 가장 짧아요';
  const wanted = searched.value.preferences.filter(tag => tagsOf(course).includes(tag));
  if (wanted.length) return `${joinAnd(wanted)}${objJosa(wanted.at(-1))} ${wanted.length > 1 ? '모두 ' : ''}담았어요`;
  if (best(discountOf, 'max')) return '할인을 가장 많이 받아요';
  if (best(item => item.items.length + item.fillers.length, 'max')) return '일정이 가장 알차요';
  return `${regions[course.region] ?? course.region} ${tripLength(nightsOf(course))}`;
}

// 코스 고르기 카드의 한 줄 설명. 추천 목적이 있으면 그 목적을, 없으면 다른 코스보다 나은 점을 쓴다
const purposeNotes = {
  BEST: '취향과 가격을 고루 맞췄어요', VALUE: '가장 저렴해요', TASTE: '원하는 취향을 가장 많이 담았어요',
  CLOSE: '이동 시간이 가장 짧아요', RELAXED: '일정이 가장 여유로워요', FULL: '일정이 가장 알차요', URGENT: '곧 마감되는 특가를 담았어요',
};
function tabNoteOf(course) {
  return purposeNotes[course.purpose] ?? subtitleOf(course);
}

// 비교 카드에서 청록색으로 강조할 칸
const compareBest = computed(() => {
  const courses = result.value?.courses ?? [];
  return {
    total: bestIndexes(courses.map(course => course.totalPrice), 'min'),
    discount: bestIndexes(courses.map(discountOf), 'max'),
    travel: bestIndexes(courses.map(dailyTravelOf), 'min'),
  };
});
const maxTravel = computed(() => Math.max(1, ...(result.value?.courses ?? []).map(dailyTravelOf)));
function makeupOf(course) {
  return Object.keys(productTypes).map(type => [type, countOf(course, type)]).filter(([, count]) => count)
    .map(([type, count]) => `${productTypes[type]} ${count}`).join(', ');
}
function productStops(course) {
  return [...course.items].sort((a, b) => a.dayNo - b.dayNo || a.seq - b.seq);
}

function showCourse(index) {
  const count = result.value.courses.length;
  current.value = (index + count) % count;
  view.value = 'one';
}

// 휴대폰에서는 코스를 옆으로 밀어 넘긴다. 지도를 움직일 때는 넘기지 않는다.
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

// 이 조건으로 코스가 생기면 알려 달라고 저장한다.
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
const alertFailed = computed(() => Boolean(alertStatus.value) && !['saving', 'saved'].includes(alertStatus.value));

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
    alertNotice.value = { chips: String(alertSummary ?? '').split(' · ').filter(Boolean) };
  } catch {
    alertNotice.value = { error: true };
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

onMounted(() => {
  window.addEventListener('hashchange', openFromHash);
  window.addEventListener('keydown', closeOnEscape);
  // 처음 들어오면 조건 고르기 창을 바로 띄운다. 코스 알림으로 들어오면 바로 추천받으며 닫힌다
  if (!/alert=/.test(window.location.hash)) void openEditor();
  openFromHash();
});
watch(() => props.signedInAs, () => void openAlertFromHash());

onUnmounted(() => {
  controller.abort();
  document.body.style.overflow = '';
  window.removeEventListener('hashchange', openFromHash);
  window.removeEventListener('keydown', closeOnEscape);
});
</script>

<template>
  <main class="market-container cr course-page">
    <CourseMenu current="recommend" :signed-in-as="canSave ? signedInAs : ''" />

    <p v-if="anchorError" class="cr-error" role="alert">{{ anchorError }}</p>

    <!-- 여행 조건 설정 창: 왼쪽은 지금 고른 조건 요약, 오른쪽은 조건 고르기 -->
    <div v-if="editorOpen" class="cr-modal-backdrop" @click.self="closeEditor">
      <section ref="editorDialog" class="cr-editor" role="dialog" aria-modal="true" aria-labelledby="cr-editor-title" tabindex="-1">
        <aside class="cr-trip" aria-label="고른 여행 조건">
          <img class="cr-trip-logo" :src="logo" alt="Trip:It">
          <div class="cr-trip-art"><CourseArt :scene="tripScene" /></div>
          <p class="cr-trip-title">{{ tripCard.title }}</p>
          <ul v-if="tripCard.rows.length" class="cr-trip-rows">
            <li v-for="row in tripCard.rows" :key="row.icon"><CourseIcon :name="row.icon" :size="17" />{{ row.value }}</li>
          </ul>
          <p v-else-if="!form.region" class="cr-trip-hint">조건을 고르면<br>여기에 하나씩 채워져요.</p>
          <button v-if="editing" type="button" class="cr-trip-reset" @click="clearConditions">조건 초기화</button>
        </aside>

        <div class="cr-setup">
          <header class="cr-setup-head">
            <h2 id="cr-editor-title">여행 조건 설정</h2>
            <button type="button" class="cr-link cr-link-quiet cr-setup-reset" :disabled="!editing" @click="clearConditions">초기화</button>
            <button type="button" class="cr-icon-button" aria-label="닫기" @click="closeEditor"><CourseIcon name="close" :size="22" /></button>
          </header>
          <div v-if="anchor" class="cr-anchor cr-anchor-modal" role="note">
            <p><span>이 매물을 넣은 코스를 만들어요</span>
              <b>{{ anchor.title }}</b>
              {{ productTypes[anchor.type] }} · {{ won.format(anchor.price) }}원 · {{ anchor.startDate }}{{ anchor.endDate !== anchor.startDate ? ` ~ ${anchor.endDate}` : '' }} · {{ anchor.people }}명까지</p>
            <button type="button" class="cr-link" :disabled="searching" @click="dropAnchor">빼고 찾기</button>
          </div>

          <form class="cr-sentence" @submit.prevent="parseSentence">
            <CourseIcon name="sparkle" :size="18" />
            <label class="cr-visually-hidden" for="cr-sentence-input">원하는 여행을 말로 설정하기</label>
            <input id="cr-sentence-input" v-model="sentence" maxlength="500" autocomplete="off" @keydown.enter.exact="submitOnEnter"
                   :placeholder="anchor ? '예: 이 숙소 포함해서 둘이 총 20만 원, 야경도 보고 싶어' : editing ? '바꾸고 싶은 점을 말해 주세요. 예: 예산은 40만 원으로 하고 하루 더 있을래' : '원하는 여행을 말해 주세요. 예: 둘이서 부산 바다 여행'">
            <button type="submit" class="cr-sentence-send" :aria-label="parsing ? '설정 중' : '말한 조건으로 설정하기'" :disabled="parsing || searching || !sentence.trim()">
              <CourseIcon :name="parsing ? 'sparkle' : 'arrowUp'" :size="18" />
            </button>
          </form>
          <div class="cr-examples cr-sentence-examples" role="group" aria-label="예시 문장 (누르면 바로 찾아요)">
            <button v-for="example in examples" :key="example" type="button" :disabled="parsing || searching" @click="useExample(example)">{{ example }}</button>
          </div>
          <div v-if="parsing || parseFeedback || unsupported.length" class="cr-sentence-notes">
            <p v-if="parsing" role="status">말한 조건을 찾고 있어요…</p>
            <p v-else-if="parseFeedback" role="status">{{ parseFeedback }}</p>
            <p v-if="unsupported.length" class="cr-warn">
              {{ unsupported.map(wish => `‘${wish}’`).join(', ') }}{{ unsupported.length > 1 ? '는' : '은' }} 아직 매물 정보로 확인할 수 없어서 추천에 반영하지 못했어요.
            </p>
          </div>

          <form class="cr-setup-form" @submit.prevent="recommend">
            <fieldset :disabled="searching || parsing" class="cr-setup-body">
              <section class="cr-where" :class="{ 'cr-ask': asks('region') }" role="radiogroup" aria-labelledby="cr-g-region">
                <div class="cr-where-head">
                  <span id="cr-g-region" class="cr-row-label"><CourseIcon name="pin" :size="18" />여행지<small v-if="asks('region')">{{ questions.region }}</small></span>
                  <button type="button" class="cr-more-link" :aria-expanded="showsAllRegions" @click="showsAllRegions = !showsAllRegions">{{ showsAllRegions ? '접기' : '지역 더 보기' }}<CourseIcon name="chevronRight" :size="15" /></button>
                </div>
                <div class="cr-region-cards">
                  <label class="cr-region-card"><input v-model="form.region" type="radio" name="region" value="">
                    <span class="cr-region-pic"><CourseArt scene="anywhere" /></span><b>어디든</b></label>
                  <label v-for="card in regionCards" :key="card.code" class="cr-region-card"><input v-model="form.region" type="radio" name="region" :value="card.code">
                    <span class="cr-region-pic"><CourseArt :scene="card.scene" /></span><b>{{ regions[card.code] }}</b></label>
                </div>
                <div v-if="showsAllRegions || otherRegionChosen" class="cr-chips cr-region-more">
                  <label v-for="code in otherRegions" :key="code" class="cr-chip"><input v-model="form.region" type="radio" name="region" :value="code">{{ regions[code] }}</label>
                </div>
              </section>

              <div class="cr-row" :class="{ 'cr-ask': asks('dates') }" role="radiogroup" aria-labelledby="cr-g-length">
                <span id="cr-g-length" class="cr-row-label"><CourseIcon name="calendar" :size="18" />기간<small v-if="asks('dates')">{{ questions.dates }}</small></span>
                <div class="cr-row-body">
                  <div class="cr-chips">
                    <label class="cr-chip"><input type="radio" name="length" :checked="lengthChoice === ''" @change="chooseLength('')">상관없음</label>
                    <label v-for="nights in lengthOptions" :key="nights" class="cr-chip">
                      <input type="radio" name="length" :checked="lengthChoice === nights" @change="chooseLength(nights)">{{ tripLength(nights) }}
                    </label>
                    <label class="cr-chip"><input type="radio" name="length" :checked="lengthChoice === 'dates'" @change="chooseLength('dates')">날짜 지정</label>
                  </div>
                  <div v-if="picksDates" class="cr-dates">
                    <label>출발<input v-model="form.startDate" type="date" :min="today" @change="dropEarlierEnd"></label>
                    <label>도착 (선택)<input v-model="form.endDate" type="date" :min="form.startDate || today"></label>
                    <label>날짜 조정
                      <select v-model.number="form.flexibleDays">
                        <option v-for="day in 8" :key="day" :value="day - 1">{{ day === 1 ? '조정 안 함' : `앞뒤 ${day - 1}일` }}</option>
                      </select>
                    </label>
                  </div>
                </div>
              </div>

              <div class="cr-row" :class="{ 'cr-ask': asks('people') }" role="radiogroup" aria-labelledby="cr-g-people">
                <span id="cr-g-people" class="cr-row-label"><CourseIcon name="people" :size="18" />인원<small v-if="asks('people')">{{ questions.people }}</small></span>
                <div class="cr-row-body">
                  <div class="cr-chips">
                    <label class="cr-chip"><input type="radio" name="people" :checked="form.people === '' && !peopleIsCustom" @change="choosePeople('')">상관없음</label>
                    <label v-for="count in peopleOptions" :key="count" class="cr-chip">
                      <input type="radio" name="people" :checked="form.people === count && !peopleIsCustom" @change="choosePeople(count)">{{ count }}명
                    </label>
                    <label class="cr-chip"><input type="radio" name="people" :checked="peopleIsCustom" @change="chooseCustomPeople">직접 입력</label>
                  </div>
                  <label v-if="peopleIsCustom" class="cr-amount">인원 (최대 10명)<input v-model.number="form.people" type="number" min="1" max="10" placeholder="예: 6"></label>
                </div>
              </div>

              <div class="cr-row" :class="{ 'cr-ask': asks('budget') }" role="radiogroup" aria-labelledby="cr-g-budget">
                <span id="cr-g-budget" class="cr-row-label"><CourseIcon name="won" :size="18" />총예산<small v-if="asks('budget')">{{ questions.budget }}</small></span>
                <div class="cr-row-body">
                  <div class="cr-chips">
                    <label class="cr-chip"><input type="radio" name="budget" :checked="form.budget === '' && !budgetIsCustom" @change="chooseBudget('')">상관없음</label>
                    <label v-for="amount in budgets" :key="amount" class="cr-chip">
                      <input type="radio" name="budget" :checked="form.budget === amount && !budgetIsCustom" @change="chooseBudget(amount)">{{ amount / 10000 }}만 원
                    </label>
                    <label class="cr-chip"><input type="radio" name="budget" :checked="budgetIsCustom" @change="chooseCustomBudget">직접 입력</label>
                  </div>
                  <label v-if="budgetIsCustom" class="cr-amount">금액 (원)<input v-model.number="form.budget" type="number" min="1" max="2147483647" placeholder="예: 250000"></label>
                </div>
              </div>

              <div class="cr-more" :class="{ 'cr-more-open': moreOpen }">
                <button type="button" class="cr-more-toggle" :aria-expanded="moreOpen" aria-controls="cr-more-body" @click="moreOpen = !moreOpen">
                  <i class="cr-more-toggle-icon" aria-hidden="true"><CourseIcon :name="moreOpen ? 'minus' : 'plus'" :size="15" /></i>
                  <b>{{ moreOpen ? '조건 접기' : '조건 더 추가하기' }}</b>
                  <span :class="{ 'cr-more-picked': moreSummary }">{{ moreSummary || '취향, 숙소, 필수 체험 등' }}</span>
                </button>
                <div v-show="moreOpen" id="cr-more-body" class="cr-more-body">
                  <section class="cr-opt cr-opt-wide" role="group" aria-labelledby="cr-g-taste">
                    <header><i class="cr-opt-icon" aria-hidden="true"><CourseIcon name="heart" :size="16" /></i>
                      <span id="cr-g-taste">취향</span><small>한 번 누르면 선호, 두 번 누르면 빼기</small></header>
                    <div class="cr-chips">
                      <button v-for="tag in preferenceTags" :key="tag" type="button" class="cr-chip" :data-state="prefState(tag)"
                              :aria-label="prefLabel(tag)" @click="cyclePref(tag)">
                        <CourseIcon v-if="prefState(tag) === 'prefer'" name="heart" :size="13" /><CourseIcon v-else-if="prefState(tag) === 'avoid'" name="close" :size="13" />{{ tag }}</button>
                      <button v-for="tag in extraAvoid" :key="`avoid-${tag}`" type="button" class="cr-chip" data-state="avoid"
                              :aria-label="`${tag}: 빼기. 누르면 풀어요`" @click="dropAvoid(tag)"><CourseIcon name="close" :size="13" />{{ tag }}</button>
                    </div>
                  </section>

                  <section class="cr-opt cr-opt-wide" role="group" aria-labelledby="cr-g-required">
                    <header><i class="cr-opt-icon" aria-hidden="true"><CourseIcon name="star" :size="16" /></i>
                      <span id="cr-g-required">필수 체험</span><small>꼭 넣고 싶은 체험</small></header>
                    <div class="cr-chips">
                      <label v-for="activity in visibleActivities" :key="activity" class="cr-chip">
                        <input v-model="form.requiredActivities" type="checkbox" :value="activity" :disabled="form.avoid.includes(activity)">{{ activity }}
                      </label>
                      <button type="button" class="cr-chip cr-chip-more" :aria-expanded="showsAllActivities" @click="showsAllActivities = !showsAllActivities">{{ showsAllActivities ? '접기' : `${activities.length}개 모두 보기` }}</button>
                    </div>
                  </section>

                  <section class="cr-opt" role="radiogroup" aria-labelledby="cr-g-style">
                    <header><i class="cr-opt-icon" aria-hidden="true"><CourseIcon name="compass" :size="16" /></i><span id="cr-g-style">여행 스타일</span></header>
                    <div class="cr-chips">
                      <label class="cr-chip"><input v-model="form.travelStyle" type="radio" name="style" value="">보통</label>
                      <label v-for="(name, style) in travelStyles" :key="style" class="cr-chip"><input v-model="form.travelStyle" type="radio" name="style" :value="style">{{ name }}</label>
                    </div>
                  </section>

                  <section class="cr-opt" role="radiogroup" aria-labelledby="cr-g-pace">
                    <header><i class="cr-opt-icon" aria-hidden="true"><CourseIcon name="clock" :size="16" /></i><span id="cr-g-pace">일정</span></header>
                    <div class="cr-chips">
                      <label class="cr-chip"><input v-model="form.pace" type="radio" name="pace" value="">보통</label>
                      <label v-for="(name, pace) in paces" :key="pace" class="cr-chip"><input v-model="form.pace" type="radio" name="pace" :value="pace">{{ name }}</label>
                    </div>
                  </section>

                  <section class="cr-opt" role="group" aria-labelledby="cr-g-types">
                    <header><i class="cr-opt-icon" aria-hidden="true"><CourseIcon name="ticket" :size="16" /></i>
                      <span id="cr-g-types">상품 유형</span><small>고르지 않으면 모두</small></header>
                    <div class="cr-chips">
                      <label v-for="(name, type) in productTypes" :key="type" class="cr-chip"><input v-model="form.productTypes" type="checkbox" :value="type">{{ name }}</label>
                    </div>
                  </section>

                  <section class="cr-opt" role="group" aria-labelledby="cr-g-stay">
                    <header><i class="cr-opt-icon" aria-hidden="true"><CourseIcon name="bed" :size="16" /></i><span id="cr-g-stay">숙소</span></header>
                    <div class="cr-chips">
                      <label class="cr-chip">
                        <input v-model="form.stayPolicy" type="checkbox" true-value="ALL_NIGHTS" false-value=""
                               :disabled="form.productTypes.length > 0 && !form.productTypes.includes('STAY')">매일 밤 숙소 필요
                      </label>
                    </div>
                  </section>

                  <section class="cr-opt cr-opt-wide" role="group" aria-labelledby="cr-g-fixed">
                    <header><i class="cr-opt-icon" aria-hidden="true"><CourseIcon name="lock" :size="16" /></i>
                      <span id="cr-g-fixed">바꾸면 안 되는 조건</span><small>코스가 없을 때도 이 조건은 그대로 둬요</small></header>
                    <div class="cr-chips">
                      <label v-for="(name, field) in fixableFields" :key="field" class="cr-chip"><input v-model="form.fixedFields" type="checkbox" :value="field">{{ name }}</label>
                    </div>
                  </section>
                </div>
              </div>
            </fieldset>

            <footer class="cr-setup-foot">
              <p>고르지 않은 조건은 자유롭게 추천해요.</p>
              <button type="submit" class="cr-btn cr-btn-cta" :disabled="searching || parsing">{{ searching ? '코스 찾는 중…' : '코스 3개 추천받기' }}</button>
            </footer>
          </form>
        </div>
      </section>
    </div>

    <div v-if="view !== 'compare' || !result?.courses.length" class="cr-bar">
      <ul class="cr-bar-chips" :aria-label="idle ? '고른 조건' : '찾은 조건'">
        <li v-for="chip in barChips" :key="chip.key"><CourseIcon :name="chip.icon" :size="17" />{{ chip.text }}</li>
      </ul>
      <button type="button" class="cr-btn cr-btn-outline" :disabled="searching" @click="openEditor"><CourseIcon name="sliders" :size="16" />{{ idle ? '조건 고르기' : '조건 바꾸기' }}</button>
    </div>
    <div v-if="anchor" class="cr-anchor cr-anchor-small" role="note">
      <p><span>중심 매물</span><b>{{ anchor.title }}</b></p>
      <button type="button" class="cr-link" :disabled="searching" @click="dropAnchor">빼고 찾기</button>
    </div>

    <section class="cr-results" aria-live="polite">
      <!-- 처음 화면: 조건 고르기 창을 닫았을 때 다시 여는 곳 -->
      <section v-if="idle" class="cr-empty-hero cr-intro">
        <div>
          <h2>어떤 여행을<br>찾으세요?</h2>
          <p>조건만 고르면 판매 중인 양도 매물로 코스 3개를 짜 드려요.</p>
          <p v-if="feedback" class="cr-error" role="alert">{{ feedback }}</p>
          <button type="button" class="cr-btn cr-btn-primary" @click="openEditor">조건 고르기</button>
        </div>
        <CourseArt scene="bridge" />
      </section>
      <template v-else>
        <p v-if="feedback" class="cr-error" role="alert">{{ feedback }}</p>

        <div v-else-if="searching" class="cr-loading">
          <p role="status">조건에 맞는 코스를 찾고 있어요.</p>
          <div class="cr-skeleton-tabs" aria-hidden="true"><i></i><i></i><i></i></div>
          <div class="cr-skeleton" aria-hidden="true"><i></i><div><p></p><p></p><p></p></div></div>
        </div>

        <!-- 맞는 코스가 없을 때 -->
        <template v-else-if="!result.courses.length">
          <section class="cr-none">
            <div class="cr-none-art"><CourseArt :scene="searched.region ? sceneOf(searched.region, searched.preferences) : 'anywhere'" /></div>
            <div class="cr-none-text">
              <span class="cr-none-badge"><CourseIcon name="sparkle" :size="14" />검색 결과 0개</span>
              <h2 ref="resultHeading" tabindex="-1">이 조건에 맞는 코스는 아직 없어요</h2>
              <p>조건을 하나만 풀어 보거나, 맞는 매물이 올라오면 알림으로 받아 보세요.</p>
            </div>
          </section>

          <div class="cr-none-grid">
            <section class="cr-none-card">
              <header>
                <i class="cr-none-icon" aria-hidden="true"><CourseIcon name="compass" :size="18" /></i>
                <div><h3>{{ tradeOffs ? '하나만 바꾸면 있어요' : '조건을 하나만 풀어 볼까요?' }}</h3>
                  <p>{{ tradeOffs ? '지금 바로 볼 수 있는 코스예요.' : '누르면 그 조건만 빼고 바로 다시 찾아요.' }}</p></div>
              </header>
              <div v-if="tradeOffs" class="cr-tradeoff-picks" role="radiogroup" aria-label="바꿀 조건">
                <label v-for="(option, index) in tradeOffs.suggestions" :key="option.kind" class="cr-tradeoff-pick">
                  <input v-model="pickedTradeOff" type="radio" name="tradeoff" :value="index">
                  <span><b>{{ option.label }}</b><small>코스 {{ option.courseCount }}개</small></span>
                  <span class="cr-tradeoff-price"><small>최저</small><strong>{{ won.format(option.lowestPrice) }}원</strong></span>
                </label>
              </div>
              <ul v-else-if="relaxOptions.length" class="cr-relax">
                <li v-for="option in relaxOptions" :key="option.key">
                  <button type="button" :disabled="searching" @click="relax(option)">
                    <i aria-hidden="true"><CourseIcon :name="option.icon" :size="16" /></i>
                    <span><small>{{ option.from }}</small><b>{{ option.label }}</b></span>
                    <CourseIcon name="chevronRight" :size="16" />
                  </button>
                </li>
              </ul>
              <footer>
                <button v-if="tradeOffs" type="button" class="cr-btn cr-btn-primary cr-btn-block" @click="applyTradeOff(tradeOffs.suggestions[pickedTradeOff])">이 조건으로 보기</button>
                <button v-else type="button" class="cr-btn cr-btn-outline cr-btn-block" @click="openEditor">직접 조건 바꾸기</button>
              </footer>
            </section>

            <section v-if="!anchor" class="cr-none-card">
              <header>
                <i class="cr-none-icon cr-none-icon-teal" aria-hidden="true"><CourseIcon name="bell" :size="18" /></i>
                <div><h3>생기면 알려 드릴게요</h3>
                  <p>맞는 매물이 올라오면 먼저 찾아서 알림을 보내요.</p></div>
              </header>
              <div class="cr-none-watch">
                <small>이 조건으로 기다려요</small>
                <ul class="cr-none-chips"><li v-for="chip in searchedChips" :key="chip.key"><CourseIcon :name="chip.icon" :size="14" />{{ chip.text }}</li></ul>
              </div>
              <ul class="cr-none-steps">
                <li><CourseIcon name="check" :size="15" />조건에 맞는 매물이 올라오면 바로 코스를 만들어 봐요</li>
                <li><CourseIcon name="check" :size="15" />코스가 생기면 종 아이콘과 코스 알림 탭으로 알려 드려요</li>
              </ul>
              <footer>
                <a v-if="alertStatus === 'saved'" class="cr-btn cr-btn-done cr-btn-block" href="#/courses/alerts"><CourseIcon name="check" :size="17" />알림을 만들었어요 · 코스 알림 보기</a>
                <template v-else-if="canSave">
                  <button type="button" class="cr-btn cr-btn-dark-block cr-btn-block" :disabled="alertStatus === 'saving'" @click="createAlert">
                    <CourseIcon name="bell" :size="17" />{{ alertStatus === 'saving' ? '만드는 중…' : '이 조건으로 알림 받기' }}
                  </button>
                  <p v-if="alertFailed" class="cr-error-text" role="alert">{{ alertStatus }}</p>
                </template>
                <p v-else class="cr-login-hint"><a href="#/login">로그인</a>하면 이 조건으로 코스가 생길 때 알림을 받을 수 있어요.</p>
              </footer>
            </section>
          </div>
        </template>

        <!-- 코스 비교 -->
        <template v-else-if="view === 'compare'">
          <header class="cr-compare-title">
            <!-- 제목과 조건 요약은 화면에서 숨기고 화면 읽기 프로그램에만 알린다 -->
            <h2 ref="resultHeading" class="cr-visually-hidden" tabindex="-1">코스 {{ result.courses.length }}개 비교</h2>
            <button type="button" class="cr-btn cr-btn-outline" @click="view = 'one'">하나씩 보기</button>
          </header>
          <div class="cr-compare-scroll">
            <div class="cr-compare" :style="{ '--cols': result.courses.length }">
              <div class="cr-compare-labels" aria-hidden="true">
                <span></span><span>총액</span><span>아낀 금액</span><span>일정</span><span>하루 이동</span><span>구성</span><span>인원</span><span></span>
              </div>
              <article v-for="(course, index) in result.courses" :key="course.rank" class="cr-compare-card" :aria-label="nameOf(course)">
                <div class="cr-compare-head">
                  <div class="cr-compare-art">
                    <img v-if="photoOf(course)" :src="photoOf(course).thumbnailUrl" alt="" loading="lazy" @error="failedPhotos.add(photoOf(course).thumbnailUrl)">
                    <CourseArt v-else :scene="sceneOfCourse(course)" />
                  </div>
                  <div class="cr-compare-name">
                    <small>{{ dateRange(course.startDate, course.endDate) }}</small>
                    <h3>{{ nameOf(course) }}</h3>
                    <p>{{ subtitleOf(course) }}</p>
                  </div>
                </div>
                <div class="cr-cell" :class="{ 'cr-best': compareBest.total.includes(index) }">
                  <span class="cr-visually-hidden">총액</span>
                  <strong class="cr-compare-price">{{ won.format(course.totalPrice) }}원</strong>
                  <del v-if="course.totalOriginPrice > course.totalPrice">{{ won.format(course.totalOriginPrice) }}원</del>
                </div>
                <div class="cr-cell" :class="{ 'cr-best': compareBest.discount.includes(index) }">
                  <span class="cr-visually-hidden">아낀 금액</span>
                  {{ discountOf(course) ? `${won.format(discountOf(course))}원 (${discountPercent(course.totalOriginPrice, course.totalPrice)}%)` : '없음' }}
                </div>
                <div class="cr-cell">
                  <span class="cr-visually-hidden">일정</span>
                  <ol class="cr-compare-stops">
                    <li v-for="(item, stop) in productStops(course)" :key="item.productId"><b>{{ stop + 1 }}</b>{{ item.title }}</li>
                  </ol>
                </div>
                <div class="cr-cell" :class="{ 'cr-best': compareBest.travel.includes(index) }">
                  <span class="cr-visually-hidden">하루 이동</span>
                  차로 약 {{ dailyTravelOf(course) }}분
                  <i class="cr-meter" aria-hidden="true"><i :style="{ width: `${Math.max(4, dailyTravelOf(course) / maxTravel * 100)}%` }"></i></i>
                </div>
                <div class="cr-cell"><span class="cr-visually-hidden">구성</span>{{ makeupOf(course) }}</div>
                <div class="cr-cell"><span class="cr-visually-hidden">인원</span>{{ capacityOf(course) }}명까지</div>
                <div class="cr-cell cr-cell-action">
                  <button type="button" class="cr-btn cr-btn-block" :class="index === current ? 'cr-btn-primary' : 'cr-btn-outline'" @click="showCourse(index)">이 코스 보기</button>
                </div>
              </article>
            </div>
          </div>
          <p class="cr-footnote">청록색은 {{ result.courses.length }}개 중 가장 나은 값이에요. 하루 이동은 일정 사이 자동차 이동시간의 하루 평균이에요.</p>
        </template>

        <!-- 코스 하나씩 보기 -->
        <template v-else>
          <header class="cr-results-head">
            <!-- 제목은 화면에서 숨기고 화면 읽기 프로그램에만 알린다 -->
            <h2 ref="resultHeading" class="cr-visually-hidden" tabindex="-1">{{ randomResult ? `무작위로 코스 ${result.courses.length}개를 골랐어요` : `조건에 맞는 코스 ${result.courses.length}개를 찾았어요` }}</h2>
            <div class="cr-results-actions">
              <!-- 코스가 나와도, 새 매물로 추천 3개 안에 드는 코스가 생기면 알림을 받을 수 있다 -->
              <template v-if="canSave && !anchor && !randomResult && !relaxed.length">
                <a v-if="alertStatus === 'saved'" href="#/courses/alerts" class="cr-text-button cr-text-button-on"><CourseIcon name="bell" :size="16" />알림 받는 중</a>
                <button v-else type="button" class="cr-text-button" :disabled="alertStatus === 'saving'" title="새 매물로 추천 3개 안에 드는 코스가 생기면 알려 드려요" @click="createAlert">
                  <CourseIcon name="bell" :size="16" />{{ alertStatus === 'saving' ? '만드는 중…' : '새 코스 알림' }}
                </button>
              </template>
              <button v-if="result.courses.length > 1" type="button" class="cr-text-button" @click="view = 'compare'">{{ result.courses.length }}개 비교하기</button>
            </div>
          </header>
          <p v-if="!relaxed.length && alertFailed" class="cr-error" role="alert">{{ alertStatus }}</p>
          <p v-if="alertNotice?.error" class="cr-error" role="alert">코스 알림을 불러오지 못했어요. <a href="#/courses/alerts">코스 알림 목록</a>에서 다시 열어 주세요.</p>
          <section v-else-if="alertNotice" class="cr-alert-banner" aria-label="코스 알림으로 찾은 결과">
            <span class="cr-alert-banner-icon"><CourseIcon name="bell" :size="20" /></span>
            <div>
              <strong>코스 알림 조건으로 찾은 코스예요</strong>
              <ul v-if="alertNotice.chips.length" class="cr-alert-banner-chips">
                <li v-for="chip in alertNotice.chips" :key="chip">{{ chip }}</li>
              </ul>
            </div>
            <a class="cr-alert-banner-link" href="#/courses/alerts">코스 알림 보기<CourseIcon name="chevronRight" :size="15" /></a>
            <button type="button" class="cr-alert-banner-x" aria-label="안내 닫기" @click="alertNotice = null"><CourseIcon name="close" :size="16" /></button>
          </section>
          <p v-if="relaxed.length" class="cr-notice">조건에 딱 맞는 코스가 없어 {{ relaxed.join(', ') }}.
            <template v-if="canSave && !anchor">
              <span v-if="alertStatus === 'saved'"> 딱 맞는 코스가 생기면 알려 드릴게요. <a href="#/courses/alerts">코스 알림 보기</a></span>
              <button v-else type="button" class="cr-link" :disabled="alertStatus === 'saving'" @click="createAlert">딱 맞는 코스가 생기면 알림 받기</button>
              <span v-if="alertFailed" class="cr-error-text">{{ alertStatus }}</span>
            </template>
          </p>
          <CourseTradeOffs v-if="tradeOffs" :trade-offs="tradeOffs" @apply="applyTradeOff" />

          <nav v-if="result.courses.length > 1" class="cr-tabs" aria-label="추천 코스 고르기">
            <button v-for="(course, index) in result.courses" :key="course.rank" type="button"
                    :aria-current="index === current ? 'true' : undefined" @click="showCourse(index)">
              <span class="cr-tab-thumb">
                <img v-if="photoOf(course)" :src="photoOf(course).thumbnailUrl" alt="" loading="lazy" @error="failedPhotos.add(photoOf(course).thumbnailUrl)">
                <CourseArt v-else :scene="sceneOfCourse(course)" />
              </span>
              <span class="cr-tab-text"><strong>{{ nameOf(course) }}</strong><small>{{ tabNoteOf(course) }}</small></span>
              <b>{{ won.format(course.totalPrice) }}원</b>
            </button>
          </nav>

          <article v-if="currentCourse" :key="currentCourse.rank" class="cr-course" @touchstart.passive="swipeStart" @touchend="swipeEnd">
            <section class="cr-hero">
              <div class="cr-hero-photo">
                <img v-if="photoOf(currentCourse)" :src="photoOf(currentCourse).thumbnailUrl" alt="" @error="failedPhotos.add(photoOf(currentCourse).thumbnailUrl)">
                <CourseArt v-else :scene="sceneOfCourse(currentCourse)" />
                <small v-if="photoOf(currentCourse) && isTourPhoto(photoOf(currentCourse).thumbnailUrl)" class="cr-photo-credit">{{ tourPhotoCredit }} · 근처 장소</small>
              </div>
              <div class="cr-hero-body">
                <h3>{{ courseTitle(currentCourse) }}</h3>
                <p class="cr-hero-meta">
                  <span><CourseIcon name="calendar" :size="17" />{{ dateRange(currentCourse.startDate, currentCourse.endDate, true) }}</span>
                  <span><CourseIcon name="people" :size="17" />{{ searched.people ? `${searched.people}명` : `${capacityOf(currentCourse)}명까지` }}</span>
                </p>
                <ul class="cr-hero-points">
                  <li v-for="point in heroPointsOf(currentCourse)" :key="point"><CourseIcon name="check" :size="15" />{{ point }}</li>
                </ul>
                <p v-if="reasonStatus === 'expired'" class="cr-reason">
                  추천받은 지 오래돼서 이 코스의 매물이 바뀌었을 수 있어요.
                  <button type="button" class="cr-link" :disabled="searching" @click="recommend">다시 추천받기</button>
                </p>
              </div>
              <div class="cr-ticket">
                <div class="cr-ticket-amount">
                  <span class="cr-ticket-label">{{ searched.people ? `${searched.people}명 총액` : '코스 총액' }}</span>
                  <strong>{{ won.format(currentCourse.totalPrice) }}원</strong>
                  <p v-if="discountOf(currentCourse)" class="cr-ticket-price">
                    <del>{{ won.format(currentCourse.totalOriginPrice) }}원</del><b>{{ discountPercent(currentCourse.totalOriginPrice, currentCourse.totalPrice) }}% 할인</b>
                  </p>
                  <p v-if="discountOf(currentCourse)" class="cr-ticket-save">{{ won.format(discountOf(currentCourse)) }}원 아껴요</p>
                </div>
                <template v-if="canSave">
                  <a v-if="saveStatus[currentCourse.rank] === 'saved'" class="cr-btn cr-btn-primary cr-btn-block" href="#/courses/saved"><CourseIcon name="check" :size="17" />저장했어요 · 보러 가기</a>
                  <button v-else type="button" class="cr-btn cr-btn-primary cr-btn-block" :aria-label="`${nameOf(currentCourse)} 코스 저장`"
                          :disabled="saveStatus[currentCourse.rank] === 'saving' || reasonStatus === 'loading' || replacingId !== null"
                          @click="saveCourse(currentCourse.rank)"><CourseIcon name="bookmark" :size="17" />{{ saveStatus[currentCourse.rank] === 'saving' ? '저장 중…' : '코스 저장' }}</button>
                  <p v-if="saveStatus[currentCourse.rank] && !['saving', 'saved'].includes(saveStatus[currentCourse.rank])" class="cr-ticket-error" role="alert">{{ saveStatus[currentCourse.rank] }}</p>
                </template>
                <a v-else class="cr-btn cr-btn-primary cr-btn-block" href="#/login"><CourseIcon name="bookmark" :size="17" />로그인하고 저장</a>
              </div>
            </section>

            <div class="cr-detail">
              <section class="cr-card cr-schedule-card" aria-label="일정">
                <section v-for="(day, dayIndex) in schedule(currentCourse)" :key="day.dayNo" class="cr-day" :style="{ '--pin': dayColor(dayIndex) }">
                  <header class="cr-day-head">
                    <b class="cr-day-pill">{{ day.dayNo }}일차</b>
                    <h4>{{ longDay(day.date) }}</h4>
                    <p class="cr-day-meta">
                      <span><CourseIcon name="ticket" :size="15" />양도 상품 {{ day.entries.filter(entry => !entry.filler).length }}개</span>
                      <span v-if="dayTravelOf(day)"><CourseIcon name="car" :size="15" />이동 약 {{ minutesText(dayTravelOf(day)) }}</span>
                    </p>
                  </header>
                  <ol class="cr-stops">
                    <template v-for="(entry, index) in day.entries" :key="entry.key">
                      <li v-if="entry.travelMinutesFromPrev != null" class="cr-leg" aria-hidden="true">
                        <i class="cr-leg-line"></i>
                        <span><CourseIcon name="car" :size="15" />{{ travelLabel(entry, index === 0) }}</span>
                      </li>
                      <li class="cr-stop" :class="{ 'cr-stop-place': entry.filler }">
                        <time :datetime="entry.at">{{ entry.at.slice(11, 16) }}</time>
                        <b class="cr-stop-no" :class="{ 'cr-stop-no-place': entry.filler }">{{ stopNo(schedule(currentCourse), dayIndex, index) }}</b>
                        <div v-if="entry.filler" class="cr-place">
                          <span class="cr-place-icon"><CourseIcon :name="entry.contentType === 'RESTAURANT' ? 'cup' : 'tree'" :size="17" /></span>
                          <div class="cr-stop-text">
                            <span class="cr-stop-type">{{ entry.contentType === 'RESTAURANT' ? '주변 음식점' : '주변 관광지' }}</span>
                            <b>{{ entry.title }}</b>
                          </div>
                        </div>
                        <div v-else class="cr-stop-card">
                          <div class="cr-stop-thumb">
                            <img v-if="hasPhoto(entry)" :src="entry.thumbnailUrl" alt="" loading="lazy" @error="failedPhotos.add(entry.thumbnailUrl)">
                            <CourseArt v-else :scene="sceneOf(currentCourse.region, entry.tags)" />
                          </div>
                          <div class="cr-stop-text">
                            <span class="cr-stop-type">{{ productTypes[entry.type] }}<small v-if="entry.productId === anchor?.productId" class="cr-anchor-tag">중심 매물</small></span>
                            <a :href="`#/products/${entry.productId}`" target="_blank" rel="noopener" :aria-label="`${entry.title} 상세 보기 (새 창)`">{{ entry.title }}</a>
                            <ul v-if="entry.tags?.length" class="cr-stop-tags"><li v-for="tag in entry.tags" :key="tag">{{ tag }}</li></ul>
                          </div>
                          <div class="cr-stop-price">
                            <b>{{ won.format(entry.price) }}원</b>
                            <button v-if="entry.productId !== anchor?.productId" type="button" class="cr-swap-btn" :aria-label="`${entry.title} 다른 매물로 바꾸기`"
                                    :disabled="replacingId !== null || reasonStatus === 'loading' || saveStatus[currentCourse.rank] === 'saving'"
                                    @click="replaceItem(currentCourse.rank, entry.productId)"><CourseIcon name="swap" :size="14" />{{ replacingId === entry.productId ? '찾는 중…' : '바꾸기' }}</button>
                          </div>
                        </div>
                      </li>
                    </template>
                  </ol>
                </section>
                <p v-if="replaceError[currentCourse.rank]" class="cr-error" role="alert">{{ replaceError[currentCourse.rank] }}</p>
              </section>

              <div class="cr-side">
                <div v-if="schedule(currentCourse).length > 1" class="cr-map-tabs" role="group" aria-label="지도에 볼 날짜">
                  <button type="button" :aria-pressed="mapDay === null" @click="mapDay = null">전체 일정</button>
                  <button v-for="day in schedule(currentCourse)" :key="day.dayNo" type="button" :aria-pressed="mapDay === day.dayNo" @click="mapDay = day.dayNo">{{ day.dayNo }}일차</button>
                </div>
                <section class="cr-card cr-map-card" aria-label="코스 지도">
                  <CourseMap :days="schedule(currentCourse)" :focus-day="mapDay" />
                  <ul class="cr-map-legend" aria-label="지도 범례">
                    <li v-for="day in mapLegendDays" :key="day.dayNo"><i :style="{ background: day.color }"></i>{{ schedule(currentCourse).length > 1 ? `${day.dayNo}일차 ` : '' }}이동 경로</li>
                  </ul>
                </section>
                <form class="cr-card cr-edit" @submit.prevent="editCourse">
                  <label for="cr-edit-input"><CourseIcon name="sparkle" :size="20" />AI로 일정 수정</label>
                  <div class="cr-edit-input">
                    <input id="cr-edit-input" v-model="courseEdit.sentence" maxlength="200" autocomplete="off" placeholder="어떤 부분을 바꿔볼까요?">
                    <button type="submit" class="cr-edit-send" :aria-label="courseEdit.busy ? '고치는 중' : '보내기'"
                            :disabled="courseEdit.busy || !courseEdit.sentence.trim()"><CourseIcon name="send" :size="18" /></button>
                  </div>
                  <div class="cr-edit-chips" role="group" aria-label="자주 쓰는 수정 (누르면 바로 고쳐요)">
                    <button v-for="example in editExamples" :key="example.label" type="button" :disabled="courseEdit.busy || replacingId !== null"
                            @click="useEditExample(example.text)"><CourseIcon :name="example.icon" :size="16" />{{ example.label }}</button>
                  </div>
                  <p v-if="courseEdit.busy" role="status">코스를 고치고 있어요…</p>
                  <p v-if="courseEdit.message" role="status">{{ courseEdit.message }}</p>
                  <p v-if="courseEdit.error" class="cr-error-text" role="alert">{{ courseEdit.error }}</p>
                </form>
              </div>
            </div>
          </article>
        </template>
      </template>
      <SearchProcess v-if="isDev && result && !searching && !feedback" :request-id="result.requestId" />
    </section>
  </main>
</template>
