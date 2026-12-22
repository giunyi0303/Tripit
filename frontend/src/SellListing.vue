<script setup>
import ShortcutArt from './ShortcutArt.vue';
import { computed, ref, watch } from 'vue';
import { discountPercent } from './productPrice.js';
import { sessionPost } from './security.js';
import { dateRange, todayKst, won } from './courseFormat.js';
import CourseArt from './CourseArt.vue';
import CourseIcon from './CourseIcon.vue';
import './SellListing.css';

// 판매하기: 3단계(상품과 가격 → 일정과 장소 → 전달 방식)로 입력받고, 오른쪽에 구매자가 볼 티켓을 미리 보여 준다.
// 등록 요청(/api/products)의 내용과 검사는 예전 한 장짜리 화면과 같다.

const types = [
  { key: 'STAY', label: '숙박권', note: '호텔, 펜션, 스테이', scene: 'city' },
  { key: 'EXPERIENCE', label: '체험권', note: '액티비티, 투어, 강습', scene: 'surf' },
  { key: 'TICKET', label: '이용권', note: '입장권, 관람권', scene: 'gallery' },
];
const deliveries = {
  ELECTRONIC_AUTO: { label: '전자티켓 자동 전달', note: '결제가 승인되면 바로 전달돼요.', icon: 'ticket' },
  INSTRUCTIONS: { label: '예약번호와 이용 안내', note: '결제 후 내 거래에서 적어 보내요.', icon: 'hash' },
  PHYSICAL: { label: '실물 전달', note: '직거래하거나 택배로 보내요.', icon: 'box' },
};
const steps = ['상품과 가격', '일정과 장소', '전달 방식'];
const discountSteps = [20, 30, 40, 50];
// 숙박권은 오후 3시 입실, 오전 11시 퇴실. 나머지는 오전 10시부터 낮 12시까지로 먼저 채운다
const defaultTimes = { STAY: ['15', '11'], EXPERIENCE: ['10', '12'], TICKET: ['10', '18'] };
const hourOptions = Array.from({ length: 24 }, (_, hour) => ({ value: String(hour).padStart(2, '0'), label: `${hour < 12 ? '오전' : '오후'} ${hour % 12 || 12}시` }));
const minuteOptions = Array.from({ length: 12 }, (_, index) => String(index * 5).padStart(2, '0'));
const saleEndPresets = [
  { key: 'start', label: '이용 시작 직전', days: 0 },
  { key: 'day', label: '하루 전', days: 1 },
  { key: 'three', label: '3일 전', days: 3 },
  { key: 'week', label: '일주일 전', days: 7 },
  { key: 'custom', label: '직접 정하기' },
];

function emptyForm() {
  return {
    type: '', title: '', originalPrice: null, price: null, capacity: 2,
    scheduleMode: 'fixed',
    usageStartDate: '', usageStartHour: '15', usageStartMinute: '00',
    usageEndDate: '', usageEndHour: '11', usageEndMinute: '00',
    saleEndPreset: 'day', saleEndsDate: '', saleEndsHour: '15', saleEndsMinute: '00',
    location: null, deliveryMethod: '',
  };
}
const form = ref(emptyForm());
const step = ref(1);
const saving = ref(false);
const registered = ref(false);
const feedback = ref('');

const typeInfo = computed(() => types.find(type => type.key === form.value.type) ?? null);
const discount = computed(() => discountPercent(form.value.originalPrice, form.value.price));
const saved = computed(() => (discount.value !== null ? form.value.originalPrice - form.value.price : 0));
const validity = computed(() => form.value.scheduleMode === 'validity');

// 상품 유형을 고르면 그 유형에 흔한 시각으로 채운다
watch(() => form.value.type, type => {
  const [start, end] = defaultTimes[type] ?? defaultTimes.EXPERIENCE;
  Object.assign(form.value, { usageStartHour: start, usageStartMinute: '00', usageEndHour: end, usageEndMinute: '00' });
});

// 금액 입력: 숫자만 남기고 쉼표를 찍어 보여 준다
function moneyText(value) {
  return value ? won.format(value) : '';
}
function setMoney(key, event) {
  const digits = event.target.value.replace(/[^0-9]/g, '').slice(0, 10);
  const value = digits ? Math.min(Number(digits), 2147483647) : null;
  form.value[key] = value;
  event.target.value = moneyText(value);
}
function applyDiscount(percent) {
  if (!form.value.originalPrice) return;
  form.value.price = Math.max(100, Math.round(form.value.originalPrice * (100 - percent) / 10000) * 100);
}
function changeCapacity(delta) {
  form.value.capacity = Math.min(99, Math.max(1, (form.value.capacity || 1) + delta));
}

