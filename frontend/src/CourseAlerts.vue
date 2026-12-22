<script setup>
import { computed, onUnmounted, ref, watch } from 'vue';
import { sessionPost, sessionRequest } from './security.js';
import { preferenceTags, regions, tripLength } from './courseOptions.js';
import { conditionChips, dateRange, nightsBetween, sceneOf, todayKst, won } from './courseFormat.js';
import { isTourPhoto, tourPhotoCredit } from './photoCredit.js';
import CourseMenu from './CourseMenu.vue';
import CourseArt from './CourseArt.vue';
import CourseIcon from './CourseIcon.vue';
import './Market.css';
import './CourseRecommend.css';

// "이 조건으로 코스가 생기면 알려줘" 목록. 받은 알림은 그 알림 카드 안에 도착한 코스로 보여 준다. 조건에 맞는 매물이 새로 올라오면 헤더 종 아이콘으로도 알린다.
const props = defineProps({ signedInAs: String, checkingSession: Boolean });

const alerts = ref([]);
const status = ref('loading');
const confirmingId = ref(null);
const deleting = ref(false);
const deleteError = ref('');
let controller = new AbortController();

// 받은 알림. 화면에 따로 목록을 두지 않고, 어느 코스 알림에서 왔는지 찾아 그 카드 안에 도착 시각과 새 알림 수를 보여 준다
const notices = ref([]);

async function load() {
  controller.abort();
  controller = new AbortController();
  const { signal } = controller;
  status.value = 'loading';
  void loadNotices(signal);
  try {
    const response = await fetch('/api/course-alerts', { cache: 'no-store', signal });
    if (!response.ok) throw new Error('alerts failed');
    alerts.value = await response.json();
    status.value = 'ready';
    alerts.value.filter(hasArrival).slice(0, 6).forEach(alert => void loadArrival(alert));
  } catch (error) {
    if (error.name !== 'AbortError') status.value = 'error';
  }
}

async function loadNotices(signal) {
  try {
    const response = await fetch('/api/notifications', { cache: 'no-store', signal });
    if (response.ok) notices.value = (await response.json()).items;
  } catch {
    // 도착 시각과 새 알림 수만 빠진다
  }
}

// 받은 알림이 어느 코스 알림에서 왔는지 (#/courses?alert=번호)
const alertIdOf = item => Number(item.link?.match(/alert=([0-9]+)/)?.[1]);
const noticesOf = alert => notices.value.filter(item => alertIdOf(item) === alert.id);
const unreadOf = alert => noticesOf(alert).filter(item => !item.read).length;
const hasArrival = alert => alert.hitCount > 0 || noticesOf(alert).length > 0;
// 알림 본문은 "「매물 이름」 · 강릉 · 1박 2일 · ..." 모양이다. 도착한 매물이 든 코스를 먼저 보여 주려고 이름만 꺼낸다
const productOf = item => item?.body?.match(/^「(.+?)」/)?.[1] ?? null;

// 도착한 코스: 알림 조건으로 지금 추천을 받아 맨 앞 코스를 보여 준다. { status: 'loading' | 'ready' | 'error', course }
const arrivals = ref({});
async function loadArrival(alert) {
  arrivals.value = { ...arrivals.value, [alert.id]: { status: 'loading' } };
  try {
    const response = await sessionPost('/api/courses/recommend', {
      headers: { 'Content-Type': 'application/json' },
      body: JSON.stringify({ ...alert.conditions }),
      signal: controller.signal,
    });
    if (!response.ok) throw new Error('recommend failed');
    const courses = (await response.json()).courses ?? [];
    const product = productOf(noticesOf(alert)[0]);
    const course = courses.find(item => item.items.some(it => it.title === product)) ?? courses[0] ?? null;
    arrivals.value = { ...arrivals.value, [alert.id]: course ? { status: 'ready', course } : { status: 'none' } };
  } catch (error) {
    if (error.name !== 'AbortError') arrivals.value = { ...arrivals.value, [alert.id]: { status: 'error' } };
  }
}

