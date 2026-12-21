<script setup>
// 코스가 3개보다 적게 나왔을 때 조건 하나를 바꾸면 코스가 더 나오는 대안. 고르면 그 조건으로 다시 찾는다.
defineProps({ tradeOffs: { type: Object, required: true } });
const emit = defineEmits(['apply']);
const won = new Intl.NumberFormat('ko-KR');
</script>

<template>
  <div class="course-tradeoffs">
    <p class="course-tradeoffs-title">
      {{ tradeOffs.currentCourses ? `지금 조건으로는 코스가 ${tradeOffs.currentCourses}개예요.` : '지금 조건 그대로는 코스가 없어요.' }}
      하나만 바꾸면 더 있어요.
    </p>
    <ul>
      <li v-for="option in tradeOffs.suggestions" :key="option.kind">
        <button type="button" @click="emit('apply', option)">
          <strong>{{ option.label }}</strong>
          <span>코스 {{ option.courseCount }}개 · 최저 {{ won.format(option.lowestPrice) }}원</span>
        </button>
      </li>
    </ul>
  </div>
</template>
