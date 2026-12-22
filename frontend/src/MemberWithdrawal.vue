<script setup>
import { onMounted, ref } from 'vue';
import { sessionPost } from './security.js';
import CourseIcon from './CourseIcon.vue';

const props = defineProps({ loginProvider: { type: String, default: 'LOCAL' } });
const emit = defineEmits(['withdrawn']);
const verified = ref(false);
const kakaoCount = ref(null);
const confirmClosure = ref(false);
async function refreshVerification() {
  const response = await fetch('/api/me/withdrawal/kakao/verification', { cache: 'no-store' });
  if (!response.ok) throw new Error('Verification unavailable');
  verified.value = (await response.json()).verified === true;
  kakaoCount.value = await fetchActiveCount();
}
onMounted(async () => {
  if (props.loginProvider !== 'KAKAO') return;
  busy.value = true;
  try { await refreshVerification(); }
  catch { error.value = '계정 상태를 확인하지 못했어요. 새로고침 후 다시 시도해 주세요.'; }
  finally { busy.value = false; }
});
async function reauthenticate() {
  if (busy.value) return;
  busy.value = true;
  error.value = '';
  try {
    const response = await sessionPost('/api/me/withdrawal/kakao/reauth');
    if (!response.ok) throw new Error('Reauthentication failed');
    const data = await response.json();
    if (data.authorizationUrl !== '/oauth2/authorization/kakao') throw new Error('Invalid authorization URL');
    window.location.assign(data.authorizationUrl);
  } catch {
    error.value = '본인 확인을 시작하지 못했어요. 로그인 상태를 확인해 주세요.';
    busy.value = false;
  }
}
async function cancelKakao() {
  busy.value = true;
  try {
    const response = await sessionPost('/api/me/withdrawal/kakao/cancel');
    if (!response.ok) throw new Error('Cancel failed');
    window.location.hash = '#/my/profile';
  } catch { error.value = '취소하지 못했어요. 다시 시도해 주세요.'; }
  finally { busy.value = false; }
}
async function withdrawKakao() {
  if (busy.value || !verified.value || kakaoCount.value === null || (kakaoCount.value > 0 && !confirmClosure.value)) return;
  busy.value = true;
  error.value = '';
  try {
    const response = await sessionPost('/api/me/withdrawal/kakao', {
      headers: { 'Content-Type': 'application/json' },
      body: JSON.stringify({ confirmListingClosure: confirmClosure.value }),
    });
    if (response.status === 204) { emit('withdrawn'); return; }
    if (response.status === 403 || response.status === 502) {
      verified.value = false;
      error.value = response.status === 502
        ? '카카오 연결 해제에 실패해 탈퇴하지 않았어요. 다시 본인 확인 후 시도해 주세요.'
        : '본인 확인이 만료됐어요. 카카오로 다시 확인해 주세요.';
    } else if (response.status === 409) {
      const problem = await response.json().catch(() => null);
      error.value = problem?.code === 'ONGOING_PURCHASE'
        ? '진행 중인 거래가 있어요. 거래를 마친 뒤 탈퇴해 주세요.'
        : '판매 내역이 바뀌었어요. 매물 수를 확인하고 다시 동의해 주세요.';
      kakaoCount.value = await fetchActiveCount();
      confirmClosure.value = false;
    } else error.value = '탈퇴하지 못했어요. 로그인 상태를 확인하고 다시 시도해 주세요.';
  } catch { error.value = '요청 결과를 확인하지 못했어요. 새로고침 후 계정 상태를 확인해 주세요.'; }
  finally { busy.value = false; }
}
const currentPassword = ref('');
const showPassword = ref(false);
const activeCount = ref(null);
const busy = ref(false);
const error = ref('');

async function fetchActiveCount() {
  const response = await fetch('/api/me/products/active-count', { cache: 'no-store' });
  if (!response.ok) throw new Error('Active listing count unavailable');
  const { activeListingCount } = await response.json();
  if (!Number.isSafeInteger(activeListingCount) || activeListingCount < 0) {
    throw new Error('Invalid active listing count');
  }
  return activeListingCount;
}

