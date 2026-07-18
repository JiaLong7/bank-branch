package com.szyh.ic.bankbranch.dto;

import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import lombok.Data;

@Data
@Schema(description = "银行网点新增/更新请求")
public class BankBranchDTO {

    @NotNull(message = "ID不能为空")
    @Schema(description = "主键ID")
    private Long id;

    @Schema(description = "银行编码")
    private String bankCode;

    @NotBlank(message = "银行名称不能为空")
    @Schema(description = "银行名称")
    private String bankName;

    @NotBlank(message = "网点名称不能为空")
    @Schema(description = "网点名称")
    private String branchName;

    @Schema(description = "省份")
    private String province;

    @Schema(description = "城市")
    private String city;

    @Schema(description = "详细地址")
    private String address;

    @Schema(description = "状态")
    private String status;
}
