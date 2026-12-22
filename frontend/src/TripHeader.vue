<script setup>
import ShortcutArt from './ShortcutArt.vue';
import { computed, onMounted, onUnmounted, ref, watch } from 'vue';
import logo from './assets/tripit-logo.png';
import './TripHeader.css';
import NotificationPanel from './NotificationPanel.vue';
import CourseIcon from './CourseIcon.vue';
import CourseArt from './CourseArt.vue';
import { sceneOfListing } from './myListing.js';

const props = defineProps({
  currentHash: String,
  signedInAs: String,
  loginProvider: { type: String, default: 'LOCAL' },
  nickname: String,
  checkingSession: Boolean,
  loggingOut: Boolean,
  canManagePurchaseIssues: Boolean,
  chatNotifications: { type: Array, default: () => [] },
  purchaseNotifications: { type: Array, default: () => [] },
});
const emit = defineEmits(['logout', 'purchase-notification-opened']);
const notificationCount = computed(() => props.chatNotifications.length + props.purchaseNotifications.length);

function openPurchase(notification) {
  closePanel();
  emit('purchase-notification-opened', notification);
}

const tabs = computed(() => props.currentHash?.startsWith('#/admin/') ? [
  { path: '#/', label: '서비스로 돌아가기' },
] : [
  { path: '#/', label: '양도 상품' },
  { path: '#/courses', label: '코스 추천' },
  { path: '#/sell', label: '판매하기' },
  { path: '#/chat', label: '채팅' },
  { path: '#/trades', label: '내 거래' },
]);
// 판매하기·채팅·내 거래는 로그인한 회원만 쓴다. 로그인하지 않았으면 탭이 로그인 화면으로 간다
const memberOnlyTabs = ['#/sell', '#/chat', '#/trades'];
const hrefOf = path => (!props.signedInAs && !props.checkingSession && memberOnlyTabs.includes(path) ? `#/login?next=${path.slice(2)}` : path);
const openPanel = ref('');
const controls = ref();
const bell = ref();
const profile = ref();
const courseUnread = ref(0);
const courseItemCount = ref(0);
// 알림은 처음에 5개까지만 보이고 '더 보기'를 누르면 모두 보인다
const firstLimit = 5;
const expanded = ref(false);
const limit = computed(() => (expanded.value ? Infinity : firstLimit));
const shownPurchases = computed(() => props.purchaseNotifications.slice(0, limit.value));
const shownChats = computed(() => props.chatNotifications.slice(0, limit.value - shownPurchases.value.length));
const courseLimit = computed(() => limit.value - shownPurchases.value.length - shownChats.value.length);
const hiddenCount = computed(() => Math.max(0, notificationCount.value + courseItemCount.value - firstLimit));
const sceneOf = title => sceneOfListing({ title });
// 종 아이콘 숫자: 채팅, 구매, 코스 알림을 모두 합친 안 읽은 알림 수
const totalNotifications = computed(() => notificationCount.value + courseUnread.value);
const activeTab = computed(() => {
  const hash = props.currentHash || '#/';
  if (hash.startsWith('#/admin/purchase-issues')) return '#/admin/purchase-issues';
  if (hash.startsWith('#/products/')) return '#/';
  if (hash.startsWith('#/chat/')) return '#/chat';
  if (hash === '#/trades/sales') return '#/trades';
  // 코스 추천, 저장한 코스, 코스 알림(#/courses?alert=… 포함)은 모두 '코스 추천' 탭이다
  return hash.startsWith('#/courses') ? '#/courses' : hash;
});
const displayName = computed(() => props.nickname || props.signedInAs || '프로필');

watch(() => openPanel.value, panel => { if (panel !== 'notifications') expanded.value = false; });

function toggle(panel) {
  openPanel.value = openPanel.value === panel ? '' : panel;
}

function closePanel() {
  openPanel.value = '';
}

function outsideClick(event) {
  if (!controls.value?.contains(event.target)) closePanel();
}

function escape(event) {
  if (event.key !== 'Escape' || !openPanel.value) return;
  const trigger = openPanel.value === 'notifications' ? bell.value : profile.value;
  closePanel();
  trigger?.focus();
}

onMounted(() => {
  document.addEventListener('click', outsideClick);
  document.addEventListener('keydown', escape);
  window.addEventListener('hashchange', closePanel);
});
onUnmounted(() => {
  document.removeEventListener('click', outsideClick);
  document.removeEventListener('keydown', escape);
  window.removeEventListener('hashchange', closePanel);
});
</script>

