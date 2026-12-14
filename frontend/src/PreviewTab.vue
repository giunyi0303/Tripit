<script setup>
import { computed } from 'vue';
import './Market.css';

const props = defineProps({
  route: { type: String, required: true },
  room: { type: Object, default: null },
});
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

  <main v-else-if="route === '#/chat'" class="market-container market-page">
    <h1>채팅</h1>
    <div class="market-chat">
      <aside class="market-chat-list">
        <h2>대화 목록</h2>
        <div v-if="room" class="market-current-chat">
          <strong>{{ room.sellerNickname || '판매자' }}</strong>
          <p>{{ room.title }}</p>
        </div>
        <p v-else>상품 상세에서 판매자와 대화를 시작할 수 있어요.</p>
      </aside>
      <section class="market-chat-room" :class="{ 'market-chat-room-active': room }">
        <header v-if="room" class="market-room-heading">
          <div>
            <h2>{{ room.sellerNickname || '판매자' }}</h2>
            <p>채팅방 #{{ room.id }}</p>
          </div>
          <a :href="`#/products/${room.productId}`">상품 상세</a>
        </header>
        <div class="market-empty">
          <h2>{{ room ? '메시지 기능을 준비 중이에요' : '대화를 선택해 주세요' }}</h2>
          <p v-if="room">{{ room.title }}</p>
        </div>
        <div class="market-composer">
          <input type="text" aria-label="메시지" placeholder="메시지를 입력하세요" disabled>
          <button type="button" disabled>보내기</button>
        </div>
      </section>
    </div>
  </main>

  <main v-else class="market-container market-page">
    <div class="market-page-heading">
      <h1>내 거래</h1>
      <a class="market-button" href="#/my/sales">내 판매 내역</a>
    </div>
    <section class="market-panel market-empty">
      <h2>거래 내역</h2>
      <p>구매·판매 거래 내역 기능을 준비 중이에요.</p>
    </section>
  </main>
</template>