// ---------- 날짜 ----------
function addDays(date, days) {
  const value = new Date(`${date}T00:00:00Z`);
  value.setUTCDate(value.getUTCDate() + days);
  return value.toISOString().slice(0, 10);
}
const today = todayKst();
const calendarMonth = ref(today.slice(0, 7));
// 다음에 누르는 날짜가 시작인지 끝인지
const picking = ref('start');
const calendarDays = computed(() => {
  const [year, month] = calendarMonth.value.split('-').map(Number);
  const first = new Date(Date.UTC(year, month - 1, 1));
  const count = new Date(Date.UTC(year, month, 0)).getUTCDate();
  return [
    ...Array.from({ length: first.getUTCDay() }, () => null),
    ...Array.from({ length: count }, (_, index) => `${calendarMonth.value}-${String(index + 1).padStart(2, '0')}`),
  ];
});
const calendarTitle = computed(() => {
  const [year, month] = calendarMonth.value.split('-');
  return `${year}년 ${Number(month)}월`;
});
function moveMonth(delta) {
  const [year, month] = calendarMonth.value.split('-').map(Number);
  const next = new Date(Date.UTC(year, month - 1 + delta, 1));
  calendarMonth.value = next.toISOString().slice(0, 7);
}
const canGoBack = computed(() => calendarMonth.value > today.slice(0, 7));
function pickDate(date) {
  const values = form.value;
  if (picking.value === 'start' || date < values.usageStartDate) {
    values.usageStartDate = date;
    values.usageEndDate = values.type === 'STAY' && !validity.value ? addDays(date, 1) : date;
    picking.value = 'end';
  } else {
    values.usageEndDate = date;
    picking.value = 'start';
  }
}
function dayClass(date) {
  const { usageStartDate: start, usageEndDate: end } = form.value;
  return {
    'sl-day-past': date < today,
    'sl-day-edge': date === start || date === end,
    'sl-day-between': start && end && date > start && date < end,
    'sl-day-sale': date === saleEnds.value?.date && date !== start,
    'sl-day-today': date === today,
  };
}

// 이용 시작·종료 시각 (지정 시간이 아니면 하루 전체)
const usageStart = computed(() => form.value.usageStartDate && {
  date: form.value.usageStartDate,
  hour: validity.value ? '00' : form.value.usageStartHour,
  minute: validity.value ? '00' : form.value.usageStartMinute,
});
const usageEnd = computed(() => form.value.usageEndDate && {
  date: form.value.usageEndDate,
  hour: validity.value ? '23' : form.value.usageEndHour,
  minute: validity.value ? '59' : form.value.usageEndMinute,
});
// 판매 마감: 이용 시작에서 며칠 전 같은 시각, 또는 직접 정한 시각
const saleEnds = computed(() => {
  const values = form.value;
  if (values.saleEndPreset === 'custom') {
    return values.saleEndsDate ? { date: values.saleEndsDate, hour: values.saleEndsHour, minute: values.saleEndsMinute } : null;
  }
  if (!usageStart.value) return null;
  const preset = saleEndPresets.find(item => item.key === values.saleEndPreset);
  return { ...usageStart.value, date: addDays(usageStart.value.date, -preset.days) };
});
const iso = point => `${point.date}T${point.hour}:${point.minute}:00+09:00`;
const isPast = point => Date.parse(`${point.date}T${point.hour}:${point.minute}:00+09:00`) <= Date.now();
function presetDisabled(preset) {
  if (preset.key === 'custom' || !usageStart.value) return false;
  return isPast({ ...usageStart.value, date: addDays(usageStart.value.date, -preset.days) });
}

// "오후 3:00"
const timeText = point => `${Number(point.hour) < 12 ? '오전' : '오후'} ${Number(point.hour) % 12 || 12}:${point.minute}`;
// "1월 9일(토)"
const dayText = date => dateRange(date, undefined, true);
// 완료 화면용 "1.9 토"
const shortDay = date => {
  const day = new Date(`${date}T00:00:00Z`);
  return `${day.getUTCMonth() + 1}.${day.getUTCDate()} ${'일월화수목금토'[day.getUTCDay()]}`;
};
const usageText = computed(() => {
  if (!usageStart.value || !usageEnd.value) return '';
  return usageStart.value.date === usageEnd.value.date ? dayText(usageStart.value.date) : dateRange(usageStart.value.date, usageEnd.value.date, true);
});
// 확인 칸의 이용 일정. "1월 9일 오후 3:00 ~ 10일 오전 11:00"
const scheduleText = computed(() => {
  if (!usageStart.value || !usageEnd.value) return '';
  if (validity.value) return `${usageText.value} 기간 안`;
  const start = usageStart.value;
  const end = usageEnd.value;
  const endDay = end.date === start.date ? '' : end.date.slice(0, 7) === start.date.slice(0, 7) ? `${Number(end.date.slice(8))}일 ` : `${dateRange(end.date)} `;
  return `${dateRange(start.date)} ${timeText(start)} ~ ${endDay}${timeText(end)}`;
});
const saleEndText = computed(() => saleEnds.value && `${dayText(saleEnds.value.date)} ${timeText(saleEnds.value)} 마감`);

