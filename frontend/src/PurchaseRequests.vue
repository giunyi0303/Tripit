<script setup>
import ShortcutArt from './ShortcutArt.vue';
import { computed, onMounted, onUnmounted, reactive, ref } from 'vue';
import PurchaseIssueEvidence from './PurchaseIssueEvidence.vue';
import { sessionPost } from './security.js';
import { askConfirm } from './confirmDialog.js';
import { openCardPayment } from './tossPayment.js';
import { deadlineText, sceneOfListing, typeLabels } from './myListing.js';
import CourseArt from './CourseArt.vue';
import CourseIcon from './CourseIcon.vue';
import './TradePage.css';
import { issueReasonLabels as issueReasons, issueStatusLabels } from './purchaseIssues.js';

const props = defineProps({ sent: Boolean });
const emit = defineEmits(['purchase-notice', 'profile-opened']);
const requests = ref([]);
const status = ref('loading');
const submitting = ref(false);
const actionError = ref('');
const showingHidden = ref(false);
const statusFilter = ref('all');
const statusFilters = [
  { key: 'all', label: '전체' },
  { key: 'active', label: '진행 중' },
  { key: 'finished', label: '종료' },
];
const hideableStatuses = new Set(['REJECTED', 'EXPIRED', 'WITHDRAWN', 'CANCELED', 'COMPLETED']);
const openIssueStatuses = new Set(['SUBMITTED', 'IN_REVIEW', 'RESOLVED', 'REFUND_APPROVED']);
const cancellingRequestId = ref(null);
const currentTime = ref(Date.now());
let deadlineTimer;
const confirmingReceiptId = ref(null);
const loadingTicketId = ref(null);
const ticketPreview = ref(null);
const transferRequestId = ref(null);
const transferDetails = ref('');
const transferError = ref('');
const issueRequestId = ref(null);
const issueReason = ref('');
const issueDescription = ref('');
const issueError = ref('');
const issueImages = ref([]);
const issueImageError = ref('');
const issueImageTypes = ['image/jpeg', 'image/png'];
const mebibyte = 1024 * 1024;
const transferLoading = ref(false);
const transferFormId = computed(() => `transfer-details-${transferRequestId.value}`);
const lifetime = new AbortController();

function isFinished(request) {
  return (hideableStatuses.has(request.status) || request.status === 'SOLD_TO_OTHER')
    && !openIssueStatuses.has(request.issueStatus);
}

const visibleRequests = computed(() => {
  if (showingHidden.value || statusFilter.value === 'all') return requests.value;
  const showFinished = statusFilter.value === 'finished';
  return requests.value.filter(request => isFinished(request) === showFinished);
});

const productGroups = computed(() => {
  const groups = new Map();
  for (const request of visibleRequests.value) {
    // 보낸 요청은 요청 하나가 카드 하나, 받은 요청은 상품별로 묶는다
    const key = props.sent ? `r${request.id}` : String(request.productId);
    if (!groups.has(key)) {
      groups.set(key, {
        key,
        productId: request.productId,
        productTitle: request.productTitle,
        productStatus: request.productStatus,
        thumbnailUrl: request.productThumbnailUrl,
        type: request.productType,
        saleEndsAt: request.productSaleEndsAt,
        requests: [],
      });
    }
    groups.get(key).requests.push(request);
  }
  return Array.from(groups.values());
});

const statusLabels = {
  REQUESTED: '수락 대기',
  ACCEPTED: '결제 대기',
  PAID: '양도 대기',
  TRANSFERRED: '인수 확인 대기',
  COMPLETED: '거래 완료',
  REJECTED: '거절됨',
  CANCEL_REQUESTED: '취소 처리 중',
  CANCELED: '취소 완료',
  WITHDRAWN: '요청 철회',
  EXPIRED: '기한 만료',
  SOLD_TO_OTHER: '다른 구매자에게 판매 완료',
};
const productStatusLabels = {
  ON_SALE: '판매 중',
  RESERVED: '예약 중',
  SOLD: '판매 완료',
  EXPIRED: '판매 마감',
};
const failedPhotos = reactive(new Set());
const hasPhoto = url => Boolean(url) && !failedPhotos.has(url);
const shortClock = new Intl.DateTimeFormat('ko-KR', {
  timeZone: 'Asia/Seoul', month: 'long', day: 'numeric', hour: 'numeric', minute: '2-digit',
});
const steps = ['요청', '수락', '결제', '전달'];
// 완료한 단계 수. 종료된 거래는 진행 표시를 하지 않는다
const stepsDone = request => ({ REQUESTED: 1, ACCEPTED: 2, PAID: 3, CANCEL_REQUESTED: 3, TRANSFERRED: 4, COMPLETED: 4 })[request.status] ?? 0;
const sceneOf = (title, type) => sceneOfListing({ title, type });
const won = new Intl.NumberFormat('ko-KR');
const clock = new Intl.DateTimeFormat('ko-KR', {
  timeZone: 'Asia/Seoul', dateStyle: 'medium', timeStyle: 'short',
});

function closeTicket() {
  if (ticketPreview.value) URL.revokeObjectURL(ticketPreview.value.url);
  ticketPreview.value = null;
}

function showTicketError() {
  closeTicket();
  actionError.value = '티켓을 열지 못했어요. 목록을 새로고침하고 다시 시도해 주세요.';
}

