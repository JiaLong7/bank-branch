-- ============================================================
-- bank_branch 表优化：拼音辅助列（为 Lucene 索引提供拼音数据）
-- ============================================================

-- 添加拼音辅助列（应用启动时 Lucene 会实时计算拼音，此列仅用于备份/回填）
ALTER TABLE bank_branch
  ADD COLUMN branch_name_pinyin VARCHAR(600) COMMENT '网点名称全拼（如: zhong guo gong shang yin hang）',
  ADD COLUMN branch_name_pinyin_short VARCHAR(200) COMMENT '网点名称拼音首字母（如: zggsyh）';

-- 添加索引（加速回填时的查询）
ALTER TABLE bank_branch
  ADD INDEX idx_branch_name_pinyin (branch_name_pinyin),
  ADD INDEX idx_branch_name_pinyin_short (branch_name_pinyin_short);

-- ============================================================
-- 拼音回填：应用启动时自动执行（BankBranchServiceImpl.backfillPinyinIfNeeded）
-- ============================================================
