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
  <main class="market-container market-page">
    <CourseMenu current="alerts" :signed-in-as="signedInAs" />

    <p v-if="checkingSession" role="status">로그인 상태를 확인 중이에요.</p>
    <section v-else-if="!signedInAs" class="message">
      <p>코스 알림을 보려면 로그인해 주세요.</p>
      <a href="#/login">로그인</a>
    </section>
    <template v-else>
      <p class="course-hint course-alert-intro">조건에 맞는 매물이 새로 올라와 코스가 완성되면 헤더 종 아이콘과 아래 '받은 알림'으로 알려 드려요. 날짜를 정한 알림은 그 날짜가 지나면, 정하지 않은 알림은 30일 뒤에 끝나요.</p>
      <section class="market-panel course-received" aria-labelledby="course-received-title">
        <h2 id="course-received-title">받은 알림</h2>
        <NotificationPanel open :manage-link="false" />
      </section>
      <h2 class="course-alert-list-title">기다리는 코스 알림</h2>
      <p v-if="status === 'loading'" role="status">코스 알림을 불러오는 중이에요.</p>
      <section v-else-if="status === 'error'" class="market-panel market-empty" role="alert">
        <h2>코스 알림을 불러오지 못했어요</h2>
        <button type="button" @click="load">다시 시도</button>
      </section>
      <section v-else-if="!alerts.length" class="market-panel market-empty">
        <h2>기다리는 코스 알림이 없어요</h2>
        <p>추천 결과에서 '새 코스 알림'을 누르면, 조건에 맞는 매물이 올라올 때 알려 드려요.</p>
        <a class="course-empty-action" href="#/courses">코스 추천받기</a>
      </section>
      <div v-else class="course-results">
        <article v-for="alert in alerts" :key="alert.id" class="market-panel course-card course-alert-card">
          <header class="market-page-heading">
            <div>
              <h2>{{ alert.summary }}</h2>
              <p>{{ alert.createdAt.slice(0, 10) }} 만듦 · {{ alert.active ? `${alert.expiresOn}까지 기다려요` : '기간이 끝났어요' }}</p>
            </div>
            <span class="course-alert-state" :class="{ ended: !alert.active }">{{ alert.active ? '기다리는 중' : '끝남' }}</span>
          </header>
          <p class="course-alert-hits">{{ alert.hitCount ? `코스가 생겨 ${alert.hitCount}번 알려 드렸어요 · 마지막 ${alert.lastHitAt.slice(5, 16).replace('T', ' ')}` : '아직 맞는 매물이 올라오지 않았어요.' }}</p>
          <div class="course-actions">
            <a class="course-alert-search" :href="`#/courses?alert=${alert.id}`">이 조건으로 추천받기</a>
            <template v-if="confirmingId === alert.id">
              <span>이 알림을 지울까요?</span>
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
