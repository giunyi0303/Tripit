<script setup>
import { onMounted, onUnmounted, ref } from 'vue';

const posts = ref([]);
const status = ref('loading');
const dateFormatter = new Intl.DateTimeFormat('ko-KR', {
  dateStyle: 'medium',
  timeZone: 'Asia/Seoul',
});
let request;

function formatDate(value) {
  const date = new Date(value ?? '');
  return Number.isNaN(date.getTime()) ? '—' : dateFormatter.format(date);
}

async function loadPosts() {
  request?.abort();
  const controller = new AbortController();
  request = controller;
  status.value = 'loading';

  try {
    const response = await fetch('/api/posts', { signal: controller.signal });
    if (!response.ok) throw new Error('Post request failed');

    const data = await response.json();
    const items = Array.isArray(data) ? data : data?.items;
    if (!Array.isArray(items)) throw new Error('Expected a post array');

    if (!controller.signal.aborted) {
      posts.value = items;
      status.value = 'ready';
    }
  } catch {
    if (!controller.signal.aborted) status.value = 'error';
  }
}

onMounted(loadPosts);
onUnmounted(() => request?.abort());
</script>

<template>
  <main class="container board">
    <section class="intro">
      <h1>양도 구해요</h1>
      <p>찾고 있는 숙박권과 체험권을 확인해 보세요.</p>
    </section>

    <section aria-labelledby="board-heading">
      <h2 id="board-heading">최근 양도 요청</h2>
      <p v-if="status === 'loading'" class="message" role="status">게시글을 불러오는 중이에요.</p>
      <div v-else-if="status === 'error'" class="message" role="alert">
        <p>게시글을 불러오지 못했어요.</p>
        <button type="button" @click="loadPosts">다시 시도</button>
      </div>
      <p v-else-if="posts.length === 0" class="message">등록된 양도 요청이 없어요.</p>
      <div v-else class="board-table">
        <table aria-labelledby="board-heading">
          <thead>
            <tr>
              <th scope="col">제목</th>
              <th scope="col">작성자</th>
              <th scope="col">작성일</th>
            </tr>
          </thead>
          <tbody>
            <tr v-for="post in posts" :key="post.id">
              <th scope="row">{{ post.title }}</th>
              <td>{{ post.authorName }}</td>
              <td><time :datetime="post.createdAt">{{ formatDate(post.createdAt) }}</time></td>
            </tr>
          </tbody>
        </table>
      </div>
    </section>
  </main>
</template>
