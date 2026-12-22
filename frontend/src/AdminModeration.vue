<script setup>
import { askConfirm } from './confirmDialog.js';
import { computed, nextTick, onUnmounted, ref, watch } from 'vue';
import { sessionRequest } from './security.js';
import { issueReasonLabels, issueStatusLabels } from './purchaseIssues.js';

const props = defineProps({ mode: String, signedInAs: String, checkingSession: Boolean });
const emit = defineEmits(['updated', 'purchase-notice']);
const productMode = computed(() => props.mode === 'products');
const endpoint = computed(() => '/api/admin/' + props.mode);
const title = computed(() => productMode.value ? '매물 관리' : '회원 관리');
const queryDraft = ref('');
const query = ref('');
const filter = ref(productMode.value ? 'REPORTED' : 'ALL');
const items = ref([]);
const page = ref(0);
const hasNext = ref(false);
const selectedId = ref(null);
const detail = ref(null);
const reports = ref([]);
const trades = ref([]);
const reportPage = ref(0);
const tradePage = ref(0);
const moreReports = ref(false);
const moreTrades = ref(false);
const reason = ref('');
const loading = ref(false);
const detailLoading = ref(false);
const saving = ref(false);
const error = ref('');
const detailError = ref('');
const panel = ref(null);
const lifetime = new AbortController();
let listVersion = 0;
let detailVersion = 0;
const target = computed(() => productMode.value ? detail.value?.product : detail.value?.member);
const money = new Intl.NumberFormat('ko-KR');
const dateTime = new Intl.DateTimeFormat('ko-KR', { dateStyle: 'medium', timeStyle: 'short', timeZone: 'Asia/Seoul' });
const statusLabels = { ON_SALE: '판매 중', RESERVED: '예약 중', STOPPED: '판매 중지', SOLD: '판매 완료',
  EXPIRED: '기한 만료', REQUESTED: '수락 대기', ACCEPTED: '결제 대기', PAID: '결제 완료',
  TRANSFERRED: '양도 완료', COMPLETED: '거래 완료', CANCELED: '취소', REJECTED: '거절', SOLD_TO_OTHER: '다른 구매자에게 판매 완료' };
