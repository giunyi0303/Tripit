<script setup>
import { computed, reactive, ref } from 'vue';
import { discountPercent } from './productPrice.js';
import { sessionRequest } from './security.js';
import CourseIcon from './CourseIcon.vue';

const props = defineProps({ listing: { type: Object, required: true }, listingId: { type: String, required: true } });
const emit = defineEmits(['saved', 'cancel']);
const times = [
  { key: 'usageStartAt', label: '이용 시작' },
  { key: 'usageEndAt', label: '이용 종료' },
  { key: 'saleEndsAt', label: '판매 마감' },
];
const hours = Array.from({ length: 24 }, (_, i) => ({ value: String(i).padStart(2, '0'), label: `${i < 12 ? '오전' : '오후'} ${i % 12 || 12}시` }));
const minutes = Array.from({ length: 60 }, (_, i) => String(i).padStart(2, '0'));
const koreanTime = new Intl.DateTimeFormat('en-CA', {
  timeZone: 'Asia/Seoul', year: 'numeric', month: '2-digit', day: '2-digit',
  hour: '2-digit', minute: '2-digit', hourCycle: 'h23',
});

function schedule(value) {
  const input = new Date(value ?? '');
  if (Number.isNaN(input.getTime())) return { date: '', hour: '', minute: '' };
  const parts = Object.fromEntries(koreanTime.formatToParts(input).map(({ type, value }) => [type, value]));
  return { date: `${parts.year}-${parts.month}-${parts.day}`, hour: parts.hour, minute: parts.minute };
}

const originalTimes = Object.fromEntries(times.map(({ key }) => [key, schedule(props.listing[key])]));
const draft = reactive({
  title: props.listing.title,
  price: props.listing.price,
  originalPrice: props.listing.originalPrice ?? '',
  capacity: props.listing.capacity,
  times: Object.fromEntries(times.map(({ key }) => [key, { ...originalTimes[key] }])),
});
const saving = ref(false);
const error = ref('');

const discount = computed(() => discountPercent(draft.originalPrice, draft.price));
const saved = computed(() => (discount.value !== null ? draft.originalPrice - draft.price : 0));
const won = new Intl.NumberFormat('ko-KR');

// 금액 입력: 숫자만 남기고 쉼표를 찍어 보여 준다
const moneyText = value => (value === '' || value == null ? '' : won.format(value));
function setMoney(key, event) {
  const digits = event.target.value.replace(/[^0-9]/g, '').slice(0, 10);
  draft[key] = digits ? Math.min(Number(digits), 2147483647) : '';
  event.target.value = moneyText(draft[key]);
}
function changeCapacity(delta) {
  draft.capacity = Math.min(99, Math.max(1, Number(draft.capacity || 1) + delta));
}

function requestTime(key) {
  const { date, hour, minute } = draft.times[key];
  const original = originalTimes[key];
  if (date === original.date && hour === original.hour && minute === original.minute) {
    return props.listing[key];
  }
  return `${date}T${hour}:${minute}:00+09:00`;
}

async function save() {
  if (saving.value) return;
  const title = draft.title.trim();
  if (!title) {
    error.value = '상품명을 입력해 주세요.';
    return;
  }

  saving.value = true;
  error.value = '';
  try {
    const response = await sessionRequest(`/api/me/products/${props.listingId}`, {
      method: 'PATCH',
      headers: { 'Content-Type': 'application/json' },
      body: JSON.stringify({
        title,
        price: draft.price,
        originalPrice: draft.originalPrice === '' ? null : draft.originalPrice,
        capacity: draft.capacity,
        usageStartAt: requestTime('usageStartAt'),
        usageEndAt: requestTime('usageEndAt'),
        saleEndsAt: requestTime('saleEndsAt'),
      }),
    });

    if (response.status === 204) emit('saved');
    else if (response.status === 400) error.value = '가격, 인원, 이용 일정과 판매 마감을 확인해 주세요.';
    else if (response.status === 404) error.value = '판매가 마감됐거나 수정할 수 없는 매물이에요.';
    else if (response.status === 401 || response.status === 403) error.value = '로그인 상태를 확인해 주세요.';
    else error.value = '변경 내용을 저장하지 못했어요. 다시 시도해 주세요.';
  } catch {
    error.value = '서버에 연결하지 못했어요. 다시 시도해 주세요.';
  } finally {
    saving.value = false;
  }
}
</script>

