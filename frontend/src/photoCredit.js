// 한국관광공사 TourAPI 사진은 공공누리 제1유형이라 출처를 함께 보여준다.
// 시연 매물에는 매물 자체가 아니라 근처 장소 사진을 넣었다.
export const tourPhotoCredit = '사진: 한국관광공사';

export function isTourPhoto(url) {
  return /^https?:\/\/tong\.visitkorea\.or\.kr\//.test(url ?? '');
}