const actionLabels = { STOP_PRODUCT: '판매 중지', RESTRICT_MEMBER: '거래 이용 제한', RESTORE_MEMBER: '거래 이용 제한 해제' };
function formatDate(value) { return dateTime.format(new Date(value + 'Z')); }
async function readJson(url) {
  const response = await fetch(url, { cache: 'no-store', signal: lifetime.signal });
  if (!response.ok) {
    throw new Error(response.status === 401 || response.status === 403 ? '운영자 권한이 필요해요.' : '관리 정보를 불러오지 못했어요.');
  }
  return response.json();
}
async function loadList(nextPage = 0) {
  const version = ++listVersion;
  loading.value = true;
  error.value = '';
  try {
    const params = new URLSearchParams({ query: query.value, filter: filter.value, page: String(nextPage) });
    const data = await readJson(endpoint.value + '?' + params);
    if (version !== listVersion || lifetime.signal.aborted) return;
    if (!data.items.length && nextPage > 0) { await loadList(nextPage - 1); return; }
    items.value = data.items;
    hasNext.value = data.hasNext;
    page.value = nextPage;
    if (selectedId.value && !items.value.some(item => item.id === selectedId.value)) closeDetail();
  } catch (cause) {
    if (version === listVersion && !lifetime.signal.aborted) { error.value = cause.message; items.value = []; hasNext.value = false; }
  } finally {
    if (version === listVersion) loading.value = false;
  }
}
function closeDetail() {
  detailVersion++;
  selectedId.value = null;
  detail.value = null;
  reason.value = '';
  detailLoading.value = false;
  detailError.value = '';
}
function search() {
  query.value = queryDraft.value.trim();
  closeDetail();
  loadList();
}
async function select(item) {
  closeDetail();
  selectedId.value = item.id;
  await nextTick();
  panel.value?.focus();
  loadDetail();
}
async function loadDetail(nextReportPage = 0, nextTradePage = 0) {
  const id = selectedId.value;
  if (!id) return;
  const version = ++detailVersion;
  detailLoading.value = true;
  detailError.value = '';
  try {
    const url = endpoint.value + '/' + id;
    const responses = await Promise.all([
      readJson(url),
      readJson(url + '/issues?page=' + nextReportPage),
      productMode.value ? Promise.resolve(null) : readJson(url + '/trades?page=' + nextTradePage),
    ]);
    if (version !== detailVersion || selectedId.value !== id || lifetime.signal.aborted) return;
    detail.value = responses[0];
    reports.value = responses[1].items;
    moreReports.value = responses[1].hasNext;
    reportPage.value = nextReportPage;
    if (responses[2]) {
      trades.value = responses[2].items;
      moreTrades.value = responses[2].hasNext;
      tradePage.value = nextTradePage;
    }
  } catch (cause) {
    if (version === detailVersion && !lifetime.signal.aborted) { detailError.value = cause.message; detail.value = null; }
  } finally {
    if (version === detailVersion) detailLoading.value = false;
  }
}
async function save() {
  const item = target.value;
  if (!item || !reason.value.trim() || saving.value) return;
  const action = productMode.value ? '판매 중지' : item.tradingRestricted ? '거래 이용 제한 해제' : '거래 이용 제한';
  const confirmed = await askConfirm({
    title: action + '을 진행할까요?',
    message: (productMode.value ? item.title : item.nickname) + '에 적용돼요.',
    confirmLabel: '진행하기',
    icon: 'info',
    tone: 'dark',
  });
  if (!confirmed) return;
  saving.value = true;
  detailError.value = '';
  try {
    const response = await sessionRequest(endpoint.value + '/' + selectedId.value + (productMode.value ? '/stop' : '/restriction'), {
      headers: { 'Content-Type': 'application/json' }, signal: lifetime.signal,
      body: JSON.stringify({ reason: reason.value.trim(), version: productMode.value ? item.version : item.restrictionVersion,
        ...(productMode.value ? {} : { restricted: !item.tradingRestricted }) }),
    });
    if (lifetime.signal.aborted) return;
    if (response.status === 409) {
      await loadDetail(reportPage.value, tradePage.value);
      detailError.value = '현재 상태가 바뀌었거나 처리할 수 없는 계정이에요. 내용을 다시 확인해 주세요.';
      return;
    }
    if (!response.ok) throw new Error('처리 내용을 저장하지 못했어요.');
    reason.value = '';
    emit('updated');
    emit('purchase-notice', action + ' 처리를 완료했어요.');
    await loadList(page.value);
    if (selectedId.value) await loadDetail(reportPage.value, tradePage.value);
  } catch (cause) {
    if (!lifetime.signal.aborted) detailError.value = cause.message;
  } finally { saving.value = false; }
}
watch(() => [props.mode, props.signedInAs], () => {
  closeDetail();
  items.value = [];
  query.value = '';
  queryDraft.value = '';
  filter.value = productMode.value ? 'REPORTED' : 'ALL';
  listVersion++;
  if (props.signedInAs) loadList();
}, { immediate: true });
onUnmounted(() => lifetime.abort());
</script>

