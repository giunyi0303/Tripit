<script setup>
// 사진이 없을 때 쓰는 평면 그림. scene: bridge(부산 야경) surf city beach mountain forest. muted면 흐린 회색
defineProps({ scene: { type: String, default: 'city' }, muted: Boolean });
const windows = [0, 1, 2, 3, 4];
</script>

<template>
  <svg class="cr-art" :class="{ 'cr-art-muted': muted }" viewBox="0 0 300 160" preserveAspectRatio="xMidYMid slice" aria-hidden="true" focusable="false">
    <template v-if="scene === 'bridge'">
      <rect width="300" height="160" fill="#2e3b63" />
      <circle cx="262" cy="18" r="11" fill="#f6e6c4" />
      <g fill="#3d4b77">
        <rect x="8" y="70" width="22" height="42" /><rect x="34" y="58" width="16" height="54" /><rect x="120" y="74" width="20" height="38" />
        <rect x="150" y="64" width="16" height="48" /><rect x="236" y="68" width="22" height="44" /><rect x="262" y="78" width="18" height="34" />
      </g>
      <g fill="#f0c27a"><rect x="13" y="78" width="3" height="3" /><rect x="22" y="88" width="3" height="3" /><rect x="40" y="66" width="3" height="3" /><rect x="126" y="84" width="3" height="3" /><rect x="156" y="72" width="3" height="3" /><rect x="244" y="76" width="3" height="3" /></g>
      <rect y="112" width="300" height="48" fill="#1f2a4d" />
      <g stroke="#e9a35b" stroke-width="2" fill="none">
        <path d="M0 96 Q40 104 84 44 Q150 112 216 44 Q258 104 300 96" />
        <path d="M0 110 H300" stroke-width="3" />
        <path d="M100 66V110M120 86V110M140 98V110M160 98V110M180 86V110M200 66V110M40 92V110M60 78V110M240 78V110M260 92V110" stroke-width="1" opacity=".7" />
      </g>
      <rect x="81" y="40" width="6" height="72" fill="#e9a35b" /><rect x="213" y="40" width="6" height="72" fill="#e9a35b" />
      <path d="M150 158 L150 120 L166 154 Z" fill="#f6e6c4" /><path d="M147 120 L147 156 L134 156 Z" fill="#f2a97c" />
      <path d="M40 132h30M200 138h36" stroke="#e9a35b" stroke-width="2" opacity=".45" />
    </template>
    <template v-else-if="scene === 'surf'">
      <rect width="300" height="160" fill="#f3c4a2" /><rect width="300" height="60" fill="#f1b58f" />
      <circle cx="215" cy="66" r="22" fill="#fbe3c4" />
      <rect y="92" width="300" height="68" fill="#4c9a9a" />
      <path d="M0 160 V108 C40 70 110 58 150 82 C170 94 166 112 150 112 C138 112 140 98 126 96 C96 94 60 120 40 160Z" fill="#2e6f78" />
      <path d="M44 120 C70 86 120 74 146 88" stroke="#fff" stroke-width="4" fill="none" stroke-linecap="round" />
      <path d="M200 138 L246 120" stroke="#f6d67a" stroke-width="5" stroke-linecap="round" />
      <circle cx="232" cy="96" r="5" fill="#1f2a37" /><path d="M231 101 L226 116 L234 122 M227 106 L238 110 M227 116 L218 124" stroke="#1f2a37" stroke-width="4" stroke-linecap="round" fill="none" />
    </template>
    <template v-else-if="scene === 'beach'">
      <rect width="300" height="160" fill="#a9d6e2" />
      <rect y="70" width="300" height="44" fill="#3f8ea3" />
      <path d="M0 82h300M0 94h300" stroke="#8cc5d2" stroke-width="2" />
      <path d="M0 116 C80 104 200 104 300 114 V160 H0Z" fill="#ead8b2" />
      <path d="M22 84 a26 14 0 0 1 52 0Z" fill="#d6542b" /><path d="M48 84 L36 126 M48 84 L60 126" stroke="#fff" stroke-width="3" />
      <path d="M232 128 V84 M252 128 V88" stroke="#6b5136" stroke-width="4" />
      <circle cx="226" cy="76" r="16" fill="#3e7a55" /><circle cx="250" cy="70" r="18" fill="#3e7a55" /><circle cx="262" cy="82" r="13" fill="#4b8a60" />
    </template>
    <template v-else-if="scene === 'mountain'">
      <rect width="300" height="160" fill="#cfe5de" />
      <path d="M40 122 L120 52 Q150 40 180 52 L270 122Z" fill="#5f9776" />
      <path d="M118 54 Q150 40 182 54 L170 62 Q150 54 130 62Z" fill="#4c8064" />
      <rect y="118" width="300" height="42" fill="#3e6f4f" />
      <g fill="#2f5c40"><circle cx="16" cy="124" r="13" /><circle cx="48" cy="126" r="13" /><circle cx="80" cy="124" r="13" /><circle cx="112" cy="126" r="13" /><circle cx="144" cy="124" r="13" /><circle cx="176" cy="126" r="13" /><circle cx="208" cy="124" r="13" /><circle cx="240" cy="126" r="13" /><circle cx="272" cy="124" r="13" /><circle cx="300" cy="126" r="13" /></g>
      <g fill="#f2b33d"><circle cx="12" cy="122" r="3" /><circle cx="22" cy="128" r="3" /><circle cx="46" cy="122" r="3" /><circle cx="54" cy="130" r="3" /><circle cx="78" cy="128" r="3" /><circle cx="110" cy="121" r="3" /><circle cx="118" cy="130" r="3" /><circle cx="142" cy="128" r="3" /><circle cx="174" cy="121" r="3" /><circle cx="182" cy="130" r="3" /><circle cx="206" cy="128" r="3" /><circle cx="238" cy="122" r="3" /><circle cx="246" cy="130" r="3" /><circle cx="270" cy="128" r="3" /></g>
      <path d="M0 148h300" stroke="#55606b" stroke-width="6" opacity=".5" />
    </template>
    <template v-else-if="scene === 'gallery'">
      <rect width="300" height="160" fill="#ece2d6" />
      <rect x="34" y="20" width="92" height="74" fill="#fff" stroke="#7a5236" stroke-width="5" />
      <path d="M46 84 L70 52 L84 70 L96 58 L114 84Z" fill="#5f9776" />
      <path d="M212 26 h36 l10 24 h-56z" fill="#cf6a45" />
      <path d="M230 50 V100 M206 100 h48 M210 100 V160 M250 100 V160" stroke="#7a5236" stroke-width="5" fill="none" />
      <rect y="138" width="300" height="22" fill="#e0d3c3" />
    </template>
    <template v-else-if="scene === 'route'">
      <rect width="300" height="160" fill="#fae1d3" />
      <circle cx="210" cy="44" r="17" fill="#fdf0e3" />
      <path d="M0 108 C40 84 80 74 112 82 C150 92 160 110 210 106 C250 102 280 84 300 78 V160 H0Z" fill="#f1bc9e" />
      <path d="M0 132 C70 116 150 112 300 126 V160 H0Z" fill="#e69c7d" />
      <path d="M64 128 C70 106 86 96 106 98 S140 106 160 104 S188 92 202 70" stroke="#fff" stroke-width="3" stroke-dasharray="1 7" stroke-linecap="round" fill="none" />
      <circle cx="64" cy="129" r="7" fill="#24304f" />
      <path d="M206 70 C192 54 188 47 188 38 a18 18 0 0 1 36 0 C224 47 220 54 206 70Z" fill="#e0592a" transform="translate(-4 0)" />
      <circle cx="202" cy="37" r="6.5" fill="#fff" />
    </template>
    <template v-else-if="scene === 'anywhere'">
      <rect width="300" height="160" fill="#fbe3d4" />
      <path d="M0 112 C60 96 120 104 180 96 C230 90 270 96 300 92 V160 H0Z" fill="#f2c2a6" />
      <path d="M0 132 C80 120 170 128 300 118 V160 H0Z" fill="#e9a988" />
      <path d="M70 124 C100 112 112 96 140 94 S190 86 206 62" stroke="#fff" stroke-width="4" stroke-dasharray="2 9" stroke-linecap="round" fill="none" />
      <circle cx="68" cy="125" r="6" fill="#2e3b63" />
      <path d="M212 70 C196 52 192 44 192 34 a20 20 0 0 1 40 0 C232 44 228 52 212 70Z" fill="#e0592a" />
      <circle cx="212" cy="34" r="7.5" fill="#fff" />
    </template>
    <template v-else-if="scene === 'forest'">
      <rect width="300" height="160" fill="#cfe5dc" />
      <path d="M0 98 C60 70 120 72 170 90 C220 70 270 74 300 86 V160 H0Z" fill="#9cc4a3" />
      <rect y="132" width="300" height="28" fill="#e6d5ad" />
      <g fill="#2f6b4a">
        <path d="M14 134 L30 60 L46 134Z" /><path d="M52 134 L70 50 L88 134Z" /><path d="M96 134 L110 70 L124 134Z" /><path d="M132 134 L150 54 L168 134Z" />
        <path d="M176 134 L192 66 L208 134Z" /><path d="M214 134 L232 48 L250 134Z" /><path d="M256 134 L272 64 L288 134Z" />
      </g>
      <g fill="#3f8a5f"><path d="M30 60 L46 134 L30 134Z" /><path d="M70 50 L88 134 L70 134Z" /><path d="M150 54 L168 134 L150 134Z" /><path d="M232 48 L250 134 L232 134Z" /></g>
    </template>
    <template v-else>
      <rect width="300" height="160" fill="#f3b694" /><rect width="300" height="70" fill="#f6c7a7" />
      <circle cx="70" cy="70" r="20" fill="#fbe1c4" />
      <rect y="92" width="300" height="68" fill="#df8a6e" />
      <path d="M20 112h70M34 124h50M24 136h60" stroke="#f6c7a7" stroke-width="3" stroke-linecap="round" />
      <rect x="168" y="26" width="58" height="134" fill="#2e3b63" /><rect x="232" y="52" width="58" height="108" fill="#3d4b77" />
      <g fill="#f6d57d">
        <rect v-for="row in windows" :key="`a${row}`" x="176" :y="36 + row * 22" width="8" height="8" />
        <rect v-for="row in windows" :key="`b${row}`" x="192" :y="36 + row * 22" width="8" height="8" />
        <rect v-for="row in windows" :key="`c${row}`" x="208" :y="36 + row * 22" width="8" height="8" />
        <rect v-for="row in windows.slice(0, 4)" :key="`d${row}`" x="242" :y="62 + row * 22" width="8" height="8" />
        <rect v-for="row in windows.slice(0, 4)" :key="`e${row}`" x="258" :y="62 + row * 22" width="8" height="8" />
        <rect v-for="row in windows.slice(0, 4)" :key="`f${row}`" x="274" :y="62 + row * 22" width="8" height="8" />
      </g>
    </template>
  </svg>
</template>
