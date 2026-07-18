package com.szyh.ic.bankbranch.controller;

import cn.hutool.core.bean.BeanUtil;
import com.szyh.ic.bankbranch.dto.BankBranchDTO;
import com.szyh.ic.bankbranch.entity.BankBranch;
import com.szyh.ic.bankbranch.service.BankBranchService;
import com.szyh.ic.bankbranch.service.impl.BankBranchServiceImpl;
import com.szyh.ic.bankbranch.vo.BranchVO;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.Parameter;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.*;

import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

@RestController
@RequestMapping("bankBranch")
@Tag(name = "银行网点管理")
@RequiredArgsConstructor
public class BankBranchController {

    private final BankBranchService bankBranchService;

    // ============================================================
    // 搜索
    // ============================================================

    @GetMapping("search")
    @Operation(summary = "模糊搜索网点名称",
            description = "支持中文模糊匹配和拼音（全拼/首字母）搜索，用于前端自动补全")
    public Map<String, Object> search(
            @Parameter(description = "搜索关键词（支持中文/拼音）") @RequestParam String keyword,
            @Parameter(description = "返回条数上限（最大20）") @RequestParam(defaultValue = "10") int limit) {

        Map<String, Object> result = new HashMap<>();
        if (keyword == null || keyword.trim().isEmpty()) {
            result.put("code", 0);
            result.put("data", Collections.emptyList());
            return result;
        }

        int safeLimit = Math.min(limit, 20);
        List<BranchVO> data = bankBranchService.search(keyword.trim(), safeLimit);

        result.put("code", 0);
        result.put("msg", "success");
        result.put("data", data);
        return result;
    }

    // ============================================================
    // 新增
    // ============================================================

    @PostMapping
    @Operation(summary = "新增网点（写入DB + Lucene索引）")
    public Map<String, Object> add(@Valid @RequestBody BankBranchDTO dto) {
        BankBranch entity = new BankBranch();
        BeanUtil.copyProperties(dto, entity);
        bankBranchService.addBranch(entity);

        Map<String, Object> result = new HashMap<>();
        result.put("code", 0);
        result.put("msg", "新增成功");
        return result;
    }

    // ============================================================
    // 删除
    // ============================================================

    @DeleteMapping("/{id}")
    @Operation(summary = "删除网点（删除DB + Lucene索引）")
    public Map<String, Object> delete(@PathVariable Long id) {
        bankBranchService.deleteBranch(id);

        Map<String, Object> result = new HashMap<>();
        result.put("code", 0);
        result.put("msg", "删除成功");
        return result;
    }

    // ============================================================
    // 更新
    // ============================================================

    @PutMapping
    @Operation(summary = "更新网点信息（更新DB + Lucene索引）")
    public Map<String, Object> update(@Valid @RequestBody BankBranchDTO dto) {
        BankBranch entity = new BankBranch();
        BeanUtil.copyProperties(dto, entity);
        bankBranchService.updateBranch(entity);

        Map<String, Object> result = new HashMap<>();
        result.put("code", 0);
        result.put("msg", "更新成功");
        return result;
    }

    // ============================================================
    // 管理
    // ============================================================

    @PostMapping("/admin/rebuildIndex")
    @Operation(summary = "手动触发 Lucene 全量索引重建",
            description = "从数据库全量读取并重建索引，不影响正在进行的查询")
    public Map<String, Object> rebuildIndex() {
        // 调用实现类的内部方法
        ((BankBranchServiceImpl) bankBranchService).rebuildIndexManually();

        Map<String, Object> result = new HashMap<>();
        result.put("code", 0);
        result.put("msg", "索引重建已触发");
        return result;
    }
}
