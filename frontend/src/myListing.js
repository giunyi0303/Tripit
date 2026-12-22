// 내 판매 내역과 매물 상세가 같이 쓰는 표시 도구
import { regions } from './courseOptions.js';
import { sceneOf } from './courseFormat.js';

export const statusLabels = { ON_SALE: '판매 중', SOLD: '판매 완료', RESERVED: '예약 중', EXPIRED: '마감', STOPPED: '판매 중지' };
export const deliveryLabels = { ELECTRONIC_AUTO: '전자티켓 자동 전달', INSTRUCTIONS: '예약번호와 이용 안내', PHYSICAL: '실물 전달' };
export const typeLabels = { STAY: '숙박권', EXPERIENCE: '체험권', TICKET: '이용권' };

const kstFormat = new Intl.DateTimeFormat('ko-KR', {
  timeZone: 'Asia/Seoul', month: 'numeric', day: 'numeric', weekday: 'short', hour: 'numeric', minute: '2-digit', hour12: false,
});
const ymdFormat = new Intl.DateTimeFormat('sv-SE', { timeZone: 'Asia/Seoul' });

// 한국 시간 기준 날짜와 시각. 값이 이상하면 null
export function kstParts(value) {
  const date = new Date(value ?? '');
  if (Number.isNaN(date.getTime())) return null;
  const parts = Object.fromEntries(kstFormat.formatToParts(date).map(part => [part.type, part.value]));
  return { ymd: ymdFormat.format(date), month: Number(parts.month), day: Number(parts.day), weekday: parts.weekday, hour: Number(parts.hour) % 24, minute: Number(parts.minute) };
}

// "오후 3:00". 0시 정각은 "0:00"
export function timeText(t) {
  return t.hour === 0 && t.minute === 0 ? '0:00' : `${t.hour < 12 ? '오전' : '오후'} ${t.hour % 12 || 12}:${String(t.minute).padStart(2, '0')}`;
}
// "12월 24일(목) 오후 3:00"
export function dateTimeText(value) {
  const t = kstParts(value);
  return t ? `${t.month}월 ${t.day}일(${t.weekday}) ${timeText(t)}` : '—';
}
export const deadlineText = value => (kstParts(value) ? `${dateTimeText(value)} 마감` : '마감 시각 없음');

const dayNumber = ymd => Math.round(Date.parse(`${ymd}T00:00:00Z`) / 86400000);
// 판매 중이면 남은 기간. 오늘 안에 끝나면 눈에 띄게(hot) 보여 준다
export function remaining(listing) {
  if (listing.status !== 'ON_SALE') return { text: statusLabels[listing.status] ?? listing.status, hot: false };
  const t = kstParts(listing.saleEndsAt);
  if (!t) return { text: '', hot: false };
  // 0시 정각 마감은 그 전날이 끝나는 시각이다
  const midnight = t.hour === 0 && t.minute === 0;
  const diff = dayNumber(t.ymd) - dayNumber(ymdFormat.format(new Date())) - (midnight ? 1 : 0);
  if (diff < 0) return { text: '마감', hot: false };
  if (diff === 0) return { text: midnight || t.hour >= 18 ? '오늘 밤 마감' : '오늘 마감', hot: true };
  if (diff === 1) return { text: '내일 마감', hot: false };
  return { text: `${diff}일 남음`, hot: false };
}

// 사진이 없을 때 쓰는 그림. 지역이나 상품명의 말로 고르고, 단서가 없으면 상품 유형으로 고른다
const sceneByType = { STAY: 'city', EXPERIENCE: 'surf', TICKET: 'gallery' };
export function sceneOfListing(listing) {
  const region = listing.regionName ?? Object.values(regions).find(name => listing.title?.includes(name));
  const tags = ['서핑', '야경', '바다'].filter(tag => listing.title?.includes(tag));
  return !region && !tags.length ? (sceneByType[listing.type] ?? 'city') : sceneOf(region, tags);
}
