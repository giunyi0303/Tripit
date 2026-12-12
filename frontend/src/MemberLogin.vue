<script setup>
import { ref } from 'vue';
import { sessionPost } from './security.js';

const emit = defineEmits(['signed-in']);
const loginId = ref('');
const password = ref('');
const busy = ref(false);
const feedback = ref('');

async function login() {
  if (busy.value) return;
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
  <main class="container login-page">
    <section class="login-card" aria-labelledby="login-heading">
      <h1 id="login-heading">로그인</h1>
      <p>트립잇 계정으로 로그인해 주세요.</p>
      <form @submit.prevent="login">
        <fieldset :disabled="busy">
          <div class="sell-fields">
            <label class="sell-wide">아이디
              <input v-model="loginId" name="loginId" required autocomplete="username" maxlength="50">
            </label>
            <label class="sell-wide">비밀번호
              <input v-model="password" name="password" type="password" required autocomplete="current-password">
            </label>
          </div>
        </fieldset>
        <p v-if="feedback" class="signup-error" role="alert">{{ feedback }}</p>
        <button class="login-submit" type="submit" :disabled="busy">{{ busy ? '로그인 중…' : '로그인' }}</button>
      </form>
      <div class="login-links">
        <a href="#/signup">회원가입</a>
      </div>
    </section>
  </main>
</template>
