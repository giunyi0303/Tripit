<script setup>
import { ref } from 'vue';
import { sessionRequest } from './security.js';

const emit = defineEmits(['changed']);
const saving = ref(false);
const current = ref('');
const password = ref('');
const confirmation = ref('');
const error = ref('');
async function changePassword() {
  if (saving.value) return;
  error.value = '';
  const length = Array.from(password.value).length;
  if (!password.value.trim() || length < 8 || length > 18) {
    error.value = '새 비밀번호는 8자 이상 18자 이하로 입력해 주세요.';
    return;
  }
  if (password.value !== confirmation.value) {
    error.value = '새 비밀번호와 확인 값이 일치하지 않아요.';
    return;
  }

  if (password.value === current.value) {
    error.value = '현재 비밀번호와 다른 비밀번호를 입력해 주세요.';
    return;
  }

  saving.value = true;
  try {
    const response = await sessionRequest('/api/me/password', {
      method: 'PATCH',
      headers: { 'Content-Type': 'application/json' },
      body: JSON.stringify({
        currentPassword: current.value,
        newPassword: password.value,
      }),
    });
    if (response.status === 204) {
      emit('changed');
    } else if (response.status === 401 || response.status === 403) {
      error.value = '로그인 상태를 확인한 뒤 다시 시도해 주세요.';
    } else if (response.status === 400) {
      error.value = '현재 비밀번호와 새 비밀번호 조건을 확인해 주세요.';
    } else if (response.status === 409) {
      error.value = '계정 정보가 바뀌었어요. 현재 비밀번호를 확인하고 다시 시도해 주세요.';
    } else if (response.status === 404 || response.status === 405) {
      error.value = '비밀번호 변경 API가 아직 연결되지 않았어요.';
    } else {
      error.value = '비밀번호를 변경하지 못했어요. 잠시 후 다시 시도해 주세요.';
    }
  } catch {
    error.value = '서버에 연결하지 못했어요. 잠시 후 다시 시도해 주세요.';
  } finally {
    saving.value = false;
  }
}
</script>

<template>
  <section class="profile-card password-card" aria-labelledby="password-heading">
    <h2 id="password-heading">비밀번호 변경</h2>
    <form class="profile-edit" @submit.prevent="changePassword">
      <fieldset :disabled="saving" class="password-fields">
        <label>현재 비밀번호
          <input ref="currentInput" v-model="current" type="password" autocomplete="current-password" required>
        </label>
        <label><span id="new-password-label">새 비밀번호</span>
          <input v-model="password" type="password" autocomplete="new-password" aria-labelledby="new-password-label" aria-describedby="new-password-help" required>
          <small id="new-password-help">8자 이상 18자 이하로 입력해 주세요.</small>
        </label>
        <label>새 비밀번호 확인
          <input v-model="confirmation" type="password" autocomplete="new-password" required>
        </label>
      </fieldset>
      <p v-if="error" class="signup-error" role="alert">{{ error }}</p>
      <div class="profile-actions">
        <button type="submit" :disabled="saving">{{ saving ? '저장 중…' : '변경 저장' }}</button>
        <a href="#/my/profile" class="password-cancel">취소</a>
      </div>
    </form>
  </section>
</template>
