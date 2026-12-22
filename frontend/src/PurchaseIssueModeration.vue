<script setup>
import { askConfirm } from './confirmDialog.js';
import { computed, nextTick, onUnmounted, ref, watch } from 'vue';
import PurchaseIssueEvidence from './PurchaseIssueEvidence.vue';
import PurchaseIssuePenalty from './PurchaseIssuePenalty.vue';
import { sessionRequest } from './security.js';
import { issueDecisionLabels, issueReasonLabels, issueStatusLabels } from './purchaseIssues.js';

const props = defineProps({ signedInAs: String, checkingSession: Boolean, initialRequestId: String, initialFilter: String });
const emit = defineEmits(['purchase-notice', 'updated']);
const endpoint = '/api/admin/purchase-issues';
const lifetime = new AbortController();
const page = ref(0);
const hasNext = ref(false);
const issues = ref([]);
const loading = ref(false);
const saving = ref(false);
const penaltyBusy = ref(false);
const busy = computed(() => saving.value || penaltyBusy.value);
const queryDraft = ref('');
const reasonDraft = ref('');
const appliedQuery = ref('');
const appliedReason = ref('');
const detail = ref(null);
const detailLoading = ref(false);
const detailError = ref('');
let detailVersion = 0;
const error = ref('');
const notice = ref('');
const expandedEvidenceId = ref(null);
const filters = [
  { value: 'ALL', label: '전체' },
  { value: 'SUBMITTED', label: '접수됨' },
  { value: 'IN_REVIEW', label: '검토 중' },
  { value: 'REFUND_APPROVED', label: '환불 처리 중' },
  { value: 'COMPLETED', label: '처리 완료' },
];
const activeFilter = ref('ALL');
const selectedId = ref(null);
const detailPanel = ref(null);
const listPanel = ref(null);
const issue = computed(() => issues.value.find(item => item.requestId === selectedId.value));
let loadVersion = 0;

async function selectIssue(item) {
  selectedId.value = item.requestId;
  expandedEvidenceId.value = null;
  await nextTick();
  detailPanel.value?.focus();
}

async function closeDetail() {
  const previousId = selectedId.value;
  selectedId.value = null;
  expandedEvidenceId.value = null;
  await nextTick();
  const button = Array.from(listPanel.value?.querySelectorAll('button[data-request-id]') ?? [])
    .find(item => item.dataset.requestId === String(previousId));
  button?.focus();
}

function changeFilter(value) {
  if (activeFilter.value === value) return;
  activeFilter.value = value;
  selectedId.value = null;
  notice.value = '';
  loadIssues();
}
function applySearch() {
  appliedQuery.value = queryDraft.value.trim();
  appliedReason.value = reasonDraft.value;
  selectedId.value = null;
  notice.value = '';
  loadIssues();
}

function resetSearch() {
  queryDraft.value = '';
  reasonDraft.value = '';
  applySearch();
}

async function loadDetail(requestId) {
  const version = ++detailVersion;
  detail.value = null;
  detailError.value = '';
  detailLoading.value = true;
  try {
    const response = await fetch(endpoint + '/' + requestId, { cache: 'no-store', signal: lifetime.signal });
    if (!response.ok) throw new Error('Issue detail request failed');
    const data = await response.json();
    if (version === detailVersion && selectedId.value === requestId && !lifetime.signal.aborted) detail.value = data;
  } catch {
    if (version === detailVersion && !lifetime.signal.aborted) detailError.value = '거래 상세와 처리 이력을 불러오지 못했어요.';
  } finally {
    if (version === detailVersion) detailLoading.value = false;
  }
}

watch(selectedId, requestId => {
  detailVersion++;
  detail.value = null;
  detailError.value = '';
  detailLoading.value = false;
  if (requestId) loadDetail(requestId);
});