async function withdraw(confirmListingClosure) {
  const response = await sessionPost('/api/me/withdrawal', {
    headers: { 'Content-Type': 'application/json' },
    body: JSON.stringify({ currentPassword: currentPassword.value, confirmListingClosure }),
  });

  if (response.status === 204) {
    currentPassword.value = '';
    emit('withdrawn');
  } else if (response.status === 409) {
    const problem = await response.json().catch(() => null);
    if (problem?.code === 'ONGOING_PURCHASE') {
      activeCount.value = null;
      error.value = '진행 중인 거래가 있어요. 내 거래에서 거래를 마친 뒤 다시 시도해 주세요.';
      return;
    }
    const count = await fetchActiveCount();
    activeCount.value = count > 0 ? count : null;
    if (count === 0) {
      error.value = '계정 상태가 바뀌었어요. 내용을 확인하고 다시 시도해 주세요.';
    }
  } else {
    activeCount.value = null;
    error.value = response.status === 400
      ? '현재 비밀번호를 확인해 주세요.'
      : '탈퇴하지 못했어요. 로그인 상태를 확인하고 다시 시도해 주세요.';
  }
}

async function submit() {
  if (busy.value) return;
  busy.value = true;
  error.value = '';
  try {
    await withdraw(activeCount.value !== null);
  } catch {
    error.value = '요청을 처리하지 못했어요. 잠시 후 다시 시도해 주세요.';
  } finally {
    busy.value = false;
  }
}
</script>

<template>
  <section class="mp-card" aria-labelledby="withdrawal-heading">
    <h2 id="withdrawal-heading">회원탈퇴</h2>
    <form v-if="loginProvider === 'KAKAO'" class="mp-leave-form" @submit.prevent="withdrawKakao">
      <p class="mp-lead">탈퇴하면 카카오 연결이 해제돼요. 다시 가입할 수 있지만 이전 매물과 거래 등급은 복원되지 않아요.</p>
      <p v-if="!verified">탈퇴할 카카오 계정으로 본인 확인을 먼저 진행해 주세요.</p>
      <p v-else role="status">본인 확인이 완료됐어요. 5분 안에 탈퇴를 완료해 주세요.</p>
      <div v-if="kakaoCount > 0" class="mp-impact">
        <b>판매 중인 매물 {{ kakaoCount }}건이 내려가요.</b>
        <label><input v-model="confirmClosure" type="checkbox" :disabled="busy"> 판매 중인 매물의 판매 중지에 동의해요.</label>
      </div>
      <p v-if="error" class="mp-error" role="alert">{{ error }}</p>
      <div class="mp-actions">
        <button type="button" class="mp-text-btn" :disabled="busy" @click="cancelKakao">취소</button>
        <button v-if="!verified" type="button" class="mp-btn mp-btn-primary" :disabled="busy" @click="reauthenticate">카카오로 본인 확인</button>
        <button v-else type="submit" class="mp-btn mp-btn-danger" :disabled="busy || kakaoCount === null || (kakaoCount > 0 && !confirmClosure)"> {{ busy ? '처리 중…' : '카카오 연결 해제하고 탈퇴하기' }}</button>
      </div>
    </form>
    <form v-else class="mp-leave-form" @submit.prevent="submit">
      <template v-if="activeCount === null">
        <p class="mp-lead">정말 탈퇴하시겠어요? 탈퇴하면 이 계정으로 다시 로그인할 수 없어요.</p>
        <label class="mp-field">현재 비밀번호
          <span class="mp-input">
            <input v-model="currentPassword" :type="showPassword ? 'text' : 'password'" autocomplete="current-password" :disabled="busy" required>
            <button type="button" class="mp-eye" :aria-label="showPassword ? '비밀번호 숨기기' : '비밀번호 보기'" :aria-pressed="showPassword" @click="showPassword = !showPassword">
              <CourseIcon :name="showPassword ? 'eyeOff' : 'eye'" :size="20" />
            </button>
          </span>
        </label>
      </template>
      <div v-else class="mp-impact" role="status">
        <b>판매 중인 매물 {{ activeCount }}건이 내려가요.</b>
        <p>탈퇴하면 해당 매물이 판매 중지되어 공개 목록에서 사라져요.</p>
      </div>
      <p v-if="error" class="mp-error" role="alert">{{ error }}</p>
      <div class="mp-actions">
        <a v-if="!busy" href="#/my/profile" class="mp-text-btn">취소</a>
        <button type="submit" class="mp-btn mp-btn-danger" :disabled="busy">
          {{ busy ? '확인 중…' : activeCount === null ? '탈퇴 계속하기' : '매물 내리고 탈퇴하기' }}
        </button>
      </div>
    </form>
  </section>
</template>
