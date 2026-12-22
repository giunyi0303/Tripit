<script setup>
import { computed, onMounted, onUnmounted, ref, watch } from 'vue';
import './Market.css';
import ChatMessages from './ChatMessages.vue';
import PurchaseRequests from './PurchaseRequests.vue';

const props = defineProps({
  route: { type: String, required: true },
  room: { type: Object, default: null },
  roomId: String,
  chatEvent: Object,
  socketVersion: Number,
});
const emit = defineEmits(['messages-read', 'purchase-notice', 'profile-opened']);
const courses = computed(() => props.route.startsWith('#/courses'));
const saved = computed(() => props.route === '#/courses/saved');

const rooms = ref([]);
const inboxStatus = ref('loading');
const lifetime = new AbortController();
const roomClock = new Intl.DateTimeFormat('ko-KR', {
  timeZone: 'Asia/Seoul', dateStyle: 'short', timeStyle: 'short',
});
const selectedRoom = computed(() => {
  const room = rooms.value.find(item => String(item.roomId) === props.roomId);
  return room ? {
    productId: room.productId,
    title: room.productTitle,
    otherMemberNickname: room.otherMemberNickname,
  } : props.room && {
    ...props.room,
    otherMemberNickname: props.room.sellerNickname,
  };
});

let roomRequest = 0;
function refreshAfterRead() {
  void loadRooms();
  emit('messages-read');
}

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

onMounted(() => {
  if (props.route === '#/chat') void loadRooms();
});
watch([() => props.chatEvent, () => props.socketVersion], ([event, version], [, previousVersion]) => {
  if (props.route === '#/chat' && (version !== previousVersion || event?.type === 'CHAT_MESSAGE')) {
    void loadRooms();
  }
});
onUnmounted(() => lifetime.abort());
</script>

<template>
  <main v-if="courses" class="market-container market-page">
    <h1>{{ saved ? '저장한 코스' : 'AI 맞춤 여행 코스 추천' }}</h1>
    <nav class="account-tabs" aria-label="코스 메뉴">
      <a href="#/courses" :aria-current="!saved ? 'page' : undefined">코스 추천</a>
      <a href="#/courses/saved" :aria-current="saved ? 'page' : undefined">저장한 코스</a>
    </nav>
    <section v-if="saved" class="market-panel market-empty">
      <h2>저장한 여행 코스</h2>
      <p>코스 저장 기능을 준비 중이에요.</p>
    </section>
    <div v-else class="market-split">
      <section class="market-panel">
        <h2>여행 조건</h2>
        <fieldset disabled class="market-conditions">
          <label>여행 지역<input type="search" placeholder="지역 이름"></label>
          <label>출발 날짜<input type="date"></label>
          <label>종료 날짜<input type="date"></label>
          <label>여행 인원<input type="number" min="1"></label>
          <label>예산 (원)<input type="number" min="0"></label>
          <button type="button">코스 추천받기</button>
        </fieldset>
      </section>
      <section class="market-panel market-empty">
        <h2>추천 일정</h2>
        <p>코스 추천 기능을 준비 중이에요.</p>
      </section>
    </div>
  </main>

  <main v-else-if="route === '#/chat'" class="market-container market-page">
    <h1>채팅</h1>
    <div class="market-chat">
      <aside class="market-chat-list">
        <div class="inbox-heading">
          <h2>대화 목록</h2>
          <button v-if="inboxStatus === 'ready'" type="button" @click="loadRooms">목록 새로고침</button>
        </div>
        <p v-if="inboxStatus === 'loading'" role="status">대화 목록을 불러오는 중이에요.</p>
        <p v-else-if="inboxStatus === 'login'"><a href="#/login">로그인</a>하면 내 대화를 볼 수 있어요.</p>
        <div v-else-if="inboxStatus === 'error'" role="alert">
          <p>대화 목록을 불러오지 못했어요.</p>
          <button type="button" @click="loadRooms">다시 시도</button>
        </div>
        <p v-else-if="rooms.length === 0">아직 대화가 없어요.</p>
        <ul v-else class="inbox-rooms">
          <li v-for="entry in rooms" :key="entry.roomId">
            <a :href="`#/chat/${entry.roomId}`" :aria-current="String(entry.roomId) === roomId ? 'page' : undefined">
              <span class="inbox-avatar" aria-hidden="true">{{ Array.from(entry.otherMemberNickname || '')[0] || '' }}</span>
              <div class="inbox-preview">
                <strong>{{ entry.otherMemberNickname }}</strong>
                <span>{{ entry.productTitle }}</span>
                <small>{{ entry.lastMessage || '아직 메시지가 없어요' }}</small>
                <time v-if="entry.lastMessageAt" :datetime="entry.lastMessageAt">
                  {{ roomClock.format(new Date(entry.lastMessageAt)) }}
                </time>
              </div>
              <span v-if="entry.unreadCount > 0" class="inbox-unread"
                    :aria-label="`안 읽은 메시지 ${entry.unreadCount}개`">
                {{ entry.unreadCount }}
              </span>
            </a>
          </li>
        </ul>
      </aside>
      <ChatMessages v-if="roomId" :room-id="roomId" :room="selectedRoom"
                    :chat-event="chatEvent" :socket-version="socketVersion" @messages-updated="loadRooms"
                    @messages-read="refreshAfterRead" />
      <section v-else class="market-empty">
        <h2>대화를 선택해 주세요</h2>
      </section>
    </div>
  </main>

  <main v-else class="market-container market-page">
    <div class="market-page-heading">
      <h1>내 거래</h1>
      <a class="market-button" href="#/my/sales">내 판매 내역</a>
    </div>
    <nav class="trade-tabs" aria-label="거래 유형">
      <a href="#/trades" :aria-current="route === '#/trades' ? 'page' : undefined">구매 내역</a>
      <a href="#/trades/sales" :aria-current="route === '#/trades/sales' ? 'page' : undefined">판매 내역</a>
    </nav>
    <PurchaseRequests :key="route" :sent="route === '#/trades'"
                      @purchase-notice="emit('purchase-notice', $event)"
                      @profile-opened="emit('profile-opened', $event)" />
  </main>
