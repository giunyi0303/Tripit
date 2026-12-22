<script setup>
import { computed, onMounted, onUnmounted, ref, watch } from 'vue';
import ListingHome from './ListingHome.vue';
import ConfirmDialog from './ConfirmDialog.vue';
import CourseIcon from './CourseIcon.vue';
import './ToastDialog.css';
import './PageWidth.css';
import ProductDetail from './ProductDetail.vue';
import PublicMemberProfile from './PublicMemberProfile.vue';
import SellListing from './SellListing.vue';
import PostBoard from './PostBoard.vue';
import MemberSignup from './MemberSignup.vue';
import MemberLogin from './MemberLogin.vue';
import KakaoNicknameSetup from './KakaoNicknameSetup.vue';
import MySales from './MySales.vue';
import MyPageShell from './MyPageShell.vue';
import MyListingDetail from './MyListingDetail.vue';
import MemberProfile from './MemberProfile.vue';
import MemberWithdrawal from './MemberWithdrawal.vue';
import TripHeader from './TripHeader.vue';
import CourseRecommend from './CourseRecommend.vue';
import SavedCourses from './SavedCourses.vue';
import LlmDashboard from './LlmDashboard.vue';
import PurchaseIssueModeration from './PurchaseIssueModeration.vue';
import AdminModeration from './AdminModeration.vue';
import AdminShell from './AdminShell.vue';
import CourseAlerts from './CourseAlerts.vue';
import PreviewTab from './PreviewTab.vue';
import { sessionPost } from './security.js';
import { realtimeTransport, startRealtimePolling } from './realtime.js';
import './App.css';

const sellHash = '#/sell';
const boardHash = '#/posts';
const signupHash = '#/signup';
const loginHash = '#/login';
const salesHash = '#/my/sales';
const profileHash = '#/my/profile';
const passwordHash = '#/my/profile/password';
const withdrawalHash = '#/my/profile/withdrawal';
const toastNotice = ref('');
const toastKind = ref('success');
const toastRetry = ref(null);
// 내 정보에서 닉네임을 고치는 동안 여행자 패스 카드에 미리 보여 줄 이름
const nicknamePreview = ref('');
const loginProvider = ref('LOCAL');
const nicknameSetupRequired = ref(false);
function nicknameConfigured(profile) {
  nickname.value = profile.nickname;
  nicknameSetupRequired.value = profile.nicknameSetupRequired === true;
  window.location.hash = '#/';
}
const passwordChangeAllowed = ref(false);
const openedRoom = ref(null);
const listingView = ref({ page: 0, type: '', query: '' });
let toastTimeout;

function showAccountNotice(message, destination) {
  window.location.hash = destination;
  window.scrollTo(0, 0);
  showToast(message);
}

// 실패는 빨강, 거절·철회·숨김처럼 되돌리는 처리는 회색, 나머지는 초록으로 보인다. 줄바꿈 뒤는 보조 문구다
// notice: 문구 또는 { message, kind, retry }. retry가 있으면 '다시 시도' 버튼이 보인다
function showToast(notice) {
  const { message, kind, retry } = typeof notice === 'string' ? { message: notice } : notice;
  toastKind.value = kind ?? (/못했|실패|없어요/.test(message) ? 'error' : /거절|철회|숨겼|취소/.test(message) ? 'neutral' : 'success');
  toastRetry.value = retry ?? null;
  toastNotice.value = message;
  clearTimeout(toastTimeout);
  toastTimeout = setTimeout(() => { toastNotice.value = ''; toastRetry.value = null; }, retry ? 8000 : 4500);
}

function retryToast() {
  const retry = toastRetry.value;
  toastNotice.value = '';
  toastRetry.value = null;
  retry?.();
}

function passwordChanged() {
  showAccountNotice('비밀번호를 변경했어요.', profileHash);
}

function accountWithdrawn() {
  sessionRequest?.abort();
  signedInAs.value = '';
  nickname.value = '';
  memberId.value = null;
  authFeedback.value = '';
  openedRoom.value = null;
  showAccountNotice('회원탈퇴가 완료됐어요.', '#/');
}
const signedInAs = ref('');
const canManagePurchaseIssues = ref(false);
const checkingAdminAccess = ref(false);
const adminVersion = ref(0);
const adminParams = computed(() => new URLSearchParams(currentHash.value.split('?')[1] || ''));
const nickname = ref('');
// 내 회원 ID. 상품 상세에서 내가 올린 상품이면 구매·채팅 버튼을 숨긴다
const memberId = ref(null);
const loggingOut = ref(false);
const authFeedback = ref('');
const checkingSession = ref(true);
let sessionRequest;

