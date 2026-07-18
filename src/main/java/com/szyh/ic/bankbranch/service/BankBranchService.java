package com.szyh.ic.bankbranch.service;

import com.baomidou.mybatisplus.extension.service.IService;
import com.szyh.ic.bankbranch.dto.BankBranchDTO;
import com.szyh.ic.bankbranch.entity.BankBranch;
import com.szyh.ic.bankbranch.vo.BranchVO;

import java.util.List;

public interface BankBranchService extends IService<BankBranch> {

    /**
     * 模糊搜索网点名称（自动判断中文/拼音）
     */
    List<BranchVO> search(String keyword, int limit);

    /**
     * 新增网点（写入DB + 同步Lucene索引）
     */
    void addBranch(BankBranch entity);

    /**
     * 删除网点（删除DB + 同步Lucene索引）
     */
    void deleteBranch(Long id);

    /**
     * 更新网点（更新DB + 同步Lucene索引）
     */
    void updateBranch(BankBranch entity);
}
