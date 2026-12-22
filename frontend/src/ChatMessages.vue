<script setup>
import ShortcutArt from './ShortcutArt.vue';
import { askConfirm } from './confirmDialog.js';
import { computed, nextTick, onMounted, onUnmounted, ref, watch } from 'vue';
import { sessionPost } from './security.js';
import { kstParts, sceneOfListing } from './myListing.js';
import { discountPercent } from './productPrice.js';
import CourseArt from './CourseArt.vue';
import CourseIcon from './CourseIcon.vue';

const props = defineProps({
  roomId: { type: String, required: true },
  room: { type: Object, default: null },
  chatEvent: Object,
  socketVersion: Number,
});

const emit = defineEmits(['messages-updated', 'messages-read', 'purchase-notice', 'profile-opened']);
const messages = ref([]);
const status = ref('loading');
const sending = ref(false);
const draft = ref('');
const sendError = ref('');
const leaving = ref(false);
const leaveError = ref('');
const timeline = ref(null);
const lifetime = new AbortController();
const endpoint = `/api/chat/rooms/${props.roomId}/messages`;
const clock = new Intl.DateTimeFormat('ko-KR', {
  timeZone: 'Asia/Seoul',
  timeStyle: 'short',
});

const dateClock = new Intl.DateTimeFormat('ko-KR', {
  timeZone: 'Asia/Seoul', dateStyle: 'long',
});
function messageDate(message) {
  return message?.createdAt ? dateClock.format(new Date(message.createdAt)) : '';
}

const partnerName = computed(() => props.room?.otherMemberNickname || '');
const partnerInitial = computed(() => Array.from(partnerName.value)[0] || '');
const isBuyer = computed(() => props.room?.myRole !== 'SELLER');
const roleText = computed(() => (isBuyer.value ? '양도 상품 판매자' : '구매 희망자'));

// 상대 이름이나 사진을 누르면 프로필 창을 연다
const canOpenProfile = computed(() => Boolean(props.room?.otherMemberId));
function openProfile() {
  if (canOpenProfile.value) emit('profile-opened', { memberId: props.room.otherMemberId, roomId: props.roomId });
}

// ---------- 상품 카드 ----------
const product = ref(null);
const productPhotoFailed = ref(false);
const purchasing = ref(false);
const purchaseError = ref('');
const productStatuses = { ON_SALE: '판매 중', RESERVED: '예약 중', SOLD: '거래 완료' };
const productStatus = computed(() => product.value?.status ?? props.room?.productStatus);
const statusText = computed(() => productStatuses[productStatus.value] ?? '판매종료');
const discount = computed(() => discountPercent(product.value?.originalPrice, product.value?.price));
const won = new Intl.NumberFormat('ko-KR');
const dayText = t => `${t.month}월 ${t.day}일 (${t.weekday})`;
// "1월 9일 (토) ~ 1월 10일 (일), 2인"
const productWhen = computed(() => {
  const start = kstParts(product.value?.usageStartAt);
  const end = kstParts(product.value?.usageEndAt);
  if (!start) return '';
  const range = end && end.ymd !== start.ymd ? `${dayText(start)} ~ ${dayText(end)}` : dayText(start);
  return product.value.capacity ? `${range}, ${product.value.capacity}인` : range;
});
const canRequest = computed(() => isBuyer.value && productStatus.value === 'ON_SALE');

async function loadProduct() {
  product.value = null;
  productPhotoFailed.value = false;
  const productId = props.room?.productId;
  if (!productId) return;
  try {
    const response = await fetch(`/api/products/${productId}`, { cache: 'no-store', signal: lifetime.signal });
    if (response.ok && !lifetime.signal.aborted) product.value = await response.json();
  } catch {
    // 상품 카드는 보조 정보라 못 불러와도 대화는 그대로 쓸 수 있다
  }
}

async function requestPurchase() {
  if (purchasing.value || !props.room?.productId) return;
  purchasing.value = true;
  purchaseError.value = '';
  try {
    const response = await sessionPost(`/api/products/${props.room.productId}/purchase-requests`, { signal: lifetime.signal });
    if (lifetime.signal.aborted) return;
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
    if (result.status === 'SOLD_TO_OTHER') {
      purchaseError.value = '이미 다른 구매자에게 판매된 상품이에요.';
      return;
    }
    emit('purchase-notice', result.status === 'REQUESTED' ? '구매 요청이 접수됐어요.' : '이미 접수된 구매 요청이 있어요.');
    void loadProduct();
  } catch {
    if (!lifetime.signal.aborted) purchaseError.value = '구매 요청을 보내지 못했어요. 다시 시도해 주세요.';
  } finally {
    purchasing.value = false;
  }
}

