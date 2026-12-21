<script setup>
import { computed, ref } from 'vue';
import LocationPicker from './LocationPicker.vue';
import { discountPercent } from './productPrice.js';
import { sessionPost } from './security.js';

const form = ref({ type: '', deliveryMethod: '', scheduleMode: 'fixed', location: null });
const requiresTicket = computed(() => form.value.deliveryMethod === 'ELECTRONIC_AUTO');
const discount = computed(() => discountPercent(form.value.originalPrice, form.value.price));

const saving = ref(false);
const registered = ref(false);
const feedback = ref('');
const ticketInput = ref(null);
const ticketFile = ref(null);
const ticketError = ref('');
const maxTicketSize = 5 * 1024 * 1024;
const ticketTypes = new Map([
  ['pdf', 'application/pdf'],
  ['jpg', 'image/jpeg'],
  ['jpeg', 'image/jpeg'],
  ['png', 'image/png'],
]);
const hours = Array.from({ length: 24 }, (_, index) => String(index).padStart(2, '0'));
const minutes = Array.from({ length: 60 }, (_, index) => String(index).padStart(2, '0'));
const schedules = [
  { key: 'usageStart', label: '이용 시작' },
  { key: 'usageEnd', label: '이용 종료' },
  { key: 'saleEnds', label: '판매 마감' },
];

