package com.szyh.ic.bankbranch.service.impl;

import cn.hutool.extra.pinyin.PinyinUtil;
import com.baomidou.mybatisplus.extension.service.impl.ServiceImpl;
import com.szyh.ic.bankbranch.entity.BankBranch;
import com.szyh.ic.bankbranch.mapper.BankBranchMapper;
import com.szyh.ic.bankbranch.service.BankBranchService;
import com.szyh.ic.bankbranch.vo.BranchVO;
import jakarta.annotation.PostConstruct;
import jakarta.annotation.PreDestroy;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.apache.lucene.analysis.Analyzer;
import org.apache.lucene.analysis.TokenStream;
import org.apache.lucene.analysis.Tokenizer;
import org.apache.lucene.analysis.cn.smart.SmartChineseAnalyzer;
import org.apache.lucene.analysis.core.KeywordAnalyzer;
import org.apache.lucene.analysis.core.KeywordTokenizer;
import org.apache.lucene.analysis.core.LowerCaseFilter;
import org.apache.lucene.analysis.miscellaneous.PerFieldAnalyzerWrapper;
import org.apache.lucene.analysis.ngram.NGramTokenFilter;
import org.apache.lucene.document.*;
import org.apache.lucene.index.DirectoryReader;
import org.apache.lucene.index.IndexWriter;
import org.apache.lucene.index.IndexWriterConfig;
import org.apache.lucene.queryparser.classic.MultiFieldQueryParser;
import org.apache.lucene.queryparser.classic.QueryParser;
import org.apache.lucene.search.IndexSearcher;
import org.apache.lucene.search.Query;
import org.apache.lucene.search.ScoreDoc;
import org.apache.lucene.search.TopDocs;
import org.apache.lucene.store.Directory;
import org.apache.lucene.store.FSDirectory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.io.IOException;
import java.nio.file.Path;
import java.util.*;

@Slf4j
@Service
@RequiredArgsConstructor
public class BankBranchServiceImpl extends ServiceImpl<BankBranchMapper, BankBranch> implements BankBranchService {

    private static final String FIELD_ID = "id";
    private static final String FIELD_BRANCH_NAME = "branchName";
    private static final String FIELD_PINYIN_SHORT = "pinyinShort";
    private static final String FIELD_BANK_CODE = "bankCode";
    private static final String FIELD_BANK_NAME = "bankName";
    private static final String FIELD_PROVINCE = "province";
    private static final String FIELD_CITY = "city";

    private final BankBranchMapper bankBranchMapper;

    @Value("${bank-branch.lucene.index-path:data/lucene-index}")
    private String luceneIndexPath;

    // ============ Lucene 组件 ============

    /**
     * 持久打开的 IndexWriter（增删改时使用，避免频繁开关开销）
     */
    private IndexWriter writer;

    /**
     * 当前可用的 IndexSearcher（volatile 保证读线程可见性）
     */
    private volatile IndexSearcher currentSearcher;

    /**
     * 当前打开的 DirectoryReader
     */
    private DirectoryReader currentReader;

    /**
     * 统一的分析器（按字段委派）
     */
    private Analyzer analyzer;

    /**
     * 索引目录
     */
    private Directory directory;

    // ============================================================
    // 生命周期
    // ============================================================

    @PostConstruct
    public void init() throws IOException {
        Path indexPath = Path.of(luceneIndexPath);
        java.nio.file.Files.createDirectories(indexPath);
        this.directory = FSDirectory.open(indexPath);
        this.analyzer = createAnalyzer();

        // 以 APPEND 模式打开 Writer（后续全量重建会用 deleteAll 清空）
        IndexWriterConfig config = new IndexWriterConfig(analyzer);
        config.setOpenMode(IndexWriterConfig.OpenMode.CREATE_OR_APPEND);
        config.setRAMBufferSizeMB(256.0);
        this.writer = new IndexWriter(directory, config);

        // 首次全量建索引
        rebuildIndex();
        log.info("银行网点 Lucene 搜索服务启动完成，索引路径: {}", luceneIndexPath);
    }

    @PreDestroy
    public void destroy() {
        List<AutoCloseable> resources = List.of(
                currentReader, writer, analyzer, directory
        );
        for (AutoCloseable r : resources) {
            if (r != null) {
                try {
                    r.close();
                } catch (Exception e) {
                    log.warn("关闭 Lucene 资源异常", e);
                }
            }
        }
        log.info("Lucene 资源已释放");
    }

    // ============================================================
    // 索引全量重建（启动 + 定时 + 手动）
    // ============================================================