<template>
  <main class="container account-page">
    <header class="admin-page-heading"><span class="admin-eyebrow">TRIP:IT ADMIN</span><h1>{{ title }}</h1><p>{{ productMode ? '신고된 매물을 확인하고 판매 상태를 관리하세요.' : '회원의 거래·신고 이력과 이용 제한 상태를 확인하세요.' }}</p></header>
    <p v-if="checkingSession" role="status">로그인 정보를 확인하는 중이에요.</p>
    <p v-else-if="!signedInAs"><a href="#/login">로그인</a> 후 이용해 주세요.</p>
    <template v-else>
      <form class="admin-search" @submit.prevent="search">
        <div>
          <label for="admin-query">{{ productMode ? '매물명 또는 매물 번호' : '아이디·닉네임 또는 회원 번호' }}</label>
          <input id="admin-query" v-model="queryDraft" :placeholder="productMode ? '매물명 또는 번호로 검색' : '아이디, 닉네임 또는 번호로 검색'" type="search" maxlength="100" :disabled="loading || saving" />
        </div>
        <div>
          <label for="admin-filter">조회 조건</label>
          <select id="admin-filter" v-model="filter" :disabled="loading || saving">
            <option value="ALL">전체</option>
            <option value="REPORTED">{{ productMode ? '신고된 매물' : '신고받은 회원' }}</option>
            <option v-if="productMode" value="STOPPED">운영자 판매 중지</option>
            <option v-else value="RESTRICTED">거래 이용 제한</option>
          </select>
        </div>
        <button :disabled="loading || saving">검색</button>
      </form>
      <p v-if="error" role="alert">{{ error }}</p>
      <p v-if="loading" role="status">목록을 불러오는 중이에요.</p>
      <p v-else-if="!items.length && !error">조회 조건에 해당하는 항목이 없어요.</p>
      <div class="admin-workspace" :class="{ 'has-detail': selectedId }">
        <section class="admin-list" :aria-label="title + ' 목록'">
          <button v-for="item in items" :key="item.id" type="button" class="admin-row"
                  :class="{ selected: selectedId === item.id }" :disabled="loading || saving"
                  :aria-expanded="selectedId === item.id" aria-controls="admin-detail" @click="select(item)">
            <strong>{{ productMode ? item.title : item.nickname }}</strong>
            <template v-if="productMode">
              <span>매물 #{{ item.id }} · {{ item.sellerNickname || '판매자 정보 없음' }}</span>
              <span>{{ statusLabels[item.status] ?? item.status }}{{ item.adminStopped ? ' · 운영자 판매 중지' : '' }}</span>
              <span>신고 {{ item.reportCount }}건 · 처리 대기 {{ item.pendingReports }}건</span>
            </template>
            <template v-else>
              <span>{{ item.loginId }} · 회원 #{{ item.id }}</span>
              <span>{{ item.status === 'WITHDRAWN' ? '탈퇴' : item.tradingRestricted ? '거래 이용 제한' : '정상' }}</span>
              <span>거래 {{ item.tradeCount }}건 · 받은 신고 {{ item.reportCount }}건 · 환불 승인 {{ item.confirmedIssueCount }}건</span>
            </template>
          </button>
        </section>
        <article v-if="selectedId" id="admin-detail" ref="panel" class="profile-card admin-detail" tabindex="-1">
          <header><h2>{{ target ? (productMode ? target.title : target.nickname) : '상세 정보' }}</h2>
            <button type="button" :disabled="saving" @click="closeDetail">닫기</button></header>
          <p v-if="detailLoading" role="status">상세 정보를 불러오는 중이에요.</p>
          <p v-if="detailError" role="alert">{{ detailError }}</p>
          <button v-if="detailError && !detail" type="button" @click="loadDetail()">다시 조회</button>
          <template v-if="target && !detailLoading">
            <form v-if="productMode ? !target.adminStopped : target.role !== 'ADMIN' && target.status === 'ACTIVE'"
                  class="admin-action" @submit.prevent="save">
              <p v-if="productMode">판매 중지하면 새 구매 요청을 차단해요. 예약 중인 거래가 취소돼도 다시 판매되지 않아요.</p>
              <p v-else>신규 매물 등록·구매 요청·요청 수락·신규 채팅 개설을 제한해요. 기존 거래의 양도·인수·환불은 처리할 수 있어요.</p>
              <label for="moderation-reason">{{ productMode ? '판매 중지 사유' : target.tradingRestricted ? '제한 해제 사유' : '이용 제한 사유' }}</label>
              <textarea id="moderation-reason" v-model="reason" maxlength="500" rows="3" required :disabled="saving" />
              <button :class="{ 'admin-danger': productMode || !target.tradingRestricted }" :disabled="saving || !reason.trim()">{{ productMode ? '판매 중지' : target.tradingRestricted ? '이용 제한 해제' : '거래 이용 제한' }}</button>
            </form>
            <p v-else-if="productMode">운영자가 판매를 중지한 매물이에요.</p>
            <p v-else-if="target.role === 'ADMIN'">운영자 계정이에요.</p>
            <section v-if="!productMode" class="detail-section">
              <h3>거래 이력</h3>
              <p v-if="!trades.length">거래 이력이 없어요.</p>
              <ul v-else class="detail-list">
                <li v-for="trade in trades" :key="trade.requestId">
                  <strong>{{ trade.productTitle }}</strong>
                  <p>요청 #{{ trade.requestId }} · {{ trade.buyerId === target.id ? '구매' : '판매' }}
                    · {{ money.format(trade.amount) }}원 · {{ statusLabels[trade.status] ?? trade.status }}</p>
                  <time :datetime="trade.createdAt + 'Z'">{{ formatDate(trade.createdAt) }}</time>
                </li>
              </ul>
              <nav v-if="tradePage || moreTrades" class="page-actions" aria-label="회원 거래 이력 페이지">
                <button type="button" :disabled="saving || !tradePage" @click="loadDetail(reportPage, tradePage - 1)">이전</button>
                <span>{{ tradePage + 1 }} 페이지</span>
                <button type="button" :disabled="saving || !moreTrades" @click="loadDetail(reportPage, tradePage + 1)">다음</button>
              </nav>
            </section>
            <section class="detail-section">
              <h3>{{ productMode ? '매물 신고 이력' : '신고 이력' }}</h3>
              <p v-if="!reports.length">신고 이력이 없어요.</p>
              <ul v-else class="detail-list">
                <li v-for="report in reports" :key="report.requestId">
                  <a :href="'#/admin/purchase-issues?requestId=' + report.requestId">요청 #{{ report.requestId }} · {{ report.productTitle }}</a>
                  <p v-if="!productMode">{{ report.buyerId === target.id ? '접수한 신고' : '받은 신고' }}</p>
                  <p>{{ issueReasonLabels[report.reason] ?? report.reason }} · {{ issueStatusLabels[report.status] ?? report.status }}</p>
                  <p class="reason-text">{{ report.description }}</p>
                  <p v-if="report.decisionReason" class="reason-text">처리 사유 · {{ report.decisionReason }}</p>
                </li>
              </ul>
              <nav v-if="reportPage || moreReports" class="page-actions" aria-label="신고 이력 페이지">
                <button type="button" :disabled="saving || !reportPage" @click="loadDetail(reportPage - 1, tradePage)">이전</button>
                <span>{{ reportPage + 1 }} 페이지</span>
                <button type="button" :disabled="saving || !moreReports" @click="loadDetail(reportPage + 1, tradePage)">다음</button>
              </nav>
            </section>
            <section class="detail-section">
              <h3>운영 처리 이력</h3>
              <p v-if="!detail.history.length">운영 처리 이력이 없어요.</p>
              <ul v-else class="detail-list">
                <li v-for="event in detail.history" :key="event.id">
                  <strong>{{ actionLabels[event.action] ?? event.action }}</strong>
                  <p>{{ event.actorLoginId }} · <time :datetime="event.createdAt + 'Z'">{{ formatDate(event.createdAt) }}</time></p>
                  <p class="reason-text">{{ event.reason }}</p>
                </li>
              </ul>
            </section>
          </template>
        </article>
      </div>
      <nav v-if="page || hasNext" class="page-actions" :aria-label="title + ' 페이지'">
        <button type="button" :disabled="loading || saving || !page" @click="closeDetail(); loadList(page - 1)">이전</button>
        <span>{{ page + 1 }} 페이지</span>
        <button type="button" :disabled="loading || saving || !hasNext" @click="closeDetail(); loadList(page + 1)">다음</button>
      </nav>
    </template>
  </main>