// ---------- 장소 ----------
// 한글은 글자를 조합하는 동안에도 값을 바로 받아야 해서 v-model 대신 input 이벤트로 받는다
const placeQuery = ref('');
const places = ref([]);
const placeStatus = ref('');
async function searchPlaces() {
  const query = placeQuery.value.trim();
  if (placeStatus.value === 'searching' || !query) return;
  placeStatus.value = 'searching';
  places.value = [];
  try {
    const response = await fetch(`/api/locations?${new URLSearchParams({ query })}`);
    if (!response.ok) {
      placeStatus.value = searchFailure(response.status);
      return;
    }
    places.value = await response.json();
    placeStatus.value = places.value.length ? '' : '찾은 장소가 없어요. 다른 이름이나 주소로 찾아보세요.';
  } catch {
    placeStatus.value = '서버에 연결하지 못했어요. 장소 없이도 등록할 수 있어요.';
  }
}
// 실패 이유마다 다르게 알려 준다 (로그인이 끊긴 경우가 가장 흔하다)
function searchFailure(status) {
  if (status === 401 || status === 403) return '로그인이 끝났어요. 다시 로그인한 뒤 찾아 주세요.';
  if (status === 503) return '지금은 장소 검색 서비스에 연결할 수 없어요. 장소 없이도 등록할 수 있어요.';
  if (status === 400) return '장소 이름이나 주소를 100자 이내로 입력해 주세요.';
  return '장소를 검색하지 못했어요. 잠시 후 다시 시도해 주세요.';
}

// 2단계에 들어오면 상품명으로 장소를 미리 찾아 둔다. 판매자가 맞는지 보고 지우거나 바꿀 수 있다.
// 상품명 그대로 못 찾으면 서버가 LLM으로 검색어를 뽑아 다시 찾는다 (source: TITLE | AI)
const suggestStatus = ref('');
let suggestedTitle = '';
async function suggestPlace() {
  const title = form.value.title.trim();
  if (!title || form.value.location || title === suggestedTitle) return;
  suggestedTitle = title;
  suggestStatus.value = 'loading';
  try {
    const response = await fetch(`/api/locations/suggest?${new URLSearchParams({ title })}`);
    if (response.status === 200) {
      const data = await response.json();
      if (!form.value.location) form.value.location = { ...data.location, suggested: data.source };
      suggestStatus.value = '';
    } else {
      suggestStatus.value = response.status === 204 ? 'none' : '';
    }
  } catch {
    suggestStatus.value = '';
  }
}
function choosePlace(place) {
  form.value.location = place;
  places.value = [];
  placeQuery.value = '';
  placeStatus.value = '';
}
// "강원 강릉시"
const areaText = computed(() => form.value.location?.address?.split(' ').slice(0, 2).join(' ') ?? '');

// ---------- 전자티켓 ----------
const ticketInput = ref(null);
const ticketFile = ref(null);
const ticketError = ref('');
const maxTicketSize = 5 * 1024 * 1024;
const ticketTypes = new Map([['pdf', 'application/pdf'], ['jpg', 'image/jpeg'], ['jpeg', 'image/jpeg'], ['png', 'image/png']]);
const requiresTicket = computed(() => form.value.deliveryMethod === 'ELECTRONIC_AUTO');
function chooseDelivery(method) {
  if (form.value.deliveryMethod === method) return;
  form.value.deliveryMethod = method;
  clearTicket();
}
function clearTicket() {
  ticketFile.value = null;
  ticketError.value = '';
  if (ticketInput.value) ticketInput.value.value = '';
}
function selectTicket(event) {
  const input = event.target;
  const file = input.files[0];
  ticketFile.value = null;
  ticketError.value = '';
  if (!file) return;
  const extension = file.name.includes('.') ? file.name.split('.').pop().toLowerCase() : '';
  const mediaType = ticketTypes.get(extension);
  if (file.size > maxTicketSize) {
    ticketError.value = '전자티켓은 최대 5MB까지 첨부할 수 있어요.';
  } else if (!file.size || !mediaType || (file.type && file.type !== mediaType)) {
    ticketError.value = '비어 있지 않은 PDF, JPG 또는 PNG 파일을 선택해 주세요.';
  } else {
    ticketFile.value = { file, mediaType };
    return;
  }
  input.value = '';
}
const fileSize = bytes => (bytes >= 1024 * 1024 ? `${(bytes / 1024 / 1024).toFixed(1)}MB` : `${Math.max(1, Math.round(bytes / 1024))}KB`);

// ---------- 단계 이동 ----------
function stepError(number) {
  const values = form.value;
  if (number === 1) {
    if (!values.type) return '상품 유형을 골라 주세요.';
    if (!values.title.trim()) return '상품명을 입력해 주세요.';
    if (!values.price) return '양도 판매가를 입력해 주세요.';
    if (!values.capacity) return '이용 가능 인원을 정해 주세요.';
  }
  if (number === 2) {
    if (!usageStart.value || !usageEnd.value) return '달력에서 이용 날짜를 골라 주세요.';
    if (Date.parse(iso(usageEnd.value)) <= Date.parse(iso(usageStart.value))) return '이용 종료 시각은 시작 시각보다 늦어야 해요.';
    if (!saleEnds.value) return '판매 마감 날짜를 정해 주세요.';
    const saleAt = Date.parse(`${saleEnds.value.date}T${saleEnds.value.hour}:${saleEnds.value.minute}:00+09:00`);
    if (saleAt <= Date.now() || saleAt > Date.parse(iso(usageStart.value))) return '판매 마감은 현재 이후, 이용 시작 시각까지로 설정해 주세요.';
  }
  if (number === 3) {
    if (!values.deliveryMethod) return '전달 방식을 선택해 주세요.';
    if (requiresTicket.value && !ticketFile.value) return '전자티켓 자동 전달을 선택했다면 전자티켓을 첨부해 주세요.';
  }
  return '';
}
function goTo(number) {
  feedback.value = '';
  for (let previous = 1; previous < number; previous += 1) {
    const error = stepError(previous);
    if (error) {
      step.value = previous;
      feedback.value = error;
      return;
    }
  }
  step.value = number;
  if (number === 2) void suggestPlace();
  window.scrollTo({ top: 0, behavior: 'smooth' });
}