    @Scheduled(fixedDelayString = "${bank-branch.lucene.rebuild-interval-ms:300000}")
    @Transactional(readOnly = true)
    public void rebuildIndex() {
        long start = System.currentTimeMillis();
        log.info("开始全量重建 Lucene 索引...");

        try {
            List<BankBranch> allBranches = bankBranchMapper.selectList(null);
            if (allBranches == null || allBranches.isEmpty()) {
                log.warn("数据库无数据，跳过索引重建");
                return;
            }

            // 清空旧索引 + 写入全部数据
            synchronized (this) {
                writer.deleteAll();
                for (BankBranch branch : allBranches) {
                    writer.addDocument(toLuceneDocument(branch));
                }
                writer.commit();
                refreshSearcher();
            }

            long elapsed = System.currentTimeMillis() - start;
            log.info("全量重建完成，{} 条记录，耗时 {}ms", allBranches.size(), elapsed);

        } catch (Exception e) {
            log.error("全量重建失败", e);
        }
        try {
            backfillPinyinIfNeeded();
        } catch (Exception e) {
            log.error("回填拼音失败", e);
        }
    }

    // ============================================================
    // 搜索
    // ============================================================

    @Override
    public List<BranchVO> search(String keyword, int limit) {
        if (keyword == null || (keyword = keyword.trim()).isEmpty()) {
            return Collections.emptyList();
        }
        if (keyword.length() > 50) {
            keyword = keyword.substring(0, 50);
        }

        IndexSearcher searcher = currentSearcher;
        if (searcher == null) {
            log.warn("索引尚未就绪");
            return Collections.emptyList();
        }

        try {
            boolean isChinese = containsChinese(keyword);
            String[] searchFields;
            Map<String, Float> boosts = new HashMap<>();

            if (isChinese) {
                searchFields = new String[]{FIELD_BRANCH_NAME};
                boosts.put(FIELD_BRANCH_NAME, 1.0f);
            } else {
                searchFields = new String[]{FIELD_PINYIN_SHORT};
                boosts.put(FIELD_PINYIN_SHORT, 1.0f);
                keyword = keyword.toLowerCase();
            }

            QueryParser parser = new MultiFieldQueryParser(searchFields, analyzer, boosts);
            parser.setDefaultOperator(QueryParser.Operator.OR);
            Query query = parser.parse(QueryParser.escape(keyword));

            TopDocs topDocs = searcher.search(query, limit);
            List<BranchVO> results = new ArrayList<>(topDocs.scoreDocs.length);

            for (ScoreDoc sd : topDocs.scoreDocs) {
                Document doc = searcher.storedFields().document(sd.doc);
                BranchVO vo = BranchVO.builder()
                        .id(doc.getField(FIELD_ID).numericValue().longValue())
                        .bankCode(doc.get(FIELD_BANK_CODE))
                        .bankName(doc.get(FIELD_BANK_NAME))
                        .branchName(doc.get(FIELD_BRANCH_NAME))
                        .province(doc.get(FIELD_PROVINCE))
                        .city(doc.get(FIELD_CITY))
                        .relevance((double) sd.score)
                        .build();
                results.add(vo);
            }
            return results;

        } catch (Exception e) {
            log.error("搜索异常 keyword={}", keyword, e);
            return Collections.emptyList();
        }
    }

    // ============================================================
    // 增删改（DB + Lucene 双写）
    // ============================================================

    @Override
    @Transactional
    public void addBranch(BankBranch entity) {
        // 1. 写入 DB
        bankBranchMapper.insert(entity);

        // 2. 同步 Lucene
        synchronized (this) {
            try {
                writer.addDocument(toLuceneDocument(entity));
                writer.commit();
                refreshSearcher();
            } catch (Exception e) {
                log.error("Lucene 新增索引失败 id={}", entity.getId(), e);
                // 不抛异常：DB 已写入，定时重建会修复
            }
        }
    }

    @Override
    @Transactional
    public void deleteBranch(Long id) {
        // 1. 删除 DB
        bankBranchMapper.deleteById(id);

        // 2. 同步 Lucene
        synchronized (this) {
            try {
                writer.deleteDocuments(LongPoint.newExactQuery(FIELD_ID, id));
                writer.commit();
                refreshSearcher();
            } catch (Exception e) {
                log.error("Lucene 删除索引失败 id={}", id, e);
            }
        }
    }

    @Override
    @Transactional
    public void updateBranch(BankBranch entity) {
        // 1. 更新 DB
        bankBranchMapper.updateById(entity);

        // 2. 同步 Lucene（先删后加 = 更新）
        synchronized (this) {
            try {
                writer.deleteDocuments(LongPoint.newExactQuery(FIELD_ID, entity.getId()));
                writer.addDocument(toLuceneDocument(entity));
                writer.commit();
                refreshSearcher();
            } catch (Exception e) {
                log.error("Lucene 更新索引失败 id={}", entity.getId(), e);
            }
        }
    }

