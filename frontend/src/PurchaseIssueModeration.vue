<script setup>
import { onMounted, onUnmounted, ref } from 'vue';
import PurchaseIssueEvidence from './PurchaseIssueEvidence.vue';
import PurchaseIssuePenalty from './PurchaseIssuePenalty.vue';
import { sessionRequest } from './security.js';
import { issueDecisionLabels, issueReasonLabels, issueStatusLabels } from './purchaseIssues.js';

const props = defineProps({ signedInAs: String, checkingSession: Boolean });
const emit = defineEmits(['purchase-notice']);
const endpoint = '/api/admin/purchase-issues';
const lifetime = new AbortController();
const page = ref(0);
const hasNext = ref(false);
const issues = ref([]);
const loading = ref(false);
const saving = ref(false);
const error = ref('');
const notice = ref('');
const expandedEvidenceId = ref(null);
const dateTime = new Intl.DateTimeFormat('ko-KR', {
  dateStyle: 'medium', timeStyle: 'short', timeZone: 'Asia/Seoul',
});

function isDecision(status) {
  return Object.hasOwn(issueDecisionLabels, status);
}

async function loadIssues(nextPage = 0) {
  expandedEvidenceId.value = null;
  loading.value = true;
  error.value = '';
  try {
    const response = await fetch(`${endpoint}?page=${nextPage}`, {
      cache: 'no-store', signal: lifetime.signal,
    });
    if (response.status === 401 || response.status === 403) {
      issues.value = [];
      hasNext.value = false;
      error.value = '신고 목록을 보려면 운영자 권한이 필요해요.';
      return;
    }
    if (!response.ok) throw new Error('Issue list request failed');
    const data = await response.json();
    issues.value = data.issues.map(issue => ({ ...issue, selectedStatus: '', reasonDraft: '' }));
    hasNext.value = data.hasNext;
    page.value = nextPage;
  } catch {
    if (!lifetime.signal.aborted) error.value = '신고 목록을 불러오지 못했어요.';
  } finally {
    loading.value = false;
  }
}

async function saveStatus(issue, retry = false) {
  const status = retry ? 'REFUND_APPROVED' : issue.selectedStatus;
  const decisionReason = !retry && isDecision(status) ? issue.reasonDraft.trim() : null;
  if (!status || decisionReason === '') return;
  saving.value = true;
  error.value = '';
  notice.value = '';
  try {
    const issueUrl = `${endpoint}/${issue.requestId}`;
    const response = await sessionRequest(retry ? `${issueUrl}/refund` : `${issueUrl}/status`, {
      method: retry ? 'POST' : 'PATCH',
      headers: retry ? undefined : { 'Content-Type': 'application/json' },
      body: retry ? undefined : JSON.stringify({ previousStatus: issue.status, status, decisionReason }),
      signal: lifetime.signal,
    });
    if (lifetime.signal.aborted) return;
    if (response.status === 409) {
      await loadIssues(page.value);
      if (!error.value) notice.value = '다른 운영자가 상태를 변경했어요. 현재 상태를 확인해 주세요.';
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

onMounted(() => {
  if (props.signedInAs) loadIssues();
});
onUnmounted(() => lifetime.abort());
</script>

<template>
  <main class="container account-page">
    <h1>거래 문제 관리</h1>
    <p v-if="checkingSession || loading" role="status">신고 목록을 불러오는 중이에요.</p>
    <p v-else-if="!signedInAs"><a href="#/login">로그인</a> 후 신고 목록을 확인할 수 있어요.</p>
    <template v-else>
      <p v-if="error" role="alert">{{ error }}</p>
      <p v-if="notice" role="status">{{ notice }}</p>
      <p v-if="!error && !issues.length">접수된 신고가 없어요.</p>
      <article v-for="issue in issues" :key="issue.requestId" class="profile-card issue-card">
        <h2>{{ issue.productTitle }}</h2>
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
          <button type="button" :disabled="saving" @click="saveStatus(issue, true)">환불 다시 확인</button>
        </div>
        <form v-else-if="!isDecision(issue.status) && issue.status !== 'REFUNDED'"
              class="issue-form" @submit.prevent="saveStatus(issue)">
          <label :for="'issue-status-' + issue.requestId">처리 결과</label>
          <select :id="'issue-status-' + issue.requestId" v-model="issue.selectedStatus" :disabled="saving" required>
            <option value="" disabled>처리 결과 선택</option>
            <option v-if="issue.status === 'SUBMITTED'" value="IN_REVIEW">검토 중</option>
            <option v-for="(label, value) in issueDecisionLabels" :key="value" :value="value">{{ label }}</option>
          </select>
          <template v-if="isDecision(issue.selectedStatus)">
            <label :for="'issue-reason-' + issue.requestId">처리 사유</label>
            <textarea :id="'issue-reason-' + issue.requestId" v-model="issue.reasonDraft" rows="3" maxlength="500"
                      :disabled="saving" required />
            <p>처리 사유는 구매자와 판매자에게 표시돼요.</p>
          </template>
          <button type="submit"
                  :disabled="saving || !issue.selectedStatus || (isDecision(issue.selectedStatus) && !issue.reasonDraft.trim())">
            저장
          </button>
        </form>
        <PurchaseIssuePenalty v-if="['REFUND_APPROVED', 'REFUNDED'].includes(issue.status)"
                              :request-id="issue.requestId" />
      </article>
      <nav v-if="page > 0 || hasNext" class="issue-actions" aria-label="신고 목록 페이지">
        <button type="button" :disabled="saving || page === 0" @click="loadIssues(page - 1)">이전</button>
        <span>{{ page + 1 }} 페이지</span>
        <button type="button" :disabled="saving || !hasNext" @click="loadIssues(page + 1)">다음</button>
      </nav>
    </template>
  </main>
</template>

<style scoped>
.issue-card { margin-block: 16px; }
.issue-card dl { display: grid; grid-template-columns: auto minmax(0, 1fr); gap: 8px 16px; }
.issue-card dd { margin: 0; }
.issue-evidence > button { margin-bottom: 8px; }
.issue-description { white-space: pre-wrap; overflow-wrap: anywhere; }
.issue-form { display: grid; gap: 8px; max-width: 36rem; }
.issue-form textarea { font: inherit; resize: vertical; }
.issue-form button { justify-self: start; }
.issue-actions { display: flex; align-items: center; flex-wrap: wrap; gap: 8px; }
</style>