// ---------- 빠른 질문 ----------
const quickQuestions = ['아직 양도 가능한가요?', '예약자 명의 변경 되나요?', '가격 조정 가능할까요?'];
const composerInput = ref(null);
const quickOpen = ref(false);
function useQuestion(text) {
  draft.value = text;
  quickOpen.value = false;
  void nextTick(() => composerInput.value?.focus());
}

// ---------- 더보기 메뉴 ----------
const menuOpen = ref(false);
const menuRoot = ref(null);
function closeMenus(event) {
  if (menuRoot.value && !menuRoot.value.contains(event.target)) menuOpen.value = false;
  if (!event.target.closest?.('.cm-quick-wrap')) quickOpen.value = false;
}
function onKey(event) {
  if (event.key === 'Escape') {
    menuOpen.value = false;
    quickOpen.value = false;
  }
}
async function refresh() {
  menuOpen.value = false;
  await loadMessages();
  await loadProduct();
}

function unavailable(response) {
  if (response.status === 401) status.value = 'login';
  else if (response.status === 403 || response.status === 404) status.value = 'unavailable';
  else return false;
  messages.value = [];
  return true;
}

let lastReadMessageId = 0;
async function markMessagesRead(loadedMessages) {
  const lastIncoming = loadedMessages.findLast(message => !message.mine);
  if (!lastIncoming || lastIncoming.id <= lastReadMessageId || lifetime.signal.aborted) return;

  try {
    const response = await sessionPost(
      `${endpoint}/read?throughMessageId=${encodeURIComponent(lastIncoming.id)}`,
      { signal: lifetime.signal },
    );
    if (response.status === 204 && !lifetime.signal.aborted) {
      lastReadMessageId = Math.max(lastReadMessageId, lastIncoming.id);
      emit('messages-read');
    }
  } catch {
    // A later message reload can retry the read update.
  }
}

let messageRequest = 0;
async function loadMessages() {
  const request = ++messageRequest;
  if (status.value !== 'ready') status.value = 'loading';
  try {
    const response = await fetch(endpoint, { cache: 'no-store', signal: lifetime.signal });
    if (lifetime.signal.aborted || request !== messageRequest || unavailable(response)) return;
    if (!response.ok) throw new Error('Message lookup failed');

    const result = await response.json();
    if (lifetime.signal.aborted || request !== messageRequest) return;
    messages.value = result;
    status.value = 'ready';
    await nextTick();
    if (timeline.value) timeline.value.scrollTop = timeline.value.scrollHeight;
    if (request === messageRequest) void markMessagesRead(result);
  } catch {
    if (!lifetime.signal.aborted && request === messageRequest && status.value !== 'ready') {
      status.value = 'error';
    }
  }
}

async function sendMessage() {
  const body = draft.value.trim();
  if (sending.value || leaving.value || status.value !== 'ready' || !body) return;

  sending.value = true;
  sendError.value = '';
  try {
    const response = await sessionPost(endpoint, {
      headers: { 'Content-Type': 'application/json' },
      body: JSON.stringify({ body }),
      signal: lifetime.signal,
    });
    if (lifetime.signal.aborted || unavailable(response)) return;
    if (response.status !== 201) throw new Error('Message send failed');

    draft.value = '';
    emit('messages-updated');
    await loadMessages();
  } catch {
    if (!lifetime.signal.aborted) sendError.value = '메시지를 보내지 못했어요. 다시 시도해 주세요.';
  } finally {
    sending.value = false;
  }
}

async function leaveRoom() {
  menuOpen.value = false;
  if (leaving.value || sending.value) return;
  const confirmed = await askConfirm({
    title: '채팅방에서 나갈까요?',
    message: '채팅방이 내 목록에서 사라져요.\n상대방이 새 메시지를 보내면 다시 표시돼요.',
    confirmLabel: '나가기',
    icon: 'minus',
    tone: 'dark',
  });
  if (!confirmed) return;
  leaving.value = true;
  leaveError.value = '';
  try {
    const response = await sessionPost(`/api/chat/rooms/${props.roomId}/leave`, { signal: lifetime.signal });
    if (lifetime.signal.aborted) return;
    if (response.status !== 204) throw new Error('Could not leave chat');
    window.location.hash = '#/chat';
    emit('messages-read');
  } catch {
    if (!lifetime.signal.aborted) leaveError.value = '채팅방에서 나가지 못했어요. 다시 시도해 주세요.';
  } finally {
    leaving.value = false;
  }
}

