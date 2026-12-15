<script setup>
import { computed, onUnmounted, ref, watch } from 'vue';
import './Market.css';
import './LlmDashboard.css';

// 발표·시연용 LLM 지표. 백엔드 .env의 TRIPIT_DEV_IDS에 적은 아이디로 로그인해야 볼 수 있다.
const props = defineProps({ signedInAs: String, checkingSession: Boolean });

const ranges = [{ days: 1, label: '오늘' }, { days: 7, label: '7일' }, { days: 30, label: '30일' }, { days: 0, label: '전체' }];
const callTypes = { PARSE: '문장 변환', REASON: '추천 이유' };
const errorLabels = {
  FACT_MISMATCH: '사실과 다른 내용 (할루시네이션)',
  TIMEOUT: '응답 시간 초과',
  NETWORK_ERROR: '네트워크 오류',
  INVALID_RESPONSE: '잘못된 응답',
  INVALID_JSON: 'JSON이 아닌 답',
  SCHEMA_INVALID: '형식이 맞지 않는 답',
  BUSINESS_INVALID: '조건 규칙 위반 (과거 날짜 등)',
  FORMAT_INVALID: '문장 형식 위반',
};
const days = ref(7);
const includeMock = ref(false);
const status = ref('loading');
const stats = ref(null);
const alertStats = ref(null);
const number = new Intl.NumberFormat('ko-KR');
let controller = new AbortController();

const percent = value => value == null ? '–' : `${(value * 100).toFixed(value > 0 && value < 0.1 ? 1 : 0)}%`;
const ms = value => value == null ? '–' : value >= 1000 ? `${(value / 1000).toFixed(1)}초` : `${value}ms`;

async function load() {
  controller.abort();
  controller = new AbortController();
  const { signal } = controller;
  status.value = 'loading';
  try {
    const response = await fetch(`/api/dev/llm-stats?days=${days.value}&includeMock=${includeMock.value}`, { cache: 'no-store', signal });
    if (response.status === 403) { status.value = 'forbidden'; return; }
    if (!response.ok) throw new Error('stats failed');
    stats.value = await response.json();
    status.value = 'ready';
    // 코스 알림 지표는 없어도 LLM 지표는 보여준다
    const alerts = await fetch(`/api/dev/course-alert-stats?days=${days.value}`, { cache: 'no-store', signal }).catch(() => null);
    alertStats.value = alerts?.ok ? await alerts.json() : null;
  } catch {
    if (!signal.aborted) status.value = 'error';
  }
}

watch(() => [props.signedInAs, days.value, includeMock.value], ([loginId]) => {
  if (loginId) void load();
}, { immediate: true });
onUnmounted(() => controller.abort());

const summary = computed(() => stats.value?.summary);
const llmFailures = computed(() => summary.value ? summary.value.llmCalls - Math.round((summary.value.llmSuccessRate ?? 0) * summary.value.llmCalls) : 0);
const cards = computed(() => {
  const s = summary.value;
  if (!s) return [];
  return [
    { label: '폴백률', value: percent(s.fallbackRate), note: `${number.format(s.fallbacks)}번을 규칙 파서·기본 문장으로 대신함`, tone: 'warn' },
    { label: '할루시네이션 차단', value: percent(s.hallucinationRate), note: `추천 이유 검증에서 ${s.hallucinations}번 막음`, tone: 'warn' },
    { label: '평균 응답시간', value: ms(s.avgLatencyMs), note: `95%는 ${ms(s.p95LatencyMs)} 안에 응답` },
    { label: '캐시 적중률', value: percent(s.cacheHitRate), note: `${number.format(s.cacheHits)}번은 LLM 없이 바로 응답` },
    { label: 'LLM 답 통과율', value: percent(s.llmSuccessRate), note: `LLM 호출 ${number.format(s.llmCalls)}번 기준` },
    { label: '토큰', value: number.format(s.inputTokens + s.outputTokens), note: `입력 ${number.format(s.inputTokens)} · 출력 ${number.format(s.outputTokens)}` },
  ];
});
const alertCards = computed(() => {
  const a = alertStats.value;
  if (!a) return [];
  return [
    { label: '기다리는 조건', value: number.format(a.activeAlerts), note: '지금 알림을 기다리는 코스 조건' },
    { label: '확인한 새 매물', value: number.format(a.productsChecked), note: `조건 ${number.format(a.alertsChecked)}개와 맞춰 봄` },
    { label: '조건 하나 확인', value: a.avgCheckMs == null ? '–' : `${Math.round(a.avgCheckMs)}ms`, note: '새 매물로 코스가 완성되는지 확인한 평균 시간' },
    { label: '보낸 알림', value: number.format(a.notificationsSent), note: 'LLM 없이 코스 조합 엔진으로 찾음' },
    { label: '알림 열어 봄', value: percent(a.openRate), note: `${number.format(a.notificationsOpened)}번 눌러 봄 (구매 기능이 생기면 구매율로 바꿈)`, tone: 'warn' },
  ];
});
const maxLatency = computed(() => Math.max(1, ...(stats.value?.byVersion ?? []).map(v => v.avgLatencyMs ?? 0)));
const maxDay = computed(() => Math.max(1, ...(stats.value?.byDay ?? []).map(d => d.calls)));
const maxError = computed(() => Math.max(1, ...(stats.value?.errors ?? []).map(e => e.count)));
</script>

