<script setup>
import CourseIcon from './CourseIcon.vue';
import AdminPendingCounts from './AdminPendingCounts.vue';
import './AdminWorkspace.css';
import logo from './assets/tripit-logo.png';

defineProps({ currentHash: String, signedInAs: String, nickname: String, checkingSession: Boolean, loggingOut: Boolean, canManage: Boolean, version: Number });
defineEmits(['logout']);
const sections = [
  { path: '#/admin/purchase-issues', label: '거래 문제 관리', icon: 'shield' },
  { path: '#/admin/products', label: '매물 관리', icon: 'ticket' },
  { path: '#/admin/members', label: '회원 관리', icon: 'people' },
];
</script>

<template>
  <div class="admin-app">
    <header class="admin-topbar">
      <a href="#/admin/purchase-issues" aria-label="Trip:It 운영자 센터"><img :src="logo" alt="Trip:It" width="132" /></a>
      <span class="admin-operator-badge">운영자 센터</span>
      <div v-if="canManage" class="admin-account"><span>{{ nickname || signedInAs }}<small>운영자</small></span><button type="button" :disabled="loggingOut" @click="$emit('logout')"><CourseIcon name="exit" :size="17" />{{ loggingOut ? '로그아웃 중…' : '로그아웃' }}</button></div>
    </header>
    <div class="admin-center">
    <div class="admin-layout">
      <aside class="admin-sidebar" aria-label="운영자 센터">
        <div class="admin-identity"><span><CourseIcon name="shield" :size="23" /></span><div><b>운영자 센터</b><small>Trip:It Management</small></div></div>
        <nav aria-label="운영자 메뉴">
          <a v-for="section in sections" :key="section.path" :href="section.path"
             :aria-current="currentHash.split('?')[0] === section.path ? 'page' : undefined">
            <CourseIcon :name="section.icon" :size="20" />{{ section.label }}
            <CourseIcon name="chevronRight" :size="16" />
          </a>
        </nav>
        <p class="admin-sidebar-note">안전한 거래를 위한<br>신고와 이용 현황을 확인하세요.</p>
      </aside>
      <div class="admin-content">
        <div class="admin-breadcrumb">운영자 센터 <span>/ {{ sections.find(section => currentHash.split('?')[0] === section.path)?.label }}</span></div>
        <p v-if="checkingSession" class="admin-access" role="status">운영자 권한을 확인하고 있어요.</p>
        <section v-else-if="!signedInAs || !canManage" class="admin-access">
          <h1>운영자 권한이 필요해요</h1>
          <p>운영자 계정으로 로그인한 후 이용해 주세요.</p>
          <a v-if="!signedInAs" href="#/login">로그인하기</a>
          <a v-else href="#/">서비스로 돌아가기</a>
        </section>
        <template v-else>
          <AdminPendingCounts :key="signedInAs" :version="version" />
          <slot />
        </template>
      </div>
    </div>
  </div>
  </div>
</template>
