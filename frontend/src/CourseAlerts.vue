<script setup>
import { computed, onUnmounted, ref, watch } from 'vue';
import { sessionPost, sessionRequest } from './security.js';
import { preferenceTags, regions, tripLength } from './courseOptions.js';
import { conditionChips, dateRange, sceneOf, subjJosa } from './courseFormat.js';
import CourseMenu from './CourseMenu.vue';
import CourseArt from './CourseArt.vue';
import CourseIcon from './CourseIcon.vue';
import './Market.css';
import './CourseRecommend.css';

// "이 조건으로 코스가 생기면 알려줘" 목록과 받은 알림. 조건에 맞는 매물이 새로 올라오면 헤더 종 아이콘으로도 알린다.
const props = defineProps({ signedInAs: String, checkingSession: Boolean });

const alerts = ref([]);
const status = ref('loading');
const confirmingId = ref(null);
const deleting = ref(false);
const deleteError = ref('');
let controller = new AbortController();

// 받은 알림
const notices = ref([]);
const noticeStatus = ref('loading');
// 맨 위에 크게 보여 줄 새 알림 (안 읽은 것 중 가장 최근)
const featured = computed(() => notices.value.find(item => !item.read) ?? null);
const restNotices = computed(() => notices.value.filter(item => item !== featured.value));

async function load() {
  controller.abort();
  controller = new AbortController();
  const { signal } = controller;
  status.value = 'loading';
  noticeStatus.value = 'loading';
  void loadNotices(signal);
  try {
    const response = await fetch('/api/course-alerts', { cache: 'no-store', signal });
    if (!response.ok) throw new Error('alerts failed');
    alerts.value = await response.json();
    status.value = 'ready';
  } catch (error) {
    if (error.name !== 'AbortError') status.value = 'error';
  }
}

async function loadNotices(signal) {
  try {
    const response = await fetch('/api/notifications', { cache: 'no-store', signal });
    if (!response.ok) throw new Error('notifications failed');
    notices.value = (await response.json()).items;
    noticeStatus.value = 'ready';
  } catch (error) {
    if (error.name !== 'AbortError') noticeStatus.value = 'error';
  }
}

