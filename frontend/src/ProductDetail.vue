<script setup>
import { computed, onMounted, onUnmounted, ref } from 'vue';
import { discountPercent } from './productPrice.js';
import { isTourPhoto, tourPhotoCredit } from './photoCredit.js';
import { sessionPost } from './security.js';

const props = defineProps({
  productId: { type: String, required: true },
  signedIn: Boolean,
  checkingSession: Boolean,
});

const emit = defineEmits(['chat-opened', 'purchase-notice', 'profile-opened']);
const product = ref(null);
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
    description: '결제가 승인되면 내 거래 → 구매에서 전자티켓을 바로 받을 수 있어요.',
  },
  INSTRUCTIONS: {
    label: '예약번호·이용 안내',
    description: '결제 후 판매자가 예약번호와 이용 방법을 보내면 내 거래 → 구매에서 확인할 수 있어요.',
  },
  PHYSICAL: {
    label: '실물 전달',
    description: '결제 후 판매자가 직거래 또는 배송 방법을 안내해요.',
  },
  MANUAL: {
    label: '수동 양도',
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
const koreanDate = new Intl.DateTimeFormat('ko-KR', {
  timeZone: 'Asia/Seoul',
  dateStyle: 'medium',
});
const usageDates = computed(() => {
  const start = Date.parse(product.value?.usageStartAt);
  const end = Date.parse(product.value?.usageEndAt);
  if (Number.isNaN(start)) return '이용일 미정';
  if (Number.isNaN(end) || end < start) return koreanDate.format(start);
  return koreanDate.formatRange(start, end);
});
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
  <main class="market-container market-page product-detail">
    <a href="#/" class="detail-back">← 양도 상품 목록</a>

    <p v-if="status === 'loading'" role="status">상품 정보를 불러오는 중이에요.</p>
    <section v-else-if="status === 'missing'" class="market-panel market-empty">
      <h1>상품을 찾을 수 없어요</h1>
      <p>판매가 끝났거나 등록된 상품이 없어요.</p>
    </section>
    <section v-else-if="status === 'error'" class="market-panel market-empty" role="alert">
      <h1>상품 정보를 불러오지 못했어요</h1>
      <button type="button" @click="loadProduct">다시 시도</button>
    </section>

    <div v-else class="detail-layout">
      <header class="detail-summary">
        <span class="type detail-category">{{ typeLabel }}</span>
        <h1>{{ product.title }}</h1>
        <ul class="detail-facts" aria-label="이용 정보 요약">
          <li>{{ usageDates }}</li>
          <li>{{ product.capacity }}명</li>
          <li v-if="product.regionName">{{ product.regionName }}</li>
        </ul>
      </header>

      <div class="market-panel detail-gallery">
        <div class="detail-media">
          <template v-if="product.thumbnailUrl && !imageFailed">
            <img :src="product.thumbnailUrl" alt="" @error="imageFailed = true">
            <small v-if="isTourPhoto(product.thumbnailUrl)" class="detail-photo-credit">{{ tourPhotoCredit }} · 근처 장소 사진</small>
          </template>
          <div v-else class="detail-placeholder" aria-hidden="true">{{ typeLabel }}</div>
        </div>
      </div>

      <aside class="detail-purchase" aria-labelledby="price-title">
        <section class="market-panel detail-price-card">
          <div class="detail-price-heading">
            <h2 id="price-title">양도 판매가</h2>
            <span v-if="product.status === 'ON_SALE'" class="detail-on-sale">판매 중</span>
            <span v-else-if="product.status === 'RESERVED'" class="detail-on-sale">예약 중</span>
          </div>
          <div class="market-price detail-price">
            <span v-if="discount !== null">{{ discount }}% 할인</span>
            <strong>{{ won.format(product.price) }}원</strong>
          </div>
          <p v-if="discount !== null" class="detail-original">
            기존 구매가 <del>{{ won.format(product.originalPrice) }}원</del>
          </p>

          <dl class="detail-deadline">
            <dt>판매 마감</dt>
            <dd>{{ formatTime(product.saleEndsAt) }}</dd>
          </dl>

          <dl id="product-delivery" class="detail-delivery">
            <dt>전달 방식</dt>
            <dd>
              <strong>{{ deliveryMethod.label }}</strong>
              <p>{{ deliveryMethod.description }}</p>
            </dd>
          </dl>

          <div class="detail-actions">
            <button type="button" class="detail-buy" aria-describedby="product-delivery purchase-actions-status"
                    :disabled="submittingPurchase || checkingSession || product.status !== 'ON_SALE'" @click="requestPurchase">
              {{ submittingPurchase ? '요청 중…' : '구매 요청' }}
            </button>
            <button type="button" class="detail-chat" :disabled="openingChat || checkingSession || product.status !== 'ON_SALE'" @click="openChat">
              {{ openingChat ? '채팅방 여는 중…' : '판매자와 채팅하기' }}
            </button>
          </div>
          <p v-if="chatError" class="signup-error" role="alert">{{ chatError }}</p>
          <p v-if="purchaseError" class="signup-error" role="alert">{{ purchaseError }}</p>
          <p id="purchase-actions-status" class="detail-actions-status" role="status">
            {{ product.status === 'RESERVED' ? '거래 상태는 내 거래에서 확인할 수 있어요.' : '판매자에게 구매 요청을 보내요.' }}
          </p>
          <a v-if="product.status === 'ON_SALE'" :href="`#/courses?product=${productId}`" class="detail-course">이 매물로 AI 여행 코스 만들기</a>
        </section>
      </aside>

      <section class="market-panel detail-schedule" aria-labelledby="usage-title">
        <h2 id="usage-title">이용 정보</h2>
        <dl>
          <div><dt>이용 시작</dt><dd>{{ formatTime(product.usageStartAt) }}</dd></div>
          <div><dt>이용 종료</dt><dd>{{ formatTime(product.usageEndAt) }}</dd></div>
          <div><dt>이용 가능 인원</dt><dd>{{ product.capacity }}명</dd></div>
        </dl>
      </section>

      <section class="market-panel detail-seller" aria-labelledby="seller-title">
        <span v-if="product.sellerNickname" class="detail-avatar" aria-hidden="true">
          {{ product.sellerNickname.slice(0, 1) }}
        </span>
        <div>
          <h2 id="seller-title">판매자</h2>
          <p><button v-if="product.sellerId" type="button" class="profile-trigger" aria-haspopup="dialog"
                     @click="emit('profile-opened', { memberId: product.sellerId, productId })">{{ product.sellerNickname }}</button>
            <span v-else>판매자 정보 없음</span></p>
        </div>
      </section>
    </div>
  </main>
</template>

<style scoped>
.product-detail { max-width: 1240px; }
.detail-back {
  display: inline-block;
  margin-bottom: 20px;
  color: #a53f1a;
  font-weight: 650;
  text-decoration: none;
}
.detail-back:hover { text-decoration: underline; }
.detail-layout {
  display: grid;
  grid-template-columns: minmax(0, 1fr) minmax(300px, 36%);
  grid-template-areas: "summary summary" "media purchase" "schedule purchase" "seller purchase";
  gap: 16px 24px;
}
.detail-gallery { grid-area: media; padding: clamp(10px, 2vw, 18px); }
.detail-media { position: relative; overflow: hidden; border-radius: 12px; background: #faeee4; aspect-ratio: 16 / 7; }
.detail-media img { display: block; width: 100%; height: 100%; object-fit: cover; }
.detail-photo-credit { position: absolute; right: 10px; bottom: 10px; padding: 3px 8px; border-radius: 999px; background: #000000a0; color: white; font-size: 12px; }
.detail-placeholder { display: grid; height: 100%; place-items: center; color: #795748; font-size: 22px; font-weight: 700; }
.detail-summary { grid-area: summary; padding: 4px 0 6px; }
.detail-summary h1 { margin: 5px 0 0; font-size: clamp(26px, 4vw, 38px); overflow-wrap: anywhere; }
.detail-category { font-size: 14px; }
.detail-facts {
  display: flex;
  flex-wrap: wrap;
  gap: 4px 10px;
  margin: 8px 0 0;
  padding: 0;
  list-style: none;
  color: #526071;
  font-size: 14px;
}
.detail-facts li + li::before { content: '·'; margin-inline-end: 10px; }
.detail-purchase { grid-area: purchase; min-width: 0; }
.detail-price-card { position: sticky; top: 20px; }
.detail-price-heading, .detail-deadline { display: flex; flex-wrap: wrap; justify-content: space-between; align-items: baseline; gap: 8px; }
.detail-price-heading h2 { margin: 0; font-size: 16px; }
.detail-on-sale { padding: 4px 8px; border-radius: 999px; background: #e6f3e9; color: #1f5c39; font-size: 13px; }
.detail-price { margin-top: 13px; }
.detail-price strong { margin-top: 0; font-size: clamp(26px, 4vw, 34px); }
.detail-original { font-size: 14px; }
.detail-deadline { margin: 18px 0; padding-top: 16px; border-top: 1px solid #eee6df; font-size: 14px; }
.detail-deadline dt, .detail-schedule dt { color: #526071; }
.detail-deadline dd { margin: 0; font-weight: 650; }
.detail-delivery {
  margin: 0 0 16px;
  padding: 12px;
  border-radius: 10px;
  background: #faf5f0;
  font-size: 14px;
}
.detail-delivery dt, .detail-delivery p { color: #526071; }
.detail-delivery dd { margin: 4px 0 0; }
.detail-delivery p { margin: 4px 0 0; line-height: 1.5; }
.detail-actions { display: flex; flex-wrap: wrap; gap: 8px; }
.detail-actions button { flex: 1 0 auto; min-height: 44px; margin: 0; font-weight: 700; }
.detail-buy { background: #aa431f; color: #fff; }
.detail-chat { border: 1px solid #ba7a60; background: white; color: #a53f1a; }
.detail-actions-status { margin-top: 10px; font-size: 13px; text-align: center; }
.detail-course { display: block; margin-top: 12px; padding: 11px; border-radius: 8px; background: #fff7f2; color: #a53f1a; font-weight: 700; text-align: center; text-decoration: none; }
.detail-schedule { grid-area: schedule; }
.detail-schedule dl { display: grid; grid-template-columns: 1fr 1fr; gap: 16px; margin: 0; }
.detail-schedule dt { font-size: 14px; }
.detail-schedule dd { margin: 5px 0 0; font-weight: 650; overflow-wrap: anywhere; }
.detail-seller { grid-area: seller; display: flex; align-items: center; gap: 12px; }
.detail-seller h2 { margin: 0; color: #526071; font-size: 14px; }
.detail-seller p { margin: 3px 0 0; color: #19283a; font-weight: 700; overflow-wrap: anywhere; }
.detail-avatar { display: grid; flex: 0 0 40px; height: 40px; place-items: center; border-radius: 50%; background: #fff0e5; color: #a53f1a; font-weight: 750; }
@media (max-width: 740px) {
  .detail-layout { grid-template-columns: minmax(0, 1fr); grid-template-areas: "summary" "media" "purchase" "schedule" "seller";
  }
  .detail-media { aspect-ratio: 3 / 2; }
  .detail-price-card { position: static; }
}
@media (max-width: 460px) {
  .detail-schedule dl { grid-template-columns: minmax(0, 1fr); }
}
</style>
