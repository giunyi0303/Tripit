<script setup>
import {computed, onMounted, onUnmounted, ref} from 'vue';
import {sessionPost} from './security.js';
import rankBadges from './assets/trust-rank-badges.png';
import CourseIcon from './CourseIcon.vue';

const props = defineProps({
  memberId: [Number, String], requestId: [Number, String],
  productId: [Number, String], signedIn: Boolean,
  // 채팅방 안에서 연 프로필이면 그 방 번호. 이때 채팅하기는 이미 열린 방으로 돌아간다
  roomId: [Number, String]
});
const emit = defineEmits(['close', 'chat-opened']);
const dialog = ref(null);
const profile = ref(null);
const view = ref('profile');
const rankNames = ['새싹 거래자', '성장하는 거래자', '믿음직한 거래자', '든든한 거래자'];
const tiers = [
  { key: 'BASIC', name: '새싹', range: '0~2점' },
  { key: 'BRONZE', name: '성장하는', range: '3~9점' },
  { key: 'SILVER', name: '믿음직한', range: '10~29점' },
  { key: 'GOLD', name: '든든한', range: '30점 이상' },
];
const thresholds = [3, 10, 30];
const score = computed(() => profile.value?.tradeScore || 0);
// 0=새싹, 1=성장하는, 2=믿음직한, 3=든든한
const tier = computed(() => thresholds.filter(limit => score.value >= limit).length);
const nextScore = computed(() => thresholds[tier.value] ?? null);
const progress = computed(() => {
  if (nextScore.value === null) return 100;
  const from = tier.value === 0 ? 0 : thresholds[tier.value - 1];
  return Math.round(((score.value - from) / (nextScore.value - from)) * 100);
});
const scoreRules = [
  { text: '구매나 판매 거래 완료', delta: '+1점', good: true },
  { text: '전액 환불', note: '그 거래로 얻은 1점이 사라져요', delta: '−1점' },
  { text: '안내와 다른 조건', delta: '−3점' },
  { text: '예약 확인 불가, 이미 사용된 티켓', delta: '−5점' },
];
const error = ref('');
const chatError = ref('');
const openingChat = ref(false);
const lifetime = new AbortController();
let previousFocus;

