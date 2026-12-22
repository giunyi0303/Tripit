<script setup>
import { computed } from 'vue';
import './Market.css';
import ChatPage from './ChatPage.vue';
import PurchaseRequests from './PurchaseRequests.vue';
import CourseIcon from './CourseIcon.vue';
import './TradePage.css';

const props = defineProps({
  route: { type: String, required: true },
  room: { type: Object, default: null },
  roomId: String,
  chatEvent: Object,
  socketVersion: Number,
});
const emit = defineEmits(['messages-read', 'purchase-notice', 'profile-opened']);
const courses = computed(() => props.route.startsWith('#/courses'));
const saved = computed(() => props.route === '#/courses/saved');

</script>

<template>
  <main v-if="courses" class="market-container market-page">
    <h1>{{ saved ? '저장한 코스' : 'AI 맞춤 여행 코스 추천' }}</h1>
    <nav class="account-tabs" aria-label="코스 메뉴">
      <a href="#/courses" :aria-current="!saved ? 'page' : undefined">코스 추천</a>
      <a href="#/courses/saved" :aria-current="saved ? 'page' : undefined">저장한 코스</a>
    </nav>
    <section v-if="saved" class="market-panel market-empty">
      <h2>저장한 여행 코스</h2>
      <p>코스 저장 기능을 준비 중이에요.</p>
    </section>
    <div v-else class="market-split">
      <section class="market-panel">
        <h2>여행 조건</h2>
        <fieldset disabled class="market-conditions">
          <label>여행 지역<input type="search" placeholder="지역 이름"></label>
          <label>출발 날짜<input type="date"></label>
          <label>종료 날짜<input type="date"></label>
          <label>여행 인원<input type="number" min="1"></label>
          <label>예산 (원)<input type="number" min="0"></label>
          <button type="button">코스 추천받기</button>
        </fieldset>
      </section>
      <section class="market-panel market-empty">
        <h2>추천 일정</h2>
        <p>코스 추천 기능을 준비 중이에요.</p>
      </section>
    </div>
  </main>

  <ChatPage v-else-if="route === '#/chat'" :room-id="roomId" :room="room" :chat-event="chatEvent" :socket-version="socketVersion"
            @messages-read="emit('messages-read')" @purchase-notice="emit('purchase-notice', $event)"
            @profile-opened="emit('profile-opened', $event)" />

  <main v-else class="container tr-page">
    <h1 class="tr-hidden">내 거래</h1>
    <div class="tr-bar">
      <nav class="tr-tabs" aria-label="거래 유형">
        <a href="#/trades" :aria-current="route === '#/trades' ? 'page' : undefined">구매 내역</a>
        <a href="#/trades/sales" :aria-current="route === '#/trades/sales' ? 'page' : undefined">판매 내역</a>
      </nav>
      <a class="tr-manage" href="#/my/sales"><CourseIcon name="ticket" :size="18" />내 매물 관리</a>
    </div>
    <PurchaseRequests :key="route" :sent="route === '#/trades'"
                      @purchase-notice="emit('purchase-notice', $event)"
                      @profile-opened="emit('profile-opened', $event)" />
  </main>
</template>
