<script setup>
import { onMounted, onUnmounted, ref, watch } from 'vue';
import { dayColor, kakaoMapKey, loadKakaoMaps, stopNo } from './kakaoMap.js';

// 일차별 일정 [{ dayNo, entries: [{ lat, lng, title, filler }] }]
// focusDay: 그날(dayNo)만 그린다. 번호와 색은 전체 일정 기준 그대로다. 비우면 모든 날을 그린다
const props = defineProps({ days: { type: Array, required: true }, focusDay: { type: Number, default: null } });

const container = ref();
const status = ref(kakaoMapKey ? 'loading' : 'no-key');
let kakao = null;
let map = null;
let layers = [];

function pin(entry, number, color) {
  const element = document.createElement('span');
  element.className = `course-pin${entry.filler ? ' course-pin-place' : ''}`;
  element.style.setProperty('--pin', color);
  element.textContent = String(number);
  element.title = entry.title;
  return element;
}

function draw() {
  if (!map) return;
  layers.forEach(layer => layer.setMap(null));
  layers = [];
  const bounds = new kakao.maps.LatLngBounds();
  let points = 0;
  props.days.forEach((day, dayIndex) => {
    if (props.focusDay != null && day.dayNo !== props.focusDay) return;
    const color = dayColor(dayIndex);
    const path = [];
    day.entries.forEach((entry, index) => {
      if (entry.lat == null || entry.lng == null) return;
      const position = new kakao.maps.LatLng(entry.lat, entry.lng);
      path.push(position);
      bounds.extend(position);
      points += 1;
      layers.push(new kakao.maps.CustomOverlay({
        map, position, content: pin(entry, stopNo(props.days, dayIndex, index), color), zIndex: entry.filler ? 1 : 2,
      }));
    });
    if (path.length > 1) {
      layers.push(new kakao.maps.Polyline({
        map, path, strokeWeight: 4, strokeColor: color, strokeOpacity: 0.8, strokeStyle: 'solid',
      }));
    }
  });
  map.relayout();
  if (points > 1) map.setBounds(bounds, 40, 40, 40, 40);
  else if (points === 1) map.setCenter(bounds.getSouthWest());
}

onMounted(async () => {
  if (!kakaoMapKey) return;
  try {
    kakao = await loadKakaoMaps();
    if (!container.value) return;
    map = new kakao.maps.Map(container.value, { center: new kakao.maps.LatLng(37.5665, 126.978), level: 7, scrollwheel: false });
    map.addControl(new kakao.maps.ZoomControl(), kakao.maps.ControlPosition.RIGHT);
    status.value = 'ready';
    draw();
  } catch {
    status.value = 'error';
  }
});

// 매물을 바꾸면 마커와 동선을 다시 그린다.
watch(() => props.days, draw, { deep: true });
watch(() => props.focusDay, draw);

onUnmounted(() => {
  layers.forEach(layer => layer.setMap(null));
  map = null;
});
</script>

<template>
  <div class="course-map">
    <div v-show="status === 'ready' || status === 'loading'" ref="container" class="course-map-canvas" role="img" aria-label="코스 지도"></div>
    <p v-if="status === 'no-key'" class="course-map-message">지도를 보려면 카카오 지도 키가 필요해요.</p>
    <p v-else-if="status === 'error'" class="course-map-message">지도를 불러오지 못했어요.</p>
    <ul v-if="status === 'ready'" class="course-map-legend">
      <li><span class="course-pin"></span>양도 매물</li>
      <li><span class="course-pin course-pin-place"></span>들러 볼 곳</li>
      <li v-for="(day, dayIndex) in days.length > 1 ? days : []" :key="day.dayNo"><i :style="{ background: dayColor(dayIndex) }"></i>{{ day.dayNo }}일차</li>
    </ul>
  </div>
</template>