// 새로 도착한 코스 목록 (불러오는 중, 실패도 함께)
const arrivalCards = computed(() => alerts.value.filter(alert => arrivals.value[alert.id] && arrivals.value[alert.id].status !== 'none')
  .map(alert => ({ alert, ...arrivals.value[alert.id] })));
const readyCount = computed(() => arrivalCards.value.filter(card => card.status === 'ready').length);
const typeIcon = { STAY: 'bed', TICKET: 'ticket', EXPERIENCE: 'umbrella' };
const itemsOf = course => [...course.items].sort((a, b) => a.dayNo - b.dayNo || a.seq - b.seq);
const discountOf = course => (course.totalOriginPrice > course.totalPrice ? Math.round((1 - course.totalPrice / course.totalOriginPrice) * 100) : 0);
// 알림 조건 중 이 코스가 맞춘 것 (지역, 기간, 취향)
function matchesOf(alert, course) {
  const c = alert.conditions ?? {};
  const tags = new Set(course.items.flatMap(item => item.tags ?? []));
  const nights = nightsBetween(course.startDate, course.endDate);
  const all = [
    c.region && { text: regions[c.region] ?? c.region, ok: c.region === course.region },
    c.nights != null && { text: tripLength(c.nights), ok: c.nights === nights },
    ...(c.preferences ?? []).map(tag => ({ text: tag, ok: tags.has(tag) })),
  ].filter(Boolean);
  return { chips: all.filter(item => item.ok), all: all.length > 0 && all.every(item => item.ok) };
}

// "강릉 바다 1박 2일"
function arrivalTitle(alert, course) {
  const region = regions[course.region] ?? course.region ?? '';
  const tags = course.items.flatMap(item => item.tags ?? []);
  const wanted = alert.conditions?.preferences ?? [];
  const tag = wanted.find(item => tags.includes(item)) ?? tags.find(item => preferenceTags.includes(item));
  return [region, tag, tripLength(nightsBetween(course.startDate, course.endDate))].filter(Boolean).join(' ');
}
const thumbOf = course => course.items.find(item => item.thumbnailUrl)?.thumbnailUrl ?? null;

// "오늘 오전 9:20 도착", "어제 오후 3:05 도착", "12월 20일 오전 9:20 도착"
function arrivedAt(alert) {
  const createdAt = noticesOf(alert)[0]?.createdAt;
  if (!createdAt) return '새 코스 도착';
  const date = createdAt.slice(0, 10);
  const [hour, minute] = createdAt.slice(11, 16).split(':').map(Number);
  const today = todayKst();
  const yesterday = new Date(`${today}T00:00:00Z`);
  yesterday.setUTCDate(yesterday.getUTCDate() - 1);
  const day = date === today ? '오늘' : date === yesterday.toISOString().slice(0, 10) ? '어제' : dateRange(date);
  const time = `${hour < 12 ? '오전' : '오후'} ${hour % 12 || 12}:${String(minute).padStart(2, '0')}`;
  return `${day} ${time} 도착`;
}

// 코스 보기: 안 읽은 알림은 읽음으로 바꾸고 알림 조건으로 추천 화면을 연다
async function openArrival(alert) {
  const unread = noticesOf(alert).filter(item => !item.read);
  unread.forEach(item => { item.read = true; });
  await Promise.all(unread.map(item => sessionPost(`/api/notifications/${item.id}/read`).catch(() => {})));
  window.location.hash = `#/courses?alert=${alert.id}`;
}

