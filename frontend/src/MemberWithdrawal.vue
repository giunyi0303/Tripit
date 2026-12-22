<script setup>
import { ref } from 'vue';
import { sessionPost } from './security.js';
import CourseIcon from './CourseIcon.vue';

const emit = defineEmits(['withdrawn']);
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
    <form class="mp-leave-form" @submit.prevent="submit">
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