    /**
     * 手动触发全量重建
     */
    public void rebuildIndexManually() {
        rebuildIndex();
    }

    // ============================================================
    // 拼音回填
    // ============================================================

    @Transactional
    public void backfillPinyinIfNeeded() {
        List<BankBranch> needPinyin = bankBranchMapper.selectAllNeedPinyin();
        if (needPinyin == null || needPinyin.isEmpty()) {
            return;
        }

        log.info("开始回填拼音列，共 {} 条记录", needPinyin.size());
        long start = System.currentTimeMillis();

        List<BankBranch> batch = new ArrayList<>();
        int count = 0;
        for (int i = 0; i < needPinyin.size(); i++) {
            BankBranch entity = needPinyin.get(i);
            try {
                String name = entity.getBranchName();
                if (name != null && !name.isEmpty()) {
                    entity.setBranchNamePinyin(PinyinUtil.getPinyin(name, " "));
                    entity.setBranchNamePinyinShort(PinyinUtil.getFirstLetter(name, ""));
                }
            } catch (Exception e) {
                log.warn("拼音转换失败 id={}", entity.getId(), e);
            }
            batch.add(entity);

            if (batch.size() >= 500) {
                this.updateBatchById(batch);
                count += batch.size();
                batch.clear();
                log.info("拼音回填进度: {}/{}", count, needPinyin.size());
            }
        }
        if (!batch.isEmpty()) {
            this.updateBatchById(batch);
            count += batch.size();
        }
        log.info("拼音回填完成，共 {} 条，耗时 {}ms", count, System.currentTimeMillis() - start);
    }

    // ============================================================
    // 内部工具方法
    // ============================================================

    private boolean containsChinese(String s) {
        return s.codePoints().anyMatch(cp ->
                Character.UnicodeScript.of(cp) == Character.UnicodeScript.HAN);
    }

    private Analyzer createAnalyzer() {
        Map<String, Analyzer> fieldAnalyzers = new HashMap<>();
        fieldAnalyzers.put(FIELD_BRANCH_NAME, new SmartChineseAnalyzer());
        fieldAnalyzers.put(FIELD_PINYIN_SHORT, new PinyinAnalyzer());
        return new PerFieldAnalyzerWrapper(new KeywordAnalyzer(), fieldAnalyzers);
    }

    private Document toLuceneDocument(BankBranch branch) {
        Document doc = new Document();
        doc.add(new LongPoint(FIELD_ID, branch.getId()));
        doc.add(new StoredField(FIELD_ID, branch.getId()));
        doc.add(new TextField(FIELD_BRANCH_NAME, blankSafe(branch.getBranchName()), Field.Store.YES));

        String branchName = blankSafe(branch.getBranchName());
        if (!branchName.isEmpty()) {
            String pinyin = PinyinUtil.getFirstLetter(branchName, "");
            doc.add(new TextField(FIELD_PINYIN_SHORT, pinyin, Field.Store.YES));
        }

        doc.add(new StringField(FIELD_BANK_CODE, blankSafe(branch.getBankCode()), Field.Store.YES));
        doc.add(new StringField(FIELD_BANK_NAME, blankSafe(branch.getBankName()), Field.Store.YES));
        doc.add(new StringField(FIELD_PROVINCE, blankSafe(branch.getProvince()), Field.Store.YES));
        doc.add(new StringField(FIELD_CITY, blankSafe(branch.getCity()), Field.Store.YES));
        return doc;
    }

    /**
     * 刷新 reader/searcher（writer.commit() 后调用）。
     * 首次调用时从 writer 打开 NRT reader，后续调用使用 openIfChanged 增量刷新。
     */
    private synchronized void refreshSearcher() throws IOException {
        if (currentReader == null) {
            // 首次：从 IndexWriter 打开 NRT reader
            currentReader = DirectoryReader.open(writer);
        } else {
            DirectoryReader newReader = DirectoryReader.openIfChanged(currentReader);
            if (newReader != null) {
                currentReader.close();
                currentReader = newReader;
            }
        }
        currentSearcher = new IndexSearcher(currentReader);
    }

    private static String blankSafe(String s) {
        return s == null ? "" : s;
    }

    // ============================================================
    // 拼音 NGram 分析器
    // ============================================================

    public static class PinyinAnalyzer extends Analyzer {
        @Override
        protected TokenStreamComponents createComponents(String fieldName) {
            Tokenizer source = new KeywordTokenizer();
            TokenStream filter = new LowerCaseFilter(source);
            filter = new NGramTokenFilter(filter, 1, 20, true);
            return new TokenStreamComponents(source, filter);
        }
    }
}
