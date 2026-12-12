<script setup>
import { nextTick, ref } from 'vue';
import { sessionRequest } from './security.js';

const props = defineProps({
  loginId: { type: String, required: true },
  nickname: { type: String, required: true },
});
const emit = defineEmits(['updated']);
const editing = ref(false);
const saving = ref(false);
const draft = ref('');
const message = ref('');
const failed = ref(false);
const input = ref(null);
const editButton = ref(null);

async function beginEdit() {
  draft.value = props.nickname;
  message.value = '';
  editing.value = true;
  await nextTick();
  input.value?.focus();
}

async function finishEdit() {
  editing.value = false;
  await nextTick();
  editButton.value?.focus();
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
  <section class="profile-card" aria-labelledby="my-profile-title">
    <h2 id="my-profile-title">계정 정보</h2>
    <dl class="profile-fields">
      <div>
        <dt>로그인 아이디</dt>
        <dd>{{ loginId }}</dd>
      </div>
      <div>
        <dt>닉네임</dt>
        <dd>
          <form v-if="editing" class="profile-edit" @submit.prevent="saveNickname">
            <input ref="input" v-model="draft" aria-label="새 닉네임" maxlength="50" :disabled="saving" required>
            <div class="profile-actions">
              <button type="submit" :disabled="saving">{{ saving ? '저장 중…' : '저장' }}</button>
              <button type="button" class="profile-secondary" :disabled="saving" @click="finishEdit">취소</button>
            </div>
          </form>
          <div v-else class="profile-value">
            <span>{{ nickname || '—' }}</span>
            <button ref="editButton" type="button" class="profile-secondary" @click="beginEdit">닉네임 수정</button>
          </div>
        </dd>
      </div>
    </dl>
    <p v-if="message" :role="failed ? 'alert' : 'status'" :class="{ 'signup-error': failed }">{{ message }}</p>
  </section>
  <section class="profile-card password-card" aria-labelledby="password-settings">
    <div class="profile-value">
      <h2 id="password-settings">비밀번호</h2>
      <a class="password-link" href="#/my/profile/password">비밀번호 변경</a>
    </div>
  </section>
  <section class="profile-card password-card" aria-labelledby="withdrawal-settings">
    <div class="profile-value">
      <h2 id="withdrawal-settings">회원탈퇴</h2>
      <a class="password-link withdrawal-link" href="#/my/profile/withdrawal">회원탈퇴</a>
    </div>
  </section>
</template>
