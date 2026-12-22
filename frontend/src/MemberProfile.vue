<script setup>
import { nextTick, onUnmounted, ref, watch } from 'vue';
import { sessionRequest } from './security.js';
import CourseIcon from './CourseIcon.vue';
import MemberPasswordChange from './MemberPasswordChange.vue';

const props = defineProps({
  loginId: { type: String, required: true },
  nickname: { type: String, required: true },
  openPassword: Boolean,
  loginProvider: { type: String, default: 'LOCAL' },
  passwordChangeAllowed: { type: Boolean, default: false },
});
// preview: 닉네임을 고치는 동안 왼쪽 카드에 미리 보여 줄 이름 (끝나면 빈 문자열)
const emit = defineEmits(['updated', 'preview', 'password-changed']);
const editing = ref(false);
const changingPassword = ref(props.openPassword && props.passwordChangeAllowed);
const saving = ref(false);
const draft = ref('');
const message = ref('');
const failed = ref(false);
const input = ref(null);
const editButton = ref(null);
const passwordButton = ref(null);

watch(draft, value => { if (editing.value) emit('preview', value); });
onUnmounted(() => emit('preview', ''));

async function beginEdit() {
  draft.value = props.nickname;
  message.value = '';
  changingPassword.value = false;
  editing.value = true;
  await nextTick();
  input.value?.focus();
}

async function finishEdit() {
  editing.value = false;
  emit('preview', '');
  await nextTick();
  editButton.value?.focus();
}

async function togglePassword() {
  if (!props.passwordChangeAllowed) return;
  const opening = !changingPassword.value;
  if (opening && editing.value) await finishEdit();
  changingPassword.value = opening;
  if (!opening) {
    await nextTick();
    passwordButton.value?.focus();
  }
}

function passwordChanged() {
  changingPassword.value = false;
  emit('password-changed');
}

async function saveNickname() {
  if (saving.value) return;
  const updated = draft.value.trim();
  failed.value = true;
  if (!updated || updated.length > 50) {
    message.value = '닉네임을 1~50자로 입력해 주세요.';
    return;
  }

  saving.value = true;
  message.value = '';
  try {
    const response = await sessionRequest('/api/me', {
      method: 'PATCH',
      headers: { 'Content-Type': 'application/json' },
      body: JSON.stringify({ nickname: updated }),
    });
    if (response.status === 401 || response.status === 403) {
      message.value = '로그인 상태를 확인한 뒤 다시 시도해 주세요.';
      return;
    }
    if (!response.ok) throw new Error('Nickname update failed');
    const profile = await response.json();
    if (profile.loginId !== props.loginId || typeof profile.nickname !== 'string') {
      throw new Error('Invalid profile response');
    }
    emit('updated', profile.nickname);
    failed.value = false;
    message.value = '닉네임을 변경했어요.';
    await finishEdit();
  } catch {
    message.value = '저장하지 못했어요. 잠시 후 다시 시도해 주세요.';
  } finally {
    saving.value = false;
  }
}
</script>

<template>
  <section class="mp-card" aria-labelledby="my-profile-title">
    <h2 id="my-profile-title">계정 정보</h2>
    <ul class="mp-rows">
      <li>
        <div class="mp-row">
          <span class="mp-row-icon"><CourseIcon name="idCard" :size="22" /></span>
          <span class="mp-row-text"><small>{{ loginProvider === 'KAKAO' ? '로그인 방식' : '로그인 아이디' }}</small><b>{{ loginProvider === 'KAKAO' ? '카카오 로그인' : loginId }}</b></span>
        </div>
      </li>
      <li>
        <div class="mp-row">
          <span class="mp-row-icon"><CourseIcon name="smile" :size="22" /></span>
          <span class="mp-row-text"><small>닉네임</small><b>{{ nickname || '—' }}</b></span>
          <button v-if="!editing" ref="editButton" type="button" class="mp-soft-btn" @click="beginEdit">수정</button>
        </div>
        <form v-if="editing" class="mp-panel" @submit.prevent="saveNickname">
          <label class="mp-field">새 닉네임
            <span class="mp-input">
              <input ref="input" v-model="draft" maxlength="50" :disabled="saving" required autocomplete="off">
              <small>{{ Array.from(draft).length }}자</small>
            </span>
          </label>
          <div class="mp-actions">
            <button type="button" class="mp-text-btn" :disabled="saving" @click="finishEdit">취소</button>
            <button type="submit" class="mp-btn mp-btn-primary" :disabled="saving">{{ saving ? '저장 중…' : '저장' }}</button>
          </div>
        </form>
      </li>
      <li v-if="passwordChangeAllowed">
        <div class="mp-row">
          <span class="mp-row-icon"><CourseIcon name="lock" :size="22" /></span>
          <span class="mp-row-text"><small>비밀번호</small><b class="mp-dots" aria-label="비밀번호는 보이지 않아요">••••••••</b></span>
          <button v-if="!changingPassword" ref="passwordButton" type="button" class="mp-soft-btn" @click="togglePassword">변경</button>
        </div>
        <MemberPasswordChange v-if="changingPassword" @changed="passwordChanged" @cancel="togglePassword" />
      </li>
    </ul>
    <p v-if="message" :role="failed ? 'alert' : 'status'" :class="failed ? 'mp-error' : 'mp-ok'">{{ message }}</p>
  </section>
  <p class="mp-leave">더 이상 트립잇을 이용하지 않으시나요? <a href="#/my/profile/withdrawal">회원탈퇴</a></p>
</template>