async function openChat() {
  if (props.roomId) {
    window.location.hash = `#/chat/${props.roomId}`;
    dialog.value.close();
    return;
  }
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
    <dialog ref="dialog" class="pp-dialog" :class="{ 'pp-ticket': view === 'profile' && profile }" :aria-labelledby="view === 'rank' ? 'pp-rank-title' : 'public-profile-title'" @close="emit('close')">
      <!-- 프로필 -->
      <template v-if="view === 'profile'">
        <div class="pp-art" aria-hidden="true">
          <svg viewBox="0 0 400 210" preserveAspectRatio="xMidYMid slice">
            <rect width="400" height="210" fill="#f9c4a6" />
            <circle cx="308" cy="82" r="34" fill="#fbe9c9" />
            <path d="M0 126 C70 92 140 92 200 112 C262 134 330 100 400 88 V210 H0Z" fill="#eda285" />
            <rect y="156" width="400" height="54" fill="#d9806a" />
            <path d="M252 168h92M296 182h56" stroke="#fbe9c9" stroke-width="4" stroke-linecap="round" />
            <path d="M50 156h60l-8 16H58z" fill="#364562" />
            <path d="M80 98v57L54 148zM84 112l26 38H84z" fill="#fff6ee" />
          </svg>
        </div>
        <button class="pp-close pp-close-float" type="button" autofocus aria-label="닫기" @click="dialog.close()"><CourseIcon name="close" :size="22" /></button>
        <h2 id="public-profile-title" class="pp-hidden">프로필</h2>
        <p v-if="error" class="pp-note" role="alert">{{ error }}</p>
        <p v-else-if="!profile" class="pp-note" role="status">프로필을 불러오는 중이에요.</p>
        <template v-else>
          <div class="pp-who">
            <span class="pp-avatar" aria-hidden="true">{{ Array.from(profile.nickname)[0] }}</span>
            <strong class="pp-name">{{ profile.nickname }}</strong>
            <button type="button" class="pp-rank-pill" @click="view = 'rank'" :aria-label="`${rankNames[tier]}, 거래 등급 자세히 보기`">
              <span class="pp-badge pp-badge-sm" :style="{ '--i': tier }"><img :src="rankBadges" alt=""></span>
              {{ rankNames[tier] }}
              <CourseIcon name="info" :size="18" />
            </button>
          </div>
          <dl class="pp-stats">
            <div><dt>판매 완료</dt><dd>{{ profile.completedSales }}건</dd></div>
            <div><dt>가입</dt><dd>{{ profile.joinedYear }}년 {{ profile.joinedMonth }}월</dd></div>
          </dl>
          <p v-if="chatError" class="pp-error" role="alert">{{ chatError }}</p>
          <div class="pp-foot">
            <button class="pp-chat" type="button" :disabled="openingChat" @click="openChat">
              <CourseIcon name="chat" :size="22" />{{ openingChat ? '연결 중…' : '채팅하기' }}
            </button>
          </div>
        </template>
      </template>

      <!-- 거래 등급 안내 -->
      <template v-else>
        <header class="pp-rank-head">
          <button class="pp-close" type="button" aria-label="프로필로 돌아가기" @click="view = 'profile'"><CourseIcon name="chevron" :size="24" class="pp-back-icon" /></button>
          <h2 id="pp-rank-title">거래 등급</h2>
          <button class="pp-close" type="button" aria-label="닫기" @click="dialog.close()"><CourseIcon name="close" :size="22" /></button>
        </header>
        <div class="pp-rank-body">
          <section class="pp-rank-card" aria-label="현재 거래 등급">
            <span class="pp-badge pp-badge-lg" :style="{ '--i': tier }"><img :src="rankBadges" alt=""></span>
            <div class="pp-rank-info">
              <small>{{ profile?.nickname }}</small>
              <strong>{{ tiers[tier].name }} 거래자</strong>
              <div class="pp-bar" role="progressbar" :aria-valuenow="progress" aria-valuemin="0" aria-valuemax="100"><i :style="{ width: `${progress}%` }"></i></div>
              <p><span>현재 <b>{{ score }}점</b></span><span v-if="nextScore !== null">다음 등급까지 {{ nextScore - score }}점</span><span v-else>최고 등급이에요</span></p>
            </div>
          </section>
          <ol class="pp-tiers" aria-label="거래 등급 단계">
            <li v-for="(item, index) in tiers" :key="item.key" :class="{ 'pp-tier-on': index === tier }" :aria-current="index === tier ? 'true' : undefined">
              <span class="pp-badge pp-badge-md" :style="{ '--i': index }"><img :src="rankBadges" alt=""></span>
              <b>{{ item.key }}</b><span>{{ item.name }}</span><small>{{ item.range }}</small>
            </li>
          </ol>
          <h3>점수는 이렇게 바뀌어요</h3>
          <ul class="pp-rules">
            <li v-for="rule in scoreRules" :key="rule.text">
              <span><b>{{ rule.text }}</b><small v-if="rule.note">{{ rule.note }}</small></span>
              <em :class="{ 'pp-plus': rule.good }">{{ rule.delta }}</em>
            </li>
          </ul>
          <p class="pp-rule-note">3점과 5점 감점은 운영자가 전액 취소를 승인했을 때만 반영돼요. 접수, 검토, 기각이나 다른 사유로는 더 깎이지 않아요. 감점이 취소되면 점수가 돌아오고, 0점 아래로는 내려가지 않아요.</p>
        </div>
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
.pp-dialog { box-sizing: border-box; width: min(400px, calc(100% - 24px)); max-height: calc(100dvh - 24px); padding: 0; overflow: hidden auto; border: 0; border-radius: 32px; background: white; color: #1f2a37; box-shadow: 0 30px 80px rgba(24, 19, 16, .35); }
.pp-dialog::backdrop { background: rgb(24 19 16 / 48%); backdrop-filter: blur(3px); }
.pp-dialog :where(h2, h3, p, ul, ol, dl, dd) { margin: 0; }
.pp-dialog :where(ul, ol) { padding: 0; list-style: none; }
.pp-dialog :where(button) { margin: 0; padding: 0; border: 0; background: none; color: inherit; font: inherit; cursor: pointer; }
.pp-dialog :where(button):focus-visible { outline: 2px solid #a8431c; outline-offset: 2px; }
.pp-hidden { position: absolute; width: 1px; height: 1px; overflow: hidden; clip: rect(0 0 0 0); white-space: nowrap; }
.pp-close { display: grid; width: 44px; height: 44px; place-items: center; border-radius: 50%; color: #1f2a37; transition: background-color .15s; }
.pp-close:hover { background: #f4ede7; }
.pp-close-float { position: absolute; top: 16px; right: 16px; background: white; box-shadow: 0 2px 8px rgba(31, 42, 55, .12); }
.pp-close-float:hover { background: #fff6f0; }
.pp-back-icon { transform: rotate(90deg); }
.pp-note { padding: 40px 24px; color: #526071; font-size: 14px; text-align: center; }

/* 프로필 */
.pp-art { height: 190px; }
.pp-art svg { display: block; width: 100%; height: 100%; }
.pp-who { display: grid; justify-items: center; gap: 14px; padding: 0 24px; }
.pp-avatar { display: grid; width: 92px; height: 92px; margin-top: -48px; place-items: center; border: 7px solid white; border-radius: 50%; background: #a8431c; color: white; font-size: 36px; font-weight: 900; }
.pp-name { max-width: 100%; overflow: hidden; font-size: 24px; font-weight: 900; letter-spacing: -.04em; text-overflow: ellipsis; white-space: nowrap; }
.pp-rank-pill { display: inline-flex; align-items: center; gap: 8px; height: 42px; padding: 0 16px 0 10px; border-radius: 999px; background: #fdeee6; color: #a8431c; font-size: 15px; font-weight: 800; }
.pp-rank-pill:hover { background: #fbe1d3; }
.pp-stats { display: grid; grid-template-columns: repeat(2, minmax(0, 1fr)); gap: 12px; padding: 26px 30px 0; }
.pp-stats > div { display: grid; justify-items: center; gap: 4px; padding: 18px 10px; border-radius: 20px; background: #faf6f2; }
.pp-stats dt { color: #526071; font-size: 13px; }
.pp-stats dd { font-size: 19px; font-weight: 900; letter-spacing: -.03em; }
.pp-foot { height: 116px; box-sizing: border-box; margin-top: 34px; padding: 30px; border-top: 1.5px dashed #ecdfd3; }
/* 티켓처럼 점선 양끝을 둥글게 파낸다. 아래 칸 높이(116px)가 정해져 있어 그 위치에 맞춘다 */
.pp-ticket { box-shadow: none; -webkit-mask-image: radial-gradient(circle 14px at 0 calc(100% - 116px), #0000 97%, #000), radial-gradient(circle 14px at 100% calc(100% - 116px), #0000 97%, #000); mask-image: radial-gradient(circle 14px at 0 calc(100% - 116px), #0000 97%, #000), radial-gradient(circle 14px at 100% calc(100% - 116px), #0000 97%, #000); -webkit-mask-composite: source-in; mask-composite: intersect; }
.pp-chat { display: inline-flex; align-items: center; justify-content: center; gap: 10px; width: 100%; height: 56px; border-radius: 18px; background: #a8431c; color: white; font-size: 17px; font-weight: 800; box-shadow: 0 8px 18px rgba(168, 67, 28, .22); }
.pp-chat:hover:not(:disabled) { background: #8c3514; }
.pp-chat:disabled { opacity: .6; cursor: not-allowed; }
.pp-error { margin: 14px 30px 0; padding: 10px 12px; border-radius: 10px; background: #fdf0ed; color: #b42318; font-size: 13px; }

/* 등급 배지 (sprite에서 한 칸만 오려서 보여 준다) */
.pp-badge { position: relative; display: block; flex: none; width: var(--d); height: var(--d); overflow: hidden; border-radius: 50%; background: #f6f1ec; }
.pp-badge img { position: absolute; top: calc(var(--d) * -.0236); left: calc(var(--d) * (.0367 - .7946 * var(--i))); display: block; width: calc(var(--d) * 3.3); max-width: none; height: auto; mix-blend-mode: multiply; clip-path: inset(0 calc(100% - var(--i) * 24.08% - 26%) 22% calc(var(--i) * 24.08% + 2%)); }
.pp-badge-sm { --d: 32px; background: white; }
.pp-badge-md { --d: 64px; }
.pp-badge-lg { --d: 92px; background: white; }

/* 거래 등급 안내 */
.pp-rank-head { display: grid; grid-template-columns: 44px minmax(0, 1fr) 44px; align-items: center; padding: 22px 22px 8px; }
.pp-rank-head h2 { font-size: 20px; font-weight: 900; letter-spacing: -.03em; text-align: center; }
.pp-rank-body { display: grid; gap: 20px; padding: 14px 28px 30px; }
.pp-rank-card { display: flex; align-items: center; gap: 20px; padding: 24px 22px; border-radius: 26px; background: #fff1e8; }
.pp-rank-info { display: grid; flex: 1; gap: 4px; min-width: 0; }
.pp-rank-info small { color: #526071; font-size: 14px; }
.pp-rank-info strong { font-size: 24px; font-weight: 900; letter-spacing: -.04em; }
.pp-bar { height: 10px; margin-top: 8px; overflow: hidden; border-radius: 999px; background: white; }
.pp-bar i { display: block; min-width: 10px; height: 100%; border-radius: inherit; background: #a8431c; }
.pp-rank-info p { display: flex; justify-content: space-between; gap: 10px; margin-top: 4px; color: #526071; font-size: 13px; }
.pp-rank-info p b { color: #1f2a37; font-weight: 800; }
.pp-tiers { display: grid; grid-template-columns: repeat(4, minmax(0, 1fr)); gap: 0; }
.pp-tiers li { position: relative; display: grid; justify-items: center; gap: 2px; text-align: center; }
.pp-tiers li + li::before { content: ""; position: absolute; top: 32px; right: calc(50% + 38px); width: calc(100% - 76px); border-top: 3px dotted #e8c3ad; }
.pp-tiers .pp-badge { margin-bottom: 10px; }
.pp-tier-on .pp-badge { box-shadow: 0 0 0 3px #a8431c; background: white; }
.pp-tiers b { color: #1f2a37; font-size: 15px; font-weight: 800; letter-spacing: .02em; }
.pp-tier-on b { color: #a8431c; }
.pp-tiers span:not(.pp-badge) { color: #39485a; font-size: 14px; }
.pp-tiers small { color: #526071; font-size: 13px; }
.pp-rank-body h3 { margin-top: 10px; font-size: 19px; font-weight: 900; letter-spacing: -.03em; }
.pp-rules { margin-top: -6px; }
.pp-rules li { display: flex; align-items: center; justify-content: space-between; gap: 16px; padding: 13px 0; }
.pp-rules li + li { border-top: 1px solid #eee6df; }
.pp-rules span { display: grid; gap: 2px; font-size: 15px; }
.pp-rules small { color: #526071; font-size: 13px; }
.pp-rules em { flex: none; color: #b42318; font-size: 16px; font-style: normal; font-weight: 800; }
.pp-rules em.pp-plus { color: #1f6f5c; }
.pp-rule-note { padding: 18px 20px; border-radius: 18px; background: #faf6f2; color: #526071; font-size: 14px; line-height: 1.65; }

@media (max-width: 420px) {
  .pp-dialog { border-radius: 26px; }
  .pp-art { height: 160px; }
  .pp-rank-body { padding-inline: 18px; }
  .pp-rank-card { gap: 14px; padding: 20px 16px; }
  .pp-badge-lg { --d: 76px; }
  .pp-badge-md { --d: 54px; }
  .pp-tiers li + li::before { top: 27px; right: calc(50% + 32px); width: calc(100% - 64px); }
}
</style>