async function openTicket(request) {
  if (!props.sent || !request.electronicTicketAvailable || loadingTicketId.value !== null) return;

  closeTicket();
  loadingTicketId.value = request.id;
  actionError.value = '';
  try {
    const response = await fetch(`/api/me/purchase-requests/${request.id}/ticket`, {
      cache: 'no-store',
      signal: lifetime.signal,
    });
    if (response.status === 401) {
      status.value = 'login';
      return;
    }
    const mediaType = response.headers.get('Content-Type')?.split(';')[0];
    const isImage = mediaType === 'image/jpeg' || mediaType === 'image/png';
    if (!response.ok || (!isImage && mediaType !== 'application/pdf')) {
      throw new Error('Ticket request failed');
    }

    const file = await response.blob();
    if (lifetime.signal.aborted) return;
    const url = URL.createObjectURL(file);
    if (isImage) {
      ticketPreview.value = { requestId: request.id, url };
      return;
    }
    const link = document.createElement('a');
    link.href = url;
    link.download = 'ticket.pdf';
    document.body.append(link);
    link.click();
    link.remove();
    window.setTimeout(() => URL.revokeObjectURL(url), 1000);
  } catch {
    if (!lifetime.signal.aborted) showTicketError();
  } finally {
    loadingTicketId.value = null;
  }
}

function closeTransfer() {
  transferRequestId.value = null;
  transferDetails.value = '';
  transferError.value = '';
  transferLoading.value = false;
}

async function openTransfer(request) {
  if (submitting.value) return;
  closeTransfer();
  transferRequestId.value = request.id;
  if (!props.sent) return;

  transferLoading.value = true;
  try {
    const response = await fetch(`/api/me/purchase-requests/${request.id}/transfer`, {
      cache: 'no-store',
      signal: lifetime.signal,
    });
    if (response.status === 401) {
      closeTransfer();
      status.value = 'login';
      return;
    }
    if (!response.ok) throw new Error('Transfer lookup failed');
    const transfer = await response.json();
    if (!lifetime.signal.aborted) transferDetails.value = transfer.transferDetails;
  } catch {
    if (!lifetime.signal.aborted) transferError.value = '양도 정보를 불러오지 못했어요. 다시 시도해 주세요.';
  } finally {
    transferLoading.value = false;
  }
}

async function registerTransfer(request) {
  const details = transferDetails.value.trim();
  if (props.sent || submitting.value || request.status !== 'PAID' || !details) return;

  submitting.value = true;
  transferError.value = '';
  try {
    const response = await sessionPost(`/api/me/purchase-requests/${request.id}/transfer`, {
      headers: { 'Content-Type': 'application/json' },
      body: JSON.stringify({ transferDetails: details }),
      signal: lifetime.signal,
    });
    if (lifetime.signal.aborted) return;
    if (response.status === 401) {
      closeTransfer();
      status.value = 'login';
      return;
    }
    if (response.status === 409) {
      actionError.value = '이미 양도했거나 현재 양도할 수 없는 거래예요.';
      await loadRequests();
      return;
    }
    if (response.status !== 204) throw new Error('Transfer registration failed');
    actionError.value = '';
    emit('purchase-notice', '양도 정보를 등록했어요.');
    await loadRequests();
  } catch {
    if (!lifetime.signal.aborted) transferError.value = '양도 정보를 등록하지 못했어요. 다시 시도해 주세요.';
  } finally {
    submitting.value = false;
  }
}

function closeIssueReport() {
  issueRequestId.value = null;
  issueReason.value = '';
  issueDescription.value = '';
  issueError.value = '';
  issueImages.value = [];
  issueImageError.value = '';
}

function addIssueImages(event) {
  const selected = Array.from(event.target.files);
  event.target.value = '';
  if (!selected.length) return;

  const next = [...issueImages.value, ...selected];
  if (next.length > 5) {
    issueImageError.value = '증빙 이미지는 최대 5장까지 첨부할 수 있어요.';
  } else if (selected.some(file => !issueImageTypes.includes(file.type) || !file.size)) {
    issueImageError.value = '열 수 있는 JPG 또는 PNG 이미지를 선택해 주세요.';
  } else if (selected.some(file => file.size > 2 * mebibyte)
      || next.reduce((total, file) => total + file.size, 0) > 5 * mebibyte) {
    issueImageError.value = '증빙은 한 장당 2MB, 전체 5MB까지 첨부할 수 있어요.';
  } else {
    issueImages.value = next;
    issueImageError.value = '';
  }
}

function removeIssueImage(index) {
  issueImages.value.splice(index, 1);
  issueImageError.value = '';
}

function canReportIssue(request) {
  return props.sent && ['TRANSFERRED', 'COMPLETED'].includes(request.status) && !request.issueStatus;
}

function receiptBlockedByIssue(request) {
  return ['SUBMITTED', 'IN_REVIEW', 'REFUND_APPROVED'].includes(request.issueStatus);
}

function canSubmitSellerResponse(request) {
  return !props.sent && ['SUBMITTED', 'IN_REVIEW'].includes(request.issueStatus)
    && !request.sellerResponseSubmitted;
}

function openIssueReport(request) {
  if (!canReportIssue(request) && !canSubmitSellerResponse(request)) return;
  closeIssueReport();
  issueRequestId.value = request.id;
}

