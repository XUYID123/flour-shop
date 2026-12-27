<template>
  <router-view />
</template>

<style>
html,
body,
#app {
  margin: 0;
  padding: 0;
  min-height: 100vh;
  font-family: -apple-system, BlinkMacSystemFont, 'PingFang SC', 'Microsoft YaHei', sans-serif;
}

@media print {
  .no-print {
    display: none !important;
  }
  .el-main {
    padding: 0 !important;
    background: #fff !important;
  }
}
</style>