const historyLabels = {
  IN_REVIEW: '검토 시작',
  REFUND_APPROVED: '전액 취소 승인',
  REJECTED: '신고 기각',
  REFUNDED: '환불 완료',
  PENALTY_REVERSED: '감점 취소',
};
const money = new Intl.NumberFormat('ko-KR');
function formatDate(value) {
  return value ? dateTime.format(new Date(value + 'Z')) : '기록 없음';
}
const dateTime = new Intl.DateTimeFormat('ko-KR', {
  dateStyle: 'medium', timeStyle: 'short', timeZone: 'Asia/Seoul',
});

function isDecision(status) {
  return Object.hasOwn(issueDecisionLabels, status);
}

async function loadIssues(nextPage = 0) {
  const version = ++loadVersion;
  expandedEvidenceId.value = null;
  loading.value = true;
  issues.value = [];
  hasNext.value = false;
  error.value = '';
  try {
    const params = new URLSearchParams({ page: String(nextPage), filter: activeFilter.value, query: appliedQuery.value });
    if (appliedReason.value) params.set('reason', appliedReason.value);
    const response = await fetch(endpoint + '?' + params, {
      cache: 'no-store', signal: lifetime.signal,
    });
    if (version !== loadVersion || lifetime.signal.aborted) return;
    if (response.status === 401 || response.status === 403) {
      issues.value = [];
      hasNext.value = false;
      error.value = '신고 목록을 보려면 운영자 권한이 필요해요.';
      return;
    }
    if (!response.ok) throw new Error('Issue list request failed');
    const data = await response.json();
    if (version !== loadVersion || lifetime.signal.aborted) return;
    if (!data.issues.length && nextPage > 0) {
      await loadIssues(nextPage - 1);
      return;
    }
    issues.value = data.issues.map(issue => ({ ...issue, selectedStatus: '', reasonDraft: '' }));
    hasNext.value = data.hasNext;
    page.value = nextPage;
    if (props.initialRequestId && !selectedId.value) {
      selectedId.value = issues.value.find(item => item.requestId === props.initialRequestId)?.requestId ?? null;
    } else if (!issue.value) selectedId.value = null;
    else await loadDetail(selectedId.value);
  } catch {
    if (version === loadVersion && !lifetime.signal.aborted) error.value = '신고 목록을 불러오지 못했어요.';
  } finally {
    if (version === loadVersion) loading.value = false;
  }
}

async function saveStatus(issue, retry = false) {
  const status = retry ? 'REFUND_APPROVED' : issue.selectedStatus;
  const decisionReason = !retry && isDecision(status) ? issue.reasonDraft.trim() : null;
  if (!status || decisionReason === '' || busy.value) return;
  const refundAmount = status === 'REFUND_APPROVED' && !retry ? detail.value?.trade.paidAmount : null;
  if (status === 'REFUND_APPROVED' && !retry) {
    if (!refundAmount || detailLoading.value) return;
    const confirmed = await askConfirm({
      title: '전액 환불을 승인할까요?',
      message: '구매자에게 ' + money.format(refundAmount) + '원을 전액 환불해요.\n처리 사유: ' + decisionReason + '\n승인하면 토스 결제 취소가 진행돼요.',
      product: { title: issue.productTitle },
      confirmLabel: '승인하기',
      icon: 'check',
    });
    if (!confirmed) return;
  }
  saving.value = true;
  error.value = '';
  notice.value = '';
  try {
    const issueUrl = `${endpoint}/${issue.requestId}`;
    const response = await sessionRequest(retry ? `${issueUrl}/refund` : `${issueUrl}/status`, {
      method: retry ? 'POST' : 'PATCH',
      headers: retry ? undefined : { 'Content-Type': 'application/json' },
      body: retry ? undefined : JSON.stringify({ previousStatus: issue.status, status, decisionReason, refundAmount }),
      signal: lifetime.signal,
    });
    if (lifetime.signal.aborted) return;
    if (response.status === 409) {
      await loadIssues(page.value);
      if (!error.value) notice.value = '신고 상태나 결제 정보가 변경됐어요. 현재 내용을 다시 확인해 주세요.';
      return;
    }
    if (response.status === 401 || response.status === 403) {
      await loadIssues(page.value);
      return;
    }
    if (response.status === 422) {
      await loadIssues(page.value);
      if (!error.value) error.value = '승인된 토스 결제 정보를 찾을 수 없어요.';
      return;
    }
    if (!response.ok) throw new Error('Issue status update failed');
    emit('updated');
    issue.status = status === 'REFUND_APPROVED' && response.status === 204 ? 'REFUNDED' : status;
    if (!retry) issue.decisionReason = decisionReason;
    issue.selectedStatus = '';
    issue.reasonDraft = '';
    if (issue.status === 'REFUNDED') {
      emit('purchase-notice', '전액 환불을 완료했어요.');
    } else if (response.status === 202) {
      notice.value = '토스 전액 취소가 아직 확인되지 않았어요. 환불을 다시 확인해 주세요.';
    } else {
      emit('purchase-notice', status === 'REJECTED' ? '신고를 기각했어요.' : '검토 중으로 변경했어요.');
    }
    await loadIssues(page.value);
  } catch {
    if (lifetime.signal.aborted) return;
    if (status === 'REFUND_APPROVED') {
      await loadIssues(page.value);
      if (!error.value) error.value = '환불 결과를 확인하지 못했어요. 현재 상태를 확인해 주세요.';
    } else {
      error.value = '처리 상태를 저장하지 못했어요.';
    }
  } finally {
    saving.value = false;
  }
}