async function submitListing() {
  if (saving.value || ticketError.value) return;
  const error = stepError(1) || stepError(2) || stepError(3);
  if (error) {
    feedback.value = error;
    return;
  }
  const values = form.value;
  saving.value = true;
  feedback.value = '';
  try {
    const product = JSON.stringify({
      title: values.title.trim(),
      type: values.type,
      deliveryMethod: values.deliveryMethod,
      price: values.price,
      originalPrice: values.originalPrice || null,
      capacity: values.capacity,
      usageStartAt: `${usageStart.value.date}T${usageStart.value.hour}:${usageStart.value.minute}:00+09:00`,
      usageEndAt: `${usageEnd.value.date}T${usageEnd.value.hour}:${usageEnd.value.minute}:${validity.value ? '59' : '00'}+09:00`,
      saleEndsAt: `${saleEnds.value.date}T${saleEnds.value.hour}:${saleEnds.value.minute}:00+09:00`,
      region: values.location?.region ?? null,
      latitude: values.location?.latitude ?? null,
      longitude: values.location?.longitude ?? null,
    });
    let options = { headers: { 'Content-Type': 'application/json' }, body: product };
    if (requiresTicket.value) {
      const body = new FormData();
      body.append('product', new Blob([product], { type: 'application/json' }));
      const { file, mediaType } = ticketFile.value;
      body.append('ticket', file.slice(0, file.size, mediaType), file.name);
      options = { body };
    }
    const response = await sessionPost('/api/products', options);
    if (response.status === 201) {
      registered.value = true;
      window.scrollTo({ top: 0 });
    } else if (response.status === 413) {
      feedback.value = '전자티켓은 최대 5MB까지 첨부할 수 있어요.';
    } else if (response.status === 400) {
      feedback.value = requiresTicket.value ? '상품 정보와 티켓 파일을 확인해 주세요.' : '입력값을 확인해 주세요.';
    } else {
      feedback.value = '매물을 등록하지 못했어요. 잠시 후 다시 시도해 주세요.';
    }
  } catch {
    feedback.value = '서버에 연결하지 못했어요. 잠시 후 다시 시도해 주세요.';
  } finally {
    saving.value = false;
  }
}

function startOver() {
  suggestedTitle = '';
  suggestStatus.value = '';
  form.value = emptyForm();
  clearTicket();
  step.value = 1;
  picking.value = 'start';
  registered.value = false;
  feedback.value = '';
}

const previewNote = computed(() => {
  if (step.value === 3) return form.value.deliveryMethod ? '티켓이 완성됐어요. 구매 요청이 오면 수락할지 직접 정해요.' : '전달 방식을 고르면 티켓이 완성돼요.';
  if (step.value === 2 && saleEnds.value) {
    const until = { start: '이용 시작 직전', day: '이용 전날', three: '이용 3일 전', week: '이용 일주일 전', custom: '정한 마감 시각' }[form.value.saleEndPreset];
    return `${until}까지 팔 수 있어요.`;
  }
  return '';
});
</script>