<template>
  <header class="trip-header">
    <div class="trip-header-row">
      <a href="#/" class="trip-brand" aria-label="Trip:It 홈" @click="closePanel">
        <img :src="logo" alt="Trip:It" width="132" />
      </a>
      <nav class="trip-nav" aria-label="주 메뉴">
        <a v-for="tab in tabs" :key="tab.path" :href="hrefOf(tab.path)"
           :aria-current="activeTab === tab.path ? 'page' : undefined"
           @click="closePanel">{{ tab.label }}</a>
      </nav>
      <span v-if="currentHash?.startsWith('#/admin/')" class="trip-selected">운영자</span>
      <div ref="controls" class="trip-controls">
        <!-- 로그인하지 않았으면 알림과 프로필 대신 로그인 | 회원가입만 보인다 -->
        <p v-if="!signedInAs && !checkingSession" class="trip-auth">
          <a href="#/login" class="trip-auth-login" :class="{ 'trip-auth-on': currentHash?.startsWith('#/login') }" @click="closePanel">로그인</a><a href="#/signup" class="trip-auth-signup" :class="{ 'trip-auth-soft': currentHash?.startsWith('#/login') }" @click="closePanel">회원가입</a>
        </p>
        <template v-else>
        <button ref="bell" type="button" class="trip-trigger trip-bell"
                :aria-label="totalNotifications ? `알림 ${totalNotifications}건` : '알림'" :aria-expanded="openPanel === 'notifications'"
                aria-controls="trip-notifications" @click="toggle('notifications')">
          <svg viewBox="0 0 24 24" width="19" height="19" fill="none" stroke="currentColor"
               stroke-width="1.7" stroke-linecap="round" stroke-linejoin="round" aria-hidden="true">
            <path d="M18 8a6 6 0 0 0-12 0c0 7-3 7-3 9h18c0-2-3-2-3-9M10 21h4" />
          </svg>
          <span v-if="totalNotifications" class="trip-bell-count" aria-hidden="true">{{ totalNotifications > 9 ? '9+' : totalNotifications }}</span>
        </button>
        <button ref="profile" type="button" class="trip-trigger trip-profile"
                :aria-expanded="openPanel === 'profile'" aria-controls="trip-profile"
                @click="toggle('profile')">
          <span class="trip-avatar" aria-hidden="true">{{ displayName.slice(0, 1) }}</span>
          <span class="trip-profile-name">{{ displayName }}</span>
          <svg viewBox="0 0 16 16" width="14" height="14" fill="none" stroke="currentColor"
               stroke-width="1.5" aria-hidden="true"><path :d="openPanel === 'profile' ? 'm4 10 4-4 4 4' : 'm4 6 4 4 4-4'" /></svg>
        </button>
        </template>

        <section v-show="openPanel === 'notifications'" id="trip-notifications"
                 class="trip-panel trip-panel-notices" aria-labelledby="trip-notification-title">
          <div class="trip-np-body">
            <h2 id="trip-notification-title">알림</h2>
            <p v-if="checkingSession" class="trip-feed-empty">로그인 상태를 확인 중이에요.</p>
            <p v-else-if="!signedInAs" class="trip-feed-empty">로그인 후 알림을 확인할 수 있어요.</p>
            <ul v-else-if="notificationCount" class="trip-feed">
              <li v-for="notification in shownPurchases" :key="`purchase-${notification.id}`">
                <a :href="notification.destination" class="trip-feed-item unread" @click.prevent="openPurchase(notification)">
                  <span class="trip-feed-thumb"><ShortcutArt kind="TICKET" /><i class="trip-feed-badge"><CourseIcon name="wallet" :size="15" /></i></span>
                  <span class="trip-feed-text">
                    <b>{{ notification.title }}</b>
                    <span v-if="notification.productTitle">{{ notification.productTitle }}</span>
                  </span>
                </a>
              </li>
              <li v-for="notification in shownChats" :key="`chat-${notification.roomId}`">
                <a :href="`#/chat/${notification.roomId}`" class="trip-feed-item unread" @click="closePanel">
                  <span class="trip-feed-thumb"><ShortcutArt kind="STAY" /><i class="trip-feed-badge"><CourseIcon name="chat" :size="15" /></i></span>
                  <span class="trip-feed-text">
                    <b>{{ notification.nickname ? `${notification.nickname}님이 메시지를 보냈어요.` : '새 채팅 메시지가 왔어요.' }}</b>
                    <span>채팅에서 확인해 보세요</span>
                  </span>
                </a>
              </li>
            </ul>
            <NotificationPanel v-if="signedInAs && !checkingSession" :open="openPanel === 'notifications'" :manage-link="false" hide-empty
                               :show-past-label="true" :limit="courseLimit" @unread="courseUnread = $event" @loaded="courseItemCount = $event" @navigate="closePanel" />
            <button v-if="!expanded && hiddenCount" type="button" class="trip-more" @click.stop="expanded = true">더 보기<em>{{ hiddenCount }}</em></button>
            <div v-if="signedInAs && !checkingSession && !notificationCount && !courseItemCount" class="trip-np-empty">
              <span><CourseIcon name="bell" :size="30" /></span>
              <b>새 알림이 없어요</b>
              <p>구매 요청이나 새 코스가 생기면<br>여기에서 알려 드려요.</p>
            </div>
          </div>
          <a v-if="signedInAs && !checkingSession" href="#/courses/alerts" class="trip-panel-foot" @click="closePanel"><CourseIcon name="sliders" :size="18" />코스 알림 관리</a>
        </section>

        <section v-show="openPanel === 'profile'" id="trip-profile"
                 class="trip-panel trip-panel-profile" aria-labelledby="trip-profile-title">
          <h2 id="trip-profile-title" class="trip-sr">프로필</h2>
          <p v-if="checkingSession" class="trip-np-body">로그인 상태를 확인 중이에요.</p>
          <template v-else-if="signedInAs">
            <div class="trip-pf-art" aria-hidden="true">
              <svg viewBox="0 0 280 120" preserveAspectRatio="xMidYMid slice">
                <rect width="280" height="120" fill="#f9c4a6" />
                <circle cx="214" cy="40" r="24" fill="#fbdcc0" />
                <path d="M0 76 C50 50 96 50 140 66 C190 84 230 58 280 46 V120 H0Z" fill="#eda285" />
                <rect y="88" width="280" height="32" fill="#d9806a" />
                <path d="M182 98h54M214 108h38" stroke="#f9c4a6" stroke-width="3" stroke-linecap="round" />
                <path d="M36 88h42l-6 11H42z" fill="#364562" />
                <path d="M57 44v43L38 82zM59 54l18 28H59z" fill="#fff6ee" />
              </svg>
            </div>
            <div class="trip-pf-id">
              <span class="trip-pf-avatar" aria-hidden="true">{{ displayName.slice(0, 1) }}</span>
              <b>{{ displayName }}</b>
              <small>{{ loginProvider === 'KAKAO' ? '카카오 계정' : signedInAs }}</small>
            </div>
            <div class="trip-pf-menu">
              <a href="#/my/profile" class="trip-pf-row" @click="closePanel"><span class="trip-pf-icon"><CourseIcon name="smile" :size="20" /></span>내 정보<CourseIcon name="chevronRight" :size="18" /></a>
              <a v-if="!canManagePurchaseIssues" href="#/my/sales" class="trip-pf-row" @click="closePanel"><span class="trip-pf-icon"><CourseIcon name="ticket" :size="20" /></span>내 판매 내역<CourseIcon name="chevronRight" :size="18" /></a>
              <a v-if="canManagePurchaseIssues" href="#/admin/purchase-issues" class="trip-pf-row" @click="closePanel"><span class="trip-pf-icon"><CourseIcon name="shield" :size="20" /></span>운영자 센터<CourseIcon name="chevronRight" :size="18" /></a>
            </div>
            <button type="button" class="trip-panel-foot" :disabled="loggingOut" @click="$emit('logout')"><CourseIcon name="exit" :size="18" />로그아웃</button>
          </template>
          <div v-else class="trip-np-body">
            <a href="#/login" class="trip-pf-row" @click="closePanel">로그인<CourseIcon name="chevronRight" :size="18" /></a>
            <a href="#/signup" class="trip-pf-row" @click="closePanel">회원가입<CourseIcon name="chevronRight" :size="18" /></a>
          </div>
        </section>
      </div>
    </div>
  </header>
</template>

<style scoped>
.trip-bell { position: relative; }
.trip-bell-count {
  position: absolute;
  top: 2px;
  right: 2px;
  min-width: 16px;
  padding: 1px 3px;
  border-radius: 10px;
  background: #a43d1b;
  color: white;
  font-size: 11px;
  text-align: center;
}
</style>
