<script setup>
import kakaoLogin from './assets/kakao-login.svg';

defineProps({ disabled: Boolean });
</script>

<template>
  <div class="kakao-signin">
    <div class="kakao-divider"><span>또는</span></div>
    <a class="kakao-login" :href="disabled ? undefined : '/oauth2/authorization/kakao'"
       :aria-disabled="disabled || undefined" :tabindex="disabled ? -1 : undefined" aria-label="카카오 로그인">
      <img :src="kakaoLogin" alt="카카오 로그인" width="224" height="46" />
    </a>
  </div>
</template>

<style scoped>
.kakao-signin { margin-top: 24px; }
.kakao-divider { display: flex; align-items: center; gap: 12px; margin-bottom: 18px; color: #8b9199; font-size: 12px; }
.kakao-divider::before, .kakao-divider::after { content: ''; height: 1px; flex: 1; background: #eee6df; }
.kakao-login { display: flex; align-items: center; justify-content: center; width: 100%; height: 54px; padding: 0 12px; background: #fee500; border-radius: 14px; text-decoration: none; }
.kakao-login img { display: block; width: 260px; max-width: 100%; max-height: 100%; height: auto; object-fit: contain; }
.kakao-login:focus-visible { outline: 2px solid #19283a; outline-offset: 3px; }
.kakao-login[aria-disabled="true"] { opacity: .5; pointer-events: none; }
</style>
