export const issueReasonLabels = {
  INVALID_RESERVATION: '예약 확인 불가',
  ALREADY_USED: '이미 사용된 티켓',
  DIFFERENT_TERMS: '안내와 다른 이용 조건',
  OTHER: '기타',
};

export const issueDecisionLabels = {
  REFUND_APPROVED: '전액 취소 승인',
  REJECTED: '기각',
};

export const issueStatusLabels = {
  SUBMITTED: '문제 접수됨',
  IN_REVIEW: '검토 중',
  RESOLVED: '처리 완료',
  ...issueDecisionLabels,
  REFUND_APPROVED: '환불 처리 중',
  REFUNDED: '환불 완료',
};
