<script setup>
import { ref } from 'vue';
import { sessionPost } from './security.js';

const form = ref({ loginId: '', password: '', email: '', nickname: '' });
const saving = ref(false);
const registered = ref(false);
const feedback = ref('');

async function signup() {
  if (saving.value) return;
  feedback.value = '';
  const { loginId, password, email, nickname } = form.value;
  const payload = { loginId: loginId.trim(), password, email: email.trim(), nickname: nickname.trim() };

  if (!payload.loginId || !payload.nickname || !password.trim()) {
    feedback.value = '아이디, 닉네임, 비밀번호를 입력해 주세요.';
    return;
  }
  const passwordLength = Array.from(password).length;
  if (passwordLength < 8 || passwordLength > 18) {
    feedback.value = '비밀번호는 8자 이상 18자 이하로 입력해 주세요.';
    return;
  }

  saving.value = true;
  try {
    const response = await sessionPost('/api/members', {
      headers: { 'Content-Type': 'application/json' },
      body: JSON.stringify(payload),
    });

    if (response.status === 201) {
      form.value.password = '';
      registered.value = true;
    } else if (response.status === 409) {
      feedback.value = '이미 사용 중인 아이디 또는 이메일이에요.';
    } else if (response.status === 400) {
      feedback.value = '입력한 정보를 확인해 주세요.';
    } else {
      feedback.value = '회원가입을 완료하지 못했어요. 잠시 후 다시 시도해 주세요.';
    }
  } catch {
    feedback.value = '서버에 연결하지 못했어요. 잠시 후 다시 시도해 주세요.';
  } finally {
    saving.value = false;
  }
}
</script>

<template>
  <main class="container signup-page">
    <section class="intro">
      <h1>회원가입</h1>
      <p>트립잇에서 사용할 계정을 만들어 주세요.</p>
    </section>

    <section v-if="registered" class="message" aria-labelledby="signup-complete">
      <h2 id="signup-complete" role="status">회원가입이 완료됐어요.</h2>
      <a href="#/login">로그인하기</a>
    </section>

    <form v-else class="sell-form" @submit.prevent="signup">
      <fieldset :disabled="saving">
        <legend>계정 정보</legend>
        <div class="sell-fields">
          <label class="sell-wide">아이디
            <input v-model="form.loginId" name="loginId" required maxlength="50" autocomplete="username">
          </label>
          <label class="sell-wide">비밀번호
            <input v-model="form.password" name="password" type="password" required aria-describedby="signup-password-help" autocomplete="new-password">
            <small id="signup-password-help">8자 이상 18자 이하로 입력해 주세요.</small>
          </label>
          <label class="sell-wide">이메일
            <input v-model="form.email" name="email" type="email" required maxlength="254" autocomplete="email">
          </label>
          <label class="sell-wide">닉네임
            <input v-model="form.nickname" name="nickname" required maxlength="50" autocomplete="nickname">
          </label>
        </div>
      </fieldset>
      <p v-if="feedback" class="signup-error" role="alert">{{ feedback }}</p>
      <button type="submit" :disabled="saving">{{ saving ? '가입 중…' : '회원가입' }}</button>
    </form>
  </main>
</template>
