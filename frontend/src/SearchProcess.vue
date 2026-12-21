<script setup>
import { computed, ref, watch } from 'vue';
import { regions, relaxedLabels } from './courseOptions.js';
import './SearchProcess.css';

// 개발자(TRIPIT_DEV_IDS)에게만 보이는 "탐색 과정 보기". 조합 엔진이 조합을 어떻게 줄였는지 보여준다. LLM은 부르지 않는다.
const props = defineProps({ requestId: String });

const open = ref(false);
const report = ref(null);
const status = ref('');
const number = new Intl.NumberFormat('ko-KR');

async function load() {
  status.value = 'loading';
  try {
    const response = await fetch(`/api/dev/search-report?requestId=${encodeURIComponent(props.requestId)}`, { cache: 'no-store' });
    if (!response.ok) throw new Error('report failed');
    report.value = await response.json();
    status.value = 'ready';
  } catch {
    status.value = 'error';
  }
}

function toggle() {
  open.value = !open.value;
  if (open.value && report.value?.requestId !== props.requestId) void load();
}

watch(() => props.requestId, () => {
  report.value = null;
  if (open.value) void load();
});

// 1.2만, 3.4억처럼 읽기 쉬운 큰 수
function big(n) {
  for (const [unit, size] of [['해', 1e20], ['경', 1e16], ['조', 1e12], ['억', 1e8], ['만', 1e4]]) {
    if (n >= size) return `${(n / size).toFixed(n >= size * 10 ? 0 : 1)}${unit}`;
  }
  return number.format(Math.round(n));
}

// 후보를 한꺼번에 섞을 때의 경우의 수 2^n - 1. 너무 크면 2^n으로만 쓴다
function naive(n) {
  return n > 76 ? `2^${n}` : big(2 ** n - 1);
}

function stepLabel(step) {
  return step.relaxation ? relaxedLabels[step.relaxation] ?? step.relaxation : '처음 조건';
}

// 단계마다 엔진이 실제로 확인한 수(점수를 매긴 조합 + 넣으려다 버린 수)와 전체 경우의 수 대비 비율
const steps = computed(() => (report.value?.steps ?? []).map(step => {
  const checked = step.validCombinations + step.rejectedTotal;
  const maxRejected = Math.max(1, ...step.rejected.map(r => r.count));
  return {
    ...step,
    label: stepLabel(step),
    regionNames: step.regions.map(code => regions[code] ?? code).join(', ') || '없음',
    checked,
    ratio: step.possibleCombinations ? checked / step.possibleCombinations : 0,
    bars: step.rejected.filter(r => r.count > 0).sort((a, b) => b.count - a.count)
      .map(r => ({ ...r, width: `${Math.max(2, (r.count / maxRejected) * 100)}%` })),
  };
}));

function percent(ratio) {
  if (!ratio) return '0%';
  if (ratio < 0.0001) return '0.01% 미만';
  return `${(ratio * 100).toFixed(ratio < 0.01 ? 2 : 1)}%`;
}
</script>

<template>
  <section class="search-process">
    <button type="button" class="search-process-toggle" :aria-expanded="open" @click="toggle">
      {{ open ? '탐색 과정 닫기' : '탐색 과정 보기' }} <small>개발자</small>
    </button>
    <div v-if="open" class="market-panel search-process-body">
      <p v-if="status === 'loading'" role="status">탐색 기록을 불러오는 중이에요.</p>
      <p v-else-if="status === 'error'" class="signup-error" role="alert">탐색 기록을 불러오지 못했어요. 서버를 다시 켰다면 다시 추천받아 주세요.</p>
      <template v-else-if="report">
        <p v-if="report.cacheHit" class="search-process-cache">같은 조건의 결과를 캐시에서 바로 가져와 탐색하지 않았어요 ({{ number.format(report.totalMs) }}ms). 조건을 조금 바꿔 다시 찾으면 탐색 과정이 보여요.</p>
        <template v-else>
          <ol class="search-funnel">
            <li><span>판매 중 매물</span><strong>{{ number.format(report.onSaleProducts) }}개</strong><small>위치가 있어 추천에 쓸 수 있는 매물</small></li>
            <template v-for="step in steps" :key="step.label">
              <li class="search-step-title" v-if="steps.length > 1"><span>{{ step.label }}</span></li>
              <li v-if="!step.candidates"><span>조건에 맞는 후보</span><strong>0개</strong><small>{{ step.regionNames }} · 탐색할 매물이 없어요</small></li>
              <template v-else>
              <li><span>조건에 맞는 후보</span><strong>{{ number.format(step.candidates) }}개</strong><small>{{ step.regionNames }}</small></li>
              <li class="search-big"><span>한꺼번에 섞으면</span><strong>{{ naive(step.candidates) }}가지</strong><small>후보 {{ number.format(step.candidates) }}개를 넣거나 빼는 모든 경우 (2^{{ step.candidates }})</small></li>
              <li v-if="step.trips > 1" class="search-big"><span>여행별로 나누면</span><strong>{{ big(step.possibleCombinations) }}가지</strong><small>지역 × 출발일로 여행 {{ number.format(step.trips) }}개를 만들고, 여행마다 그 기간에 쓸 수 있는 매물만 섞음</small></li>
              <li class="search-good"><span>실제로 확인</span><strong>{{ number.format(step.checked) }}번</strong><small>가지치기로 여행별 경우의 수의 {{ percent(step.ratio) }}만 확인 · {{ number.format(step.engineMs) }}ms{{ step.truncated ? ' · 노드 상한에서 멈춤' : '' }}</small></li>
              <li v-if="step.bars.length" class="search-pruned">
                <span>넣지 못하고 버린 이유</span>
                <ul>
                  <li v-for="bar in step.bars" :key="bar.reason">
                    <span>{{ bar.label }}</span>
                    <i :style="{ width: bar.width }"></i>
                    <b>{{ number.format(bar.count) }}</b>
                  </li>
                </ul>
                <small>한 번 버리면 그 매물을 더한 조합은 모두 건너뛰어요.</small>
              </li>
              <li><span>점수를 매긴 조합</span><strong>{{ number.format(step.validCombinations) }}개</strong><small>예산·시간·이동 조건을 모두 지킨 조합 · 이 중 점수 상위 {{ number.format(step.courses) }}개를 코스 후보로 남김</small></li>
              </template>
            </template>
            <li><span>이동시간 검증</span><strong>{{ number.format(report.verifyRejected) }}개 빠짐</strong><small>실제 경로로 다시 재서 일정이 안 맞는 코스 · {{ number.format(report.verifyMs) }}ms</small></li>
            <li class="search-final"><span>보여준 코스</span><strong>{{ report.selected }}개</strong><small>비슷한 코스는 다양성 감점으로 거름 · 전체 {{ number.format(report.totalMs) }}ms</small></li>
          </ol>
        </template>
      </template>
    </div>
  </section>
</template>