<template>
  <main class="market-container market-page llm-page">
    <section class="llm-hero">
      <p class="market-eyebrow">개발자 화면</p>
      <h1>LLM 지표</h1>
      <p>ai_call_logs 기록으로 계산해요. LLM이 실패해도 재시도, 규칙 파서, 기본 문장으로 화면은 그대로 응답해요.</p>
    </section>

    <p v-if="checkingSession" role="status">로그인 상태를 확인 중이에요.</p>
    <section v-else-if="!signedInAs" class="message">
      <p>개발자 아이디로 로그인해 주세요.</p>
      <a href="#/login">로그인</a>
    </section>
    <section v-else-if="status === 'forbidden'" class="market-panel llm-empty">
      <h2>개발자만 볼 수 있어요</h2>
      <p>백엔드 <code>.env</code>의 <code>TRIPIT_DEV_IDS</code>에 이 아이디({{ signedInAs }})를 넣고 서버를 다시 켜 주세요.</p>
    </section>
    <template v-else>
      <div class="llm-toolbar">
        <div class="llm-ranges" role="radiogroup" aria-label="기간">
          <label v-for="range in ranges" :key="range.days" :class="{ active: days === range.days }">
            <input v-model="days" type="radio" name="llm-range" :value="range.days">{{ range.label }}
          </label>
        </div>
        <label class="llm-mock"><input v-model="includeMock" type="checkbox">모의 LLM 기록 포함</label>
        <button type="button" class="llm-refresh" :disabled="status === 'loading'" @click="load">새로고침</button>
      </div>

      <section v-if="status === 'error'" class="market-panel llm-empty" role="alert">
        <h2>지표를 불러오지 못했어요</h2>
        <button type="button" class="llm-refresh" @click="load">다시 시도</button>
      </section>
      <p v-else-if="!stats" role="status">지표를 불러오는 중이에요.</p>
      <section v-else-if="!summary.calls" class="market-panel llm-empty">
        <h2>이 기간에는 기록이 없어요</h2>
        <p>기간을 늘리거나 코스 추천을 몇 번 받아 보세요.</p>
      </section>
      <div v-else class="llm-body" :class="{ 'llm-stale': status === 'loading' }">
        <section class="llm-headline">
          <strong>호출 {{ number.format(summary.calls) }}번 · LLM 실패 {{ number.format(llmFailures) }}번은 모두 대신 응답</strong>
          <span>LLM 답이 실패하면 다시 요청하거나, 규칙 파서와 기본 문장으로 대신해 화면은 그대로 보여줘요. 규칙 파서로 바로 끝난 {{ number.format(summary.ruleResolved) }}번과 캐시 적중 {{ number.format(summary.cacheHits) }}번은 LLM을 부르지 않았어요.</span>
        </section>

        <ul class="llm-cards">
          <li v-for="card in cards" :key="card.label" :class="card.tone">
            <span>{{ card.label }}</span>
            <strong>{{ card.value }}</strong>
            <small>{{ card.note }}</small>
          </li>
        </ul>

        <div class="llm-grid">
          <section class="market-panel">
            <h2>기능별</h2>
            <div class="llm-scroll">
            <table class="llm-table">
              <thead><tr><th>기능</th><th>호출</th><th>LLM 호출</th><th>통과율</th><th>폴백률</th><th>평균 응답</th></tr></thead>
              <tbody>
                <tr v-for="type in stats.byType" :key="type.callType">
                  <th>{{ callTypes[type.callType] ?? type.callType }}</th>
                  <td>{{ number.format(type.summary.calls) }}</td>
                  <td>{{ number.format(type.summary.llmCalls) }}</td>
                  <td>{{ percent(type.summary.llmSuccessRate) }}</td>
                  <td>{{ percent(type.summary.fallbackRate) }}</td>
                  <td>{{ ms(type.summary.avgLatencyMs) }}</td>
                </tr>
              </tbody>
            </table>
            </div>
          </section>

          <section class="market-panel">
            <h2>실패 원인</h2>
            <p v-if="!stats.errors.length" class="llm-muted">실패한 호출이 없어요.</p>
            <ul v-else class="llm-bars">
              <li v-for="error in stats.errors" :key="error.code">
                <span>{{ errorLabels[error.code] ?? error.code }}</span>
                <div class="llm-bar"><i :style="{ width: `${error.count / maxError * 100}%` }" :class="{ hot: error.code === 'FACT_MISMATCH' }"></i></div>
                <b>{{ error.count }}</b>
              </li>
            </ul>
          </section>
        </div>

        <section class="market-panel">
          <h2>프롬프트 버전별 비교</h2>
          <div class="llm-scroll">
          <table class="llm-table llm-versions">
            <thead><tr><th>기능</th><th>버전</th><th>호출</th><th>통과율</th><th>폴백률</th><th>할루시네이션</th><th>평균 응답시간</th><th>평균 토큰 (입력/출력)</th></tr></thead>
            <tbody>
              <tr v-for="version in stats.byVersion" :key="`${version.callType}-${version.promptVersion}`">
                <td>{{ callTypes[version.callType] ?? version.callType }}</td>
                <th><code>{{ version.promptVersion }}</code></th>
                <td>{{ number.format(version.calls) }}</td>
                <td><span class="llm-meter"><i :style="{ width: `${(version.llmSuccessRate ?? 0) * 100}%` }"></i></span>{{ percent(version.llmSuccessRate) }}</td>
                <td>{{ percent(version.fallbackRate) }}</td>
                <td>{{ version.hallucinations }}</td>
                <td><span class="llm-meter llm-meter-time"><i :style="{ width: `${(version.avgLatencyMs ?? 0) / maxLatency * 100}%` }"></i></span>{{ ms(version.avgLatencyMs) }}</td>
                <td>{{ version.avgInputTokens ?? '–' }} / {{ version.avgOutputTokens ?? '–' }}</td>
              </tr>
            </tbody>
          </table>
          </div>
        </section>

        <section v-if="alertCards.length" class="market-panel">
          <h2>코스 알림</h2>
          <ul class="llm-cards">
            <li v-for="card in alertCards" :key="card.label" :class="card.tone">
              <span>{{ card.label }}</span>
              <strong>{{ card.value }}</strong>
              <small>{{ card.note }}</small>
            </li>
          </ul>
        </section>

        <section class="market-panel">
          <h2>날짜별 호출</h2>
          <div class="llm-days" role="img" :aria-label="`날짜별 호출 수 ${stats.byDay.length}일`">
            <div v-for="day in stats.byDay" :key="day.date" class="llm-day">
              <b>{{ day.calls }}</b>
              <div class="llm-day-bar" :style="{ height: `${day.calls / maxDay * 100}%` }">
                <i :style="{ height: `${day.calls ? day.fallbacks / day.calls * 100 : 0}%` }"></i>
              </div>
              <small>{{ day.date.slice(5) }}</small>
            </div>
          </div>
          <ul class="llm-legend"><li><i></i>호출</li><li><i class="fallback"></i>폴백</li></ul>
        </section>
      </div>
    </template>
  </main>
</template>
