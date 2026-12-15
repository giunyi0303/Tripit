// 백엔드 data/regions.json, data/preference-tags.json과 같은 값이다.
export const regions = {
  GANGNEUNG: '강릉', BUSAN: '부산', JEJU: '제주', SEOUL: '서울', INCHEON: '인천', DAEJEON: '대전',
  DAEGU: '대구', GWANGJU: '광주', ULSAN: '울산', SEJONG: '세종', GYEONGGI: '경기', GANGWON: '강원',
  CHUNGBUK: '충북', CHUNGNAM: '충남', GYEONGBUK: '경북', GYEONGNAM: '경남', JEONBUK: '전북', JEONNAM: '전남',
};
export const preferenceTags = ['바다', '산', '맛집', '카페', '온천', '야경', '캠핑', '힐링', '역사', '쇼핑', '축제', '실내', '아이랑'];
// 백엔드 data/activities.json과 같은 값이다.
export const activities = ['서핑', '요트', '카약', '승마', '레일바이크', '트레킹', '케이블카', '테마파크', '아쿠아리움',
  '감귤 따기', '도자기', '쿠킹 클래스', '다도', '스냅 촬영', '미디어아트'];
export const productTypes = { STAY: '숙박권', EXPERIENCE: '체험권', TICKET: '이용권' };
// 먼저 보여줄 지역. 나머지는 더 보기로 펼친다.
export const mainRegions = ['GANGNEUNG', 'BUSAN', 'JEJU', 'SEOUL'];
export const budgets = [100000, 200000, 300000, 500000];
export const tripLengths = { 0: '당일', 1: '1박 2일', 2: '2박 3일', 3: '3박 4일' };
export function tripLength(nights) {
  return tripLengths[nights] ?? `${nights}박 ${nights + 1}일`;
}
export const fieldLabels = {
  startDate: '출발 날짜', endDate: '종료 날짜', nights: '여행 기간', people: '여행 인원', budget: '예산',
  region: '지역', productTypes: '상품 유형', preferences: '선호', flexibleDays: '날짜 조정',
  avoid: '빼고 싶은 것', pace: '일정', fixedFields: '바꾸면 안 되는 조건', requiredActivities: '꼭 할 것', stayPolicy: '숙소',
  travelStyle: '여행 스타일',
};
export const paces = { RELAXED: '여유롭게', PACKED: '알차게' };
export const travelStyles = { VALUE: '가성비', REST: '휴양', ACTIVE: '액티비티' };
export const fixableFields = { dates: '날짜', region: '지역', budget: '예산' };
// 두 조건에서 값이 다른 필드. 목록은 순서를 따지지 않는다.
export function changedFields(before, after) {
  const plain = value => Array.isArray(value) ? [...value].sort().join() : String(value ?? '');
  return Object.keys(fieldLabels).filter(field => plain(before[field]) !== plain(after[field]));
}
// 바로 앞 장소에서 걸리는 시간. 그날 첫 장소는 전날 밤 숙소에서 출발한다.
export function travelLabel(entry, firstOfDay) {
  const minutes = entry.travelMinutesFromPrev;
  if (minutes == null) return '';
  const from = firstOfDay ? '숙소에서 ' : '';
  if (minutes < 1) return `${from}차로 1분 이내`;
  return entry.travelMinutesEstimated ? `${from}차로 약 ${minutes}분 (추정)` : `${from}차로 ${minutes}분`;
}
export const relaxedLabels = {
  DATE_PLUS_MINUS_1: '날짜를 앞뒤 하루씩 넓혔어요',
  NEARBY_REGION: '가까운 지역을 포함했어요',
  BUDGET_PLUS_10: '예산을 10% 늘렸어요',
};
