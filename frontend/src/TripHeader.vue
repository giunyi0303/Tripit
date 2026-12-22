<script setup>
import { computed, onMounted, onUnmounted, ref } from 'vue';
import logo from './assets/tripit-logo.png';
import './TripHeader.css';
import NotificationPanel from './NotificationPanel.vue';

const props = defineProps({
  currentHash: String,
  signedInAs: String,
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

const tabs = computed(() => props.canManagePurchaseIssues ? [
  { path: '#/admin/purchase-issues', label: '거래 문제 관리' },
  { path: '#/admin/products', label: '매물 관리' },
  { path: '#/admin/members', label: '회원 관리' },
] : [
  { path: '#/', label: '양도 상품' },
  { path: '#/courses', label: '코스 추천' },
  { path: '#/sell', label: '판매하기' },
  { path: '#/chat', label: '채팅' },
  { path: '#/trades', label: '내 거래' },
]);
const openPanel = ref('');
const controls = ref();
const bell = ref();
const profile = ref();
const courseUnread = ref(0);
const activeTab = computed(() => {
  const hash = props.currentHash || '#/';
  if (hash.startsWith('#/admin/purchase-issues')) return '#/admin/purchase-issues';
  if (hash.startsWith('#/products/')) return '#/';
  if (hash.startsWith('#/chat/')) return '#/chat';
  if (hash === '#/trades/sales') return '#/trades';
  return hash === '#/courses/saved' ? '#/courses' : hash;
});
const displayName = computed(() => props.nickname || props.signedInAs || '프로필');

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
        <a v-for="tab in tabs" :key="tab.path" :href="tab.path"
           :aria-current="activeTab === tab.path ? 'page' : undefined"
           @click="closePanel">{{ tab.label }}</a>
      </nav>
      <div ref="controls" class="trip-controls">
        <button ref="bell" type="button" class="trip-trigger trip-bell"
                :aria-label="notificationCount + courseUnread ? `알림 ${notificationCount + courseUnread}건` : '알림'" :aria-expanded="openPanel === 'notifications'"
                aria-controls="trip-notifications" @click="toggle('notifications')">
          <svg viewBox="0 0 24 24" width="19" height="19" fill="none" stroke="currentColor"
               stroke-width="1.7" stroke-linecap="round" stroke-linejoin="round" aria-hidden="true">
            <path d="M18 8a6 6 0 0 0-12 0c0 7-3 7-3 9h18c0-2-3-2-3-9M10 21h4" />
          </svg>
          <span v-if="notificationCount" class="trip-bell-count" aria-hidden="true">{{ notificationCount }}</span>
          <span v-if="courseUnread" class="trip-course-count" :aria-label="`코스 알림 ${courseUnread}개`">{{ courseUnread > 9 ? '9+' : courseUnread }}</span>
        </button>
        <button ref="profile" type="button" class="trip-trigger trip-profile"
                :aria-expanded="openPanel === 'profile'" aria-controls="trip-profile"
                @click="toggle('profile')">
          <span class="trip-avatar" aria-hidden="true">{{ displayName.slice(0, 1) }}</span>
          <span class="trip-profile-name">{{ displayName }}</span>
          <svg viewBox="0 0 16 16" width="14" height="14" fill="none" stroke="currentColor"
               stroke-width="1.5" aria-hidden="true"><path d="m4 6 4 4 4-4" /></svg>
        </button>

        <section v-show="openPanel === 'notifications'" id="trip-notifications"
                 class="trip-panel" aria-labelledby="trip-notification-title">
          <h2 id="trip-notification-title">알림</h2>
          <p v-if="checkingSession">로그인 상태를 확인 중이에요.</p>
          <p v-else-if="!signedInAs">로그인 후 알림을 확인할 수 있어요.</p>
          <template v-else-if="notificationCount">
            <a v-for="notification in purchaseNotifications" :key="notification.id"
               :href="notification.destination"
               class="trip-panel-action" @click.prevent="openPurchase(notification)">
              <strong v-if="notification.productTitle">{{ notification.productTitle }}<br></strong>
              {{ notification.title }}
            </a>
            <a v-for="notification in chatNotifications" :key="notification.roomId"
               :href="`#/chat/${notification.roomId}`" class="trip-panel-action"
               @click="closePanel">
              {{ notification.nickname ? `${notification.nickname}님이 메시지를 보냈어요.` : '새 채팅 메시지가 왔어요.' }}
            </a>
          </template>
          <p v-else>새 알림이 없어요.</p>
          <NotificationPanel v-if="signedInAs && !checkingSession" :open="openPanel === 'notifications'" hide-empty
                             @unread="courseUnread = $event" @navigate="closePanel" />
        </section>

        <section v-show="openPanel === 'profile'" id="trip-profile"
                 class="trip-panel" aria-labelledby="trip-profile-title">
          <h2 id="trip-profile-title">프로필</h2>
          <p v-if="checkingSession">로그인 상태를 확인 중이에요.</p>
          <template v-else-if="signedInAs">
            <div class="trip-identity">
              <span class="trip-avatar" aria-hidden="true">{{ displayName.slice(0, 1) }}</span>
              <div><b>{{ displayName }}</b><small>{{ signedInAs }}</small></div>
              <span class="trip-selected">선택됨</span>
            </div>
            <a href="#/my/profile" class="trip-panel-action" @click="closePanel">내 정보</a>
            <a v-if="!canManagePurchaseIssues" href="#/my/sales" class="trip-panel-action" @click="closePanel">내 판매 내역</a>
            <a v-if="canManagePurchaseIssues" href="#/admin/purchase-issues" class="trip-panel-action" @click="closePanel">거래 문제 관리</a>
            <button type="button" class="trip-panel-action" :disabled="loggingOut"
                    @click="$emit('logout')">로그아웃</button>
          </template>
          <template v-else>
            <a href="#/login" class="trip-panel-action" @click="closePanel">로그인</a>
            <a href="#/signup" class="trip-panel-action" @click="closePanel">회원가입</a>
          </template>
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
