<script setup>
import { computed, reactive, ref } from 'vue';
import { discountPercent } from './productPrice.js';
import { sessionRequest } from './security.js';

const props = defineProps({ listing: { type: Object, required: true }, listingId: { type: String, required: true } });
const emit = defineEmits(['saved', 'cancel']);
const times = [
  { key: 'usageStartAt', label: '이용 시작' },
  { key: 'usageEndAt', label: '이용 종료' },
  { key: 'saleEndsAt', label: '판매 마감' },
];
const hours = Array.from({ length: 24 }, (_, i) => String(i).padStart(2, '0'));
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
    const response = await sessionRequest(`/api/me/listings/${props.listingId}`, {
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
  <section class="profile-card" aria-labelledby="listing-edit-title">
    <h2 id="listing-edit-title">매물 수정</h2>
    <form class="sell-form listing-edit-form" @submit.prevent="save">
      <fieldset :disabled="saving">
        <div class="sell-fields">
          <label class="sell-wide">상품명<input v-model="draft.title" maxlength="150" required></label>
          <label>양도 판매가 (원)<input v-model="draft.price" type="number" min="1" max="2147483647" required></label>
          <label>기존 구매가 (선택, 원)<input v-model="draft.originalPrice" type="number" min="1" max="2147483647"></label>
          <output v-if="discount !== null" class="sell-wide sell-discount">{{ discount }}% 할인</output>
          <label>이용 가능 인원<input v-model="draft.capacity" type="number" min="1" max="2147483647" required></label>
          <p class="sell-wide">시각은 한국 시간 기준이에요.</p>
          <div v-for="{ key, label } in times" :key="key" class="sell-wide schedule-row">
            <label>{{ label }} 날짜<input v-model="draft.times[key].date" type="date" required></label>
            <div class="schedule-time">
              <label>{{ label }} 시
                <select v-model="draft.times[key].hour" :aria-label="label + ' 시'" required>
                  <option disabled value="">시 선택</option>
                  <option v-for="hour in hours" :key="hour" :value="hour">{{ hour }}시</option>
                </select>
              </label>
              <label>{{ label }} 분
                <select v-model="draft.times[key].minute" :aria-label="label + ' 분'" required>
                  <option disabled value="">분 선택</option>
                  <option v-for="minute in minutes" :key="minute" :value="minute">{{ minute }}분</option>
                </select>
              </label>
            </div>
          </div>
        </div>
      </fieldset>
      <p v-if="error" class="signup-error" role="alert">{{ error }}</p>
      <div class="profile-actions">
        <button type="submit" :disabled="saving">{{ saving ? '저장 중…' : '저장' }}</button>
        <button type="button" class="profile-secondary" :disabled="saving" @click="emit('cancel')">취소</button>
      </div>
    </form>
  </section>
</template>