onMounted(() => {
  void loadMessages();
  void loadProduct();
  document.addEventListener('click', closeMenus);
  document.addEventListener('keydown', onKey);
});
// 상품 정보는 방이 정해진 뒤(목록이 먼저 오지 않은 경우)에도 한 번 더 불러온다
watch(() => props.room?.productId, (id, before) => { if (id !== before) void loadProduct(); });
watch([() => props.chatEvent, () => props.socketVersion], ([event, version], [, previousVersion]) => {
  if (version !== previousVersion || event?.roomId === props.roomId) void loadMessages();
});
onUnmounted(() => {
  lifetime.abort();
  document.removeEventListener('click', closeMenus);
  document.removeEventListener('keydown', onKey);
});
</script>

<template>
  <section class="cm" aria-label="채팅방">
    <header class="cm-head">
      <a class="cm-back" href="#/chat" aria-label="채팅 목록으로"><CourseIcon name="chevron" :size="22" class="cm-back-icon" /></a>
      <component :is="canOpenProfile ? 'button' : 'div'" class="cm-identity" :type="canOpenProfile ? 'button' : undefined"
                 :aria-haspopup="canOpenProfile ? 'dialog' : undefined" :aria-label="canOpenProfile ? `${partnerName} 프로필 보기` : undefined" @click="openProfile">
        <span v-if="partnerInitial" class="cm-avatar" aria-hidden="true">{{ partnerInitial }}</span>
        <span class="cm-who">
          <h2>{{ partnerName || '대화' }}</h2>
          <p>{{ roleText }}</p>
        </span>
      </component>
      <div ref="menuRoot" class="cm-menu-wrap">
        <button type="button" class="cm-more" aria-label="채팅 메뉴" aria-haspopup="menu" :aria-expanded="menuOpen" :disabled="status === 'login' || status === 'unavailable'" @click.stop="menuOpen = !menuOpen">
          <svg viewBox="0 0 24 24" width="22" height="22" fill="currentColor" aria-hidden="true"><circle cx="5" cy="12" r="1.8" /><circle cx="12" cy="12" r="1.8" /><circle cx="19" cy="12" r="1.8" /></svg>
        </button>
        <div v-if="menuOpen" class="cm-menu" role="menu">
          <button type="button" role="menuitem" :disabled="sending || leaving" @click="refresh"><CourseIcon name="refresh" :size="18" />새로고침</button>
          <button type="button" role="menuitem" class="cm-menu-danger" :disabled="sending || leaving || status !== 'ready'" @click="leaveRoom"><CourseIcon name="exit" :size="18" />나가기</button>
        </div>
      </div>
    </header>

    <div v-if="room?.productId" class="cm-product">
      <div class="cm-product-card">
      <a class="cm-product-art" :href="`#/products/${room.productId}`" tabindex="-1" aria-hidden="true">
        <img v-if="product?.thumbnailUrl && !productPhotoFailed" :src="product.thumbnailUrl" alt="" @error="productPhotoFailed = true">
        <ShortcutArt v-else :kind="product?.type || 'STAY'" />
      </a>
      <div class="cm-product-body">
        <a class="cm-product-title" :href="`#/products/${room.productId}`">
          <em class="cm-chip" :class="`cm-chip-${(productStatus || '').toLowerCase()}`">{{ statusText }}</em>
          <b>{{ product?.title || room.title }}</b>
          <CourseIcon name="chevronRight" :size="18" />
        </a>
        <p v-if="productWhen" class="cm-product-when">{{ productWhen }}</p>
        <p v-if="product" class="cm-product-price">
          <em v-if="discount !== null">{{ discount }}%</em><strong>{{ won.format(product.price) }}원</strong><del v-if="discount !== null">{{ won.format(product.originalPrice) }}원</del>
        </p>
      </div>
      <button v-if="canRequest" type="button" class="cm-request" :disabled="purchasing" @click="requestPurchase">{{ purchasing ? '요청 중…' : '양도 요청하기' }}</button>
      </div>
    </div>
    <p v-if="purchaseError" class="cm-error" role="alert">{{ purchaseError }}</p>
    <p v-if="leaveError" class="cm-error" role="alert">{{ leaveError }}</p>

    <div v-if="status === 'loading'" class="cm-state" role="status">메시지를 불러오는 중이에요.</div>
    <div v-else-if="status === 'login'" class="cm-state">
      <p>대화를 보려면 로그인해 주세요.</p>
      <a :href="`#/login?room=${roomId}`">로그인</a>
    </div>
    <div v-else-if="status === 'unavailable'" class="cm-state">
      <p>접근할 수 있는 채팅방을 찾지 못했어요.</p>
    </div>
    <div v-else-if="status === 'error'" class="cm-state" role="alert">
      <p>메시지를 불러오지 못했어요.</p>
      <button type="button" class="cm-retry" @click="loadMessages">다시 시도</button>
    </div>
    <div v-else ref="timeline" class="cm-timeline">
      <div v-if="messages.length === 0" class="cm-start">
        <span class="cm-start-avatar" aria-hidden="true">{{ partnerInitial }}</span>
        <h3>{{ partnerName }}님에게 {{ isBuyer ? '물어보세요' : '답장해 보세요' }}</h3>
        <template v-if="isBuyer">
          <p>궁금한 내용을 누르면 바로 입력돼요</p>
          <div class="cm-suggest">
            <button v-for="question in quickQuestions" :key="question" type="button" @click="useQuestion(question)">{{ question }}</button>
          </div>
        </template>
      </div>
      <ul v-else aria-label="메시지 목록">
        <template v-for="(message, index) in messages" :key="message.id">
          <li v-if="messageDate(message) && messageDate(message) !== messageDate(messages[index - 1])"
              class="cm-date">{{ messageDate(message) }}</li>
          <li class="cm-msg" :class="{ mine: message.mine }">
            <component :is="canOpenProfile ? 'button' : 'span'" v-if="!message.mine && partnerInitial" class="cm-msg-avatar" :type="canOpenProfile ? 'button' : undefined"
                       :aria-label="canOpenProfile ? `${partnerName} 프로필 보기` : undefined" @click="openProfile">{{ partnerInitial }}</component>
            <div class="cm-msg-content">
              <component :is="canOpenProfile ? 'button' : 'span'" v-if="!message.mine && partnerName" class="cm-owner" :type="canOpenProfile ? 'button' : undefined" @click="openProfile">{{ partnerName }}</component>
              <div class="cm-line">
                <p>{{ message.body }}</p>
                <div class="cm-meta">
                  <span v-if="message.mine && message.readAt == null" class="cm-unread" aria-label="상대방이 아직 읽지 않음">1</span>
                  <time v-if="message.createdAt" :datetime="message.createdAt" :title="messageDate(message)">{{ clock.format(new Date(message.createdAt)) }}</time>
                </div>
              </div>
            </div>
          </li>
        </template>
      </ul>
      <p class="cm-safe"><CourseIcon name="shield" :size="16" />예약 내역을 확인한 뒤 거래하세요</p>
    </div>

    <div v-if="status === 'ready'" class="cm-composer">
      <p v-if="sendError" class="cm-error" role="alert">{{ sendError }}</p>
      <form @submit.prevent="sendMessage">
        <div class="cm-quick-wrap">
          <button type="button" class="cm-plus" aria-label="자주 쓰는 질문" aria-haspopup="menu" :aria-expanded="quickOpen" @click.stop="quickOpen = !quickOpen"><CourseIcon name="plus" :size="26" /></button>
          <div v-if="quickOpen" class="cm-quick" role="menu">
            <button v-for="question in quickQuestions" :key="question" type="button" role="menuitem" @click="useQuestion(question)">{{ question }}</button>
          </div>
        </div>
        <input ref="composerInput" v-model="draft" type="text" aria-label="메시지" placeholder="메시지를 입력하세요" maxlength="1000" :readonly="sending">
        <button type="submit" class="cm-send" :aria-label="sending ? '보내는 중' : '보내기'" :disabled="sending || !draft.trim()"><CourseIcon name="arrowUp" :size="24" /></button>
      </form>
    </div>
  </section>
</template>
