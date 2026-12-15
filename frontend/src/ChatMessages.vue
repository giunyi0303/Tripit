<script setup>
import { nextTick, onMounted, onUnmounted, ref } from 'vue';
import { sessionPost } from './security.js';

const props = defineProps({
  roomId: { type: String, required: true },
  room: { type: Object, default: null },
});

const emit = defineEmits(['messages-updated']);
const messages = ref([]);
const status = ref('loading');
const sending = ref(false);
const draft = ref('');
const sendError = ref('');
const timeline = ref(null);
const lifetime = new AbortController();
const endpoint = `/api/chat/rooms/${props.roomId}/messages`;
const clock = new Intl.DateTimeFormat('ko-KR', {
  timeZone: 'Asia/Seoul',
  dateStyle: 'short',
  timeStyle: 'short',
});

function unavailable(response) {
  if (response.status === 401) status.value = 'login';
  else if (response.status === 403 || response.status === 404) status.value = 'unavailable';
  else return false;
  messages.value = [];
  return true;
}

async function loadMessages() {
  status.value = 'loading';
  try {
    const response = await fetch(endpoint, { cache: 'no-store', signal: lifetime.signal });
    if (lifetime.signal.aborted || unavailable(response)) return;
    if (!response.ok) throw new Error('Message lookup failed');

    const result = await response.json();
    if (lifetime.signal.aborted) return;
    messages.value = result;
    status.value = 'ready';
    await nextTick();
    if (timeline.value) timeline.value.scrollTop = timeline.value.scrollHeight;
  } catch {
    if (!lifetime.signal.aborted) status.value = 'error';
  }
}

async function sendMessage() {
  const body = draft.value.trim();
  if (sending.value || status.value !== 'ready' || !body) return;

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

onMounted(loadMessages);
onUnmounted(() => lifetime.abort());
</script>

<template>
  <section class="market-chat-room market-chat-room-active" aria-label="채팅방">
    <header class="market-room-heading">
      <div>
        <h2>{{ room?.sellerNickname || '대화' }}</h2>
        <p>채팅방 #{{ roomId }}</p>
      </div>
      <div class="room-actions">
        <a v-if="room" :href="`#/products/${room.productId}`">상품 상세</a>
        <button v-if="status === 'ready'" type="button" :disabled="sending" @click="loadMessages">새로고침</button>
      </div>
    </header>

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
        <li v-for="message in messages" :key="message.id" :class="{ mine: message.mine }">
          <span class="message-owner">{{ message.mine ? '나' : '상대방' }}</span>
          <p>{{ message.body }}</p>
          <time v-if="message.createdAt" :datetime="message.createdAt">{{ clock.format(new Date(message.createdAt)) }}</time>
        </li>
      </ul>
    </div>

    <div v-if="status === 'ready'" class="composer-panel">
      <p v-if="sendError" class="signup-error" role="alert">{{ sendError }}</p>
      <form class="market-composer" @submit.prevent="sendMessage">
        <input v-model="draft" type="text" aria-label="메시지" placeholder="메시지를 입력하세요"
               maxlength="1000" :disabled="sending">
        <button type="submit" :disabled="sending || !draft.trim()">{{ sending ? '보내는 중…' : '보내기' }}</button>
      </form>
    </div>
  </section>
</template>

<style scoped>
.room-actions { display: flex; align-items: center; gap: 8px; flex-wrap: wrap; }
.room-actions button { margin: 0; font-size: 13px; }
.message-timeline { min-height: 280px; max-height: 440px; overflow-y: auto; padding: 18px; }
.message-timeline ul { display: grid; gap: 14px; list-style: none; padding: 0; margin: 0; }
.message-timeline li { justify-self: start; max-width: 85%; min-width: 0; }
.message-timeline li.mine { justify-self: end; text-align: right; }
.message-timeline li p { margin: 4px 0; padding: 10px 12px; border: 1px solid #eee3da; border-radius: 12px; background: white; color: #19283a; text-align: left; white-space: pre-wrap; overflow-wrap: anywhere; }
.message-timeline li.mine p { border-color: #f4decf; background: #fff0e5; }
.message-owner, .message-timeline time { color: #526071; font-size: 12px; }
.empty-timeline { text-align: center; margin: 85px 0 0; }
.composer-panel > p { margin: 0; padding: 10px 14px; }
</style>
