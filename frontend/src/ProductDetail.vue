<script setup>
import { computed, onMounted, onUnmounted, ref } from 'vue';
import { discountPercent } from './productPrice.js';
import { isTourPhoto, tourPhotoCredit } from './photoCredit.js';
import { sessionPost } from './security.js';
import { kstParts, remaining, statusLabels, timeText } from './myListing.js';
import CourseArt from './CourseArt.vue';
import CourseIcon from './CourseIcon.vue';

const props = defineProps({
  productId: { type: String, required: true },
  signedIn: Boolean,
  checkingSession: Boolean,
  myMemberId: { type: Number, default: null },
});

const emit = defineEmits(['chat-opened', 'purchase-notice', 'profile-opened']);
const product = ref(null);
// 내가 올린 상품이면 구매 요청·채팅 대신 관리 버튼을 보인다
const isMine = computed(() => props.myMemberId != null && product.value?.sellerId === props.myMemberId);
const openingChat = ref(false);
const chatError = ref('');
const submittingPurchase = ref(false);
const purchaseError = ref('');
let purchaseRequest;
let chatRequest;
const status = ref('loading');
const imageFailed = ref(false);
let request;

const typeLabels = { STAY: '숙박권', EXPERIENCE: '체험권', TICKET: '이용권' };
const deliveryMethods = {
  ELECTRONIC_AUTO: {
    label: '전자티켓 자동 전달',
    short: '결제하면 바로 받아요',
    description: '결제가 승인되면 내 거래 → 구매에서 전자티켓을 바로 받을 수 있어요.',
  },
  INSTRUCTIONS: {
    label: '예약번호·이용 안내',
    short: '결제 후 판매자가 안내해요',
    description: '결제 후 판매자가 예약번호와 이용 방법을 보내면 내 거래 → 구매에서 확인할 수 있어요.',
  },
  PHYSICAL: {
    label: '실물 전달',
    short: '직거래나 택배로 받아요',
    description: '결제 후 판매자가 직거래 또는 배송 방법을 안내해요.',
  },
  MANUAL: {
    label: '수동 양도',
    short: '결제 후 판매자가 안내해요',
    description: '결제 후 판매자가 양도 방법을 안내해요.',
  },
};
const deliveryMethod = computed(() => {
  const method = product.value?.deliveryMethod;
  return deliveryMethods[method === 'PDF_AUTO' ? 'ELECTRONIC_AUTO' : method] ?? deliveryMethods.MANUAL;
});
const won = new Intl.NumberFormat('ko-KR');
const koreanTime = new Intl.DateTimeFormat('ko-KR', {
  timeZone: 'Asia/Seoul',
  dateStyle: 'medium',
  timeStyle: 'short',
});
const start = computed(() => kstParts(product.value?.usageStartAt));
const end = computed(() => kstParts(product.value?.usageEndAt));
const dayText = t => `${t.month}월 ${t.day}일(${t.weekday})`;
// "2027년 1월 2일(토)", 며칠이면 "2027년 1월 2일(토) ~ 3일(일)"
const usageDates = computed(() => {
  const first = start.value;
  if (!first) return '이용일 미정';
  const last = end.value;
  const head = `${first.ymd.slice(0, 4)}년 ${dayText(first)}`;
  if (!last || last.ymd <= first.ymd) return head;
  const sameYear = last.ymd.slice(0, 4) === first.ymd.slice(0, 4);
  const tail = `${sameYear ? '' : `${last.ymd.slice(0, 4)}년 `}${sameYear && last.month === first.month ? '' : `${last.month}월 `}${last.day}일(${last.weekday})`;
  return `${head} ~ ${tail}`;
});
// 이용 시작부터 종료까지 걸리는 시간. 하루 안이면 "2시간", 날짜가 넘어가면 "1박 2일"
const duration = computed(() => {
  const first = start.value;
  const last = end.value;
  if (!first || !last) return '';
  const days = Math.round((Date.parse(`${last.ymd}T00:00:00Z`) - Date.parse(`${first.ymd}T00:00:00Z`)) / 86400000);
  if (days > 0) return `${days}박 ${days + 1}일`;
  const minutes = (last.hour * 60 + last.minute) - (first.hour * 60 + first.minute);
  if (minutes <= 0) return '';
  const hours = Math.floor(minutes / 60);
  const rest = minutes % 60;
  return [hours && `${hours}시간`, rest && `${rest}분`].filter(Boolean).join(' ');
});
const left = computed(() => (product.value ? remaining({ status: product.value.status, saleEndsAt: product.value.saleEndsAt }) : { text: '', hot: false }));
// 구매 과정 4단계. 마지막 단계의 설명은 전달 방식에 따라 다르다
const steps = computed(() => [
  { icon: 'send', title: '구매 요청', note: '판매자에게 보내요' },
  { icon: 'check', title: '판매자 수락', note: '수락하면 알려 드려요' },
  { icon: 'wallet', title: '결제', note: '24시간 안에 결제해요' },
  { icon: 'ticket', title: '상품 전달', note: deliveryMethod.value.short },
]);
// 판매자의 거래 등급은 공개 프로필에서 가져온다. 못 가져오면 안내 문구만 보인다
const rankNames = ['새싹 거래자', '성장하는 거래자', '믿음직한 거래자', '든든한 거래자'];
const sellerStats = ref('');
async function loadSellerStats(sellerId) {
  sellerStats.value = '';
  if (!sellerId) return;
  try {
    const response = await fetch(`/api/members/${sellerId}/profile`, { cache: 'no-store', signal: request?.signal });
    if (!response.ok) return;
    const profile = await response.json();
    const score = profile.tradeScore || 0;
    const rank = rankNames[score >= 30 ? 3 : score >= 10 ? 2 : score >= 3 ? 1 : 0];
    sellerStats.value = `판매 완료 ${profile.completedSales ?? 0}건 · ${rank}`;
  } catch {
    // 등급은 보조 정보라 못 가져와도 상세는 그대로 보인다
  }
}
const discount = computed(() => discountPercent(product.value?.originalPrice, product.value?.price));
const typeLabel = computed(() => typeLabels[product.value?.type] ?? product.value?.type);

