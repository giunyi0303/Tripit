<script setup>
import { ref, watch } from 'vue';
import banner from './assets/coast-banner.png';

// 코스 화면들(추천, 저장한 코스, 코스 알림)이 같이 쓰는 배너와 메뉴. 코스 알림의 안 읽은 수는 "코스 알림" 옆에도 보인다.
// compact: 추천 결과가 나오면 배너를 작게 줄여 결과가 먼저 보이게 한다
const props = defineProps({ current: String, signedInAs: String, compact: Boolean });
const unread = ref(0);

async function loadUnread() {
  unread.value = 0;
  if (!props.signedInAs) return;
  try {
    const response = await fetch('/api/notifications', { cache: 'no-store' });
    if (response.ok) unread.value = (await response.json()).unreadCount ?? 0;
  } catch {
    // 숫자만 못 보일 뿐 메뉴는 그대로 쓴다
  }
}

watch(() => props.signedInAs, loadUnread, { immediate: true });
</script>

<template>
  <section class="market-hero course-hero" :class="{ 'course-hero-compact': compact }" :style="{ '--banner': `url(${banner})` }">
    <p class="market-eyebrow">AI 코스 추천</p>
    <h1>양도 매물로 떠나는 알뜰한 여행</h1>
    <p v-if="!compact">조건을 고르거나 말로 적으면 판매 중인 매물로 일정을 짜 드려요. 아무것도 고르지 않아도 괜찮아요.</p>
  </section>
  <nav class="account-tabs" aria-label="코스 메뉴">
    <a href="#/courses" :aria-current="current === 'recommend' ? 'page' : undefined">코스 추천</a>
    <template v-if="signedInAs">
      <a href="#/courses/saved" :aria-current="current === 'saved' ? 'page' : undefined">저장한 코스</a>
      <a href="#/courses/alerts" :aria-current="current === 'alerts' ? 'page' : undefined">
        코스 알림<span v-if="unread && current !== 'alerts'" class="course-menu-unread"> {{ unread > 9 ? '9+' : unread }}</span>
      </a>
    </template>
  </nav>
</template>
