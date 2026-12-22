<script setup>
import { computed, ref } from 'vue';
import { sessionPost } from './security.js';
import AuthShell from './AuthShell.vue';
import CourseIcon from './CourseIcon.vue';
import KakaoLoginButton from './KakaoLoginButton.vue';

const form = ref({ loginId: '', password: '', email: '', nickname: '' });
const showPassword = ref(false);
const saving = ref(false);
const registered = ref(false);
const feedback = ref('');
const passwordLength = computed(() => Array.from(form.value.password).length);
const ready = computed(() => {
  const { loginId, email, nickname } = form.value;
  return Boolean(loginId.trim() && email.trim() && nickname.trim()) && passwordLength.value >= 8 && passwordLength.value <= 18;
});
// 한글은 글자를 조합하는 동안에도 값을 바로 받아야 버튼이 제때 켜진다
function setField(key, event) {
  form.value[key] = event.target.value;
}

async function signup() {
  if (saving.value) return;
  feedback.value = '';
  const { loginId, password, email, nickname } = form.value;
  const payload = { loginId: loginId.trim(), password, email: email.trim(), nickname: nickname.trim() };

  if (!payload.loginId || !payload.nickname || !password.trim()) {
    feedback.value = '아이디, 닉네임, 비밀번호를 입력해 주세요.';
    return;
  }
  if (passwordLength.value < 8 || passwordLength.value > 18) {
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
  <AuthShell>
    <template v-if="registered">
      <div class="au-done" role="status">
        <span class="au-done-icon"><CourseIcon name="check" :size="30" /></span>
        <h1 class="au-title">회원가입이 완료됐어요</h1>
        <p class="au-sub">{{ form.nickname.trim() }}님, 이제 로그인해서 트립잇을 시작해 보세요.</p>
        <a class="au-submit" href="#/login">로그인하기</a>
      </div>
    </template>
    <template v-else>
      <h1 id="signup-heading" class="au-title">회원가입</h1>
      <p class="au-sub">트립잇에서 사용할 계정을 만들어 주세요.</p>
      <form class="au-fields" aria-labelledby="signup-heading" @submit.prevent="signup">
        <fieldset :disabled="saving">
          <label class="au-field">아이디
            <span class="au-input"><input :value="form.loginId" name="loginId" required maxlength="50" autocomplete="username"
                                          placeholder="아이디를 입력해 주세요" @input="setField('loginId', $event)"></span>
          </label>
          <label class="au-field">비밀번호
            <span class="au-input">
              <input v-model="form.password" name="password" :type="showPassword ? 'text' : 'password'" required aria-describedby="signup-password-help"
                     autocomplete="new-password" placeholder="비밀번호를 입력해 주세요">
              <button type="button" class="au-eye" :aria-label="showPassword ? '비밀번호 숨기기' : '비밀번호 보기'" :aria-pressed="showPassword" @click="showPassword = !showPassword">
                <CourseIcon :name="showPassword ? 'eyeOff' : 'eye'" :size="20" />
              </button>
            </span>
            <small id="signup-password-help" class="au-help" :class="{ 'au-help-ok': passwordLength >= 8 && passwordLength <= 18 }">8자 이상 18자 이하로 입력해 주세요.</small>
          </label>
          <label class="au-field">이메일
            <span class="au-input"><input :value="form.email" name="email" type="email" required maxlength="254" autocomplete="email"
                                          placeholder="example@email.com" @input="setField('email', $event)"></span>
          </label>
          <label class="au-field">닉네임
            <span class="au-input"><input :value="form.nickname" name="nickname" required maxlength="50" autocomplete="nickname"
                                          placeholder="다른 회원에게 보이는 이름이에요" @input="setField('nickname', $event)"></span>
          </label>
        </fieldset>
        <p v-if="feedback" class="au-error" role="alert">{{ feedback }}</p>
        <button class="au-submit" type="submit" :disabled="saving || !ready">{{ saving ? '가입 중…' : '회원가입' }}</button>
      </form>
      <KakaoLoginButton :disabled="saving" />
      <p class="au-switch">이미 계정이 있나요? <a href="#/login">로그인</a></p>
    </template>
  </AuthShell>
</template>