function formatTime(value) {
  const time = Date.parse(value);
  return Number.isNaN(time) ? '미정' : koreanTime.format(time);
}

async function loadProduct() {
  request?.abort();
  const controller = new AbortController();
  request = controller;
  status.value = 'loading';
  imageFailed.value = false;

  try {
    const response = await fetch(`/api/products/${props.productId}`, {
      signal: controller.signal,
      cache: 'no-store',
    });
    if (response.status === 404) {
      status.value = 'missing';
      return;
    }
    if (!response.ok) throw new Error('Product detail request failed');
    const data = await response.json();
    if (!controller.signal.aborted) {
      product.value = data;
      status.value = 'ready';
      void loadSellerStats(data.sellerId);
    }
  } catch {
    if (!controller.signal.aborted) status.value = 'error';
  }
}

function goToLogin() {
  window.location.hash = `#/login?product=${props.productId}`;
}

async function requestPurchase() {
  if (submittingPurchase.value || props.checkingSession) return;
  if (!props.signedIn) {
    goToLogin();
    return;
  }

  submittingPurchase.value = true;
  purchaseError.value = '';
  const controller = new AbortController();
  purchaseRequest = controller;

  try {
    const response = await sessionPost(`/api/products/${props.productId}/purchase-requests`, {
      signal: controller.signal,
    });
    if (controller.signal.aborted) return;
    if (response.status === 401) {
      goToLogin();
      return;
    }

    const errors = {
      400: '본인이 등록한 상품에는 구매를 요청할 수 없어요.',
      403: '구매를 요청할 수 있는 계정인지 확인해 주세요.',
      404: '상품을 찾을 수 없어요.',
      409: '판매가 마감됐거나 지금은 구매를 요청할 수 없는 상품이에요.',
    };
    if (errors[response.status]) {
      purchaseError.value = errors[response.status];
      return;
    }
    if (!response.ok) throw new Error('Purchase request failed');

    const result = await response.json();
    if (controller.signal.aborted) return;
    if (result.status === 'SOLD_TO_OTHER') {
      purchaseError.value = '이미 다른 구매자에게 판매된 상품이에요.';
      return;
    }
    emit('purchase-notice', result.status === 'REQUESTED'
      ? '구매 요청이 접수됐어요.'
      : '이미 접수된 구매 요청이 있어요.');
  } catch {
    if (!controller.signal.aborted) purchaseError.value = '구매 요청을 보내지 못했어요. 다시 시도해 주세요.';
  } finally {
    if (purchaseRequest === controller) {
      submittingPurchase.value = false;
      purchaseRequest = undefined;
    }
  }
}