function dateTime(key) {
  const values = form.value;
  return `${values[key + 'Date']}T${values[key + 'Hour']}:${values[key + 'Minute']}:00+09:00`;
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

async function submitListing() {
  if (saving.value || ticketError.value) return;
  const values = form.value;
  if (!values.deliveryMethod) {
    feedback.value = '전달 방식을 선택해 주세요.';
    return;
  }
  if (requiresTicket.value && !ticketFile.value) {
    feedback.value = '전자티켓 자동 전달을 선택했다면 전자티켓을 첨부해 주세요.';
    return;
  }
  const validity = values.scheduleMode === 'validity';
  const title = values.title.trim();
  const usageStartAt = validity ? `${values.usageStartDate}T00:00:00+09:00` : dateTime('usageStart');
  const usageEndAt = validity ? `${values.usageEndDate}T23:59:59+09:00` : dateTime('usageEnd');
  const saleEndsAt = dateTime('saleEnds');

  if (!title) {
    feedback.value = '상품명을 입력해 주세요.';
    return;
  }
  if (Date.parse(usageEndAt) <= Date.parse(usageStartAt)) {
    feedback.value = '이용 종료 시각은 시작 시각보다 늦어야 해요.';
    return;
  }
  if (Date.parse(saleEndsAt) <= Date.now() || Date.parse(saleEndsAt) > Date.parse(usageStartAt)) {
    feedback.value = '판매 마감은 현재 이후, 이용 시작 시각까지로 설정해 주세요.';
    return;
  }

  saving.value = true;
  feedback.value = '';
  try {
    const product = JSON.stringify({
      title,
      type: values.type,
      deliveryMethod: values.deliveryMethod,
      price: values.price,
      originalPrice: values.originalPrice || null,
      capacity: values.capacity,
      usageStartAt,
      usageEndAt,
      saleEndsAt,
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
</script>

<template>
  <main class="container sell-page">
    <section class="intro">
      <h1>판매하기</h1>
      <p>양도할 여행 상품의 이용 일정과 판매 조건을 입력해 주세요.</p>
    </section>

    <section v-if="registered" class="message">
      <p role="status">매물이 등록됐어요.</p>
      <a href="#/">양도 상품 목록 보기</a>
    </section>

    <form v-else class="sell-form" @submit.prevent="submitListing">
      <fieldset :disabled="saving">
        <legend>상품 정보</legend>
        <div class="sell-fields">
          <label class="sell-wide">상품명<input v-model="form.title" required maxlength="150"></label>
          <label>상품 유형
            <select v-model="form.type" required>
              <option disabled value="">선택해 주세요</option>
              <option value="STAY">숙박권</option>
              <option value="EXPERIENCE">체험권</option>
              <option value="TICKET">입장권·이용권</option>
            </select>
          </label>
          <label>양도 판매가 (원)<input v-model="form.price" type="number" required min="1" max="2147483647"></label>
          <label>기존 구매가 (선택, 원)<input v-model="form.originalPrice" type="number" min="1" max="2147483647"></label>
          <output v-if="discount !== null" class="sell-wide sell-discount">{{ discount }}% 할인</output>
          <label>이용 가능 인원<input v-model="form.capacity" type="number" required min="1" max="2147483647"></label>
        </div>
      </fieldset>

      <fieldset :disabled="saving">
        <legend>이용 장소 (선택)</legend>
        <p>장소를 선택하면 AI 코스 추천에도 매물이 나와요.</p>
        <LocationPicker v-model="form.location" />
      </fieldset>

      <fieldset :disabled="saving">
        <legend>이용 일정</legend>
        <p>시각은 한국 시간 기준이에요.</p>
        <div class="sell-fields">
          <label class="sell-wide">이용 방식
            <select v-model="form.scheduleMode">
              <option value="fixed">지정 시간에 이용</option>
              <option value="validity">유효기간 내 이용</option>
            </select>
          </label>
          <div v-for="schedule in schedules" :key="schedule.key" class="sell-wide schedule-row">
            <label>{{ form.scheduleMode === 'validity' && schedule.key !== 'saleEnds'
              ? (schedule.key === 'usageStart' ? '유효기간 시작일' : '유효기간 마지막 날')
              : schedule.label + ' 날짜' }}
              <input v-model="form[schedule.key + 'Date']" type="date" required
                     :min="schedule.key === 'usageEnd' ? form.usageStartDate : undefined"
                     :max="schedule.key === 'saleEnds' ? form.usageStartDate : undefined">
            </label>
            <div v-if="form.scheduleMode === 'fixed' || schedule.key === 'saleEnds'" class="schedule-time">
              <label>{{ schedule.label }} 시
                <select v-model="form[schedule.key + 'Hour']" required>
                  <option disabled :value="undefined">시 선택</option>
                  <option v-for="hour in hours" :key="hour" :value="hour">{{ hour }}시</option>
                </select>
              </label>
              <label>{{ schedule.label }} 분
                <select v-model="form[schedule.key + 'Minute']" required>
                  <option disabled :value="undefined">분 선택</option>
                  <option v-for="minute in minutes" :key="minute" :value="minute">{{ minute }}분</option>
                </select>
              </label>
            </div>
          </div>
          <p v-if="form.scheduleMode === 'validity'" class="sell-wide">
            현재 판매 마감은 유효기간이 시작되기 전까지 설정할 수 있어요.
          </p>
        </div>
      </fieldset>

      <fieldset :disabled="saving">
        <legend>전달 방식</legend>
        <div class="sell-fields">
          <label class="sell-wide">구매자에게 전달하는 방법
            <select v-model="form.deliveryMethod" required @change="clearTicket">
              <option value="" disabled>전달 방식을 선택해 주세요</option>
              <option value="ELECTRONIC_AUTO">전자티켓 자동 전달</option>
              <option value="INSTRUCTIONS">예약번호·이용 안내</option>
              <option value="PHYSICAL">실물 전달</option>
            </select>
          </label>
          <div v-if="requiresTicket" class="sell-wide">
            <p id="ticket-upload-help">PDF, JPG, PNG를 최대 5MB까지 첨부할 수 있어요. 결제 승인 후 해당 구매자에게만 제공돼요.</p>
            <label for="listing-ticket">전자티켓 파일 (필수)</label>
            <input id="listing-ticket" ref="ticketInput" type="file" accept=".pdf,.jpg,.jpeg,.png,application/pdf,image/jpeg,image/png" required
                   aria-describedby="ticket-upload-help" :aria-invalid="Boolean(ticketError)" @change="selectTicket">
            <button v-if="ticketFile" type="button" @click="clearTicket">첨부 취소</button>
            <p v-if="ticketError" role="alert">{{ ticketError }}</p>
          </div>
          <p v-else-if="form.deliveryMethod === 'INSTRUCTIONS'" class="sell-wide">
            결제 후 내 거래에서 구매자에게 예약번호와 이용 안내를 전달해 주세요.
          </p>
          <p v-else-if="form.deliveryMethod === 'PHYSICAL'" class="sell-wide">
            결제 후 내 거래에서 직거래 또는 배송 안내를 등록해 주세요.
          </p>
        </div>
      </fieldset>

      <p v-if="feedback" role="alert">{{ feedback }}</p>
      <button :disabled="saving || Boolean(ticketError)" type="submit">{{ saving ? '등록 중…' : '매물 등록' }}</button>
    </form>
  </main>
</template>
