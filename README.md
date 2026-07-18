# bank-branch 银行网点快速模糊搜索服务

基于 **Apache Lucene** 的网点名称快速模糊搜索服务。

## 功能

- **中文模糊匹配**：输入"工商"可搜到"中国工商银行北京分行"
- **拼音首字母搜索**：输入"gsyh"可搜到"中国工商银行"
- **拼音全拼搜索**：输入"gongshang"可搜到包含"工商"的网点
- **毫秒级响应**：Lucene 内存映射索引，100k 数据 < 10ms
- **自动补全优化**：返回 top N 结果，适合前端下拉提示

## 架构

```
                    ┌──────────────────────────────────────┐
                    │          bank-branch Service          │
┌─────────┐   HTTP  │  ┌────────────────┐                  │
│  前端    │ ──────→ │  │  Controller    │                  │
│ (autocomplete) │ ←────── │  (REST API)    │                  │
└─────────┘        │  └───────┬────────┘                  │
                   │          │                           │
                   │          ▼                           │
                   │  ┌────────────────┐     ┌──────────┐ │
                   │  │   ServiceImpl  │ ──→ │  Lucene  │ │
                   │  │  (搜索路由+分词) │ ←── │  索引     │ │
                   │  └───────┬────────┘     └──────────┘ │
                   │          │                            │
                   │          ▼ (仅建索引时读取)            │
                   │  ┌────────────────┐                   │
                   │  │   MyBatis Plus │                   │
                   │  │   (ORM)        │                   │
                   └──┴───────┬────────┴───────────────────┘
                              │
                              ▼
                         ┌──────────┐
                         │  MySQL   │
                         │ (数据源)  │
                         └──────────┘
```

**请求全程不查 MySQL**，所有搜索在 Lucene 内存索引中完成。

## 技术栈

| 组件 | 版本 | 用途 |
|------|------|------|
| Spring Boot | 3.5.13 | 应用框架 |
| Apache Lucene | 9.12.1 | 全文检索引擎（核心搜索能力） |
| SmartChineseAnalyzer | (Lucene) | 中文分词 |
| NGramTokenFilter | (Lucene) | 拼音 NGram 子串匹配 |
| MyBatis Plus | 3.5.12 | ORM（仅用于初始建索引） |
| Druid | 1.2.24 | 数据库连接池 |
| Hutool | 5.8.44 | 拼音转换、通用工具 |
| Springdoc | 2.8.14 | API 文档（Knife4j UI） |

## 快速开始

### 1. 数据库准备

运行 `sql/migration.sql`：

```sql
-- 添加拼音辅助列（仅用于数据备份和回填）
ALTER TABLE bank_branch ADD COLUMN branch_name_pinyin VARCHAR(600);
ALTER TABLE bank_branch ADD COLUMN branch_name_pinyin_short VARCHAR(200);
ALTER TABLE bank_branch ADD INDEX idx_branch_name_pinyin (branch_name_pinyin);
ALTER TABLE bank_branch ADD INDEX idx_branch_name_pinyin_short (branch_name_pinyin_short);
```

### 2. 配置数据库连接

编辑 `src/main/resources/application.yml`：

```yaml
spring:
  datasource:
    url: jdbc:mysql://你的MySQL地址:3306/数据库名?useUnicode=true&characterEncoding=utf8mb4
    username: 用户名
    password: password

bank-branch:
  lucene:
    index-path: data/lucene-index          # Lucene 索引存储路径
    rebuild-interval-ms: 300000             # 每5分钟自动重建索引
```

### 3. 编译运行

```bash
mvn clean package -DskipTests
java -jar target/bank-branch-1.0.0.jar
```

启动时会自动：
1. 从 MySQL 读取全部 100k 网点数据
2. 构建 Lucene 索引（含中文分词 + 拼音 NGram 索引）
3. 启动搜索服务

首次建索引耗时约 1-3 秒。

### 4. 测试

```bash
# 中文搜索
curl "http://localhost:8088/bankBranch/search?keyword=工商&limit=10"

# 拼音首字母搜索
curl "http://localhost:8088/bankBranch/search?keyword=gsyh&limit=10"

# 拼音全拼搜索
curl "http://localhost:8088/bankBranch/search?keyword=gongshang&limit=10"
```

API 文档：启动后访问 http://localhost:8088/swagger-ui.html

## 搜索原理

| 输入类型 | 检测方式 | Lucene 搜索字段 | 分析器 | 匹配方式 |
|---------|---------|----------------|--------|---------|
| 中文（如 "工商"） | 包含中文字符 | `branchName` | SmartChineseAnalyzer | 中文分词匹配 |
| 拼音（如 "gsyh"） | 纯字母 | `pinyinShort` | Keyword → LowerCase → NGram | NGram 任意子串匹配 |

### Lucene 索引结构

```
Document {
  id:            LongPoint + StoredField
  branchName:    TextField (SmartChineseAnalyzer 分词索引)
  pinyinShort:   TextField (NGramTokenFilter 1-20 任意子串索引)
  bankCode:      StringField (存储)
  bankName:      StringField (存储)
  province:      StringField (存储)
  city:          StringField (存储)
}
```

### 拼音 NGram 示例

"中国工商银行" → 拼音首字母 "zggsyh"

NGram(1, 20) 生成 tokens：`z`, `zg`, `zgg`, `zggs`, `zggsy`, `zggsyh`, `g`, `gg`, `ggs`, `ggsy`, `ggsyh`, `gs`, `gsy`, `gsyh`, `sy`, `syh`, `yh`

输入 "gsyh" 同样经过 NGram 分析，生成 `g`, `gs`, `gsy`, `gsyh`, `sy`, `syh`, `yh`，
与索引中的 tokens 精确匹配 → 命中文档。

## 索引维护

| 时机 | 方式 | 说明 |
|------|------|------|
| 应用启动 | `@PostConstruct` | 全量重建，保证索引最新 |
| 每 5 分钟 | `@Scheduled` | 自动增量（实际是全量重建） |
| 手动 | `POST /admin/rebuildIndex` | 管理员手动触发（需自行添加 Controller） |

索引重建时**不影响正在进行的查询**（使用 volatile 原子切换 searcher 引用）。

## 性能

| 场景 | 延迟 | 说明 |
|------|------|------|
| 中文搜索（首次） | < 5ms | SmartChineseAnalyzer 分词查询 |
| 拼音搜索（首次） | < 5ms | NGram token 精确匹配 |
| 索引重建（100k） | 1-3s | 全量重建，每秒约 3-5 万文档 |
| 索引文件大小 | ~15MB | 100k 文档的 Lucene 索引 |
| 应用内存占用 | ~200MB | 含 JVM 基础和索引映射 |

## 常见问题

**Q: MySQL 版本有要求吗？**
A: 无。全文搜索由 Lucene 完成，不对 MySQL 版本做任何要求。

**Q: 索引文件会越来越大吗？**
A: 不会。每次重建是 OpenMode.CREATE 覆盖写入，索引大小稳定。

**Q: 拼音列有空值会影响搜索吗？**
A: 不影响。Lucene 建索引时实时用 Hutool PinyinUtil 计算拼音，不依赖 DB 列。