async function submitIssueReport(request) {
  if (!canReportIssue(request) || submitting.value
      || !issueReason.value || !issueDescription.value.trim()) return;

  submitting.value = true;
  issueError.value = '';
  try {
    const report = JSON.stringify({ reason: issueReason.value, description: issueDescription.value.trim() });
    const body = new FormData();
    body.append('report', new Blob([report], { type: 'application/json' }));
    for (const image of issueImages.value) body.append('images', image);

    const response = await sessionPost(`/api/me/purchase-requests/${request.id}/issue-report`, {
      body,
      signal: lifetime.signal,
    });
    if (lifetime.signal.aborted) return;
    if (response.status === 401) {
      status.value = 'login';
      return;
    }
    if (response.status !== 204) {
      if (response.status === 413) {
        issueError.value = '증빙은 한 장당 2MB, 전체 5MB까지 첨부할 수 있어요.';
        return;
      }
      if (response.status === 400 && issueImages.value.length) {
        issueError.value = '첨부한 이미지가 올바른 JPG 또는 PNG인지 확인해 주세요.';
        return;
      }
      issueError.value = response.status === 409 ? '양도가 끝난 거래만 문제를 신고할 수 있어요.'
        : '문제를 접수하지 못했어요. 다시 시도해 주세요.';
      return;
    }
    request.issueStatus = 'SUBMITTED';
    closeIssueReport();
    emit('purchase-notice', '문제 신고를 접수했어요.');
  } catch {
    if (!lifetime.signal.aborted) issueError.value = '문제를 접수하지 못했어요. 다시 시도해 주세요.';
  } finally {
    submitting.value = false;
  }
}

async function submitSellerResponse(request) {
  const description = issueDescription.value.trim();
  if (!canSubmitSellerResponse(request) || submitting.value || !description) return;

  submitting.value = true;
  issueError.value = '';
  actionError.value = '';
  try {
    const response = await sessionPost(`/api/me/purchase-requests/${request.id}/issue-report/seller-response`, {
      headers: { 'Content-Type': 'application/json' },
      body: JSON.stringify({ description }),
      signal: lifetime.signal,
    });
    if (lifetime.signal.aborted) return;
    if (response.status === 401) {
      status.value = 'login';
      return;
    }
    if (response.status === 409) {
      actionError.value = '이미 소명을 제출했거나 신고 처리가 종료됐어요.';
      await loadRequests();
      return;
    }
    if (response.status !== 204) throw new Error('Seller response failed');

    request.sellerResponseSubmitted = true;
    closeIssueReport();
    emit('purchase-notice', '소명을 제출했어요.');
  } catch {
    if (!lifetime.signal.aborted) issueError.value = '소명을 제출하지 못했어요. 다시 시도해 주세요.';
  } finally {
    submitting.value = false;
  }
}

function canHideRequest(request) {
  return !showingHidden.value && hideableStatuses.has(request.status) && isFinished(request);
}

async function changeRequestVisibility(request) {
  const restoring = showingHidden.value;
  if (submitting.value || (!restoring && !canHideRequest(request))) return;

  const action = restoring ? 'restore' : 'hide';
  submitting.value = true;
  actionError.value = '';
  try {
    const response = await sessionPost(`/api/me/purchase-requests/${request.id}/${action}`, { signal: lifetime.signal });
    if (lifetime.signal.aborted) return;
    if (response.status !== 204) throw new Error('Could not change purchase request visibility');
    emit('purchase-notice', restoring ? '거래를 기본 목록으로 돌렸어요.' : '거래를 목록에서 숨겼어요.');
    await loadRequests();
  } catch {
    if (!lifetime.signal.aborted) {
      actionError.value = restoring
        ? '거래를 기본 목록으로 돌리지 못했어요. 다시 시도해 주세요.'
        : '거래를 숨기지 못했어요. 현재 상태를 확인해 주세요.';
    }
  } finally {
    submitting.value = false;
  }
}

function selectStatusFilter(filter) {
  if (statusFilter.value === filter) return;
  statusFilter.value = filter;
  closeIssueReport();
  closeTransfer();
  closeTicket();
}

function toggleHidden() {
  showingHidden.value = !showingHidden.value;
  actionError.value = '';
  void loadRequests();
}

async function loadRequests() {
  closeIssueReport();
  closeTransfer();
  closeTicket();
  status.value = 'loading';
  try {
    const direction = props.sent ? 'sent' : 'received';
    const response = await fetch(`/api/me/purchase-requests/${direction}?hidden=${showingHidden.value}`, {
      cache: 'no-store',
      signal: lifetime.signal,
    });

    if (response.status === 401) {
      status.value = 'login';
      return;
    }
    if (!response.ok) throw new Error('Purchase request list failed');

    const items = await response.json();
    if (lifetime.signal.aborted) return;
    if (!Array.isArray(items)) throw new Error('Invalid purchase request list');
    requests.value = items;
    status.value = 'ready';
  } catch {
    if (!lifetime.signal.aborted) status.value = 'error';
  }
}

