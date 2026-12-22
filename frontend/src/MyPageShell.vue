<script setup>
import { computed } from 'vue';
import './MyPage.css';

// 내 판매 내역·내 정보가 같이 쓰는 틀. 왼쪽은 여행자 패스 카드, 오른쪽(slot)은 화면 내용이다.
// preview는 닉네임을 고치는 동안 카드에 미리 보여 줄 이름이다.
const props = defineProps({
  loginId: { type: String, required: true },
  nickname: { type: String, default: '' },
  loginProvider: { type: String, default: 'LOCAL' },
  preview: { type: String, default: '' },
  tab: { type: String, default: 'sales' },
});
const shownName = computed(() => props.preview.trim() || props.nickname || props.loginId);
const initial = computed(() => Array.from(shownName.value)[0] ?? '');
// 바코드 막대 두께를 정해 둔 순서대로 그린다 (장식)
const widths = [3, 1, 2, 1, 1, 3, 2, 1, 3, 1, 1, 2, 3, 1, 2, 2, 1, 1, 3, 2, 1, 2, 3, 1, 1, 2, 2, 1, 3, 1, 2, 1, 1, 3, 1, 2];
const bars = computed(() => {
  let x = 0;
  return widths.map((width, index) => {
    const bar = { key: index, x, width };
    x += width + 2 + (index % 3 === 0 ? 1 : 0);
    return bar;
  });
});
const barcodeWidth = computed(() => bars.value.at(-1).x + bars.value.at(-1).width);
</script>

<template>
  <div class="mp">
    <nav class="mp-tabs" aria-label="내 계정 메뉴">
      <a href="#/my/sales" :aria-current="tab === 'sales' ? 'page' : undefined">내 판매 내역</a>
      <a href="#/my/profile" :aria-current="tab === 'profile' ? 'page' : undefined">내 정보</a>
    </nav>
    <div class="mp-layout">
      <aside class="mp-pass" aria-label="내 계정">
        <div class="mp-pass-art" aria-hidden="true">
          <svg viewBox="0 0 280 160" preserveAspectRatio="xMidYMid slice">
            <rect width="280" height="160" fill="#f9c4a6" />
            <circle cx="214" cy="62" r="24" fill="#fbdcc0" />
            <path d="M0 96 C50 70 96 70 140 86 C190 104 230 78 280 66 V160 H0Z" fill="#eda285" />
            <rect y="118" width="280" height="42" fill="#d9806a" />
            <path d="M182 128h54M214 138h38" stroke="#f9c4a6" stroke-width="3" stroke-linecap="round" />
            <path d="M36 118h42l-6 11H42z" fill="#364562" />
            <path d="M57 74v43L38 112zM59 84l18 28H59z" fill="#fff6ee" />
          </svg>
          <i class="mp-pass-handle"></i>
        </div>
        <div class="mp-pass-body">
          <span class="mp-avatar" aria-hidden="true">{{ initial }}</span>
          <b class="mp-pass-name">{{ shownName }}</b>
          <small>{{ loginProvider === 'KAKAO' ? '카카오 로그인' : loginId }}</small>
        </div>
        <div class="mp-pass-foot">
          <span><small>Trip:It</small><b>여행자 패스</b></span>
          <svg class="mp-barcode" :viewBox="`0 0 ${barcodeWidth} 32`" :width="barcodeWidth * 1.9" height="60" aria-hidden="true">
            <rect v-for="bar in bars" :key="bar.key" :x="bar.x" y="0" :width="bar.width" height="32" fill="#1d2840" />
          </svg>
        </div>
      </aside>
      <section class="mp-content">
        <slot />
      </section>
    </div>
  </div>
</template>