</template>

<style scoped>
.trade-tabs { display: flex; gap: 8px; margin: 0 0 18px; }
.trade-tabs a {
  padding: 9px 14px;
  border: 1px solid #e8ddd3;
  border-radius: 9px;
  color: #526071;
  text-decoration: none;
  font-weight: 650;
}
.trade-tabs a[aria-current="page"] {
  border-color: #dfbda8;
  background: #fff0e5;
  color: #923919;
}

.inbox-heading { display: flex; flex-wrap: wrap; justify-content: space-between; align-items: center; gap: 8px; }
.inbox-heading h2, .inbox-heading button { margin: 0; }
.inbox-heading button { padding: 5px 8px; font-size: 12px; }
.inbox-rooms { display: grid; gap: 6px; margin: 14px 0 0; padding: 0; list-style: none; }
.inbox-rooms a { display: flex; align-items: flex-start; gap: 10px; padding: 10px 12px; border-radius: 10px; color: #19283a; text-decoration: none; overflow-wrap: anywhere; }
.inbox-rooms a:hover, .inbox-rooms a[aria-current="page"] { background: #fff0e5; }
.inbox-preview { display: grid; flex: 1; min-width: 0; gap: 4px; }
.inbox-avatar {
  display: grid;
  flex: 0 0 34px;
  height: 34px;
  place-items: center;
  border-radius: 50%;
  background: #f9e5d7;
  color: #923919;
  font-weight: 700;
}
.inbox-rooms strong { margin-top: 0; }
.inbox-preview span { font-size: 14px; }
.inbox-unread {
  flex: 0 0 auto;
  min-width: 20px;
  padding: 2px 5px;
  border-radius: 999px;
  background: #a43d1b;
  color: white;
  font-size: 12px;
  font-weight: 700;
  text-align: center;
}
.inbox-rooms small, .inbox-rooms time { color: #526071; font-size: 12px; }
.inbox-rooms small { overflow: hidden; text-overflow: ellipsis; white-space: nowrap; }
</style>