const chatEvent = ref(null);
const chatNotifications = ref([]);
const purchaseNotifications = ref([]);
const sellerPurchaseNotificationTypes = new Set([
  'PURCHASE_REQUESTED', 'PURCHASE_PAID', 'PURCHASE_TRANSFER_DUE', 'PURCHASE_CANCEL_REQUESTED',
  'PURCHASE_WITHDRAWN', 'PURCHASE_COMPLETED', 'PURCHASE_SALE_CANCELED',
  'PURCHASE_ISSUE_SUBMITTED', 'PURCHASE_SALE_ISSUE_REJECTED', 'PURCHASE_SALE_ISSUE_REFUNDED',
]);
const tradeViewVersion = ref(0);
let openPurchaseNotification;
let refreshChatNotifications;
const socketVersion = ref(0);

watch(signedInAs, async (loginId, _previous, onCleanup) => {
  canManagePurchaseIssues.value = false;
  checkingAdminAccess.value = false;
  if (!loginId) return;
  checkingAdminAccess.value = true;
  const request = new AbortController();
  onCleanup(() => request.abort());
  try {
    const response = await fetch('/api/admin/purchase-issues/access', { cache: 'no-store', signal: request.signal });
    if (!response.ok) return;
    const access = await response.json();
    if (!request.signal.aborted) canManagePurchaseIssues.value = access.canManageIssues === true;
  } catch {
    // Keep the operator menu hidden until access can be verified.
  } finally {
    if (!request.signal.aborted) checkingAdminAccess.value = false;
  }
}, { flush: 'sync' });

watch(signedInAs, (loginId, _previous, onCleanup) => {
  chatEvent.value = null;
  chatNotifications.value = [];
  purchaseNotifications.value = [];
  if (!loginId) return;

  let socket;
  let stopPolling;
  let reconnectTimer;
  let retryDelay = 1000;
  let stopped = false;
  const lifetime = new AbortController();

  let notificationRequest = 0;
  async function loadNotifications() {
    const request = ++notificationRequest;
    try {
      const response = await fetch('/api/chat/rooms', {
        cache: 'no-store',
        signal: lifetime.signal,
      });
      if (!response.ok) return;
      const rooms = await response.json();
      if (stopped || request !== notificationRequest || !Array.isArray(rooms)) return;
      chatNotifications.value = rooms
        .filter(room => room.unreadCount > 0)
        .map(room => ({ roomId: String(room.roomId), nickname: room.otherMemberNickname }));
    } catch {
      // Keep the last successful list until the next refresh.
    }
  }

  let purchaseNotificationRequest = 0;
  async function loadPurchaseNotifications() {
    const request = ++purchaseNotificationRequest;
    try {
      const response = await fetch('/api/me/purchase-notifications', {
        cache: 'no-store',
        signal: lifetime.signal,
      });
      if (!response.ok) return;
      const notifications = await response.json();
      if (!stopped && request === purchaseNotificationRequest && Array.isArray(notifications)) {
        purchaseNotifications.value = notifications.map(notification => ({
          ...notification,
          destination: notification.type === 'PURCHASE_ISSUE_RESPONSE'
            ? '#/admin/purchase-issues'
            : sellerPurchaseNotificationTypes.has(notification.type) ? '#/trades/sales' : '#/trades',
        }));
      }
    } catch {
      // A reconnect or the next notification can refresh the list.
    }
  }

  openPurchaseNotification = async (notification) => {
    const { destination } = notification;
    if (window.location.hash === destination) tradeViewVersion.value += 1;
    else window.location.hash = destination;

    try {
      const response = await sessionPost(`/api/me/purchase-notifications/${notification.id}/read`, {
        signal: lifetime.signal,
      });
      if (!stopped && response.status === 204) {
        void loadPurchaseNotifications();
      }
    } catch {
      // The unread notification remains available if the update fails.
    }
  };

  refreshChatNotifications = loadNotifications;
  void loadPurchaseNotifications();
  void loadNotifications();
  const url = new URL('/ws', window.location.href);
  url.protocol = url.protocol === 'https:' ? 'wss:' : 'ws:';

  function connect() {
    socket = new WebSocket(url);
    socket.addEventListener('open', () => {
      if (stopped) return;
      retryDelay = 1000;
      socketVersion.value += 1;
      void loadPurchaseNotifications();
      void loadNotifications();
    });
    socket.addEventListener('message', ({ data }) => {
      if (stopped || typeof data !== 'string') return;
      let event;
      try {
        event = JSON.parse(data);
      } catch {
        return;
      }

      if (event?.type === 'PURCHASE_NOTIFICATION') {
        void loadPurchaseNotifications();
        return;
      }
      if (event?.type !== 'CHAT_MESSAGE' && event?.type !== 'CHAT_READ') return;
      const roomId = String(event.roomId);
      if (!/^[1-9][0-9]*$/.test(roomId)) return;

      chatEvent.value = { type: event.type, roomId };
      if (event.type === 'CHAT_MESSAGE') void loadNotifications();
    });
    socket.addEventListener('close', () => {
      if (stopped) return;
      reconnectTimer = window.setTimeout(connect, retryDelay);
      retryDelay = Math.min(retryDelay * 2, 30000);
    });
  }

  onCleanup(() => {
    stopped = true;
    refreshChatNotifications = undefined;
    openPurchaseNotification = undefined;
    lifetime.abort();
    window.clearTimeout(reconnectTimer);
    stopPolling?.();
    socket?.close();
  });
  if (realtimeTransport === 'polling') {
    stopPolling = startRealtimePolling(async () => {
      await Promise.all([loadNotifications(), loadPurchaseNotifications()]);
      if (!stopped) socketVersion.value += 1;
    });
  } else {
    connect();
  }
});