async function openNotice(item) {
  if (!item.read) {
    item.read = true;
    await sessionPost(`/api/notifications/${item.id}/read`).catch(() => {});
  }
  if (item.link) window.location.hash = item.link;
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

// 알림 제목: 지역과 날짜(없으면 기간). 예: "강릉 12월 25일 ~ 26일", "제주 1박 2일"
function alertTitle(alert) {
  const c = alert.conditions ?? {};
  const region = regions[c.region] ?? '어디든';
  if (c.startDate || c.endDate) return `${region} ${c.startDate && c.endDate ? dateRange(c.startDate, c.endDate) : dateRange(c.startDate ?? c.endDate)}`;
  return c.nights != null ? `${region} ${tripLength(c.nights)}` : region;
}
// 제목에 쓴 지역과 날짜를 뺀 나머지 조건
function alertChips(alert) {
  return conditionChips(alert.conditions ?? {}).filter(chip => !['region', 'dates'].includes(chip.key)).flatMap(chip => chip.text.split(', '));
}
function expiryOf(alert) {
  return alert.active ? `${dateRange(alert.expiresOn)}까지` : '끝남';
}

// 받은 알림이 어느 코스 알림에서 왔는지 (#/courses?alert=번호)
function alertOf(item) {
  const id = Number(item.link?.match(/alert=([0-9]+)/)?.[1]);
  return alerts.value.find(alert => alert.id === id) ?? null;
}
// 알림 본문은 "「매물 이름」 · 강릉 · 1박 2일 · 2명 · 25만 원 이하 · 바다" 모양이다
function partsOf(item) {
  const match = item.body?.match(/^「(.+?)」 · (.+)$/);
  if (!match) return null;
  const parts = match[2].split(' · ');
  return {
    product: match[1],
    region: parts[0] === '어디든' ? '' : parts[0],
    length: parts.find(part => /^\d+박 \d+일$|^당일$/.test(part)),
    tags: parts.filter(part => preferenceTags.includes(part)),
    fits: parts.filter(part => /명$|원 이하$/.test(part)),
  };
}
// "제주 1박 2일 코스가 생겼어요", "강릉 바다 코스가 생겼어요"
function noticeTitle(item) {
  const parts = partsOf(item);
  const name = parts && [parts.region, parts.length ?? parts.tags[0]].filter(Boolean).join(' ');
  return name ? `${name} 코스가 생겼어요` : item.title;
}
function noticeBody(item, long) {
  const parts = partsOf(item);
  if (!parts) return item.body;
  const fits = parts.fits.length ? `${parts.fits.join(', ')} 조건에` : '조건에';
  return long ? `${parts.product}${subjJosa(parts.product)} 올라와 ${fits} 맞는 코스를 만들 수 있어요.` : `${fits} 맞아요.`;
}
function noticeScene(item) {
  const alert = alertOf(item);
  if (alert) return sceneOf(alert.conditions?.region, alert.conditions?.preferences ?? []);
  const region = Object.values(regions).find(name => item.body?.includes(name));
  return sceneOf(region, ['바다', '야경', '산'].filter(tag => item.body?.includes(tag)));
}
// 방금, N분 전, N시간 전, 어제, 그보다 오래되면 날짜
function ago(createdAt) {
  const minutes = Math.floor((Date.now() - new Date(`${createdAt}:00+09:00`).getTime()) / 60000);
  if (minutes < 1) return '방금';
  if (minutes < 60) return `${minutes}분 전`;
  if (minutes < 24 * 60) return `${Math.floor(minutes / 60)}시간 전`;
  if (minutes < 48 * 60) return '어제';
  return dateRange(createdAt);
}

watch(() => props.signedInAs, loginId => { if (loginId) void load(); }, { immediate: true });
onUnmounted(() => controller.abort());
</script>

<template>
  <main class="market-container cr course-page">
    <CourseMenu current="alerts" :signed-in-as="signedInAs" />

    <p v-if="checkingSession" class="cr-status" role="status">로그인 상태를 확인 중이에요.</p>
    <section v-else-if="!signedInAs" class="cr-blank">
      <h2>코스 알림을 보려면 로그인해 주세요</h2>
      <a class="cr-btn cr-btn-primary" href="#/login">로그인</a>
    </section>
    <template v-else>
      <header class="cr-page-title">
        <h1>코스 알림</h1>
        <p>조건에 맞는 코스가 새로 생기면 알려 드려요.</p>
      </header>

      <div class="cr-alerts">
        <section class="cr-alerts-received" aria-labelledby="cr-received-title">
          <div class="cr-section-head">
            <h2 id="cr-received-title">받은 알림</h2>
          </div>
          <p v-if="noticeStatus === 'loading' && !notices.length" class="cr-status" role="status">알림을 불러오는 중이에요.</p>
          <p v-else-if="noticeStatus === 'error' && !notices.length" class="cr-error" role="alert">알림을 불러오지 못했어요.</p>
          <p v-else-if="!notices.length" class="cr-quiet-box">아직 받은 알림이 없어요.</p>
          <template v-else>
            <article v-if="featured" class="cr-notice-featured">
              <CourseArt :scene="noticeScene(featured)" />
              <div>
                <small>새 알림, {{ ago(featured.createdAt) }}</small>
                <h3>{{ noticeTitle(featured) }}</h3>
                <p>{{ noticeBody(featured, true) }}</p>
                <button type="button" class="cr-btn cr-btn-primary" @click="openNotice(featured)">코스 보러 가기</button>
              </div>
            </article>
            <ul class="cr-notice-list">
              <li v-for="item in restNotices" :key="item.id">
                <button type="button" :class="{ 'cr-unread': !item.read }" @click="openNotice(item)">
                  <span class="cr-notice-thumb"><CourseArt :scene="noticeScene(item)" /></span>
                  <span class="cr-notice-text"><b>{{ noticeTitle(item) }}</b><span>{{ noticeBody(item, false) }}</span></span>
                  <small>{{ ago(item.createdAt) }}</small>
                </button>
              </li>
            </ul>
          </template>
        </section>

        <section class="cr-alerts-waiting" aria-labelledby="cr-waiting-title">
          <div class="cr-section-head">
            <h2 id="cr-waiting-title">기다리는 알림{{ status === 'ready' && alerts.length ? ` ${alerts.length}개` : '' }}</h2>
          </div>
          <p v-if="status === 'loading'" class="cr-status" role="status">코스 알림을 불러오는 중이에요.</p>
          <div v-else-if="status === 'error'" class="cr-quiet-box" role="alert">
            <p>알림을 불러오지 못했어요.</p>
            <button type="button" class="cr-btn cr-btn-outline" @click="load">다시 시도</button>
          </div>
          <div v-else-if="!alerts.length" class="cr-quiet-box">
            <p>기다리는 알림이 없어요.</p>
            <a class="cr-btn cr-btn-outline" href="#/courses">코스 추천받기</a>
          </div>
          <template v-else>
            <article v-for="alert in alerts" :key="alert.id" class="cr-wait" :class="{ 'cr-wait-ended': !alert.active }">
              <header>
                <h3>{{ alertTitle(alert) }}</h3>
                <span class="cr-wait-expiry">{{ expiryOf(alert) }}</span>
              </header>
              <ul v-if="alertChips(alert).length" class="cr-tags"><li v-for="chip in alertChips(alert)" :key="chip">{{ chip }}</li></ul>
              <footer>
                <small>{{ alert.hitCount ? `알림 ${alert.hitCount}번 받음` : '아직 맞는 코스가 없어요' }}</small>
                <template v-if="confirmingId === alert.id">
                  <span class="cr-confirm-text">지울까요?</span>
                  <button type="button" class="cr-link cr-link-danger" :disabled="deleting" @click="remove(alert.id)">{{ deleting ? '지우는 중…' : '지우기' }}</button>
                  <button type="button" class="cr-link cr-link-quiet" :disabled="deleting" @click="confirmingId = null">취소</button>
                </template>
                <button v-else type="button" class="cr-link cr-link-quiet" :aria-label="`${alert.summary} 알림 지우기`" @click="confirmingId = alert.id; deleteError = ''">지우기</button>
                <a class="cr-btn cr-btn-outline cr-btn-small" :href="`#/courses?alert=${alert.id}`">지금 추천받기</a>
              </footer>
              <p v-if="confirmingId === alert.id && deleteError" class="cr-error-text" role="alert">{{ deleteError }}</p>
            </article>
          </template>
          <p class="cr-alerts-tip"><CourseIcon name="bell" :size="18" />추천 결과에서 '새 코스 알림'을 누르면 그 조건이 여기에 추가돼요.</p>
        </section>
      </div>
    </template>
  </main>
</template>
