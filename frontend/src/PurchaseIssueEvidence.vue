<script setup>
import { onMounted, onUnmounted, ref } from 'vue';

const props = defineProps({ url: { type: String, required: true } });
const images = ref([]);
const status = ref('loading');
const request = new AbortController();

async function loadImages() {
  status.value = 'loading';
  try {
    const response = await fetch(props.url, { cache: 'no-store', signal: request.signal });
    if (!response.ok) throw new Error('Evidence request failed');
    images.value = await response.json();
    status.value = 'ready';
  } catch {
    if (!request.signal.aborted) status.value = 'error';
  }
}

onMounted(loadImages);
onUnmounted(() => request.abort());
</script>

<template>
  <section class="issue-evidence-gallery" aria-label="구매자 증빙 이미지">
    <p v-if="status === 'loading'" role="status">증빙 이미지를 불러오는 중이에요.</p>
    <div v-else-if="status === 'error'">
      <p role="alert">증빙 이미지를 불러오지 못했어요.</p>
      <button type="button" @click="loadImages">다시 시도</button>
    </div>
    <p v-else-if="!images.length">첨부된 증빙 이미지가 없어요.</p>
    <ul v-else>
      <li v-for="(image, index) in images" :key="image.id">
        <a :href="`${url}/${image.id}`" target="_blank" rel="noopener"
           :aria-label="`증빙 이미지 ${index + 1} 원본 보기 (새 탭)`">
          <img v-if="!image.failed" :src="`${url}/${image.id}`" :alt="`증빙 이미지 ${index + 1}`"
               loading="lazy" @error="image.failed = true">
          <span v-else>증빙 {{ index + 1 }} 원본 보기</span>
        </a>
      </li>
    </ul>
  </section>
</template>

<style scoped>
.issue-evidence-gallery p { margin: 0 0 8px; }
.issue-evidence-gallery ul {
  display: grid;
  grid-template-columns: repeat(auto-fill, minmax(min(100%, 120px), 1fr));
  gap: 8px;
  max-width: 680px;
  padding: 0;
  margin: 0;
  list-style: none;
}
.issue-evidence-gallery a {
  display: grid;
  place-items: center;
  min-height: 96px;
  border: 1px solid #e7dbd0;
  border-radius: 8px;
  background: #fff;
}
.issue-evidence-gallery img { display: block; width: 100%; height: 120px; object-fit: contain; }
</style>