// retrying: 실패 알림의 '다시 시도'로 다시 부를 때는 확인 창을 띄우지 않는다
async function submitRequestAction(request, action, retrying = false) {
  const paying = action === 'payment';
  if (submitting.value || props.sent !== paying) return;
  if (request.status !== (paying ? 'ACCEPTED' : 'REQUESTED')) return;

  if (!paying && !retrying) {
    const accepting = action === 'accept';
    const confirmed = await askConfirm({
      title: accepting ? '이 요청을 수락할까요?' : '이 요청을 거절할까요?',
      message: accepting
        ? `수락하면 ${request.buyerNickname}님이\n24시간 안에 결제해요.`
        : `거절하면 되돌릴 수 없고\n${request.buyerNickname}님에게 알림이 가요.`,
      product: { title: request.productTitle, price: request.priceSnapshot, thumbnailUrl: request.productThumbnailUrl },
      confirmLabel: accepting ? '수락하기' : '거절하기',
      icon: accepting ? 'check' : 'close',
      tone: accepting ? 'primary' : 'dark',
    });
    if (!confirmed) return;
  }

  submitting.value = true;
  actionError.value = '';
  try {
    const endpoint = `/api/me/purchase-requests/${request.id}/${action}`;
    const response = await sessionPost(paying ? `${endpoint}/prepare` : endpoint, {
      signal: lifetime.signal,
    });
    if (lifetime.signal.aborted) return;
    if (response.status === 401) {
      status.value = 'login';
      return;
    }
    if (paying && response.status === 503) {
      actionError.value = '토스페이먼츠 API 개별 연동 테스트 키(test_ck_, test_sk_)를 확인해 주세요.';
      return;
    }
    if (paying && response.ok) {
      const checkout = await response.json();
      if (!lifetime.signal.aborted) await openCardPayment(checkout, request);
      return;
    }
    if (response.status === 409) {
      actionError.value = paying
        ? '현재 이 요청을 결제할 수 없어요. 거래 상태를 확인해 주세요.'
        : '이미 처리됐거나 예약할 수 없는 요청이에요.';
    } else if (response.status !== 204) {
      throw new Error('Purchase request action failed');
    } else if (!paying) {
      emit('purchase-notice', action === 'accept' ? '구매 요청을 수락했어요\n구매자의 결제를 기다려요' : '구매 요청을 거절했어요');
    }
    await loadRequests();
  } catch {
    if (!lifetime.signal.aborted) {
      if (paying) actionError.value = '결제를 처리하지 못했어요. 다시 시도해 주세요.';
      else failToast(action === 'accept' ? '수락하지 못했어요' : '거절하지 못했어요', () => submitRequestAction(request, action, true));
    }
  } finally {
    submitting.value = false;
  }
}

function canWithdraw(request) {
  return props.sent && ['REQUESTED', 'ACCEPTED'].includes(request.status);
}

// 서버 연결 실패처럼 다시 해 보면 될 수 있는 실패는 '다시 시도' 버튼이 있는 알림으로 보인다
function failToast(title, retry) {
  emit('purchase-notice', { message: `${title}
잠시 후 다시 시도해 주세요`, kind: 'error', retry });
}

async function withdrawRequest(request, retrying = false) {
  if (submitting.value || !canWithdraw(request)) return;
  const confirmed = retrying || await askConfirm({
    title: '요청을 철회할까요?',
    message: '철회하면 다시 구매 요청을 보내야 해요.',
    product: { title: request.productTitle, price: request.priceSnapshot, thumbnailUrl: request.productThumbnailUrl },
    confirmLabel: '철회하기',
    icon: 'close',
    tone: 'dark',
  });
  if (!confirmed) return;

  submitting.value = true;
  actionError.value = '';
  try {
    const response = await sessionPost("/api/me/purchase-requests/" + request.id + "/withdraw", {
      signal: lifetime.signal,
    });
    if (lifetime.signal.aborted) return;
    if (response.status === 401) {
      status.value = 'login';
      return;
    }
    if (response.status === 409) {
      actionError.value = '현재 이 요청을 철회할 수 없어요. 결제 또는 거래 상태를 확인해 주세요.';
    } else if (response.status === 204) {
      emit('purchase-notice', '구매 요청을 철회했어요.');
    } else {
      throw new Error('Purchase request withdrawal failed');
    }
    await loadRequests();
  } catch {
    if (!lifetime.signal.aborted) failToast('철회하지 못했어요', () => withdrawRequest(request, true));
  } finally {
    submitting.value = false;
  }
}

function paymentDeadlinePassed(request) {
  return request.paymentDueAt && Date.parse(request.paymentDueAt) <= currentTime.value;
}

function canRequestCancellation(request) {
  return props.sent && request.status === 'PAID'
    && Date.parse(request.transferDueAt) <= currentTime.value;
}

async function requestCancellation(request) {
  const retrying = props.sent && request.status === 'CANCEL_REQUESTED';
  if (submitting.value || (!retrying && !canRequestCancellation(request))) return;

  submitting.value = true;
  cancellingRequestId.value = request.id;
  actionError.value = '';
  const endpoint = `/api/me/purchase-requests/${request.id}`;
  const options = { signal: lifetime.signal };
  try {
    if (!retrying) {
      const response = await sessionPost(`${endpoint}/cancel-request`, options);
      if (lifetime.signal.aborted) return;
      if (response.status === 401) {
        status.value = 'login';
        return;
      }
      if (response.status === 409) {
        actionError.value = '현재 상태에서는 취소를 요청할 수 없어요. 거래 상태를 다시 확인해 주세요.';
        await loadRequests();
        return;
      }
      if (response.status !== 204) throw new Error('Cancellation request failed');
      request.status = 'CANCEL_REQUESTED';
    }

    const response = await sessionPost(`${endpoint}/payment/cancel`, options);
    if (lifetime.signal.aborted) return;
    if (response.status === 401) {
      status.value = 'login';
      return;
    }
    if (response.status !== 204) throw new Error('Payment cancellation not confirmed');

    emit('purchase-notice', '결제 취소가 완료됐어요.');
    await loadRequests();
  } catch {
    if (!lifetime.signal.aborted) {
      actionError.value = request.status === 'CANCEL_REQUESTED'
        ? '결제 취소 결과를 확인하지 못했어요. 결제 취소 다시 시도를 눌러 주세요.'
        : '취소 접수 결과를 확인하지 못했어요. 목록을 새로고침한 뒤 다시 확인해 주세요.';
    }
  } finally {
    cancellingRequestId.value = null;
    submitting.value = false;
  }
}