</template>
<style scoped>
.admin-search { display: flex; flex-wrap: wrap; align-items: end; gap: 12px; margin-block: 20px; }
.admin-search > div { display: grid; gap: 6px; }
.admin-search > div:first-child { flex: 1 1 240px; }
input, select, textarea { font: inherit; color: inherit; padding: 10px; border: 1px solid #d7c8bc; border-radius: 8px; background: #fff; }
textarea { resize: vertical; width: 100%; }
.admin-search button { margin: 0; }
.admin-workspace { display: grid; gap: 20px; align-items: start; }
.admin-workspace.has-detail { grid-template-columns: minmax(260px, 2fr) minmax(0, 3fr); }
.admin-list { display: grid; gap: 10px; }
.admin-row { margin: 0; display: grid; gap: 10px; text-align: left; padding: 18px; border: 1px solid #ecdfd5;
  border-radius: 14px; background: #fff; color: inherit; font: inherit; overflow-wrap: anywhere; }
.admin-row strong { margin: 0; }
.admin-row.selected { border-color: #ac3f1a; background: #fff8f3; box-shadow: inset 3px 0 #ac3f1a; }
.admin-detail { min-width: 0; width: 100%; }
.admin-detail header { display: flex; gap: 12px; align-items: start; justify-content: space-between; }
.admin-detail header button { margin: 0; flex-shrink: 0; }
.admin-detail h2 { overflow-wrap: anywhere; }
.admin-action { display: grid; gap: 10px; }
.admin-action button { justify-self: start; }
.detail-section { margin-top: 20px; padding-top: 20px; border-top: 1px solid #ecdfd5; }
.detail-list { list-style: none; padding: 0; }
.detail-list li + li { margin-top: 16px; padding-top: 16px; border-top: 1px solid #eee7e0; }
.detail-list a { color: #93401f; }
.reason-text { white-space: pre-wrap; overflow-wrap: anywhere; }
.page-actions { display: flex; gap: 12px; align-items: center; margin-top: 16px; }
@media (max-width: 850px) { .admin-workspace.has-detail { grid-template-columns: minmax(0, 1fr); } }
</style>
