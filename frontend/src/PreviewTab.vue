<script setup>
import './Market.css';

defineProps({ route: { type: String, required: true } });
</script>

<template>
  <main v-if="route === '#/courses/saved'" class="market-container market-page">
    <h1>저장한 코스</h1>
    <nav class="account-tabs" aria-label="코스 메뉴">
      <a href="#/courses">코스 추천</a>
      <a href="#/courses/saved" aria-current="page">저장한 코스</a>
    </nav>
    <section class="market-panel market-empty">
      <h2>저장한 여행 코스</h2>
      <p>코스 저장 기능을 준비 중이에요.</p>
    </section>
  </main>

  <main v-else-if="route === '#/chat'" class="market-container market-page">
    <h1>채팅</h1>
    <div class="market-chat">
      <aside class="market-chat-list">
        <h2>대화 목록</h2>
        <p>표시할 대화가 없어요.</p>
      </aside>
      <section class="market-chat-room">
        <div class="market-empty">
          <h2>메시지</h2>
          <p>채팅 기능을 준비 중이에요.</p>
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
