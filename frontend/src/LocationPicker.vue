<script setup>
import { ref } from 'vue';

// 고른 장소. 고르지 않았으면 null
const location = defineModel({ default: null });
const query = ref('');
const results = ref([]);
const searching = ref(false);
const message = ref('');

async function search() {
  if (searching.value || !query.value.trim()) return;
  searching.value = true;
  message.value = '';
  results.value = [];
  try {
    const response = await fetch(`/api/locations?${new URLSearchParams({ query: query.value.trim() })}`);
    if (!response.ok) throw new Error('Location search failed');
    results.value = await response.json();
    if (!results.value.length) message.value = '찾은 장소가 없어요. 다른 이름이나 주소로 찾아보세요.';
  } catch {
    message.value = '장소를 검색하지 못했어요. 장소 없이도 등록할 수 있어요.';
  } finally {
    searching.value = false;
  }
}

function choose(place) {
  location.value = place;
  results.value = [];
  query.value = '';
}
</script>

<template>
  <div class="location-picker">
    <p v-if="location" role="status">
      <b>{{ location.name }}</b> {{ location.address }}
      <button type="button" class="location-option" @click="location = null">다시 선택</button>
    </p>
    <template v-else>
      <label>장소 이름이나 주소
        <input v-model="query" maxlength="100" placeholder="예: 강릉 세인트존스호텔" @keydown.enter.prevent="search">
      </label>
      <button type="button" class="location-option" :disabled="searching || !query.trim()" @click="search">{{ searching ? '찾는 중…' : '장소 찾기' }}</button>
      <ul v-if="results.length">
        <li v-for="place in results" :key="`${place.name}-${place.address}`">
          <button type="button" class="location-option" @click="choose(place)"><b>{{ place.name }}</b> {{ place.address }}</button>
        </li>
      </ul>
      <p v-if="message" role="status">{{ message }}</p>
    </template>
  </div>
</template>

<style scoped>
.location-picker { display: grid; gap: 8px; margin-top: 12px; }
.location-picker label { display: grid; gap: 6px; font-size: 14px; font-weight: 650; }
.location-picker input { width: 100%; box-sizing: border-box; padding: 10px; border: 1px solid #ccd5df; border-radius: 6px; font: inherit; }
.location-picker p { margin: 0; overflow-wrap: anywhere; }
.location-picker ul { display: grid; gap: 6px; margin: 0; padding: 0; list-style: none; }
.location-picker .location-option { width: auto; margin: 0; padding: 8px 12px; border: 1px solid #ba7a60; background: white; color: #a53f1a; text-align: left; justify-self: start; }
.location-picker li .location-option { width: 100%; }
</style>
