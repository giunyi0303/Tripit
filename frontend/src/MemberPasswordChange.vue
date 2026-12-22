<script setup>
import { nextTick, onMounted, ref } from 'vue';
import { sessionRequest } from './security.js';
import CourseIcon from './CourseIcon.vue';

// 내 정보에서 "변경"을 누르면 비밀번호 줄 아래에 펼쳐지는 입력 칸
const emit = defineEmits(['changed', 'cancel']);
const saving = ref(false);
const current = ref('');
const password = ref('');
const confirmation = ref('');
const shown = ref({ current: false, password: false, confirmation: false });
const error = ref('');
const currentInput = ref(null);

onMounted(async () => {
  await nextTick();
  currentInput.value?.focus();
});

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
  <form class="mp-panel" aria-label="비밀번호 변경" @submit.prevent="changePassword">
    <fieldset :disabled="saving">
      <label class="mp-field">현재 비밀번호
        <span class="mp-input">
          <input ref="currentInput" v-model="current" :type="shown.current ? 'text' : 'password'" autocomplete="current-password" required>
          <button type="button" class="mp-eye" :aria-label="shown.current ? '현재 비밀번호 숨기기' : '현재 비밀번호 보기'" :aria-pressed="shown.current" @click="shown.current = !shown.current">
            <CourseIcon :name="shown.current ? 'eyeOff' : 'eye'" :size="20" />
          </button>
        </span>
      </label>
      <div class="mp-field-pair">
        <label class="mp-field"><span id="new-password-label">새 비밀번호</span>
          <span class="mp-input">
            <input v-model="password" :type="shown.password ? 'text' : 'password'" autocomplete="new-password" placeholder="8자 이상 18자 이하"
                   aria-labelledby="new-password-label" aria-describedby="new-password-help" required>
            <button type="button" class="mp-eye" :aria-label="shown.password ? '새 비밀번호 숨기기' : '새 비밀번호 보기'" :aria-pressed="shown.password" @click="shown.password = !shown.password">
              <CourseIcon :name="shown.password ? 'eyeOff' : 'eye'" :size="20" />
            </button>
          </span>
          <small id="new-password-help" class="mp-hidden">8자 이상 18자 이하로 입력해 주세요.</small>
        </label>
        <label class="mp-field">새 비밀번호 확인
          <span class="mp-input">
            <input v-model="confirmation" :type="shown.confirmation ? 'text' : 'password'" autocomplete="new-password" placeholder="한 번 더 입력해 주세요" required>
            <button type="button" class="mp-eye" :aria-label="shown.confirmation ? '확인 비밀번호 숨기기' : '확인 비밀번호 보기'" :aria-pressed="shown.confirmation" @click="shown.confirmation = !shown.confirmation">
              <CourseIcon :name="shown.confirmation ? 'eyeOff' : 'eye'" :size="20" />
            </button>
          </span>
        </label>
      </div>
    </fieldset>
    <p v-if="error" class="mp-error" role="alert">{{ error }}</p>
    <div class="mp-actions">
      <button type="button" class="mp-text-btn" :disabled="saving" @click="emit('cancel')">취소</button>
      <button type="submit" class="mp-btn mp-btn-primary" :disabled="saving">{{ saving ? '저장 중…' : '저장' }}</button>
    </div>
  </form>
</template>