async function loadSession() {
  sessionRequest?.abort();
  const controller = new AbortController();
  sessionRequest = controller;

  try {
    const response = await fetch('/api/me', { cache: 'no-store', signal: controller.signal });
    if (controller.signal.aborted) return;
    if (response.status === 401) {
      signedInAs.value = '';
      nickname.value = '';
  memberId.value = null;
      return;
    }
    if (!response.ok) throw new Error('Session lookup failed');

    const member = await response.json();
    if (typeof member.loginId !== 'string' || !member.loginId) {
      throw new Error('Missing login ID');
    }
    if (!controller.signal.aborted) {
      nicknameSetupRequired.value = member.nicknameSetupRequired === true;
      loginProvider.value = member.loginProvider ?? 'LOCAL';
      passwordChangeAllowed.value = member.passwordChangeAllowed === true;
      signedInAs.value = member.loginId;
      nickname.value = member.nickname ?? '';
      memberId.value = member.memberId ?? null;
    }
  } catch {
    if (!controller.signal.aborted) {
      authFeedback.value = '로그인 상태를 확인하지 못했어요.';
    }
  } finally {
    if (sessionRequest === controller) {
      checkingSession.value = false;
      sessionRequest = undefined;
    }
  }
}

function signedIn(loginId) {
  signedInAs.value = loginId;
  nickname.value = '';
  memberId.value = null;
  authFeedback.value = '';
  if (loginProductId.value) window.location.hash = `#/products/${loginProductId.value}`;
  else if (loginRoomId.value) window.location.hash = `#/chat/${loginRoomId.value}`;
  else if (loginNext.value) window.location.hash = loginNext.value;
  else window.location.hash = '#/';
  void loadSession();
}

async function logout() {
  if (loggingOut.value) return;
  loggingOut.value = true;
  authFeedback.value = '';
  try {
    const response = await sessionPost('/api/logout');
    if (response.status !== 204) throw new Error('Logout failed');
    sessionRequest?.abort();
    signedInAs.value = '';
    nickname.value = '';
  memberId.value = null;
    openedRoom.value = null;
    window.location.hash = loginHash;
  } catch {
    authFeedback.value = '로그아웃하지 못했어요. 다시 시도해 주세요.';
  } finally {
    loggingOut.value = false;
  }
}
if (new URLSearchParams(window.location.search).has('paymentResult') && !window.location.hash) {
  window.history.replaceState(null, '', `${window.location.pathname}${window.location.search}#/trades`);
}
const currentHash = ref(window.location.hash);
const isAdminRoute = computed(() => currentHash.value.startsWith('#/admin/purchase-issues')
  || ['#/admin/products', '#/admin/members'].includes(currentHash.value));
