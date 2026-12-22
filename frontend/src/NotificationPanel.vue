<script setup>
import ShortcutArt from './ShortcutArt.vue';
import { onMounted, onUnmounted, ref, watch } from 'vue';
import { sessionPost } from './security.js';
import { computed } from 'vue';
import CourseIcon from './CourseIcon.vue';
import CourseArt from './CourseArt.vue';
import { sceneOfListing } from './myListing.js';
import './NotificationPanel.css';

// 받은 코스 알림 목록. 코스 알림 화면에 보인다. manageLink가 false면 "코스 알림 관리" 링크를 숨긴다
// hideEmpty: 헤더 종 패널처럼 위에 다른 알림 안내가 있으면 "새 알림이 없어요"를 따로 보이지 않는다
const props = defineProps({ open: Boolean, manageLink: { type: Boolean, default: true }, hideEmpty: Boolean, showPastLabel: Boolean, limit: { type: Number, default: Infinity } });
const emit = defineEmits(['unread', 'navigate', 'loaded']);

const items = ref([]);
const unreadItems = computed(() => items.value.filter(item => !item.read).slice(0, props.limit));
const pastItems = computed(() => items.value.filter(item => item.read).slice(0, Math.max(0, props.limit - unreadItems.value.length)));
// 「상품명」 · 강릉 · 1박 2일 · 바다 에서 상품명은 빼고 조건만 보인다
const bodyOf = item => (item.body.startsWith('「') ? item.body.split(' · ').slice(1).join(' · ') || item.body : item.body);
const sceneOf = item => sceneOfListing({ title: `${item.title} ${item.body}` });
const unreadCount = ref(0);
const status = ref('loading');
let timer = null;
let controller = null;

function setUnread(count) {
  unreadCount.value = Math.max(0, count);
  emit('unread', unreadCount.value);
}

async function load() {
  controller?.abort();
  controller = new AbortController();
  try {
    const response = await fetch('/api/notifications', { cache: 'no-store', signal: controller.signal });
    if (!response.ok) throw new Error('notifications failed');
    const data = await response.json();
    items.value = data.items;
    emit('loaded', data.items.length);
    setUnread(data.unreadCount);
    status.value = 'ready';
  } catch (error) {
    if (error.name !== 'AbortError') status.value = 'error';
  }
}

async function openItem(item) {
  if (!item.read) {
    item.read = true;
    setUnread(unreadCount.value - 1);
    await sessionPost(`/api/notifications/${item.id}/read`).catch(() => {});
  }
  emit('navigate');
  if (item.link) window.location.hash = item.link;
}

async function readAll() {
  items.value.forEach(item => { item.read = true; });
  setUnread(0);
  await sessionPost('/api/notifications/read-all').catch(() => {});
}

// 방금, N분 전, N시간 전, 그보다 오래되면 날짜
function ago(createdAt) {
  const minutes = Math.floor((Date.now() - new Date(`${createdAt}:00+09:00`).getTime()) / 60000);
  if (minutes < 1) return '방금';
  if (minutes < 60) return `${minutes}분 전`;
  if (minutes < 24 * 60) return `${Math.floor(minutes / 60)}시간 전`;
  return createdAt.slice(5, 10).replace('-', '.');
}

watch(() => props.open, open => { if (open) void load(); });
onMounted(() => {
  void load();
  // 새 알림이 오면 종 아이콘 숫자가 바뀌도록 30초마다 확인한다. 다른 탭을 보고 있을 때는 건너뛴다
  timer = setInterval(() => { if (document.visibilityState === 'visible') void load(); }, 30000);
});
onUnmounted(() => {
  clearInterval(timer);
  controller?.abort();
  emit('unread', 0);
});
</script>

<template>
  <div class="trip-notices" :class="{ 'trip-notices-has-items': items.length }">
    <p v-if="status === 'error' && !items.length" class="trip-feed-empty">알림을 불러오지 못했어요.</p>
    <p v-else-if="status === 'loading' && !items.length" class="trip-feed-empty">알림을 불러오는 중이에요.</p>
    <p v-else-if="!items.length && !hideEmpty" class="trip-feed-empty">새 알림이 없어요.</p>
    <template v-else-if="!items.length" />
    <template v-else>
      <button v-if="unreadCount" type="button" class="trip-notices-readall" @click="readAll">모두 읽음</button>
      <ul v-if="unreadItems.length" class="trip-feed">
        <li v-for="item in unreadItems" :key="item.id">
          <button type="button" class="trip-feed-item unread" @click="openItem(item)">
            <span class="trip-feed-thumb"><ShortcutArt kind="AI" /><i class="trip-feed-badge"><CourseIcon name="sparkle" :size="15" /></i></span>
            <span class="trip-feed-text">
              <b>{{ item.title }}</b>
              <span>{{ bodyOf(item) }}</span>
              <small>{{ ago(item.createdAt) }}</small>
            </span>
          </button>
        </li>
      </ul>
      <p v-if="pastItems.length && showPastLabel" class="trip-feed-label">지난 알림</p>
      <ul v-if="pastItems.length" class="trip-feed">
        <li v-for="item in pastItems" :key="item.id">
          <button type="button" class="trip-feed-item" @click="openItem(item)">
            <span class="trip-feed-thumb"><ShortcutArt kind="AI" /><i class="trip-feed-badge"><CourseIcon name="bell" :size="15" /></i></span>
            <span class="trip-feed-text">
              <b>{{ item.title }}</b>
              <span>{{ bodyOf(item) }}</span>
              <small>{{ ago(item.createdAt) }}</small>
            </span>
          </button>
        </li>
      </ul>
    </template>
    <a v-if="manageLink" href="#/courses/alerts" class="trip-notices-manage" @click="emit('navigate')">코스 알림 관리<CourseIcon name="chevronRight" :size="16" /></a>
  </div>
</template>
