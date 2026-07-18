package com.szyh.ic.bankbranch.vo;

import io.swagger.v3.oas.annotations.media.Schema;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
@Schema(description = "银行网点搜索结果VO")
public class BranchVO {

    @Schema(description = "主键ID")
    private Long id;

    @Schema(description = "银行编码")
    private String bankCode;

    @Schema(description = "银行名称")
    private String bankName;

    @Schema(description = "网点名称")
    private String branchName;

    @Schema(description = "省份")
    private String province;

    @Schema(description = "城市")
    private String city;

    @Schema(description = "匹配相关性评分（仅FULLTEXT搜索时有效）")
    private Double relevance;
}