async function remove(id) {
  deleting.value = true;
  deleteError.value = '';
  try {
    const response = await sessionRequest(`/api/course-alerts/${id}`, { method: 'DELETE' });
    if (!response.ok && response.status !== 404) throw new Error('delete failed');
    // 지운 알림에서 온 받은 알림도 종 목록에서 뺀다
    const gone = notices.value.filter(item => alertIdOf(item) === id);
    notices.value = notices.value.filter(item => !gone.includes(item));
    gone.forEach(item => void sessionRequest(`/api/notifications/${item.id}`, { method: 'DELETE' }).catch(() => {}));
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
const sceneOfAlert = alert => sceneOf(alert.conditions?.region, alert.conditions?.preferences ?? []);
function daysLeft(alert) {
  const days = Math.round((new Date(`${alert.expiresOn}T00:00:00Z`) - new Date(`${todayKst()}T00:00:00Z`)) / 86400000);
  return days > 0 ? `D-${days}` : 'D-DAY';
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
      <h1 class="cr-visually-hidden">코스 알림</h1>

      <p v-if="status === 'loading'" class="cr-status" role="status">코스 알림을 불러오는 중이에요.</p>
      <div v-else-if="status === 'error'" class="cr-quiet-box" role="alert">
        <p>알림을 불러오지 못했어요.</p>
        <button type="button" class="cr-btn cr-btn-outline" @click="load">다시 시도</button>
      </div>
      <template v-else>
        <!-- 새로 도착한 코스 -->
        <section class="cr-alert-section" aria-labelledby="cr-arrived-title">
          <h2 id="cr-arrived-title" class="cr-section-title">새로 도착한 코스<em v-if="readyCount" class="cr-count"> {{ readyCount }}</em></h2>
          <div v-if="!arrivalCards.length" class="cr-arrived-empty">
            <span class="cr-arrived-empty-art"><CourseArt scene="route" /></span>
            <div>
              <h3>아직 도착한 코스가 없어요</h3>
              <p>새 코스가 생기면 바로 알려 드릴게요. 기다리기 어렵다면 지금 추천받을 수도 있어요.</p>
            </div>
          </div>
          <template v-for="card in arrivalCards" :key="card.alert.id">
            <article v-if="card.status === 'ready'" class="cr-saved cr-arrived">
              <div class="cr-saved-row">
                <div class="cr-saved-art">
                  <img v-if="thumbOf(card.course)" :src="thumbOf(card.course)" alt="" loading="lazy">
                  <CourseArt v-else :scene="sceneOfAlert(card.alert)" />
                  <b v-if="unreadOf(card.alert)" class="cr-new-badge">새 코스</b>
                  <small v-if="thumbOf(card.course) && isTourPhoto(thumbOf(card.course))" class="cr-photo-credit">{{ tourPhotoCredit }}</small>
                </div>
                <div class="cr-saved-body">
                  <p class="cr-saved-when">
                    <span><CourseIcon name="calendar" :size="16" />{{ dateRange(card.course.startDate, card.course.endDate, true) }}</span>
                    <span v-if="card.alert.conditions?.people"><CourseIcon name="people" :size="16" />{{ card.alert.conditions.people }}명</span>
                  </p>
                  <h3>{{ arrivalTitle(card.alert, card.course) }}</h3>
                  <ul class="cr-saved-items">
                    <li v-for="item in itemsOf(card.course)" :key="item.productId">
                      <span class="cr-saved-item-icon"><CourseIcon :name="typeIcon[item.type] ?? 'pin'" :size="16" /></span>{{ item.title }}
                    </li>
                  </ul>
                  <p v-if="matchesOf(card.alert, card.course).chips.length" class="cr-match">
                    <span v-for="chip in matchesOf(card.alert, card.course).chips" :key="chip.text"><CourseIcon name="check" :size="14" />{{ chip.text }}</span>
                    <small>{{ matchesOf(card.alert, card.course).all ? '조건과 모두 맞아요' : '조건 일부와 맞아요' }}</small>
                  </p>
                </div>
                <div class="cr-saved-price">
                  <div class="cr-saved-amount">
                    <small class="cr-arrived-at">{{ arrivedAt(card.alert) }}</small>
                    <del v-if="discountOf(card.course)">{{ won.format(card.course.totalOriginPrice) }}원</del>
                    <strong>{{ won.format(card.course.totalPrice) }}원</strong>
                    <span v-if="discountOf(card.course)"><b>{{ discountOf(card.course) }}% 할인</b>{{ won.format(card.course.totalOriginPrice - card.course.totalPrice) }}원 절약</span>
                  </div>
                  <button type="button" class="cr-btn cr-btn-dark-block cr-btn-block cr-arrived-go" @click="openArrival(card.alert)">코스 보기</button>
                </div>
              </div>
            </article>
            <div v-else class="cr-arrived-empty" :role="card.status === 'error' ? 'alert' : 'status'">
              <span class="cr-arrived-empty-art cr-arrived-retry"><CourseIcon name="refresh" :size="34" /></span>
              <div>
                <h3>{{ card.status === 'error' ? '도착한 코스를 불러오지 못했어요' : '도착한 코스를 불러오는 중이에요' }}</h3>
                <p v-if="card.status === 'error'">잠시 후 다시 시도해 주세요. 기다리는 조건은 그대로 남아 있어요.</p>
              </div>
              <button v-if="card.status === 'error'" type="button" class="cr-btn cr-btn-navy" @click="loadArrival(card.alert)">다시 불러오기</button>
            </div>
          </template>
        </section>

        <!-- 기다리는 조건 -->
        <section class="cr-alert-section" aria-labelledby="cr-waiting-title">
          <h2 id="cr-waiting-title" class="cr-section-title">기다리는 조건<em v-if="alerts.length" class="cr-count"> {{ alerts.length }}</em></h2>
          <div v-if="!alerts.length" class="cr-quiet-box">
            <p>기다리는 조건이 없어요.</p>
            <a class="cr-btn cr-btn-outline" href="#/courses">코스 추천받기</a>
          </div>
          <div v-else class="cr-wait-grid">
            <article v-for="alert in alerts" :key="alert.id" class="cr-wait" :class="{ 'cr-wait-ended': !alert.active }">
              <span class="cr-wait-art"><CourseArt :scene="sceneOfAlert(alert)" :muted="!alert.active" /></span>
              <div class="cr-wait-body">
                <div class="cr-wait-head">
                  <h3>{{ alertTitle(alert) }}</h3>
                  <span v-for="chip in alertChips(alert)" :key="chip" class="cr-wait-chip">{{ chip }}</span>
                </div>
                <p class="cr-wait-status">{{ alert.hitCount ? `알림 ${alert.hitCount}번 받음` : '아직 맞는 코스가 없어요' }}</p>
                <div class="cr-wait-foot">
                  <span v-if="alert.active"><b>{{ daysLeft(alert) }}</b>{{ dateRange(alert.expiresOn) }}까지</span>
                  <span v-else><b>끝남</b>기간이 지났어요</span>
                  <a class="cr-btn cr-btn-outline" :href="`#/courses?alert=${alert.id}`">지금 추천받기</a>
                </div>
              </div>
              <div class="cr-saved-tools">
                <button type="button" class="cr-saved-delete" :class="{ 'cr-on': confirmingId === alert.id }" :disabled="deleting"
                        :aria-label="`${alertTitle(alert)} 알림 지우기`" :aria-expanded="confirmingId === alert.id" title="지우기"
                        @click="confirmingId === alert.id ? (confirmingId = null) : (confirmingId = alert.id, deleteError = '')"><CourseIcon name="trash" :size="18" /></button>
                <div v-if="confirmingId === alert.id" class="cr-confirm" role="group" :aria-label="`${alertTitle(alert)} 알림 지우기 확인`">
                  <span>이 조건을 지울까요?</span>
                  <div>
                    <button type="button" class="cr-confirm-no" :disabled="deleting" @click="confirmingId = null">취소</button>
                    <button type="button" class="cr-confirm-yes" :disabled="deleting" @click="remove(alert.id)">{{ deleting ? '지우는 중…' : '지우기' }}</button>
                  </div>
                  <p v-if="deleteError" class="cr-error-text" role="alert">{{ deleteError }}</p>
                </div>
              </div>
            </article>
          </div>
          <p class="cr-alerts-tip"><CourseIcon name="bell" :size="18" />추천 결과에서 '새 코스 알림'을 누르면 그 조건이 여기에 추가돼요.</p>
        </section>
      </template>
    </template>
  </main>
</template>
