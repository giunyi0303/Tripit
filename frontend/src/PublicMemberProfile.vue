<script setup>
import {computed, onMounted, onUnmounted, ref} from 'vue';
import {sessionPost} from './security.js';
import rankBadges from './assets/trust-rank-badges.png';

const props = defineProps({
  memberId: [Number, String], requestId: [Number, String],
  productId: [Number, String], signedIn: Boolean
});
const emit = defineEmits(['close', 'chat-opened']);
const dialog = ref(null);
const profile = ref(null);
const rankNames = ['새싹 거래자', '성장하는 거래자', '믿음직한 거래자', '든든한 거래자'];
const clipCount = computed(() => {
  const score = profile.value?.tradeScore || 0;
  return score >= 30 ? 3 : score >= 10 ? 2 : score >= 3 ? 1 : 0;
});
const tierLabels = ['BASIC', 'BRONZE', 'SILVER', 'GOLD'];
const nextScore = computed(() => [3, 10, 30][clipCount.value]);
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
    const response = await sessionPost(endpoint, {signal: lifetime.signal});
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
            <p class="public-profile-meta">판매 완료 {{ profile.completedSales }}건 · {{ profile.joinedYear }}년
              {{ profile.joinedMonth }}월 가입</p>
          </div>
        </div>
        <div class="trust-rank" :title="`거래 점수 ${profile.tradeScore}점 · 3점, 10점, 30점에 승급`">
          <span class="trust-badge" role="img" :aria-label="tierLabels[clipCount] + ' 등급'">
            <img :src="rankBadges" alt="" :style="{ transform: `translateX(-${clipCount * 25}%)` }"/>
          </span>
          <strong>{{ rankNames[clipCount] }}</strong>
          <details class="trust-help">
            <summary aria-label="거래 등급 기준 보기">ⓘ</summary>
            <div class="trust-rules">
              <p>현재 거래 점수 {{ profile.tradeScore }}점</p>
              <p v-if="nextScore">다음 단계까지 {{ nextScore - profile.tradeScore }}점</p>
              <ul>
                <li>BASIC · 새싹 거래자 · 0~2점</li>
                <li>BRONZE · 성장하는 거래자 · 3~9점</li>
                <li>SILVER · 믿음직한 거래자 · 10~29점</li>
                <li>GOLD · 든든한 거래자 · 30점 이상</li>
              </ul>
              <p>구매·판매 거래 완료 시 각각 +1점. 전액 환불 시 해당 거래의 1점이 회수돼요.</p>
              <p>운영자가 전액 취소를 승인하면 판매자에게 안내와 다른 조건은 −3점,
                예약 확인 불가·이미 사용된 티켓은 −5점이 반영돼요.</p>
              <p>접수·검토·기각·기타 사유는 추가 감점이 없어요. 운영자가 감점을 취소하면 점수가 복구돼요.
                점수는 최소 0점이에요.</p>
            </div>
          </details>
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
.profile-trigger {
  padding: 0;
  border: 0;
  background: transparent;
  color: #943918;
  font: inherit;
  font-weight: 700;
  cursor: pointer;
  text-align: left;
}

.profile-trigger:hover {
  text-decoration: underline;
}
</style>

<style scoped>
.public-profile-dialog {
  box-sizing: border-box;
  width: min(380px, calc(100% - 32px));
  padding: 22px;
  border: 1px solid #eee0d3;
  border-radius: 16px;
  background: #fffdfb;
  color: #17283a;
}

.public-profile-dialog::backdrop {
  background: rgb(24 19 16 / 36%);
}

.public-profile-heading, .public-profile-identity {
  display: flex;
  align-items: center;
  gap: 12px;
}

.public-profile-heading {
  justify-content: space-between;
}

.public-profile-heading h2 {
  margin: 0;
  font-size: 1rem;
}

.public-profile-close {
  color: inherit;
  background: transparent;
  border: 1px solid #eee0d3;
}

.public-profile-identity {
  margin-block: 22px;
  font-size: 1.2rem;
}

.public-avatar {
  display: grid;
  place-items: center;
  width: 48px;
  height: 48px;
  border-radius: 50%;
  background: #fff0e5;
  color: #943918;
  font-weight: 700;
}

.public-profile-meta {
  margin: 4px 0 0;
  color: #536171;
  font-size: 0.875rem;
}

.trust-rank {
  display: flex;
  align-items: center;
  gap: 8px;
  flex-wrap: wrap;
  margin: 0 0 20px;
  color: #943918;
  font-size: .95rem;
}

.trust-badge {
  display: block;
  position: relative;
  overflow: hidden;
  flex: 0 0 48px;
  width: 48px;
  height: 39px;
  border-radius: 8px;
  background: white;
}

.trust-badge img {
  position: absolute;
  top: -12px;
  left: 0;
  display: block;
  width: 400%;
  max-width: none;
  height: auto;
}

.trust-help {
  display: contents;
}

.trust-help summary {
  display: grid;
  place-items: center;
  width: 22px;
  height: 22px;
  font-size: 22px;
  cursor: pointer;
  color: #536171;
  list-style: none;
}

.trust-help summary::-webkit-details-marker {
  display: none;
}

.trust-rules {
  flex-basis: 100%;
  color: #536171;
  line-height: 1.6;
  font-size: .8rem;
}

.trust-rules p {
  margin: 8px 0;
}

.trust-rules ul {
  padding-left: 18px;
}

.public-profile-chat {
  width: 100%;
}
</style>
