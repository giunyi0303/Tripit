<script setup>
import { computed, ref } from 'vue';
import AuthShell from './AuthShell.vue';
import { sessionRequest } from './security.js';

const emit = defineEmits(['completed', 'expired']);
const nickname = ref('');
const saving = ref(false);
const feedback = ref('');
const ready = computed(() => nickname.value.trim().length > 0 && nickname.value.trim().length <= 50);
async function save() {
  if (saving.value || !ready.value) return;
  saving.value = true;
  feedback.value = '';
  try {
    const response = await sessionRequest('/api/me', {
      method: 'PATCH',
      headers: { 'Content-Type': 'application/json' },
      body: JSON.stringify({ nickname: nickname.value.trim() }),
    });
    if (response.status === 401) {
      emit('expired');
      return;
    }
    if (!response.ok) throw new Error('Nickname setup failed');
    const profile = await response.json();
    if (profile.nicknameSetupRequired !== false || typeof profile.nickname !== 'string') throw new Error('Invalid profile');
    emit('completed', profile);
  } catch {
    feedback.value = '닉네임을 저장하지 못했어요. 잠시 후 다시 시도해 주세요.';
  } finally {
    saving.value = false;
  }
}
</script>

<template>
  <AuthShell>
    <h1 class="au-title">어떤 이름으로 불러드릴까요?</h1>
    <p class="au-sub">트립잇에서 사용할 닉네임을 설정해 주세요.</p>
    <form class="au-form-body" @submit.prevent="save">
      <fieldset :disabled="saving" style="border: 0; padding: 0; margin: 0">
        <label class="au-field">닉네임
          <span class="au-input"><input :value="nickname" @input="nickname = $event.target.value" name="nickname" autocomplete="nickname" autofocus required maxlength="50" placeholder="다른 회원에게 보이는 이름이에요"></span>
          <small class="au-help">1~50자로 입력해 주세요. 내 정보에서 나중에 바꿀 수 있어요.</small>
        </label>
      </fieldset>
      <p v-if="feedback" class="au-error" role="alert">{{ feedback }}</p>
      <button type="submit" class="au-submit" :disabled="saving || !ready">{{ saving ? '저장 중…' : '트립잇 시작하기' }}</button>
    </form>
  </AuthShell>
</template>
