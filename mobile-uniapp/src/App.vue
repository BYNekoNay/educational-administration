<script>
export default {}
</script>

<style>
@import './styles/tokens.css';
@import './styles/icons.css';
@import './styles/content.css';

/* 全局基础 — 艺术培训风格 */
page {
  background-color: #FAF8F5;
  font-family: -apple-system, BlinkMacSystemFont, 'PingFang SC',
    'Noto Sans SC', 'Helvetica Neue', 'Microsoft YaHei', sans-serif;
  font-size: 28rpx;
  color: #4D4139;
  line-height: 1.5;
  -webkit-font-smoothing: antialiased;
}

/* 安全区底部 */
.safe-area-bottom {
  padding-bottom: env(safe-area-inset-bottom);
}

/* 主要操作按钮统一热区：不小于 88rpx（仅主按钮类，不影响小图标/文字链） */
.btn-primary,
.btn-default,
.btn-warn,
.btn-secondary,
.btn-approve,
.btn-reject {
  min-height: 88rpx;
  box-sizing: border-box;
}
</style>
