import { reactive } from 'vue';

// window.confirm 대신 쓰는 확인 창. await askConfirm({...}) 가 true(확인)/false(취소)를 돌려준다
// 옵션: title, message(줄바꿈 \n), product{ title, price, thumbnailUrl }, confirmLabel, icon(close|check|minus|info), tone(dark|primary)
export const confirmState = reactive({ open: false, options: {} });
let resolver = null;

export function askConfirm(options) {
  resolver?.(false);
  confirmState.options = { confirmLabel: '확인', icon: 'info', tone: 'primary', ...options };
  confirmState.open = true;
  return new Promise(resolve => { resolver = resolve; });
}

export function settleConfirm(value) {
  confirmState.open = false;
  resolver?.(value);
  resolver = null;
}