<template>
  <main class="container sl">
    <!-- 등록 완료 -->
    <section v-if="registered" class="sl-done" aria-labelledby="sl-done-title">
      <h1 id="sl-done-title">매물을 등록했어요</h1>
      <p class="sl-done-sub">{{ dayText(saleEnds.date) }} {{ timeText(saleEnds).replace(':00', '시') }}까지 판매해요.</p>
      <article class="sl-done-ticket">
        <div class="sl-done-art"><CourseArt :scene="typeInfo?.scene ?? 'route'" /></div>
        <div class="sl-done-body">
          <small>{{ typeInfo?.label }}</small>
          <h2>{{ form.title }}</h2>
          <div class="sl-done-dates">
            <div><small>이용 시작</small><b>{{ shortDay(usageStart.date) }}</b><span>{{ validity ? '하루 종일' : timeText(usageStart) }}</span></div>
            <i aria-hidden="true"><CourseIcon name="arrow" :size="18" /></i>
            <div><small>이용 종료</small><b>{{ shortDay(usageEnd.date) }}</b><span>{{ validity ? '하루 종일' : timeText(usageEnd) }}</span></div>
          </div>
          <p class="sl-done-meta">
            <span v-if="areaText"><CourseIcon name="pin" :size="16" />{{ areaText }}</span>
            <span><CourseIcon name="people" :size="16" />{{ form.capacity }}명</span>
          </p>
        </div>
        <div class="sl-done-price">
          <span class="sl-stamp" aria-label="판매 중"><b>판매 중</b></span>
          <p v-if="discount !== null"><del>{{ won.format(form.originalPrice) }}원</del><b>{{ discount }}% 할인</b></p>
          <strong>{{ won.format(form.price) }}원</strong>
        </div>
      </article>
      <ol class="sl-next">
        <li><span><CourseIcon name="bell" :size="22" /></span><b>구매 요청이 오면 알려 드려요</b><p>내 거래에서 수락하거나<br>거절할 수 있어요.</p></li>
        <li><span><CourseIcon name="wallet" :size="22" /></span><b>수락하면 구매자가 결제해요</b><p>24시간 안에 결제하지 않으면<br>다시 판매 중으로 바뀌어요.</p></li>
        <li><span><CourseIcon name="ticket" :size="22" /></span><b>{{ form.deliveryMethod === 'ELECTRONIC_AUTO' ? '결제되면 티켓이 전달돼요' : '결제되면 내 거래에서 전달해요' }}</b>
          <p v-if="form.deliveryMethod === 'ELECTRONIC_AUTO'">올려 주신 파일은 결제한<br>구매자만 볼 수 있어요.</p>
          <p v-else>{{ deliveries[form.deliveryMethod]?.note }}</p></li>
      </ol>
      <div class="sl-done-actions">
        <a class="sl-btn sl-btn-primary" href="#/my/sales">내 매물 보기</a>
        <button type="button" class="sl-btn sl-btn-outline" @click="startOver"><CourseIcon name="plus" :size="18" />하나 더 등록</button>
      </div>
    </section>

    <template v-else>
      <header class="sl-head">
        <h1 class="sl-visually-hidden">판매하기</h1>
        <ol class="sl-steps" aria-label="등록 단계">
          <li v-for="(label, index) in steps" :key="label" :class="{ 'sl-step-done': step > index + 1, 'sl-step-now': step === index + 1 }"
              :aria-current="step === index + 1 ? 'step' : undefined">
            <span class="sl-step-no"><CourseIcon v-if="step > index + 1" name="check" :size="16" /><template v-else>{{ index + 1 }}</template></span><span class="sl-step-label">{{ label }}</span>
          </li>
        </ol>
      </header>

      <div class="sl-layout">
        <form class="sl-card" novalidate @submit.prevent="step === 3 ? submitListing() : goTo(step + 1)">
          <fieldset :disabled="saving">
            <!-- 1단계: 상품과 가격 -->
            <template v-if="step === 1">
              <section class="sl-section">
                <h2>어떤 상품을 양도하세요?</h2>
                <div class="sl-types" role="radiogroup" aria-label="상품 유형">
                  <button v-for="type in types" :key="type.key" type="button" role="radio" class="sl-type" :aria-checked="form.type === type.key" @click="form.type = type.key">
                    <span class="sl-type-art"><ShortcutArt :kind="type.key" /></span>
                    <span class="sl-type-check" aria-hidden="true"><CourseIcon name="check" :size="16" /></span>
                    <b>{{ type.label }}</b><small>{{ type.note }}</small>
                  </button>
                </div>
              </section>
              <section class="sl-section">
                <h2><label for="sl-title">상품명</label></h2>
                <div class="sl-input sl-input-count">
                  <input id="sl-title" :value="form.title" maxlength="150" autocomplete="off" placeholder="예: 강릉 바다 전망 호텔 1박" @input="form.title = $event.target.value">
                  <small>{{ form.title.length }} / 150</small>
                </div>
              </section>
              <section class="sl-section">
                <h2>얼마에 양도하세요?</h2>
                <div class="sl-price-box">
                  <div class="sl-price-row">
                    <label>기존 구매가 (선택)
                      <span class="sl-input sl-input-won"><input inputmode="numeric" autocomplete="off" :value="moneyText(form.originalPrice)" placeholder="0" @input="setMoney('originalPrice', $event)"><small>원</small></span>
                    </label>
                    <i aria-hidden="true"><CourseIcon name="arrow" :size="18" /></i>
                    <label>양도 판매가
                      <span class="sl-input sl-input-won sl-input-strong"><input inputmode="numeric" autocomplete="off" :value="moneyText(form.price)" placeholder="0" @input="setMoney('price', $event)"><small>원</small></span>
                    </label>
                  </div>
                  <div class="sl-discount-row">
                    <span>할인율로 정하기</span>
                    <div class="sl-chips">
                      <button v-for="percent in discountSteps" :key="percent" type="button" class="sl-chip" :disabled="!form.originalPrice"
                              :aria-pressed="discount === percent" @click="applyDiscount(percent)">{{ percent }}%</button>
                    </div>
                  </div>
                  <p class="sl-saving">
                    <template v-if="saved">구매자가 <b>{{ won.format(saved) }}원</b>을 아껴요</template>
                    <template v-else>기존 구매가를 적으면 할인율이 보여요</template>
                  </p>
                </div>
              </section>
              <section class="sl-section sl-capacity">
                <div>
                  <h2>이용 가능 인원</h2>
                  <p>한 번에 이용할 수 있는 최대 인원이에요.</p>
                </div>
                <div class="sl-stepper" role="group" aria-label="이용 가능 인원">
                  <button type="button" aria-label="한 명 줄이기" :disabled="form.capacity <= 1" @click="changeCapacity(-1)"><CourseIcon name="minus" :size="18" /></button>
                  <output aria-live="polite">{{ form.capacity }}명</output>
                  <button type="button" aria-label="한 명 늘리기" :disabled="form.capacity >= 99" @click="changeCapacity(1)"><CourseIcon name="plus" :size="18" /></button>
                </div>
              </section>
            </template>

            <!-- 2단계: 일정과 장소 -->
            <template v-else-if="step === 2">
              <section class="sl-section">
                <h2>언제 이용하는 상품인가요? <small>시각은 한국 시간 기준이에요.</small></h2>
                <div class="sl-modes" role="radiogroup" aria-label="이용 방식">
                  <button type="button" role="radio" class="sl-mode" :aria-checked="!validity" @click="form.scheduleMode = 'fixed'">
                    <i aria-hidden="true"></i><span><b>지정 시간에 이용</b><small>숙소, 예약한 체험</small></span>
                  </button>
                  <button type="button" role="radio" class="sl-mode" :aria-checked="validity" @click="form.scheduleMode = 'validity'">
                    <i aria-hidden="true"></i><span><b>기간 안에 자유롭게 이용</b><small>유효기간이 있는 이용권</small></span>
                  </button>
                </div>
                <div class="sl-when">
                  <div class="sl-calendar">
                    <div class="sl-calendar-head">
                      <button type="button" aria-label="이전 달" :disabled="!canGoBack" @click="moveMonth(-1)"><CourseIcon name="chevron" :size="18" class="sl-rot-left" /></button>
                      <b>{{ calendarTitle }}</b>
                      <button type="button" aria-label="다음 달" @click="moveMonth(1)"><CourseIcon name="chevronRight" :size="18" /></button>
                    </div>
                    <div class="sl-calendar-grid">
                      <span v-for="name in '일월화수목금토'" :key="name" class="sl-weekday">{{ name }}</span>
                      <template v-for="(date, index) in calendarDays" :key="date ?? `blank-${index}`">
                        <span v-if="!date"></span>
                        <button v-else type="button" class="sl-day" :class="dayClass(date)" :disabled="date < today"
                                :aria-label="dayText(date)" :aria-pressed="date === form.usageStartDate || date === form.usageEndDate" @click="pickDate(date)">{{ Number(date.slice(8)) }}</button>
                      </template>
                    </div>
                    <p class="sl-calendar-hint">{{ picking === 'end' ? '끝나는 날을 눌러 주세요.' : '시작하는 날을 눌러 주세요.' }}</p>
                  </div>
                  <div class="sl-times">
                    <template v-if="!validity">
                      <div class="sl-time">
                        <span>이용 시작 <b>{{ form.usageStartDate ? dayText(form.usageStartDate) : '날짜를 골라 주세요' }}</b></span>
                        <div>
                          <select v-model="form.usageStartHour" aria-label="이용 시작 시"><option v-for="hour in hourOptions" :key="hour.value" :value="hour.value">{{ hour.label }}</option></select>
                          <select v-model="form.usageStartMinute" aria-label="이용 시작 분"><option v-for="minute in minuteOptions" :key="minute" :value="minute">{{ minute }}분</option></select>
                        </div>
                      </div>
                      <div class="sl-time">
                        <span>이용 종료 <b>{{ form.usageEndDate ? dayText(form.usageEndDate) : '날짜를 골라 주세요' }}</b></span>
                        <div>
                          <select v-model="form.usageEndHour" aria-label="이용 종료 시"><option v-for="hour in hourOptions" :key="hour.value" :value="hour.value">{{ hour.label }}</option></select>
                          <select v-model="form.usageEndMinute" aria-label="이용 종료 분"><option v-for="minute in minuteOptions" :key="minute" :value="minute">{{ minute }}분</option></select>
                        </div>
                      </div>
                      <p v-if="form.type === 'STAY'" class="sl-hint">숙박권은 오후 3시 입실, 오전 11시 퇴실로 미리 채워 드려요.</p>
                    </template>
                    <template v-else>
                      <div class="sl-time"><span>유효기간 시작 <b>{{ form.usageStartDate ? dayText(form.usageStartDate) : '날짜를 골라 주세요' }}</b></span></div>
                      <div class="sl-time"><span>유효기간 마지막 날 <b>{{ form.usageEndDate ? dayText(form.usageEndDate) : '날짜를 골라 주세요' }}</b></span></div>
                      <p class="sl-hint">기간 안에는 언제든 쓸 수 있어요. 판매 마감은 유효기간이 시작되기 전까지 정할 수 있어요.</p>
                    </template>
                  </div>
                </div>
              </section>

              <section class="sl-section">
                <h2>언제까지 판매할까요?</h2>
                <div class="sl-chips sl-chips-left">
                  <button v-for="preset in saleEndPresets" :key="preset.key" type="button" class="sl-chip" :disabled="presetDisabled(preset)"
                          :aria-pressed="form.saleEndPreset === preset.key" @click="form.saleEndPreset = preset.key">{{ preset.label }}</button>
                </div>
                <div v-if="form.saleEndPreset === 'custom'" class="sl-custom-end">
                  <label>마감 날짜<input v-model="form.saleEndsDate" type="date" :min="today" :max="form.usageStartDate || undefined"></label>
                  <label>시<select v-model="form.saleEndsHour"><option v-for="hour in hourOptions" :key="hour.value" :value="hour.value">{{ hour.label }}</option></select></label>
                  <label>분<select v-model="form.saleEndsMinute"><option v-for="minute in minuteOptions" :key="minute" :value="minute">{{ minute }}분</option></select></label>
                </div>
                <div v-if="usageStart && usageEnd && saleEnds" class="sl-timeline">
                  <div class="sl-timeline-line" aria-hidden="true"><i class="sl-dot-sale"></i><span class="sl-gap"></span><i></i><span class="sl-use"></span><i></i></div>
                  <div class="sl-timeline-labels">
                    <div class="sl-tl-sale"><small>판매 마감</small><b>{{ dayText(saleEnds.date) }}</b><span>{{ timeText(saleEnds) }}</span></div>
                    <div><small>{{ validity ? '유효기간 시작' : '이용 시작' }}</small><b>{{ dayText(usageStart.date) }}</b><span>{{ validity ? '하루 종일' : timeText(usageStart) }}</span></div>
                    <div><small>{{ validity ? '유효기간 끝' : '이용 종료' }}</small><b>{{ dayText(usageEnd.date) }}</b><span>{{ validity ? '하루 종일' : timeText(usageEnd) }}</span></div>
                  </div>
                </div>
              </section>

              <section class="sl-section">
                <h2>장소가 어디인가요? <small>선택</small></h2>
                <p v-if="suggestStatus === 'loading' && !form.location" class="sl-suggest" role="status"><CourseIcon name="sparkle" :size="16" />상품명으로 장소를 찾고 있어요…</p>
                <p v-else-if="form.location?.suggested" class="sl-suggest">
                  <CourseIcon name="sparkle" :size="16" />{{ form.location.suggested === 'AI' ? 'AI가 상품명을 보고 찾은 장소예요.' : '상품명으로 찾은 장소예요.' }} 맞지 않으면 지우고 다시 찾아 주세요.
                </p>
                <p v-else-if="suggestStatus === 'none' && !form.location" class="sl-hint">상품명으로는 장소를 찾지 못했어요. 장소 이름이나 주소로 찾아 주세요.</p>
                <div v-if="form.location" class="sl-place" :class="{ 'sl-place-suggested': form.location.suggested }">
                  <span class="sl-place-icon"><CourseIcon name="pin" :size="20" /></span>
                  <div><b>{{ form.location.name }}</b><small>{{ form.location.address }}</small></div>
                  <button type="button" class="sl-link" @click="form.location = null; suggestStatus = ''">지우기</button>
                </div>
                <template v-else>
                  <div class="sl-search">
                    <span class="sl-input sl-input-icon"><CourseIcon name="search" :size="18" />
                      <input :value="placeQuery" maxlength="100" aria-label="장소 이름이나 주소" placeholder="장소 이름이나 주소" @input="placeQuery = $event.target.value" @keydown.enter.prevent="!$event.isComposing && searchPlaces()"></span>
                    <button type="button" class="sl-btn sl-btn-soft" :disabled="placeStatus === 'searching' || !placeQuery.trim()" @click="searchPlaces">{{ placeStatus === 'searching' ? '찾는 중…' : '장소 찾기' }}</button>
                  </div>
                  <ul v-if="places.length" class="sl-places">
                    <li v-for="place in places" :key="`${place.name}-${place.address}`">
                      <button type="button" @click="choosePlace(place)"><CourseIcon name="pin" :size="16" /><b>{{ place.name }}</b><small>{{ place.address }}</small></button>
                    </li>
                  </ul>
                  <p v-if="placeStatus && placeStatus !== 'searching'" class="sl-hint" role="status">{{ placeStatus }}</p>
                </template>
                <p class="sl-ai-hint"><CourseIcon name="sparkle" :size="16" />장소를 선택하면 AI 코스 추천에도 매물이 나와요.</p>
              </section>
            </template>

            <!-- 3단계: 전달 방식 -->
            <template v-else>
              <section class="sl-section">
                <h2>구매자에게 전달하는 방법</h2>
                <div class="sl-deliveries" role="radiogroup" aria-label="전달 방식">
                  <div v-for="(info, method) in deliveries" :key="method" class="sl-delivery" :class="{ 'sl-delivery-on': form.deliveryMethod === method, 'sl-delivery-wide': method === 'ELECTRONIC_AUTO' }">
                    <button type="button" role="radio" :aria-checked="form.deliveryMethod === method" @click="chooseDelivery(method)">
                      <span class="sl-delivery-icon"><CourseIcon :name="info.icon" :size="22" /></span>
                      <span><b>{{ info.label }}</b><small>{{ info.note }}</small></span>
                      <em v-if="method === 'ELECTRONIC_AUTO'" class="sl-badge">판매자가 할 일 없음</em>
                    </button>
                    <div v-if="method === 'ELECTRONIC_AUTO' && requiresTicket" class="sl-upload">
                      <span class="sl-upload-label">전자티켓 파일 <b>(필수)</b></span>
                      <label class="sl-drop" :class="{ 'sl-drop-filled': ticketFile }">
                        <span class="sl-file-icon"><CourseIcon name="file" :size="22" /></span>
                        <span v-if="ticketFile"><b>{{ ticketFile.file.name }}</b><small>{{ fileSize(ticketFile.file.size) }}, 첨부 완료</small></span>
                        <span v-else><b>파일을 골라 주세요</b><small>예약확인서나 전자티켓</small></span>
                        <u>{{ ticketFile ? '바꾸기' : '파일 고르기' }}</u>
                        <input ref="ticketInput" type="file" class="sl-file-input" accept=".pdf,.jpg,.jpeg,.png,application/pdf,image/jpeg,image/png"
                               aria-describedby="sl-ticket-help" :aria-invalid="Boolean(ticketError)" @change="selectTicket">
                      </label>
                      <p id="sl-ticket-help" class="sl-upload-help"><CourseIcon name="lock" :size="16" /><span>PDF, JPG, PNG를 최대 5MB까지 첨부할 수 있어요.<br>결제 승인 후 해당 구매자에게만 제공돼요.</span></p>
                      <p v-if="ticketError" class="sl-error" role="alert">{{ ticketError }}</p>
                    </div>
                  </div>
                </div>
              </section>
              <section class="sl-section">
                <h2>등록 전에 확인해 주세요</h2>
                <dl class="sl-review">
                  <div><dt>상품</dt><dd>{{ form.title.trim() }}</dd><button type="button" class="sl-link" @click="goTo(1)">수정</button></div>
                  <div><dt>판매가</dt><dd>{{ won.format(form.price) }}원{{ discount !== null ? ` (${discount}% 할인)` : '' }}</dd><button type="button" class="sl-link" @click="goTo(1)">수정</button></div>
                  <div><dt>이용 일정</dt><dd>{{ scheduleText }}</dd><button type="button" class="sl-link" @click="goTo(2)">수정</button></div>
                  <div><dt>판매 마감</dt><dd>{{ dayText(saleEnds.date) }} {{ timeText(saleEnds) }}</dd><button type="button" class="sl-link" @click="goTo(2)">수정</button></div>
                  <div><dt>이용 장소</dt><dd>{{ form.location?.address ?? '정하지 않음' }}</dd><button type="button" class="sl-link" @click="goTo(2)">수정</button></div>
                  <div><dt>유형과 인원</dt><dd>{{ typeInfo?.label }}, {{ form.capacity }}명</dd><button type="button" class="sl-link" @click="goTo(1)">수정</button></div>
                </dl>
              </section>
            </template>

            <p v-if="feedback" class="sl-error sl-feedback" role="alert">{{ feedback }}</p>
            <footer class="sl-foot">
              <button v-if="step > 1" type="button" class="sl-btn sl-btn-outline" @click="goTo(step - 1)">이전</button>
              <span v-else></span>
              <button type="submit" class="sl-btn sl-btn-primary" :disabled="saving || (step === 3 && Boolean(ticketError))">
                <template v-if="step < 3">다음<CourseIcon name="arrow" :size="18" /></template>
                <template v-else>{{ saving ? '등록 중…' : `${form.price ? `${won.format(form.price)}원에 ` : ''}매물 등록` }}</template>
              </button>
            </footer>
          </fieldset>
        </form>

        <!-- 구매자가 볼 티켓 미리보기 -->
        <aside class="sl-preview" aria-label="구매자에게 보이는 모습 미리보기">
          <div class="sl-preview-head"><b>구매자에게 이렇게 보여요</b><span>{{ step }} / 3</span></div>
          <div class="sl-progress" aria-hidden="true"><i :style="{ width: `${(step / 3) * 100}%` }"></i></div>
          <article class="sl-ticket">
            <div class="sl-ticket-art"><CourseArt :scene="typeInfo?.scene ?? 'route'" /></div>
            <div class="sl-ticket-body">
              <small>{{ typeInfo?.label ?? '상품 유형' }}</small>
              <h3 :class="{ 'sl-empty-text': !form.title.trim() }">{{ form.title.trim() || '상품명' }}</h3>
              <ul class="sl-ticket-rows">
                <li v-if="areaText"><CourseIcon name="pin" :size="16" />{{ areaText }}</li>
                <li v-if="usageText"><CourseIcon name="calendar" :size="16" />{{ usageText }}</li>
                <li><CourseIcon name="people" :size="16" />{{ form.capacity }}명</li>
                <li v-if="form.deliveryMethod"><CourseIcon name="ticket" :size="16" />{{ deliveries[form.deliveryMethod]?.label }}</li>
                <!-- 아직 안 적은 칸은 줄 하나로 알린다 -->
                <li v-if="!areaText || !usageText || !form.deliveryMethod" class="sl-row-hint">입력하면 채워져요 · {{ [!areaText && '장소', !usageText && '이용 날짜', !form.deliveryMethod && '전달 방식'].filter(Boolean).join(', ') }}</li>
              </ul>
            </div>
            <div class="sl-ticket-price">
              <p v-if="discount !== null"><del>{{ won.format(form.originalPrice) }}원</del><b>{{ discount }}% 할인</b></p>
              <strong :class="{ 'sl-empty-text': !form.price }">{{ form.price ? `${won.format(form.price)}원` : '0원' }}</strong>
              <span v-if="saleEndText" class="sl-sale-end">{{ saleEndText }}</span>
            </div>
          </article>
          <p v-if="previewNote" class="sl-preview-note">{{ previewNote }}</p>
        </aside>
      </div>
    </template>
  </main>
</template>