async function openChat() {
  if (openingChat.value) return;
  if (!props.signedIn) {
    goToLogin();
    return;
  }

  openingChat.value = true;
  chatError.value = '';
  const controller = new AbortController();
  chatRequest = controller;
  try {
    const response = await sessionPost(`/api/products/${props.productId}/chat-room`, {
      signal: controller.signal,
    });
    if (controller.signal.aborted) return;
    if (response.status === 401) {
      goToLogin();
      return;
    }
    if (response.status === 400) {
      chatError.value = '본인이 등록한 상품에서는 채팅을 시작할 수 없어요.';
      return;
    }
    if (response.status === 404) {
      chatError.value = '지금은 이 상품의 판매자와 채팅을 시작할 수 없어요.';
      return;
    }
    if (!response.ok) throw new Error('Chat room request failed');

    const { roomId } = await response.json();
    if (!Number.isSafeInteger(roomId) || roomId < 1) throw new Error('Invalid room ID');
    if (!controller.signal.aborted) {
      emit('chat-opened', {
        id: String(roomId),
        productId: props.productId,
        title: product.value.title,
        sellerId: product.value.sellerId,
        sellerNickname: product.value.sellerNickname,
      });
    }
  } catch {
    if (!controller.signal.aborted) chatError.value = '채팅방을 열지 못했어요. 다시 시도해 주세요.';
  } finally {
    if (chatRequest === controller) {
      openingChat.value = false;
      chatRequest = undefined;
    }
  }
}

onMounted(loadProduct);
onUnmounted(() => {
  request?.abort();
  chatRequest?.abort();
  purchaseRequest?.abort();
});
</script>

