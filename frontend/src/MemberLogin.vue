<script setup>
import { computed, ref } from 'vue';
import { sessionPost } from './security.js';
import AuthShell from './AuthShell.vue';
import CourseIcon from './CourseIcon.vue';
import KakaoLoginButton from './KakaoLoginButton.vue';

const emit = defineEmits(['signed-in']);
defineProps({ kakaoFailed: Boolean });
const loginId = ref('');
const password = ref('');
const showPassword = ref(false);
const busy = ref(false);
const feedback = ref('');
const ready = computed(() => Boolean(loginId.value.trim() && password.value));

async function login() {
  if (busy.value || !ready.value) return;
  busy.value = true;
  feedback.value = '';

  try {
    const response = await sessionPost('/api/login', {
      body: new URLSearchParams({ loginId: loginId.value.trim(), password: password.value }),
    });
    if (response.status === 204) {
      password.value = '';
      emit('signed-in', loginId.value.trim());
    } else {
      feedback.value = response.status === 401
        ? '아이디 또는 비밀번호를 확인해 주세요.'
        : '로그인하지 못했어요. 잠시 후 다시 시도해 주세요.';
    }
  } catch {
    feedback.value = '서버에 연결하지 못했어요. 잠시 후 다시 시도해 주세요.';
  } finally {
    busy.value = false;
  }
}
</script>

<template>
  <AuthShell>
    <h1 id="login-heading" class="au-title">로그인</h1>
    <p class="au-sub">트립잇 계정으로 로그인해 주세요.</p>
    <p v-if="kakaoFailed" class="au-error" role="alert">카카오 로그인을 완료하지 못했어요. 동의 여부와 계정 상태를 확인하고 다시 시도해 주세요.</p>
    <form class="au-fields" aria-labelledby="login-heading" @submit.prevent="login">
      <fieldset :disabled="busy">
        <label class="au-field">아이디
          <span class="au-input"><input :value="loginId" name="loginId" required autocomplete="username" maxlength="50"
                                        placeholder="아이디를 입력해 주세요" @input="loginId = $event.target.value"></span>
        </label>
        <label class="au-field">비밀번호
          <span class="au-input">
            <input v-model="password" name="password" :type="showPassword ? 'text' : 'password'" required autocomplete="current-password" placeholder="비밀번호를 입력해 주세요">
            <button type="button" class="au-eye" :aria-label="showPassword ? '비밀번호 숨기기' : '비밀번호 보기'" :aria-pressed="showPassword" @click="showPassword = !showPassword">
              <CourseIcon :name="showPassword ? 'eyeOff' : 'eye'" :size="20" />
            </button>
          </span>
        </label>
      </fieldset>
      <p v-if="feedback" class="au-error" role="alert">{{ feedback }}</p>
      <button class="au-submit login-submit" type="submit" :disabled="busy || !ready">{{ busy ? '로그인 중…' : '로그인' }}</button>
    </form>
    <KakaoLoginButton :disabled="busy" />
    <p class="au-switch">아직 계정이 없나요? <a href="#/signup">회원가입</a></p>
  </AuthShell>
</template>
