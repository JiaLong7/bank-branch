package com.szyh.ic.bankbranch.mapper;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.szyh.ic.bankbranch.entity.BankBranch;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;

import java.util.List;

@Mapper
public interface BankBranchMapper extends BaseMapper<BankBranch> {

    /**
     * 获取拼音列为空的行（用于回填）
     */
    List<BankBranch> selectAllNeedPinyin();

    /**
     * 批量更新拼音列
     */
    int batchUpdatePinyin(@Param("list") List<BankBranch> list);
}