<template>
  <main class="container pd">
    <a href="#/" class="pd-back"><CourseIcon name="chevron" :size="18" class="pd-back-icon" />양도 상품 목록</a>

    <p v-if="status === 'loading'" class="pd-note" role="status">상품 정보를 불러오는 중이에요.</p>
    <section v-else-if="status === 'missing'" class="pd-note pd-empty">
      <h1>{{ signedIn || checkingSession ? '상품을 찾을 수 없어요' : '지금은 볼 수 없는 상품이에요' }}</h1>
      <p v-if="signedIn || checkingSession">판매가 끝났거나 등록된 상품이 없어요.</p>
      <template v-else>
        <!-- 예약 중이거나 거래가 끝난 상품은 판매자와 수락된 구매자만 볼 수 있다 -->
        <p>판매가 끝났거나 거래 중인 상품이에요.</p>
        <a class="pd-btn pd-btn-primary pd-empty-login" href="#/">다른 상품 보러 가기</a>
      </template>
    </section>
    <section v-else-if="status === 'error'" class="pd-note pd-empty" role="alert">
      <h1>상품 정보를 불러오지 못했어요</h1>
      <button type="button" class="pd-btn pd-btn-outline" @click="loadProduct">다시 시도</button>
    </section>

    <div v-else class="pd-layout">
      <div class="pd-media">
        <img v-if="product.thumbnailUrl && !imageFailed" :src="product.thumbnailUrl" alt="" @error="imageFailed = true">
        <span v-else class="pd-art" aria-hidden="true"><CourseArt :scene="{ STAY: 'city', EXPERIENCE: 'surf', TICKET: 'gallery' }[product.type] ?? 'route'" /></span>
        <small v-if="product.thumbnailUrl && !imageFailed && isTourPhoto(product.thumbnailUrl)" class="pd-credit">{{ tourPhotoCredit }} · 근처 장소 사진</small>
      </div>

      <aside class="pd-side" aria-label="구매 정보">
        <section class="pd-buy" aria-labelledby="pd-title">
          <div class="pd-buy-top">
            <div class="pd-pills">
              <span class="pd-pill pd-pill-type">{{ typeLabel }}</span>
              <span class="pd-pill" :class="{ 'pd-pill-on': product.status === 'ON_SALE' }">{{ statusLabels[product.status] ?? product.status }}</span>
            </div>
            <h1 id="pd-title">{{ product.title }}</h1>
            <p class="pd-usage"><CourseIcon name="calendar" :size="18" />{{ usageDates }}</p>
          </div>
          <div class="pd-buy-body">
            <div class="pd-price">
              <del v-if="discount !== null">{{ won.format(product.originalPrice) }}원</del>
              <p><em v-if="discount !== null">{{ discount }}%</em><strong>{{ won.format(product.price) }}원</strong></p>
            </div>

            <button v-if="product.sellerId" type="button" class="pd-seller" aria-haspopup="dialog"
                    @click="emit('profile-opened', { memberId: product.sellerId, productId })">
              <span class="pd-avatar" aria-hidden="true">{{ Array.from(product.sellerNickname ?? '?')[0] }}</span>
              <span class="pd-seller-text"><b>{{ product.sellerNickname }}</b><small>{{ sellerStats || '판매자 프로필 보기' }}</small></span>
              <CourseIcon name="chevronRight" :size="20" class="pd-seller-go" />
            </button>
            <p v-else class="pd-seller pd-seller-none">판매자 정보 없음</p>

            <dl class="pd-terms">
              <div>
                <dt>판매 마감</dt>
                <dd><b>{{ formatTime(product.saleEndsAt) }}</b><small v-if="left.text && product.status === 'ON_SALE'">{{ left.text }}</small></dd>
              </div>
              <div id="product-delivery">
                <dt>전달 방식</dt>
                <dd><b>{{ deliveryMethod.label }}</b><small>{{ deliveryMethod.short }}</small></dd>
              </div>
            </dl>

            <div v-if="isMine" class="pd-mine">
              <p><CourseIcon name="info" :size="18" />내가 등록한 상품이에요</p>
              <a class="pd-btn pd-btn-outline" :href="`#/my/sales/${productId}`">내 매물 관리</a>
            </div>
            <div v-else class="pd-actions">
              <button type="button" class="pd-btn pd-btn-primary" aria-describedby="product-delivery purchase-actions-status"
                      :disabled="submittingPurchase || checkingSession || product.status !== 'ON_SALE'" @click="requestPurchase">
                {{ submittingPurchase ? '요청 중…' : '구매 요청' }}
              </button>
              <button type="button" class="pd-btn pd-btn-outline" :disabled="openingChat || checkingSession || product.status !== 'ON_SALE'" @click="openChat">
                <CourseIcon name="chat" :size="20" />{{ openingChat ? '채팅방 여는 중…' : '판매자와 채팅하기' }}
              </button>
            </div>
            <p v-if="chatError" class="pd-error" role="alert">{{ chatError }}</p>
            <p v-if="purchaseError" class="pd-error" role="alert">{{ purchaseError }}</p>
            <p v-if="!isMine" id="purchase-actions-status" class="pd-hint" role="status">
            </p>
          </div>
        </section>
        <a v-if="product.status === 'ON_SALE'" :href="`#/courses?product=${productId}`" class="pd-course">
          <span class="pd-course-art" aria-hidden="true"><CourseArt scene="route" /></span>
          <span class="pd-course-text"><b>이 매물로 AI 여행 코스 만들기</b><small>이 {{ { STAY: '숙소', EXPERIENCE: '체험', TICKET: '이용권' }[product.type] ?? '상품' }}에 맞춰 일정을 짜 드려요</small></span>
          <CourseIcon name="chevronRight" :size="20" class="pd-course-go" />
        </a>
      </aside>

      <section class="pd-card pd-info" aria-labelledby="usage-title">
        <h2 id="usage-title">이용 정보</h2>
        <div class="pd-when">
          <div class="pd-when-end">
            <small>이용 시작</small>
            <strong>{{ start ? timeText(start) : '미정' }}</strong>
            <span>{{ start ? dayText(start) : '' }}</span>
          </div>
          <div class="pd-when-line" aria-hidden="true"><i></i><b v-if="duration">{{ duration }}</b><i></i></div>
          <div class="pd-when-end pd-when-right">
            <small>이용 종료</small>
            <strong>{{ end ? timeText(end) : '미정' }}</strong>
            <span>{{ end ? dayText(end) : '' }}</span>
          </div>
        </div>
        <div class="pd-facts">
          <div><CourseIcon name="people" :size="22" /><span><small>이용 가능 인원</small><b>{{ product.capacity }}명</b></span></div>
          <div v-if="product.regionName"><CourseIcon name="pin" :size="22" /><span><small>지역</small><b>{{ product.regionName }}</b></span></div>
        </div>
      </section>

      <section v-if="!isMine" class="pd-card pd-steps-card" aria-labelledby="steps-title">
        <h2 id="steps-title">구매는 이렇게 진행돼요</h2>
        <ol class="pd-steps">
          <li v-for="step in steps" :key="step.title">
            <span><CourseIcon :name="step.icon" :size="24" /></span>
            <b>{{ step.title }}</b>
            <small>{{ step.note }}</small>
          </li>
        </ol>
      </section>
    </div>
  </main>
