<script setup>
import { computed, onMounted, onUnmounted, ref } from 'vue';
import ListingHome from './ListingHome.vue';
import SellListing from './SellListing.vue';
import PostBoard from './PostBoard.vue';
import MemberSignup from './MemberSignup.vue';
import MemberLogin from './MemberLogin.vue';
import MySales from './MySales.vue';
import MyListingDetail from './MyListingDetail.vue';
import MemberProfile from './MemberProfile.vue';
import MemberWithdrawal from './MemberWithdrawal.vue';
import MemberPasswordChange from './MemberPasswordChange.vue';
import { sessionPost } from './security.js';
import './App.css';

const sellHash = '#/sell';
const boardHash = '#/posts';
const signupHash = '#/signup';
const loginHash = '#/login';
const salesHash = '#/my/sales';
const profileHash = '#/my/profile';
const passwordHash = '#/my/profile/password';
const withdrawalHash = '#/my/profile/withdrawal';
const accountNotice = ref('');
let accountNoticeTimeout;

function showAccountNotice(message, destination) {
  window.location.hash = destination;
  window.scrollTo(0, 0);
  accountNotice.value = message;
  clearTimeout(accountNoticeTimeout);
  accountNoticeTimeout = setTimeout(() => { accountNotice.value = ''; }, 4500);
}

function passwordChanged() {
  showAccountNotice('비밀번호를 변경했어요.', profileHash);
}

function accountWithdrawn() {
  sessionRequest?.abort();
  signedInAs.value = '';
  nickname.value = '';
  authFeedback.value = '';
  showAccountNotice('회원탈퇴가 완료됐어요.', '#/');
}
const signedInAs = ref('');
const nickname = ref('');
const loggingOut = ref(false);
const authFeedback = ref('');
const checkingSession = ref(true);
let sessionRequest;

async function loadSession() {
  sessionRequest?.abort();
  const controller = new AbortController();
  sessionRequest = controller;

  try {
    const response = await fetch('/api/me', { cache: 'no-store', signal: controller.signal });
    if (controller.signal.aborted) return;
    if (response.status === 401) {
      signedInAs.value = '';
      nickname.value = '';
      return;
    }
    if (!response.ok) throw new Error('Session lookup failed');

    const member = await response.json();
    if (typeof member.loginId !== 'string' || !member.loginId) {
      throw new Error('Missing login ID');
    }
    if (!controller.signal.aborted) {
      signedInAs.value = member.loginId;
      nickname.value = member.nickname ?? '';
    }
  } catch {
    if (!controller.signal.aborted) {
      authFeedback.value = '로그인 상태를 확인하지 못했어요.';
    }
  } finally {
    if (sessionRequest === controller) {
      checkingSession.value = false;
      sessionRequest = undefined;
    }
  }
}

function signedIn(loginId) {
  signedInAs.value = loginId;
  nickname.value = '';
  authFeedback.value = '';
  window.location.hash = '#/';
  void loadSession();
}

async function logout() {
  if (loggingOut.value) return;
  loggingOut.value = true;
  authFeedback.value = '';
  try {
    const response = await sessionPost('/api/logout');
    if (response.status !== 204) throw new Error('Logout failed');
    sessionRequest?.abort();
    signedInAs.value = '';
    nickname.value = '';
    window.location.hash = loginHash;
  } catch {
    authFeedback.value = '로그아웃하지 못했어요. 다시 시도해 주세요.';
  } finally {
    loggingOut.value = false;
  }
}
const currentHash = ref(window.location.hash);
const detailId = computed(() => currentHash.value.match(/^#\/my\/sales\/([1-9][0-9]*)$/)?.[1]);
const salesPage = computed(() => currentHash.value === salesHash || Boolean(detailId.value));

function syncLocation() {
  currentHash.value = window.location.hash;
}

onMounted(() => {
  window.addEventListener('hashchange', syncLocation);
  void loadSession();
});
onUnmounted(() => {
  window.removeEventListener('hashchange', syncLocation);
  clearTimeout(accountNoticeTimeout);
  sessionRequest?.abort();
});
</script>

<template>
  <header class="site-header">
    <div class="container header-row">
      <a href="#/" class="brand">Trip<span>:</span>It</a>
      <nav aria-label="주 메뉴">
        <a href="#/" :aria-current="currentHash === '' || currentHash === '#/' ? 'page' : undefined">양도 상품</a>
        <a href="#/sell" :aria-current="currentHash === sellHash ? 'page' : undefined">판매하기</a>
      </nav>
      <div class="header-account">
        <template v-if="signedInAs">
          <a :href="salesHash" :aria-current="salesPage || currentHash === profileHash || currentHash === passwordHash || currentHash === withdrawalHash ? 'page' : undefined">마이페이지</a>
          <button type="button" :disabled="loggingOut" @click="logout">로그아웃</button>
        </template>
        <a v-else-if="!checkingSession" href="#/login" :aria-current="currentHash === loginHash ? 'page' : undefined">로그인</a>
      </div>
    </div>
  </header>
  <div v-if="accountNotice" class="profile-toast" role="status">{{ accountNotice }}</div>
  <p v-if="authFeedback" class="container signup-error" role="alert">{{ authFeedback }}</p>
  <SellListing v-if="currentHash === sellHash" />
  <PostBoard v-else-if="currentHash === boardHash" />
  <MemberSignup v-else-if="currentHash === signupHash" />
  <MemberLogin v-else-if="currentHash === loginHash" @signed-in="signedIn" />
  <main v-else-if="salesPage || currentHash === profileHash || currentHash === passwordHash || currentHash === withdrawalHash" class="container account-page">
    <h1>마이페이지</h1>
    <p v-if="checkingSession" role="status">로그인 상태를 확인 중이에요.</p>
    <section v-else-if="!signedInAs" class="message">
      <p>판매 내역을 보려면 로그인해 주세요.</p>
      <a :href="loginHash">로그인</a>
    </section>
    <template v-else>
      <nav class="account-tabs" aria-label="마이페이지 메뉴">
        <a :href="salesHash" :aria-current="salesPage ? 'page' : undefined">내 판매 내역</a>
        <a :href="profileHash" :aria-current="currentHash === profileHash || currentHash === passwordHash || currentHash === withdrawalHash ? 'page' : undefined">내 정보</a>
      </nav>
      <MyListingDetail v-if="detailId" :key="detailId" :listing-id="detailId" />
      <MySales v-else-if="currentHash === salesHash" />
      <MemberPasswordChange v-else-if="currentHash === passwordHash" @changed="passwordChanged" />
      <MemberWithdrawal v-else-if="currentHash === withdrawalHash" @withdrawn="accountWithdrawn" />
      <MemberProfile v-else :key="signedInAs" :login-id="signedInAs" :nickname="nickname"
                     @updated="nickname = $event" />
    </template>
  </main>
  <ListingHome v-else />
</template>