<template>
  <section class="mp-card" aria-labelledby="listing-edit-title">
    <h2 id="listing-edit-title">매물 수정</h2>
    <form class="mp-edit" @submit.prevent="save">
      <fieldset :disabled="saving">
        <label class="mp-field">상품명
          <span class="mp-input">
            <input :value="draft.title" maxlength="150" required autocomplete="off" @input="draft.title = $event.target.value">
            <small>{{ draft.title.length }} / 150</small>
          </span>
        </label>

        <div class="mp-price-box">
          <div class="mp-price-row">
            <label class="mp-field">기존 구매가 (선택)
              <span class="mp-input"><input inputmode="numeric" autocomplete="off" :value="moneyText(draft.originalPrice)" placeholder="0" @input="setMoney('originalPrice', $event)"><small>원</small></span>
            </label>
            <i aria-hidden="true"><CourseIcon name="arrow" :size="18" /></i>
            <label class="mp-field">양도 판매가
              <span class="mp-input mp-input-strong"><input inputmode="numeric" autocomplete="off" :value="moneyText(draft.price)" placeholder="0" required @input="setMoney('price', $event)"><small>원</small></span>
            </label>
          </div>
          <p class="mp-saving">
            <template v-if="saved">{{ discount }}% 할인 · 구매자가 <b>{{ won.format(saved) }}원</b>을 아껴요</template>
            <template v-else>기존 구매가를 적으면 할인율이 보여요</template>
          </p>
        </div>

        <div class="mp-capacity">
          <span><b>이용 가능 인원</b><small>한 번에 이용할 수 있는 최대 인원이에요.</small></span>
          <div class="mp-stepper" role="group" aria-label="이용 가능 인원">
            <button type="button" aria-label="한 명 줄이기" :disabled="draft.capacity <= 1" @click="changeCapacity(-1)"><CourseIcon name="minus" :size="18" /></button>
            <output aria-live="polite">{{ draft.capacity }}명</output>
            <button type="button" aria-label="한 명 늘리기" :disabled="draft.capacity >= 99" @click="changeCapacity(1)"><CourseIcon name="plus" :size="18" /></button>
          </div>
        </div>

        <div class="mp-times">
          <p class="mp-hint">시각은 한국 시간 기준이에요.</p>
          <div v-for="{ key, label } in times" :key="key" class="mp-time-row">
            <b>{{ label }}</b>
            <input v-model="draft.times[key].date" class="mp-select" type="date" :aria-label="label + ' 날짜'" required>
            <select v-model="draft.times[key].hour" class="mp-select" :aria-label="label + ' 시'" required>
              <option disabled value="">시 선택</option>
              <option v-for="hour in hours" :key="hour.value" :value="hour.value">{{ hour.label }}</option>
            </select>
            <select v-model="draft.times[key].minute" class="mp-select" :aria-label="label + ' 분'" required>
              <option disabled value="">분 선택</option>
              <option v-for="minute in minutes" :key="minute" :value="minute">{{ minute }}분</option>
            </select>
          </div>
        </div>
      </fieldset>
      <p v-if="error" class="mp-error" role="alert">{{ error }}</p>
      <div class="mp-actions">
        <button type="button" class="mp-text-btn" :disabled="saving" @click="emit('cancel')">취소</button>
        <button type="submit" class="mp-btn mp-btn-primary" :disabled="saving">{{ saving ? '저장 중…' : '저장' }}</button>
      </div>
    </form>
  </section>
</template>
