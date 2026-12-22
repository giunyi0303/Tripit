<script setup>
import { onMounted, onUnmounted, ref } from 'vue';
import { sessionPost } from './security.js';

const props = defineProps({ memberId: [Number, String], requestId: [Number, String],
  productId: [Number, String], signedIn: Boolean });
const emit = defineEmits(['close', 'chat-opened']);
const dialog = ref(null);
const profile = ref(null);
const error = ref('');
const chatError = ref('');
const openingChat = ref(false);
const lifetime = new AbortController();
let previousFocus;

async function openChat() {
  if (!props.signedIn) {
    chatError.value = '로그인 후 채팅할 수 있어요.';
    return;
  }

  openingChat.value = true;
  chatError.value = '';
  try {
    const endpoint = props.requestId
      ? `/api/me/purchase-requests/${props.requestId}/chat-room`
      : `/api/products/${props.productId}/chat-room`;
    const response = await sessionPost(endpoint, { signal: lifetime.signal });
    if (!response.ok) {
      chatError.value = response.status === 400 ? '본인과 채팅할 수 없어요.' : '채팅방을 열 수 없어요.';
      return;
    }
    const room = await response.json();
    if (lifetime.signal.aborted) return;
    emit('chat-opened', {
      id: String(room.roomId), productId: props.productId || room.productId, sellerNickname: profile.value.nickname,
    });
    dialog.value.close();
  } catch {
    if (!lifetime.signal.aborted) chatError.value = '채팅방을 열지 못했어요.';
  } finally {
    openingChat.value = false;
  }
}

onMounted(async () => {
  previousFocus = document.activeElement;
  dialog.value.showModal();
  try {
    const response = await fetch(`/api/members/${props.memberId}/profile`, {
      cache: 'no-store', signal: lifetime.signal,
    });
    if (!response.ok) {
      error.value = response.status === 404 ? '프로필을 찾을 수 없어요.' : '프로필을 불러오지 못했어요.';
      return;
    }
    profile.value = await response.json();
  } catch {
    if (!lifetime.signal.aborted) error.value = '프로필을 불러오지 못했어요.';
  }
});

onUnmounted(() => {
  lifetime.abort();
  if (previousFocus?.isConnected) previousFocus.focus();
});
</script>

<template>
  <Teleport to="body">
    <dialog ref="dialog" class="public-profile-dialog" aria-labelledby="public-profile-title" @close="emit('close')">
      <header class="public-profile-heading">
        <h2 id="public-profile-title">프로필</h2>
        <button class="public-profile-close" type="button" autofocus @click="dialog.close()">닫기</button>
      </header>
      <p v-if="error" role="alert">{{ error }}</p>
      <p v-else-if="!profile" role="status">프로필을 불러오는 중이에요.</p>
      <template v-else>
        <div class="public-profile-identity">
          <span class="public-avatar" aria-hidden="true">{{ Array.from(profile.nickname)[0] }}</span>
          <div>
            <strong>{{ profile.nickname }}</strong>
            <p class="public-profile-meta">판매 완료 {{ profile.completedSales }}건 · {{ profile.joinedYear }}년 {{ profile.joinedMonth }}월 가입</p>
          </div>
        </div>
        <button class="public-profile-chat" type="button" :disabled="openingChat" @click="openChat">
          {{ openingChat ? '연결 중…' : '채팅하기' }}
        </button>
        <p v-if="chatError" role="alert">{{ chatError }}</p>
      </template>
    </dialog>
  </Teleport>
</template>

<style>
.profile-trigger { padding: 0; border: 0; background: transparent; color: #943918; font: inherit; font-weight: 700; cursor: pointer; text-align: left; }
.profile-trigger:hover { text-decoration: underline; }
</style>

<style scoped>
.public-profile-dialog { box-sizing: border-box; width: min(380px, calc(100% - 32px)); padding: 22px; border: 1px solid #eee0d3; border-radius: 16px; background: #fffdfb; color: #17283a; }
.public-profile-dialog::backdrop { background: rgb(24 19 16 / 36%); }
.public-profile-heading, .public-profile-identity { display: flex; align-items: center; gap: 12px; }
.public-profile-heading { justify-content: space-between; }
.public-profile-heading h2 { margin: 0; font-size: 1rem; }
.public-profile-close { color: inherit; background: transparent; border: 1px solid #eee0d3; }
.public-profile-identity { margin-block: 22px; font-size: 1.2rem; }
.public-avatar { display: grid; place-items: center; width: 48px; height: 48px; border-radius: 50%; background: #fff0e5; color: #943918; font-weight: 700; }
.public-profile-meta { margin: 4px 0 0; color: #536171; font-size: 0.875rem; }
.public-profile-chat { width: 100%; }
</style>
