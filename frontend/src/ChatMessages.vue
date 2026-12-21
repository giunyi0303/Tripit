<script setup>
import { computed, nextTick, onMounted, onUnmounted, ref, watch } from 'vue';
import { sessionPost } from './security.js';

const props = defineProps({
  roomId: { type: String, required: true },
  room: { type: Object, default: null },
  chatEvent: Object,
  socketVersion: Number,
});

const emit = defineEmits(['messages-updated', 'messages-read']);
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
  if (leaving.value || sending.value || !window.confirm('채팅방이 내 목록에서 사라져요. 상대방이 새 메시지를 보내면 다시 표시돼요. 나갈까요?')) return;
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

onMounted(loadMessages);
watch([() => props.chatEvent, () => props.socketVersion], ([event, version], [, previousVersion]) => {
  if (version !== previousVersion || event?.roomId === props.roomId) void loadMessages();
});
onUnmounted(() => lifetime.abort());
</script>

<template>
  <section class="market-chat-room market-chat-room-active" aria-label="채팅방">
    <header class="market-room-heading">
      <div class="room-identity">
        <span v-if="partnerInitial" class="chat-avatar" aria-hidden="true">{{ partnerInitial }}</span>
        <div>
          <h2>{{ partnerName || '대화' }}</h2>
          <p v-if="room?.title">{{ room.title }}</p>
        </div>
      </div>
      <div class="room-actions">
        <a v-if="room" :href="`#/products/${room.productId}`">상품 상세</a>
        <button v-if="status === 'ready'" type="button" :disabled="sending || leaving" @click="loadMessages">새로고침</button>
        <button v-if="status === 'ready'" type="button" :disabled="sending || leaving" @click="leaveRoom">나가기</button>
      </div>
    </header>

    <p v-if="leaveError" class="signup-error" role="alert">{{ leaveError }}</p>
    <div v-if="status === 'loading'" class="market-empty" role="status">메시지를 불러오는 중이에요.</div>
    <div v-else-if="status === 'login'" class="market-empty">
      <p>대화를 보려면 로그인해 주세요.</p>
      <a :href="`#/login?room=${roomId}`">로그인</a>
    </div>
    <div v-else-if="status === 'unavailable'" class="market-empty">
      <p>접근할 수 있는 채팅방을 찾지 못했어요.</p>
    </div>
    <div v-else-if="status === 'error'" class="market-empty" role="alert">
      <p>메시지를 불러오지 못했어요.</p>
      <button type="button" @click="loadMessages">다시 시도</button>
    </div>
    <div v-else ref="timeline" class="message-timeline">
      <p v-if="messages.length === 0" class="empty-timeline">아직 메시지가 없어요.</p>
      <ul v-else aria-label="메시지 목록">
        <template v-for="(message, index) in messages" :key="message.id">
          <li v-if="messageDate(message) && messageDate(message) !== messageDate(messages[index - 1])"
              class="message-date">{{ messageDate(message) }}</li>
          <li class="chat-message" :class="{ mine: message.mine }">
            <span v-if="!message.mine && partnerInitial" class="chat-avatar message-avatar" aria-hidden="true">
              {{ partnerInitial }}
            </span>
            <div class="message-content">
              <span v-if="!message.mine && partnerName" class="message-owner">{{ partnerName }}</span>
              <div class="message-line">
                <p>{{ message.body }}</p>
                <div class="message-meta">
                  <span v-if="message.mine && message.readAt == null" class="message-unread"
                        aria-label="상대방이 아직 읽지 않음">1</span>
                  <time v-if="message.createdAt" :datetime="message.createdAt"
                        :title="messageDate(message)">
                    {{ clock.format(new Date(message.createdAt)) }}
                  </time>
                </div>
              </div>
            </div>
          </li>
        </template>
      </ul>
    </div>

    <div v-if="status === 'ready'" class="composer-panel">
      <p v-if="sendError" class="signup-error" role="alert">{{ sendError }}</p>
      <form class="market-composer" @submit.prevent="sendMessage">
        <input v-model="draft" type="text" aria-label="메시지" placeholder="메시지를 입력하세요"
               maxlength="1000" :readonly="sending">
        <button type="submit" :disabled="sending || !draft.trim()">{{ sending ? '보내는 중…' : '보내기' }}</button>
      </form>
    </div>
  </section>
</template>

<style scoped>
.room-identity, .room-actions { display: flex; align-items: center; gap: 12px; min-width: 0; }
.room-identity h2 { font-size: 18px; }
.room-identity p { overflow-wrap: anywhere; }
.room-actions { flex-wrap: wrap; justify-content: flex-end; }
.room-actions button { margin: 0; font-size: 13px; }
.chat-avatar {
  display: grid;
  flex: 0 0 40px;
  width: 40px;
  height: 40px;
  place-items: center;
  border-radius: 50%;
  background: #f9e5d7;
  color: #923919;
  font-weight: 700;
}
.message-avatar { flex-basis: 32px; width: 32px; height: 32px; font-size: 13px; }
.message-timeline {
  height: clamp(280px, 50vh, 540px);
  overflow-y: auto;
  padding: 20px;
}
.message-timeline ul { display: grid; gap: 16px; list-style: none; padding: 0; margin: 0; }
.message-date {
  justify-self: center;
  padding: 4px 12px;
  border-radius: 999px;
  background: #eee8e2;
  color: #526071;
  font-size: 12px;
}
.chat-message { display: flex; align-items: flex-start; gap: 8px; justify-self: start; max-width: 90%; min-width: 0; }
.chat-message.mine { justify-self: end; }
.message-content { min-width: 0; }
.message-line { display: flex; align-items: flex-end; gap: 6px; }
.mine .message-line { flex-direction: row-reverse; }
.message-line p {
  min-width: 0;
  margin: 0;
  padding: 9px 13px;
  border: 1px solid #eee3da;
  border-radius: 4px 15px 15px;
  background: white;
  color: #19283a;
  white-space: pre-wrap;
  overflow-wrap: anywhere;
}
.mine .message-line p {
  border-color: #f0d4c2;
  border-radius: 15px 4px 15px 15px;
  background: #fce7d9;
}
.message-owner { display: block; margin-bottom: 4px; color: #243346; font-size: 13px; font-weight: 700; }
.message-meta { display: grid; flex-shrink: 0; gap: 2px; }
.mine .message-meta { justify-items: end; }
.message-unread { color: #a43d1b; font-size: 12px; font-weight: 700; line-height: 1; }
.message-line time { color: #526071; font-size: 11px; white-space: nowrap; }
.empty-timeline { text-align: center; margin: 85px 0 0; }
.composer-panel > p { margin: 0; padding: 10px 14px; }
.market-composer input { border-radius: 20px; padding-inline: 14px; }
.market-composer button { border-radius: 20px; }
@media (max-width: 600px) {
  .message-timeline { padding: 14px 12px; }
  .chat-message { max-width: 95%; }
  .room-actions { gap: 6px; }
}
</style>
