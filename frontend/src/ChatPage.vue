<script setup>
import ShortcutArt from './ShortcutArt.vue';
import { computed, onMounted, onUnmounted, reactive, ref, watch } from 'vue';
import { kstParts, sceneOfListing } from './myListing.js';
import ChatMessages from './ChatMessages.vue';
import CourseArt from './CourseArt.vue';
import './ChatPage.css';

// 채팅 화면: 왼쪽은 대화 목록(전체·구매·판매·안 읽음), 오른쪽은 고른 대화방이다.
const props = defineProps({
  roomId: String,
  room: { type: Object, default: null },
  chatEvent: Object,
  socketVersion: Number,
});
const emit = defineEmits(['messages-read', 'purchase-notice', 'profile-opened']);

const rooms = ref([]);
const inboxStatus = ref('loading');
const filter = ref('all');
const failedPhotos = reactive(new Set());
const lifetime = new AbortController();
const filters = [
  { key: 'all', label: '전체' },
  { key: 'buy', label: '구매' },
  { key: 'sell', label: '판매' },
  { key: 'unread', label: '안 읽음' },
];
const statusLabels = { ON_SALE: '판매 중', RESERVED: '예약 중', SOLD: '거래 완료' };
const statusLabel = status => statusLabels[status] ?? '판매 종료';

const visibleRooms = computed(() => rooms.value.filter(entry => {
  if (filter.value === 'buy') return entry.myRole === 'BUYER';
  if (filter.value === 'sell') return entry.myRole === 'SELLER';
  if (filter.value === 'unread') return entry.unreadCount > 0;
  return true;
}));
const selectedRoom = computed(() => {
  const entry = rooms.value.find(item => String(item.roomId) === props.roomId);
  if (entry) {
    return {
      productId: entry.productId, title: entry.productTitle, otherMemberNickname: entry.otherMemberNickname,
      myRole: entry.myRole, productStatus: entry.productStatus, otherMemberId: entry.otherMemberId,
    };
  }
  // 상품 상세에서 막 연 방은 목록에 올라오기 전일 수 있다. 내가 구매 희망자인 경우다
  return props.room && { ...props.room, otherMemberNickname: props.room.sellerNickname, otherMemberId: props.room.sellerId, myRole: 'BUYER' };
});

// 방금, 오늘이면 "오전 9:18", 올해면 "12월 20일", 그 밖에는 연도까지
function listTime(value) {
  const t = kstParts(value);
  if (!t) return '';
  const now = kstParts(new Date().toISOString());
  if (Date.now() - new Date(value).getTime() < 60000) return '방금';
  if (t.ymd === now.ymd) return `${t.hour < 12 ? '오전' : '오후'} ${t.hour % 12 || 12}:${String(t.minute).padStart(2, '0')}`;
  return t.ymd.slice(0, 4) === now.ymd.slice(0, 4) ? `${t.month}월 ${t.day}일` : `${t.ymd.slice(0, 4)}년 ${t.month}월 ${t.day}일`;
}
const hasPhoto = entry => Boolean(entry.productThumbnailUrl) && !failedPhotos.has(entry.productThumbnailUrl);

let roomRequest = 0;
async function loadRooms() {
  const request = ++roomRequest;
  try {
    const response = await fetch('/api/chat/rooms', { cache: 'no-store', signal: lifetime.signal });
    if (lifetime.signal.aborted || request !== roomRequest) return;
    if (response.status === 401) {
      rooms.value = [];
      inboxStatus.value = 'login';
      return;
    }
    if (!response.ok) throw new Error('Chat list request failed');
    const result = await response.json();
    if (lifetime.signal.aborted || request !== roomRequest) return;
    rooms.value = result;
    inboxStatus.value = 'ready';
  } catch {
    if (!lifetime.signal.aborted && request === roomRequest) inboxStatus.value = 'error';
  }
}
function refreshAfterRead() {
  void loadRooms();
  emit('messages-read');
}

onMounted(loadRooms);
watch([() => props.chatEvent, () => props.socketVersion], ([event, version], [, previousVersion]) => {
  if (version !== previousVersion || event?.type === 'CHAT_MESSAGE') void loadRooms();
});
onUnmounted(() => lifetime.abort());
</script>

<template>
  <main class="container cp">
    <h1 class="cp-hidden">채팅</h1>
    <div class="cp-shell" :class="{ 'cp-has-room': roomId }">
      <aside class="cp-list" aria-label="대화 목록">
        <h2>채팅</h2>
        <div class="cp-filters" role="group" aria-label="대화 거르기">
          <button v-for="item in filters" :key="item.key" type="button" :aria-pressed="filter === item.key" @click="filter = item.key">{{ item.label }}</button>
        </div>
        <p v-if="inboxStatus === 'loading'" class="cp-note" role="status">대화 목록을 불러오는 중이에요.</p>
        <p v-else-if="inboxStatus === 'login'" class="cp-note"><a href="#/login">로그인</a>하면 내 대화를 볼 수 있어요.</p>
        <div v-else-if="inboxStatus === 'error'" class="cp-note" role="alert">
          <p>대화 목록을 불러오지 못했어요.</p>
          <button type="button" class="cp-retry" @click="loadRooms">다시 시도</button>
        </div>
        <p v-else-if="rooms.length === 0" class="cp-note">아직 대화가 없어요.</p>
        <p v-else-if="visibleRooms.length === 0" class="cp-note">{{ filter === 'unread' ? '안 읽은 대화가 없어요.' : '이 구분의 대화가 없어요.' }}</p>
        <ul v-else class="cp-rooms">
          <li v-for="entry in visibleRooms" :key="entry.roomId">
            <a :href="`#/chat/${entry.roomId}`" :aria-current="String(entry.roomId) === roomId ? 'page' : undefined">
              <span class="cp-thumb">
                <img v-if="hasPhoto(entry)" :src="entry.productThumbnailUrl" alt="" loading="lazy" @error="failedPhotos.add(entry.productThumbnailUrl)">
                <ShortcutArt v-else :kind="entry.productType || 'STAY'" />
              </span>
              <span class="cp-room-text">
                <span class="cp-room-top"><b>{{ entry.otherMemberNickname }}</b><time v-if="entry.lastMessageAt" :datetime="entry.lastMessageAt">{{ listTime(entry.lastMessageAt) }}</time></span>
                <span class="cp-room-product"><em :class="`cp-chip cp-chip-${(entry.productStatus || '').toLowerCase()}`">{{ statusLabel(entry.productStatus) }}</em>{{ entry.productTitle }}</span>
                <span class="cp-room-last">{{ entry.lastMessage || '대화를 시작해 보세요' }}</span>
              </span>
              <span v-if="entry.unreadCount > 0" class="cp-unread" :aria-label="`안 읽은 메시지 ${entry.unreadCount}개`">{{ entry.unreadCount }}</span>
            </a>
          </li>
        </ul>
      </aside>
      <ChatMessages v-if="roomId" :key="roomId" :room-id="roomId" :room="selectedRoom"
                    :chat-event="chatEvent" :socket-version="socketVersion" @messages-updated="loadRooms"
                    @messages-read="refreshAfterRead" @purchase-notice="emit('purchase-notice', $event)"
                    @profile-opened="emit('profile-opened', $event)" />
      <section v-else class="cp-empty">
        <h2>대화를 선택해 주세요</h2>
        <p>왼쪽 목록에서 대화를 고르면 여기에 나와요.</p>
      </section>
    </div>
  </main>
</template>