async function confirmReceipt(request) {
  if (!props.sent || request.status !== 'TRANSFERRED' || receiptBlockedByIssue(request)
      || submitting.value || transferLoading.value
      || loadingTicketId.value !== null) return;
  const confirmed = await askConfirm({
    title: '인수를 확인할까요?',
    message: '티켓 또는 양도 정보를 받았다면 확인해 주세요.\n확인하면 거래가 완료돼요.',
    product: { title: request.productTitle, price: request.priceSnapshot, thumbnailUrl: request.productThumbnailUrl },
    confirmLabel: '인수 확인',
    icon: 'check',
  });
  if (!confirmed) return;

  submitting.value = true;
  confirmingReceiptId.value = request.id;
  actionError.value = '';
  try {
    const response = await sessionPost(`/api/me/purchase-requests/${request.id}/confirm-receipt`, {
      signal: lifetime.signal,
    });
    if (lifetime.signal.aborted) return;
    if (response.status === 401) {
      status.value = 'login';
      return;
    }
    if (response.status === 409) {
      actionError.value = '현재 거래를 완료할 수 없어요. 목록을 다시 확인해 주세요.';
      await loadRequests();
      return;
    }
    if (response.status !== 204) throw new Error('Receipt confirmation failed');

    emit('purchase-notice', '인수 확인이 완료됐어요.');
    await loadRequests();
  } catch {
    if (!lifetime.signal.aborted) {
      actionError.value = '인수 확인 결과를 확인하지 못했어요. 목록을 새로고침하고 다시 시도해 주세요.';
    }
  } finally {
    confirmingReceiptId.value = null;
    submitting.value = false;
  }
}

function clearPaymentResult() {
  const url = new URL(window.location.href);
  for (const key of ['paymentResult', 'requestId', 'paymentKey', 'orderId', 'amount', 'code', 'message']) {
    url.searchParams.delete(key);
  }
  window.history.replaceState(null, '', url);
}

async function confirmReturnedPayment() {
  if (!props.sent || submitting.value) return;
  const params = new URLSearchParams(window.location.search);
  const result = params.get('paymentResult');
  if (!result) return;
  if (result !== 'success') {
    actionError.value = '결제가 완료되지 않았어요. 결제 대기 목록에서 다시 시도할 수 있어요.';
    clearPaymentResult();
    return;
  }

  const requestId = params.get('requestId') ?? '';
  const paymentKey = params.get('paymentKey');
  const orderId = params.get('orderId');
  const amount = Number(params.get('amount'));
  if (!/^[1-9][0-9]*$/.test(requestId) || !paymentKey || !orderId
      || !Number.isSafeInteger(amount) || amount <= 0) {
    actionError.value = '결제 결과를 확인할 수 없어요.';
    clearPaymentResult();
    return;
  }

  submitting.value = true;
  try {
    const response = await sessionPost(`/api/me/purchase-requests/${requestId}/payment`, {
      headers: { 'Content-Type': 'application/json' },
      body: JSON.stringify({ paymentKey, orderId, amount }),
      signal: lifetime.signal,
    });
    if (lifetime.signal.aborted) return;
    if (response.status !== 204) throw new Error('Payment confirmation failed');

    emit('purchase-notice', '결제가 완료됐어요.');
    clearPaymentResult();
  } catch {
    if (!lifetime.signal.aborted) {
      actionError.value = '결제 승인을 확인하지 못했어요. 같은 페이지를 새로고침해 승인 결과를 다시 확인해 주세요.';
    }
  } finally {
    submitting.value = false;
  }
}

onMounted(async () => {
  if (props.sent) {
    deadlineTimer = window.setInterval(() => { currentTime.value = Date.now(); }, 1000);
  }
  await confirmReturnedPayment();
  if (!lifetime.signal.aborted) await loadRequests();
});
onUnmounted(() => {
  window.clearInterval(deadlineTimer);
  lifetime.abort();
  closeTicket();
});
</script>

