<script setup>
import ShortcutArt from './ShortcutArt.vue';
import CourseArt from './CourseArt.vue';
import './AuthPage.css';

// 로그인·회원가입이 같이 쓰는 틀. 왼쪽은 서비스 소개와 예시 티켓, 오른쪽(slot)은 폼이다
const samples = [
  { title: '강릉 바다 숙소 1박', note: '숙박권, 2명', percent: 40, price: '90,000원', scene: 'beach', kind: 'STAY' },
  { title: '부산 요트 투어', note: '체험권, 3명', percent: 45, price: '62,000원', scene: 'bridge', kind: 'EXPERIENCE' },
  { title: '제주 2박 3일', note: '숙박권, 2명', percent: 38, price: '142,000원', scene: 'mountain', kind: 'STAY' },
];
</script>

<template>
  <main class="container au">
    <div class="au-card">
      <section class="au-intro" aria-label="트립잇 소개">
        <h2>못 가게 된 여행이<br>누군가의 여행이 돼요</h2>
        <p>양도 상품으로 떠나는 여행, 트립잇</p>
        <ul class="au-samples" aria-hidden="true">
          <li v-for="sample in samples" :key="sample.title">
            <span class="au-sample-art"><ShortcutArt :kind="sample.kind" /></span>
            <span class="au-sample-text"><b>{{ sample.title }}</b><small>{{ sample.note }}</small></span>
            <span class="au-sample-price"><em>{{ sample.percent }}%</em><b>{{ sample.price }}</b></span>
          </li>
        </ul>
      </section>
      <section class="au-form">
        <slot />
      </section>
    </div>
  </main>
</template>
