<script setup>
import { onUnmounted, ref, watch } from 'vue';
import { sessionRequest } from './security.js';
import CourseMenu from './CourseMenu.vue';
import NotificationPanel from './NotificationPanel.vue';
import './Market.css';
import './CourseRecommend.css';

// "이 조건으로 코스가 생기면 알려줘" 목록. 조건에 맞는 매물이 새로 올라오면 헤더 종 아이콘으로 알린다.
const props = defineProps({ signedInAs: String, checkingSession: Boolean });

const alerts = ref([]);
const status = ref('loading');
const confirmingId = ref(null);
const deleting = ref(false);
const deleteError = ref('');
let controller = new AbortController();

async function load() {
  controller.abort();
  controller = new AbortController();
  status.value = 'loading';
  try {
    const response = await fetch('/api/course-alerts', { cache: 'no-store', signal: controller.signal });
    if (!response.ok) throw new Error('alerts failed');
    alerts.value = await response.json();
    status.value = 'ready';
  } catch (error) {
    if (error.name !== 'AbortError') status.value = 'error';
  }
}

async function remove(id) {
  deleting.value = true;
  deleteError.value = '';
  try {
    const response = await sessionRequest(`/api/course-alerts/${id}`, { method: 'DELETE' });
    if (!response.ok && response.status !== 404) throw new Error('delete failed');
    alerts.value = alerts.value.filter(alert => alert.id !== id);
    confirmingId.value = null;
  } catch {
    deleteError.value = '알림을 지우지 못했어요. 다시 시도해 주세요.';
  } finally {
    deleting.value = false;
  }
}

watch(() => props.signedInAs, loginId => { if (loginId) void load(); }, { immediate: true });
onUnmounted(() => controller.abort());
</script>

<template>
  <main class="market-container market-page course-page">
    <CourseMenu current="alerts" :signed-in-as="signedInAs" />

    <p v-if="checkingSession" role="status">로그인 상태를 확인 중이에요.</p>
    <section v-else-if="!signedInAs" class="message">
      <p>코스 알림을 보려면 로그인해 주세요.</p>
      <a href="#/login">로그인</a>
    </section>
    <template v-else>
      <section class="market-panel course-received" aria-labelledby="course-received-title">
        <h2 id="course-received-title">받은 알림</h2>
        <NotificationPanel open :manage-link="false" />
      </section>
      <h2 class="course-alert-list-title">기다리는 알림</h2>
      <p v-if="status === 'loading'" role="status">코스 알림을 불러오는 중이에요.</p>
      <section v-else-if="status === 'error'" class="market-panel market-empty" role="alert">
        <h2>알림을 불러오지 못했어요</h2>
        <button type="button" @click="load">다시 시도</button>
      </section>
      <section v-else-if="!alerts.length" class="market-panel market-empty">
        <h2>기다리는 알림이 없어요</h2>
        <p>추천 결과에서 '새 코스 알림'으로 만들어요.</p>
        <a class="course-empty-action" href="#/courses">코스 추천받기</a>
      </section>
      <div v-else class="course-results">
        <article v-for="alert in alerts" :key="alert.id" class="market-panel course-card course-alert-card">
          <header class="market-page-heading">
            <div>
              <h2>{{ alert.summary }}</h2>
              <p v-if="alert.hitCount">알림 {{ alert.hitCount }}번 받음</p>
            </div>
            <span class="course-alert-state" :class="{ ended: !alert.active }">{{ alert.active ? `${alert.expiresOn.slice(5).replace('-', '/')}까지` : '끝남' }}</span>
          </header>
          <div class="course-actions">
            <a class="course-alert-search" :href="`#/courses?alert=${alert.id}`">추천받기</a>
            <template v-if="confirmingId === alert.id">
              <span>지울까요?</span>
              <button type="button" :disabled="deleting" @click="remove(alert.id)">{{ deleting ? '지우는 중…' : '지우기' }}</button>
              <button type="button" class="course-secondary" :disabled="deleting" @click="confirmingId = null">취소</button>
            </template>
            <button v-else type="button" class="course-secondary" :aria-label="`${alert.summary} 알림 지우기`" @click="confirmingId = alert.id; deleteError = ''">지우기</button>
          </div>
          <p v-if="confirmingId === alert.id && deleteError" class="signup-error" role="alert">{{ deleteError }}</p>
        </article>
      </div>
    </template>
  </main>
</template>