</template>

<style scoped>
.pd { --pd-ink: #1f2a37; --pd-sub: #526071; --pd-mute: #8a94a0; --pd-accent: #a8431c; --pd-line: #ece4dc; padding-block: 28px 80px; color: var(--pd-ink); }
.pd :where(h1, h2, p, dl, dd, ol, ul) { margin: 0; }
.pd :where(ol, ul) { padding: 0; list-style: none; }
.pd :where(p) { color: inherit; line-height: 1.55; }
.pd :where(button) { margin: 0; padding: 0; border: 0; border-radius: 0; background: none; color: inherit; font: inherit; cursor: pointer; }
.pd :where(a, button):focus-visible { outline: 2px solid var(--pd-accent); outline-offset: 2px; }
.pd button:disabled { cursor: not-allowed; }
.pd-back { display: inline-flex; align-items: center; gap: 4px; margin-bottom: 20px; color: var(--pd-sub); font-size: 13px; font-weight: 700; text-decoration: none; }
.pd-back:hover { color: var(--pd-ink); }
.pd-back-icon { transform: rotate(90deg); }
.pd-note { padding: 22px; border: 1px dashed #dccfc3; border-radius: 16px; background: white; color: var(--pd-sub); font-size: 12px; }
.pd-empty { display: grid; justify-items: start; gap: 10px; }
.pd-empty h1 { color: var(--pd-ink); font-size: 19px; }

.pd-layout { display: grid; grid-template-columns: minmax(0, 1fr) 360px; grid-template-areas: "media side" "info side" "steps side"; gap: 24px 32px; align-items: start; }
.pd-media { position: relative; grid-area: media; overflow: hidden; border-radius: 30px; background: #f3ece5; aspect-ratio: 16 / 9; box-shadow: 0 1px 2px rgba(31, 42, 55, .04), 0 8px 26px rgba(31, 42, 55, .08); }
.pd-media img, .pd-art, .pd-art :deep(svg) { position: absolute; inset: 0; display: block; width: 100%; height: 100%; object-fit: cover; }
.pd-credit { position: absolute; right: 14px; bottom: 14px; padding: 7px 14px; border-radius: 999px; background: #000000a6; color: white; font-size: 12px; font-weight: 600; }

/* 오른쪽 구매 카드 */
.pd-side { grid-area: side; position: sticky; top: 20px; display: grid; gap: 16px; min-width: 0; }
.pd-buy { position: relative; overflow: hidden; border-radius: 30px; background: white; box-shadow: 0 1px 2px rgba(31, 42, 55, .04), 0 12px 32px rgba(31, 42, 55, .08); }
.pd-buy-top { display: grid; gap: 14px; padding: 28px 28px 24px; }
.pd-pills { display: flex; flex-wrap: wrap; gap: 8px; }
.pd-pill { padding: 6px 14px; border-radius: 999px; background: #eeeff1; color: #46536a; font-size: 12px; font-weight: 800; }
.pd-pill-type { background: #fde8dd; color: #c4401c; }
.pd-pill-on { background: #e5f2ec; color: #1f6f5c; }
.pd-buy-top h1 { font-size: 23px; font-weight: 900; letter-spacing: -.04em; line-height: 1.3; overflow-wrap: anywhere; }
.pd-usage { display: flex; align-items: center; gap: 8px; color: #39485a; font-size: 13px; }
.pd-buy-body { position: relative; display: grid; gap: 18px; padding: 24px 28px 26px; border-top: 1.5px dashed #e6d5c8; }
.pd-buy-body::before, .pd-buy-body::after { content: ""; position: absolute; top: -11px; width: 22px; height: 22px; border-radius: 50%; background: #fffdfa; box-shadow: inset 0 0 0 1px #efe7df; }
.pd-buy-body::before { left: -11px; }
.pd-buy-body::after { right: -11px; }
.pd-price { display: grid; gap: 2px; font-variant-numeric: tabular-nums; }
.pd-price del { color: var(--pd-mute); font-size: 13px; }
.pd-price p { display: flex; align-items: baseline; gap: 10px; }
.pd-price em { color: #c4401c; font-size: 24px; font-style: normal; font-weight: 900; }
.pd-price strong { font-size: 32px; font-weight: 900; letter-spacing: -.04em; }
.pd-seller { display: flex; align-items: center; gap: 14px; width: 100%; padding: 16px 0; border-block: 1px solid var(--pd-line); text-align: left; }
.pd-seller:hover:not(.pd-seller-none) .pd-seller-go { color: var(--pd-accent); }
.pd-seller-none { color: var(--pd-sub); font-size: 12px; }
.pd-avatar { display: grid; flex: none; width: 54px; height: 54px; place-items: center; border-radius: 50%; background: #fde8dd; color: var(--pd-accent); font-size: 18px; font-weight: 900; }
.pd-seller-text { display: grid; flex: 1; gap: 2px; min-width: 0; }
.pd-seller-text b { overflow: hidden; font-size: 15px; font-weight: 800; letter-spacing: -.02em; text-overflow: ellipsis; white-space: nowrap; }
.pd-seller-text small { color: var(--pd-sub); font-size: 12px; }
.pd-seller-go { flex: none; color: #9aa3ae; }
.pd-terms { display: grid; gap: 18px; }
.pd-terms > div { display: flex; align-items: flex-start; justify-content: space-between; gap: 16px; }
.pd-terms dt { color: var(--pd-sub); font-size: 13px; }
.pd-terms dd { display: grid; justify-items: end; gap: 2px; text-align: right; }
.pd-terms dd b { font-size: 14px; font-weight: 800; }
.pd-terms dd small { color: var(--pd-sub); font-size: 12px; }
.pd-actions { display: grid; gap: 12px; margin-top: 6px; }
.pd-btn { display: inline-flex; align-items: center; justify-content: center; gap: 9px; width: 100%; height: 52px; border-radius: 16px !important; font-size: 15px; font-weight: 800; }
.pd-btn-primary { background: var(--pd-accent) !important; color: white !important; box-shadow: 0 8px 18px rgba(168, 67, 28, .22); }
.pd-btn-primary:hover:not(:disabled) { background: #8c3514 !important; }
.pd-btn-primary:disabled { opacity: .55; box-shadow: none; }
.pd-btn-outline { border: 1.5px solid #ddd3ca !important; background: white !important; color: var(--pd-ink) !important; }
.pd-btn-outline:hover:not(:disabled) { border-color: #c9bcb0 !important; }
.pd-btn-outline:disabled { opacity: .55; }
.pd-empty-login { display: inline-flex !important; align-items: center; justify-content: center; width: auto !important; min-width: 160px; padding: 0 28px !important; margin-top: 18px; text-decoration: none; }
.pd-mine { display: grid; gap: 10px; }
.pd-mine p { display: flex; align-items: center; justify-content: center; gap: 6px; margin: 0; padding: 12px; border-radius: 14px; background: #faf6f1; color: #526071; font-size: 14px; }
.pd-mine a { display: flex; align-items: center; justify-content: center; text-decoration: none; }
.pd-hint { color: var(--pd-sub); font-size: 12px; text-align: center; }
.pd-error { padding: 10px 12px; border-radius: 10px; background: #fdf0ed; color: #b42318; font-size: 12px; }
.pd-course { display: flex; align-items: center; gap: 12px; padding: 14px 16px 14px 14px; border-radius: 24px; background: #fde3d6; color: inherit; text-decoration: none; transition: background-color .15s; }
.pd-course:hover { background: #fbd6c4; }
.pd-course-art { flex: none; overflow: hidden; width: 60px; height: 60px; border-radius: 14px; }
.pd-course-art :deep(svg) { display: block; width: 100%; height: 100%; }
.pd-course-text { display: grid; flex: 1; gap: 2px; min-width: 0; }
.pd-course-text b { font-size: 13px; font-weight: 800; letter-spacing: -.03em; }
.pd-course-text small { color: #6a5a4f; font-size: 12px; }
.pd-course-go { flex: none; color: var(--pd-accent); }

/* 왼쪽 카드 */
.pd-card { padding: 34px 36px 36px; border-radius: 30px; background: white; box-shadow: 0 1px 2px rgba(31, 42, 55, .04), 0 8px 26px rgba(31, 42, 55, .06); }
.pd-info { grid-area: info; }
.pd-steps-card { grid-area: steps; }
.pd-card h2 { margin-bottom: 22px; font-size: 20px; font-weight: 900; letter-spacing: -.03em; }
.pd-when { display: flex; align-items: center; justify-content: space-between; gap: 18px; padding: 26px 32px; border-radius: 22px; background: #faf6f2; }
.pd-when-end { display: grid; gap: 3px; }
.pd-when-right { text-align: right; }
.pd-when-end small { color: var(--pd-sub); font-size: 12px; }
.pd-when-end strong { font-size: 25px; font-weight: 900; letter-spacing: -.03em; font-variant-numeric: tabular-nums; }
.pd-when-end span { color: #39485a; font-size: 13px; }
.pd-when-line { display: flex; flex: 1; align-items: center; gap: 12px; min-width: 40px; }
.pd-when-line i { flex: 1; border-top: 3px dotted #eab79c; }
.pd-when-line b { padding: 6px 15px; border-radius: 999px; background: #fde3d6; color: #c4401c; font-size: 12px; font-weight: 800; white-space: nowrap; }
.pd-facts { display: grid; grid-template-columns: repeat(2, minmax(0, 1fr)); gap: 16px; margin-top: 16px; }
.pd-facts > div { display: flex; align-items: center; gap: 16px; padding: 22px 26px; border-radius: 20px; background: #faf6f2; color: var(--pd-accent); }
.pd-facts > div:only-child { grid-column: 1 / -1; }
.pd-facts span { display: grid; gap: 2px; color: var(--pd-ink); }
.pd-facts small { color: var(--pd-sub); font-size: 12px; }
.pd-facts b { font-size: 18px; font-weight: 800; }
.pd-steps { display: grid; grid-template-columns: repeat(4, minmax(0, 1fr)); gap: 8px; }
.pd-steps li { position: relative; display: grid; align-content: start; justify-items: center; gap: 4px; text-align: center; }
.pd-steps li + li::before { content: ""; position: absolute; top: 31px; right: calc(50% + 44px); width: calc(100% - 88px); border-top: 3px dotted #eab79c; }
.pd-steps li > span { display: grid; width: 62px; height: 62px; margin-bottom: 12px; place-items: center; border-radius: 50%; background: #fde3d6; color: var(--pd-accent); }
.pd-steps b { font-size: 15px; font-weight: 800; }
.pd-steps small { color: var(--pd-sub); font-size: 12px; }

@media (max-width: 960px) {
  .pd-layout { grid-template-columns: minmax(0, 1fr); grid-template-areas: "media" "side" "info" "steps"; gap: 20px; }
  .pd-side { position: static; }
  .pd-media { border-radius: 24px; }
}
@media (max-width: 600px) {
  .pd { padding-top: 16px; }
  .pd-media { aspect-ratio: 4 / 3; border-radius: 22px; }
  .pd-buy, .pd-card { border-radius: 24px; }
  .pd-buy-top { padding: 22px 20px 20px; }
  .pd-buy-top h1 { font-size: 20px; }
  .pd-buy-body { padding: 20px; }
  .pd-price strong { font-size: 27px; }
  .pd-card { padding: 24px 18px 26px; }
  .pd-when { display: grid; grid-template-columns: repeat(2, minmax(0, 1fr)); gap: 16px 12px; padding: 20px; }
  .pd-when-line { grid-column: 1 / -1; grid-row: 2; }
  .pd-when-end strong { font-size: 20px; }
  .pd-facts { grid-template-columns: minmax(0, 1fr); }
  .pd-steps { grid-template-columns: repeat(2, minmax(0, 1fr)); gap: 24px 8px; }
  .pd-steps li + li::before { display: none; }
  .pd-btn { height: 50px; font-size: 14px; }
}
</style>
