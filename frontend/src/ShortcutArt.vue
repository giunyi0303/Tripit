<script setup>
// 메인 화면 바로가기 카드용 정사각 그림. kind: STAY(숙박권) EXPERIENCE(체험권) TICKET(이용권) AI(코스 추천)
defineProps({ kind: { type: String, default: 'STAY' } });
</script>

<template>
  <svg class="sa" viewBox="0 0 64 64" preserveAspectRatio="xMidYMid meet" width="100%" height="100%" aria-hidden="true" focusable="false">
    <template v-if="kind === 'STAY'">
      <rect x="-400" y="-400" width="864" height="864" fill="#f9d9c4" />
      <circle cx="47" cy="17" r="7" fill="#fdeedd" />
      <rect x="-400" y="46" width="864" height="400" fill="#e7a98c" />
      <rect x="17" y="14" width="30" height="40" rx="2" fill="#2f3b63" />
      <g fill="#f6c97f"><rect x="22" y="20" width="5" height="5" /><rect x="30" y="20" width="5" height="5" /><rect x="38" y="20" width="5" height="5" /><rect x="22" y="29" width="5" height="5" /><rect x="38" y="29" width="5" height="5" /><rect x="22" y="38" width="5" height="5" /><rect x="30" y="38" width="5" height="5" /></g>
      <rect x="29" y="43" width="8" height="11" rx="1" fill="#f9d9c4" />
    </template>
    <template v-else-if="kind === 'EXPERIENCE'">
      <rect x="-400" y="-400" width="864" height="864" fill="#f9d9c4" />
      <circle cx="46" cy="16" r="7" fill="#fdeedd" />
      <path d="M-400 40 H0 C10 34 18 34 28 40 S48 46 64 38 H464 V400 H-400Z" fill="#3a9a9a" />
      <path d="M-400 50 H0 C12 45 20 45 30 50 S50 55 64 48 H464 V400 H-400Z" fill="#23707a" />
      <path d="M31 12 C20 14 15 24 15 30 H47 C47 24 42 14 31 12Z" fill="#e8613a" />
      <path d="M31 12 C27 18 26 24 26 30 M31 12 C35 18 36 24 36 30" stroke="#fdeedd" stroke-width="1.6" fill="none" />
      <path d="M31 30 V46" stroke="#5a3a2a" stroke-width="2.2" stroke-linecap="round" />
    </template>
    <template v-else-if="kind === 'TICKET'">
      <rect x="-400" y="-400" width="864" height="864" fill="#f1e3d3" />
      <g transform="rotate(-10 32 32)">
        <path d="M10 20h44v8a4 4 0 0 0 0 8v8H10v-8a4 4 0 0 0 0-8z" fill="#e8613a" />
        <path d="M42 20v24" stroke="#fdeedd" stroke-width="1.8" stroke-dasharray="3 3" />
        <circle cx="26" cy="32" r="7" fill="none" stroke="#fdeedd" stroke-width="2" />
        <path d="M26 28v4l3 2" stroke="#fdeedd" stroke-width="2" fill="none" stroke-linecap="round" />
      </g>
    </template>
    <template v-else>
      <rect x="-400" y="-400" width="864" height="864" fill="#fbd3bd" />
      <path d="M-400 46 H0 C14 38 26 40 36 46 S54 50 64 42 H464 V400 H-400Z" fill="#eda285" />
      <path d="M12 44 C18 30 30 36 32 28 S44 24 50 18" stroke="#fdf3ea" stroke-width="2.4" stroke-dasharray="4 4" stroke-linecap="round" fill="none" />
      <circle cx="12" cy="44" r="3.5" fill="#fdf3ea" />
      <path d="M50 8c-6 0-10 4.4-10 10 0 7 10 16 10 16s10-9 10-16c0-5.600-4-10-10-10z" fill="#c2410c" />
      <circle cx="50" cy="18" r="3.6" fill="#fdf3ea" />
    </template>
  </svg>
</template>