watch([currentHash, canManagePurchaseIssues], () => {
  if (canManagePurchaseIssues.value && !isAdminRoute.value) {
    window.location.replace('#/admin/purchase-issues');
  }
}, { flush: 'sync' });
const memberProfile = ref(null);
const publicProductId = computed(() => currentHash.value.match(/^#\/products\/([1-9][0-9]*)$/)?.[1]);
const loginProductId = computed(() => currentHash.value.match(/^#\/login\?product=([1-9][0-9]*)$/)?.[1]);
const loginRoomId = computed(() => currentHash.value.match(/^#\/login\?room=([1-9][0-9]*)$/)?.[1]);
// 판매하기·채팅·내 거래는 로그인한 회원만 쓴다. 로그인하지 않았으면 로그인 화면으로 보내고, 로그인하면 원래 가려던 곳으로 돌아간다
const memberOnlyHash = hash => hash === '#/sell' || /^#\/(chat|trades)(\/|$)/.test(hash);
const loginNext = computed(() => {
  const next = currentHash.value.match(/^#\/login\?next=(.+)$/)?.[1];
  const hash = next && `#/${decodeURIComponent(next)}`;
  return hash && memberOnlyHash(hash) ? hash : '';
});
watch([currentHash, checkingSession, signedInAs], ([hash, checking, loginId]) => {
  if (!checking && !loginId && memberOnlyHash(hash)) {
    window.location.replace(`#/login?next=${encodeURIComponent(hash.slice(2))}`);
  }
}, { immediate: true });
const chatRoomId = computed(() => currentHash.value.match(/^#\/chat\/([1-9][0-9]*)$/)?.[1]);
const currentRoom = computed(() => {
  const room = openedRoom.value;
  return room && room.id === chatRoomId.value && room.loginId === signedInAs.value ? room : null;
});

function refreshAfterRead() {
  void refreshChatNotifications?.();
}

function openChatRoom(room) {
  openedRoom.value = { ...room, loginId: signedInAs.value };
  window.location.hash = `#/chat/${room.id}`;
}

const detailId = computed(() => currentHash.value.match(/^#\/my\/sales\/([1-9][0-9]*)$/)?.[1]);
const salesPage = computed(() => currentHash.value === salesHash || Boolean(detailId.value));

function syncLocation() {
  memberProfile.value = null;
  currentHash.value = window.location.hash;
  if (publicProductId.value || chatRoomId.value) window.scrollTo(0, 0);
}

onMounted(() => {
  window.addEventListener('hashchange', syncLocation);
  void loadSession();
});
onUnmounted(() => {
  window.removeEventListener('hashchange', syncLocation);
  clearTimeout(toastTimeout);
  sessionRequest?.abort();
});
</script>

<template>
  <TripHeader v-if="!checkingSession && !checkingAdminAccess && !canManagePurchaseIssues && !isAdminRoute" :current-hash="currentHash" :signed-in-as="signedInAs" :nickname="nickname"
               :login-provider="loginProvider" :checking-session="checkingSession" :logging-out="loggingOut"
              :chat-notifications="chatNotifications" :purchase-notifications="purchaseNotifications"
              :can-manage-purchase-issues="canManagePurchaseIssues"
              @purchase-notification-opened="openPurchaseNotification?.($event)" @logout="logout" />
  <div v-if="toastNotice" class="tp-toast" :class="`tp-toast-${toastKind}`" role="status">
    <span class="tp-toast-icon" aria-hidden="true"><CourseIcon :name="toastKind === 'error' ? 'info' : toastKind === 'neutral' ? 'minus' : 'check'" :size="20" /></span>
    <span class="tp-toast-text"><b>{{ toastNotice.split('\n')[0] }}</b><span v-if="toastNotice.includes('\n')">{{ toastNotice.split('\n')[1] }}</span></span>
    <button v-if="toastRetry" type="button" class="tp-toast-retry" @click="retryToast">다시 시도</button>
    <button type="button" class="tp-toast-close" aria-label="알림 닫기" @click="toastNotice = ''"><CourseIcon name="close" :size="16" /></button>
  </div>
  <ConfirmDialog />
  <p v-if="authFeedback" class="container signup-error" role="alert">{{ authFeedback }}</p>
  <p v-if="checkingSession || checkingAdminAccess" class="container session-loading" role="status">로그인 정보를 확인하고 있어요.</p>
  <KakaoNicknameSetup v-else-if="signedInAs && nicknameSetupRequired" @completed="nicknameConfigured" @expired="signedInAs = ''; nicknameSetupRequired = false; currentHash = loginHash;" />
  <AdminShell v-else-if="canManagePurchaseIssues || isAdminRoute"
              :current-hash="isAdminRoute ? currentHash : '#/admin/purchase-issues'" :signed-in-as="signedInAs" :nickname="nickname"
              :checking-session="checkingSession || checkingAdminAccess" :logging-out="loggingOut"
              :can-manage="canManagePurchaseIssues" :version="adminVersion" @logout="logout">
    <AdminModeration v-if="['#/admin/products', '#/admin/members'].includes(currentHash)"
                     :key="signedInAs + currentHash" :mode="currentHash.endsWith('/products') ? 'products' : 'members'"
                     :signed-in-as="signedInAs" :checking-session="checkingSession"
                     @updated="adminVersion++" @purchase-notice="showToast" />
    <PurchaseIssueModeration v-else :key="signedInAs"
                             :signed-in-as="signedInAs" :checking-session="checkingSession" @purchase-notice="showToast"
                             :initial-request-id="adminParams.get('requestId') || ''" :initial-filter="adminParams.get('filter') || ''"
                             @updated="adminVersion++" />
  </AdminShell>
  <SellListing v-else-if="currentHash === sellHash" />
  <PostBoard v-else-if="currentHash === boardHash" />
  <MemberSignup v-else-if="currentHash === signupHash" />
  <MemberLogin v-else-if="currentHash === loginHash || currentHash === '#/login?kakao=failed' || loginProductId || loginRoomId || loginNext"
               :kakao-failed="currentHash === '#/login?kakao=failed'" @signed-in="signedIn" />
  <main v-else-if="salesPage || currentHash === profileHash || currentHash === passwordHash || currentHash === withdrawalHash" class="container mp-page">
    <h1 class="mp-hidden">내 계정</h1>
    <p v-if="checkingSession" role="status">로그인 상태를 확인 중이에요.</p>
    <section v-else-if="!signedInAs" class="message">
      <p>판매 내역을 보려면 로그인해 주세요.</p>
      <a :href="loginHash">로그인</a>
    </section>
    <MyPageShell v-else :login-id="signedInAs" :nickname="nickname" :login-provider="loginProvider" :preview="nicknamePreview" :tab="salesPage ? 'sales' : 'profile'">
      <MyListingDetail v-if="detailId" :key="detailId" :listing-id="detailId" />
      <MySales v-else-if="currentHash === salesHash" />
      <MemberWithdrawal v-else-if="currentHash === withdrawalHash" :login-provider="loginProvider" @withdrawn="accountWithdrawn" />
      <MemberProfile v-else :key="signedInAs" :login-id="signedInAs" :nickname="nickname" :login-provider="loginProvider" :password-change-allowed="passwordChangeAllowed" :open-password="currentHash === passwordHash"
                     @updated="nickname = $event" @preview="nicknamePreview = $event" @password-changed="passwordChanged" />
    </MyPageShell>
  </main>
  <CourseRecommend v-else-if="currentHash === '#/courses' || currentHash.startsWith('#/courses?')" :signed-in-as="signedInAs" :checking-session="checkingSession" />
  <SavedCourses v-else-if="currentHash === '#/courses/saved'" :signed-in-as="signedInAs" :checking-session="checkingSession" />
  <CourseAlerts v-else-if="currentHash === '#/courses/alerts'" :signed-in-as="signedInAs" :checking-session="checkingSession" />
  <LlmDashboard v-else-if="currentHash === '#/dev/llm'" :signed-in-as="signedInAs" :checking-session="checkingSession" />
  <PreviewTab v-else-if="chatRoomId || ['#/courses', '#/courses/saved', '#/chat', '#/trades', '#/trades/sales'].includes(currentHash)"
              :key="`${signedInAs}:${currentHash}:${currentHash.startsWith('#/trades') ? tradeViewVersion : 0}`" :route="chatRoomId ? '#/chat' : currentHash" :room="currentRoom"
              :room-id="chatRoomId" :chat-event="chatEvent" :socket-version="socketVersion"
              @messages-read="refreshAfterRead" @purchase-notice="showToast"
              @profile-opened="memberProfile = $event" />
  <ProductDetail v-else-if="publicProductId" :key="publicProductId" :product-id="publicProductId"
                 :signed-in="Boolean(signedInAs)" :checking-session="checkingSession" :my-member-id="memberId"
                 @chat-opened="openChatRoom" @purchase-notice="showToast"
                 @profile-opened="memberProfile = $event" />
  <ListingHome v-else v-model:view="listingView" />
  <PublicMemberProfile v-if="memberProfile && !checkingSession && !checkingAdminAccess && !canManagePurchaseIssues" v-bind="memberProfile"
                       :signed-in="Boolean(signedInAs)" @close="memberProfile = null"
                       @chat-opened="openChatRoom" />
</template>