watch(() => [props.signedInAs, props.initialRequestId, props.initialFilter], ([signedInAs]) => {
  activeFilter.value = filters.some(filter => filter.value === props.initialFilter) ? props.initialFilter : 'ALL';
  queryDraft.value = props.initialRequestId || '';
  appliedQuery.value = queryDraft.value;
  reasonDraft.value = '';
  appliedReason.value = '';
  selectedId.value = null;
  if (signedInAs) {
    loadIssues();
  } else {
    loadVersion++;
    issues.value = [];
    loading.value = false;
    hasNext.value = false;
  }
}, { immediate: true });
onUnmounted(() => lifetime.abort());
</script>

<template>
  <main class="container account-page">
    <header class="admin-page-heading"><span class="admin-eyebrow">TRIP:IT ADMIN</span><h1>거래 문제 관리</h1><p>접수된 신고와 증빙을 확인하고 처리 결과를 관리하세요.</p></header>
    <p v-if="checkingSession" role="status">로그인 정보를 확인하는 중이에요.</p>
    <p v-else-if="!signedInAs"><a href="#/login">로그인</a> 후 신고 목록을 확인할 수 있어요.</p>
    <template v-else>
      <p v-if="error" role="alert">{{ error }}</p>
      <p v-if="notice" role="status">{{ notice }}</p>
      <form class="issue-search" @submit.prevent="applySearch">
        <div>
          <label for="issue-search">매물명 또는 거래 요청 번호</label>
          <input id="issue-search" v-model="queryDraft" type="search" maxlength="100"
                 placeholder="매물명 또는 요청 번호 입력" :disabled="busy || loading" />
        </div>
        <div>
          <label for="issue-reason-filter">신고 사유</label>
          <select id="issue-reason-filter" v-model="reasonDraft" :disabled="busy || loading">
            <option value="">전체 사유</option>
            <option v-for="(label, value) in issueReasonLabels" :key="value" :value="value">{{ label }}</option>
          </select>
        </div>
        <button type="submit" :disabled="busy || loading">검색</button>
        <button type="button" class="secondary-button" :disabled="busy || loading" @click="resetSearch">초기화</button>
      </form>
      <nav class="issue-tabs" aria-label="신고 상태">
        <button v-for="filter in filters" :key="filter.value" type="button"
                :aria-pressed="activeFilter === filter.value" :disabled="loading || busy"
                @click="changeFilter(filter.value)">
          {{ filter.label }}
        </button>
      </nav>
      <p v-if="loading" role="status">신고 목록을 불러오는 중이에요.</p>
      <p v-else-if="!error && !issues.length">선택한 조건에 해당하는 신고가 없어요.</p>
      <div v-if="issues.length" class="issue-workspace" :class="{ 'has-detail': issue }">
        <section ref="listPanel" class="issue-list" aria-label="신고 목록" :aria-busy="loading">
          <button v-for="item in issues" :key="item.requestId" type="button" class="issue-row"
                  :class="{ selected: selectedId === item.requestId }"
                  :data-request-id="item.requestId" :aria-expanded="selectedId === item.requestId"
                  aria-controls="issue-detail" :disabled="busy || loading" @click="selectIssue(item)">
            <span class="issue-row-heading">
              <strong>{{ item.productTitle }}</strong>
              <span class="issue-status" :data-status="item.status">{{ issueStatusLabels[item.status] ?? item.status }}</span>
            </span>
            <span>{{ issueReasonLabels[item.reason] ?? item.reason }}</span>
            <span class="issue-row-meta">
              요청 #{{ item.requestId }} ·
              <time :datetime="item.createdAt + 'Z'">{{ dateTime.format(new Date(item.createdAt + 'Z')) }}</time>
            </span>
          </button>
        </section>
        <article v-if="issue" id="issue-detail" :key="issue.requestId" ref="detailPanel"
                 class="profile-card issue-card" tabindex="-1" aria-labelledby="issue-detail-title">
          <header class="issue-detail-heading">
            <h2 id="issue-detail-title">{{ issue.productTitle }}</h2>
            <button type="button" :disabled="busy" @click="closeDetail">닫기</button>
          </header>
          <section class="trade-summary" aria-labelledby="trade-summary-title">
            <h3 id="trade-summary-title">거래 상세 요약</h3>
            <p v-if="detailLoading" role="status">거래 상세를 불러오는 중이에요.</p>
            <template v-else-if="detailError">
              <p role="alert">{{ detailError }}</p>
              <button type="button" @click="loadDetail(issue.requestId)">다시 불러오기</button>
            </template>
            <dl v-else-if="detail">
              <dt>구매자</dt><dd>{{ detail.trade.buyerNickname }} · 회원 #{{ detail.trade.buyerId }}</dd>
              <dt>판매자</dt><dd>{{ detail.trade.sellerNickname }} · 회원 #{{ detail.trade.sellerId }}</dd>
              <dt>거래 금액</dt><dd>{{ money.format(detail.trade.requestAmount) }}원</dd>
              <dt>결제 금액</dt><dd>{{ detail.trade.paidAmount == null ? '승인된 결제 기록 없음' : money.format(detail.trade.paidAmount) + '원' }}</dd>
              <dt>결제 시각</dt><dd>{{ formatDate(detail.trade.paidAt) }}</dd>
              <dt>양도 시각</dt><dd>{{ formatDate(detail.trade.transferredAt) }}</dd>
              <dt>인수 확인 시각</dt><dd>{{ formatDate(detail.trade.completedAt) }}</dd>
            </dl>
          </section>
          <dl>
            <dt>거래 요청 번호</dt><dd>{{ issue.requestId }}</dd>
            <dt>신고 접수 시간</dt>
            <dd><time :datetime="issue.createdAt + 'Z'">{{ dateTime.format(new Date(issue.createdAt + 'Z')) }}</time></dd>
            <dt>신고 사유</dt><dd>{{ issueReasonLabels[issue.reason] ?? issue.reason }}</dd>
            <dt>구매자 신고 내용</dt><dd class="issue-description">{{ issue.description }}</dd>
            <dt>구매자 증빙</dt>
            <dd class="issue-evidence">
              <button type="button" :aria-expanded="expandedEvidenceId === issue.requestId"
                      :aria-controls="'issue-evidence-' + issue.requestId"
                      @click="expandedEvidenceId = expandedEvidenceId === issue.requestId ? null : issue.requestId">
                {{ expandedEvidenceId === issue.requestId ? '첨부 이미지 닫기' : '첨부 이미지 보기' }}
              </button>
              <div :id="'issue-evidence-' + issue.requestId">
                <PurchaseIssueEvidence v-if="expandedEvidenceId === issue.requestId"
                                       :url="`${endpoint}/${issue.requestId}/evidence`" />
              </div>
            </dd>
            <dt>판매자 소명</dt><dd class="issue-description">{{ issue.sellerResponse || '아직 제출되지 않았어요.' }}</dd>
            <dt>현재 상태</dt><dd>{{ issueStatusLabels[issue.status] ?? issue.status }}</dd>
            <template v-if="issue.decisionReason">
              <dt>처리 사유</dt><dd class="issue-description">{{ issue.decisionReason }}</dd>
            </template>
          </dl>
          <div v-if="issue.status === 'REFUND_APPROVED'" class="issue-actions">
            <p>토스 전액 취소가 확인되면 환불 완료로 바뀌어요.</p>
            <button type="button" :disabled="busy" @click="saveStatus(issue, true)">환불 다시 확인</button>
          </div>
          <form v-else-if="!isDecision(issue.status) && issue.status !== 'REFUNDED'"
                class="issue-form" @submit.prevent="saveStatus(issue)">
            <label :for="'issue-status-' + issue.requestId">처리 결과</label>
            <select :id="'issue-status-' + issue.requestId" v-model="issue.selectedStatus" :disabled="busy" required>
              <option value="" disabled>처리 결과 선택</option>
              <option v-if="issue.status === 'SUBMITTED'" value="IN_REVIEW">검토 중</option>
              <option v-for="(label, value) in issueDecisionLabels" :key="value" :value="value">{{ label }}</option>
            </select>
            <template v-if="isDecision(issue.selectedStatus)">
              <label :for="'issue-reason-' + issue.requestId">처리 사유</label>
              <textarea :id="'issue-reason-' + issue.requestId" v-model="issue.reasonDraft" rows="3" maxlength="500"
                        :disabled="busy" required />
              <p>처리 사유는 구매자와 판매자에게 표시돼요.</p>
            </template>
            <button type="submit"
                    :disabled="busy || !issue.selectedStatus || (isDecision(issue.selectedStatus) && !issue.reasonDraft.trim()) || (issue.selectedStatus === 'REFUND_APPROVED' && (!detail?.trade.paidAmount || detailLoading))">
              {{ issue.selectedStatus === 'REFUND_APPROVED'
                ? (detail?.trade.paidAmount ? money.format(detail.trade.paidAmount) + '원 전액 취소 승인' : '결제 금액 확인 필요')
                : '저장' }}
            </button>
          </form>
          <PurchaseIssuePenalty v-if="['REFUND_APPROVED', 'REFUNDED'].includes(issue.status)"
                                :request-id="issue.requestId" @changed="loadDetail(issue.requestId)"
                                @busy="penaltyBusy = $event" />
          <section v-if="detail" class="issue-history" aria-labelledby="issue-history-title">
            <h3 id="issue-history-title">처리 이력</h3>
            <p v-if="!detail.history.length">기록된 처리 이력이 없어요. 이 기능 적용 이후의 처리부터 기록돼요.</p>
            <ol v-else>
              <li v-for="entry in detail.history" :key="entry.id">
                <strong>{{ historyLabels[entry.action] ?? entry.action }}</strong>
                <span v-if="entry.amount != null"> · {{ money.format(entry.amount) }}원</span>
                <p>{{ entry.actorLoginId ? (entry.actorNickname || entry.actorLoginId) + ' (' + entry.actorLoginId + ')' : '시스템' }}
                  · <time :datetime="entry.createdAt + 'Z'">{{ formatDate(entry.createdAt) }}</time></p>
                <p v-if="entry.reason" class="issue-description">{{ entry.reason }}</p>
              </li>
            </ol>
          </section>
        </article>
      </div>
      <nav v-if="page > 0 || hasNext" class="issue-actions" aria-label="신고 목록 페이지">
        <button type="button" :disabled="loading || busy || page === 0" @click="selectedId = null; loadIssues(page - 1)">이전</button>
        <span>{{ page + 1 }} 페이지</span>
        <button type="button" :disabled="loading || busy || !hasNext" @click="selectedId = null; loadIssues(page + 1)">다음</button>
      </nav>
    </template>
  </main>
