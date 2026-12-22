<script setup>
import { nextTick, reactive, ref, watch } from 'vue';
import { confirmState, settleConfirm } from './confirmDialog.js';
import CourseIcon from './CourseIcon.vue';
import './ToastDialog.css';

const failed = reactive(new Set());
const confirmButton = ref();
const iconNames = { close: 'close', check: 'check', minus: 'minus', info: 'info' };
const won = new Intl.NumberFormat('ko-KR');

watch(() => confirmState.open, async open => {
  if (open) { await nextTick(); confirmButton.value?.focus(); }
});
</script>

<template>
  <div v-if="confirmState.open" class="td-backdrop" @click.self="settleConfirm(false)" @keydown.esc="settleConfirm(false)">
    <section class="td-dialog" role="dialog" aria-modal="true" aria-labelledby="td-title">
      <span class="td-icon" :class="`td-icon-${confirmState.options.icon}`" aria-hidden="true"><CourseIcon :name="iconNames[confirmState.options.icon] ?? 'info'" :size="30" /></span>
      <h2 id="td-title">{{ confirmState.options.title }}</h2>
      <p v-if="confirmState.options.message" class="td-message">{{ confirmState.options.message }}</p>
      <div v-if="confirmState.options.product" class="td-product">
        <img v-if="confirmState.options.product.thumbnailUrl && !failed.has(confirmState.options.product.thumbnailUrl)"
             :src="confirmState.options.product.thumbnailUrl" alt="" @error="failed.add(confirmState.options.product.thumbnailUrl)">
        <span>
          <b>{{ confirmState.options.product.title }}</b>
          <small v-if="confirmState.options.product.price != null">{{ won.format(confirmState.options.product.price) }}원</small>
        </span>
      </div>
      <div class="td-actions">
        <button type="button" class="td-btn td-btn-outline" @click="settleConfirm(false)">취소</button>
        <button ref="confirmButton" type="button" class="td-btn" :class="confirmState.options.tone === 'dark' ? 'td-btn-dark' : 'td-btn-primary'"
                @click="settleConfirm(true)">{{ confirmState.options.confirmLabel }}</button>
      </div>
    </section>
  </div>
</template>
