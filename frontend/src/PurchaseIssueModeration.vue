<script setup>
import { onMounted, onUnmounted, ref } from 'vue';
import { sessionRequest } from './security.js';
import { issueReasonLabels, issueStatusLabels } from './purchaseIssues.js';

const props = defineProps({ signedInAs: String, checkingSession: Boolean });
const endpoint = '/api/admin/purchase-issues';
const lifetime = new AbortController();
const page = ref(0);
const hasNext = ref(false);
const issues = ref([]);
const loading = ref(false);
const saving = ref(false);
const error = ref('');
const notice = ref('');
const dateTime = new Intl.DateTimeFormat('ko-KR', {
  dateStyle: 'medium', timeStyle: 'short', timeZone: 'Asia/Seoul',
});

async function loadIssues(nextPage = 0) {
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
    issues.value = data.issues.map(issue => ({ ...issue, selectedStatus: issue.status }));
    hasNext.value = data.hasNext;
    page.value = nextPage;
  } catch {
    if (!lifetime.signal.aborted) error.value = '신고 목록을 불러오지 못했어요.';
  } finally {
    loading.value = false;
  }
}

async function saveStatus(issue) {
  saving.value = true;
  error.value = '';
  notice.value = '';
  try {
    const response = await sessionRequest(`${endpoint}/${issue.requestId}/status`, {
      method: 'PATCH',
      headers: { 'Content-Type': 'application/json' },
      body: JSON.stringify({ previousStatus: issue.status, status: issue.selectedStatus }),
      signal: lifetime.signal,
    });
    if (response.status === 409) {
      await loadIssues(page.value);
      if (!error.value) notice.value = '다른 운영자가 상태를 변경했어요. 현재 상태를 확인해 주세요.';
      return;
    }
    if (response.status === 401 || response.status === 403) {
      await loadIssues(page.value);
      return;
    }
    if (!response.ok) throw new Error('Issue status update failed');
    issue.status = issue.selectedStatus;
    notice.value = '신고 처리 상태를 저장했어요.';
  } catch {
    if (!lifetime.signal.aborted) error.value = '처리 상태를 저장하지 못했어요.';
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
          <dt>신고 내용</dt><dd class="issue-description">{{ issue.description }}</dd>
          <dt>현재 상태</dt><dd>{{ issueStatusLabels[issue.status] ?? issue.status }}</dd>
        </dl>
        <form class="issue-actions" @submit.prevent="saveStatus(issue)">
          <label :for="'issue-status-' + issue.requestId">처리 상태</label>
          <select :id="'issue-status-' + issue.requestId" v-model="issue.selectedStatus" :disabled="saving">
            <option v-for="(label, value) in issueStatusLabels" :key="value" :value="value">{{ label }}</option>
          </select>
          <button type="submit" :disabled="saving || issue.status === issue.selectedStatus">저장</button>
        </form>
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
.issue-description { white-space: pre-wrap; overflow-wrap: anywhere; }
.issue-actions { display: flex; align-items: center; flex-wrap: wrap; gap: 8px; }
</style>