</template>

<style scoped>
.issue-search { display: flex; flex-wrap: wrap; gap: 12px; align-items: end; margin-block: 20px; }
.issue-search > div { display: grid; gap: 6px; }
.issue-search > div:first-child { flex: 1 1 240px; }
.issue-search input, .issue-search select { width: 100%; padding: 10px; font: inherit;
  border: 1px solid #d7c8bc; border-radius: 8px; background: white; color: inherit; min-height: 42px; }
.issue-search button { margin: 0; min-height: 42px; }
.secondary-button { background: white; color: #526071; border: 1px solid #d7c8bc; }
.issue-tabs { display: flex; flex-wrap: wrap; gap: 4px; margin-block: 20px; border-bottom: 1px solid #e6d8cd; }
.issue-tabs button { margin: 0; border-radius: 0; padding: 12px 16px; background: transparent; color: #59687a; border: 0; border-bottom: 3px solid transparent; }
.issue-tabs button[aria-pressed="true"] { color: #ac3f1a; border-bottom-color: #ac3f1a; font-weight: 700; background: #fff3ea; }
.issue-workspace { display: grid; gap: 20px; align-items: start; margin-block: 16px; }
.issue-workspace.has-detail { grid-template-columns: minmax(260px, 2fr) minmax(0, 3fr); }
.issue-list { display: grid; gap: 10px; min-width: 0; }
.issue-row { display: grid; gap: 10px; padding: 18px; text-align: left; background: white; color: inherit;
  font: inherit; border: 1px solid #ecdcd1; border-radius: 14px; overflow-wrap: anywhere; }
.issue-row.selected { border-color: #ac3f1a; box-shadow: inset 3px 0 #ac3f1a; background: #fff8f3; }
.issue-row-heading { display: flex; justify-content: space-between; align-items: start; gap: 12px; }
.issue-status { flex-shrink: 0; font-size: .85rem; border-radius: 999px; padding: 3px 8px; background: #f5eee7; }
.issue-row-meta { font-size: .85rem; color: #59687a; }
.issue-card { margin: 0; min-width: 0; width: 100%; }
.trade-summary, .issue-history { margin-block: 20px; padding-block: 16px; border-block: 1px solid #eee0d3; }
.issue-history ol { padding-left: 20px; }
.issue-history li + li { margin-top: 16px; }
.issue-history p { font-size: .9rem; }
.issue-detail-heading { display: flex; justify-content: space-between; align-items: start; gap: 12px; }
.issue-detail-heading h2 { margin-top: 0; overflow-wrap: anywhere; }
.issue-detail-heading button { flex-shrink: 0; }
@media (max-width: 850px) {
  .issue-workspace.has-detail { grid-template-columns: minmax(0, 1fr); }
}
@media (max-width: 480px) {
  .issue-row-heading { flex-wrap: wrap; }
  .issue-card dt { font-weight: 700; margin-top: 8px; }
}
.issue-card dl { display: grid; grid-template-columns: auto minmax(0, 1fr); gap: 8px 16px; }
@media (max-width: 480px) {
  .issue-card dl { grid-template-columns: minmax(0, 1fr); }
}
.issue-card dd { margin: 0; }
.issue-evidence > button { margin-bottom: 8px; }
.issue-description { white-space: pre-wrap; overflow-wrap: anywhere; }
.issue-form { display: grid; gap: 8px; max-width: 36rem; }
.issue-form textarea { font: inherit; resize: vertical; }
.issue-form button { justify-self: start; }
.issue-actions { display: flex; align-items: center; flex-wrap: wrap; gap: 8px; }
</style>
