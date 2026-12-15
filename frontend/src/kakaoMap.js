// 카카오 지도 JavaScript SDK. 키는 frontend/.env.local의 VITE_KAKAO_MAP_KEY에 넣는다 (git에 올리지 않음).
export const kakaoMapKey = import.meta.env.VITE_KAKAO_MAP_KEY ?? '';

let loading = null;

export function loadKakaoMaps() {
  if (!kakaoMapKey) return Promise.reject(new Error('Kakao map key is missing'));
  loading ??= new Promise((resolve, reject) => {
    const script = document.createElement('script');
    script.src = `https://dapi.kakao.com/v2/maps/sdk.js?appkey=${encodeURIComponent(kakaoMapKey)}&autoload=false`;
    script.onload = () => window.kakao?.maps ? window.kakao.maps.load(() => resolve(window.kakao)) : reject(new Error('Kakao map failed'));
    script.onerror = () => reject(new Error('Kakao map failed'));
    document.head.append(script);
  }).catch(error => {
    loading = null;
    throw error;
  });
  return loading;
}

// 일차별 색. 지도의 동선과 일정의 번호를 같은 색으로 맞춘다.
const dayColors = ['#c2410c', '#2563a8', '#2f8552', '#7c4dbb', '#b7791f'];
export function dayColor(dayIndex) {
  return dayColors[dayIndex % dayColors.length];
}

// 코스 전체에서 몇 번째 장소인지 (1부터). 지도 마커 번호와 같다.
export function stopNo(days, dayIndex, index) {
  return days.slice(0, dayIndex).reduce((sum, day) => sum + day.entries.length, 0) + index + 1;
}
