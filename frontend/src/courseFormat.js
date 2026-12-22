// 코스 화면 세 곳(추천, 저장한 코스, 코스 알림)이 같이 쓰는 표시용 함수
import { paces, productTypes, regions, travelStyles, tripLength } from './courseOptions.js';

export const won = new Intl.NumberFormat('ko-KR');
const WEEK = '일월화수목금토';

function partsOf(date) {
  const [y, m, d] = date.slice(0, 10).split('-').map(Number);
  return { m, d, wd: WEEK[new Date(Date.UTC(y, m - 1, d)).getUTCDay()] };
}

// "12월 25일 ~ 26일", withDay면 "12월 25일(금) ~ 26일(토)". 달이 바뀌면 끝 날짜에도 달을 쓴다
export function dateRange(start, end, withDay = false) {
  const a = partsOf(start);
  const text = (x, month) => `${month ? `${x.m}월 ` : ''}${x.d}일${withDay ? `(${x.wd})` : ''}`;
  if (!end || start.slice(0, 10) === end.slice(0, 10)) return text(a, true);
  const b = partsOf(end);
  return `${text(a, true)} ~ ${text(b, a.m !== b.m)}`;
}

// "12월 25일 금요일"
export function longDay(date) {
  const { m, d, wd } = partsOf(date);
  return `${m}월 ${d}일 ${wd}요일`;
}

export function nightsBetween(start, end) {
  return Math.round((Date.parse(end) - Date.parse(start)) / 86400000);
}

// 한국 시간 오늘
export const todayKst = () => new Intl.DateTimeFormat('sv-SE', { timeZone: 'Asia/Seoul' }).format(new Date());

// 출발까지 남은 날 "D-3", 당일은 "D-day", 지났으면 "지난 여행"
export function dDay(start) {
  const days = nightsBetween(todayKst(), start);
  return days > 0 ? `D-${days}` : days === 0 ? 'D-day' : '지난 여행';
}

// 받침이 있으면 "과/을", 없으면 "와/를"
function hasBatchim(word) {
  const code = word.charCodeAt(word.length - 1) - 0xac00;
  return code >= 0 && code <= 11171 && code % 28 !== 0;
}
export const andJosa = word => (hasBatchim(word) ? '과' : '와');
export const objJosa = word => (hasBatchim(word) ? '을' : '를');
export const subjJosa = word => (hasBatchim(word) ? '이' : '가');
export function joinAnd(words) {
  return words.reduce((text, word, index) => index === 0 ? word : `${text}${andJosa(words[index - 1])} ${word}`, '');
}

// 그림 장면. 태그를 먼저 보고, 없으면 지역으로 고른다
export function sceneOf(region, tags = []) {
  if (tags.includes('서핑')) return 'surf';
  if (region === 'BUSAN' || region === '부산') return 'bridge';
  if (region === 'GANGNEUNG' || region === '강릉') return 'beach';
  if (region === 'JEJU' || region === '제주') return 'mountain';
  if (tags.includes('야경')) return 'city';
  if (tags.includes('바다')) return 'beach';
  if (tags.some(tag => ['산', '힐링', '캠핑', '온천'].includes(tag))) return 'forest';
  return 'city';
}

// 추천 요청 조건(코스 알림 조건과 같은 모양)을 짧은 칩 목록으로. icon은 CourseIcon 이름이다
export function conditionChips(c, { picksDates } = {}) {
  const chips = [];
  chips.push({ icon: 'pin', text: regions[c.region] ?? '어디든', key: 'region' });
  const { startDate, endDate, nights, flexibleDays } = c;
  if (startDate || endDate) {
    const range = startDate && endDate ? dateRange(startDate, endDate) : startDate ? `${dateRange(startDate)} 출발` : `${dateRange(endDate)} 도착`;
    chips.push({ icon: 'calendar', text: flexibleDays ? `${range} (앞뒤 ${flexibleDays}일)` : range, key: 'dates' });
  } else if (nights !== '' && nights != null && !picksDates) {
    chips.push({ icon: 'calendar', text: tripLength(Number(nights)), key: 'dates' });
  }
  if (c.people) chips.push({ icon: 'people', text: `${c.people}명`, key: 'people' });
  if (c.budget) chips.push({ icon: 'wallet', text: c.budget % 10000 === 0 ? `${c.budget / 10000}만 원 이하` : `${won.format(c.budget)}원 이하`, key: 'budget' });
  const taste = [...(c.preferences ?? []), ...(c.avoid ?? []).map(tag => `${tag} 빼고`)];
  if (taste.length) chips.push({ icon: 'sparkle', text: taste.join(', '), key: 'taste' });
  const extra = [
    ...(c.productTypes ?? []).map(type => productTypes[type]),
    ...(c.requiredActivities ?? []).map(name => `${name} 꼭`),
    travelStyles[c.travelStyle] ? `${travelStyles[c.travelStyle]} 여행` : '',
    paces[c.pace] ?? '',
  ].filter(Boolean);
  if (extra.length) chips.push({ icon: 'flag', text: extra.join(', '), key: 'extra' });
  if (c.stayPolicy) chips.push({ icon: 'bed', text: '매일 숙소', key: 'stay' });
  return chips;
}