<template>
  <section class="tr" aria-labelledby="received-requests-title">
    <h2 id="received-requests-title" class="tr-hidden">{{ showingHidden ? '숨긴 거래' : sent ? '보낸 구매 요청' : '받은 구매 요청' }}</h2>
    <div v-if="status === 'ready'" class="tr-toolbar">
      <div v-if="!showingHidden" class="tr-filters" role="group" aria-label="거래 상태 필터">
        <button v-for="filter in statusFilters" :key="filter.key" type="button"
                :disabled="submitting || transferLoading || loadingTicketId !== null"
                :aria-pressed="statusFilter === filter.key" @click="selectStatusFilter(filter.key)">{{ filter.label }}</button>
      </div>
      <span v-else class="tr-filters-spacer"></span>
      <div class="tr-tools">
        <button type="button" :disabled="submitting" :aria-pressed="showingHidden" @click="toggleHidden">
          <CourseIcon name="eye" :size="16" />{{ showingHidden ? '기본 목록 보기' : '숨긴 거래' }}
        </button>
        <button type="button" :disabled="submitting || transferLoading || loadingTicketId !== null" @click="loadRequests">
          <CourseIcon name="refresh" :size="16" />새로고침
        </button>
      </div>
    </div>
    <p v-if="actionError" class="tr-error" role="alert">{{ actionError }}</p>
    <p v-if="status === 'loading'" class="tr-note" role="status">구매 요청을 불러오는 중이에요.</p>
    <p v-else-if="status === 'login'" class="tr-note"><a href="#/login">로그인</a>하면 구매 요청을 볼 수 있어요.</p>
    <div v-else-if="status === 'error'" class="tr-note" role="alert">
      <p>구매 요청을 불러오지 못했어요.</p>
      <button type="button" class="tr-btn tr-btn-outline" @click="loadRequests">다시 시도</button>
    </div>
    <div v-else-if="requests.length === 0" class="tr-empty">
      <span class="tr-empty-icon" aria-hidden="true"><CourseIcon name="ticket" :size="30" /></span>
      <h3>{{ showingHidden ? '숨긴 거래가 없어요' : sent ? '아직 보낸 구매 요청이 없어요' : '아직 받은 구매 요청이 없어요' }}</h3>
      <p v-if="!showingHidden">{{ sent ? '마음에 드는 매물에 구매 요청을 보내 보세요.' : '요청이 오면 알림으로 알려 드려요.' }}</p>
      <a v-if="!showingHidden" class="tr-btn tr-btn-primary" :href="sent ? '#/' : '#/my/sales'">{{ sent ? '매물 둘러보기' : '내 매물 보기' }}</a>
    </div>
    <div v-else-if="visibleRequests.length === 0" class="tr-empty">
      <h3>{{ statusFilter === 'active' ? '진행 중인 거래가 없어요' : '종료된 거래가 없어요' }}</h3>
    </div>
    <ul v-else class="tr-groups">
      <li v-for="group in productGroups" :key="group.key" class="tr-card" :class="{ 'tr-card-sent': sent }"
          :aria-labelledby="`request-product-${group.key}`">
        <div class="tr-card-head">
          <span class="tr-art">
            <img v-if="hasPhoto(group.thumbnailUrl)" :src="group.thumbnailUrl" alt="" loading="lazy" @error="failedPhotos.add(group.thumbnailUrl)">
            <ShortcutArt v-else :kind="group.type || 'STAY'" />
          </span>
          <div v-if="!sent" class="tr-card-title">
            <p class="tr-meta">
              <span v-if="productStatusLabels[group.productStatus]" class="tr-pill" :class="{ 'tr-pill-on': group.productStatus === 'ON_SALE' }">{{ productStatusLabels[group.productStatus] }}</span>
              <span v-if="group.saleEndsAt">{{ deadlineText(group.saleEndsAt) }}</span>
            </p>
            <h3 :id="`request-product-${group.key}`"><a :href="`#/products/${group.productId}`">{{ group.productTitle }}<CourseIcon name="chevron" :size="16" /></a></h3>
            <small>요청 {{ group.requests.length }}건</small>
          </div>
        </div>
        <ul class="tr-reqs">
          <li v-for="request in group.requests" :key="request.id" class="tr-req">
            <div class="tr-req-main">
              <div v-if="sent" class="tr-card-title">
                <p class="tr-meta">
                  <span class="tr-pill" :data-status="request.status">{{ statusLabels[request.status] ?? request.status }}</span>
                  <span v-if="request.issueStatus" class="tr-pill tr-pill-issue" role="status">{{ issueStatusLabels[request.issueStatus] ?? request.issueStatus }}</span>
                  <time :datetime="request.createdAt">{{ shortClock.format(new Date(request.createdAt)) }} 요청</time>
                </p>
                <h3 :id="`request-product-${group.key}`"><a :href="`#/products/${group.productId}`">{{ group.productTitle }}<CourseIcon name="chevron" :size="16" /></a></h3>
              </div>
              <div class="tr-who">
                <span class="tr-avatar" aria-hidden="true">{{ Array.from((sent ? request.sellerNickname : request.buyerNickname) || '')[0] }}</span>
                <div class="tr-who-text">
                  <button v-if="sent ? request.sellerId : request.buyerId" type="button" class="tr-who-name"
                          aria-haspopup="dialog" :aria-label="`${sent ? '판매자' : '구매자'} ${sent ? request.sellerNickname : request.buyerNickname} 프로필`"
                          @click="emit('profile-opened', { memberId: sent ? request.sellerId : request.buyerId, requestId: request.id })">{{ sent ? request.sellerNickname : request.buyerNickname }}</button>
                  <strong v-else class="tr-who-name">{{ sent ? request.sellerNickname : request.buyerNickname }}</strong>
                  <small v-if="!sent"><time :datetime="request.createdAt">{{ shortClock.format(new Date(request.createdAt)) }}</time></small>
                  <small v-else>{{ sent ? '판매자' : '구매자' }}</small>
                </div>
              </div>
              <ol v-if="sent && stepsDone(request)" class="tr-steps" :aria-label="`진행 단계 ${stepsDone(request)}/4`">
                <li v-for="(name, index) in steps" :key="name" :class="{ done: index < stepsDone(request), now: index === stepsDone(request) }">
                  <i aria-hidden="true"><CourseIcon v-if="index < stepsDone(request)" name="check" :size="12" /></i>{{ name }}
                </li>
              </ol>
            </div>
            <div class="tr-stub">
              <div class="tr-price"><small>요청가</small><strong>{{ won.format(request.priceSnapshot) }}<span>원</span></strong></div>
              <div class="tr-state">
                <span v-if="!sent && request.status !== 'REQUESTED'" class="tr-pill" :data-status="request.status">{{ statusLabels[request.status] ?? request.status }}</span>
                <span v-if="!sent && request.issueStatus" class="tr-pill tr-pill-issue" role="status">{{ issueStatusLabels[request.issueStatus] ?? request.issueStatus }}</span>
                <p v-if="sent && request.status === 'TRANSFERRED' && receiptBlockedByIssue(request)" class="tr-guide">신고 처리 중에는 인수 확인을 할 수 없어요.</p>
                <p v-if="!sent && request.sellerResponseSubmitted" class="tr-guide" role="status">소명 제출 완료</p>
                <p v-if="request.issueDecisionReason" class="tr-guide tr-wrap"><strong>처리 사유</strong> {{ request.issueDecisionReason }}</p>
                <p v-if="request.issueStatus === 'REFUND_APPROVED'" class="tr-guide">토스 전액 취소가 확인되면 환불 완료로 바뀌어요.</p>
                <p v-if="request.status === 'ACCEPTED' && request.paymentDueAt" class="tr-guide">
                  {{ paymentDeadlinePassed(request) ? '결제 기한이 지났어요.' : '결제 기한' }}
                  <time :datetime="request.paymentDueAt">{{ clock.format(new Date(request.paymentDueAt)) }}</time>
                </p>
                <p v-else-if="request.status === 'PAID' && request.transferDueAt" class="tr-guide">
                  전달 기한 <time :datetime="request.transferDueAt">{{ clock.format(new Date(request.transferDueAt)) }}</time>
                </p>
                <p v-if="sent && request.status === 'REQUESTED'" class="tr-guide">판매자의 수락을 기다리고 있어요.</p>
                <p v-else-if="!sent && request.status === 'ACCEPTED'" class="tr-guide">구매자의 결제를 기다리고 있어요.</p>
                <p v-else-if="sent && request.status === 'PAID' && !canRequestCancellation(request)" class="tr-guide">판매자가 양도 정보를 등록하면 확인할 수 있어요.</p>
              </div>
              <div v-if="!sent && request.status === 'REQUESTED'" class="tr-actions">
                <button type="button" class="tr-btn tr-btn-outline" :disabled="submitting"
                        @click="submitRequestAction(request, 'reject')">거절</button>
                <button type="button" class="tr-btn tr-btn-primary" :disabled="submitting || group.productStatus !== 'ON_SALE'"
                        @click="submitRequestAction(request, 'accept')">수락</button>
              </div>
              <div v-else-if="canWithdraw(request)" class="tr-actions">
                <button type="button" class="tr-btn tr-btn-outline" :disabled="submitting"
                        @click="withdrawRequest(request)">요청 철회</button>
                <button v-if="request.status === 'ACCEPTED'" type="button" class="tr-btn tr-btn-primary"
                        :disabled="submitting || paymentDeadlinePassed(request)"
                        @click="submitRequestAction(request, 'payment')">결제하기</button>
              </div>
              <div v-else-if="sent && request.canRequestAgain" class="tr-actions">
                <a class="tr-btn tr-btn-primary" :href="`#/products/${request.productId}`">다시 구매 요청</a>
              </div>
              <div v-else-if="sent && ['TRANSFERRED', 'COMPLETED'].includes(request.status)" class="tr-actions">
                <button v-if="request.electronicTicketAvailable" type="button" class="tr-btn"
                        :class="request.status === 'TRANSFERRED' ? 'tr-btn-outline' : 'tr-btn-primary'"
                        :disabled="submitting || loadingTicketId !== null" @click="openTicket(request)">
                  {{ loadingTicketId === request.id ? '불러오는 중…' : '티켓 보기' }}
                </button>
                <button v-else type="button" class="tr-btn" :class="request.status === 'TRANSFERRED' ? 'tr-btn-outline' : 'tr-btn-primary'"
                        :disabled="submitting || transferLoading" @click="openTransfer(request)">양도 정보 보기</button>
                <button v-if="request.status === 'TRANSFERRED'" type="button" class="tr-btn tr-btn-primary"
                        :disabled="submitting || transferLoading || loadingTicketId !== null || receiptBlockedByIssue(request)"
                        @click="confirmReceipt(request)">
                  {{ confirmingReceiptId === request.id ? '확인 중…' : '인수 확인' }}
                </button>
                <button v-if="canReportIssue(request)" type="button" class="tr-btn tr-btn-outline" :disabled="submitting"
                        @click="openIssueReport(request)">문제 신고</button>
              </div>
              <div v-else-if="sent && request.status === 'CANCEL_REQUESTED'" class="tr-actions">
                <button type="button" class="tr-btn tr-btn-outline" :disabled="submitting" @click="requestCancellation(request)">
                  {{ cancellingRequestId === request.id ? '결제 취소 확인 중…' : '결제 취소 다시 시도' }}
                </button>
              </div>
              <div v-else-if="canRequestCancellation(request)" class="tr-actions">
                <button type="button" class="tr-btn tr-btn-outline" :disabled="submitting" @click="requestCancellation(request)">
                  {{ cancellingRequestId === request.id ? '접수 중…' : '취소 요청' }}
                </button>
              </div>
              <div v-else-if="!sent && request.status === 'PAID'" class="tr-actions">
                <button type="button" class="tr-btn tr-btn-primary" :disabled="submitting || transferLoading" @click="openTransfer(request)">양도 정보 등록</button>
              </div>
              <div v-if="showingHidden || canHideRequest(request)" class="tr-actions">
                <button type="button" class="tr-btn tr-btn-outline" :disabled="submitting" @click="changeRequestVisibility(request)">
                  {{ showingHidden ? '기본 목록으로 돌리기' : '목록에서 숨기기' }}
                </button>
              </div>
              <div v-if="canSubmitSellerResponse(request)" class="tr-actions">
                <button type="button" class="tr-btn tr-btn-outline" :disabled="submitting" @click="openIssueReport(request)">소명 제출</button>
              </div>
            </div>
            <div v-if="issueRequestId === request.id" class="td-backdrop" @click.self="closeIssueReport" @keydown.esc="closeIssueReport">
            <form class="td-dialog td-form" role="dialog" aria-modal="true"
                  :aria-label="sent ? '거래 문제 신고' : '판매자 소명'"
                  @submit.prevent="sent ? submitIssueReport(request) : submitSellerResponse(request)">
              <h2>{{ sent ? '문제를 신고할까요?' : '소명을 제출할까요?' }}</h2>
              <p class="td-sub">{{ sent ? '운영팀이 확인하고 처리해요.' : '구매자가 신고한 내용에 답해 주세요.' }}</p>
              <dl v-if="!sent" class="tr-context">
                <dt>구매자 신고 사유</dt>
                <dd>{{ issueReasons[request.issueReason] || '사유 없음' }}</dd>
                <dt>구매자 신고 내용</dt>
                <dd>{{ request.issueDescription || '내용 없음' }}</dd>
              </dl>
              <PurchaseIssueEvidence v-if="!sent" :key="request.id"
                :url="`/api/me/purchase-requests/${request.id}/issue-report/evidence`" />
              <label v-if="sent" class="tr-field">
                신고 사유
                <select v-model="issueReason" :disabled="submitting" required>
                  <option disabled value="">사유를 선택해 주세요</option>
                  <option v-for="(label, value) in issueReasons" :key="value" :value="value">{{ label }}</option>
                </select>
              </label>
              <label class="tr-field">
                {{ sent ? '문제 설명' : '소명 내용' }}
                <textarea v-model="issueDescription" rows="4" maxlength="1000" :disabled="submitting" required />
              </label>
              <div v-if="sent" class="tr-field">
                <label class="tr-field">
                  증빙 이미지 (선택)
                  <input type="file" accept="image/jpeg,image/png" multiple :disabled="submitting" @change="addIssueImages">
                </label>
                <small>JPG·PNG 최대 5장 · 한 장당 2MB · 전체 5MB</small>
                <ul v-if="issueImages.length" class="tr-images">
                  <li v-for="(image, index) in issueImages" :key="index">
                    <span>{{ image.name }}</span>
                    <button type="button" class="tr-btn tr-btn-outline" :disabled="submitting"
                            :aria-label="`${image.name} 삭제`" @click="removeIssueImage(index)">삭제</button>
                  </li>
                </ul>
                <p v-if="issueImageError" class="tr-error" role="alert">{{ issueImageError }}</p>
              </div>
              <p v-if="issueError" class="tr-error" role="alert">{{ issueError }}</p>
              <div class="tr-actions">
                <button type="button" class="tr-btn tr-btn-outline" :disabled="submitting" @click="closeIssueReport">닫기</button>
                <button type="submit" class="tr-btn tr-btn-primary" :disabled="submitting || (sent && !issueReason) || !issueDescription.trim()">
                  {{ submitting ? '제출 중…' : sent ? '신고 접수' : '소명 제출' }}
                </button>
              </div>
            </form>
            </div>
            <div v-if="ticketPreview?.requestId === request.id" class="td-backdrop" @click.self="closeTicket" @keydown.esc="closeTicket">
            <div class="td-dialog td-form" role="dialog" aria-modal="true" aria-label="전자티켓">
              <h2>전자티켓</h2>
              <img class="tr-ticket-image" :src="ticketPreview.url" :alt="`${group.productTitle} 전자티켓`" @error="showTicketError">
              <div class="tr-actions">
                <button type="button" class="tr-btn tr-btn-outline" @click="closeTicket">닫기</button>
              </div>
            </div>
            </div>
            <div v-if="transferRequestId === request.id" class="td-backdrop" @click.self="closeTransfer" @keydown.esc="closeTransfer">
            <div class="td-dialog td-form" role="dialog" aria-modal="true" aria-label="예약번호 및 양도 안내">
              <form v-if="!sent" class="tr-form" @submit.prevent="registerTransfer(request)">
                <h2><label :for="transferFormId">예약번호 및 양도 안내</label></h2>
                <p class="td-sub">구매자가 이용하는 데 필요한 정보를 적어 주세요.</p>
                <textarea :id="transferFormId" v-model="transferDetails" rows="4" maxlength="1000" required
                          :disabled="submitting" placeholder="구매자가 이용하는 데 필요한 정보를 입력해 주세요." />
                <div class="tr-actions">
                  <button type="button" class="tr-btn tr-btn-outline" :disabled="submitting" @click="closeTransfer">취소</button>
                  <button type="submit" class="tr-btn tr-btn-primary" :disabled="submitting || !transferDetails.trim()">
                    {{ submitting ? '등록 중…' : '구매자에게 전달' }}
                  </button>
                </div>
              </form>
              <template v-else>
                <h2>예약번호 및 양도 안내</h2>
                <p v-if="transferLoading" role="status">양도 정보를 불러오는 중이에요.</p>
                <p v-else-if="!transferError" class="tr-wrap tr-pre">{{ transferDetails }}</p>
                <div class="tr-actions">
                  <button type="button" class="tr-btn tr-btn-outline" :disabled="transferLoading" @click="closeTransfer">닫기</button>
                </div>
              </template>
              <p v-if="transferError" role="alert" class="tr-error">{{ transferError }}</p>
            </div>
            </div>
          </li>
        </ul>
        <p v-if="!sent && group.requests.some(item => item.status === 'REQUESTED')" class="tr-note-bar">한 명을 수락하면 구매자가 24시간 안에 결제해요.</p>
      </li>
    </ul>
  </section>
</template>
